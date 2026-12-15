# Phase 5 Evidence - Canonical Offer Integration

**Plan**: [v0.8.0-adoption-cardpointers](../plans/v0.8.0-adoption-cardpointers.md), Phase 5 (T013, T014, T015)
**Date**: 2026-12-12
**Base**: Phase 4 commit `7dc8524`; offer contract from v0.6.0 `35e72deba005baed9763e7da03c7ce77f23146ce`

## Delivered

- **T013** [offer-contract.md](offer-contract.md): the merged v0.6 model and read boundary, the missing semantics, the reader phrasings with their confidence rules, and projection assumptions A1 to A6.
- **T014**:
  - `domain/OfferTermsReader.kt` reads typed reward, minimum, scope, maximum, uses and channel from stored text. Its confidence is HIGH, LOW or UNPARSED, and it never throws.
  - `domain/PurchaseOfferProjection.kt` builds each card's `OfferInput`s from that card's own snapshot only. `observe` recomputes on every snapshot change, and manual cards get no offers.
  - `PurchaseRecommendation` gains an `OfferState.NO_LONGER_LISTED` state, which is excluded like expired.
- **T015**: verification below.

## Focused Checks

| Check | Result |
|---|---|
| `OfferTermsReaderTest` | 2 tests: 11 documented phrasings and 8 unreadable texts, all pass |
| `PurchaseOfferProjectionTest` | 6 passed |
| Domain plus `ui.offers` and `ui.search` unit tests | 152 passed, 0 failed |
| `lintDebug` | 0 errors, 61 warnings (unchanged) |
| `assembleDebug`, `compileDebugAndroidTestKotlin` | exit 0 |
| Fast profile | PASS |

**Defect found and fixed:** the reader read "Get 150% back" as 50%, because the percent pattern matched inside "150". A lookbehind now refuses a digit before the number, and the case is in the unreadable-text test.

## Real-Boundary Verification

Device: `emulator-5554` (`ro.kernel.qemu=1`, the only device).

```
adb shell am instrument -w -e class com.bendourthe.milestone.domain.PurchaseOfferLifecycleDeviceTest com.bendourthe.milestone.test/androidx.test.runner.AndroidJUnitRunner
OK (1 test)
```

| Step | Expected | Observed |
|---|---|---|
| Two cards, same merchant text "Café Uno"; card 1001 offer ADDED, card 1002 offer NOT_ADDED; $100 purchase | 1001 confirmed $12.00 and winner; 1002 confirmed $2.00, possible $12.00 | As expected |
| 1001's snapshot changes to EXPIRED | 1001 recomputes to $2.00 confirmed and possible | As expected |
| Side effects | Only `observeOffers` reads (4: two cards, two comparisons); no network bytes | 4 reads; no traffic |

## Not Done in This Phase

- **Search and routes:** canonical Search exposure and offer routes from the Purchase screen are Phase 6, built on v0.6's existing exact routes.
