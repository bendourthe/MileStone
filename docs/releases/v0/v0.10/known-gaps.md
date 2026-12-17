# Known Gaps - v0.10

**Project**: MileStone
**Status**: in-progress
**Last updated**: 2026-12-17
**Open items**: 6

## v0.10.0

The open v0.9 items stay in `docs/releases/v0/v0.9/known-gaps.md` until v0.9.0 closes; this file holds only gaps v0.10.0 opened.

### Summary

| Category | Open | Resolved |
|---|---|---|
| Not implemented (NI) | 0 | 0 |
| Deferred (DF) | 2 | 0 |
| Bugs / regressions (BG) | 0 | 0 |
| Warnings (WN) | 0 | 0 |
| Missing tests / coverage gaps (MT) | 0 | 0 |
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

#### DF-1 - Automatic Offers reads keep the activity host

- **Source phase**: v0.10.0 Phase 1 (carried through Phase 2)
- **Plan reference**: docs/releases/v0/v0.10/development/history/v0.10.0-phase-1-history.md, Plan delta
- **Reason**: The scheduled run's Offers read still uses the activity's host, because passing the service host to `runOffers` switches it to the manual Offers flow. A cut-off automatic Offers read is marked interrupted and resumes at the next run. Phase 2 moved user page refreshes, Offers included, to the page refresh service, but not automatic runs.
- **Suggested next step**: Give `runOffers` an explicit "automatic on a service host" mode, then pass the keep-alive host from `refreshAll`.

#### DF-2 - Dead recoveringOnOpen handling in the dashboard

- **Source phase**: v0.10.0 Phase 1 (carried through Phase 2)
- **Plan reference**: docs/releases/v0/v0.10/development/history/v0.10.0-phase-1-history.md, Plan delta
- **Reason**: `SyncManager.recoveringOnOpen` was removed in Phase 1; `DashboardViewModel` still takes a `recoveringOnOpen` flow that is never fed and always reads false.
- **Suggested next step**: Remove the parameter and its tile handling in Phase 6 with the other dashboard cleanups.
