# Known Gaps - v0.10

**Project**: MileStone
**Status**: in-progress
**Last updated**: 2026-12-22
**Open items**: 0

## v0.10.0

The open v0.9 items stay in `docs/releases/v0/v0.9/known-gaps.md` until v0.9.0 closes; this file holds only gaps v0.10.0 opened.

### Summary

| Category | Open | Resolved |
|---|---|---|
| Not implemented (NI) | 0 | 0 |
| Deferred (DF) | 0 | 6 |
| Bugs / regressions (BG) | 0 | 0 |
| Warnings (WN) | 0 | 0 |
| Missing tests / coverage gaps (MT) | 0 | 2 |
| Quality-gate gaps (QG) | 0 | 0 |

### Open Items

#### QG-1 - Page refresh device check not run - MIGRATED to v0.11.0

- **Source phase**: v0.10.0 Phase 2
- **Plan reference**: docs/releases/v0/v0.10/plans/v0.10.0-refresh-and-benefits-fixes.md, Phase 2 Verification Expectation
- **Reason**: The emulator has no signed-in program, so Refresh is disabled there, and the owner's phone is running the 72-hour v0.9.0 test. Leaving the app during a refresh and the force-stop prompt were proven by unit tests only.
- **Suggested next step**: In the last phase's human testing on the phone: refresh each page and watch the banner and log; start a Benefits refresh, switch apps, and return; force-stop mid-refresh (`adb shell am force-stop com.bendourthe.milestone`), reopen, and confirm the Continue / Start over / Not now prompt appears with no issuer contact before a choice.

#### QG-2 - Benefits banner device check not run - MIGRATED to v0.11.0

- **Source phase**: v0.10.0 Phase 3
- **Plan reference**: docs/releases/v0/v0.10/plans/v0.10.0-refresh-and-benefits-fixes.md, Phase 3 Verification Expectation
- **Reason**: The emulator has no signed-in program and the owner's phone is running the 72-hour v0.9.0 test, so a live Benefits refresh with Amex and Chase could not run. The two-row layout was checked by an on-device Compose test at 360 dp and the per-card count by unit tests.
- **Suggested next step**: In the last phase's human testing on the phone: refresh Benefits with Amex and Chase signed in; confirm row 1 shows the program and stage, row 2 the card name and "(card X of Y)", and that the bar and "X of Y cards checked" move after each card of either program.

#### QG-3 - Details screens device check not run - MIGRATED to v0.11.0

- **Source phase**: v0.10.0 Phase 4
- **Plan reference**: docs/releases/v0/v0.10/plans/v0.10.0-refresh-and-benefits-fixes.md, Phase 4 Verification Expectation
- **Reason**: No signed-in program on the emulator and the owner's phone is in the 72-hour v0.9.0 test. The details screens were checked by instrumented navigation tests with stored data, not with live Amex and Chase reads, so the per-program "offers with terms" counts were not recorded.
- **Suggested next step**: In the last phase's human testing on the phone: tap a credit on a card page and check title, card, progress, period end, reminder status, enrollment, description and the terms area; tap an Amex and a Chase offer on the Offers page and check their terms or "Terms not provided by <issuer>"; after an Offers refresh, record each program's `offers with terms: n of m` log lines.

#### QG-4 - Benefit terms device check not run - MIGRATED to v0.11.0

- **Source phase**: v0.10.0 Phase 5
- **Plan reference**: docs/releases/v0/v0.10/plans/v0.10.0-refresh-and-benefits-fixes.md, Phase 5 Verification Expectation
- **Reason**: The terms reader was built from the owner's 2026-12-17 captures and proven on synthetic fixtures; no live Benefits refresh ran, because the emulator has no signed-in program and the owner's phone is in the v0.9.0 test. The Amex terms page's load time and the share of benefits whose title matches a terms heading (82 of 100 headings in the captures) are not yet measured live.
- **Suggested next step**: In the last phase's human testing on the phone: run a Benefits refresh with Amex and Chase; read the `benefits terms page: headings=N stored=M elapsed=` and `terms stored=` log lines; open several credits and check their terms and "Details read <date>"; on a card with no terms, tap "Load terms now" and check the terms arrive.

#### DF-5 - Chase terms are taken from the whole page, and an old product's terms stay until the next terms read - MIGRATED to v0.11.0

- **Source phase**: v0.10.0 Phase 6 (Tier 3 hostile review)
- **Plan reference**: docs/releases/v0/v0.10/plans/v0.10.0-refresh-and-benefits-fixes.md, Phase 5
- **Reason**: The Chase script reads every `div.termsAndConditions` block in the document. In the owner's captures all blocks sit in one panel for the selected card, but if Chase kept an earlier card's panel in the page after a card switch, that card's terms could be stored under the next card. Separately, a card whose product changed with the same last digits keeps the old product's terms until its next terms read (at most 30 days, or at once with "Load terms now"); a terms read now replaces the card's whole set (fixed in Phase 6).
- **Suggested next step**: In the owner's live Benefits refresh (QG-4), compare each Chase card's `terms stored=` count with its benefit count; if counts look shared between cards, limit the query to the selected card's panel.

#### DF-6 - Terms freshness is per card, and "does not publish terms" is inferred from a title match - MIGRATED to v0.11.0

