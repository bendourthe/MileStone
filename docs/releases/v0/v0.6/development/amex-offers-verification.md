# Amex Offers verification

## Combined candidate

The local `feat/amex-offers` checkout includes the Chase refresh fixes from `fix/v0.6.0-refresh-feedback`. Both branches were based on `5d73c8f` when the fixes were combined. The source checkout and its existing draft PR were left in place.

## Emulator observations

Five focused Android tests passed together on December 5, 2026. The issuer pages in these tests were synthetic. No live account was involved.

| Behavior | Observation | Test |
| --- | --- | --- |
| Existing and new offers | The initial refresh stored offers already marked as added. It enrolled a card-specific offer and verified the result on a fresh Added to Card page. The stored tile expanded to show its merchant, description, and terms. | `AmexOffersImportTest` |
| Shared offers | The first eligible saved card was selected by default. A different choice could apply to the remaining offers where that card was eligible. The user could defer the next choice and return to it. | `AmexOfferChoiceDialogTest` |
| Interrupted enrollment | A later read found the same offer still available after an interrupted attempt. The recovery pass left it alone, and a subsequent refresh enrolled it successfully. | `AmexOffersImportTest` |
| Removal and identity | A missing offer was retired on the card whose available and added lists both reported matching totals. It was retained on the card without that evidence. Conflicting titles for one issuer ID did not produce an enrollment choice. | `AmexOffersImportTest` |
| Page controls | A changed offer or a page indicating more results prevented enrollment. Blank or loading content was distinguished from an explicit empty list. Confirmed merchant rows were bound to the selected card. | `AmexOfferAddControlTest`, `AmexOffersPageReaderTest` |
| Card inventory | Inventory-only refresh returned all three synthetic cards without visiting individual Benefits pages. A selected-card Benefits refresh still read the requested card. | `HeadlessSyncFixtureTest.amexAdapterSelectedCardReadsOnlyThatCardsBenefitsAndProductMetadata` |

## Local validation

The combined candidate (`25f512f748d69f9bea921e42e54f5de9fe8a380bceb30f65a595f8e4d972dea6`) passed all canonical profiles (`full`, `platform`, and `report`) in `reports/amex-offers-final-qualified-v6/summary.md`:

- `full` (Windows): all 7 groups PASS; 917 unit cases (0 failures, 0 errors, 16 documented skips), unit line coverage 11367/16138 (70.44%), `handbook-render` PASS, `security` PASS (0 findings, synthetic positive control detected).
- `platform` (verified `emulator-5554`, `ro.kernel.qemu=1`, canonical `1080x2340` viewport with original `1080x2400` display restored): `android-emulator-runtime` PASS with 318 cases (0 failures, 0 errors, 0 skips) and combined line coverage 14712/16140 (91.15%); `optimized-search-performance` PASS with `p95 = 107.9669 ms <= 200 ms` (`min = 21.3402 ms`, `max = 146.8179 ms`, 30 measured samples, 3 warmups, preservation passed).
- `report`: PASS across paired `full` and `platform` receipts with matching `source_sha256`.

## Live device observations

- On the owner's Pixel 11 Pro Fold (`66301FDDJ003SU`, app data preserved with `firstInstallTime=2026-11-07 13:26:20`), all 4 Amex cards were discovered and read (`inventories=4/4`), promotional `CARD` tiles were excluded, stored offer tiles expanded to show merchant details, and chosen shared offers enrolled and confirmed independently on Added to Card (`selected=15 clicked=15 settled=15 confirmed=15 skips={}` on Platinum, plus `confirmed=1` on a subsequent new shared offer, plus unique Business Platinum and Delta Gold Business enrollments).
- Zero-available-offer cards (Platinum and Aspire after enrollment) read cleanly as complete 0-offer lists (`available=0 availableComplete=true`) including empty-to-empty SPA card switching.
- Installed build `25f512f748d69f9bea921e42e54f5de9fe8a380bceb30f65a595f8e4d972dea6` adds non-sticky scrolling across the entire **Offers refresh summary** card and wave-scoped enrollment for offers already added on one card that Amex still explicitly lists with a live `+` button on remaining cards (awaiting owner confirmation of that final live trial).

## Shared Amex offers

Amex's U.S. Offers FAQ specifies one eligible card per offer for each card member. When the same offer appears on several cards for the signed-in member, MileStone asks the member to choose one. A separately eligible additional card member can enroll independently through their own account. [Amex Offers FAQ, Eligibility and Card Rules](https://www.americanexpress.com/en-us/benefits/offers/)

## Outstanding verification

- Confirm on the installed Pixel 11 Pro Fold build (`25f512f748d69f9bea921e42e54f5de9fe8a380bceb30f65a595f8e4d972dea6`) that the remaining re-offered Business Platinum / Delta Gold Business offer prompts/enrolls as expected and that scrolling inside expanded **Offers refresh summary** details scrolls the summary header out of view.

