# Phase 5 Evidence: Benefit Terms Reading

Plan: `docs/releases/v0/v0.10/plans/v0.10.0-refresh-and-benefits-fixes.md`, Phase 5 (T019 to T023).

## 5.1 Decision: terms source and cost per issuer

Captured by the owner on 2026-12-17 with the capture build, copied through `app/src/capture/sanitize_capture.py` into the gitignored `app/src/test/resources/fixtures-private/` (nothing from that folder is committed). Measured with structure-only scripts that print tags, classes, counts and sizes, never text; the title match below compares text inside the two private files and prints counts only.

| Fact | American Express | Chase |
|---|---|---|
| Captures | `amex-1797530390911.html` (Benefits, View all), `amex-1797533425711.html` (the card's benefit terms page) | `chase-1797530547442.html` (Track usage), `chase-1797530566049.html` (All benefits) |
| Where terms are | A separate page per card product, linked from the View all and Activity pages but not the Rewards page (`/card-benefits/terms/<product>`, here `platinum`, link class `track-benefits-view-term-cta`; link counts in the older private captures: 2 to 5 on each View all and Activity page, 0 on each of 7 Rewards pages) | On the Benefits page MileStone already reads: one `.termsAndConditions` block per benefit |
| Terms container | `main > section > div > span`: one flat block (about 234,000 characters for this card) holding 82 `div.font-weight-bold` headings, each followed by that benefit's terms up to the next heading | Each `div.termsAndConditions` (29 per card, 124 to 3,691 characters), all inside one `[data-testid=slideIn]` panel and none inside a benefit row; each block holds its own `h3` (the benefit's title) followed by its terms |
| Expander | None inside the terms: the page's 17 `aria-expanded` controls are the site menu, footer and card switcher | None: 0 `aria-expanded` inside terms blocks, none hidden by an ancestor (`hidden`, `.hide`, `aria-hidden`) |
| Enroll or Activate controls | 0 on the terms page | Present elsewhere on the Benefits page; the reader takes text only from terms blocks |
| Time per page | Amex Benefits pages measured about 3.7 s each (`amex benefits card: index=1 outcome=read elapsed=7470 pages=2`); the reader caps any page at 20 s (`BenefitsReadBudget.MAX_PAGE_MS`), under the 30 s limit. The terms page's own time is logged on its first live read | No extra page |
| Benefits without terms per card | All (none stored yet) | All (none stored yet) |
| Refreshes to fill | One terms page per card: one Benefits refresh with budget left fills a card | The next Benefits refresh fills every card it reads |
| Title match | 72 of 100 View-all headings match a terms heading exactly after normalizing, 10 more by containment, 18 unmatched (some are section headings, not benefits) | Terms sit inside the benefit's own block, so no matching is needed |

### Decision

- **Both issuers are needed**: neither is marked not needed in 5.2 to 5.4.
- **Plan delta**: Amex has one terms page per card product, not one per benefit, so the Amex read costs one page per card. The slug rule (`^[a-z0-9-]{1,80}$`, joined to the fixed path `/card-benefits/terms/`) applies to the product slug taken from the View all page's terms link. Chase needs no extra page: its terms are taken during the Benefits read already running.
- **Terms key**: the normalized benefit title for both issuers (the same normalization as `BenefitsPresentation.matchTitle`). A benefit whose card's terms were read but match none shows "<Issuer> does not publish terms for this benefit" (the plan's wording).
- **Reader rules kept from 5.2**: click nothing (neither issuer needs a click, so the reader has no click step at all); text only from the terms container; drop any line with the card's last digits; cap each benefit's terms at 16,384 characters.

## Verification

Run from the worktree root in PowerShell:

| Check | Command | Result |
|---|---|---|
| Local gate | `.\gradlew.bat -q testDebugUnitTest lintDebug assembleDebug assembleCapture compileDebugAndroidTestKotlin` | exit 0; 1,178 unit tests, 0 failures, 0 errors |
| Whole instrumented suite on the emulator | `$env:ANDROID_SERIAL="emulator-5554"; .\gradlew.bat -q :app:connectedDebugAndroidTest` | 377 tests in 47 classes, 3 failures, fixed or explained below |
| Reruns of the failures | the same command with `-Pandroid.testInstrumentationRunnerArguments.class=<test>` | `theTermsPageIsReadOnceAfterEveryCardsProgress` and `aFailingViewAllPageKeepsTheStoredListWhileTheTrackersUpdate` pass |
| Fast checks | `python scripts/build_handbooks.py`, then `python scripts/validate.py --profile fast --quiet` | `fast: PASS` |