- **Source phase**: v0.10.0 Phase 6 (Goal review)
- **Plan reference**: docs/releases/v0/v0.10/plans/v0.10.0-refresh-and-benefits-fixes.md, owner decision D5
- **Reason**: D5 says terms are read for benefits with none stored. The Amex terms page holds a whole product's terms, so the tier asks per card: a card with any terms younger than 30 days is not asked again, and a benefit whose title matches no heading (18 of 100 in the captures) shows "<Issuer> does not publish terms for this benefit" although the issuer may publish them under another heading. "Load terms now" appears only on a card with no terms at all.
- **Suggested next step**: After QG-4 measures the live match share, either widen the title match (for example on the benefit's description words) or change the wording to "No terms found for this benefit on <Issuer>'s terms page" and offer "Load terms now" on that benefit too.

#### MT-2 - A details navigation test fails rarely with a Compose threading check - MIGRATED to v0.11.0

- **Source phase**: v0.10.0 Phase 6 (device profile run 2)
- **Plan reference**: docs/releases/v0/v0.10/plans/v0.10.0-refresh-and-benefits-fixes.md, Phase 4 Stability Gate
- **Reason**: `BenefitsCategoryNavigationTest.aChangedPeriodStillOpensAndARemovedBenefitSaysSo` failed once in a 377-test run with `Detected multithreaded access to SnapshotStateObserver`, then passed in 3 class runs (27 of 27) and in every earlier run. The test changes the database from the test thread while `waitUntil` reads semantics from the test thread and the screen recomposes; the app code drives every UI change on the main thread.
- **Seen again 2026-12-18**: a run of `BenefitsCategoryNavigationTest` and `AmexOffersPageReaderTest` on `emulator-5554` failed 2 of 11 with the same `Detected multithreaded access to SnapshotStateObserver` error (main thread against thread 55); the rerun passed 11 of 11. The run printed no test names, so the next attempt should run with `-r` and keep the names.
- **Seen again 2026-12-19**: `AmexOffersPageReaderTest.readsOnlyTheSelectedCardsConfirmedMerchantRows` failed once in a 52-test run with `ChaseOfferActionPortTest` and `ChaseOffersSourceTest` (51 of 52 passed), then passed in 3 class runs (2 of 2 each). The page script it tests was not changed in that commit.
- **Suggested next step**: Keep the report folder of the next device run that fails this test (later runs overwrote run 2's report, so its stack trace is lost), then fix the cause the stack shows. The app collects the details state on the main thread, and a search found no documented Compose test pattern for this error, so a test change without the stack would be a guess.

#### MT-3 - A Chase reader test fails when it is the first test of a long emulator run - MIGRATED to v0.11.0

- **Source phase**: v0.10.0 owner phone test fixes (2026-12-18)
- **Plan reference**: docs/releases/v0/v0.10/plans/v0.10.0-refresh-and-benefits-fixes.md, owner decision D5
- **Reason**: `ChaseOffersSourceTest.issuerRewardAndMarketingDescriptionsAreRetainedWithoutOpeningAnOffer` failed in two full class runs (`expected:<2> but was:<0>`, log `chase discovery: account-list-unavailable`). In the second run it was the first test: 23 seconds passed before discovery started, then the fixture account list did not appear within its 15-second window. It passed 5 of 5 when run alone. The failing step comes before the freshness code changed that day.
- **Suggested next step**: Warm the WebView before the first Chase source test (one throwaway page load in a class setup), then run the class twice in full.

#### MT-5 - Device tests that time out only late in a long CI run - MIGRATED to v0.11.0

- **Source phase**: v0.10.0 and v0.10.1 publication (2026-12-21)
- **Plan reference**: docs/releases/v0/v0.10/plans/v0.10.0-refresh-and-benefits-fixes.md, 6.10
- **Reason**: Two release pull requests into `main` failed one device test each on the CI emulator, near the end of a run of about an hour, with code that had passed the same test an hour earlier on `develop`: #61 `PurchaseBenchmarkTest.purchaseResultDrawsWithinTwoHundredMillisecondsAtP95` ("Scenario completion: IllegalStateException", a 10 s or 60 s wait in `PurchaseLatencyScenario`), and #63 `SwipeNavigationTest.aRightSwipeMovesBackAndALeftSwipeMovesForwardOnlyAfterBack` ("Timed out waiting for 15000 ms"). Neither reproduced locally (purchase benchmark passed in 11.9 s; the swipe class passed 3 of 3), and each passed on one rerun of the failed jobs.
- **Suggested next step**: Record per-test durations from the CI platform report to see whether the emulator slows late in the run; then either give these waits a CI margin or run the benchmark profile on a fresh emulator before the long suite.
- **Update 2026-12-22**: the purchase benchmark failed the same way on #65. Cause found: `PurchaseLatencyScenario.sample()` read the result revision to wait for after the edit, and the worker can publish the edit's result first on a busy emulator, so the test waited for a revision that never came ("result frame not drawn"). The target is now taken before the edit; both benchmarks passed 3 of 3 on the emulator. `SwipeNavigationTest` (#63) stays open under this item.

#### MT-6 - Card library view-model tests fail rarely on a shared main dispatcher - MIGRATED to v0.11.0

- **Source phase**: v0.10.2 local gate (2026-12-22)
- **Plan reference**: docs/releases/v0/v0.10/plans/v0.10.0-refresh-and-benefits-fixes.md, 6.10
- **Reason**: In one full unit run, `CardLibraryViewModelTest.aCustomCardFromAnUnlistedProviderUsesItsOwnCurrencyAndCashPercent` and `twoCardsOfOneProductCanBeAddedRenamedAndOneRemoved` failed with `Dispatchers.Main is used concurrently with setting it` (and a teardown `lateinit property db has not been initialized`). The class passed alone and in the next full run; v0.10.2 does not touch the card library.
- **Suggested next step**: Set and reset the test main dispatcher in one rule shared by the class, so another test's dispatcher cannot overlap its setup.

#### DF-9 - Legacy G01 - MIGRATED to v0.11.0

- **Legacy ID**: G01
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G01); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G01 | Citi ThankYou Points shows Unsupported: sign-in has not been tested yet. | An account to run a feasibility session against. | Feasibility record; carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-1 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-1 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-1 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-1 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-1 on 2026-12-12

- **Migrated from**: v0.8.1#DF-41 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-1 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

#### DF-10 - Legacy G02 - MIGRATED to v0.11.0

- **Legacy ID**: G02
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G02); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G02 | Bilt Rewards shows Unsupported: sign-in has not been tested yet. | An account to run a feasibility session against. | Feasibility record; carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-2 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-2 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-2 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-2 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-2 on 2026-12-12

- **Migrated from**: v0.8.1#DF-42 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-2 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

#### DF-11 - Legacy G03 - MIGRATED to v0.11.0

- **Legacy ID**: G03
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G03); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G03 | American Airlines AAdvantage shows Unsupported: sign-in has not been tested yet. | An account to run a feasibility session against. | Feasibility record; carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-3 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-3 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-3 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-3 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-3 on 2026-12-12

- **Migrated from**: v0.8.1#DF-43 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-3 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

#### DF-12 - Legacy G04 - MIGRATED to v0.11.0

- **Legacy ID**: G04
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G04); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G04 | British Airways Club shows Unsupported: sign-in has not been tested yet. | An account to run a feasibility session against. | Feasibility record; carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-4 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-4 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-4 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-4 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-4 on 2026-12-12

- **Migrated from**: v0.8.1#DF-44 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-4 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

#### DF-13 - Legacy G05 - MIGRATED to v0.11.0

