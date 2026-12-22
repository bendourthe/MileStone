# Known Gaps - v0.10

**Project**: MileStone
**Status**: in-progress
**Last updated**: 2026-12-20
**Open items**: 11

## v0.10.0

The open v0.9 items stay in `docs/releases/v0/v0.9/known-gaps.md` until v0.9.0 closes; this file holds only gaps v0.10.0 opened.

### Summary

| Category | Open | Resolved |
|---|---|---|
| Not implemented (NI) | 0 | 0 |
| Deferred (DF) | 3 | 5 |
| Bugs / regressions (BG) | 0 | 0 |
| Warnings (WN) | 0 | 0 |
| Missing tests / coverage gaps (MT) | 4 | 2 |
| Quality-gate gaps (QG) | 4 | 0 |

### Open Items

#### QG-1 - Page refresh device check not run

- **Source phase**: v0.10.0 Phase 2
- **Plan reference**: docs/releases/v0/v0.10/plans/v0.10.0-refresh-and-benefits-fixes.md, Phase 2 Verification Expectation
- **Reason**: The emulator has no signed-in program, so Refresh is disabled there, and the owner's phone is running the 72-hour v0.9.0 test. Leaving the app during a refresh and the force-stop prompt were proven by unit tests only.
- **Suggested next step**: In the last phase's human testing on the phone: refresh each page and watch the banner and log; start a Benefits refresh, switch apps, and return; force-stop mid-refresh (`adb shell am force-stop com.bendourthe.milestone`), reopen, and confirm the Continue / Start over / Not now prompt appears with no issuer contact before a choice.

#### QG-2 - Benefits banner device check not run

- **Source phase**: v0.10.0 Phase 3
- **Plan reference**: docs/releases/v0/v0.10/plans/v0.10.0-refresh-and-benefits-fixes.md, Phase 3 Verification Expectation
- **Reason**: The emulator has no signed-in program and the owner's phone is running the 72-hour v0.9.0 test, so a live Benefits refresh with Amex and Chase could not run. The two-row layout was checked by an on-device Compose test at 360 dp and the per-card count by unit tests.
- **Suggested next step**: In the last phase's human testing on the phone: refresh Benefits with Amex and Chase signed in; confirm row 1 shows the program and stage, row 2 the card name and "(card X of Y)", and that the bar and "X of Y cards checked" move after each card of either program.

#### QG-3 - Details screens device check not run

- **Source phase**: v0.10.0 Phase 4
- **Plan reference**: docs/releases/v0/v0.10/plans/v0.10.0-refresh-and-benefits-fixes.md, Phase 4 Verification Expectation
- **Reason**: No signed-in program on the emulator and the owner's phone is in the 72-hour v0.9.0 test. The details screens were checked by instrumented navigation tests with stored data, not with live Amex and Chase reads, so the per-program "offers with terms" counts were not recorded.
- **Suggested next step**: In the last phase's human testing on the phone: tap a credit on a card page and check title, card, progress, period end, reminder status, enrollment, description and the terms area; tap an Amex and a Chase offer on the Offers page and check their terms or "Terms not provided by <issuer>"; after an Offers refresh, record each program's `offers with terms: n of m` log lines.

#### QG-4 - Benefit terms device check not run

- **Source phase**: v0.10.0 Phase 5
- **Plan reference**: docs/releases/v0/v0.10/plans/v0.10.0-refresh-and-benefits-fixes.md, Phase 5 Verification Expectation
- **Reason**: The terms reader was built from the owner's 2026-12-17 captures and proven on synthetic fixtures; no live Benefits refresh ran, because the emulator has no signed-in program and the owner's phone is in the v0.9.0 test. The Amex terms page's load time and the share of benefits whose title matches a terms heading (82 of 100 headings in the captures) are not yet measured live.
- **Suggested next step**: In the last phase's human testing on the phone: run a Benefits refresh with Amex and Chase; read the `benefits terms page: headings=N stored=M elapsed=` and `terms stored=` log lines; open several credits and check their terms and "Details read <date>"; on a card with no terms, tap "Load terms now" and check the terms arrive.

