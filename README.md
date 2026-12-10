# Odin

Odin is an experimental Android bridge intended to connect the user's existing ChatGPT conversation to a narrowly controlled set of Android tools. GPT-6 in that existing ChatGPT conversation remains the primary reasoner and user-facing assistant.

The target multi-model architecture is documented in [docs/architecture-multimodel.md](docs/architecture-multimodel.md). It adds independent chatbot reviewers (for example Claude, Gemini and Grok) behind provider adapters. Reviewer models critique proposals but never authorize or execute Android actions. The deterministic Security Engine remains the only authorization boundary.

## Current source version: 0.6.2

Version 0.5.7 uses a new application ID (`org.hermes.bridge.v2`) so it can be installed alongside older 0.5.4 builds signed with a different certificate. This migration avoids uninstalling the old app and losing its local diagnostics. The new app uses the stable CI signing key for future in-place updates. Keep the old app installed until the new app is installed, its accessibility service is enabled, and its behavior is verified.

The current app is an experimental prototype. It:
- Watches accessibility events from the ChatGPT Android package.
- Scans the active ChatGPT accessibility tree for explicit Odin action markers, the exact context-handoff control, and pending-result verification.
- Stores bounded operational metadata and diagnostic event history; ordinary conversation text and full accessibility-node dumps are not retained.
- Recognizes one narrow action type: `DEVICE_TIME`.
- Attempts to insert the device timestamp into the ChatGPT composer and submit it using labelled controls, composer-relative geometry or IME action.
- Records a pending submission and attempts to verify that the composer is empty and the exact result appears in the conversation.
- Attempts to activate ChatGPT's exact **Continue in a new chat** context-limit option.

A successful build is not proof that the app works on physical hardware. On 2026-12-10, the user confirmed two consecutive live `DEVICE_TIME` round-trips on the target Samsung tablet, without restarting the accessibility service. The assistant issued action IDs `sm505n-test-001` and `sm505n-test-002`; Odin returned each result as a new message in the same ChatGPT conversation (timestamps 21:08:30.938 and 21:10:26.563, respectively). The user explicitly confirmed that both cycles worked automatically. This verifies two repeatable end-to-end cycles in one live session, but does not yet establish long-duration reliability, recovery after process/device restart, or behavior across ChatGPT UI changes. The latest code change bounds delayed-send scheduling to one callback per pending action and cancels queued work when the accessibility service is destroyed. Version 0.5.9 implemented a pending-result handoff: when the exact context-limit action is selected, HERMES stores the action result without writing into the old conversation, waits for the old action marker to disappear and a blank composer to become available in the new ChatGPT conversation, restores the saved result, and uses the existing send-verification path. Version 0.5.15 adds explicit send-pipeline telemetry to distinguish scheduled callbacks, callback execution, attempt gates, and Send-control outcomes; the diagnostics action reports pending action state and callback-queue state without exposing captured conversation text. Version 0.5.17 addresses excessive Accessibility callback work: it coalesces ChatGPT callbacks into a bounded 180 ms processing batch, ignores unrelated-app callbacks without querying the active window, persists duplicate counters in batches, removes routine per-capture history rewrites, rate-limits repeated root-failure logs, and runs the context-limit tree scan only when its exact phrase is visible or a handoff is pending. It restores the prior 250 ms Android Accessibility notification timeout rather than the aggressive 75 ms setting introduced in 0.5.11. The diagnostics report now includes the number of callbacks coalesced. Version 0.5.13 introduced bounded diagnostic retention: routine records expire after 7 days, important failures are retained up to 30 days, event/action histories are capped, and diagnostic payload storage is limited to 1 MiB. Version 0.5.16 removed the one-second full-screen diagnostics polling loop and replaced it with a manual refresh button. Version 0.5.11 reduced draft-to-send and recovery delays to 350 ms and shortened retry intervals; later builds adjust retry timing separately. These changes reduce HERMES-controlled work but require physical tablet testing before reliability or responsiveness can be claimed. These changes target HERMES-controlled overhead; they cannot remove time spent generating the assistant's response or delays imposed by ChatGPT itself. Latency must be measured again on the tablet. Version 0.5.10 adds a conservative generation-state gate: it waits while ChatGPT exposes a visible Stop/Stop generating control before processing action markers, initiating a context handoff, restoring a result, or submitting a draft. It also explicitly excludes Astra/Pro promotional controls from send-target selection, requires a visible enabled Send control (or enabled composer-adjacent send icon), and retries a saved unchanged draft when the composer, ChatGPT root, or Send control is temporarily unavailable or disabled. These checks are implemented in source but have not been physically verified on the tablet; the context-limit transition and Astra-banner case must not be described as proven until observed on-device.