- **Legacy ID**: G05
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G05); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G05 | Delta SkyMiles needed a sync approach other than manual entry, which was rejected as a decision. Its page went blank after sign-in. Root cause found for United (G06): MileStone's WebViews laid pages out with a zero viewport height, so every `vh` length was 0. Fixed in `WebViewConfig`. Signing in over Site check then showed that Delta asks for a personal or business account and afterward shows its home page with the miles in the header, and the catalog now reads them (`DELTA_XPATH`, synthetic fixture `delta.html`). The first Add program attempt timed out because the hidden browser stayed on the signed-out home page, which shows no form; a headless session with a saved sign-in now opens the program's sign-in page once when its balance page times out signed out. The hidden sign-in then reached the personal or business choice and stopped there (a page with 5 buttons and no fields); after Personal was chosen in the sign-in window, Delta read its miles on every refresh. The hidden sign-in now presses Personal when a page offers Personal and Business. A later remove and re-add of Delta still ended in the sign-in window after 2 to 3 minutes of hidden sign-in, and the stop reason was lost because the phone's log had rotated; since then MileStone keeps its own diagnostics file (hosts, page shapes, stop reasons only). Its first record: the hidden sign-in submitted, landed on a page with 5 buttons and no fields, and waited 2 minutes before stopping as unfinished; the in-run retry then read the miles in 3 s, so the sign-in had worked. Since then, a page after the password that asks for nothing opens the balance page once (unit test in `AutoSignInSessionTest`). Delta's session ends within about 30 minutes, so every keep-alive after that lands signed out; since the quiet keep-alive clarification of [ADR-0005](../../../decisions/0005-sign-in-only-on-open-with-stop-reasons.md), those misses leave the tile unchanged. A manual Refresh took about 98 s; a hidden sign-in now starts at Delta's sign-in page and skips the session read once a read has found the session ended (same ADR, faster sign-in clarification). | One Add program sign-in that finishes without anyone using the phone. | Feasibility record; carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-5 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-5 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-5 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-5 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-5 on 2026-12-12

- **Migrated from**: v0.8.1#DF-45 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-5 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

#### DF-14 - Legacy G06 - MIGRATED to v0.11.0

- **Legacy ID**: G06
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G06); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G06 | United MileagePlus does not sync yet. The empty sign-in had one cause: `100vh` measured 0 px in MileStone's WebViews (emulator), collapsing United's sign-in panel. Fixed; the panel now renders, and the catalog opens `/en/us/myunited`, which shows sign-in by itself (the old address was a 404 page). Signing in over Site check (MileagePlus number, password, texted code) showed the number under the MILES heading, and the catalog now reads it (`UNITED_CSS`, synthetic fixture `united.html`). A later remove and re-add still opened the sign-in window. A texted-code box named only by its label (no code-like name or autocomplete) was not recognized; the page script now reads field labels (instrumented fixture `code-by-label.html`), unconfirmed on the live site. The diagnostics file shows the hidden sign-in filling the username, then the password, then stopping on a page with 6 text boxes, no box marked as a code, a "remember this device" checkbox, and text-message wording; United most likely splits the code into one box per digit. The page script now types a code into 4 to 8 single-character boxes (instrumented fixture `code-by-digits.html`), and a stop logs each text box's type, autocomplete token, length limit, and input mode. | One Add program sign-in and one balance read on a device, or the diagnostics file of the next attempt. | Feasibility record; carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-6 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-6 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-6 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-6 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-6 on 2026-12-12

- **Migrated from**: v0.8.1#DF-46 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-6 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

#### DF-15 - Legacy G17 - MIGRATED to v0.11.0

- **Legacy ID**: G17
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G17); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G17 | Amex and Capital One stopped as `Password refused` although the saved sign-in worked from the tile menu, and their menus offered no Refresh. Any password form seen after submit counted as refused. Now only a visible site error counts; a form back with no error is unfinished and may be retried, Refresh shows on every syncing tile, and Refresh clears a paused sign-in ([ADR-0005](../../../decisions/0005-sign-in-only-on-open-with-stop-reasons.md), clarification). Why their hidden sign-in leaves the form on screen is not yet known. Capital One stopped as refused again with the same shape (username and password typed, form up about 16 s later, one checkbox, six buttons, no code box, no HTTP error after submit). Since then only an on-screen marker that appeared or changed after typing counts as a refusal, and each stop logs error-marker counts ([ADR-0005](../../../decisions/0005-sign-in-only-on-open-with-stop-reasons.md), error-marker clarification; fixtures `standing-notice-signin.html` and `refused-in-standing-notice.html`). Refresh on the Capital One tile was confirmed on a device to reconnect it with that build. A later global refresh stopped Capital One as refused again, with no message and one non-password box marked invalid; such a box no longer counts as a refusal (ADR-0005, Capital One username clarification), but why Capital One rejects the typed username is unknown. | One Amex stop or success with this build; one Capital One global refresh with the build that ignores a username marked invalid. | ADR-0005; carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-7 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-7 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-7 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-7 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-7 on 2026-12-12

- **Migrated from**: v0.8.1#DF-47 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-7 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

#### DF-16 - Legacy G16 - MIGRATED to v0.11.0

- **Legacy ID**: G16
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G16); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G16 | World of Hyatt's automatic sign-in is judged refused after filling only the password. One attempt logged no HTTP error after submit, so Hyatt rejected nothing: the page found no username box, and a password box was still showing afterward. On the emulator Hyatt serves a bot-protection challenge page (two scripts and an iframe, matching Kasada), so its form can be inspected only on a physical device. Since then, a stop like this opens the site instead of asking for the password again. Later attempts met a page with one password box and two buttons; the fill pressed the form's first button, which can be a typeless show-password toggle, so the submit now prefers a Sign in style label and skips reveal toggles (fixture `identity-first.html` proves it). The real flow was then found: Hyatt's email step emails a sign-in link that cannot open in MileStone, and its "Sign in with password" choice, which is not a button or a link with an address, leads to email, password, and last name; signing in by hand that way succeeded. The route search now covers any visible element labeled exactly as the route (fixture `password-route.html` proves it). After a manual sign-in, a refresh on opening reads the balance, but every background keep-alive refresh is sent to `world.hyatt.com`, which is outside Hyatt's allowed hosts, then times out on a near-empty `www.hyatt.com` page. | Confirm the next automatic Hyatt sign-in on a device; find why only the background refresh is sent to `world.hyatt.com` before deciding whether that host belongs in the feasibility record. | Phase 9; carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **v0.9.0 Phase 8 (2026-12-16)**: still open; it closes only on a physical-device result, because the emulator gets Hyatt's Kasada challenge. The row's host question is outdated: `world.hyatt.com` has been in Hyatt's allowed hosts since v0.1.0 (commit `a3de3e4`). What remains is why a background read stops on a near-empty `www.hyatt.com` page. Since Phase 5, a keep-alive read that lands on Hyatt's sign-in page signs in once by itself. Needed: on the owner's phone, the Phase 1 diagnostics lines (`page shape`, `methods=`, `sign-in stopped`) from one Hyatt keep-alive after its session ends.
- **Migrated from**: v0.4.0#DF-8 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-8 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-8 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-8 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-8 on 2026-12-12

- **Migrated from**: v0.8.1#DF-48 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-8 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

#### DF-17 - Legacy G08 - MIGRATED to v0.11.0

- **Legacy ID**: G08
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G08); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G08 | The portrait lock does not apply on unfolded foldable screens: Android 16 ignores orientation locks on screens 600 dp wide or more. | None; platform behavior. | Phase 4; carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-9 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-9 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-9 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-9 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-9 on 2026-12-12

