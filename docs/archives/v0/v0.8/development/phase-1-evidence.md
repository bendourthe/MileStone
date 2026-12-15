# Phase 1 Evidence - Provider and Rule Contracts

**Plan**: [v0.8.0-adoption-cardpointers](../plans/v0.8.0-adoption-cardpointers.md), Phase 1 (T001, T002, T003)
**Date**: 2026-12-11
**Base**: develop `cc7e710fd5dd68cc9ed3ee1c66f8862a6338489f`
**Worktree**: `C:\Users\BEDOURTHE\.worktrees\milestone\2026-12-11-v0.8.0-adoption-cardpointers`, branch `feat/v0.8.0-adoption-cardpointers`

## Delivered

- **T001**:
  - [ADR-0011](../../../../decisions/0011-card-library-and-purchase-recommendations.md) records the contract: separate institution, program, product and owned-instance identities; capability states; freshness; legacy recognition.
  - [catalog-coverage.md](catalog-coverage.md) records the coverage contract, the initial floor and the capability table.
- **T002**:
  - `domain/RewardRules.kt` holds the records, freshness and capabilities.
  - `domain/CardLibraryValidator.kt` validates a library.
  - `data/catalog/CardLibraryLoader.kt` holds the bounded JSON loader and `CardLibraryStore`, which applies a revision whole.
  - `assets/card-products.json` is revision 1: 2 institutions, 2 programs, 25 categories and 69 legacy-mapped products, all `UNKNOWN` coverage.
- **T003**: verification below.

## Focused Checks

Command:

```
.\gradlew.bat -q testDebugUnitTest --tests com.bendourthe.milestone.domain.LegacyRecognitionGoldenTest --tests com.bendourthe.milestone.domain.RewardRulesTest --tests com.bendourthe.milestone.domain.CardProductsTest --tests com.bendourthe.milestone.data.catalog.CardLibraryLoaderTest --tests com.bendourthe.milestone.data.catalog.StaticCatalogRepositoryTest lintDebug assembleDebug compileDebugAndroidTestKotlin
```

Exit 0.

| Suite | Tests | Failures | Errors |
|---|---|---|---|
| CardLibraryLoaderTest | 12 | 0 | 0 |
| StaticCatalogRepositoryTest | 12 | 0 | 0 |
| CardProductsTest (unchanged) | 5 | 0 | 0 |
| LegacyRecognitionGoldenTest | 2 | 0 | 0 |
| RewardRulesTest | 6 | 0 | 0 |

- **Lint**: `0 errors, 61 warnings`; none of the warnings is in a file this phase added. One real finding was fixed during the phase: `LocalDate.EPOCH` needs API 34 against minSdk 29, and was replaced with `LocalDate.of(1970, 1, 1)`.
- **Fast profile**: `python scripts/validate.py --profile fast`:
  - `private-input-boundary: PASS`
  - `syntax: PASS`
  - `handbook-freshness: PASS`
  - `fast: PASS`
- **Golden**: `src/test/resources/legacy-recognition-golden.txt` holds 720 `match()` answers. It was recorded once from the unchanged v0.7.0 `CardProducts.kt` (3 program ids by 240 probes), and then the one-off recorder was deleted.

## Real-Boundary Verification

Device: `emulator-5554` (AVD `milestone_api36`). `ro.kernel.qemu=1` was confirmed before the run, and it was the only attached device. The owner phone was not used.

Command:

```
$env:ANDROID_SERIAL="emulator-5554"; .\gradlew.bat -q :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=com.bendourthe.milestone.data.catalog.CardLibraryDeviceTest"
```

Exit 0. Result `TEST-milestone_api36(AVD)`: `tests="2" failures="0" errors="0"`, device `emulator-5554`.

| Case | Expected | Observed |
|---|---|---|
| Installed app reads `card-products.json` through the device asset manager | Revision >= 1; every one of the 69 legacy products maps to a library product | Passed |
| Synthetic catalog (US, CA, GB providers, revision 7) | Loads from data alone | Passed |
| Revision 8 adds unseen provider `au.wattle` (AU, AUD) | Product and groceries rate 2 readable; catalog AVAILABLE, balance NOT_AVAILABLE | Passed |
| Revision 9 with rate `2e3` | Rejected; store keeps revision 8 (same object) | Passed |

The first attempt ran `connectedDebugAndroidTest` without the module prefix. The `searchBenchmark` module then failed because it has no class by that name. Scoping the run to `:app:` fixed it; nothing in the app failed.

## Not Done in This Phase

- **Library wiring:** the library is not wired into `AppContainer`. That file is a handbook input, so editing it before a screen needs the library would stale the handbook. Phase 6 wires it.
- **Deferred to Phase 7:** the full suite, coverage, platform profile and timing.
