# v0.8.1 Phase 1 Evidence: Benefit Progress Reading

**Plan**: `docs/releases/v0/v0.8/plans/v0.8.1-benefit-progress-hotfix.md`
**Branch**: `fix/v0.8.1-benefit-progress` (worktree `C:/Users/BEDOURTHE/.worktrees/milestone/2026-12-12-v0.8.1-benefit-progress-hotfix`), base `1f5fec2` (origin/develop)
**Date**: 2026-12-12

Privacy: this file holds counts, positions, card product names already in the committed fixture tests, and enum values only. No balance, amount, card number, or account text.

## 1.1 Typed coverage diagnostics

- **Added**: `sync/extract/BenefitsCoverage.kt`. Fields: `programId`, card position, read counter, rows, listed rows, tracker rows, credits, credits without amounts, unmatched listed credits, second page kind (`ACTIVITY`, `VIEW_ALL`, `NONE`), second page outcome (`READ`, `CUT_BY_BUDGET`, `FAILED`, `NONE`).
- **Same match as the screen**: credits are counted through `BenefitsPresentation.presented`, so "unmatched" uses the display's `matchTitle`.
- **Emitted**: one line per card under tag `MileStoneBenefits`, debug builds only, from `HeadlessWebViewBenefitsSource` (Amex) and `ChaseBenefitsSource` (Chase).
- **Test**: `BenefitsCoverageTest` (4 tests) asserts the line matches `^amex coverage:( [a-zA-Z]+=([0-9]+|[A-Z_]+))+$` and contains none of the digits, names, or amounts in its input.

## 1.2 Baseline from the owner's phone

