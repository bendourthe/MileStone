# Phase 6 Evidence - Purchase and Library UI

**Plan**: [v0.8.0-adoption-cardpointers](../plans/v0.8.0-adoption-cardpointers.md), Phase 6 (T016, T017, T018, T019)
**Date**: 2026-12-12
**Base**: Phase 5 commit `3b24d17`

## Delivered

- **T016**: `ui/purchase/` (`PurchaseViewModel`, `PurchaseScreen`).
  - **Opening it**: a Purchase action ("Compare cards for a purchase") in the Search header opens the screen in every Search scope. It is its own `Purchase` route, not a Search tab, so the tabs and the `onlyTab` contract are unchanged.
  - **Inputs**: amount (numeric keyboard; validated before parsing, with inline errors), currency, optional merchant, category and channel.
  - **Results**: an include or exclude toggle per owned card. Each estimate shows its confirmed and possible values, every component, every assumption and every excluded offer.
  - **Asks only for missing context**: category, channel, point value, cap usage, offer progress. A point value can be saved inline.
  - **Offers**: an "Open this offer" action uses the exact v0.6 `OfferDetails` route with card, offer id and source version.
  - **Read-only**: stored data only; no refresh, bank page, enrollment or application.
- **T017**: `ui/cards/` (`CardLibraryViewModel`, `CardLibraryScreen`), opened from Purchase.
  - Search by bank, card, program or region, with region filters. More than 100 matches shows the first 100 with "Showing 100 of N".
  - Add a manual card from the library, or describe a custom card from an unlisted provider in its own currency (cash back typed as a percent).
  - Rename; remove only after a confirmation dialog.
  - Each manual card reads as one accessibility node; its buttons stay separate. Touch targets are at least 48 dp.
  - A connected card reaches its template only through the frozen legacy recognizer.
- **T018**: purchase benchmark harness.
  - `app/src/purchaseScenario/` holds `PurchaseLatencyScenario`: 80 manual and 20 connected cards, 2,000 canonical synthetic offers, 3 warmups and 30 samples, measured from an amount edit to the frame drawn with that result.
  - `PurchaseBenchmarkActivity` exists in the optimized benchmark build only, and `PurchaseBenchmarkTest` in the `searchBenchmark` controller.
  - `scripts/purchase_benchmark.py` validates the result and applies the 200 ms gate, with `scripts/tests/test_purchase_benchmark.py`.
  - The Search scenario, `SearchBenchmarkTest` and `scripts/search_benchmark.py` are unchanged.
- **Catalog revision 3**:
  - BMO's 18 reward cards from its own pages, fetched with curl because the research fetch tool timed out on bmo.com.
  - 64 text corrections for names and notes mis-decoded in the revision 2 import, found when the library screen showed "Scotiabank Gold American ExpressÂ Card".
  - The tool now repairs this mis-decoding before cleaning names, and corrections can target programs and institutions (`programId`, `institutionId`).
- **Wiring**:
  - `AppContainer` gains `cardLibrary` and `manualWallet`.
  - `MileStoneApp` gains the `Purchase` and `CardLibrary` routes, with the bottom bar hidden on both.
  - The overview handbook's `data.catalog` and `ui` rows were updated and the HTML regenerated.

## Focused Checks

| Check | Result |
|---|---|
| All JVM unit tests, run once in this phase | 998, 0 failed (16 skipped, pre-existing) |
| Focused rerun after fixes (domain, `ui.purchase`, `ui.cards`, `ui.search`, `data.catalog`) | 166, 0 failed |
| `scripts.tests.test_card_catalog` plus `test_purchase_benchmark` | 27, OK |
| `lintDebug` | 0 errors, 61 warnings (unchanged) |
| `assembleDebug`, `assembleBenchmark`, `compileDebugAndroidTestKotlin` | exit 0 |
| `python scripts/validate.py --profile fast` | PASS (handbook-freshness PASS) |

Lint found three real errors in the new flow test (view models constructed inside a composable), and they were fixed.

## Real-Boundary Verification