- **Migrated from**: v0.8.1#DF-49 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-9 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

#### DF-18 - Legacy G11 - MIGRATED to v0.11.0

- **Legacy ID**: G11
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G11); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G11 | Texted-code entry and the "text me" choice have unit coverage but have not run on a live page: no bank asked for a code during the automatic sign-ins tried so far. | A bank that sends a verification text during an automatic sign-in. | ADR-0004; carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-10 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-10 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-10 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-10 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-10 on 2026-12-12

- **Migrated from**: v0.8.1#DF-50 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-10 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

#### DF-19 - Legacy G12 - MIGRATED to v0.11.0

- **Legacy ID**: G12
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G12); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G12 | Capital One's first automatic sign-in after a save stopped twice on its verification site and then worked; the controls left on the page were not captured because the phone's log buffer rotated. | The sign-in shape log on the next stop. | ADR-0004; carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **v0.9.0 Phase 8 (2026-12-16)**: still open; no capture of Capital One's verification page exists, so no `capitalone-verification.html` fixture could be built. Needed: from the owner's phone, the Phase 1 `methods=` line and the `sign-in stopped` shape and error-marker lines of one Capital One sign-in that reaches its verification site, or a capture-build capture of that page (structure only, kept in `fixtures-private`). With those, the method router either handles the page or the page becomes a fixture.
- **Migrated from**: v0.4.0#DF-11 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-11 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-11 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-11 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-11 on 2026-12-12

- **Migrated from**: v0.8.1#DF-51 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-11 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

#### DF-20 - Legacy G14 - MIGRATED to v0.11.0

- **Legacy ID**: G14
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G14); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G14 | Air Canada Aeroplan cannot sign in by itself: its sign-in form opens only from a button on the Air Canada page, so the hidden sign-in lands on a page it does not recognize. The user signs in once on the site, and again whenever the session ends (it lasted under 26 hours in one test). The hidden sign-in now presses a visible "Sign in" control once on a page with no form; Aeroplan then reaches a third page with only 7 elements and no form, likely an interstitial. A later attempt submitted, went through 11 pages, and stopped on an Air Canada page that is not the account page: no password box, no choice buttons, no send-code button, three text boxes, one checkbox, and 21 buttons. The shape alone cannot tell a verification step from a signed-out page with a booking form. One hidden sign-in submitted on `www.aircanada.com` and read the balance 25 s later without help, the first automatic Aeroplan sign-in on record. | A capture of the signed-out Air Canada page and of the page after "Sign in", to see what the near-empty page waits for. | Phase 8; carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **v0.9.0 Phase 8 (2026-12-16)**: still open; no capture of the signed-out Air Canada page or of the page after "Sign in" exists in saved evidence (`fixtures-private` holds only Amex pages), so no `aeroplan-open-form-button.html` fixture was built and `extract.js` was not changed. Needed: capture-build captures of the signed-out `www.aircanada.com` page and of the near-empty page after the "Sign in" press, structure only.
- **Migrated from**: v0.4.0#DF-12 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-12 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-12 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-12 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-12 on 2026-12-12

- **Migrated from**: v0.8.1#DF-52 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-12 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

#### DF-21 - Legacy G18 - MIGRATED to v0.11.0

- **Legacy ID**: G18
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G18); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G18 | Delta SkyMiles, Marriott Bonvoy, and United MileagePlus have no private capture, so `ExtractorFixtureTest` skips them by name (3 skips). Their selectors are checked by the synthetic fixtures `delta.html`, `marriott.html`, and `united.html`, and by live reads on a device. Live reads were chosen as the evidence over another capture session. | A capture of each balance page from the capture build, if a selector ever needs rework. | Decision; carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-13 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-13 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-13 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-13 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-13 on 2026-12-12

- **Migrated from**: v0.8.1#DF-53 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-13 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

#### DF-22 - Legacy G19 - MIGRATED to v0.11.0

- **Legacy ID**: G19
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G19); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G19 | The WebViews may still send an `X-Requested-With` header naming the app: `WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST` is a restricted API in the current `androidx.webkit` and fails lint `RestrictedApi`, so it is not cleared. Whether the header is absent on a device was never confirmed. | Check one program's request headers on a device, or clear the header once the API is public. | Phase 2; carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-14 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-14 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-14 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-14 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-14 on 2026-12-12

- **Migrated from**: v0.8.1#DF-54 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-14 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

#### DF-23 - Legacy G20 - MIGRATED to v0.11.0

- **Legacy ID**: G20
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G20); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G20 | The Phase 2 Site check tool (`SiteCheckActivity`, debug source set only, absent from release and capture builds) is kept, although plan 10.1 expected it gone: it is the tool for the open site evidence of G05, G06, G14, and G16. | Remove it when those gaps close. | Phase 10; carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-15 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-15 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-15 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-15 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-15 on 2026-12-12

- **Migrated from**: v0.8.1#DF-55 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-15 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

#### DF-24 - Legacy G21 - MIGRATED to v0.11.0

- **Legacy ID**: G21
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G21); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G21 | A real balance drop of more than 90% (spending nearly all points) is never accepted by a background or manual refresh: `checkPlausible` keeps the old balance as `Implausible`, and only an attended sign-in applies it. | Accept a repeated identical low read, or show the new value with a confirm action. | Tier 3 review; carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-16 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-16 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-16 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-16 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-16 on 2026-12-12

- **Migrated from**: v0.8.1#DF-56 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-16 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

#### DF-25 - Legacy G22 - MIGRATED to v0.11.0

- **Legacy ID**: G22
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G22); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G22 | Sign-in edge cases from the Tier 3 hostile review, not reproduced: a refusal the site shows only in a plain element or on the username box is not recognized, so the password may be pressed again and stops as unfinished (blocked on the third); a refusal whose diagnostics callback never returns can end as a retryable timeout without blocking; a standing alert on the page after a sign-in can count as refused; a transient Keystore error deletes the saved sign-in; the opening summary can list a program whose refresh was cancelled. | Watch the diagnostics file for these shapes; fix each with a fixture when one appears on a live site. | Tier 3 review; carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **v0.9.0 Phase 8 (2026-12-16)**: three of the five cases are fixed with fixtures.
  - A refusal shown only as plain text or under the username box now counts as refused when it appeared after the sign-in was typed: `refused-plain-text.html` and `refused-username-box.html`, with `standing-help-text-signin.html` proving that standing text never counts.
  - A refusal whose diagnostics callback never returns is now delivered after 3 s: `refused-diagnostics-hang.html`.
  - A standing alert judged refused was already covered by `standing-notice-signin.html` and `refused-in-standing-notice.html`.
  - Still open and out of the plan's scope: a transient Keystore error deletes the saved sign-in (a vault change), and the opening summary can list a cancelled refresh (a dashboard change).
