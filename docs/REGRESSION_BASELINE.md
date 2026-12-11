# Odin regression baseline

Last updated: 2026-12-11
Baseline release under investigation: Odin 0.6.24 (versionCode 59)
Next candidate: Odin 0.6.25 (versionCode 60)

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


## 0.6.20 no-response follow-up and 0.6.21 diagnostic version identity

The user confirmed Odin 0.6.20 is installed and reported no response to
DIAGNOSTICS request `odin-post-0620-diagnostics-001`. No device-side report
was returned. The first failed action-lifecycle stage remains UNKNOWN.

Source inspection at commit `84304a66590e4ecc525c962ebd7784cf61b3cbcd`
establishes these conditional behaviors:

- The standard action path checks for a different pending action before
  executing a new DEVICE_TIME, DEVICE_STATUS, or DIAGNOSTICS action. If one
  exists, it records `ACTION_WAITING_FOR_PENDING_ACTION` and returns.
- The service's startup recovery handles `SETTING_DRAFT`; it does not clear
  a `SEND_ATTEMPTED` / `UNCERTAIN` action simply because the app was updated.
- Pending-action verification clears the record only when the composer is
  empty and the exact saved result is visible outside the composer.
- The prior 0.6.18 diagnostic report showed pending action
  `post-recovery-check-062` at `SEND_ATTEMPTED` / `UNCERTAIN`. Because the
  app uses the same application ID across these releases, persisted state is
  possible. However, its presence on the current 0.6.20 installation has NOT
  been confirmed. It is therefore a conditional explanation, not a diagnosis.
- The DIAGNOSTICS action itself uses the same standard pending-action gate;
  it does not bypass an existing pending record.

The 0.6.20 DIAGNOSTICS payload did not include installed app version metadata.
MainActivity also hardcoded 0.6.20 in its title and copied-log header.

Odin 0.6.21 adds a shared PackageManager-based version label containing the
installed `versionName` and `versionCode` to the DIAGNOSTICS response, the
MainActivity diagnostic summary/title, and copied diagnostic logs. Lookup
failure is reported as unknown rather than preventing diagnostics. This is
diagnostic observability only; it does not alter action detection, pending
recovery, sending, or delivery verification and is not claimed to fix the
no-response issue.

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


## Odin 0.6.22 candidate — read-only uncertain DIAGNOSTICS verification

Observed issue on installed 0.6.21: pending action `post-recovery-check-062`
remained at `SEND_ATTEMPTED` / `UNCERTAIN` with a durable 6,856-character
result. A physical-device guard probe confirmed that the existing
`CONFIRM_NOT_SENT` route correctly rejects DIAGNOSTICS because it is limited
to DEVICE_TIME. The original result's delivery state remained unknown.

Candidate change:
- Add a dedicated read-only verification branch only for a pending
  DIAGNOSTICS action at SEND_ATTEMPTED / UNCERTAIN with a non-empty saved result.
- Re-check the visible ChatGPT accessibility tree on accessibility events.
  Only visible, non-editable text fragments are considered; composer text is
  excluded.
- Search bounded adjacent fragments (maximum 128 fragments and 32,768
  normalized characters). Oversized accessibility trees fail closed.
- Clear the pending lock only when the composer is empty and the exact saved
  result is positively visible. Record ACTION_DIAGNOSTICS_DELIVERY_RECOVERED.
- If the result is absent or the composer is occupied, leave the pending record
  untouched, record at most one initial unresolved check, and never resend.
- Remove the one-time check flag only when the pending action is cleared.
- No changes to heartbeat, action allowlisting, composer insertion, send
  controls, update flow, or other pending-action recovery.

Automated tests added:
- `readOnlyDiagnosticsRecoveryRequiresExactUncertainPendingAction`
- `deliveryVerificationFailsClosedWhenAccessibilityFragmentCountExceedsBound`
- `deliveryVerificationFailsClosedWhenSavedPayloadExceedsBound`
- Existing split-fragment delivery verification and draft-preservation tests remain.

Physical-device verification is still required. This candidate does not prove
the old result is currently visible or that the full request/response lifecycle
works on the Samsung tablet.

## Odin 0.6.23 candidate — explicitly confirmed DIAGNOSTICS recovery

Observed issue:
- On installed 0.6.22, pending action `post-recovery-check-062` remains
  `DIAGNOSTICS` / `SEND_ATTEMPTED` / `UNCERTAIN`, with the saved 6,856-character
  result intact.
- The device report showed the composer empty and the pending action preserved.
- The user then explicitly confirmed the result was not delivered and asked to
  proceed with recovery.

