# Neme Budget

**A private, on-device AI budgeting app for Android.**

Neme Budget reads the push notifications your bank already sends you, uses a small language model running *on your phone* to turn them into transactions, and files them into budgets you define. There are no accounts, no servers, no bank logins, and no Plaid. The app does not even request the Internet permission, so your financial data physically cannot leave the device.



---

## How it works

```
Bank app posts a notification
        │
        ▼
BankNotificationListenerService ── regex pre-filter: does this look like a transaction?
        │                              (dollar amount + known keywords)
        ▼
LlmPipeline (LiteRT-LM, on device)
  • model loaded only when needed, then released
  • output constrained by a JSON schema whose category
    field is an enum of *your* budget names
        │
        ▼
Rules applied (auto-categorize or Ignore)
        │
        ▼
Saved to the local database ── "Captured" confirmation notification
```

1. **Capture.** A `NotificationListenerService` watches for notifications from bank apps. A cheap regex check runs first so the model is only woken up for notifications that actually contain a dollar amount. A short cooldown (~5 s) between captures prevents one purchase from being recorded twice.
2. **Extract.** The notification text is sent to a local LLM through LiteRT-LM. Instead of asking the model nicely to "please reply in JSON," the app supplies a **JSON schema** as the response format. The category field is an `enum` built from the user's own budgets, so the model *cannot* produce a category that doesn't exist. This is constrained decoding: invalid tokens are blocked while the answer is being generated.
3. **Stay light.** The model is not kept in memory. It's loaded when a notification needs processing, runs inside a silent foreground service so Android doesn't kill it mid-job, caps output at roughly 100 tokens, and tries the GPU first with an automatic fallback to the CPU.
4. **Save.** Your rules run on the result, the transaction is stored locally, and you get a small "captured" notification so you know it worked.

---

## Features

### Budgets
- Fully custom categories. The app ships with **no** default categories; you create the budgets that match your life.
- Progress bars showing spending against each budget's limit.
- Budget periods anchored to a date you choose in Settings (e.g. your payday).
- Deleting a budget warns you first: its rules are removed and its transactions become *Uncategorized*.

### Rules
- Teach the app your patterns (e.g. a merchant always goes into a specific budget).
- **Ignore** action for notifications you never want recorded (transfers, payment-app noise, etc.).

### Transactions
- Date-grouped ledger of everything captured or entered.
- Edit any transaction to correct the AI.
- Add transactions manually. *Uncategorized* is reserved for the system and can't be picked by hand; if you have no budgets yet, the app tells you to create one first.

### Dashboard
- Overview of recent activity and spending. and how much is left in your budgets all together

### Onboarding & Settings
- Onboarding explains the privacy model, walks you through granting **Notification Access**, and helps you load a model file. It finishes on the Budgets screen, since creating budgets is the first real step.
- Settings include the budget anchor date, model file selection, the privacy policy, and open-source licenses (generated with [AboutLibraries](https://github.com/mikepenz/AboutLibraries)).

---

## Choosing a model

Neme Budget does **not** bundle an AI model (they're hundreds of megabytes to a few gigabytes). Because the app has no Internet permission, it can't download one for you either. Instead, you download a model file in your browser and pick it from your phone's storage during onboarding or in Settings.

The app uses [LiteRT-LM](https://ai.google.dev/edge/litert-lm/overview) (Google's on-device LLM runtime, formerly TensorFlow Lite), so the model must be in the **`.litertlm`** format.

### Recommended models

| Model | Approx. size | Best for | Link |
|---|---|---|---|
| **Gemma 4 E2B IT** ⭐ | ~2.6 GB | Recommended default. Best accuracy-to-size ratio and strong at structured output. | [litert-community/gemma-4-E2B-it-litert-lm](https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm) |
| Gemma 3n E2B IT | ~3 GB | Good alternative if Gemma 4 gives you trouble. | [google/gemma-3n-E2B-it-litert-lm](https://huggingface.co/google/gemma-3n-E2B-it-litert-lm) |
| Gemma 3 1B IT | ~0.5–1 GB | Older or low-RAM phones. Faster, a bit less accurate. | [litert-community/Gemma3-1B-IT](https://huggingface.co/litert-community/Gemma3-1B-IT) |
| Qwen 2.5 1.5B Instruct | ~1.5 GB | Non-Gemma option with no license gate. | [litert-community/Qwen2.5-1.5B-Instruct](https://huggingface.co/litert-community/Qwen2.5-1.5B-Instruct) |

Browse more in the [LiteRT Community Android collection](https://huggingface.co/collections/litert-community/android-models). Larger models such as Gemma 4 E4B also work on high-end phones, but they're slower and more likely to run out of GPU memory; for reading short bank notifications, a ~2B model is plenty.

### Which file do I download?

Many model repos contain several `.litertlm` files. Open the repo's **Files and versions** tab and:

- ✅ **Pick the general-purpose file** (e.g. `gemma-4-E2B-it.litertlm`). It runs on any phone's CPU or GPU.
- ❌ **Skip files named after a chip**, such as `..._sm8750.litertlm`, `..._mt6991.litertlm`, `..._Tensor_G5...`, or `..._Qualcomm_QCS8275...`. Those are pre-compiled for one specific NPU and won't work with Neme Budget's GPU/CPU backend.
- ❌ **Skip `-gpu` web variants** meant for browsers (WebGPU).
- ⚠️ **Some Gemma repos are gated.** You'll need to sign in to Hugging Face and accept the license before the download button works.

---

## Privacy

- No Internet permission. Nothing is uploaded, synced, or tracked.
- All data lives in the app's private storage on your device.
- No accounts and no third-party financial integrations.
- Read the full [privacy policy](PRIVACY_POLICY.md).

---

## Installation

### From a release APK
1. Download the latest APK from the [Releases](../../releases) page.
2. Install it (you may need to allow installs from your browser or file manager).
3. Download a model from the table above.
4. Open Neme Budget and follow onboarding: grant Notification Access, select your model file, and create your first budgets.

### Google Play
Coming soon under the package name `com.nemebudget.app`.

### Requirements
- Android 14+
- Enough free storage for your model (0.5–3 GB)
- 6 GB+ RAM recommended for ~2B models

---

## Building from source

**Tech stack:** Kotlin · Jetpack Compose (Material 3) · LiteRT-LM (Kotlin API) · Android `NotificationListenerService` <!-- SQLcipher

```bash
git clone https://github.com/<your-username>/<repo>.git
cd <repo>
./gradlew assembleDebug        # debug build
./gradlew assembleRelease      # release build (requires your signing config)
```

Or open the project in Android Studio and press Run.

Key files:
- `BankNotificationListenerService.kt` — notification capture, pre-filter, and cooldown
- `LlmPipeline.kt` — model loading, prompt, JSON-schema response format, GPU→CPU fallback

---

## Known issues

- **Release builds:** R8 code shrinking breaks the edit-transaction screen. Debug builds are unaffected. 
- **GPU memory:** with many background apps open, Android may give the app only ~1 GiB of GPU memory, which can cause model loading to fail. The app falls back to the CPU, which is slower but works.


---

## History

Neme Budget began as **Zero-Cloud AI Budgeter**, built for the Weber State AI Hackathon (March 22 – April 3, 2026). The hackathon prototype ran Qwen3 0.6B through MLC LLM. Since then the app has moved to LiteRT-LM, replaced fixed categories with fully custom budgets, added rules, and switched to schema-constrained output for more reliable categorization.

## Contact

Questions or bug reports: open an issue, or email **nlorimer@gmail.com**.

## License

MIT License

Copyright (c) 2026 Noah Lorimer

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
