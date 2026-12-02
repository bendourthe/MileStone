# Amex Refresh and Progress Follow-up

## Evidence

The owner reports unclear progress, one applied Amex card and three stale cards, a wrong upgraded product, missing Amex offers and retained verification texts. Safe installed-build diagnostics show a complete four-card inventory, one activity-page read, a switched standalone View all response and a final budget stop with one applied and three failed cards. Catalog scoring ties Hilton Honors and Hilton Aspire. No private source values are reproduced.

## Corrections

1. Reproduce and correct Aspire catalog specificity without renaming saved cards manually.
2. Accept only a verified selected-card standalone View all list as LISTED coverage, preserving unread trackers and advancing to later cards. Reject wrong-card and unsolicited pages; accept a current qualified list for the native-requested card even when a full reload loses the page-local switch flag; retain existing budget and nonce checks.
3. Add actual inventory, card-index and page-stage progress through the existing callback and page-progress model. Name completed benefits explicitly. Offer progress must distinguish reading, attempted addition and issuer-confirmed addition; never invent totals or success.
4. Reconcile Amex Offers against its existing source-admission contract. The offline prototype is not production support; the issuer-authorized activation requirement remains open.
5. Retain the SMS assessment: deletion requires Android's default SMS role. No messaging role, permission expansion or deletion is authorized by this correction.

## Verification

Use failing catalog and standalone-page reproductions, wrong-card and unswitched controls, stored tracker preservation tests, progress presentation and callback tests, then the actual emulator WebView flow. A changed candidate requires fresh whole-candidate qualification before phone installation. Existing qualified APK and receipts remain historical proof, not a pass for the new source.

construction-debt: reuse the existing read state machine and progress flow; no new timer, deadline extension, identity heuristic, database migration, scheduler or signed-record edit.

## Focused Emulator Verification

The reload-focused gate passes 100 selected unit cases, both APK builds and lint with unchanged inputs. The actual native-reload run passes both card traversal cases, but fails two UI expectations that incorrectly included the issuer in the product-only card display name. CardNamesTest already specifies Sapphire Preferred for CHASE SAPPHIRE. The corrected native-ui-label run passes both UI cases, and current-card/adding-offer screenshots at normal and 1.8 text scale are visually inspected. The production APK is unchanged between those emulator runs. The earlier failed outcomes remain retained; no phone installation or whole-candidate qualification is claimed.

A separate regression now checks that a later tracker revisit preserves the first qualified list if its second list cannot be read. Existing Amex captures expose Rewards navigation anchors, but anchor presence alone is not proof of a complete tracker read. Full tracker freshness and current whole-candidate qualification remain open.

## Tracker Revisit

The first new preservation regression reproduces the bug: a later Rewards read discards an already-qualified list if the second list fails. The correction retains the first list and replaces rather than duplicates listed rows after a successful second list. A standalone list can now try an existing same-origin Rewards anchor once for the native-requested card, within the unchanged overall read budget. Missing navigation or an expired page allowance preserves the list and continues the card traversal with partial feedback. No account URL is constructed or exported, and no enrollment capability is added.

Matching section-read generations now distinguish list-only freshness on both card tiles and card details: Spending and credit trackers were not updated. Stale or unrelated freshness metadata is ignored. The new focused gate is running. Incremental review identified two progress defects to correct after this frozen run returns: the initially displayed card needs its actual identity when reporting completion, and an incomplete selector must not supply a total smaller than the completed-card position. Negative native revisit coverage is also required before qualification. These findings remain open until corrected and verified.
