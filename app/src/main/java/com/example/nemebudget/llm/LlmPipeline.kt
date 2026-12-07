package com.example.nemebudget.llm
import android.content.Context
import android.util.Log
import com.example.nemebudget.model.CategoryDefinition
import com.example.nemebudget.model.RuleAction
import com.example.nemebudget.model.RuleDefinition
import com.example.nemebudget.model.RuleField
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import android.net.Uri
import android.app.ActivityManager
import com.example.nemebudget.BuildConfig
import com.example.nemebudget.model.UNCATEGORIZED
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Contents

import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ResponseFormat

import com.google.ai.edge.litertlm.SpeculativeDecodingConfig
import com.google.ai.edge.litertlm.SpeculativeDecodingMode
/**
 * Data class representing the strict JSON structure we force the LLM to output.
 */





data class ExtractedTransaction(
    val merchant: String,
    val amount: Double,
    val category: String,
    val isVerified: Boolean,
    val verificationNotes: String
)


data class ExtractionResult(
    val rawJson: String,
    val transaction: ExtractedTransaction,
    val retries: Int
)

class LlmPipeline(private val context: Context) {
    val modelPath: String
        get() = File(context.filesDir, "model.litertlm").absolutePath
    companion object {
        private val engineLock = Any()
        private var sharedEngine: Engine? = null
    }

    private fun engine(): Engine {
        synchronized(engineLock) {
            sharedEngine?.let { return it }

            if (!isModelInstalled()) {
                throw IllegalStateException("Missing model file at $modelPath")
            }
            val requiredBytes = File(modelPath).length()
            if (!hasEnoughAvailableMemory(requiredBytes)) {
                throw IllegalStateException("Not enough available memory to load the model. Try closing other apps.")
            }
            val newEngine = try {
                buildEngine(Backend.GPU()).also { it.initialize() }
            } catch (e: Exception) {
                Log.w("LlmPipeline", "GPU init failed, falling back to CPU", e)
                buildEngine(Backend.CPU()).also { it.initialize() }
            }
            sharedEngine = newEngine
            return newEngine
        }
    }

    private fun buildEngine(backend: Backend) = Engine(EngineConfig(
        modelPath = modelPath,
        backend = backend,
        maxNumTokens = 512,
        cacheDir = context.cacheDir.path,
        speculativeDecodingConfig = SpeculativeDecodingConfig(SpeculativeDecodingMode.OFF)
    ))
    fun release() {
        synchronized(engineLock) {
            runCatching { sharedEngine?.close() }
            sharedEngine = null
        }
    }
    private fun hasEnoughAvailableMemory(requiredBytes: Long): Boolean {
        val memInfo = memoryInfo()
    // lowMemory is the OS's actual verdict — it accounts for reclaimable
    // cached processes that availMem ignores. Use it as the real gate.
    if (memInfo.lowMemory) return false

    // Keep availMem as a loose sanity check only, with headroom for the
    // fact that Android will reclaim cache under pressure — don't require
    // the full file size to already be "free."
    val safetyMargin = 0.25 // require model to fit within 4x available, generously
    return memInfo.availMem > requiredBytes * safetyMargin

    }


    private fun allowedCategories(): List<String> = loadCategoryCatalog().map { it.label }

    private fun allowedCategoryText(): String = allowedCategories().joinToString(", ")
    private fun toolCategories(): List<String> = allowedCategories() + UNCATEGORIZED.label
    private fun buildResponseSchema(): String =
        JSONObject()
            .put("type", "object")
            .put("additionalProperties", false)
            .put("required", JSONArray(listOf("merchant", "amount", "category")))
            .put("properties", JSONObject()
                .put("merchant", JSONObject().put("type", "string"))
                .put("amount", JSONObject().put("type", "number"))
                .put("category", JSONObject()
                    .put("type", "string")
                    .put("enum", JSONArray(toolCategories()))))
            .toString()

    private fun loadCustomRules(): List<RuleDefinition> {
        val prefs = context.applicationContext.getSharedPreferences("nemebudget_prefs", Context.MODE_PRIVATE)
        val json = prefs.getString("app_settings_json", null) ?: return emptyList()

        return try {
            val root = JSONObject(json)
            parseRuleDefinitions(root.optJSONArray("customRules") ?: JSONArray())
        } catch (_: Throwable) {
            emptyList()
        }
    }


