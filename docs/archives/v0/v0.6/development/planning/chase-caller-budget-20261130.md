# Chase Offers Caller Budget

## Finding

The unchanged-source persistent native run records pageTamperingCannotForgeMissingRendererResources failing at ChaseOffersSourceTest.kt:250: two synthetic card reads are expected, but only one is recorded. This is an intermediate actual failure, not a final suite verdict. Its renderer/enrollment assertions are not reached, so this failure alone does not prove a security-admission failure. Preserve the original failing run and complete its collection before changing the frozen source.

The fixture supplies 60,000 ms to ChaseOffersSource.read. The source divides the remaining budget between active connections, then independently caps every connection at 30,000 ms. With one active connection, the caller's other 30,000 ms cannot be used. SyncManager already supplies 90,000 ms for discovery when automatic adding is enabled or 120,000 ms when it is disabled; its total Offers ceiling remains 120,000 ms. The fixed connection cap can therefore discard a caller-authorized share even when no other connection needs it.

The missing-renderer fixture deliberately exercises the existing renderer wait on each of two synthetic cards. The retained warm reproduction fails in 45.925 seconds, the cold reproduction passes in 23.201 seconds, and the previous complete passing baseline takes 33.052 seconds. Whole-method durations include cleanup and do not directly measure the instant of cancellation. The current rolling log no longer retains this test's start event. The budget mismatch is a concrete policy defect and a testable explanation for the missing second read; causality remains unproven until the correction passes the unchanged actual safeguard and relevant controls.

## Correction

Honor the already-supplied remaining budget divided by the remaining connection count. Keep monotonic deadlines, cancellation, the caller's overall ceiling, connection ordering and the existing minimum guard. Remove the hidden 30-second clamp rather than raise a numeric timeout. Preserve all renderer evidence, exact-card binding, native account checks, freshness and enrollment-admission rules. Do not change the two-card assertions or substitute a one-card test.

Use the smallest testable implementation: one internal pure budget calculation used by the existing connection loop, with focused policy cases for a single connection, multiple connections and recalculation from time actually remaining. First expose the current clamped calculation and prove the caller-budget expectations fail; then remove the clamp. The proving native case remains the existing two-card tampering test, accompanied by the corresponding legitimate-resource, missing-callback and deadline controls. No unrelated cursor, extraction or UI refactor is included.

construction-debt: At most one small budget function, its call site, focused budget tests and release evidence. No new scheduler, retry engine, source timer, permission surface or generic timing abstraction.

## Verification

1. Wait for the current independent worker's terminal result and retain its exact native cases, failure and source identity. Do not edit app or test inputs while it runs.
2. Apply official edit-preservation checks before existing-file changes. Verify source deadlines remain bounded by the unchanged caller budgets.
3. Record deterministic RED then GREEN for the budget policy. Keep the current failing native assertion and renderer/enrollment expectations unchanged.
4. Run the affected actual native safeguards on the verified owned emulator. No phone instrumentation and no blind full-suite retry. If the hypothesis is contradicted, preserve the failure and continue diagnosis.
5. Reconcile evidence reuse and remaining complete-candidate gates through the existing CI integration policy. A focused pass cannot replace required current complete qualification, coverage, Search, security, canonical report or installed-source acceptance. Search remains p95 <= 200 ms and the Benefits budget remains 120,000 ms.
6. Obtain fresh independent review for the completed behavioral correction before publication. Preserve the original Tier 3 counter and native approval records.

## Evidence

Current failure: reports/offers-dashboard-followup-20261127/persistent-native-tamper-failure-excerpt.json. Current test activity: persistent-native-live-activity-0531.json. Retained comparison XML: amex-offers-timeout-reproduction/native-results, amex-offers-cold-emulator-reproduction/native-results and complete-runtime-confirmed-offers-delta-reviewed/native-results. Production owners: sync/webview/ChaseOffersSource.kt, ChaseOffersDocument.kt:awaitInitialRenderer and sync/SyncManager.kt:runOffers. This sidecar proposes a correction; it grants no approval and claims no fix, passing native gate, installation, integration or release.

## Verified Checkpoint

The original producer is terminal FAIL after exit 124 at its unchanged 5400-second command limit, with zero final JUnit cases and no coverage. The original partial observations and assertion are preserved. The verified assigned emulator's unchanged original app PID and active test component establish ownership of the orphan after an installed-APK checksum probe times out; no checksum match is claimed. Only that owned synthetic test app is force-stopped, no data is wiped, and 213 partial files are retained.

The implementation now uses one internal pure fair-share calculation from the existing connection loop. RED retains the old clamp and produces two expected failures among three cases. GREEN removes only that clamp and passes all three. The cases assert literal caller-budget policy for one connection, multiple connections and actual time remaining; no expected result is derived using the implementation. Existing monotonic deadlines, cancellation, caller ceilings and native security assertions are unchanged.

All seven selected actual native source safeguards pass on the same warmed emulator without an emulator restart, including pageTamperingCannotForgeMissingRendererResources with its original two reads, UNKNOWN enrollment and RENDERER:2 expectations. The selected-card, multi-batch, legitimate renderer, missing callback, delayed renderer and wrong-account controls also pass. Existing ChaseOffersSourceTest.kt bytes remain d0f03ffb66b237164708418d11b911eae6433418e20c507068d37595847a9589. This scoped runtime proof is source 81715b3163267a67b2195797d81406443b1b602513a6a2985d233f5935ed5405; it is not full platform, source acceptance or release completion.

Six read-only review lenses cover both files and return no actionable findings. Their real considered/rejected candidates and the ordered consolidation are retained in chase-caller-budget/independent-review.json. The raw per-file baseline hash and aggregate candidate fingerprint are explicitly distinguished; the exact retained baseline reproduces the production diff. Current source/test hashes match the reviewed scope.

The native owner approval for the additional exact public source-fingerprint scanner exception is consumed as ANSWERED blocker 2 at 2026-11-30T05:50:01Z. It is separate from this runtime correction and adds no broader publication or scanner permission. No owner action is pending. Handbook freshness passes without regeneration. A hidden independent worker begins fresh full-local validation, followed by a same-settings owned cold restart and immediate complete native/coverage, Search, security and report checks. The host window remains 5400 seconds, all native assertions remain, and Search remains <=200 ms. No focused case is inserted between this cold boot and the whole native run. Full current qualification remains open.
