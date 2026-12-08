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

The combined candidate (`a73f111215d005b9aa09b4d7650ac146f6b6e2f0a4ea1c2c71d7970f6d630c9b`) passed all canonical profiles (`full`, `platform`, and `report`) in `reports/amex-offers-final-qualified-v11/summary.md`:

- `full` (Windows): all 7 groups PASS; 918 unit cases (0 failures, 0 errors, 16 documented skips), unit line coverage 11393/16157 (70.51%), `handbook-freshness` PASS, `handbook-render` PASS, `security` PASS (0 findings, synthetic positive control detected).
- `platform` (cold-booted `emulator-5554`, `ro.kernel.qemu=1`, canonical `1080x2340` viewport with original `1080x2400` display restored): `android-emulator-runtime` PASS with 319 cases (0 failures, 0 errors, 0 skips) and combined line coverage 14736/16159 (91.19%); `optimized-search-performance` PASS with `p95 = 68.3861 ms <= 200 ms` (`min = 23.5671 ms`, `max = 68.6602 ms`, 30 measured samples, 3 warmups, preservation passed).
- `report`: PASS across paired `full` and `platform` receipts with matching `source_sha256` (`1d64ca899b6d2cc68fa5cb1469da8a36fd0fc1d061bbe88e19c38cf3e3910bac`).

## Live device observations

- On the owner's Pixel 11 Pro Fold (`66301FDDJ003SU`, app data preserved with `firstInstallTime=2026-11-07 13:26:20`), all 4 Amex cards were discovered and read (`inventories=4/4`), promotional `CARD` tiles were excluded, stored offer tiles expanded to show merchant details, and chosen shared offers enrolled and confirmed independently on Added to Card (`selected=15 clicked=15 settled=15 confirmed=15 skips={}` on Platinum, followed on December 7 by `confirmed=7` at `14:02` and `confirmed=1` at `15:18`, bringing Platinum to 90 added / 0 available and Aspire to 102 added / 0 available, alongside Business Platinum at 316 added and Delta Gold Business at 16 added).
- Zero-available-offer cards (Platinum and Aspire after enrollment) read cleanly as complete 0-offer lists (`available=0 availableComplete=true`) including empty-to-empty SPA card switching.
- Empirical live testing at `15:18` (`clicked=2 settled=2 confirmed=1 skips={confirm-not-in-enrolled=1}`) and `15:31` confirmed that Amex's backend rejects enrolling an `offerId` already marked `ADDED` on another card even when the web UI still renders an add button on sibling business cards. Installed build `a73f111215d005b9aa09b4d7650ac146f6b6e2f0a4ea1c2c71d7970f6d630c9b` treats already-added and newly-confirmed cross-card Amex offers as claimed (`16:12:28` live log: `inventories=4/4`, `eligibleRaw=1 filteredAdded=1 campaigns=0 selected=0 questions=0 skips={}`), scrolls the full **Offers refresh summary** card cleanly, separates each card in refresh details with bordered `OutlinedCard` containers and `CardArtwork`, displays a single 4-item metrics row (`Found`, `Already added`, `Newly added`, `Removed`), and moves any unadded offers into a collapsed-by-default yellow alert bar (`UnaddedOffersAlert`). The owner verified the installed build live on December 7, 2026.

## Shared Amex offers

Amex's U.S. Offers FAQ specifies one eligible card per offer for each card member. When the same offer appears on several cards for the signed-in member, MileStone asks the member to choose one. A separately eligible additional card member can enroll independently through their own account. [Amex Offers FAQ, Eligibility and Card Rules](https://www.americanexpress.com/en-us/benefits/offers/)

## Outstanding verification

- Push `feat/amex-offers`, merge into `origin/develop` after hosted CI passes, and run `/update release` for `v0.6.0`.

