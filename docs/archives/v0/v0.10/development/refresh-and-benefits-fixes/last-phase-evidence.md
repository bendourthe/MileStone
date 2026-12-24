# Last-Phase Evidence: Refresh Scope, Refresh Banner, and Details

Plan: `docs/releases/v0/v0.10/plans/v0.10.0-refresh-and-benefits-fixes.md`, Phase 6 (T024 to T033).

Branch `feat/v0.10.0-refresh-and-benefits-fixes`, worktree `C:/Users/BEDOURTHE/.worktrees/milestone/2026-12-16-v0.10.0-refresh-and-benefits-fixes`, built on the v0.9.0 branch head `3f736b1` (v0.9.0 is not merged yet, so this branch publishes after it).

## Architecture refactor

Scope: this plan's write paths (`git diff --name-only 3f736b1..HEAD`, 44 changed Kotlin files under `app/src/main`).

Named candidates from the plan, counted with `grep -rlw <name> app/src/main`:

| Name | Files in `app/src/main` | Disposition |
|---|---|---|
| `refreshOffersAll` | 0 | Removed in Phase 1 |
| `ON_START` | 0 | Removed in Phase 1 (`RefreshReason` is `MANUAL`, `KEEP_ALIVE`, `SCHEDULED`) |
| `ExpandableOfferTile` | 0 | Renamed to `OfferTile` in Phase 4 |
| `refreshOffersOnOpen` | 1 (a comment in `DataStoreSettingsRepository.kt`) | Kept: the comment explains why the old key stays unread in existing stores |
| `benefitsInterrupted`, `offersInterrupted`, `resumeBenefits` | 1 (`SyncManager.kt`) | Kept: still live. A Benefits read started on the activity's window (after a sign-in the user watched) is cancelled by `cancelHeadless` when MileStone leaves the screen, and `refreshAll` starts it again |

Unreferenced-member scan: a script listed every `private` or `internal` `fun`/`val`/`var` in the 44 files and counted references (private: same file; internal: all of `app/src/main`). Output: `UNUSED? SyncManager.kt internal fun refreshServiceOffers`. Its only callers were 7 calls in `SyncManagerOffersTest`; Phase 2 routed production page refreshes through `refreshServicePage`. Removed, and the 7 calls now use `refreshServicePage(RefreshPage.OFFERS, ...)`, which runs the same `refreshPage` code. `SyncManagerOffersTest` passes.

Dead dashboard parameter (gap DF-2): `DashboardViewModel.recoveringOnOpen` was never fed and always read false. Removed with its slot in the tile flow and both tile conditions; with the flow always false those conditions already reduced to their other parts, so tiles do not change. Dashboard unit tests pass.

Docs tree: `find . -type d -empty` (outside `.git`) lists only ignored build output (`.kotlin/sessions`, `reports/coverage`, `reports/junit`, `searchBenchmark/build/...`; `git check-ignore` matches `.gitignore` lines 24, 30 and 39). The v0.10 tree holds only the plan, the gap ledger, five phase histories and the phase evidence files.

## Known-gaps reconciliation

`docs/releases/v0/v0.10/known-gaps.md` after this phase: 10 open, 2 resolved. After the gap closures of 2026-12-17 (`## Gap closures after review`): 7 open, 5 resolved.

| Item | Disposition |
|---|---|
| QG-1 to QG-4 (device checks of Phases 2 to 5) | Open; closed by the owner testing in 6.9 (`## Human testing`) |
| DF-1 (automatic Offers reads keep the activity host) | Deferred at this phase (giving `runOffers` an automatic mode on a service host changes how scheduled Offers reads run). Resolved after it, 2026-12-17 (`## Gap closures after review`) |
| DF-2 (dead `recoveringOnOpen`) | Resolved in 6.1 (above) |
| DF-4 (Search opens the card page) | Resolved by owner decision, 2026-12-17: keep the card page |
| DF-3, DF-5, DF-6, MT-1, MT-2 | Opened by the Tier 3 deep pass, the Goal review and the device runs (below): findings not fixed in this phase, each with a reason and next step. DF-3 and MT-1 resolved 2026-12-17; DF-5 and DF-6 wait for the owner's live Benefits refresh (QG-4); MT-2 waits for a stack trace |

Issuers without terms: Amex and Chase, the only programs with Benefits, both publish benefit terms, so no gap is needed for benefit terms. The share of Amex and Chase offers with terms is measured in QG-3.

The v0.9 ledger (`docs/releases/v0/v0.9/known-gaps.md`, 44 open) stays in the v0.9.0 branch until v0.9.0 is released; this branch does not edit it, so the two releases do not conflict. Its open items are carried forward when v0.9 closes.

## Living docs architecture

Changed:

