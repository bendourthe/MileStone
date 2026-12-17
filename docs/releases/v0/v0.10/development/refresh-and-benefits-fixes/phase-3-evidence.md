# Phase 3 Evidence: Benefits Refresh Banner

Plan: `docs/releases/v0/v0.10/plans/v0.10.0-refresh-and-benefits-fixes.md`, Phase 3 (T013 to T015).

## Verification

Run from the worktree root in PowerShell:

| Check | Command | Result |
|---|---|---|
| Unit tests | `.\gradlew.bat -q testDebugUnitTest` | 1,157 tests, 0 failures, 0 errors |
| Lint | `.\gradlew.bat -q lintDebug` | 0 errors |
| Instrumented tests compile | `.\gradlew.bat -q compileDebugAndroidTestKotlin` | exit 0 |
| Debug and capture builds | `.\gradlew.bat -q assembleDebug assembleCapture` | exit 0 |
| Banner test on the emulator | `$env:ANDROID_SERIAL="emulator-5554"; .\gradlew.bat -q :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=com.bendourthe.milestone.ui.components.PageRefreshBannerTest"` | 1 test, 0 failures, device `emulator-5554` |
| Fast checks | `python scripts/validate.py --profile fast --quiet` | `fast: PASS` |

## Stability gate

| Gate case | Test | Result |
|---|---|---|
| At 360 dp with a 30-character card name, exactly two text rows sit above the bar | `PageRefreshBannerTest.twoOneLineRowsSitAboveADeterminateCardBarAt360Dp` (instrumented) | pass: stage row and card row each 1 line; program and stage share row 1; card row below it; bar below the card row; "(card 2 of 5)" fits its box and is not ellipsized |
| The bar is determinate when the total is at least 1 | same test | pass: range 3/7, "3 of 7 cards checked" |
| The fraction advances per card for two programs reading at once, including Chase | `BenefitsCardTallyTest.theBarAdvancesPerCardForTwoProgramsReadingAtOnce` | pass: 0/3, then 0/5 after Amex finds 3 cards, 1/5 after a Chase card, 2/5 after an Amex card, 3/5 when Chase ends |
| Other pages keep no card tally | `BenefitsCardTallyTest.otherPagesKeepNoCardTally` | pass |

Failure modes of the tally (sub-task 3.2), in `CardTallyTest` (7 cases):

- **Absent input**: a program with no stored cards counts as 1 until discovery reports its count (`aProgramWithNoStoredCardsCountsAsOneUntilDiscovery`).
- **Slow dependency**: a program still signing in keeps its share of the total (`aProgramStillSigningInKeepsItsShare`).
- **Conflicting operations**: a discovered count replaces the program's share but never drops below its finished cards (`aDiscoveredCountReplacesTheShareButNeverDropsBelowFinishedCards`); a repeated outcome for the same card counts once (`aRepeatedOutcomeForTheSameCardCountsOnce`).
- An ended program marks its remaining cards finished; no tally or a total of 0 gives no card count; the shown card takes its total from the tally when the reader has none.

`RefreshDetailTest` gains 2 cases for `stage()` and `position()`. The existing `label()` cases pass unchanged, so the one-line notification text is the same as before.

## Instrumented test corrections

The first two runs of the banner test failed on measurements, not on the layout:

- `hasVisualOverflow` and `didOverflowWidth` report overflow for a `softWrap = false` text, because Compose lays its paragraph out at the full available width (861 px) while the text box is 204 px. The test now checks that the text's natural width fits its box.
- Material 3 widens a progress indicator's semantics bounds vertically, so its reported top reaches above the card row. The test now compares the bar's center line.

## Device check

Emulator `emulator-5554` only, pinned with `ANDROID_SERIAL`. The owner's phone was connected over wireless debugging and was not used; `adb shell pm list packages` on it still lists `com.bendourthe.milestone` after the runs.

## Not exercised

- **A live Benefits refresh with Amex and Chase**: the emulator has no signed-in program, and the owner's phone is in the 72-hour v0.9.0 test. Covered by the unit and Compose tests above; recorded as QG-2 for the last phase's human testing.