- **Status**: not provided in this session yet. Stop rule applied: 1.4 and 1.5 continued by default.
- **Prepared**: a baseline debug APK built from the 1.1 code with the old budget, `C:\Users\BEDOURTHE\Documents\Benjamin\MileStone-apks\milestone-v0.8.1-baseline-debug.apk`, so the owner can record the before and after ratios in one sitting.
- **Owner table** (filled from the pasted coverage lines and the owner's own count of tracker bars on the issuer site):

| Card position | Credits with a tracker on the issuer site | Credits with amounts in MileStone, before | Second page, before | Credits with amounts, after | Second page, after |
|---|---|---|---|---|---|
| (pending owner) | | | | | |

## 1.3 Cause classification

Baseline lines were not available, so the classification uses the private captures (`app/src/test/resources/fixtures-private/`, gitignored), as 1.3 allows. Counts are listed credits per card, from the four Amex products captured.

| Card | Listed credits | (a) tracker only on the activity page, lost when it is cut | (b) title did not match its tracker | (c) tracker read, amounts not parsed | (d) Chase usage | (e) issuer shows no tracker |
|---|---|---|---|---|---|---|
| Platinum | 13 | 6 | 0 | 1 (also in a) | n/a | 6 |
| Business Platinum | 12 | 5 | 0 | 0 | n/a | 7 |
| Hilton Surpass | 1 | 0 | 0 | 0 | n/a | 0 |
| Delta Gold | 3 | 0 | 0 | 0 | n/a | 1 |

- **(a) dominates**: the Platinum Rewards page has 2 trackers and 0 open ones; its activity page has 10 trackers (6 open). Business Platinum: 2 Rewards trackers, no credit among them; 8 on the activity page. The old sticky cut skipped every later card's activity page after the first cut, which matches the owner's report.
- **(b) is zero**: every listed credit that has a tracker already matched under the old `matchTitle`; 1.5 is hardening only.
- **(c) is one**: the Platinum "Walmart+ Monthly Membership Credit" tracker has no spent, remaining, or progress element. Its amount is only in a badge whose text is "Earned this Year: $N" (confirmed with digits masked).
- **(d)**: no private Chase capture exists, so Chase cannot be classified from fixtures. The Chase coverage line (credits, credits without amounts) measures it in the after-fix run.
- **(e)**: these credits have no tracker on any captured page. After the fix they say "Amex shows no tracker for this credit".
- **No cause outside (a) to (e)** was found, so no new known gap.

## 1.4 Per-card budget

- **`BenefitsReadBudget`**: `allowsActivityPage` and `allowsViewAllPage` are decided per card, not sticky. A view-all page also requires an activity reserve for every waiting card, so view-all pages are always cut first. `totalMs(cardCount)` = cards x (20 s first page + 20 s activity + 10 s navigation) + 4 s, never below 120 s, never above 8 minutes.
- **`SyncManager`**: the full read is sized once from `cards.observeCards(programId).first().size`; the same value bounds `withTimeout`. A one-card read and a card-list read keep `totalMs(1)` = 120 s.
- **Bridge**: the single `secondPage` flag became `activityPage` and `viewAllPage` in `BridgeProtocol.benefitsConfig` and `extract.js`.
- **Tests**: `BenefitsReadBudgetTest` (7): a sized 5-card mixed read opens every second page; under pressure the pattern is view-all cut, activity kept, view-all cut, activity kept, last view-all kept; at every sampled moment a view-all page needs more time than an activity page; per-card decisions; a deadline already past; the sized total including 0 cards and the 8-minute limit. `SyncManagerBenefitsTest` (18) checks that five stored cards get `benefitsBudgetMs(5)` (above 120 s) and that no stored cards get the 120 s minimum.

## 1.5 Title match

- **`matchTitle`** now also ignores plural "credits" and "benefits" and enrollment wording ("Enrollment Required", "Enroll now", "Enrolled").
- **One-to-one**: a tracker claimed by two listed rows takes neither, so no listed credit is hidden; a listed row matching two trackers still merges into neither.
- **Storage unchanged**: LISTED and tracker sections stay separate replacement units.
- **Tests**: `BenefitsPresentationTest` (15) adds 9 synthetic title pairs with the shapes of the captured pairs, the two-listed-rows case, the two-tracker case, and a negative case.

## 1.6 Parser and Chase fixes

- **Class (c), count 1**: `extract.js` `readTracker` reads a tracker's badge as its spent text only when the tracker has no spent field and the badge starts with "Earned" and holds a dollar amount. New catalog selector `trackerBadge` = `[class*=MembershipTextBadge]`.
- **`PrivateBenefitsFixturesTest`** (2): every open tracker in the six private Rewards and activity captures has amounts (Platinum activity 6 of 6, Business Platinum activity 7 of 7, Business Platinum Rewards 2 of 2, Delta Gold Rewards 2 of 2, Platinum and Hilton Rewards 0 open). Skipped when the folder is absent, as on CI.
- **Class (d)**: not evidenced from fixtures; `ChaseBenefitsReader` unchanged.

## 1.7 Missing-amount reasons

- **`BenefitUi.missingAmountsReason`**, derived at run time from `BenefitsReadState` (only when it belongs to the card's current stored read) and the stored rows:
  - tracker sections not covered by the last read: "Not read in the last refresh (MMM d)";
  - a listed credit after trackers were read: "Amex shows no tracker for this credit" (or "Chase ...");
  - otherwise: "Amounts not shown by Amex".
- **Screen**: `CardBenefitsScreen` shows the reason in place of "Progress has not been read", keeping the `benefitProgressUnknown:` tag. Search, which has no read context, shows "Amounts not shown by the issuer".
- **Tests**: `BenefitsViewModelTest` (17) adds 5 cases (each reason, the no-read-state fallback, and a read outcome for an older stored read).
- **Superseded in Phase 2** (owner correction 2026-12-13): Amex and Chase show progress for every credit, so no text blames the issuer. The reasons are now "Not read in the last refresh (MMM d)" or "Amounts not read yet", and a credit with no tracker shows $0 of its stated amount. See `v0.8.1-last-phase-evidence.md`, Tier 3 cycles 2 and 3.
- **After-fix measurement**: pending the owner, with the fixed APK `C:\Users\BEDOURTHE\Documents\Benjamin\MileStone-apks\milestone-v0.8.1-fixed-debug.apk`.

## 1.8 ADR-0008

- "Clarification 2026-12-12: read budget sized by card count" added.

## 1.9 Focused tests and cheap checks

- **Command**: `.\gradlew.bat -q testDebugUnitTest --tests <11 classes> lintDebug assembleDebug compileDebugAndroidTestKotlin`, exit 0.
- **Results**: BenefitsFixtureTest 8, BenefitsCardReadsTest 13, BenefitsCoverageTest 4, BenefitsProtocolTest 22, BenefitsReadBudgetTest 7, PrivateBenefitsFixturesTest 2, StandaloneAmexBenefitsTest 7, SyncManagerBenefitsTest 18, BenefitsPresentationTest 15, BenefitsScreenTest 17, BenefitsViewModelTest 17: 130 tests, 0 failures, 0 skipped (private captures present on this machine).
- **Fast profile**: `python scripts/validate.py --profile fast` reports `private-input-boundary: PASS`, `syntax: PASS`, `handbook-freshness: FAIL`. Develop at `1f5fec2` passes the same check, so the failure comes from this phase's source changes, which the handbook hashes. The handbook update is plan step 2.3 and runs in Phase 2.
- **Private fixtures on CI**: `PrivateBenefitsFixturesTest` uses `assumeTrue` on the folder, as `BenefitsFixtureTest` does, so CI reports skips.

## Deviations

- **Files outside the plan's write paths**, each needed by a planned change:
  - `sync/extract/BridgeProtocol.kt`: the second-page flag split (1.4).
  - `data/catalog/StaticCatalogRepository.kt`, `domain/Models.kt`: the `trackerBadge` selector (1.6).
  - `sync/extract/PageDiagnostics.kt`: one comment named the removed `BENEFITS_TIMEOUT_MS`.
  - `test/.../BenefitsProtocolTest.kt`, `androidTest/.../BenefitsBridgeFixtureTest.kt`: callers of the renamed flag.
- **Minimum total**: the sized budget never goes below the earlier 120 s, so a one- or two-card program does not get less time than before. The plan named only the 8-minute upper limit.