    private val systemPrompt = """
Extract the transaction from the bank notification and reply with one JSON object.
Rules:
    Merchant: Prioritize store/payee names, copied from the notification. Exclude card/reference numbers.
    Amount: Use the transaction value. Ignore balances or limits.
    Category: Choose the allowed category that best matches the transaction.
    Fallback: If no transaction is found, return "Error" for merchant and 0.0 for amount.
Examples:
Notification: America First Alert: Card Guard Credit Card *3320 $9.13 at SQ *Kiwi Loco Frozen Y.
Output: {"merchant": "Kiwi Loco Frozen Y", "amount": 9.13, "category": "<one allowed category>"}

Notification: Chase LoLo Hawaiian BBQ, Orem, Utah $15.18
Output: {"merchant": "LoLo Hawaiian BBQ", "amount": 15.18, "category": "<one allowed category>"}

Infer information from notification content. If a notification mentions a zoo, use the zoo's name as the merchant.
""".trimIndent()


    fun isModelInstalled(): Boolean {
        val modelFile = File(modelPath)
        return modelFile.isFile && modelFile.length() > 0
    }
  //This stuff is new and right but for the prompt stuff I'm not worrei
    /**
     * Handles the full flow of generating, verifying, and retrying if the LLM hallucinated.
     */
    suspend fun installModelFromUri(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        val targetFile = File(modelPath)
        try {
            targetFile.parentFile?.mkdirs()
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(targetFile).use { output -> input.copyTo(output) }
            }
            targetFile.isFile && targetFile.length() > 0
        } catch (_: Exception) {
            false
        }
    }



    private fun memoryInfo(): ActivityManager.MemoryInfo {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(info)
        return info
    }

    suspend fun extractWithRetry(rawNotification: String, maxAttempts: Int = 3): ExtractionResult = withContext(Dispatchers.IO) {
        var currentPrompt = buildInitialPrompt(rawNotification)
        var lastJson = """{"merchant":"Error","amount":0.0,"category":"Other"}"""
        var lastTx = ExtractedTransaction("Error", 0.0, "Other", false, "Unknown error")

        for (attempt in 1..maxAttempts) {
            if (BuildConfig.DEBUG) {
                Log.d("LlmPipeline", "Extraction attempt $attempt for: $rawNotification")
            }
            val jsonStr = generateJson(currentPrompt)
            val tx = processAndVerify(rawNotification, jsonStr)

            lastJson = jsonStr
            lastTx = tx

            if (tx.isVerified) {
                return@withContext ExtractionResult(jsonStr, tx, attempt - 1)
            }

            if (attempt < maxAttempts) {
                Log.d("LlmPipeline", "Validation failed: ${tx.verificationNotes}. Prompting LLM to correct itself...")
                currentPrompt = buildRetryPrompt(rawNotification, jsonStr, tx.verificationNotes)
            }
        }
        val hasOtherCategory = allowedCategories().any { it.equals("Other", ignoreCase = true) }
        if (!hasOtherCategory &&
            lastTx.category.equals("Other", ignoreCase = true) &&
            !lastTx.merchant.equals("Error", ignoreCase = true) &&
            lastTx.amount > 0.0
        ) {
            lastTx = lastTx.copy(
                category = UNCATEGORIZED.label,
                isVerified = true,
                verificationNotes = "Autocorrected missing 'Other' category to ${UNCATEGORIZED.label}"
            )
        }

        ExtractionResult(lastJson, lastTx, (maxAttempts - 1).coerceAtLeast(0))
    }


    /**
     * The core LLM generation call.
     */
    private suspend fun generateJson(userPrompt: String): String = withContext(Dispatchers.IO) {
        val config = ConversationConfig(
            systemInstruction = Contents.of(systemPrompt),
            samplerConfig = SamplerConfig(topK = 10, topP = 0.95, temperature = 0.8),
            maxOutputToken = 200,          // safety cap so a bad run can't ramble
            enableResponseFormat = true,
        )
        try {
            engine().createConversation(config).use { conversation ->
                val response = conversation.sendMessage(
                    userPrompt,
                    responseFormat = ResponseFormat.json(buildResponseSchema())
                )
                if (BuildConfig.DEBUG) {
                    Log.d("LlmPipeline", "raw output: [$response]")
                    Log.d("LlmPipeline", "thought channel: [${response.channels["thought"]}]")
                }
                response.toString()
            }
        } catch (e: Exception) {
            Log.e("LlmPipeline", "Generation failed", e)
            """{"merchant": "Error", "amount": 0.0, "category": "Other"}"""
        }
    }

    fun processAndVerify(rawNotification: String, llmJsonString: String): ExtractedTransaction {
        return try {
            val jsonPayload = extractFirstCompleteJsonObject(llmJsonString)
                ?: throw IllegalArgumentException("Incomplete or non-JSON model output")
            val jsonObject = JSONObject(jsonPayload)
            val merchant = jsonObject.getString("merchant")
            val amount = jsonObject.getDouble("amount")
            val category = normalizeCategory(jsonObject.getString("category"))

            val baseTransaction = ExtractedTransaction(
                merchant = merchant,
                amount = amount,
                category = category,
                isVerified = false,
                verificationNotes = ""
            )
            val savedRules = loadCustomRules()
            val ruleResult = applyRuleDefinitions(
                rawNotification = rawNotification,
                merchant = merchant,
                transaction = baseTransaction,
                rules = savedRules
            )
            val candidate = ruleResult.transaction

            var isVerified = true
            var notes = ruleResult.appliedRule?.let { "Rule matched: ${it.displayLabel()}. " } ?: ""
            val rawLower = rawNotification.lowercase(Locale.ROOT)

            val merchantForcedByRule = ruleResult.appliedRule?.action == RuleAction.SET_MERCHANT
            if (candidate.merchant == "Error") {
                isVerified = false
                notes = "FAILED: Model did not call the transaction tool."
            }
            if (!merchantForcedByRule && candidate.merchant != "Unknown" && candidate.merchant != "Error" && !merchantAppearsInRaw(rawLower, candidate.merchant)) {
                isVerified = false
                notes += "FAILED: Merchant '${candidate.merchant}' not found in original text."
            } else if (merchantForcedByRule) {
                notes += "Merchant forced by rule. "
            }

            val amountString = candidate.amount.toString()
            if (candidate.amount > 0.0 && !amountAppearsInRaw(rawLower, candidate.amount)) {
                isVerified = false
                notes = "FAILED: Amount '$amountString' not found in original text."
            }

            if (!toolCategories().contains(candidate.category)) {
                isVerified = false
                notes = "FAILED: Category '${candidate.category}' is not a valid option."
            }

            if (isVerified) {
                if (notes.isBlank()) notes = "Verified successfully." else notes += " Verified successfully."
            }

            candidate.copy(isVerified = isVerified, verificationNotes = notes.trim())

        } catch (e: Exception) {
            Log.e("LlmPipeline", "Failed to parse JSON", e)
            ExtractedTransaction("Error", 0.0, "Error", false, "JSON Parsing Failed: ${e.message}")
        }
    }

    private fun merchantAppearsInRaw(rawLower: String, merchant: String): Boolean {
        val merchantLower = merchant.lowercase(Locale.ROOT)
        if (rawLower.contains(merchantLower)) return true

        val normalizedRaw = rawLower.replace(Regex("[^a-z0-9]"), "")
        val normalizedMerchant = merchantLower.replace(Regex("[^a-z0-9]"), "")
        return normalizedMerchant.isNotBlank() && normalizedRaw.contains(normalizedMerchant)
    }

    private fun amountAppearsInRaw(rawLower: String, amount: Double): Boolean {
        val normalizedRaw = rawLower.replace(",", "")
        val candidates = buildSet {
            add(String.format(Locale.US, "%.2f", amount))
            add(String.format(Locale.US, "%.1f", amount))
            add(String.format(Locale.US, "%.0f", amount))
        }

        if (candidates.any { normalizedRaw.contains(it) }) return true

        val numberRegex = Regex("""\d+(?:\.\d{1,2})?""")
        return numberRegex.findAll(normalizedRaw).any {
            val parsed = it.value.toDoubleOrNull() ?: return@any false
            abs(parsed - amount) < 0.01
        }
    }

    private fun buildInitialPrompt(rawNotification: String): String {
        return """
Allowed categories (exact spelling): ${allowedCategoryText()}

Notification text:
$rawNotification

Return JSON only with keys merchant, amount, category.
""".trimIndent()
    }

    private fun buildRetryPrompt(rawNotification: String, previousJson: String, validationError: String): String {
        return """
Re-evaluate this notification and fix the extraction.

Allowed categories (exact spelling): ${allowedCategoryText()}
Original notification:
$rawNotification

Previous JSON:
$previousJson

Validation error:
$validationError

Correction rules:
- Keep merchant text grounded in the original notification.
- Choose the transaction amount, not balance/available/reward/reference numbers.
- Do not abbreviate category names.
- Return JSON only with keys merchant, amount, category.
""".trimIndent()
    }

    private fun extractFirstCompleteJsonObject(text: String): String? {
        var start = text.indexOf('{')
        while (start != -1) {
            val candidate = scanObjectFrom(text, start)
            if (candidate != null && runCatching { JSONObject(candidate) }.isSuccess) return candidate
            start = text.indexOf('{', start + 1)
        }
        return null
    }

    private fun scanObjectFrom(text: String, start: Int): String? {
        var depth = 0
        var inString = false
        var escaping = false
        for (i in start until text.length) {
            val c = text[i]
            if (escaping) { escaping = false; continue }
            if (c == '\\' && inString) { escaping = true; continue }
            if (c == '"') { inString = !inString; continue }
            if (inString) continue
            if (c == '{') depth++
            else if (c == '}') {
                depth--
                if (depth == 0) return text.substring(start, i + 1)
            }
        }
        return null
    }

    private fun normalizeCategory(rawCategory: String): String {
        val trimmed = rawCategory.trim()
        allowedCategories().firstOrNull { it.equals(trimmed, ignoreCase = true) }?.let { return it }

        if (trimmed.length == 1) {
            val matches = allowedCategories().filter { it.startsWith(trimmed, ignoreCase = true) }
            if (matches.size == 1) return matches.first()
        }
        return trimmed
    }

    private fun loadCategoryCatalog(): List<CategoryDefinition> {
        val prefs = context.applicationContext.getSharedPreferences("nemebudget_prefs", Context.MODE_PRIVATE)
        val json = prefs.getString("app_settings_json", null) ?: return emptyList()
        return try {
            val root = JSONObject(json)
            val hiddenIds = root.optJSONArray("hiddenCategoryIds")?.let { arr ->
                buildSet {
                    for (i in 0 until arr.length()) {
                        arr.optString(i).takeIf { it.isNotBlank() }?.let { add(it) }
                    }
                }
            } ?: emptySet()
            val customArray = root.optJSONArray("customBudgetCategories") ?: JSONArray()
            buildList {
                for (index in 0 until customArray.length()) {
                    val item = customArray.optJSONObject(index) ?: continue
                    val id = item.optString("id").ifBlank { continue }
                    val label = item.optString("label").ifBlank { continue }
                    val emoji = item.optString("emoji").ifBlank { "📁" }
                    if (id in hiddenIds) continue
                    add(CategoryDefinition(id = id, label = label, emoji = emoji, isCustom = true))
                }
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun parseRuleDefinitions(array: JSONArray): List<RuleDefinition> {
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.opt(index)
                when (item) {
                    is JSONObject -> {
                        val id = item.optString("id").ifBlank { continue }
                        val field = runCatching { RuleField.valueOf(item.optString("matchField")) }.getOrNull() ?: continue
                        val query = item.optString("query").trim()
                        val action = runCatching {
                            RuleAction.valueOf(item.optString("action", RuleAction.SET_CATEGORY.name))
                        }.getOrDefault(RuleAction.SET_CATEGORY)
                        val targetCategory = item.optString("targetCategory", "Other").trim().ifBlank { "Other" }
                        val forcedMerchant = item.optString("forcedMerchant").trim().ifBlank { null }
                        if (query.isBlank()) continue
                        if (action == RuleAction.SET_MERCHANT && forcedMerchant.isNullOrBlank()) continue
                        add(
                            RuleDefinition(
                                id = id,
                                matchField = field,
                                query = query,
                                targetCategory = targetCategory,
                                action = action,
                                forcedMerchant = forcedMerchant
                            )
                        )
                    }
                    is String -> {
                        parseLegacyRuleString(item)?.let { add(it) }
                    }
                }
            }
        }
    }

    private fun parseLegacyRuleString(raw: String): RuleDefinition? {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return null
        val parts = trimmed.split(Regex("\\s*[=:>]\\s*"), limit = 2)
        if (parts.size != 2) return null
        val query = parts[0].trim()
        val targetCategory = parts[1].trim()
        if (query.isBlank() || targetCategory.isBlank()) return null
        return RuleDefinition(
            id = "legacy_${trimmed.hashCode()}",
            matchField = RuleField.MERCHANT,
            query = query,
            targetCategory = targetCategory,
            action = RuleAction.SET_CATEGORY,
            forcedMerchant = null
        )
    }

}