- **Migrated from**: v0.4.0#DF-17 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-17 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-17 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-17 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-17 on 2026-12-12

- **Migrated from**: v0.8.1#DF-57 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-17 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

#### DF-26 - Legacy G23 - MIGRATED to v0.11.0

- **Legacy ID**: G23
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G23); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G23 | Accessibility items needing a device: at 200% font the tile name may shrink to one or two letters and the header title may overlap the centered mark; the monogram text scales with font size inside a fixed badge; turning animations off mid-session is only picked up on the next start; sign-in messages raised outside the dashboard show only on return to it. | Check on a device at the largest font size and fix what shows. | Tier 3 review; carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-18 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-18 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-18 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-18 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-18 on 2026-12-12

- **Migrated from**: v0.8.1#DF-58 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-18 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

#### DF-27 - Legacy G15 - MIGRATED to v0.11.0

- **Legacy ID**: G15
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G15); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G15 | CI cannot run the instrumented suite (`connectedDebugAndroidTest` needs a device) or the private fixture tests (their inputs are gitignored), so both run only on a developer machine. | Run both locally before each release and quote them in the last-phase evidence. | Phase 10; carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-19 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-19 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-19 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-19 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-19 on 2026-12-12

- **Migrated from**: v0.8.1#DF-59 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-19 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

#### DF-28 - Legacy G25 - MIGRATED to v0.11.0

- **Legacy ID**: G25
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G25); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G25 | Task T005 (the capture session) is done, but the completion checker can never mark it met: its plan line ends in `(gitignored)`, which the checker reads as the task's file path. Kept by the owner's decision (2026-11-12) rather than editing the frozen plan. | Future plans name a tracked file as the path of an owner step. | v0.2.0 Phase 2 (QG); carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-20 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-20 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-20 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-20 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-20 on 2026-12-12

- **Migrated from**: v0.8.1#DF-60 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-20 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

#### DF-29 - Legacy G26 - MIGRATED to v0.11.0

- **Legacy ID**: G26
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G26); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G26 | Task T025 (CI/CD reconciliation) names `.github/workflows/ci.yml` as its path; the comparison found no change needed, so no commit touches that file and the checker cannot mark T025 met. | Future plans name the evidence file as the path of a comparison that may change nothing. | v0.2.0 Phase 6 (QG); carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-21 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-21 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-21 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-21 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-21 on 2026-12-12

- **Migrated from**: v0.8.1#DF-61 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-21 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

#### DF-30 - Legacy G31 - MIGRATED to v0.11.0

- **Legacy ID**: G31
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G31); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G31 | A benefit reminder opens its card page by starting the app fresh (the intent clears the task), because `MainActivity` does not pass new intents on and was outside v0.2.0's write paths. | Handle `onNewIntent` in `MainActivity` and route to the card page without a restart. | v0.2.0 Phase 5 (NI); carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-22 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-22 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-22 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-22 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-22 on 2026-12-12

- **Migrated from**: v0.8.1#DF-62 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-22 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

#### DF-31 - Legacy G33 - MIGRATED to v0.11.0

- **Legacy ID**: G33
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G33); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G33 | Period labels near their edges: a single-month label read in the next month (for example "Dec" read on Jan 2) resolves to the next December, and yearly labels ("Annual") are understood but the page script reports only month labels. Tiles skip ended periods and reminders need a period end within the lead time, so no wrong reminder results. | Adjust once a live capture shows such a label. | v0.2.0 Phase 6 deep pass (WN); carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-23 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-23 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-23 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-23 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-23 on 2026-12-12

- **Migrated from**: v0.8.1#DF-63 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-23 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

#### DF-32 - Legacy G34 - MIGRATED to v0.11.0

- **Legacy ID**: G34
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G34); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G34 | During an all-programs refresh on 2026-11-12, Marriott Bonvoy and Hilton Honors stopped as `Timed out`; one or two manual refreshes then read them. A timed-out read is not retried by itself, and the owner expects it to be. | Read the diagnostics lines of the next such stop, then retry a timed-out read once within the same refresh if the cause is transient. | v0.3.0 Phase 1 owner session (BG); carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-24 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-24 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-24 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-24 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-24 on 2026-12-12

- **Migrated from**: v0.8.1#DF-64 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-24 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

#### DF-33 - Legacy G35 - MIGRATED to v0.11.0

- **Legacy ID**: G35
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G35); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G35 | A texted code that MileStone reads (Air Canada, 2026-11-12) stays in the phone's Messages. Android lets only the default SMS app delete texts, and MileStone reads them through the incoming-text broadcast, so it cannot delete them. | Decide between leaving the texts, offering a notification that opens Messages, or another code source; deletion itself needs MileStone to be the default SMS app. | v0.3.0 Phase 1 owner session (NI); carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-25 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-25 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-25 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-25 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-25 on 2026-12-12

- **Migrated from**: v0.8.1#DF-65 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-25 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

#### DF-34 - Legacy G38 - MIGRATED to v0.11.0

- **Legacy ID**: G38
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G38); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G38 | The capture build no longer saves a balance after a read: to keep the window open it holds back the read events, because `SignInViewModel` saves and closes in one step and is outside v0.3.0's write paths. The capture build is uninstalled after each session, so no stored data depends on it. | Split the save from the close in `SignInViewModel` in a plan that owns `ui/auth/`. | v0.3.0 Phase 1 T001 (NI); carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-26 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-26 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-26 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-26 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-26 on 2026-12-12

- **Migrated from**: v0.8.1#DF-66 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-26 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

#### DF-35 - Legacy G41 - MIGRATED to v0.11.0

- **Legacy ID**: G41
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G41); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G41 | Leaving MileStone during a refresh stops it: on 2026-11-12 a refresh whose balance was already read lost its benefits read after 16.8 s (`read=0 ... stop=budget`), and another stopped right after the automatic sign-in; the tile then showed the old update time with no message. | Keep a started refresh running when the app goes to the background (a foreground service or WorkManager work that owns the hidden WebView), or show that it stopped and offer to resume. | v0.3.0 Phase 4 owner check (BG); carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-27 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4
- **Mitigation in v0.5.0**: a benefits read cancelled because MileStone left the screen now starts again the next time MileStone returns, even when no balance is due (`SyncManager.resumeBenefits`; `SyncManagerBenefitsTest.aBenefitsReadCancelledByLeavingTheScreenStartsAgainOnReturn`, which fails without the fix). Observed on the phone on 2026-11-20: "Benefits read for amex started again after MileStone returned to the screen". The balance refresh itself still stops when MileStone leaves the screen, so this item stays open.

- **Migrated from**: v0.5.0#DF-27 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-27 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-27 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-27 on 2026-12-12

- **Migrated from**: v0.8.1#DF-67 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-27 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

#### DF-36 - Legacy G46 - MIGRATED to v0.11.0