Change:
- Extend the existing deterministic `CONFIRM_NOT_SENT` guard to accept only
  `DEVICE_TIME` or `DIAGNOSTICS`, still requiring exact target/pending ID match,
  `SEND_ATTEMPTED`, and `UNCERTAIN`.
- Reuse the existing safe recovery path: inspect the current composer, restore
  only into an empty composer or accept the exact saved result already there,
  preserve unrelated drafts, then schedule the existing labeled-send workflow.
- No automatic resend, no change to read-only delivery verification, no
  heartbeat changes, and no changes to other action types.
- Add tests for DIAGNOSTICS acceptance and rejection of mismatched IDs, tools,
  stages, verification states, and blank target IDs.
- Bump to Odin 0.6.23 / versionCode 58 only after related source/test/doc edits.

Device verification remains pending. This entry records the intended scoped
change and user confirmation, not a completed build or a successful resend.


## Odin 0.6.24 candidate — read-only staged updater APK diagnostics

Observed issue:
- Odin 0.6.23 diagnostics displayed an old 0.6.20 “downloaded and ready to install” status while the updater phase was POST_UPDATE_VERIFIED.
- Source inspection showed status text and phase are separate preferences; post-update recovery updates the phase but leaves the earlier status message unchanged.
- Device evidence did not establish whether the staged APK still existed or what package/version/checksum it contained.

Change:
- Add a read-only staged-update snapshot to MainActivity's diagnostic summary/copied logs and the DIAGNOSTICS action response.
- Report whether the recorded staged path matches Odin's canonical app-private `files/odin-update.apk`, whether that expected file exists, its size, recorded target version/name, stored SHA-256, freshly calculated SHA-256, checksum comparison, and APK archive package/version metadata.
- Inspect only the canonical app-private APK path. Never follow an arbitrary path from preferences.
- If the file is absent or inspection fails, report NOT_CHECKED/UNKNOWN and the exception class rather than guessing.
- The diagnostic path performs no network access and does not download, delete, install, or mutate updater preferences/files.
- Keep updater status and phase visible as separate values.

Tests:
- Add pure formatting tests for missing staged APK, matching checksum and metadata, checksum mismatch/metadata inspection failure, and invalid/missing hashes.
- CI runs the full Android unit-test task and APK build. Build success does not prove the staged APK state on the physical tablet.

Regression risks and scope:
- Additional SHA-256 file reading and PackageManager archive inspection occur when MainActivity diagnostics refresh or a DIAGNOSTICS action is built.
- No updater install/check/recovery logic, action allowlist, pending-action handling, composer/send pipeline, heartbeat, or monitoring lifecycle is changed.
- Physical-device verification remains required to establish the actual staged APK state.


## Odin 0.6.25 candidate — synchronize post-update status text

Confirmed source-level defect on 0.6.24:
- `recoverAfterUpdate()` advanced `updater_phase` to
  `POST_UPDATE_VERIFIED` but left the separate `updater_status` preference
  unchanged.
- `MainActivity.refreshDiagnostics()` displays both fields, so an obsolete
  “downloaded and ready to install” message could remain beside a verified
  installed-version phase.
- The device history records this exact stale wording. This is a status
  presentation defect, not proof that a staged APK still exists.

Candidate change:
- When the installed target version is positively detected, write the verified
  recovery message to `updater_status` together with the
  `POST_UPDATE_VERIFIED` phase.
- When recovery is already in `POST_UPDATE_VERIFIED`, normalize the status
  message to the verified state again.
- Do not delete staged APKs, clear staged metadata, change installation
  confirmation behavior, or alter service/action/send/heartbeat behavior.

Verification:
- Run the complete `:app:testDebugUnitTest` task and APK build in CI.
- Physical-device verification is still required after installing 0.6.25.
  Confirm the displayed status and phase agree, and separately inspect staged
  APK diagnostics. This change does not establish staged-file integrity or
  silent installation capability.


## Odin 0.6.26 candidate — guarded cleanup of obsolete staged APK

Observed device evidence on 0.6.25:
- Installed version is 0.6.25 / versionCode 60 and updater phase is
  POST_UPDATE_VERIFIED.
- Canonical staged APK is a valid 0.6.20 / versionCode 55 package with matching
  stored and actual SHA-256. The old file remains because installation copies
  the APK into PackageInstaller but the source updater never cleans it.

Change:
- After the installed target version is positively verified, inspect only the
  canonical app-private `files/odin-update.apk`.
