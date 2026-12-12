# Phase 4 Evidence - Purchase Value Engine

**Plan**: [v0.8.0-adoption-cardpointers](../plans/v0.8.0-adoption-cardpointers.md), Phase 4 (T010, T011, T012)
**Date**: 2026-12-12
**Base**: Phase 3 commit `5da2d99`

## Delivered

- **T010** `domain/PurchaseRecommendation.kt`: a pure local calculator.
  - **Inputs:** `PurchaseQuery` and `CardCandidate`. Each candidate carries the library product or a custom product, the program, the person's assumptions, typed `OfferInput`s and any known fee.
  - **Outputs:** `CardEstimate` and `PurchaseComparison`.
  - **Status:** each estimate is confirmed, conditional or incomplete. Confirmed and possible values are kept apart, and every component is explained.
  - **Missing context:** the calculator names what is missing, such as the category, the channel, the unit value or cap usage.
- **Policies** (documented in the file):
  - Decimal arithmetic; money rounded once per component, half-even, to the currency's minor unit.
  - Total rates, so base and category never add up twice.
  - No currency conversion: a mismatch is incomplete.
  - Caps split the spending, and unknown cap usage is conditional.
  - Stale rules (more than 30 days), activation requirements and unknown channels are conditional.
  - Offers are confirmed only when added, fresh within 24 hours, read with high confidence, qualifying, and with uses remaining.
  - Cumulative thresholds use verified prior progress only. An offer already qualified adds nothing.
  - Known fees subtract; unknown fees make the result conditional.
  - Ties keep a stable order and are flagged, and a tie has no winner.
- **T011** `PurchaseRecommendationTest`: 19 cases with values worked out by hand, plus two invariants: an ineligible offer never raises confirmed value, and a larger purchase never earns less.
- **T012**: verification below.

## Focused Checks

| Check | Result |
|---|---|
| `PurchaseRecommendationTest` | 19 passed, 0 failed |
| `lintDebug` | 0 errors, 61 warnings (unchanged) |
| `assembleDebug`, `compileDebugAndroidTestKotlin` | exit 0 |
| `python scripts/validate.py --profile fast` | PASS |

## Real-Boundary Verification

Device: `emulator-5554` (`ro.kernel.qemu=1`, the only device).

```
adb shell am instrument -w -e class com.bendourthe.milestone.domain.PurchaseRecommendationDeviceTest com.bendourthe.milestone.test/androidx.test.runner.AndroidJUnitRunner
OK (1 test)
```

| Case | Expected (worked by hand) | Observed |
|---|---|---|
| $100, 3 points at $0.015 | $4.50 | $4.50 |
| $100, 2% plus a confirmed $10 after $75 | $12.00, winner | $12.00, winner |
| $74, the 2% card | $1.48, credit component $0.00 | $1.48, $0.00 |
| $74, winner | Points card ($3.33) | Points card |
| Side effects | No transmitted bytes for the app's user id; no file added in `filesDir` | Both unchanged |

## Deferred

The full suite and coverage are deferred to Phase 7. Recommendation timing is measured in Phase 7 with the Phase 6 harness.