#### DF-5 - Chase terms are taken from the whole page, and an old product's terms stay until the next terms read

- **Source phase**: v0.10.0 Phase 6 (Tier 3 hostile review)
- **Plan reference**: docs/releases/v0/v0.10/plans/v0.10.0-refresh-and-benefits-fixes.md, Phase 5
- **Reason**: The Chase script reads every `div.termsAndConditions` block in the document. In the owner's captures all blocks sit in one panel for the selected card, but if Chase kept an earlier card's panel in the page after a card switch, that card's terms could be stored under the next card. Separately, a card whose product changed with the same last digits keeps the old product's terms until its next terms read (at most 30 days, or at once with "Load terms now"); a terms read now replaces the card's whole set (fixed in Phase 6).
- **Suggested next step**: In the owner's live Benefits refresh (QG-4), compare each Chase card's `terms stored=` count with its benefit count; if counts look shared between cards, limit the query to the selected card's panel.

#### DF-6 - Terms freshness is per card, and "does not publish terms" is inferred from a title match

- **Source phase**: v0.10.0 Phase 6 (Goal review)
- **Plan reference**: docs/releases/v0/v0.10/plans/v0.10.0-refresh-and-benefits-fixes.md, owner decision D5
- **Reason**: D5 says terms are read for benefits with none stored. The Amex terms page holds a whole product's terms, so the tier asks per card: a card with any terms younger than 30 days is not asked again, and a benefit whose title matches no heading (18 of 100 in the captures) shows "<Issuer> does not publish terms for this benefit" although the issuer may publish them under another heading. "Load terms now" appears only on a card with no terms at all.
- **Suggested next step**: After QG-4 measures the live match share, either widen the title match (for example on the benefit's description words) or change the wording to "No terms found for this benefit on <Issuer>'s terms page" and offer "Load terms now" on that benefit too.

#### DF-7 - Offer terms are not read for most offers

- **Update 2026-12-19**: Amex is fixed: the owner's refresh stored terms for 85 of 85, 98 of 98, 314 of 314 and 18 of 18 Amex offers. Chase is not: `chase content` counted terms for 59 of 163, 61 of 168 and 54 of 154 offers, so about two in three Chase offers have neither `termsAndConditionsText` nor `marketingCopyText` in the list data. The Chase reader's debug facts now also count, by field name only, which `offerDisplayDetails` and offer fields hold text (`display:<name>` and `offer:<name>` in the `chase row facts` line, capped at 50 names under the envelope's 64-name limit). The next refresh's line shows whether the missing terms sit under a field the reader does not take, or are absent from the list data.
- **Finding 2026-12-19 (09:57 refresh)**: absent. On every card, the offers with `termsAndConditionsText` (59 of 163, 61 of 168, 54 of 154) are exactly the ones with marketing, pre-, post-, short and thank-you messages; the others carry only `offerHeaderText`, `rewardDescriptionText` and `offerCustomerTypeName` (104, 107, 100). Chase loads their terms only when an offer is opened. Owner decision: open offers without stored terms in the background during the Offers refresh, once per offer. A debug-only probe (`ChaseOffersDocument.detailsProbe`) opens one already-added offer per app run and logs counts and field names of its details view (`chase details probe` line), to find where the opened view keeps the terms.

- **Update 2026-12-18**: Chase keeps most offers' terms in its marketing copy ("Offer expires 12/31/2026. Offer valid on first payment only..."), and its own details panel shows marketing copy and terms together. When the dedicated terms field is empty, the Chase reader now stores the marketing copy as the terms (`ChaseOffersSourceTest.marketingCopyBecomesTheTermsWhenChaseHasNoDedicatedTerms`). Close after the owner's next Offers refresh shows Chase terms on the details screen.

- **Source phase**: v0.10.0 owner phone test (2026-12-18)
- **Plan reference**: docs/releases/v0/v0.10/plans/v0.10.0-refresh-and-benefits-fixes.md, owner decision D5
- **Reason**: The owner's Offers refresh stored terms for 0 of 87, 0 of 102, 0 of 318 and 0 of 18 Amex offers and 63 of 172 Chase offers (`offers with terms` lines). The Amex reader takes terms only from a `terms` field of the page's offer list, which Amex's list most likely does not carry; Chase's `termsAndConditionsText` is present for about a third of its offers. The details screen said "Terms not provided by <Issuer>", which blamed the issuer; it now says "MileStone could not read this offer's terms. See the offer on the <Issuer> site."
- **Suggested next step**: Amex: the field-name line of 2026-12-18 showed `terms.details`, which the reader now takes; confirm `amex offers with terms:` counts on the owner's next Offers refresh. Chase: about a third of offers carry `termsAndConditionsText` in the list data; find where the others keep theirs (a names-only log in the Chase reader needs a change to its strict message format, or a capture of one offer's details view).

#### MT-2 - A details navigation test fails rarely with a Compose threading check

- **Source phase**: v0.10.0 Phase 6 (device profile run 2)
- **Plan reference**: docs/releases/v0/v0.10/plans/v0.10.0-refresh-and-benefits-fixes.md, Phase 4 Stability Gate
- **Reason**: `BenefitsCategoryNavigationTest.aChangedPeriodStillOpensAndARemovedBenefitSaysSo` failed once in a 377-test run with `Detected multithreaded access to SnapshotStateObserver`, then passed in 3 class runs (27 of 27) and in every earlier run. The test changes the database from the test thread while `waitUntil` reads semantics from the test thread and the screen recomposes; the app code drives every UI change on the main thread.
- **Seen again 2026-12-18**: a run of `BenefitsCategoryNavigationTest` and `AmexOffersPageReaderTest` on `emulator-5554` failed 2 of 11 with the same `Detected multithreaded access to SnapshotStateObserver` error (main thread against thread 55); the rerun passed 11 of 11. The run printed no test names, so the next attempt should run with `-r` and keep the names.
- **Seen again 2026-12-19**: `AmexOffersPageReaderTest.readsOnlyTheSelectedCardsConfirmedMerchantRows` failed once in a 52-test run with `ChaseOfferActionPortTest` and `ChaseOffersSourceTest` (51 of 52 passed), then passed in 3 class runs (2 of 2 each). The page script it tests was not changed in that commit.
- **Suggested next step**: Keep the report folder of the next device run that fails this test (later runs overwrote run 2's report, so its stack trace is lost), then fix the cause the stack shows. The app collects the details state on the main thread, and a search found no documented Compose test pattern for this error, so a test change without the stack would be a guess.

#### MT-3 - A Chase reader test fails when it is the first test of a long emulator run

- **Source phase**: v0.10.0 owner phone test fixes (2026-12-18)
- **Plan reference**: docs/releases/v0/v0.10/plans/v0.10.0-refresh-and-benefits-fixes.md, owner decision D5
- **Reason**: `ChaseOffersSourceTest.issuerRewardAndMarketingDescriptionsAreRetainedWithoutOpeningAnOffer` failed in two full class runs (`expected:<2> but was:<0>`, log `chase discovery: account-list-unavailable`). In the second run it was the first test: 23 seconds passed before discovery started, then the fixture account list did not appear within its 15-second window. It passed 5 of 5 when run alone. The failing step comes before the freshness code changed that day.
- **Suggested next step**: Warm the WebView before the first Chase source test (one throwaway page load in a class setup), then run the class twice in full.

### Resolved Items

#### DF-8 - Chase offers are never added because every read offer has an unknown state

- **Source phase**: v0.10.0 owner phone test (2026-12-18)
- **Plan reference**: docs/releases/v0/v0.10/plans/v0.10.0-refresh-and-benefits-fixes.md, owner decision D5 (Offers refresh scope)
- **Reason**: The Chase reader marks an offer UNKNOWN unless its `offerStatusName` is ACTIVATED, NEW or SERVED and every detail field passes its text check. On the owner's phone all 167, 171 and 153 offers per account came back UNKNOWN (also at 13:54), so the adding pass found nothing eligible (`scanned=0`). A likely cause is `offerEndTimestamp` arriving as a number, which fails the text check for every not-yet-added offer, but no live data shows it yet.
- **Cause found 2026-12-18**: the `chase row facts:` line showed only known names (`ACTIVATED=150, NEW=16, SERVED=1` on the first account) and no failed checks. The states were lost later: freshness required two pinned Chase script names, Chase renamed them, and `renderer evidence (tile,root): 0,0` made every read not current. The timestamp guess was wrong.
- **Fix**: the script-name check is removed (ADR-0010, "2026-12-18: Chase Script Names Not Pinned"); tests `ChaseOffersFreshnessTest.anyChaseScriptNamesQualifyOnceTheExactAccountReadIsSeen` and `ChaseOffersSourceTest.freshExactCardRowsQualifyWithoutAnyKnownChaseScriptNames`.
- **Suggested next step**: Close after the owner's next Offers refresh shows `added` and `notAdded` counts above 0 in the `chase content` line and Chase offers in the Offers list.
- **Resolution**: Closed 2026-12-18 after the owner's Offers refresh on `d18ef2e`: Chase states read as added or not added on all three cards, and MileStone added 45 offers (15, 16 and 14). The two offers left were held by the card-limit rule, removed the same day by owner decision (ADR-0010, "2026-12-18: Card-Count Wording Is Added On Every Card").

#### MT-4 - The local emulator could not rerun the Chase source tests after the last change

- **Source phase**: v0.10.0 owner phone test fixes (2026-12-20)
- **Plan reference**: docs/releases/v0/v0.10/plans/v0.10.0-refresh-and-benefits-fixes.md, 6.9 and 6.10
- **Reason**: On `emulator-5554`, `ChaseOffersSourceTest` failed 4 of 19 twice on 2026-12-20 (`freshExactCardRowsQualifyWithoutAnyKnownChaseScriptNames`, `recreatedDocumentDropsOldOptimisticStateBeforeConfirmingNotAdded`, `exactCardReadStoresAndQueuesOnlyTheSelectedCard`, `aGrowingManifestIsRestartedBeforeLeavingTheCurrentCard`), with a test process ANR "failed to complete startup" under memory pressure; the same ANR appears in that emulator's log on 2026-12-19. After a restart the emulator did not finish booting. The last change (`b43adce`) does not touch the Chase card read these tests drive.
- **Suggested next step**: Read the pull request's platform profile result for this class; if it fails there too, reproduce on a fresh local emulator before any fix.
- **Resolved 2026-12-21**: the platform profile of pull request #59 ran `ChaseOffersSourceTest` on a fresh emulator with no failure (1 failure in 370 tests, in `AmexOffersImportTest`, fixed separately).

#### MT-5 - Device tests that time out only late in a long CI run

- **Source phase**: v0.10.0 and v0.10.1 publication (2026-12-21)
- **Plan reference**: docs/releases/v0/v0.10/plans/v0.10.0-refresh-and-benefits-fixes.md, 6.10
- **Reason**: Two release pull requests into `main` failed one device test each on the CI emulator, near the end of a run of about an hour, with code that had passed the same test an hour earlier on `develop`: #61 `PurchaseBenchmarkTest.purchaseResultDrawsWithinTwoHundredMillisecondsAtP95` ("Scenario completion: IllegalStateException", a 10 s or 60 s wait in `PurchaseLatencyScenario`), and #63 `SwipeNavigationTest.aRightSwipeMovesBackAndALeftSwipeMovesForwardOnlyAfterBack` ("Timed out waiting for 15000 ms"). Neither reproduced locally (purchase benchmark passed in 11.9 s; the swipe class passed 3 of 3), and each passed on one rerun of the failed jobs.
- **Suggested next step**: Record per-test durations from the CI platform report to see whether the emulator slows late in the run; then either give these waits a CI margin or run the benchmark profile on a fresh emulator before the long suite.
- **Update 2026-12-22**: the purchase benchmark failed the same way on #65. Cause found: `PurchaseLatencyScenario.sample()` read the result revision to wait for after the edit, and the worker can publish the edit's result first on a busy emulator, so the test waited for a revision that never came ("result frame not drawn"). The target is now taken before the edit; both benchmarks passed 3 of 3 on the emulator. `SwipeNavigationTest` (#63) stays open under this item.

#### MT-6 - Card library view-model tests fail rarely on a shared main dispatcher

- **Source phase**: v0.10.2 local gate (2026-12-22)
- **Plan reference**: docs/releases/v0/v0.10/plans/v0.10.0-refresh-and-benefits-fixes.md, 6.10
- **Reason**: In one full unit run, `CardLibraryViewModelTest.aCustomCardFromAnUnlistedProviderUsesItsOwnCurrencyAndCashPercent` and `twoCardsOfOneProductCanBeAddedRenamedAndOneRemoved` failed with `Dispatchers.Main is used concurrently with setting it` (and a teardown `lateinit property db has not been initialized`). The class passed alone and in the next full run; v0.10.2 does not touch the card library.
- **Suggested next step**: Set and reset the test main dispatcher in one rule shared by the class, so another test's dispatcher cannot overlap its setup.

#### MT-1 - No automated end-to-end test that opening the app contacts no issuer

- **Source phase**: v0.10.0 Phase 6 (Goal review)
- **Plan reference**: docs/releases/v0/v0.10/plans/v0.10.0-refresh-and-benefits-fixes.md, Goal clause 1
- **Reason**: `SyncRunLogTest` and `SyncManagerTest` prove one scheduled run per period, and `ForegroundSyncObserverTest` proves the observer's call, but no test drives `AppContainer.refreshOnOpen` and counts issuer fetches; nor does a test assert that `refreshAll(SCHEDULED)` returns only after Benefits and Offers end without `advanceUntilIdle`. The Phase 6 run of the real app on the emulator showed one catch-up on the first open and no contact on the next two opens.
- **Suggested next step**: Make `refreshOnOpen` testable without Android (inject its dependencies) and add a test that two opens in one period start at most one fetch pass; add a scheduled-run test with a suspended Benefits read that asserts `refreshAll(SCHEDULED)` is still active.
- **Resolution**: Closed after Phase 6 (2026-12-17). `AppContainer.refreshOnOpen` now asks `SyncManager.scheduledRunDue()`, which the unit tests drive: two runs in one period fetch once, and a later open in a period whose run ended starts nothing (`SyncManagerTest` tests listed under DF-3). `SyncManagerBenefitsTest.aScheduledRunStaysActiveUntilItsBenefitsReadEnds` holds a Benefits read open and asserts the scheduled run is still active until it ends. The keep-alive service start itself stays covered by the emulator check under DF-3.

#### DF-3 - A scheduled refresh claimed just before the process ends is lost for its period

- **Source phase**: v0.10.0 Phase 6 (Tier 3 hostile review)
- **Plan reference**: docs/decisions/0013-refresh-on-schedule-or-request.md, One run per period
- **Reason**: `SyncRunLog` stores the claim before the run starts. If Android ends the keep-alive process right after the claim, every later open in that period sees the period as claimed, so neither the alarm retry nor the catch-up runs it; the next period refreshes normally. Not seen on a device.
- **Suggested next step**: Store the claim as started, mark it done when `refreshAll(SCHEDULED)` returns, and let a catch-up take over a started claim older than the longest run (about 30 minutes). Record it as an ADR-0013 clarification.
- **Resolution**: Fixed after Phase 6 (2026-12-17), without a time limit. The run log stores the claim at the start and its end when the run ends, a cancelled end included; a claim with no end and no scheduled run active in the process came from a process Android ended, so the next caller runs the period once. The app-open check moved to `SyncManager.scheduledRunDue`. Tests: `SyncRunLogTest.aClaimWhoseRunNeverFinishedGoesToTheNextCaller`, `anEarlierPeriodsEndDoesNotFinishTheCurrentClaim`, `callersAfterAFinishedRunStartNothingEvenTogether`, `SyncManagerTest.aPeriodWhoseProcessEndedMidRunIsDueAgainAndRunsOnce`, `twoScheduledRunsStartedTogetherInOneProcessFetchOnce` and `aStoppedScheduledRunStillFinishesItsPeriod`; removing the in-process guard, the end record or the unfinished-claim takeover each fails a test. Emulator check of the real app: first open one catch-up, second open none; with the stored end removed (a process ended mid-run), the next open one catch-up and the open after it none. Recorded as an ADR-0013 clarification.

#### DF-1 - Automatic Offers reads keep the activity host

- **Source phase**: v0.10.0 Phase 1 (carried through Phase 2)
- **Plan reference**: docs/releases/v0/v0.10/development/history/v0.10.0-phase-1-history.md, Plan delta
- **Reason**: The scheduled run's Offers read still uses the activity's host, because passing the service host to `runOffers` switches it to the manual Offers flow. A cut-off automatic Offers read is marked interrupted and resumes at the next run. Phase 2 moved user page refreshes, Offers included, to the page refresh service, but not automatic runs.
- **Suggested next step**: Give `runOffers` an explicit "automatic on a service host" mode, then pass the keep-alive host from `refreshAll`.
- **Resolution**: Fixed after Phase 6 (2026-12-17). A scheduled run on a service window starts its Offers reads, the Offers pass after a card inventory, and the restart of interrupted Benefits and Offers reads on that window; an explicit page flag, not the presence of a service window, marks the user's Offers page pass, so a user's Offers refresh during an automatic read still runs its own pass and summary. Tests: `SyncManagerOffersTest.aScheduledRunInTheServiceKeepsItsOffersReadWhenMileStoneLeavesTheScreen` (fails when the Offers read is started without the window) and `aUserOffersRefreshDuringAnAutomaticServiceReadRunsItsOwnPassAfterIt`. Recorded as an ADR-0013 clarification.

#### DF-4 - A Search benefit result opens the card page, not the benefit's details

- **Source phase**: v0.10.0 Phase 4 (plan delta), confirmed by the Phase 6 Goal review
- **Plan reference**: docs/releases/v0/v0.10/plans/v0.10.0-refresh-and-benefits-fixes.md, Goal ("tapping any benefit or offer opens a details screen") and Phase 4 Stability Gate
- **Reason**: Phase 4 kept Search's exact-result path: a benefit result opens its card page with the benefit revealed and outlined, and a second tap opens its details. Every other entry point (card page, category view, welcome bonus, every Offers list) opens details directly. The Phase 4 history recorded this as a choice the owner may overrule.
- **Suggested next step**: Owner decision in the last phase's testing: keep the card page (benefit shown in context) or open details directly from a Search result.
- **Resolution**: Owner decision, 2026-12-17: "keep the card page from Search". A Search benefit result keeps opening the card page with the benefit revealed; details open from there. The Goal's "tapping any benefit opens a details screen" is read with this exception.

#### DF-2 - Dead recoveringOnOpen handling in the dashboard

- **Source phase**: v0.10.0 Phase 1 (carried through Phase 2)
- **Plan reference**: docs/releases/v0/v0.10/development/history/v0.10.0-phase-1-history.md, Plan delta
- **Reason**: `SyncManager.recoveringOnOpen` was removed in Phase 1; `DashboardViewModel` still takes a `recoveringOnOpen` flow that is never fed and always reads false.
- **Suggested next step**: Remove the parameter and its tile handling in Phase 6 with the other dashboard cleanups.
- **Resolution**: Removed in Phase 6 (6.1): the `recoveringOnOpen` parameter, its slot in the tile flow, and both tile conditions that read it. With the flow always false, the conditions already reduced to their other parts, so no tile changes. The test of the removed hiding was deleted; the refused-password and missing-code test stays without the dead argument (`DashboardViewModelTest.refusedPasswordAndMissingCodeShowOnTheirTiles`).
