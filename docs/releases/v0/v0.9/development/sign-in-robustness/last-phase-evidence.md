# v0.9.0 Last-Phase Evidence: Sign-In Robustness

Plan: [v0.9.0-sign-in-robustness.md](../../plans/v0.9.0-sign-in-robustness.md), Phase 9 (T033 to T042). Worktree `C:/Users/BEDOURTHE/.worktrees/milestone/2026-12-15-v0.9.0-sign-in-robustness`, branch `feat/v0.9.0-sign-in-robustness`, integration base `271a931` (develop).

## Architecture refactor

Scan of the names the plan expected this release to leave unused (`rg` over `app/src/main`, Kotlin and JS):

| Name | Uses left | Disposition |
|---|---|---|
| `signInPermits`, `permits` (SyncManager) | 0 | Removed in Phase 4 (`SyncLanes`) |
| One-shot choice flags (`afterState.choseText`, `sentText`, `verificationSent` in `extract.js`) | 1 each (declaration only) | Removed in this phase; found by the convergence review after an earlier scan searched for the wrong names |
| `CHOOSE_TEXT` (`extract.js`) | 2 | Kept: still classifies code-page labels (texted versus emailed or authenticator) |
| `CODE_LOOKBACK_MS` (`LoginBridge`) | 2 | Kept: the 60 s lookback for a verification page resumed with nothing submitted here (Phase 2 decision) |
| `scheduledRun` (`AppContainer`, `KeepAlive`) | 4 | Kept: gates a visible sign-in without a context during the scheduled refresh |
| `probe` build type and `app/src/probe` | 0 (`build.gradle.kts` has no `probe`) | Deleted in Phase 6, never committed |

- Stale comment fixed: `BenefitsReadBudget.MAX_TOTAL_MS` said a long read "holds one of the two fetch permits"; it now names the long-read lane.
- Empty-directory scan: `find app docs scripts -type d -empty` (outside build output) found only `app/src/androidTest/java/com/bendourthe/milestone/ui/dashboard`, left by a deleted temporary screenshot test. It was removed, and the scan is now empty.
- No file moved, so there were no references to repair.

## Known-gaps reconciliation

All known-gaps files (`find docs -name known-gaps.md`):

| File | Status |
|---|---|
| `docs/archives/v0/v0.1` to `v0.3` | Closed or finalized, no open headings |
| `docs/archives/v0/v0.4` to `v0.8` | Finalized; each open item was migrated forward and is listed in the v0.9 file |
| `docs/releases/v0/v0.9/known-gaps.md` | In progress: 2 NI and 43 DF open, 1 resolved |

This release:

- **Resolved**: DF-40, long benefits reads holding a shared slot (Phase 4).
- **Added**:
  - DF-42: robot checks the page cannot see (Kasada, silent Turnstile).
  - DF-43: WebView can crash on erasing a profile that was never created.
  - DF-44: emailed codes are not read, by owner decision 6.1.
- **Updated with Phase 8 notes and still open**: DF-8 (G16 Hyatt), DF-11 (G12 Capital One), DF-12 (G14 Air Canada) and DF-17 (G22; three cases fixed, two out of scope). The plan closes them only with fixture evidence plus the owner's live result from 9.9.
- **Recorded risks**:
  - **Android 17 code text**: on the owner's phone (Android 17), an ordinary listener received a code-like test notification unhidden (Phase 6 evidence). Emailed codes are not read regardless.
  - **HIDDEN email issuers**: none. No program sends emailed codes to the owner, and the owner keeps mail notifications off (DF-44).
  - **D4 auto-push consequence**: an issuer that pushes an approval by itself can push while the user is away, at most 3 times per program per day and never between 22:00 and 07:00 (ADR-0012, Consequences).
- **G11** (texted-code reading off for a program that texts codes): the Retry dialog now suggests turning it on (Phase 7). Closing it waits for the owner's 9.9 result.
- **T034 reconciliation, 2026-12-20**: owner acceptance (9.9) added DF-45, the "Password refused" label on a pause from before v0.9.0. It closed no other item: no separate owner result was reported for G11, G12, G14, G16, G17 or G22, so DF-8, DF-11, DF-12 and DF-17 stay open. The v0.9 file now has 2 NI and 44 DF open, 1 resolved.

## Living docs architecture

