# Phase 2 Evidence - Multi-Provider Catalog and Growth

**Plan**: [v0.8.0-adoption-cardpointers](../plans/v0.8.0-adoption-cardpointers.md), Phase 2 (T004, T005, T006)
**Dates**: 2026-12-11 to 2026-12-12
**Base**: Phase 1 commit `22ba186`

## Delivered

- **T004 inventory and coverage**:
  - Six dated research files from the issuers' own pages, plus the brief that governed them, in [catalog/research-2026-12-11/](catalog/research-2026-12-11/).
  - The frozen inventory ([catalog/inventory-2026-12-11.json](catalog/inventory-2026-12-11.json)) and the applied candidate ([catalog/candidate-2026-12-11.json](catalog/candidate-2026-12-11.json)).
  - The coverage report, blocked conditions, capability table and onboarding queue in [catalog-coverage.md](catalog-coverage.md).
- **T005 workflow**:
  - `scripts/card_catalog.py` with the commands `validate`, `coverage`, `merge` (writes a quarantine file on rejection), `fetch` (snapshot and review list) and `from-research`.
  - The reviewed source registry [catalog/sources.json](catalog/sources.json): 266 issuer-owned URLs on 15 hosts.
  - The baseline [catalog/source-snapshot-2026-12-12.json](catalog/source-snapshot-2026-12-12.json).
- **T006 catalog**:
  - `card-products.json` revision 2: 14 institutions, 84 programs, 25 categories and 250 products.
  - `CardLibrary.search` by bank, product, program and region.
  - Tests and the emulator check below.
  - DF-36 resolved; its artwork-rights part continues as DF-39.

## Workflow Run (Real Helper)

```
python scripts/card_catalog.py from-research <6 research files> --bundle app/src/main/assets/card-products.json --candidate .../candidate-2026-12-11.json --inventory .../inventory-2026-12-11.json
181 new products, 57 corrections, 0 problems
python scripts/card_catalog.py merge app/src/main/assets/card-products.json .../candidate-2026-12-11.json --out <rev2> --date 2026-12-11
revision 2 written
python scripts/card_catalog.py validate app/src/main/assets/card-products.json
card-products.json: valid
python scripts/card_catalog.py coverage app/src/main/assets/card-products.json .../inventory-2026-12-11.json
(table in catalog-coverage.md; no reconciliation problem)
```

**Rejection preserves the catalog.** The first merge attempt was rejected with 3 problems: three real cards with a capped base rate, which the Phase 1 rule had wrongly forbidden. The tool wrote `card-products.rev2.json.rejected.json`, and the published bundle stayed at revision 1. That is the "invalid update leaves the bundle unchanged" behavior, observed on real data. The rule was then corrected in both validators.

**Source snapshot.**

```
python scripts/card_catalog.py fetch .../sources.json --snapshot .../source-snapshot-2026-12-12.json
266 sources, 5 need review
```

| Status | Count | Detail |
|---|---|---|
| ok | 261 | Hashed and scanned |
| unreachable | 4 | BMO guessed URLs, HTTP 404 |
| rejected | 1 | An Amex page redirected to `go.amex`, a host outside the reviewed list |

- The scan flagged `assistant:` on 3 Bank of America pages, which is likely chat-widget text. They are flagged for review only; nothing reads or follows the page text.
- The first snapshot attempt crashed on a research field holding two URLs joined with text. Two fixes and regression tests followed:
  - URLs with whitespace or control characters are refused.
  - A library error on one source no longer stops the run.

## Focused Checks

All checks ran on the tree that holds only the Phase 2 changes. The Phase 3 to 5 work in progress was stashed for this run.

| Check | Result |
|---|---|
| `python -m unittest scripts.tests.test_card_catalog` | 21 tests, OK |
| `CardLibraryLoaderTest` | 12 passed |
| `CardLibrarySearchTest` | 4 passed |
| `StaticCatalogRepositoryTest` | 12 passed |
| `CardProductsTest` | 5 passed |
| `LegacyRecognitionGoldenTest` | 2 passed; 720 answers unchanged |
| `RewardRulesTest` | 6 passed |
| `lintDebug` | 0 errors, 61 warnings (same count as Phase 1) |
| `assembleDebug`, `compileDebugAndroidTestKotlin` | exit 0 |
| `python scripts/validate.py --profile fast` | private-input-boundary PASS, syntax PASS, handbook-freshness PASS, fast PASS |

## Real-Boundary Verification

Device: `emulator-5554`. `ro.kernel.qemu=1` was confirmed, and it was the only attached device. The app and its test APK were installed with `installDebug installDebugAndroidTest`, and each test ran with `adb shell am instrument -w -e class <class> com.bendourthe.milestone.test/androidx.test.runner.AndroidJUnitRunner`.

| Test | Result | Observed |
|---|---|---|
| `CardLibraryCoverageDeviceTest` | OK (2 tests) | The installed bundle is revision 2 with all 14 floor institutions and at least 150 reviewed products. It finds Scotiabank, Canadian Aeroplan cards and Sapphire Preferred. Synthetic provider `au.wattle` becomes searchable after revision 8 is applied. The malformed revision 9 leaves the applied object unchanged. |
| `CardLibraryDeviceTest` (Phase 1, rerun on revision 2) | OK (2 tests) | All 69 legacy products still map to library products |

## Open Points

- **BMO** has no products. The research fetch timed out, and a direct-fetch pass is in progress; its results will be merged as a new revision through the same workflow.
- **Fast syntax group:** adding `scripts/card_catalog.py` to the syntax group in `scripts/validate.py` is held for Phase 7, because that file is a handbook input.