- `docs/handbooks/overview.md`: Room version 12 and the `benefit_terms` table; refresh reasons without `ON_START`; app open does only local work except one catch-up per schedule period (`SyncRunLog`); page scopes; `ManualPageRefreshService`; the Continue / Start over / Not now prompt; pause lifting by page; Offers read only by an Offers refresh, a card-match refresh and the scheduled refresh (the "Refresh offers when app opens" paragraph is gone); when Amex and Chase Benefits reads run; the two-row banner with its exact stage wording; the details screens; the terms tier; `BenefitTermsReader`; instrumented test coverage.
- `docs/handbooks/sign-in-recovery.md`: "Startup Selection" replaced by "Opening the App" (no sign-in or retry on open, one catch-up); flow-update release applied to the next scheduled or manual run; who lifts a pause.
- `docs/handbooks/benefits-reader.md`: when the reads run; a new "Benefit Terms" section (per-product Amex page, Chase panels, read rules, log lines).
- `docs/handbooks/_sources/overview/model.json`: the new section mapped to the "Read Deadline" slide with one point; the "Program Refresh" slide's points replaced (they said the keep-alive never types passwords, untrue since v0.9.0); the deadline lede now gives the card-count sizing.

Checks:

| Check | Command | Result |
|---|---|---|
| HTML build | `python scripts/build_handbooks.py` | first run: `Handbook build failed: Source/slide coverage differs: ['benefits-benefit-terms']`; after the slide mapping: `Built docs/handbooks/html/overview.html` |
| Rendered handbook | `python scripts/check_handbook_render.py --out <scratch>` | `"status": "pass", "checks": 2663, "finding_count": 0`; slides 2 and 5 viewed at 1000x900 |
| Links and repository boundaries | `python scripts/validate.py --profile fast --quiet` | `fast: PASS` |

ADR-0013 links in the handbooks resolve (the fast profile checks Markdown links).

## Git-tree hygiene

`python ~/.nexus-hub/scripts/check_release_preconditions.py --branches --repo-settings`, reporting only:

```text
  18 item(s) would be removed by cleanup_merged.py --apply; the rest are kept
  Reporting only -- nothing was deleted.
Repository settings
  NOTE: delete_branch_on_merge is DISABLED, so merged branches accumulate.
  Description drift: SKIPPED (no README declaration to compare against)
```

35 items kept (worktrees with no merged pull request, dirty or checked-out branches, `main` and `develop`), 18 removable merged branches. Nothing was removed; removal needs `cleanup_merged.py --apply` under an approval, and enabling `delete_branch_on_merge` is the owner's GitHub setting.

## CI/CD coverage

Pipeline files changed by this plan: none (`git diff --stat 3f736b1..HEAD -- .github scripts` is empty).

| Field | `.github/workflows/ci.yml` | Result |
|---|---|---|
| Trigger | `pull_request` only | Matches the plan lifecycle: no CI per phase, the integration pull request is the first remote run and tests the merge result |
| Concurrency | `ci-<workflow>-<pr>`, `cancel-in-progress: true` | A re-push cancels the stale run |
| Permissions | `contents: read`; checkout with `persist-credentials: false` | Least privilege |
| Action pinning | Actions pinned by commit SHA | Pinned |
| Path scope | `scope` job skips the Android job when only history, plan, DEVLOG or todos files change | This plan changes code, so the Android job runs |
| Local parity | Jobs call `scripts/validate.py --profile fast`, `full` and `platform`, the same profiles run locally in 6.8 | Same commands |
| New tests | Unit tests run in `testDebugUnitTest`; instrumented tests (including `BenefitTermsFixtureTest`) in `connectedDebugAndroidTest` (platform profile) | Covered by existing tasks |
| New schema | `app/schemas/.../12.json`; the full profile's `@schema` step fails when `app/schemas` differs from the committed files after a build | Covered |
| Search timing | Platform profile excludes the debug `SearchLatencyTest` and measures the optimized build (`@optimized-search`) | Unchanged |
| Timeouts | Android job 120 min; platform step 7,200 s | Unchanged; the local device-profile time is under `## Full-suite testing and stabilization` |
| Caching | Gradle cache, read-only for forks | Unchanged |

Installer parity: MileStone ships one installer (the APK), so the cross-installer parity gate is a no-op.

## Tier 3 deep pass

Procedure: `functional-verification` `references/deep-pass.md`. Revision under review: the branch head after the Phase 5 commit `dae7983` plus the Phase 6 changes in this commit. Integration base: `3f736b1` (v0.9.0 branch head).

**Blast-radius verdict**: run. Positive triggers: user-facing UI (`ui/benefits`, `ui/offers`, `ui/components/PageRefresh.kt`, `ui/settings`), schema and migration (`MileStoneDatabase` version 12, `app/schemas/.../12.json`), persistence (`SyncRunLog`, `PendingPageRefresh`), the page script (`app/src/main/assets/extract.js`) and the bridge validation boundary (`BridgeProtocol.kt`), and generated HTML (`docs/handbooks/html/overview.html`).

### Feature inventory

