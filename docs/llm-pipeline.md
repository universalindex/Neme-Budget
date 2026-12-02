# LLM Pipeline

## Overview

The LLM pipeline processes bank notification text through Google's LiteRT engine (`litertlm-android:0.17.1`) to extract structured transaction data. It handles model management, tool-based extraction, verification, and retry logic.

## Core Components

### LlmPipeline (`app/src/main/java/com/example/nemebudget/llm/LlmPipeline.kt`)

The main orchestrator wrapping the LiteRT engine.

#### Model Management

| Method | Description |
|--------|-------------|
| `installModelFromUri(uri)` | Copies `.litertlm` file from content URI to `filesDir/model.litertlm` |
| `installModelFromBundledAssets()` | Extracts pre-bundled model from APK assets |
| `isModelInstalled()` | Checks if model file exists and is non-empty |
| `getBestLlmDevice()` | Probes for NPU/GPU/CPU support via native library detection |
| `shutdown()` | Closes engine and nulls reference |

**Model path:** `context.filesDir/model.litertlm`
**Backend:** `Backend.GPU()` — GPU-accelerated inference

#### Engine Singleton

```kotlin
private var sharedEngine: Engine? = null
private val engineLock = Any()
```

- Static singleton with synchronized access
- Loaded once and cached in memory
- Memory guard: refuses to load if `ActivityManager.MemoryInfo.lowMemory` is true OR available memory < 25% of model file size
- `hasEnoughAvailableMemory()` — calculates available RAM vs. model size

#### Conversation Configuration

```kotlin
val conversationConfig = ConversationConfig(
    systemInstruction = systemPrompt,
    tools = listOf(tool(transactionTool)),
    samplerConfig = SamplerConfig(
        topK = 10,
        topP = 0.95,
        temperature = 0.8
    ),
    speculativeDecodingEnabled = true
)
```

### System Prompt

The system prompt instructs the LLM to:
1. Use the `recordTransaction` tool exclusively
2. Prioritize store/payee names over card numbers
3. Use the transaction value (not balance or limit)
4. Match categories from the allowed list
5. Return "Error"/0.0 as fallback when uncertain

### TransactionToolSet

The LLM tool for extracting transaction data:

```kotlin
class TransactionToolSet {
    @Tool(description = "Record a transaction")
    var lastResult: String? = null

    @ToolParam(description = "Merchant or payee name")
    @ToolParam(description = "Transaction amount (positive)")
    @ToolParam(description = "Category from allowed list")
    fun recordTransaction(merchant: String, amount: Float, category: String) {
        lastResult = "{\"merchant\": \"$merchant\", \"amount\": $amount, \"category\": \"$category\"}"
    }
}
```

The LLM is prompted to call this tool; the result is captured in `lastResult` and parsed back into a transaction object.

## Extraction Flow

### `extractWithRetry(rawNotification, maxAttempts = 3)`

The main extraction method with retry logic.

```
1. Build initial prompt
   ├── System prompt (from config)
   ├── Allowed categories list
   └── Raw notification text

2. Call generateJson()
   ├── Create Conversation
   ├── Send message
   ├── Read tool result (transactionTool.lastResult)
   └── Return raw JSON string

3. Call processAndVerify(rawNotification, json)
   ├── extractFirstCompleteJsonObject() — parse JSON from output
   ├── applyRuleDefinitions() — apply user rules
   ├── Verify merchant in raw text
   ├── Verify amount in raw text
   ├── Verify category in allowed list
   └── Return ExtractedTransaction with isVerified flag

4. If not verified and retries remain:
   ├── Build retry prompt with previous JSON and error notes
   └── Loop to step 2

5. Return ExtractionResult(rawJson, transaction, retries)
```

### `generateJson()`

```kotlin
private fun generateJson(conversationText: String): String? {
    val conversation = engine.newConversation(conversationConfig)
    val response = conversation.generateJson(conversationText)
    return transactionTool.lastResult
}
```

- Creates a new `Conversation` instance per call
- Sends the conversation text (notification + prompt)
- Reads the tool result from `transactionTool.lastResult`

### `processAndVerify(rawNotification, llmJsonString)`

Validation and rule application:

