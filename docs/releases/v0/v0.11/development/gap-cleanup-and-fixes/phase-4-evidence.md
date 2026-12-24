# Phase 4 Evidence: Benefits, Search and Navigation Fixes

Plan: `docs/releases/v0/v0.11/plans/v0.11.0-gap-cleanup-and-fixes.md`, Phase 4 (T016 to T020). Emulator: `emulator-5554` (`milestone_api36`). Raw outputs stay on the build machine in the ignored `runs/` folder.

## Verification

| Check | Result |
|---|---|
| Focused unit tests (Search, Benefits, reminders, navigation, sync) | 455 tests, 0 failures |
| `ReminderOpensCardTest` | `OK (3 tests)` |
| `ChaseBenefitsFixtureTest` | `OK (21 tests)`; one terms panel counted on `chase-benefits.html` |
| Fast checks | `python scripts/validate.py --profile fast --quiet`: `fast: PASS` |

## Rules and tests

| Rule | Test |
|---|---|
| Search gives the card page's reason for missing amounts | `SearchProjectionTest` |
| A tapped reminder reuses the running activity, and a rotation does not open the card again | `ReminderOpensCardTest` |
| A reminder that starts the app opens its card | `ReminderOpensCardTest` |
| A missing or wrong token, an unknown program or card, or an unreadable extra opens nothing | `CardLinksTest`, `ReminderOpensCardTest` |
| Back goes from the card to the program's page, then to Benefits; a request during a sign-in waits | `MileStoneAppTest` |
| Trackers of a cut first read are kept, never replace stored ones, and give way to a full read | `SyncManagerBenefitsTest`, `BenefitsCardReadsTest` |
| New no-terms wording | `BenefitDetailsTest` |

## Failures found on the way

- `MileStoneAppTest.reminderEntryKeepsInstitutionAndCardBackHierarchy` failed with `You must call setGraph() before calling getGraph()`. The first version navigated before the pages existed, which would have crashed a reminder tap that starts the app. The request now waits for the first page.
- The first `ReminderOpensCardTest` run failed 2 of 2 in the test framework. `ActivityScenario` recognizes its activity by the first intent, and the app now replaces that intent. The test starts and closes the app itself instead.

## Limits

- A reminder posted by an older version carries no token. Tapping it after the update opens MileStone, but not the card.
- No live issuer page was read, so `termsPanels` has no live value yet.

## Cuts

The plan's file trigger says that a sub-task needing a file its prompt does not name is cut. It was not checked at the start of this phase or before its commit; this was found in Phase 6. Three sub-tasks hit it and were implemented anyway:

| Sub-task | Files its prompt does not name |
|---|---|
| 4.2 reminder opens the card | `CardLinks.kt`, `CardLinkViewModel.kt` (both new) |
| 4.3 first-read trackers | `SyncManager.kt`, `BenefitsSource.kt`, `HeadlessWebViewBenefitsSource.kt` |
| 4.4 terms panel count | `BridgeProtocol.kt` |

The owner decided on 2026-12-22 to keep all of them, with the bugs found by the Phase 6 review fixed first.
