# HERMES Bridge Diagnostic (Milestone 1)

This is an early, read-only Android diagnostic for the HERMES project. Its sole purpose is to test whether Android Accessibility exposes visible text from the ChatGPT Android app on the target tablet.

## What this build does
- Watches accessibility events from the ChatGPT Android package only.
- Reads text and content descriptions exposed in the active accessibility tree.
- Shows the most recently captured text inside this diagnostic app.
- Stores that diagnostic text locally in the app's private SharedPreferences.

## What it does NOT do
- It does not click buttons, type, send messages, or submit anything.
- It does not execute shell commands or run arbitrary instructions.
- It does not make network requests or send captured text off the device.
- It does not read other apps' accessibility trees.

## Privacy and permission
Android Accessibility is a powerful permission. When enabled, this service can inspect text exposed by the ChatGPT app's accessibility tree. The code filters events to the ChatGPT package and saves the captured text locally. Do not enable it unless you are comfortable granting that access. You can disable it at any time in Android Accessibility Settings, or uninstall the app.

## Build
The GitHub Actions workflow builds a debug APK using JDK 17, Gradle 8.9, and Android SDK 35. The APK is unsigned beyond Android's standard debug signing and is for testing only.

## Test procedure
1. Download and install the debug APK from the GitHub Actions artifact.
2. Open HERMES Bridge Diagnostic and choose **Open Accessibility Settings**.
3. Enable **HERMES ChatGPT Read-only Diagnostic**.
4. Return to the ChatGPT app and open an ordinary conversation.
5. Return to HERMES Bridge Diagnostic and check whether text appears.
6. Repeat after scrolling to a different part of the conversation.

A successful read-only capture is only the first test. It does not prove that HERMES can reliably detect complete assistant responses or send results back into the same conversation. Those require separate, later milestones.

## Device requirements
Android 8.0 (API 26) or newer. The intended test device is Android 12. This project has not yet been tested on physical hardware.


## Build status
The APK is produced by the GitHub Actions workflow after a successful run. A source commit alone is not a compiled APK.