1. **JSON extraction:** `extractFirstCompleteJsonObject()` — hand-written brace-depth parser that handles strings
2. **Rule application:** `applyRuleDefinitions()` — applies user rules (set category, set merchant, ignore)
3. **Verification checks:**
   - **Merchant:** normalized comparison — merchant appears in raw text (case-insensitive, punctuation stripped)
   - **Amount:** multiple format variants — supports `.1f`, `.2f`, integer matching within 0.01 tolerance
   - **Category:** case-insensitive match against allowed list, with single-char prefix disambiguation
4. **Result:** `ExtractedTransaction(merchant, amount, category, isVerified, verificationNotes)`

## JSON Parsing

### `extractFirstCompleteJsonObject(input: String): String?`

A character-by-character brace-depth parser:
- Tracks `{` and `}` depth
- Respects quoted strings (ignores braces inside quotes)
- Handles escape sequences (`\"`)
- Returns the first complete JSON object found

**Why not a library?** The LLM output is often incomplete or malformed. A hand-written parser is more forgiving than Gson/Moshi.

## Category Management

### `loadCategoryCatalog()`

Reads `customBudgetCategories` from settings JSON, filters out hidden categories.

### `allowedCategories(): List<String>`

Returns the list of category labels available for LLM selection.

### `normalizeCategory(input: String): String?`

Case-insensitive category matching with single-character prefix disambiguation:
- Exact match first
- If multiple matches, try single-character prefix
- Returns `null` if no match found

## Rule Engine

### `RuleEngine.kt` (`app/src/main/java/com/example/nemebudget/llm/RuleEngine.kt`)

Lightweight rule application after LLM extraction.

```kotlin
fun applyRuleDefinitions(
    rawNotification: RawNotification,
    merchant: String,
    transaction: ExtractedTransaction,
    rules: List<RuleDefinition>
): RuleApplicationResult
```

**Matching logic:**
1. Iterate through rules in order
2. For each rule, check `ruleMatches()` against merchant or raw notification text
3. Case-insensitive substring match
4. Apply first matching rule:
   - `SET_CATEGORY` — update transaction category
   - `SET_MERCHANT` — update transaction merchant
   - `IGNORE` — skip this notification entirely

### `ruleMatches(rule: RuleDefinition, rawNotification: RawNotification, merchant: String): Boolean`

```kotlin
val textToSearch = when (rule.matchField) {
    RuleField.MERCHANT -> merchant
    RuleField.RAW_TEXT -> rawNotification.text
}
return textToSearch.contains(rule.query, ignoreCase = true)
```

### Legacy String Rules

Old rules were stored as `"query > category"` strings. Both formats are supported during settings load.

## Memory Management

### `hasEnoughAvailableMemory(): Boolean`

```kotlin
val memoryInfo = ActivityManager.MemoryInfo()
(activityManager as ActivityManager).getMemoryInfo(memoryInfo)
val available = memoryInfo.availMem
val modelSize = modelFile.length()
return available >= modelSize * 0.25 && !memoryInfo.lowMemory
```

- Uses 25% safety margin above model size
- Checks `lowMemory` flag as primary guard

### Engine Shutdown

```kotlin
fun shutdown() {
    synchronized(engineLock) {
        sharedEngine?.close()
        sharedEngine = null
    }
}
```

Called in `NemeApp.onTerminate()` (if available) or when app exits.

## ExtractionResult & ExtractedTransaction

### ExtractionResult

```kotlin
data class ExtractionResult(
    val rawJson: String,
    val transaction: ExtractedTransaction,
    val retries: Int
)
```

Wraps the full extraction result for the retry loop.

### ExtractedTransaction

```kotlin
data class ExtractedTransaction(
    val merchant: String,
    val amount: Float,
    val category: String,
    val isVerified: Boolean,
    val verificationNotes: String
)
```

The UI contract for a parsed transaction from the LLM. `isVerified` is set by `processAndVerify()` based on how many of the three checks (merchant, amount, category) passed.

## Integration with RealRepository

The pipeline is called from `RealRepository.processPendingNotifications()`:

```kotlin
val result = pipeline.extractWithRetry(rawNotification, maxAttempts = 3)
if (result.transaction.isVerified) {
    // Insert as verified transaction (confidence 0.95)
} else if (result.transaction.merchant != "Error" && result.transaction.amount > 0) {
    // Insert as rescued/uncategorized (confidence 0.45)
} else {
    // Mark as failed
}
```