## Odin self-update and context continuation (0.6.2)

- The updater is explicit, not a background polling loop. It runs only when the user taps **Update Odin** or the current ChatGPT conversation sends `ODIN_ACTION: UPDATE_SELF id=...` (the legacy `HERMES_ACTION` prefix remains accepted).
- The updater reads the latest official GitHub release manifest, checks the expected package name and monotonically increasing version code, downloads only an APK hosted by this repository's GitHub Releases, checks SHA-256, and inspects the APK package/version before staging it.
- Android PackageInstaller performs the installation. Android 12 still requires the user to allow installs from this source and confirm each update; the app cannot silently bypass that system confirmation.
- App-private SharedPreferences and files are preserved during an in-place update because the application ID and stable CI signing key remain unchanged. Odin verifies the installed version after it is reopened. A pending HERMES/Odin action remains in app-private state for recovery.
- When Odin detects ChatGPT's exact clickable **Continue in a new chat** control, it waits for the new conversation and inserts `resume-odin` with a compact structured snapshot of the active task, recent Odin actions, decisions, pending operations, updater state, and next steps. It does not copy ordinary conversation text or accessibility-node dumps into persistent storage or the new chat. This operational snapshot is necessarily partial and cannot reconstruct hidden ChatGPT history.
- Initial update status and post-install verification/failure reports are persisted and retried through the guarded send pipeline if ChatGPT is unavailable or the composer is occupied. Update recovery is also checked when the accessibility service reconnects, not only when the app screen is opened.
- The release workflow publishes `odin-<version>.apk` and `odin-update.json` as the latest GitHub release. The checksum in the manifest is generated from the built APK in CI.

## Not implemented yet

- Fully reliable, independently verified end-to-end same-conversation message submission.
- Multi-provider API adapters for Claude, Gemini, Grok, DeepSeek, Qwen or other models.
- Multi-model critique/debate orchestration.
- Durable task queue and robust process recovery.
- Full context and task restoration after ChatGPT opens a new conversation.
- General Android tool registry or unrestricted device automation.

Do not treat any of these as completed merely because they appear in the architecture document.

## Security and privacy

Android Accessibility is a powerful permission. The service is intended to inspect the ChatGPT package only. The current prototype has a narrow action allowlist and does not provide general shell execution.

Future model-provider adapters must send only minimal task context, must not receive Android execution credentials, and must keep API secrets out of the APK, source repository, prompts and logs. Model output is untrusted input. Deterministic code, not AI agreement, must validate and authorize every device action. Never enable root, Shizuku or unrestricted shell access just to expand the prototype's capabilities.

You can pause monitoring in the app or disable the accessibility service in Android settings.

## Build

GitHub Actions builds a debug APK using JDK 17, Gradle 8.9 and Android SDK 35. The APK is debug-signed and intended for testing, not production distribution. A source commit alone is not a compiled APK.

## Target device

The intended test device is a Samsung Galaxy Tab A7 (SM-T505N) running Android 12. Its working hardware profile, compatibility constraints, and empirically tuned HERMES timing baseline are documented in [docs/device-profile-sm-t505n.md](docs/device-profile-sm-t505n.md). Physical-device behavior must still be confirmed by testing on the tablet.


## Diagnostic retention and storage safety (0.5.13–0.6.2)

- Routine diagnostic records expire after 7 days.
- Important failure/error/unconfirmed/interruption records are eligible to remain for up to 30 days.
- Accessibility event history is capped at 200 entries; action history is capped at 100 entries.
- Diagnostic text payloads are subject to a 1 MiB combined UTF-8 storage budget. Oldest history records are trimmed first if the budget is reached.
- Ordinary ChatGPT conversation text and accessibility-node text are not retained. Only explicit action markers and required pending-result verification text are transiently inspected.
- The app displays an approximate diagnostic storage estimate. It measures stored diagnostic string bytes, not exact Android XML/database overhead.
- Manual Clear Logs requires confirmation and removes diagnostic keys only. It preserves pending actions, processed-action IDs, monitoring state, and operational settings.
- Copy Logs does not clear or modify stored data.