| Feature | Source | Real boundary | Observed result | Evidence |
|---|---|---|---|---|
| Open contacts no issuer except one catch-up per period | Phase 1 | Debug APK installed on `emulator-5554`, launched three times | Open 1 (fresh install, no claim): `Refresh SCHEDULED: none`; open 2 after Home and open 3 after `am force-stop`: no `MileStoneSync`, `MileStoneBenefits`, `MileStoneSignIn` or `MileStoneOffers` line | logcat in the session scratch folder |
| "Refresh offers on open" setting removed | Phase 1 | Settings screen on the emulator | Offers group shows only "Automatically add offers" | screenshot `settings.png` |
| Automatic refresh description | Phase 1 | Settings screen on the emulator | **Finding**: it said "A program that failed tries again each time you open MileStone." Fixed (below) | screenshot `settings.png` |
| One scheduled run per period, clock rules | Phase 1 | `SyncRunLogTest` (JVM) | pass, including the new far-future claim case | unit XML |
| Page scope, shared sign-in, Stop | Phase 2 | `ScopedPageRefreshTest`, `PagePausesTest` (JVM) | pass | unit XML |
| Page refresh continues after leaving; resume prompt | Phase 2 | `ScopedPageRefreshTest`, `PendingPageRefreshTest` (JVM), `ManualOffersRefreshHostTest` (device) | pass; live leave and force-stop are QG-1 | unit and device XML |
| Two-row banner, per-card bar | Phase 3 | `PageRefreshBannerTest` (device, 360 dp), `CardTallyTest`, `BenefitsCardTallyTest` | pass; live Amex and Chase are QG-2 | device XML |
| Benefit and offer details from every entry point | Phase 4 | `BenefitsCategoryNavigationTest`, `OffersNavigationTest` (device) | pass; Search opens the card page (DF-4) | device XML |
| Terms read, stored, shown; Load terms now | Phase 5 | `BenefitTermsFixtureTest`, `ChaseBenefitsFixtureTest`, `HeadlessSyncFixtureTest` (device, real `extract.js` in WebView), `BenefitDetailsScreenTest`, `MigrationTest` | pass; live issuer pages are QG-4 | device and unit XML |
| Handbook HTML | Phase 6 | `check_handbook_render.py` (headless browser) | `pass`, 2,663 checks, 0 findings; slides 2 and 5 viewed | render report |

