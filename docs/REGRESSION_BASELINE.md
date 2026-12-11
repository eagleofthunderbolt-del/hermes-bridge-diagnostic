# Odin regression baseline

Last updated: 2026-12-11
Baseline release under investigation: Odin 0.6.19 (versionCode 54)
Next candidate: Odin 0.6.20 (versionCode 55)

## Why this record exists

This file is the comparison point for future regressions. A CI pass, successful
APK publication, or plausible source change is not proof of physical-device behavior.
Keep each behavior's evidence and confidence separate.

## Device and build facts

- Device: Samsung Galaxy Tab A7, SM-T505N, Android 12 / API 31.
- Package: `org.hermes.bridge.v2`.
- Repository baseline commit: `f6076435f0e20c4cf9a595e69e52095f8d182591`.
- Odin 0.6.19 release tag: `odin-v0.6.19`.
- GitHub Actions run: #261, ID `48752519801`, completed successfully.
- Unit tests, APK build, manifest preparation, release publication, and artifact upload passed.
- APK SHA-256: `c98451561fd55acc459d990c72017dcf7b2dfd1552c870690ff1dbdcbe961c41`.

## Last known device evidence

### Confirmed working on 0.6.18

The user installed Odin 0.6.18. A recovery test for a pending `DEVICE_TIME`
action completed: the saved result was restored, sent, and verified; the pending
lock cleared. Diagnostics also showed the Accessibility Service connected and
monitoring RUNNING without opening Odin MainActivity after the update.

This is the latest positive end-to-end evidence recorded in the project history.
It does not prove every feature in 0.6.18 was working.

### Regression observed on 0.6.19

After installing 0.6.19 without opening Odin, an action request
(`DEVICE_TIME`, id `odin-live-delivery-test-006`) received no response.
A subsequent `DIAGNOSTICS` request (id `odin-post-update-diagnostics-007`)
also received no response. The user confirmed Accessibility was enabled.

No device-side diagnostic report was returned, so the actual failure stage is
not yet known. This does not prove whether Android reconnected the service,
whether ChatGPT emitted accessibility callbacks, whether the active root was
available, or whether action parsing failed.

## Source-level finding addressed in 0.6.20

In 0.6.19, the accessibility scan only added a text fragment to the action
parser's input when that individual node already contained the complete
`ODIN_ACTION:` or `HERMES_ACTION:` marker. Result-delivery verification had
been changed in 0.6.19 to handle result text split across nodes, but initial
action detection had no equivalent fallback.

If ChatGPT exposes an action marker over multiple accessibility nodes, Odin
can miss the request entirely and never enter the execution/send pipeline.
This is a plausible source-level failure mode consistent with the symptom,
not a proven root cause for the 0.6.19 device failure.

Odin 0.6.20 adds a bounded, transient reconstruction pass over visible,
non-editable accessibility text fragments. It recognizes only the existing
allowlisted action names and valid action IDs, then passes a canonical marker
to the existing parser. Ordinary text is not persisted. The complete-node
detection path remains unchanged.


The first 0.6.20 CI attempt exposed an ambiguity in the new parser test when
an optional target ID followed a fragment-split action ID. That attempt failed
at the unit-test gate and did not publish an APK. The parser was tightened to
preserve fragment boundaries, require an ID/target boundary, and search only
bounded adjacent-fragment windows before retrying the build.

## Regression invariants

Future changes must preserve all of the following:

1. Only deterministic, explicitly allowlisted action names may execute.
2. User drafts must never be overwritten, cleared, or silently replaced.
3. Results must be durably staged before composer mutation.
4. A pending result may be restored only into an empty composer or when the
   composer already contains that exact result.
5. A `SEND_ATTEMPTED` action with uncertain delivery must never be blindly resent.
6. Delivery is confirmed only when the composer is empty and the exact result is
   visible in the rendered conversation, excluding editable composer text.
7. Sending uses a positively labeled Send/Submit control; no coordinate guessing.
8. Context-limit handling must not automatically click Continue, navigate chats,
   or write into the old conversation.
9. Heartbeat remains disabled unless the user explicitly enables it.
10. After an app update, service reconnection and monitoring resumption must be
    verified independently from APK build success.
11. Do not modify unrelated working behavior without a demonstrated reason and
    a regression test.

## Required regression checks

- Action marker entirely contained in one accessibility node.
- Action marker split across nodes, including splits inside the marker prefix,
  tool name, and action ID.
- Unsupported tool names and incomplete IDs are rejected.
- Existing pending-result fragment verification remains passing.
- Existing safe recovery and user-draft preservation tests remain passing.
- Full Android unit-test task and APK build pass.
- Physical-device checks are recorded separately: service connection, action
  detection, execution, insertion, send, delivery verification, and pending-lock
  cleanup. Never mark these as passed without returned device evidence.

## Comparison protocol for future incidents

When a previously fixed issue returns:

1. Record the installed version, request ID, exact observed symptom, and device
   evidence before changing code.
2. Compare the current source against the last known working release and this
   document.
3. Identify the first failed stage in the action lifecycle.
4. Make the smallest change that addresses that stage.
5. Add a regression test that fails on the old implementation.
6. Run tests and build; wait for the exact workflow run to finish.
7. Record APK/release metadata and physical-device outcome separately.
8. If the physical test is unavailable or fails, keep the issue marked unresolved.
