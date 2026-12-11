# ODIN Bridge Diagnostic Project Log

## Project identity
- Repository: `eagleofthunderbolt-del/oden-bridge-diagnostic`
- Default branch: `main`
- Purpose: Android-side ChatGPT bridge and diagnostics app.
- Separate from `odin-chat-bridge`, the user-reviewed cross-conversation text transfer project.

## Working rules
- Read this file and `docs/REGRESSION_BASELINE.md` before repository changes.
- After each work session, record intent, exact changes, evidence, tests, and remaining limitations here.
- Do not claim a build, test, installation, device behavior, or transfer succeeded without evidence.
- Preserve regression invariants documented in `docs/REGRESSION_BASELINE.md`.
- Distinguish source-level findings, CI evidence, and physical-device evidence.

## Work session: 2026-12-11

### Intent
Add a useful root README describing the existing project accurately, based on the checked-in source and regression documentation.

### Inspection
- Confirmed repository root previously had no README.md and no odin.md.
- Read `docs/REGRESSION_BASELINE.md`, which records Odin 0.6.25 / versionCode 60 as the current source candidate and documents the Tab A7 test baseline and regression invariants.
- Inspected `app/build.gradle.kts`, `AndroidManifest.xml`, accessibility service configuration, action marker parser, version helper, and GitHub Actions workflow.
- Confirmed CI runs JVM unit tests, assembles the debug APK, prepares update metadata, publishes a GitHub release, and uploads an Actions artifact.
- Confirmed the project declares an Accessibility Service and includes bounded, allowlisted action-marker parsing and staged-update diagnostics.

### Changes made
- Added root `README.md` with project purpose, source-configured version/platform details, feature overview, safety boundaries, repository layout, local build commands, CI/release process, device-verification checklist, and links to regression documentation.
- Added this project log to establish the requested read-before-change and record-after-work convention for this repository.
- No application source code or runtime behavior was changed.

### Verification
- GitHub accepted the README creation commit: `5eefb5d0ff8e0170a4565fbcbdc793927b9d3ece`.
- The README content was based on files inspected from the default branch.
- No build or tests were run because this change is documentation-only.
- No physical-device behavior is claimed.

### Remaining work
- Confirm the documentation commit's GitHub Actions result if a workflow was triggered.
- Future implementation changes must continue to update this log and the regression baseline when behavior or evidence changes.

## Work session: 2026-12-11 — ODIN/HERMES development methods

### Intent
Record the user's instruction to apply three existing engineering skill sets as working methods during ODIN/HERMES development, rather than installing them or merely recommending them.

### Working methods adopted
- **Ponytail:** use disciplined, minimal, maintainable engineering; prefer the smallest complete change and avoid unnecessary complexity.
- **Addy Osmani Agent Skills:** use structured planning, architecture, implementation, testing, security review, and code review as appropriate to the task.
- **Caveman:** keep context concise and task-relevant; reduce unnecessary token/context use; preserve only useful information and avoid bloated explanations or implementation.

### Application rules
- Apply these methods together when performing ODIN/HERMES engineering work.
- Treat them as development practices, not as permission to install software, add dependencies, or modify repositories automatically.
- Continue to follow this file and `docs/REGRESSION_BASELINE.md` before repository changes.
- Preserve the existing evidence standard: distinguish source inspection, automated test/CI results, and physical-device verification. Never claim success without the corresponding evidence.
- Ask the user for clarification when scope or intent is genuinely ambiguous; do not guess.

### Changes made
- Updated this external project log only.
- No skill repositories were installed, copied, or integrated.
- No application source code, build configuration, dependencies, or runtime behavior were changed.

### Verification
- Read the current `odin.md` and `docs/REGRESSION_BASELINE.md` before editing.
- This is a documentation-only update. No build, tests, or physical-device checks were run or required.

### Remaining limitations
- These methods are recorded as project working standards. This entry does not claim the upstream skill repositories are installed or that their contents have been vendored into this repository.

### CI follow-up verification
- Checked GitHub Actions run #291 (ID `48808583375`) for documentation commit `3378cd9f04153a68e5c76d60a8cc85b1170c5679`.
- Final run status: `completed`; conclusion: `success`.
- Build job completed successfully. The unit-test step, APK build step, release publication step, and artifact-upload step all report `success`.
- Uploaded artifact: `odin-android-apk`, artifact ID `16534734293`, size 885,123 bytes, SHA-256 `40c6294f679a4a1758412bcaab7127a2cfc204b7c7bc36fa2c5069c2578967e6`; artifact was not expired at verification time.
- This confirms CI tests/build and artifact publication only. No physical-device installation, service reconnection, or runtime regression test was performed in this follow-up.

## Work session: 2026-12-11 — Caveman memory policy

### Intent
Restructure the external project memory around Caveman-style high-signal context: retain what changes future decisions, discard repetition and low-value history, and keep the active project state easy to recover.

### Durable memory rules
1. **Keep decision-useful facts:** project identity, current versions/branches, user constraints, accepted decisions, regression invariants, unresolved blockers, and next actions.
2. **Compress history:** summarize completed work in a few lines; retain exact commit IDs, build IDs, version numbers, and test evidence only when they are useful for verification or recovery.
3. **No duplication:** update an existing fact or section instead of appending the same preference or status again.
4. **Separate certainty levels:** label facts as verified, source-derived, reported by user, inferred, or unknown. Never promote an inference into a confirmed diagnosis.
5. **Expire stale state:** when newer evidence supersedes a version, status, or plan, mark the old item historical and make the current state explicit.
6. **Preserve constraints:** keep explicit scope limits, safety boundaries, and do-not-change instructions visible until the user changes them or the task ends.
7. **Track open loops:** keep only unresolved tasks and the next concrete action in the active summary; move completed tasks into compact history.
8. **Minimize context load:** remove conversational filler, repeated explanations, speculative branches that were disproven, and details that do not affect future work.
9. **Read before acting, update after acting:** inspect this memory and the relevant source/baseline before changes; after work, record only the decision, change, evidence, and remaining limitation.
10. **Never fake continuity:** if a file, commit, test result, or device report cannot be rechecked, say so rather than relying on an unverified prior claim.

### Active project memory format
Keep the top-level active summary short and organize durable context under:
- Identity and repository boundaries.
- Current verified state.
- User constraints and working preferences.
- Regression invariants and safety boundaries.
- Open tasks / next action.
- Compact dated change log with evidence.

### Application to ODIN/HERMES
- Use Caveman to control context size and memory quality, not to omit necessary engineering reasoning, tests, or safety checks.
- Use Ponytail for minimal, maintainable implementation.
- Use Addy Osmani Agent Skills for structured planning, testing, security review, and code review.
- These methods are complementary and do not authorize automatic installation, dependency additions, or unrelated scope expansion.

### Changes made
- Added this durable memory policy to the external project log.
- No application code, build configuration, dependencies, or runtime behavior changed.

### Verification
- Read the current `odin.md` and `docs/REGRESSION_BASELINE.md` before editing.
- Documentation-only change; no build, tests, or physical-device checks were run or required.