- Delete it only when its recorded path is canonical, stored staged version is
  not newer than the installed version, archive package matches this app,
  archive version matches stored staged version, and stored/actual SHA-256
  values are valid and equal.
- If the canonical file is already missing, clear only its stale staged
  metadata once the recorded path and installed target checks pass.
- Preserve APK and metadata on any uncertain identity, version, checksum,
  inspection, or deletion result.
- Serialize staging and post-verification cleanup through one narrow lock.
- Cleanup is not run from the PackageInstaller success callback; it runs only
  from post-update recovery after installed-version verification.
- No changes to installer confirmation, monitoring/service lifecycle,
  action processing, pending recovery, sending, or heartbeat.

Tests:
- Add pure predicate tests for successful obsolete-file cleanup eligibility,
  missing-file metadata cleanup, unverified target, noncanonical path,
  package/version mismatch, checksum mismatch/invalid checksum, and a staged
  version newer than the installed app.
- CI must run the full Android unit-test task and APK build.

Evidence status:
- Source change is a candidate until CI completes and the independent reviewer
  inspects the exact diff.
- Physical-device verification is required after installing 0.6.26.


## 0.6.26 candidate CI and test follow-up

- The Android workflow now includes `pull_request` targeting `main` so future PRs can run the unit-test and APK-build gates.
- Release publication is explicitly limited to pushes on `main`; a pull-request run must not publish or overwrite a release.
- The current PR still needs a manual `workflow_dispatch` against its feature branch because GitHub evaluates pull-request workflow triggers from the base branch until this workflow change is merged.
- Cleanup deletion is now behind a pure `deleteStagedApkIfSafe` gate. Added tests proving a failed delete returns false (so caller retains metadata) and ineligible files never reach the deletion callback.
- Test suite now includes 9 focused tests. This is source/test coverage only until CI executes it.


## Odin 0.6.26 — guarded staged-APK cleanup verification update

Implementation head: `da10f7aa63a29dd2e52ed3232b40fdf80dca75de` on `fix/verified-staged-apk-cleanup-0626`.

Additional testability improvement:
- The cleanup operation now owns both the delete callback and the metadata-clear callback.
- Metadata clearing occurs only after all eligibility checks pass and, when the APK exists, deletion returns true.
- If the canonical APK is already missing, only stale metadata is cleared after the installed-target/path/version guards pass.
- Tests verify failed deletion leaves metadata untouched, ineligible cleanup invokes neither callback, successful deletion precedes metadata clearing, and a missing APK skips deletion but clears stale metadata.

CI evidence for this exact source head:
- GitHub Actions workflow `Odin Android APK`, run #276 / ID `48776240303`, event `workflow_dispatch`, terminal status `completed`, conclusion `success`.
- `:app:testDebugUnitTest`: PASS.
- `:app:assembleDebug`: PASS.
- Release-manifest preparation: PASS.
- CI artifact upload: PASS; release publication skipped as intended on the feature branch.
- Eleven focused test methods are present in `StagedApkCleanupTest`.

Artifact evidence:
- Artifact ID `16519386253`, ZIP size 888,626 bytes; local ZIP SHA-256 matches GitHub artifact digest `ec723576e9db656f95063274be83098414ba035ab5b37d7f21084bbd5a2f9634`.
- ZIP contains `odin-0.6.26.apk`, 896,211 bytes; APK SHA-256 `54e0c4fc8122f7f5bfe7621fb59020eb99fe4df1763f91e0210fbf59ca9ce1b7`.
- Parsed manifest confirms package `org.hermes.bridge.v2`, versionName `0.6.26`, versionCode `61`, and debuggable=true.
- Extracted APK v2 signer certificate SHA-256 fingerprint matches the CI stable keystore fingerprint recorded by the workflow.

Status:
- Automated unit tests and build are verified for the exact source head.
- APK artifact integrity, manifest identity, and signing-certificate identity are verified.
- No release was published and no merge occurred.
- Physical-device upgrade and actual staged-file cleanup behavior remain unverified. The candidate must remain unreleased until the tablet test is completed.

## Odin 0.6.27 candidate — reconcile late PackageInstaller failure status

Observed device evidence on installed 0.6.26 / versionCode 61:
- DIAGNOSTICS request `odin-post-0626-send-check-002` reported monitoring RUNNING, service enabled, and no pending action.
- The canonical staged APK still existed and was a valid 0.6.20 / code 55 APK. Stored and actual SHA-256 matched.
- Updater phase was `INSTALL_DECLINED_OR_FAILED` even though 0.6.26 was installed. Therefore the existing cleanup path did not run.
- Action history showed the first 0.6.26 DIAGNOSTICS result eventually reached `ACTION_SEND_VERIFIED` with composer empty and exact result visible. A retry was blocked by `DRAFT_MODIFIED_BY_USER`; the saved result was preserved. Do not weaken draft protection to reduce this delay.
- The second diagnostics snapshot ended at its own `ACTION_DETECTED` event; its own send events are outside that snapshot.

