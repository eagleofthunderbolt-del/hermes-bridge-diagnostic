# Target Device Profile: Samsung Galaxy Tab A7 (SM-T505N)

This is the HERMES project's reference hardware profile. Use it when building, tuning, testing, or debugging HERMES for the user's tablet.

## Device baseline

- Model: Samsung Galaxy Tab A7, model identifier SM-T505N
- Android: 12 (API 31)
- SoC: Qualcomm Snapdragon 662
- CPU: 8-core, up to approximately 2.0 GHz
- RAM: 3 GB LPDDR4X
- GPU: Adreno 610
- Storage: eMMC
- Display family: 2000 x 1200

Treat these specifications as a working device profile, not as a live hardware probe. Exact regional configurations and installed firmware can differ.

## HERMES performance and UI timing profile

The tablet has modest memory and storage bandwidth by current standards. Keep the Android service lightweight and avoid unnecessary polling, large in-memory histories, and expensive accessibility-tree traversals.

Observed HERMES UI behavior:
- 0.5.3 successfully executed DEVICE_TIME and returned results into the ChatGPT conversation in two tests.
- The user reported the automatic send delay felt long, around 10 seconds.
- 0.5.4 used 100 ms scheduling delays; the user reported the tablet/UI seemed not to have enough time to settle and observed the action after a couple of seconds, with manual interaction during that test.
- 0.5.5 therefore uses a conservative 1,200 ms UI-settling/recovery delay and a 750 ms retry throttle.

These are empirically chosen starting values, not hardware-derived constants. Do not reduce them solely because the CPU can execute code quickly. Accessibility callbacks, ChatGPT rendering, keyboard/composer state, and Android scheduling determine when the UI is ready.

## Build and tuning rules

1. Keep this tablet as the primary compatibility target unless the user specifies another device.
2. Preserve Android 12 / API 31 compatibility; the app's minimum SDK remains 26 and target SDK currently 32.
3. Prefer event-driven accessibility handling over tight polling.
4. Keep retries bounded, throttled, and idempotent. Never send duplicate messages merely to compensate for slow UI updates.
5. Before changing send timing, inspect HERMES action logs and distinguish insertion time, callback time, send-attempt time, and confirmed delivery time.
6. Tune timing from repeatable on-device tests. Change one timing parameter at a time and retain a safe fallback.
7. Do not assume a send succeeded merely because text was inserted into the composer. Require observable confirmation.
8. Avoid asking the user to uninstall the working app unless necessary; account for local settings and logs before any package replacement.

## Current timing baseline

For HERMES 0.5.5:
- UI settling / recovery delay: 1,200 ms
- Retry throttle: 750 ms

Re-evaluate these values only with fresh device test evidence.