- `docs/handbooks/sign-in-recovery.md`: three Step Detection rows corrected (several methods, app approval, robot check), and the "no automatic integration" sentence replaced. New sections cover verification methods and fallback, refusals and robot checks, app approval and presence, background re-sign-in, sign-in lanes, the Retry dialog, and browser swipes, each linking ADR-0012.
- `docs/handbooks/overview.md`: Room version 11 and its 10 to 11 migration, the `SyncLanes` and `BackgroundSignInPolicy` description in `sync`, `SignInMethodRouter` in `sync.mfa`, run-flow step 2 (lanes), and step 3 (the keep-alive may now type a password, per ADR-0012, superseding part of ADR-0005).
- `docs/decisions/`: ADR-0012 added and indexed; ADR-0004 and ADR-0005 carry their supersession notes.
- `python scripts/build_handbooks.py` rebuilt `docs/handbooks/html/overview.html`. `python scripts/validate.py --profile fast --quiet` printed `fast: PASS` (handbook freshness included).
- No `docs/testing/` or `docs/validation/` tree was created.

## Git-tree hygiene

`python ~/.nexus-hub/scripts/check_release_preconditions.py --branches --repo-settings` (report only, nothing deleted):

```
Branch hygiene (merged and idle, integration branch develop)
  KEEP worktree:.../2026-12-15-v0.9.0-sign-in-robustness no-merged-pr
  ... (62 lines in all)
  18 item(s) would be removed by cleanup_merged.py --apply; the rest are kept
  Reporting only -- nothing was deleted.
Repository settings
  NOTE: delete_branch_on_merge is DISABLED, so merged branches accumulate.
  Description drift: SKIPPED (no README declaration to compare against)
```

- Removal of the 18 merged branches is left to `cleanup_merged.py --apply` under the owner's approval.
- Older worktrees from v0.6 work remain, as the v0.8 close-out reported.

## CI/CD coverage

- **Pipeline unchanged since the v0.8.0 comparison**: `git diff --stat v0.8.0..HEAD -- .github scripts/validate.py scripts/tests build.gradle.kts app/build.gradle.kts settings.gradle.kts gradle/` shows only the v0.8.1 version bump in `app/build.gradle.kts` (`versionCode` 10 to 11, `versionName` 0.8.0 to 0.8.1, commit `fff1abd`). The per-field comparison in `docs/archives/v0/v0.8/development/v0.8.0-last-phase-evidence.md` (`## CI/CD coverage`) therefore still holds, all PASS. Its fields: profiles, events, runner, the aggregate `CI result` check, permissions, pinned actions, caching, concurrency, path scoping, retention, reports, deployment boundary, recovery.
- **This plan's additions**:
  - New JVM tests (for example `SyncLanesTest`, `BackgroundSignInPolicyTest`, `SyncManagerBackgroundSignInTest`, `PresenceGateTest`, `SwipeTrackerTest`, `SignInMethodRouterTest`, `SignInDeadlineTest`) run through `testDebugUnitTest` in the full profile.
  - New instrumented tests (`SwipeNavigationTest` and new `BridgeFixtureTest` cases) and synthetic fixtures run through the platform profile's `connectedDebugAndroidTest`; none is skipped by default.
  - The debug-only `DebugEndSessionReceiver` ships in debug builds only (Phase 5 manifest check).
- **No new command, dependency, environment variable, secret or artifact.** No pipeline file changed.
- **Installer parity**: one installer (the APK); the cross-installer parity check does not apply.

## Goal-vs-codebase review

An independent, read-only review agent re-read the plan Goal, the Success paragraph, D1 to D9 and ADR-0012, and inspected the code and tests without the progress documents.

- **Goal restated**: every program with a saved sign-in reconnects by itself after its session ends, in the foreground and from the keep-alive within its cap and quiet hours. It tries each offered verification method in a learned order with fallback, and no program's work times out another's. The user acts only for app approval (one tap), a refused password, a robot check, changed steps or email-only codes, each shown with Retry (a refused password keeps its prompt). The sign-in browser swipes back and forward.
- **Verdict per clause**:

| Clause | Verdict |
|---|---|
| Method inventory and fallback with limits | PASS (email: PASS via DF-44) |
| Learned method order | PASS |
| Pausable deadline | PASS |
| Keep-alive re-sign-in (once per session end, cap, quiet hours, never approval, interrupted) | PASS |
| Separate lanes and user priority | PASS |
| One-tap approval that survives leaving the app | PASS |
| Robot-check stop and pause | PASS (invisible checks: PASS via DF-42) |
| Retry dialog (D7) | PASS |
| Browser swipes (D8) | PASS |
| User runs join after the password was sent | PASS |
| Goal wording beyond these (emailed codes) | PASS via DF-44 |