- **Legacy ID**: G46
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G46); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G46 | An earlier full emulator run failed in BridgeFixtureTest teardown: ActivityScenario.close could not reach DESTROYED and last saw PAUSED. The exact case passed alone; no root cause is confirmed. After cold-booting only the unresponsive assigned emulator, the current full suite passes 35/35 without skips or suppression. | Owner: Android test infrastructure maintainer. Retain this historical stability warning; if it recurs, capture lifecycle callbacks and UI-thread state in the full-order run before changing timeouts or suppressing errors. The current local gate is green, but recovery alone does not prove a root-cause fix. | v0.3.0 Phase 4 T025, final-validation.json (WN); carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-28 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-28 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-28 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-28 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-28 on 2026-12-12

- **Migrated from**: v0.8.1#DF-68 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-28 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

#### DF-37 - Extra sign-in success depends on the Rewards balance - MIGRATED to v0.11.0

- **Source phase**: v0.5.0 Phase 4 (T010)
- **Plan reference**: docs/archives/v0/v0.5/development/history/2026-11-20-v0.5.0-phase-4-personal-business.md, Plan delta
- **Reason**: An extra Chase sign-in is recorded as signed in when the site shows the Chase Rewards balance. A business-only login might not show it, and the sign-in would then stay "not signed in".
- **Suggested next step**: Owner adds a second (business) sign-in during live acceptance; if it stays "not signed in", record success on reaching the signed-in dashboard instead.

- **Migrated from**: v0.5.0#DF-30 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-29 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-29 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-29 on 2026-12-12

- **Migrated from**: v0.8.1#DF-69 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-29 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

#### DF-38 - Card-selector option ids are masked in captures - MIGRATED to v0.11.0

- **Source phase**: v0.5.0 Phase 3 (T008)
- **Plan reference**: docs/archives/v0/v0.5/development/planning/chase-capture-structure-20261120.json
- **Reason**: The sanitizer masks the selector sheet's radio ids with '#', so the private-capture test checks id presence only. The reader binds cards through an HMAC of the option id, which assumes the live id is stable across visits.
- **Suggested next step**: During live acceptance, refresh twice and confirm the same cards keep their benefits (no duplicate cards); if cards duplicate, bind on the card name and ending instead.
- **Mitigation in v0.5.0**: a complete list that shares no card with a sign-in's coverage now changes nothing (`InventoryOutcome.UNMATCHED`), so changing ids cannot delete every card. The cost is that an account whose cards are all genuinely replaced at once keeps the old cards until a later list shares one.

- **Migrated from**: v0.5.0#DF-31 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-30 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-30 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-30 on 2026-12-12

- **Migrated from**: v0.8.1#DF-70 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-30 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

#### DF-39 - Welcome offers are not classified from Chase text - MIGRATED to v0.11.0

- **Source phase**: v0.5.0 Phase 5 (T019 Goal-vs-codebase review)
- **Plan reference**: docs/archives/v0/v0.5/plans/v0.5.0-chase-benefits.md, Goal ("welcome information") and T008
- **Reason**: Chase rows map to listed benefits and the progress bar to a spend tracker; nothing marks a row or tracker as the welcome offer. The plan allows manual welcome setup where the source does not expose it, and that path is unchanged.
- **Suggested next step**: During live acceptance, note whether Chase labels the welcome offer; if it does, classify that wording as the welcome tracker.

- **Migrated from**: v0.5.0#DF-32 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-31 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-31 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-31 on 2026-12-12

- **Migrated from**: v0.8.1#DF-71 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-31 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

#### DF-40 - No way to link two cards the app keeps apart - MIGRATED to v0.11.0

- **Source phase**: v0.5.0 Phase 5 (T019)
- **Plan reference**: ADR-0009 identity rules; T004
- **Reason**: When a binding is ambiguous, the app keeps cards separate rather than merging them, and there is no user action to link them.
- **Suggested next step**: Add a "Same card as" action only if the owner sees a duplicate during live acceptance.

- **Migrated from**: v0.5.0#DF-33 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-32 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-32 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-32 on 2026-12-12

- **Migrated from**: v0.8.1#DF-72 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-32 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

#### DF-41 - Any phone or number field on the path ends the read as signed out - MIGRATED to v0.11.0

- **Source phase**: v0.5.0 Phase 5 (T018 adversarial pass)
- **Plan reference**: Phase 3 security review (identity-check stop)
- **Reason**: The script stops on any visible tel or number input, or a radio outside the selector, to avoid answering an identity check. A quick-pay amount field or a survey on the dashboard would make every Chase read stop as signed out. No data is lost.
- **Suggested next step**: If live reads stop as signed out while the site is signed in, narrow the check to code fields and radios inside dialogs or forms.

- **Migrated from**: v0.5.0#DF-34 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-33 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-33 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-33 on 2026-12-12

- **Migrated from**: v0.8.1#DF-73 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-33 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

#### DF-42 - Chase timing beyond the fixtures - MIGRATED to v0.11.0

- **Source phase**: v0.5.0 Phase 5 (T018)
- **Plan reference**: Owner Generalization Requirement (21+ cards, lazy inventories)
- **Reason**: A selector with more than 20 cards is posted as incomplete (no removals) and not tested; a ten-card account that reloads per card read in 25.4 s on the emulator, but larger accounts may reach the 120000 ms budget, leaving later cards unread until the next refresh.
- **Suggested next step**: Add a 21-card fixture case; read the live per-card time from count-only logs during acceptance.

- **Migrated from**: v0.5.0#DF-36 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Current v0.6 qualification, 2026-11-28**: The inherited 20-card cutoff is repaired with a Chase-only 128-option bound under the unchanged 256 KiB bridge limit. Valid 21-card unit/native input first fails, then all 13 parser/protocol JVM cases and 19 affected native cases pass on identical production APK 4c16fa26. The wrapped worst-case bound passes and bound-plus-one rejects. The 21-card full-reload fixture reads all cards in 53274 ms within the unchanged 120000 ms budget; native129 overflow remains partial128 with selection outside the prefix and preserves a stored absent tail, benefits and coverage. chase-inventory-bounded-proof.json retains all origins, including the corrected native-test constructor compile failure. This is synthetic coverage, not live timing or a guarantee of all128 benefit reads in one pass. DF-35 remains open for live source qualification; no new capture or budget increase is requested.

- **Migrated from**: v0.6.0#DF-35 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-34 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-34 on 2026-12-12

- **Migrated from**: v0.8.1#DF-74 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-34 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

#### DF-43 - Chase path restart not yet measured live - MIGRATED to v0.11.0