Inventory: 10 rows, 10 exercised, 4 live-issuer parts not covered on a device (QG-1 to QG-4: the emulator has no signed-in program and the owner's phone is in the v0.9.0 test).

Rendered-surface delegates: the Android screens are not HTML, so `browser-testing-with-devtools` and the HTML defect detector are not applicable to them; screenshots from the emulator were inspected instead. The handbook HTML ran through the repository's own render check above.

### Adversarial pass

`adversarial-reviewer` on `git diff 3f736b1..HEAD`: 8 findings (2 P2, 6 P3). It also checked these surfaces and found nothing: off-origin terms URLs, clicks on Enroll or Activate, nonces, message bounds, card numbers in stored terms, logs, the migration and cascade, the resume record, and the service's exported state.

| Finding | Severity | Disposition |
|---|---|---|
| A claim made under a clock months ahead blocks scheduled refreshes until real time catches up (`SyncRunLog.kt`) | P2 | Fixed: a claim more than 32 days ahead is treated as a wrong clock and replaced. Test `SyncRunLogTest.aClaimMadeUnderAClockMonthsAheadDoesNotBlockLaterPeriods` |
| A terms address redirected to a benefits page restarts the benefits script and reloads the terms page in a loop (`HeadlessWebViewBenefitsSource.kt`) | P2 | Fixed: a benefits page reached while a terms page is expected ends that terms page, and a slug counts as tried when its load starts. Device test `HeadlessSyncFixtureTest.aTermsAddressThatLandsOnABenefitsPageEndsTheTermsTierWithoutReadingAgain` |
| Refresh tapped again within 10 s of Stop is dropped but reported finished (`SyncManager.cancelPage`) | P3 | Fixed: Stop clears the repeated-tap window for its programs. Test `ScopedPageRefreshTest.aRefreshAskedRightAfterStopRunsAgain` |
| A throw while reading the terms page makes the script post again every 400 ms (`extract.js`) | P3 | Fixed: the script stops scanning before posting, and a throw reports the page as unreadable, so a partial set is never stored. Covered by code reading only |
| Terms rows are never removed, so dropped or renamed titles stay | P3 | Fixed: a terms read replaces the card's whole set in one transaction. Test `RoomCardRepositoryTest.aTermsReadReplacesTheCardsWholeSetAndLeavesOtherCardsAlone`. The product-change part is DF-5 |
| "Load terms now" shows nothing while a page-wide Benefits refresh runs | P3 | Fixed: the screen shows loading while any running Benefits refresh covers the card. Covered by code reading only |
| Chase terms are taken from the whole document | P3 | DF-5 |
| A claim made right before the process ends loses that period's scheduled refresh | P3 | DF-3 |

### Code-vs-plan convergence and Goal sufficiency

`implementation-convergence` was not invoked as a separate skill. The independent Goal-vs-codebase review below traced each Goal clause and decision to code and tests, which covers the code-vs-plan question for this plan. Recorded as a scope note, not a gap.

| Question | Answer | Evidence | Change needed now | Owner |
|---|---|---|---|---|
| What did implementing teach that the plan did not know? | Amex publishes terms per card product on one page, linked from Activity and View all pages; Chase puts them on the Benefits page already read | Phase 5 evidence, 5.1 table | None; recorded as Phase 5 plan delta | done |
| What did the plan assume that turned out false? | That terms could be keyed per benefit with a stored terms key; matching is by normalized title, and freshness is per card | Phase 5 history; Goal review risk 3 | None now | DF-6 |
| What would a reader of the Goal expect that no phase delivered? | A single-card refresh that finishes after leaving the app (fixed in this phase); details directly from a Search result | Goal review risks 1 and 2 | Card refresh fixed; Search left for the owner | DF-4 |
| What did the maintainer ask for that no task captured? | A simpler notification icon (asked during Phase 5) | Commit `0161ca3` | None | done |

### Fix-and-rerun cycles

`fix_rerun_cycles_used`: 2 of 3. Cycle 1 applied the six fixes above, the single-card service-window fix from the Goal review, and the Settings wording fix. The two new `ScopedPageRefreshTest` cases were checked against the code without the fixes: both failed (`aRefreshAskedRightAfterStopRunsAgain FAILED`, `aCardRefreshInTheServiceKeepsReadingAfterMileStoneLeavesTheScreen FAILED`), then passed with them. The full and device profiles were rerun after the cycle (`## Full-suite testing and stabilization`).

Cycle 2 came from that rerun: the device run stalled for 23 minutes in `theTermsPageIsReadOnceAfterEveryCardsProgress` and ended in an app-not-responding error. A later run of `HeadlessSyncFixtureTest` showed the mechanism: a Benefits read that ended at its deadline returned its result without completing the run, so its page listener and watchdogs stayed live and opened a terms page in the same window afterwards (`benefits terms page timed out` logged 6 s after `benefits read: ... stop=budget`). Fixes in `HeadlessWebViewBenefitsSource`: `destroy()` now completes the run, which closes the listener and every watchdog, and the terms tier skips a terms address that the catalog's paths do not accept (`BenefitsSpec.accepts`). After the fix, `HeadlessSyncFixtureTest` (23), `BenefitTermsFixtureTest` (1) and `ChaseBenefitsFixtureTest` (20) all pass with no stall.

**Not covered**: live issuer pages and the owner's phone (QG-1 to QG-4); no automated test for `refreshOnOpen` (MT-1, closed 2026-12-17).

## Goal-vs-codebase review

An independent reviewer (a separate agent given only the plan, ADR-0013, the diff and the gap ledger) traced each clause from its entry point.

| Goal clause or decision | Verdict | Evidence |
|---|---|---|
| Opening contacts no issuer except one catch-up per missed period (D1) | Met | `AppContainer.refreshOnOpen` does local work, then `SyncManager.scheduledRunDue`, then `KeepAliveService.startCatchUp`; `SyncManager.refreshAll` claims once per process and records the run's end; the emulator runs above and in `## Gap closures after review`. The open decision is unit-tested since 2026-12-17 (MT-1 resolved) |
| Each page's refresh updates only its data | Met | `RefreshScopes.of`, `SyncManager.refreshBody`; `ScopedPageRefreshTest` |
| A page refresh finishes after the user leaves (D2) | Met after this phase's fix | Whole-page refreshes already ran in `ManualPageRefreshService`; a single-card refresh read through `host()` and stopped when MileStone left the screen. It now reads through the service window (`serviceHost ?: host()`), tested by `aCardRefreshInTheServiceKeepsReadingAfterMileStoneLeavesTheScreen`. Single-card refreshes keep no resume record (by design: the user taps once more) |
| Banner card name with "(card X of Y)" and a bar over all cards | Met | `PageRefresh.kt`, `RefreshPage.kt`, `SyncManager.reportCardOutcome`; `PageRefreshBannerTest`, `CardTallyTest` |
| Tapping any benefit or offer opens details with terms or a reason | Met | Card page, category view, welcome bonus and every Offers list open details; a Search benefit result opens the card page, kept by owner decision on 2026-12-17 (DF-4, resolved) |
| D3 balance saved during Benefits or Offers refresh | Met | `runFetch` always applies its result; no dedicated test |
| D5 terms read on every Benefits refresh; Load terms now | Met with a per-card freshness rule | `SyncManager.wantsTerms`, the terms tier; DF-6 |
| Refused-password pauses not lifted by Benefits or Offers | Met | `PagePauses`; `PagePausesTest` |

No miss is left without a fix or a recorded gap.

## Full-suite testing and stabilization

All implementation tasks T001 to T023 are complete. Commands run from the worktree root on Windows. `scripts/validate.py` runs Gradle through `cmd.exe /c gradlew.bat`; this agent session sets `NoDefaultCurrentDirectoryInExePath=1`, which stops `cmd.exe` from finding `gradlew.bat` in the current folder (`'gradlew.bat' is not recognized`), so that variable was removed for the validation process only. A normal PowerShell session does not set it.

| Check | Command | Result |
|---|---|---|
| Full profile (unit tests, lint, debug and capture builds, instrumented-test compile, coverage, schema, handbook freshness and render, security scan) | `python scripts/validate.py --profile full --quiet` | `full: PASS`, all 7 groups; 1,181 unit tests, 0 failures, 0 errors, 18 skipped (optional private captures) |
| Unit coverage | (in the full profile) | lines 71.8% (v0.9.0: 71.9%), branches 53.4% (53.3%), instructions 61.7% (61.7%): flat |
| Security scan | (in the full profile) | First run: 26 `generic-api-key` findings, all the source-file SHA-256 of `CredentialVault.kt` in handbook build receipts. `CredentialVault.kt` changed in v0.9.0 (`1293c00`), and its new digest (`f934459173d5...`, equal to the file at `dae7983`) was not on the exact-digest allowlist. Added that one exact digest to `.gitleaks.toml`, as the two earlier digests were. Then `security: PASS`. The v0.9.0 branch needs the same line at its own publication |
| Device profile, whole instrumented suite on `emulator-5554` | `$env:ANDROID_SERIAL="emulator-5554"; python scripts/validate.py --profile platform --quiet` | Run 1: stalled (cycle 2 above). Run 2: 377 tests, 1 failure, `BenefitsCategoryNavigationTest.aChangedPeriodStillOpensAndARemovedBenefitSaysSo` with `Detected multithreaded access to SnapshotStateObserver`; the class then passed 3 times in a row (27 of 27), recorded as MT-2. Run 3: 377 tests, 0 failures, 0 errors (45 min); the group reported `Run full then platform with the same reports directory to pair coverage` because it used a new reports folder. Run 4, into the full run's folder: `android-emulator-runtime` PASS, 379 tests (with the profile's own runtime checks), 0 failures, 0 errors; combined unit and device line coverage 18,773 of 20,692 (90.7%) |
| Optimized search timing | (in the device profile, after the instrumented suite) | `optimized-search-performance` FAIL with `Benchmark identity, completion, preservation, workload or viewport mismatch`. `metadata/search-latency.json`: p95 37.6 ms (limit 200 ms), 30 samples, 25 programs, 100 cards, preservation passed, contract `query-to-visible-v1`; only the viewport differs, 1080x2400 on this machine's `milestone_api36` emulator against the 1080x2340 the contract fixes (the CI emulator's Pixel 5 profile). The timing passes; the exact viewport check runs on the integration pull request's CI emulator |

