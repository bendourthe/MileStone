# Phase 3 Evidence - Manual Wallet and Overrides

**Plan**: [v0.8.0-adoption-cardpointers](../plans/v0.8.0-adoption-cardpointers.md), Phase 3 (T007, T008, T009)
**Date**: 2026-12-12
**Base**: Phase 2 commit `1f08ae6`

## Delivered

- **T007**, `domain/ManualWallet.kt`:
  - `ManualCardId`, a lowercase UUID of its own type.
  - `OwnedCardRef`, which is either Connected(CardKey) or Manual(ManualCardId), so the two can never be confused.
  - `ManualCard` and `CustomProduct` (user-supplied, unknown fields stay null).
  - `CardAssumptions` (unit value, rule overrides, cap usage), `WalletWrite` outcomes, input limits, and the `ManualWalletRepository` contract.
- **T008**, `data/db/ManualWalletRepository.kt` and `data/db/ManualWalletEntities.kt`:
  - Two additive tables, `manual_cards` and `owned_card_assumptions`, with no foreign key to issuer tables. Only manual assumption rows cascade from their manual card.
  - Every write checks the stored revision inside one transaction. A stale write returns `Conflict` and keeps the newer value.
  - Invalid input returns `Invalid` before any write, and a database error returns `Failed` with nothing changed.
  - Logs carry outcome names only.
- **Database version 10** (`AutoMigration(9, 10)`), with `app/schemas/.../10.json` exported.
- **Handbook:** the overview handbook's `data.db` row now describes version 10, and `docs/handbooks/html/overview.html` was regenerated. A full handbook review remains T022.
- **T009**: verification below.

## Focused Checks

```
.\gradlew.bat -q testDebugUnitTest --tests "com.bendourthe.milestone.data.*" --tests "com.bendourthe.milestone.domain.*" lintDebug assembleDebug compileDebugAndroidTestKotlin
```

| Result | Value |
|---|---|
| Exit | 0 |
| Data and domain unit tests | 273, with 0 failures and 0 errors |
| `ManualWalletRepositoryTest` | 8 tests |
| `ManualWalletMigrationTest` | 1 test |
| Existing migration tests | `MigrationTest` 4, `OfferStoreMigrationTest` 3, `OfferLinkMigrationTest` 1 |
| Existing `data.db` repository tests | 122 |
| Lint | `0 errors, 61 warnings` (unchanged) |

- **Fast profile** (`python scripts/validate.py --profile fast`): PASS, with handbook-freshness PASS after the regeneration.
- **Flake found and fixed:** cards created in the same millisecond were ordered by their random ids, so `twoInstancesOfOneProductStayDistinct` failed once. They are now ordered by `rowid`, the insertion order, and three consecutive reruns each passed 8 of 8.

## Real-Boundary Verification

Device: `emulator-5554`. `ro.kernel.qemu=1` was confirmed, and it was the only device. The test uses its own database file, `manual-wallet-device-test.db`; the app's database is untouched.

```
adb shell am instrument -w -e manualWalletRestart true -e class com.bendourthe.milestone.data.db.ManualWalletDeviceTest#seedBeforeRestart com.bendourthe.milestone.test/androidx.test.runner.AndroidJUnitRunner
adb shell am force-stop com.bendourthe.milestone
adb shell am instrument -w -e manualWalletRestart true -e class com.bendourthe.milestone.data.db.ManualWalletDeviceTest#verifyAfterRestartAndIssuerRemoval com.bendourthe.milestone.test/androidx.test.runner.AndroidJUnitRunner
```

| Step | Expected | Observed |
|---|---|---|
| Seed | Two manual instances of `us.amex.gold-card` with unit values 0.015 and 0.020, plus one connected Amex card covered by one connection | OK (1 test) |
| Restart | New process | `am force-stop`; the verify step asserts its process id differs from the seed's, and it passed |
| After restart | Both instances, labels, order and assumptions unchanged | OK |
| Complete connected removal | `removeConnection` on the only connection deletes the connected card `1001` | Card list for `amex` empty |
| After removal | Both manual instances and their assumptions unchanged | OK (1 test) |

Without `-e manualWalletRestart true` both methods are skipped (`AssumptionViolatedException`, status -4), so a single `connectedDebugAndroidTest` run cannot fail on the missing restart.

## Not Done in This Phase

- **Wallet UI:** create, edit and remove screens, and the removal confirmation, are Phase 6.
- **Deferred to Phase 7:** the full suite, coverage and platform runs.