- **Malformed or missing Goal**: no.
- **Defects the review found** (all non-blocking):
  1. A user Refresh that joined a background sign-in kept the keep-alive's quiet rule, so a timeout left no outcome on the tile. **Fixed**: `joinedVisibly` in `SyncManager` shows the result of a joined run. Test: `SyncManagerBackgroundSignInTest.aTimeoutAfterAUserJoinedShowsOnTheTileInsteadOfStayingQuiet`.
  2. The cap counts by local calendar day, while D3's wording says "per 24 hours". **Kept**: the owner's grill answer was "3 per day, none at night", and plan 5.2 specifies "today's count"; with quiet hours, at most 3 attempts fall between 07:00 and 22:00 of one day. Recorded here; no gap.
  3. `connect()` joining a cancelled background run could return an earlier run's stored result. **Fixed**: the stored result is cleared when a run starts. Test: `aConnectNeverReturnsAnEarlierRunsResultAfterTheJoinedRunIsCancelled`.
- The review found no path that submits a password twice and no background path that can choose app approval, and every test it opened exercises behavior.

## Full-suite testing and stabilization

All implementation tasks were complete before the long runs.

| Check | Command | Result |
|---|---|---|
| Local gate | `.\gradlew.bat -q testDebugUnitTest lintDebug assembleDebug assembleCapture compileDebugAndroidTestKotlin` | exit 0; 1,123 unit tests, 0 failures; 0 error-level lint findings (rerun after the Goal-review fixes) |
| Unit coverage | `.\gradlew.bat createDebugUnitTestCoverageReport` | lines 71.9% (v0.8.1: 71.8%), branches 53.3% (52.4%), instructions 61.7% (61.2%); no regression |
| Full device suite | `.\gradlew.bat :app:connectedDebugAndroidTest` on `emulator-5554` only (never the owner's phone) | 368 tests, 367 passed, 0 skipped |
| Device failure and fix | `SwipeNavigationTest.aRightSwipeMovesBackAndALeftSwipeMovesForwardOnlyAfterBack` timed out in the full run: its navigation swipe began near the page's slider, which correctly keeps the drag | Swipes moved to the heading (10% height) and the slider moved lower; the class then passed 3 runs of 3 |
| Rerun after the deep-pass fixes | local gate; `BridgeFixtureTest` full class on `emulator-5554` | exit 0; 1,128 unit tests, 0 failures, 0 lint errors; 73 device tests, 0 failures |
| Affected rerun after the Goal-review fixes | `BridgeFixtureTest#aKeepAliveReadOnASignInFormSignsInOnceAndTheNextRunReadsTheLiveSession`, `#aRefreshOverFixtureProgramsLogsEachStepsWaitAndWorkInsideItsBudget` | pass |
| Release manifest | merged `benchmark` (release-like) and `capture` manifests (Phase 5) | no debug receiver; no probe service anywhere (the probe was never committed) |

- **Reuse**: the full device suite's other 366 passing tests ran on the tree before the two `SyncManager` fixes. Those fixes touch only the join and stored-result bookkeeping, whose emulator users were rerun above.
- **Environment**: the emulator crashed twice today on low host memory (about 1.9 GB free, "Failed to find ColorBuffer"). Stopping the Gradle daemon freed about 9.6 GB, and a windowless start (`-no-window -gpu swiftshader_indirect`) has been stable since.

## Tier 3 deep pass

Runbook: `functional-verification` `references/deep-pass.md`. Revision: `e4e7cf3` plus the uncommitted Phase 9 tree (committed as the final commit); integration base `271a931` (develop).

**Blast-radius verdict: run.** Triggers in the diff:

- User-facing UI and text: the Retry dialog, swipes, the Approve tile, "Waiting to sign in", "Interrupted", and the Automatic sign-in dialog lines.
- Authentication and credentials: background re-sign-in, method fallback, presence.
- Persistence and migrations: Room 10 to 11, session-store generation fields.
- Manifests: `ApprovalSignInService`, and the debug-only `DebugEndSessionReceiver`.

**Feature inventory**: 22 features from Phases 1 to 8. All 22 were exercised at a real boundary; 0 are uncovered.

| Feature | Real boundary and evidence | Observed |
|---|---|---|
| Method inventory, settle, unknown step | `BridgeFixtureTest` (emulator, real WebView and `extract.js`) | pass |
| Robot-check stop and pause | `aHiddenSignInStopsAtTheFirstRobotCheck` and fixtures (emulator) | stop CHALLENGE, no typing |
| Router order, limits, another way, deny list | fixtures `approval-then-another-way-sms`, `this-wasnt-me-only-submit`, `late-option-inserted` (emulator); `SignInMethodRouterTest` | text chosen, deny controls never pressed |
| Code waits and fallback to another method | `sms-no-code-then-email-list`, `code-rejected` (emulator) | fallback; one submission on rejection |
| Pausable deadline | `SignInDeadlineTest`; `SyncManagerTest` stalled-issuer case | expiry at 180 s active |
| Learned method order | session and router tests | preferred first, recorded only after a balance |
| App approval wait, deny, expiry | `approval-wait-*`, `approval-denied` (emulator) | one push each, `APP_APPROVAL` succeeded |
| Approval survives leaving the app | `anApprovalOnAServiceOwnedDisplayCompletesAfterTheActivityStops` (emulator) | Success after ON_STOP |
| Presence and push limits | `PresenceGateTest` | 2-minute window, 10-minute gap, 3 per day |
| Approve tile and wait text | `DashboardScreenTest`; real app on the emulator (Phase 3) | button, then "Approve in your Amex app" |
| Lanes, user priority, no deadlock | `SyncLanesTest`; `aRefreshOverFixtureProgramsLogsEachStepsWaitAndWorkInsideItsBudget` (emulator) | `wait=64 work=5915`, and so on |
| "Waiting to sign in" | `SyncManagerTest`, `DashboardViewModelTest` | shown while queued |
| Keep-alive re-sign-in once per session end | `aKeepAliveReadOnASignInFormSignsInOnceAndTheNextRunReadsTheLiveSession` (emulator); `SyncManagerBackgroundSignInTest` | one `reason=KEEP_ALIVE signIn=true`, none on the next run |
| Cap, quiet hours, window, admission re-check | `BackgroundSignInPolicyTest`, `aSignInWhoseAdmissionFallsInQuietHoursNeverTypesThePassword` | refused, no typing |
| Interrupted | policy and SyncManager tests | "Interrupted" once, never retried |
| Join after the password was sent | three join tests plus a mutation check | one password fill |
| Debug END_SESSION receiver | shell broadcast on the installed debug app; merged manifests | handled; debug only, DUMP |
| Emailed-codes limit | real app dialog on the emulator (screenshot inspected) | limit text shown |
| Retry dialog per reason | `DashboardScreenTest` (8 reasons); screenshots | second line matches Continue |
| Read again without signing in | `retryAfterATimeoutReadsAgainWithoutSigningIn` | no sign-in |
| Browser swipes | `SwipeNavigationTest` (emulator, 3 runs of 3) | back, forward after back, slider kept, off during challenge |
| G22 refusals | four new fixtures (emulator) | REFUSED; standing text not refused; hung page delivered |

**Rendered surfaces**: Android Compose UI and an in-app WebView, not shipped HTML. The browser delegates and the HTML detector are NOT APPLICABLE (format: native Android views). Instead, screenshots of the Retry tile, the robot-check dialog and the Automatic sign-in dialog were captured on the emulator and inspected. Measured contrast: Retry label 3.0:1, which failed and was fixed to 8.35:1; tile title 5.02:1.

**Adversarial verifier** (independent read-only agent, `adversarial-verifier` skill), with five confirmed findings:

1. **Blocking**: a second Approve start (a double-tap, or another program while one approval ran) returned before `startForeground`, so Android would end the app. **Fixed** in `ApprovalSignInService` (`startForeground` first); test `ApprovalSignInServiceTest`. The fixed build was reinstalled on the owner's phone the same afternoon.
2. **Non-blocking**: the scheduled refresh signs in without the keep-alive limits. **Intended**: ADR-0005's 2026-11-11 rule for the scheduled refresh stands, and ADR-0012's limits are written for the keep-alive. The scheduled run still never chooses app approval. Recorded, no change.
3. **Non-blocking**: quiet hours and the run window were checked before the lane wait. **Fixed**: `BackgroundSignInPolicy.stillAllowedAtAdmission` re-checks inside the lane, and a late sign-in never types. Tests `aSignInThatReachesItsLaneInQuietHoursIsRefusedAndLeftForALaterRun`, `aSignInWhoseAdmissionFallsInQuietHoursNeverTypesThePassword`.
4. **Non-blocking**: hitting the daily cap used up that session end permanently. **Fixed**: a capped or late claim stays usable on a later run (updated cap test).
5. **Non-blocking**: the deny list missed account-changing controls ("Stop text messages", "Update phone for text messages"). **Fixed**: `CONTROL_DENY` adds stop, opt out, unsubscribe, remove, delete, update, change, edit, disable and turn off; a Node check shows those denied and real method choices still allowed.

Attacks that held:

- the debug receiver's reach;
- other exported components;
- double password submission;
- refusal-regex backtracking;
- a history-move refill (visible sign-in never fills);
- background approval without a tap;
- `SyncLanes` lock order and cancellation;
- swipe script tampering (can only suppress a swipe).

**Implementation convergence** (independent read-only agent, `implementation-convergence` skill): every Phase 1 to 8 sub-task is implemented, divergent-recorded or deferred-recorded, with no critical or high gap. Three unrecorded items, each handled:

1. ADR-0004's ADR-0012 note was removed in Phase 6 on purpose; the reversal is now recorded in the Phase 6 history.
2. Inbox tests for a late code from an earlier attempt and a code from another source were added to `OneTimeCodeInboxTest`. The inbox uses a since-time rather than a per-wait token, with equivalent behavior.
3. The unused `extract.js` flags `choseText`, `sentText` and `verificationSent` were removed. `scheduledRun` and `CODE_LOOKBACK_MS` are kept with reasons (see Architecture refactor).

**Goal-vs-plan sufficiency**:

| Question | Answer | Evidence | Change needed now | Owner |
|---|---|---|---|---|
| 1. What did implementing teach that the plan did not know? | Long-read scheduling must stay concurrent (2 slots, no program lock); WebView overscroll is not a reliable swipe signal; implicit broadcasts do not reach manifest receivers; WebView can crash on a never-created profile | Phase 4, 7, 5 histories; DF-43 | None beyond the recorded deltas | done |
| 2. What did the plan assume that turned out false? | That the email decision would hinge on Android hiding codes; it hinged on the owner's notifications being off. That the plan's own lane order was safe for long reads | Phase 6 evidence; Phase 4 delta | None | done |
| 3. What would a Goal reader expect that no phase delivered? | Emailed codes read automatically | DF-44 (owner decision) | None | owner |
| 4. What did the maintainer ask that no task captured? | None found: the requirement (no manual sign-in steps, multi-method fallback, Retry, swipes) maps to Phases 2, 3, 5, 7 | plan Goal; signin-robustness requirement | None | - |

**fix_rerun_cycles_used: 1** (the adversarial and convergence fixes in one cycle). Reruns after the cycle:

- local gate: 1,128 unit tests, 0 failures, 0 lint errors;
- `BridgeFixtureTest` full class on the emulator;
- the fixed build reinstalled on the owner's phone (no crash; sign-ins kept).

**NOT COVERED**: live issuer behavior for G12, G14 and G16 (owner device window, 9.9); emailed codes (DF-44).

**Residual known gaps**: DF-8, DF-11, DF-12, DF-17, DF-42, DF-43, DF-44 (owner: MileStone maintainer; next steps in the ledger).

**Environments**: `milestone_api36` emulator (API 36, windowless, software GPU); JVM (Robolectric SDK 35); the owner's Pixel on Android 17 (install and launch checks only, until 9.9 completes).

**Gate disposition**: GO for publication once 9.9 reports no blocking regression. The deep pass found one blocking defect, which was fixed and rerun.

## Human testing (owner acceptance, 72 hours)

Started 2026-12-16 about 13:00 on the owner's phone (Pixel, Android 17, by USB), with the owner's approval ("Install now, test 72 h").

- **Baseline** from the v0.8.0 debug build's `no_backup/diagnostics.log` (read with `run-as`; counts only, nothing else read), 2026-12-16 00:34 to 12:57:
  - sign-ins completed: 0;
  - sign-in stops: 0;
  - keep-alive misses: 315;
  - session reads that landed signed out: 290.
- **Install**: `adb install -r app-debug.apk` returned `Success`; versionCode 10 to 11, same debug key, data kept. It was reinstalled the same afternoon with the Approve-crash fix from the deep pass (again `Success`, no crash, 10 sign-ins kept).
- **First open**: no crash, no Room migration error (10 to 11). Saved sign-ins kept: 10 (8 active, 2 paused, as before).
- **Owner checklist** (reported without codes, balances or passwords):
  1. Each evening, every tile's state.
  2. Any robot check seen.
  3. Approve sign-in on Amex, approved in the Amex app.
  4. Texted-code reading on for a program that texts codes, then Refresh (G11).
  5. Retry, then Cancel, then Continue on a stopped tile.
  6. Swipe back and forward in the sign-in browser on a multi-page site.
- Emailed codes are not tested: they are not read (DF-44).
- **Collection after 72 hours**: per program, from the diagnostics log:
  - keep-alive sign-ins attempted and allowed;
  - method switches (`methods=`, `method=`);
  - CHALLENGE and UNFINISHED stops;
  - Interrupted;
  - `wait=` and `work=` lines;
  - all compared with the baseline and the plan's Success paragraph.
  - G12 (Capital One), G14 (Air Canada) and G16 (Hyatt) also need their lines from this window.

- **Interim report, 2026-12-17 about 10:00** (owner, plus the log copied at 09:58 to `C:/Users/BEDOURTHE/.worktrees/milestone/phone-diagnostics/2026-12-17-0958.log`, outside the repository):
  - **Refresh on open**: opening the app at 09:53 ran `Refresh ON_START: united` and signed in United, Chase and Amex (all `outcome=success`). This is the v0.8.1 open-time catch-up that v0.9.0 keeps; v0.10.0 Phase 1 removes it (ADR-0013). Not a v0.9.0 regression.
  - **Capital One (G17)**: paused before v0.9.0 (`blocked=true`, shown as Retry). The owner's Retry ran a headless sign-in that filled the username and password and stopped `UNFINISHED` after 25 s with error markers `0,0,0,0,0,1` (one non-password box marked invalid) and the form still up. Typing the same sign-in in the visible browser connected at once. Capital One still does not accept the typed username; the cause is unknown.
  - **Hilton**: paused before v0.9.0 and shown as "Password refused". A tap signed it in with no manual step (09:57, `outcome=success`). The pause had no recorded reason, and `LoyaltyAccount.pauseReason` reads such a legacy pause as REFUSED by design (plan 1.3, "legacy blocks read as refused"), so the tile showed a refusal that was never observed. The cautious behavior (no automatic retype) is right; the label is not. Candidate for T034: label a reason-less legacy pause "Sign-in paused" instead of "Password refused". It occurs once per program after the upgrade, and Hilton's is now cleared.
  - **Notification icon**: the owner finds it unreadable; replaced by a plain stone in v0.10.0 (`0161ca3`).
  - **Log window**: `diagnostics.log` keeps only its newest 512 KB, about 7 hours here (03:12 to 09:58), so the 72-hour collection needs a copy at each USB connection, not one at the end. Earlier lines, including the stops that paused Capital One and Hilton, are already gone.
- **Interim report, 2026-12-17 evening** (owner, no log copy): opening the app still started the open-time refresh (expected on the v0.9.0 build; v0.10.0 removes it under ADR-0013). Amex signed in by itself. No program showed "Password refused" or Retry.

Result: **accepted by the owner on 2026-12-20** ("I think we're ready to publish. You have my approval"), after phone use from 2026-12-16 to 2026-12-20, alongside the v0.10.0 test builds. During that time the phone's automatic sign-ins finished on their own (for example Amex and Chase, `outcome=success`, 2026-12-19 and 2026-12-20). The window did not settle the following, which stay open:
- G17 Capital One: the typed username is still not accepted by the hidden sign-in (DF-11).
- G12, G14, G16 and G22: no separate owner result was reported, so DF-8, DF-11, DF-12 and DF-17 stay open.
- Approve sign-in (checklist item 3), texted-code reading (item 4) and the swipe gestures (item 6): no separate owner report.
- The Hilton "Password refused" label for a pause from before v0.9.0: new DF-45.
- The 72-hour log collection was not made: the log keeps only about 7 hours (see the interim report).

## Publication and integration

- Full local profile before the push: `python scripts/validate.py --profile full` returned `full: PASS` (all 7 groups; a first run timed out on the Gitleaks positive control in Docker and passed on rerun).
- Owner approval: "I think we're ready to publish. You have my approval" (2026-12-20).
- Pushed once: `feat/v0.9.0-sign-in-robustness` at `d0a28ac`; pull request #58 into `develop`.
- Required checks on the merge result: `Change scope and fast validation` pass (10 s), `Repository validation` pass (1 h 6 min 35 s, full profile plus the Android runtime profile on a fresh CI emulator), `CI result` pass (4 s).
- Merged 2026-12-21 with a merge commit: `314b19c`.