## Gap closures after review

While the owner's v0.9.0 phone test runs, the open gaps that need no phone were worked on 2026-12-17. ADR-0013 gained a dated clarification for both code changes.

| Gap | Change | Proof |
|---|---|---|
| DF-3 (a claimed scheduled run lost for its period when the process ends) | `SyncRunLog` stores the run's end (`finishPeriod`) beside its claim. A claim with no end and no scheduled run active in the process came from a process Android ended, so the next caller runs the period once. `SyncManager` holds an in-process flag (one app process; the manifest declares no other), and the app-open check moved to `SyncManager.scheduledRunDue()`. No time limit is needed | 6 new unit tests; removing any of the three rules fails a test (mutants: no in-process guard, no end record, no unfinished-claim takeover). Emulator, real app: first open one catch-up, second open none; with the stored end removed (process ended mid-run), next open one catch-up, the open after it none |
| DF-1 (automatic Offers reads keep the activity window) | A scheduled run on a service window starts its Offers reads, the Offers pass after a card inventory, and the restart of interrupted Benefits and Offers reads on that window. An explicit `page` flag, not the presence of a service window, now marks the user's Offers page pass, so an Offers refresh asked during an automatic read runs its own pass and summary | `SyncManagerOffersTest.aScheduledRunInTheServiceKeepsItsOffersReadWhenMileStoneLeavesTheScreen` (fails when the read starts without the window) and `aUserOffersRefreshDuringAnAutomaticServiceReadRunsItsOwnPassAfterIt` |
| MT-1 (no test that opening contacts no issuer) | The open decision is `SyncManager.scheduledRunDue()`, now driven by unit tests; `SyncManagerBenefitsTest.aScheduledRunStaysActiveUntilItsBenefitsReadEnds` holds a Benefits read open | Tests above; the keep-alive start stays covered by the emulator check |
| MT-2 (rare Compose threading failure) | Not changed. The details screen collects its state on the main thread, no stack trace survived (later runs overwrote run 2's report), and a search found no documented cause, so a test change would be a guess | The entry now asks to keep the next failing run's report |
| Owner finding 2026-12-18 (a spending goal read "$28,635 earned - $1,365 left") | `BenefitsViewModel.item` labeled every amount "earned" except the manual welcome bonus. The reader files every amount the issuer calls "earned" as a credit, so the label is now "earned" for credits and "spent" for every other tracker | `BenefitsViewModelTest.itemsShowProgressAmountsPeriodAndNotes` (spend goal, also when completed) and `BenefitsScreenTest.cardPageShowsSectionsInOrderWithNotesAndTheList` (rendered card page); both asserted "earned" before. Benefits unit tests: 91, 0 failures |
| Owner phone report 2026-12-18 (Retry, "Password refused" and "Site didn't load" on six tiles with no refresh on opening) | The diagnostics file showed the opens logged `Refresh SCHEDULED skipped` or nothing; the 15-minute keep-alive wrote the errors. Owner decision: keep-alive results stay off the tiles except the sign-in stop that paused automatic sign-in (v0.9.0 `51e254d`, here `4426aff`; ADR-0012 clarification). Hilton's "Password refused" followed HTTP 403 on the sign-in POST, a bot check; such an error now counts as unfinished (v0.9.0 `597ca44`, here `43f7eac`) | `SyncManagerBackgroundSignInTest` (5 new tests, 2 updated to the decision), `AutoSignInSessionTest` (2 new tests) |
| Owner report 2026-12-18 (Marriott showed Retry after a full Programs refresh; Retry read it at once) | The sign-in reached Marriott's balance page (`default.mi`, whose search fields count as input) and timed out with no balance; a fresh load read it in 5 seconds. A balance page without a balance after the password is now loaded once more before a timeout (v0.9.0 `7a28eb3`, here `34ead43`) | `AutoSignInSessionTest` (2 new tests); `BridgeSessionTest.anUnchangedPostPasswordBalancePageIsLoadedOnceMoreThenTimesOut` replaces the test that asserted an immediate timeout |
| Owner report 2026-12-18 (offer details said "Terms not provided by American Express / Chase"; Chase terms had large gaps) | The readers stored terms for 0 of 525 Amex offers and 63 of 172 Chase offers, so the text blamed the issuer for MileStone's gap. It now says "MileStone could not read this offer's terms. See the offer on the <Issuer> site." Offer and benefit terms drop blank-line runs and trim each line. The Amex reader logs the offer list's field names (names only, once per card) when no offer has terms; the read itself is DF-7 | `TermsTextTest` (3 tests); `AmexOffersPageReaderTest` and `OffersNavigationTest` on `emulator-5554` |
| Owner report 2026-12-18 (Benefits refresh showed "0 of 7 cards checked" at once) | The card tally started from stored counts. A program's tally now counts only once this refresh found its cards (or the program ended), and until every program is counted the banner shows "Counting cards: X of Y programs done" with an open bar. The Chase reader now reports its card count from the card list, as the Amex reader did | `CardTallyTest` (2 new tests, 1 updated), `BenefitsCardTallyTest` (updated), `PageRefreshTextTest`, `ChaseBenefitsFixtureTest.aFullReadReportsItsCardCountBeforeAnyCardOutcome` and `PageRefreshBannerTest` on `emulator-5554` |
| Owner report 2026-12-18 (Offers still showed no terms) | The field-name line showed Amex keeps an offer's terms in `terms.details`; the reader now takes that text (a string or a list, markup turned into plain text, 16,384 characters at most). Chase still has terms for about a third of its offers (DF-7) | `AmexOffersPageReaderTest.readsOnlyTheSelectedCardsConfirmedMerchantRows` (a `terms.details` list with markup) on `emulator-5554`; the text function checked on string, list, object, missing and oversized input |
| Owner decision 2026-12-18 (offers only on the Offers page) | The Benefits page drops its `Merchant offers` category, and adding a program (sign-in browser or saved sign-in) reads the balance and benefits only; the Offers page, a card-match refresh and the scheduled refresh still read offers. ADR-0013 clarification and two handbooks updated | `SyncManagerOffersTest.aProgramAddedThroughTheSignInBrowserReadsBenefitsButNoOffers` and `aProgramAddedWithItsSavedSignInReadsBenefitsButNoOffers`; 18 Offers tests now start their read with a full manual refresh instead of an added program; `BenefitsCategoryScreenTest` and `BenefitsCategoryNavigationTest` assert the category is gone |
| Owner report 2026-12-18 (the notification icon looked like a cloud) | The icon was a hand-drawn pebble. It is now the stone's outer outline traced from `milestone_mark_stone.png`, as a solid white shape | Rendered at 24 px and 216 px beside the stone before it was written |
| Owner report 2026-12-18 (Amex needed Retry and then the browser; after the texted code Amex asked to save the device and the owner tapped "Not now") | The code was entered and accepted; the next page (one text box for a device name, three buttons) matched no rule, so the sign-in timed out as unfinished. After MileStone's own sign-in, a page whose text offers to save, remember or trust the device is now declined with its "Not now" style button when no plain save button applies | `BridgeFixtureTest.aSaveDevicePromptThatWantsADeviceNameIsDeclinedAfterSignIn` on `emulator-5554` (3 of 3 after one cold-start run that never loaded the page) |
| Owner report 2026-12-18 (Amex terms now show; Chase added no offers) | Amex terms confirmed on the phone. Chase: every read offer came back with state UNKNOWN (`added=0 notAdded=0 unknown=167`), so nothing was eligible to add, already at 13:54. Debug builds now ask the Chase reader for count-only facts (status names, failed detail checks) and log them as `chase row facts:`; the fix waits on that line (DF-8) | `ChaseOffersEnvelopeTest.debugFactsAreCountsWithNamesThatCannotCarryOfferContent` |
| Owner report 2026-12-18 (still no Chase offers in the list) | `chase row facts:` showed known states only (`ACTIVATED=150,NEW=16,SERVED=1`) and no failed checks; `renderer evidence (tile,root): 0,0` showed Chase had renamed the two pinned script files, so no read was current and every offer stayed Unknown. The simple Offers list shows only added offers, so it showed none. Owner decision: read Chase's list, add what is not added, reread, replace the saved list. The script-name check is removed (ADR-0010) | `ChaseOffersFreshnessTest` (8 tests), `ChaseOffersSourceTest.freshExactCardRowsQualifyWithoutAnyKnownChaseScriptNames`, `ChaseOfferActionPortTest.sameDocumentRoutingStillAddsAndConfirmsEveryCard`. Unit tests 1,199 passed, 0 failed; on `emulator-5554` the two Chase classes ran 51 tests with 1 failure (`issuerRewardAndMarketingDescriptionsAreRetainedWithoutOpeningAnOffer`, `account-list-unavailable` before any freshness check), which then passed 3 of 3 alone |
| Owner report 2026-12-18 (45 Chase offers added; gaps in Chase descriptions; no Chase terms; 2 offers not added; one card partially read) | Description gaps: the details screen tidied blank lines in terms only, now also in the description. Terms: Chase keeps most terms in marketing copy; with no dedicated field the reader stores it as terms. Not added: both were The Farmer's Dog, held by the card-capacity rule (`restriction reason: CARD_CAPACITY`); owner decision: add on every card, rule removed. Partial: the first card was read 4.7 s after its page opened, before Chase finished its list; each card now waits for a complete list within 10 s. The spending-goal screenshot predates `743ce4b` (a Spending goals tracker always reads "spent") | `ChaseOffersSourceTest.marketingCopyBecomesTheTermsWhenChaseHasNoDedicatedTerms`, `OffersNavigationTest` (description blank lines), `ChaseOfferActionPortTest.cardCountWordingStillAddsBothCardsInEitherDiscoveryOrder`, `ChaseOfferActionPolicyTest.cardCountAndCardChoiceWordingIsAddedOnEveryCard`; unit tests 1,195 passed, 0 failed; on `emulator-5554` ChaseOfferActionPortTest and ChaseOfferControlTest 54 of 54, ChaseOffersSourceTest and OffersNavigationTest 55 of 56 (the MT-3 cold-start case, 5 of 5 alone) |

Phone test, 2026-12-19 to 2026-12-20 (owner reports; logs read for counts, names and hosts only):

| Owner report | Change | Proof |
|---|---|---|
| Refresh notifications should show an icon, never a sound (2026-12-19) | New channel ids at IMPORTANCE_DEFAULT with sound and vibration off; old channels deleted (`0c76638`, after the audible `8bda1b8` that misread the request) | Owner: "icon shows and no sound" |
| Status-bar icon should show the whole logo, simplified, in one color | `branding/notification_icon.py` builds density PNGs from the logo (`d771274`, option A of four) | Owner: "icon looks right" |
| Offers progress showed "X of Y programs checked"; then reached 70% when detection ended | One bar from 0 to 100% over sign-in, cards, reading, adding and cleanup (`73e8cda`), weighed by expected time with counting capped at 20% (`d4ef967`) | Unit tests `OfferPassTallyTest`; owner confirmed the bar shows |
| Chase offers had no terms; one Chase offer showed description, blurb and terms in one block | Chase lists `termsAndConditionsText` for about a third of offers; for the rest the terms end the marketing copy. The copy is split at the first terms opening (`b43adce`). Every offer screen shows Offer details and Terms and conditions. A one-time local clear of Chase and Amex offers made the next refresh list them again. Debug probes (`874d8c1` to `b906e77`) and a details-page reader (`2d25d01`, which found nothing in the phone layout) were removed (`b810c8c`) | Phone log 2026-12-20 18:12: Chase offers with terms 163 of 163, 169 of 169, 155 of 155 (before: 59, 62, 55); Amex 84, 97, 314, 19 of the same |

Correction to a first reading: with MileStone closed, `host()` already falls back to the keep-alive window (`webViewHost ?: backgroundHost`), so automatic Offers reads were not skipped in the background; they ran on the activity's window only while MileStone was open, and were cut off when the user left.

| Check | Command | Result |
|---|---|---|
| Full profile after the changes | `python scripts/validate.py --profile full --platform windows --reports-dir build/validate4/full --quiet` | `full: PASS`, all 7 groups; 1,189 tests, 0 failures, 0 errors, 18 skipped; lines 71.78% (14,882 of 20,733), branches 53.5%; security findings 0 |
| Device classes that drive scheduled runs and service refreshes, on `emulator-5554` only (APKs installed with `adb -s emulator-5554`, run with `am instrument`, because the owner's phone was connected) | `adb -s emulator-5554 shell am instrument -w -e class <BridgeFixtureTest,HeadlessSyncFixtureTest,ChaseOfferActionPortTest> com.bendourthe.milestone.test/androidx.test.runner.AndroidJUnitRunner` | `OK (131 tests)`, 0 failures, 1,894 s |

## Human testing

Owner acceptance on the phone (6.9) waits for the end of the v0.9.0 72-hour test (about 2026-12-19 13:00): the phone keeps the v0.9.0 build until then, and the v0.10.0 debug build is installed only after it. Steps, from QG-1 to QG-4:

1. Reinstall the v0.10.0 debug build and sign in again where asked.
2. Open MileStone several times within one schedule period: no program shows "Connecting" or "Syncing" on open (at most one catch-up if the scheduled refresh did not run).
3. Refresh each page and check the scope: Programs updates balances only, Benefits only benefits, Offers only offers.
4. Start a Benefits refresh, switch to another app for a minute, return: the refresh has continued or finished.
5. Start a Benefits refresh, force-stop MileStone in Android settings, reopen: the "Continue", "Start over", "Not now" prompt appears, and nothing connects before a choice.
6. During a Benefits refresh with Amex and Chase: first "Counting cards: X of 2 programs done" with an open bar, then row 1 shows the program and stage, row 2 the card name with "(card X of Y)", and the bar moves after each card of either program.
7. Open a credit's details, an Amex offer and a Chase offer: terms with "Details read <date>", or the reason they are missing.
8. On a card with no terms, tap "Load terms now": "Loading terms", then the terms.
9. For a program in an error state: what the Programs page shows, and that Refresh from Programs retries it.
10. On a card with a spending goal: its amount reads "spent" (for example "$28,635 spent" beside "$1,365 left"); credits still read "earned" or "$X/$Y".

Owner decision already recorded: DF-4, keep the card page from Search (2026-12-17).

Result: **accepted by the owner on 2026-12-20** ("I think we're ready to publish. You have my approval"), after daily phone use of v0.10.0 builds from 2026-12-18. The owner's reports from 2026-12-18 to 2026-12-20 and their fixes are in the gap closures above. Not separately reported, and covered only by tests: the force-stop "Continue / Start over / Not now" prompt (step 5) and "Load terms now" (step 8). The Amex save-device decline (`7118b2b`) is still unverified on the phone. The local `emulator-5554` could not rerun `ChaseOffersSourceTest` after the final change (4 of 19 failed with "failed to complete startup" under memory pressure, an error the same emulator also logged on 2026-12-19, and after a restart it did not finish booting); the pull request's CI runs the platform profile on a fresh emulator before merge.

## Publication and integration

- Rebased onto the v0.9.0 branch after #58 merged (`314b19c`); only the generated handbook HTML conflicted, rebuilt from the Markdown; the app source equals the owner-tested build. Full local profile: `full: PASS`.
- Owner approval: "I think we're ready to publish. You have my approval" (2026-12-20). Pushed once; pull request #59 into `develop`.
- First CI run: fast validation pass; repository validation failed in the platform profile, 1 of 370 device tests: `AmexOffersImportTest.signedInPageReachesDashboardStoreThroughProgramReader` expected the withdrawn offer `LISTED` on the second card but read `NO_LONGER_LISTED`. Reproduced on a cold-booted `emulator-5554` (4 tests, 1 failure). Cause: the test still asserted the rule `73c6fe1` replaced on the owner's report of 2026-12-19 (Amex sends no total, so a list with no further page whose rows all match is whole). The assertion now expects the new rule; the class passed 4 of 4 locally. `ChaseOffersSourceTest` passed in that CI run, which settles MT-4.
- Second CI run on `82457e2`: `Change scope and fast validation` pass (11 s), `Repository validation` pass (1 h 6 min 37 s, full plus the Android runtime profile on a fresh emulator), `CI result` pass (2 s). Merged 2026-12-21 with a merge commit: `0f9960c`. One re-push of the three allowed was used.
- Released to `main` with v0.9.0 through #60 (release preparation) and #61 (`develop` into `main`, merged as `ca074bb`); tags `v0.9.0` (`314b19c`) and `v0.10.0` (`ca074bb`) and their GitHub releases published 2026-12-21. #60 and #61 each failed once on an environment error and passed on one rerun of the failed jobs: a Gradle plugin download (#60; the plugin was downloadable afterward and the commit built locally) and a purchase benchmark timeout (#61; both benchmarks passed on a fresh local emulator). See MT-5.
- v0.10.1 (owner request 2026-12-21: say for every program code text whether MileStone requested it; United's digit-box code page): owner verified on the phone (every program refreshed without Retry; the Amex and United texts each came with the notice). #62 into `develop` passed all three checks and merged as `dcbf95a`; #63 into `main` failed once on `SwipeNavigationTest` timing out (the class passed 3 of 3 locally), passed on one rerun and merged as `206e735`. Tag `v0.10.1` and its GitHub release published 2026-12-22.