The three failures of the whole-suite run:

- `HeadlessSyncFixtureTest.theTermsPageIsReadOnceAfterEveryCardsProgress`: the first fixture card reads the Activity page, which had no terms link, so only the second card found its terms page. The real Activity pages carry the link (table above), so the fixture was wrong: `benefits-activity.html` now has it.
- `HeadlessSyncFixtureTest.aFailingViewAllPageKeepsTheStoredListWhileTheTrackersUpdate`: the second read is now an explicit Benefits refresh (one scheduled run per period). The log shows it signs in first (`session-read finished: outcome=success elapsedMs=7621`) and then waits on the failing View all page until its budget ends (`benefits read: pages=4 ... total=37391ms stop=budget`): about 47 s, over the test's 40 s wait. The behavior is the intended one; the wait is now 90 s.
- `SearchLatencyTest` (p95 1,483 ms, limit 200 ms): the class says "Optional debug diagnostic; CI measures the same scenario in the optimized benchmark variant", and the repository's device profile excludes it (`notClass=...SearchLatencyTest`). The emulator had run for more than a day with a load average of 8 to 10 on 4 cores and 840 MB in swap; after a cold boot the debug p95 was 285 ms. Phase 5 does not change Search. The optimized measurement runs in the final phase's full-suite pass.

CI impact: the new schema `app/schemas/.../12.json` is covered by the full profile's schema check, which fails when `app/schemas` differs from the committed files after a build. The new unit and instrumented tests run under the existing `testDebugUnitTest` and `connectedDebugAndroidTest` tasks. No pipeline change.

## Stability gate

| Gate case | Test | Result |
|---|---|---|
| 5.1 evidence exists before 5.2 starts | The 5.1 table above was written from the owner's captures before the reader code; the reader follows its decision (per-product Amex page, Chase blocks in the Benefits read) | done |
| Migration 11 to 12 keeps cards and benefits and adds an empty terms table tied to cards | `MigrationTest.version12KeepsCardsAndBenefitsAndAddsAnEmptyTermsTableTiedToCards` | pass |
| The reader never clicks an Enroll or Activate control | `BenefitTermsFixtureTest` (instrumented, Amex terms fixture with an Enroll button, an Activate expander and a menu expander); `ChaseBenefitsFixtureTest.followsTheOwnerPath...` (Chase panel with an Enroll button) | pass; the reader has no click step |
| A read that skips terms keeps stored terms | `SyncManagerTermsTest.readTermsAreStoredAndAReadWithoutTermsKeepsThem`; `HeadlessSyncFixtureTest.theTermsPageIsReadOnceAfterEveryCardsProgress` (a read that wants no terms opens no terms page) | pass |
| The progress part of the read takes no less budget than in v0.8.1 | `BenefitsReadBudgetTest.aTermsPageStartsOnlyWithAWholePageLeftAndProgressBudgetsAreUnchanged`; the terms page opens only after every card's progress (`theTermsPageIsReadOnceAfterEveryCardsProgress` checks the log order) | pass |

Other new tests: `BenefitTermsReaderTest` (6: slug rules, card-digit lines dropped, keying, title lookup, terms link from any benefits page, message bounds), `SyncManagerTermsTest` (3), `BenefitDetailsTest` (2 added: stored terms with their date and the "does not publish" line; a welcome bonus has no issuer terms), `BenefitDetailsScreenTest` (Robolectric: Load terms now, then loading, then failure, then terms with "Details read Dec 17, 2026").

## Device check

The Verification Expectation needs a real Benefits refresh with signed-in Amex and Chase accounts. The emulator has none, and the owner's phone runs the v0.9.0 build for its 72-hour test, which rules out an install now. Recorded as QG-4 in `docs/releases/v0/v0.10/known-gaps.md`, for the final phase's owner testing.