Source finding:
- `recoverAfterUpdate()` previously entered installed-version verification only for confirmation-pending/success phases. A persisted `INSTALL_DECLINED_OR_FAILED` phase returned before cleanup.
- The receiver records this failure phase for any non-success PackageInstaller callback. A callback arriving after package replacement is a plausible explanation, but actual callback timing/status is not proven by the device report.

Candidate change:
- Reconcile `INSTALL_DECLINED_OR_FAILED` only when PackageManager confirms installed versionCode >= the persisted target versionCode.
- Retry recovery immediately after recording a non-success receiver status, so a late callback can be reconciled. If the installed target is not reached or PackageManager inspection fails, retain the failure state.
- Preserve all existing staged-file guards: canonical path, matching app package, archive version, SHA-256, installed/target versions, successful deletion before metadata clearing.
- Add focused predicate tests for a matching installed target, target not reached, unrelated phase, and invalid target.
- No send/composer, heartbeat, or monitoring logic changes.

Verification status:
- Source commits: `05e55dc64583fb9b9923d1bd609e2680d2a4f5bc`, `c92f515796c6403312a111bc451bedba60d836bf`, `9641be3f3a6abe7fbf038a9b34822852122a09b8`.
- PR workflow run #279 / ID `48777930341` was IN_PROGRESS at last check; automated tests/build remain unverified.
- Candidate version bump, artifact verification, and physical-device verification are pending. Do not request installation until CI succeeds and the exact APK is verified.

### 0.6.27 candidate update

- Source/test head `9641be3f3a6abe7fbf038a9b34822852122a09b8` passed GitHub Actions PR run #279 / ID `48777930341`.
- `:app:testDebugUnitTest`, APK build, release-manifest preparation, and artifact upload succeeded; publication was skipped as expected for the feature branch.
- The successful run tested source before the version-only bump. It does not yet verify the final 0.6.27 APK identity.
- Candidate identity is now 0.6.27 / versionCode 62. A separate CI run for the bumped commit and its APK artifact must pass before requesting device installation.
- No release or merge has occurred; physical-device reconciliation/cleanup remains unverified.



## Odin 0.6.31 candidate — activate context continuation handoff

Observed physical-device outcome on 0.6.30:
- User confirmed Odin selected the exact "Continue in a new chat" control and ChatGPT opened a new chat, but Odin did not initiate the continuation conversation.
- No device diagnostics for this occurrence were supplied, so the observed user outcome is recorded without inventing event IDs or lower-level logs.

Source diagnosis:
- The 0.6.30 source contained a `resumePendingContextHandoff` implementation but did not invoke it from the accessibility update lifecycle.
- The context-control click path did not persist `context_handoff_pending`, the operational snapshot, accepted-click state, or click time. Consequently, the resume routine had no durable handoff state to consume.
- The no-control branch reset `context_continue_clicked` immediately after navigation, which could erase the one-shot transition state.

Candidate change:
- Persist a privacy-minimized Odin operational snapshot and a handoff barrier before the exact-label click.
- Persist accepted-click state and timestamp only after Accessibility reports the click accepted.
- Invoke the existing durable handoff routine on subsequent ChatGPT accessibility updates.
- Preserve the handoff barrier while the old control disappears and the new chat settles.
- Gate insertion on an accepted click, a 1.2-second settling interval, the Continue control being absent, the old action marker being absent, and the assistant not generating.
- Restore the continuation only into an empty composer (or accept the exact already-present continuation); preserve any unrelated user draft.
- Reuse the existing staged send pipeline, which checks exact composer content and a positively identified Send control, and verifies delivery before clearing pending state.
- The snapshot contains Odin operational state only. Ordinary ChatGPT transcript text is not copied. Therefore this does not promise a verbatim transfer of the previous conversation or the user's last natural-language prompt.

Tests added:
- `requiresAcceptedNavigationAndSettledNewChatBeforeInsert`
- `blocksHandoffWhileOldContextOrGenerationRemains`
- Existing exact-label, one-shot-click, send-selector, and staged-updater tests remain required.

Verification status:
- Source diagnosis is based on the checked-in 0.6.30 candidate code and the user's reported device outcome.
- CI and APK verification are pending. No physical-device test of this candidate has occurred.