Device: `emulator-5554` (`ro.kernel.qemu=1`, the only device; the owner phone was not used). Each class was run with `adb shell am instrument -w -e class <class> com.bendourthe.milestone.test/androidx.test.runner.AndroidJUnitRunner`.

| Test | Result |
|---|---|
| `PurchaseFlowTest` | OK (3 tests) |
| `ManualWalletDeviceTest` (default mode; also seed, force-stop, verify) | OK |
| `PurchaseOfferLifecycleDeviceTest` | OK (1) |
| `PurchaseRecommendationDeviceTest` | OK (1) |
| `CardLibraryCoverageDeviceTest` (revision 3) | OK (2) |
| `CardLibraryDeviceTest` | OK (2) |

**`PurchaseFlowTest`**, over the real `MileStoneApp`, an isolated Room database and the installed bundled library:

1. Search, then the Purchase action.
2. The library: two "American Express Gold Card" manual cards ("Gold groceries" and "Gold dining") stay distinct.
3. $100, Restaurants and dining, In person, merchant "Cafe Uno".
4. The connected card's $20 offer reads "below the 150 minimum (USD 0.00)". Saving 0.015 as the point value gives "2 miles per 1 USD on dining".
5. $200: the offer "qualifies (USD 20.00)" and the confirmed estimate is USD 26.00, worked by hand: 200 × 2 × 0.015 = 6.00, plus 20.00.
6. "Open this offer" opens `OfferDetails(amex, 1008, fixture-cafe, v1)`. Back returns to Purchase with $200 and "Cafe Uno" kept.
7. Back returns to Search, with "Delta" still typed and the Benefits tab showing "1 result", the same as before.

**Second test:** the Purchase action exists in the Benefits-scoped and Offers-scoped Search, and Back returns to that scope's title. The Offers tab's own Search button needs a connected offers program that the test app does not have, so the test opens the same offers-scoped route it opens.

**200% text test:** the inputs reflow, the invalid amount `12.1234567` shows "at most 6 decimals", and the library "Add a card that is not in the library" button stays reachable.

**Screenshots:** stored on the emulator in `/sdcard/Download/milestone-purchase-0[1-6]*.png` and inspected: empty state, library, the $100 and $200 comparisons, and large text.

**Emulator incident:** a "System UI isn't responding" dialog appeared on the headless emulator, captured by the failure-screenshot rule. It blocked input until an `adb reboot`.

## Purchase Benchmark Smoke (Not the Measured Run)

```
.\gradlew.bat -q :app:assembleBenchmark :searchBenchmark:assembleBenchmark
.\gradlew.bat -q :searchBenchmark:connectedBenchmarkAndroidTest -P...class=...PurchaseBenchmarkTest -P...purchase_run_id=d2cf26e3-adf6-4c79-a759-90e012837c78
```

| Field | Value |
|---|---|
| Result | complete, non-debuggable target |
| Workload | 100 owned cards, 2,000 offers, 100 compared |
| p95 | 298.4 ms |
| Minimum and maximum | 106.5 ms and 479.0 ms |
| Gate | Controller failed, as designed |

- **Investigation in Phase 7:** project notes record that this machine's emulator also measures the released Search benchmark at 300 to 500 ms p95, while hosted CI measures 156 to 173 ms. The measured run, Phase 7 T028, compares against the Search baseline on the same emulator and does not loosen either gate.
- **Fix found:** one inefficiency, normalizing the typed merchant once per stored offer, was fixed after the smoke.

## Corrections to Earlier Phases

- **`ManualWalletDeviceTest`** (Phase 3) had skipped unless given an argument. The platform profile fails any run with a skipped Android case ("Required Android runtime cases were skipped"). The test now always runs: one process, with a close and reopen, by default; the real-restart steps run with `-e manualWalletRestart seed` or `verify`.
- **`PurchaseBenchmarkTest`** likewise never skips. In the platform profile's Search benchmark run it uses that run's `run_id`, so the purchase gate is enforced on every platform run.
- **Calculator wording:** "2 per unit" became "2 miles per 1 USD" or "2% back". `ValueComponent` gained `offerId` for exact offer routing.