- **Source phase**: v0.5.0 Phase 5 owner live acceptance (2026-11-20)
- **Plan reference**: Definition of Done item 4 (three live reads within 120000 ms)
- **Reason**: Before the fixes, live reads stopped at the menu sheet (`navigation at benefits`, then `noControl at benefits`) and twice at the Benefits page (`navigation at page`, 17161 ms and 27291 ms); one read listed and read all 3 cards in 18069 ms. The page step now waits 25 s and the path restarts once from the dashboard, both proven only on the Chase-shaped emulator fixture.
- **Suggested next step**: Read the count-only `chase benefits` lines after the next three phone refreshes; if `benefits path started over` is followed by another stop, compare its `counts (...)` line with the captured structure before changing selectors.

- **Migrated from**: v0.5.0#DF-37 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-36 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-35 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7


- **Migrated from**: v0.6.0#DF-37 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-36 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-35 on 2026-12-12

- **Migrated from**: v0.8.1#DF-75 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-35 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

#### DF-44 - Chase home-page grouping seen in one capture - MIGRATED to v0.11.0

- **Source phase**: v0.5.0 Phase 5 owner live acceptance (2026-11-21)
- **Plan reference**: ADR-0009 amendment 2026-11-21 (`homeGroup` selector)
- **Reason**: The grouping (`[data-testid=account-accordion-subdivision]`, a "PERSONAL" heading, a business name for the other group) appears in the 3-card capture only; the 2-card personal-only capture has no groups. A page without groups simply sends no flags, and the product rules still apply.
- **Suggested next step**: After a live read, confirm the business card stays under Business when its name and the product list do not already say so.

- **Migrated from**: v0.5.0#DF-39 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-38 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-37 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-37 on 2026-12-12

- **Migrated from**: v0.8.1#DF-76 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-36 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

#### DF-45 - Decide whether issuer card artwork may ship publicly - MIGRATED to v0.11.0

- **Source phase**: v0.8.0 Phase 2 (T005), split from DF-36
- **Plan reference**: docs/archives/v0/v0.8/plans/v0.8.0-adoption-cardpointers.md, sub-task 2.2
- **Reason**: The bundled JPEG artwork is the issuers' trademarked card art, kept for this personal app. The v0.8 catalog workflow keeps the product list current but cannot settle whether that artwork may ship in a public build. New library products have no artwork and show the drawn card face.
- **Suggested next step**: Owner decision before any public distribution: keep the artwork private-build only, replace it with drawn faces, or obtain permission.

- **Carried from**: v0.8.0#DF-39 on 2026-12-12

- **Migrated from**: v0.8.1#DF-77 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-37 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

#### NI-1 - No explicit library binding for an unrecognized connected card - MIGRATED to v0.11.0

- **Source phase**: v0.8.0 Phase 6 (T017)
- **Plan reference**: docs/archives/v0/v0.8/plans/v0.8.0-adoption-cardpointers.md, sub-task 6.2
- **Reason**: A connected card reaches its library template only through the frozen `CardProducts.match()`. The plan allows an explicit user binding where `match()` returns null, reusing the OfferCardMatchDialog pattern. It was not built, because it needs its own stored binding and conflict rules. Such a card shows "Card rules not in the library" and gets an incomplete estimate.
- **Suggested next step**: Add a per-card binding row (connected CardKey to a library product id), offered only when `match()` is null, with a test proving it never overrides a non-null match.

- **Carried from**: v0.8.0#NI-1 on 2026-12-12

- **Migrated from**: v0.8.1#NI-3 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#NI-1 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

#### NI-2 - No editors for cap usage or per-card rate overrides - MIGRATED to v0.11.0

- **Source phase**: v0.8.0 Phase 7 Tier 3 deep pass (implementation-convergence review, 2026-12-12)
- **Plan reference**: docs/archives/v0/v0.8/plans/v0.8.0-adoption-cardpointers.md, sub-tasks 3.2 and 6.2
- **Reason**: The repository stores cap usage and rate overrides per card, and the calculator uses them, but the screens only edit a card's point value. When cap usage is unknown, the Purchase screen says the cap assumes nothing spent yet and keeps that part conditional, so no value is overstated.
- **Suggested next step**: Add a per-card assumptions editor (cap usage per capped category, rate override per category) on the library's manual-card rows and in the Purchase estimate.

- **Carried from**: v0.8.0#NI-2 on 2026-12-12

- **Migrated from**: v0.8.1#NI-4 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#NI-2 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

#### DF-46 - Catalog fetch checks DNS separately from the connection - MIGRATED to v0.11.0

- **Source phase**: v0.8.0 Phase 7 Tier 3 deep pass (adversarial review, 2026-12-12)
- **Plan reference**: docs/archives/v0/v0.8/plans/v0.8.0-adoption-cardpointers.md, sub-task 2.2
- **Reason**: `scripts/card_catalog.py fetch` checks that a reviewed host resolves only to public addresses, then lets urllib resolve it again for the connection. A hostile DNS answer between the two could reach a private address. The tool runs only on an author's machine, against issuer hosts from the reviewed list, and never in the app.
- **Suggested next step**: Connect to the checked address directly (pin the resolved IP with SNI set to the host), or run the fetch only behind an egress-restricted proxy.

- **Carried from**: v0.8.0#DF-40 on 2026-12-12

- **Migrated from**: v0.8.1#DF-78 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-38 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

#### DF-47 - Search shows a generic note for a credit without amounts - MIGRATED to v0.11.0

- **Source phase**: v0.8.1 Phase 2 Tier 3 deep pass (adversarial review, 2026-12-12)
- **Plan reference**: docs/archives/v0/v0.8/plans/v0.8.1-benefit-progress-hotfix.md, sub-task 1.7
- **Reason**: Search builds its rows without the card's read state, so a credit without amounts shows "Amounts not read yet" there, while the card page can show "Not read in the last refresh (date)" when the last read skipped its trackers.
- **Suggested next step**: Pass the card's `MissingAmountsContext` into the Search row builder in `SearchViewModel` and show `missingAmountsReason`.

- **Migrated from**: v0.8.1#DF-79 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-39 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

#### DF-48 - A card whose activity page is cut on its first read stores no trackers - MIGRATED to v0.11.0

- **Source phase**: v0.8.1 Phase 2 Tier 3 deep pass (fix cycle 1, 2026-12-12)
- **Plan reference**: docs/archives/v0/v0.8/plans/v0.8.1-benefit-progress-hotfix.md, sub-task 1.4
- **Reason**: A Rewards page that still shows its activity link now supplies no tracker coverage, so a cut never replaces stored activity trackers with the Rewards page's partial set. A card with no stored trackers yet (its first read) therefore gets none until a read reaches its activity page. With the sized budget a cut needs very slow pages.
- **Suggested next step**: When a card has no stored trackers, store the Rewards trackers without marking the tracker sections as read, or retry its activity page once at the end of the read.

- **Migrated from**: v0.8.1#DF-81 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-41 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

#### DF-49 - Some bot checks cannot be seen from the page - MIGRATED to v0.11.0

