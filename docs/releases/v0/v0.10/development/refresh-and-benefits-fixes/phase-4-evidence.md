# Phase 4 Evidence: Benefit and Offer Details Screens

Plan: `docs/releases/v0/v0.10/plans/v0.10.0-refresh-and-benefits-fixes.md`, Phase 4 (T016 to T018).

## Verification

Run from the worktree root in PowerShell:

| Check | Command | Result |
|---|---|---|
| Unit tests | `.\gradlew.bat -q testDebugUnitTest` | 1,164 tests, 0 failures, 0 errors |
| Lint | `.\gradlew.bat -q lintDebug` | 0 errors |
| Instrumented tests compile | `.\gradlew.bat -q compileDebugAndroidTestKotlin` | exit 0 |
| Debug and capture builds | `.\gradlew.bat -q assembleDebug assembleCapture` | exit 0 |
| Changed instrumented classes on the emulator | `$env:ANDROID_SERIAL="emulator-5554"; .\gradlew.bat -q :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=<classes>"` | `BenefitsCategoryNavigationTest` 9/9, `BenefitRowTest` 2/2, `OffersLiveUpdateTest` 4/4, `AmexOffersImportTest` 4/4, `SearchNavigationTest` 16/16, `OffersNavigationTest` 37/37 (after the fixes below; two failures in an earlier run did not repeat and were emulator load), device `emulator-5554` |
| Fast checks | `python scripts/validate.py --profile fast --quiet` | `fast: PASS` |

## Stability gate

| Gate case | Test | Result |
|---|---|---|
| A card page credit opens BenefitDetails with title, card, progress, period, period end, reminder status and a terms area | `BenefitsCategoryNavigationTest.aCardPageCreditOpensDetailsWithEverythingStored` (instrumented) | pass |
| A merged tracker and listed credit opens through the listed key; the local welcome bonus opens from its row | `BenefitsCategoryNavigationTest.aMergedListedCreditAndTheLocalWelcomeBonusOpenTheirDetails` | pass |
| A category view benefit opens BenefitDetails; Back keeps the category view | `BenefitsCategoryNavigationTest.aCategoryViewBenefitOpensItsDetails` | pass |
| A benefit whose period changed still opens; a removed benefit shows "This benefit is no longer listed" | `BenefitsCategoryNavigationTest.aChangedPeriodStillOpensAndARemovedBenefitSaysSo` | pass |
| An Offers page tile opens OfferDetails with status and "Terms not provided by Chase" | `OffersNavigationTest.anOffersPageTileOpensItsDetailsWithStatusAndTerms` | pass |
| Offer terms show on the details screen opened by a tile tap | `OffersNavigationTest.graphicSummaryAndIssuerDetailsAtNormalText`, `...AtLargeText` | pass |

JVM tests in `BenefitDetailsTest` (7 cases): merged listed key, changed period, ambiguous or unknown key, all stored fields and the terms placeholder, the welcome bonus, reminder text for each rule of `BenefitReminders.isDue`, and an open screen that updates in place and then reports the benefit gone.

## Tests changed for the new tile behavior

The Offers page tile used to expand in place; it now opens the details screen (plan 4.2).

- `OffersNavigationTest`: `ownerRequestedOfferModesAndInlineExpansion` became `ownerRequestedOfferModes` (its expand step removed) plus the new tile-opens-details test; `inlineOffersRetainQueryAndExactCardWhenVersionsChange` and `allCardBrowserAtDoubleFontKeepsControlsAndRemovedDestinationsHonest` no longer expand a tile; `exactCardsOfferStatesAndBackForwardTabsUseTheRealApp` checks the details screen, then goes Back; the issuer-details helper opens details by tapping the tile instead of navigating directly.
- `OffersLiveUpdateTest`: the intermediate-frame test now checks the tile and its open action instead of expanded text.
- `AmexOffersImportTest`: the tap reaches the open action, and the imported offer still carries its texts.

## Phase 3 test gap found here

`OffersNavigationTest.progressShowsActualStagesAndStopDoesNotOpenAConfirmation` and `detailedProgressAndStopRemainReadableWithLargeText` waited for the one-line "Reading spending and credit trackers (card 2 of 4)". Phase 3 split that text into the stage row and "(card 2 of 4)" on the card row, and only compiled these instrumented tests. Both now check the two parts; they pass on the emulator.

## Offers with terms

Debug builds log one line per card's offers read: `<program> offers with terms: n of m` (`RoomOffersRepository.applyRead`). No live read ran in this phase, so the per-program counts are part of QG-3.

## Device check

Emulator `emulator-5554` only, pinned with `ANDROID_SERIAL`. The owner's phone was not used.

## Not exercised

- **Tapping real Amex and Chase benefits and offers, and the live terms counts**: no signed-in program on the emulator, and the owner's phone is in the v0.9.0 test. Recorded as QG-3.
