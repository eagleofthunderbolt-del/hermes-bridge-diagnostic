# ChatGPT notification health monitor

Odin's notification listener is a narrow, optional signal source for ChatGPT health alerts.

## Permission and scope

- Android requires the user to explicitly enable Odin under Notification access / Device & app notifications.
- The listener accepts notifications only from package `com.openai.chatgpt`.
- It reads the notification title, text and expanded text in memory to classify a small set of explicit failure phrases.
- It does not save, log, forward or display the original notification text.
- It ignores notifications from every other app.
- Monitoring pause suppresses health alerts.
- Odin posts a local alert with a generic message and a five-minute same-category cooldown.

## What it can detect

The first implementation recognizes explicit phrases such as “something went wrong”, “network error”, “connection error”, “request timed out”, and “failed to generate”.

It does not infer failure from an ordinary notification, and it does not treat silence as proof of failure.

## Important limitation

ChatGPT may not publish an Android notification for every failed request, network interruption, stuck generation, or missing response. Therefore notification access alone cannot guarantee detection of a broken chat. It is a best-effort explicit-error signal, not a complete chat watchdog. A later accessibility-based watchdog can add visible in-app error detection and carefully bounded response-time checks without collecting conversation text.

## Device verification required

After installing a build containing this feature:

1. Open Android Settings and find Notification access (on Samsung Android 12, usually Settings → Apps → Special access → Notification access).
2. Enable Odin ChatGPT Notification Monitor.
3. Return to Odin and verify access is enabled in diagnostics.
4. Test with a genuine ChatGPT error notification if one occurs; do not intentionally disrupt connectivity or manufacture failures.
5. Confirm Odin displays a generic local alert and that no notification text is present in its diagnostic logs.

Build/test success alone does not prove Android grants the listener or that ChatGPT emits the expected notification on this device.