- **Source phase**: v0.9.0 Phase 1 (T003)
- **Plan reference**: docs/releases/v0/v0.9/plans/v0.9.0-sign-in-robustness.md, 1.2 CAPTCHA stop
- **Reason**: The page script detects a robot check by visible frames, elements and text. Kasada challenges are invisible to the page (the site answers with HTTP 429 and no visible challenge), and a Cloudflare Turnstile widget's own checkbox sits inside a cross-origin frame, so an interactive Turnstile counts only when the page also says "verify you are human". Such a page ends as a timeout or an unfinished sign-in instead of a robot-check stop.
- **Suggested next step**: When the owner's 72-hour diagnostics (Phase 9.9) show an unfinished stop with HTTP 429 or a Turnstile frame, add that structure as a fixture and treat it as a challenge.

- **Migrated from**: v0.9.0#DF-42 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

#### DF-50 - Erasing a session profile that was never created can crash in WebView - MIGRATED to v0.11.0

- **Source phase**: v0.9.0 Phase 5 (T020, functional check of the debug end-session receiver)
- **Plan reference**: docs/releases/v0/v0.9/plans/v0.9.0-sign-in-robustness.md, 5.2 debug receiver
- **Reason**: On the API 36 test emulator, `ProfileStore.getProfile` for a program whose profile was never created threw a `NullPointerException` inside WebView (`ProfileImpl.<init>`) instead of returning null, and the process died. The debug receiver now checks `profileNames()` first. `SessionProfiles.signOut` calls the same `clearProfileData` without that check; whether a signed-out program can lack a profile, and whether the crash also happens once WebView is loaded in the process, was not established.
- **Suggested next step**: Add an instrumented test that signs out a program whose profile was never created; if it crashes, check `profileNames()` in `WebViewProfileBackend.clearProfileData`.

- **Migrated from**: v0.9.0#DF-43 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

#### DF-51 - Emailed sign-in codes are not read - MIGRATED to v0.11.0

- **Source phase**: v0.9.0 Phase 6 (T023, decision 6.1)
- **Plan reference**: docs/releases/v0/v0.9/plans/v0.9.0-sign-in-robustness.md, 6.1 to 6.3
- **Reason**: A notification listener could read an emailed code only from the mail app's notifications. The owner keeps email notifications off and will not turn them on, and none of the owner's programs sent an emailed code in December 2026, so the listener (6.2) was not built. Saved sign-ins never choose an emailed code, and the Automatic sign-in dialog states the limit.
- **Suggested next step**: If a program starts sending only emailed codes, weigh reading the code from the issuer's verification page flow or from mail through a route that needs no notification, under a new decision record.

- **Migrated from**: v0.9.0#DF-44 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

#### DF-52 - A pause from before v0.9.0 reads as "Password refused" - MIGRATED to v0.11.0

- **Source phase**: v0.9.0 Phase 9, owner acceptance (interim report 2026-12-17)
- **Plan reference**: docs/releases/v0/v0.9/plans/v0.9.0-sign-in-robustness.md, 1.3 ("legacy blocks read as refused")
- **Reason**: A sign-in paused before v0.9.0 has no recorded reason, and `LoyaltyAccount.pauseReason` reads it as REFUSED, so Hilton's tile showed "Password refused" although no refusal was observed; one tap signed it in. Keeping the pause (no automatic retype) is right; only the label is wrong. It can happen once per program after the upgrade, and the owner's only case (Hilton) is cleared.
- **Suggested next step**: Label a reason-less legacy pause "Sign-in paused" instead of "Password refused", with a unit test on `pauseReason`.

- **Migrated from**: v0.9.0#DF-45 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

### Resolved Items

#### DF-7 - Offer terms are not read for most offers

- **Update 2026-12-19**: Amex is fixed: the owner's refresh stored terms for 85 of 85, 98 of 98, 314 of 314 and 18 of 18 Amex offers. Chase is not: `chase content` counted terms for 59 of 163, 61 of 168 and 54 of 154 offers, so about two in three Chase offers have neither `termsAndConditionsText` nor `marketingCopyText` in the list data. The Chase reader's debug facts now also count, by field name only, which `offerDisplayDetails` and offer fields hold text (`display:<name>` and `offer:<name>` in the `chase row facts` line, capped at 50 names under the envelope's 64-name limit). The next refresh's line shows whether the missing terms sit under a field the reader does not take, or are absent from the list data.
- **Finding 2026-12-19 (09:57 refresh)**: absent. On every card, the offers with `termsAndConditionsText` (59 of 163, 61 of 168, 54 of 154) are exactly the ones with marketing, pre-, post-, short and thank-you messages; the others carry only `offerHeaderText`, `rewardDescriptionText` and `offerCustomerTypeName` (104, 107, 100). Chase loads their terms only when an offer is opened. Owner decision: open offers without stored terms in the background during the Offers refresh, once per offer. A debug-only probe (`ChaseOffersDocument.detailsProbe`) opens one already-added offer per app run and logs counts and field names of its details view (`chase details probe` line), to find where the opened view keeps the terms.

- **Update 2026-12-18**: Chase keeps most offers' terms in its marketing copy ("Offer expires 12/31/2026. Offer valid on first payment only..."), and its own details panel shows marketing copy and terms together. When the dedicated terms field is empty, the Chase reader now stores the marketing copy as the terms (`ChaseOffersSourceTest.marketingCopyBecomesTheTermsWhenChaseHasNoDedicatedTerms`). Close after the owner's next Offers refresh shows Chase terms on the details screen.

- **Source phase**: v0.10.0 owner phone test (2026-12-18)
- **Plan reference**: docs/releases/v0/v0.10/plans/v0.10.0-refresh-and-benefits-fixes.md, owner decision D5
- **Reason**: The owner's Offers refresh stored terms for 0 of 87, 0 of 102, 0 of 318 and 0 of 18 Amex offers and 63 of 172 Chase offers (`offers with terms` lines). The Amex reader takes terms only from a `terms` field of the page's offer list, which Amex's list most likely does not carry; Chase's `termsAndConditionsText` is present for about a third of its offers. The details screen said "Terms not provided by <Issuer>", which blamed the issuer; it now says "MileStone could not read this offer's terms. See the offer on the <Issuer> site."
- **Suggested next step**: Amex: the field-name line of 2026-12-18 showed `terms.details`, which the reader now takes; confirm `amex offers with terms:` counts on the owner's next Offers refresh. Chase: about a third of offers carry `termsAndConditionsText` in the list data; find where the others keep theirs (a names-only log in the Chase reader needs a change to its strict message format, or a capture of one offer's details view).
- **Resolution**: Closed 2026-12-20 by `b43adce` (v0.10.0): when Chase lists no separate terms, the reader splits them from the end of the marketing copy. The owner's Offers refresh of 2026-12-20 18:12 stored terms for 163 of 163, 169 of 169 and 155 of 155 Chase offers; Amex was already complete.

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
