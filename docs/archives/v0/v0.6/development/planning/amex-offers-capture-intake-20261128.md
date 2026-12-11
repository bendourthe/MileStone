# Amex Offers Capture Intake

## Owner Request

Use the new MileStone Capture pages to implement Amex in the shared Offers feature: read added offers on every available card, discover and add future independently eligible offers, and remove expired offers from current lists. Preserve the existing program/card artwork, offer search, grouping, filtering, sorting, shared Settings controls, targeted refresh, Stop and progress. Card identity must reuse Benefits and the card catalog, without manual mapping or renaming.

## Retrieved Evidence

Eight saved Amex pages were retrieved through the existing sanitizer into the ignored private-fixture folder. Two were saved on November 21; six were saved on November 28 between 6:56 PM and 6:58 PM Pacific. No capture was repeated, no app data was cleared, no issuer action was dispatched and no phone instrumentation ran. Retrieval and structural receipts are under reports/amex-offers-capture-admission-20261128. Private HTML is not publication evidence and must never be committed or printed.

The new pages cover the overview, selected-card dashboard, Offers preview, open card selector, another card's Offers preview and the expanded added-offers list. The final page contains 106 distinct candidate rows with one merchantOfferSuccessIcon, merchantOfferDetailsLink and merchantOfferTermsLink each. This matches its captured added-section count. These are observations of one page, not production limits or complete coverage of every card.

The current Benefits configuration already uses simple_switcher_combobox, simple_switcher_listbox, simple_switcher_display_name, simple_switcher_display_number_val and simple_switcher_selected_option_display. Reuse that selector and binding contract; the selector's option count, display names, endings and ordering must never define production coverage.

## Missing Identity Evidence

The 106 candidate rows and their 1,908 descendants expose no id, href, data-offer-id or equivalent identity attribute. Merchant text, reward text, row position and an added icon cannot substitute for an issuer offer identifier. The HTML also does not prove the live account binding or the full details/terms content behind each button. Do not infer source admission or enrollment permission from these captures alone.

A bounded local field-name probe is prepared and tested against a synthetic offer object with poisoned balance, credential and payload getters. Its three getter/origin/page tests and five host-side output-validation tests pass. No forbidden getter is read, unexpected fields and values are rejected, and the debugger is instructed to refuse side effects. The live command targets only the Capture application and the known Amex added-list shape. It emits a whitelist of field names, not card or offer identifier values, and makes no navigation or issuer-request commands. The owner opened the existing Added to Card View all page and fulfilled the manual prerequisite. field-name-window-v2.json records PASS with 75 details controls and 75 added markers. The bounded field-name observation identified offersList and its offerId, offerType, image, title, terms, expiration and enrollmentDetails fields; one sampled row also exposes merchantCtaDetails. No identifier values were emitted. The optional final type-only probe returned TARGETS unavailable after the view was no longer available; it does not invalidate the successful field-name observation and requires no repeated manual step. The phone-check window is complete.

## Implementation Direction

1. Establish stable issuer offer identity, the same physical-card binding used by Benefits, selected-card transitions and complete-list criteria. Build synthetic fixtures with varied cards, merchants, ordering, totals and partial reads; retain missing evidence as unknown instead of inventing identifiers.
2. Add an Amex provider to the existing OffersSource, storage and refresh paths. Replace Chase-only registration and view-model aggregation with provider-aware composition. Preserve existing offers and metadata on incomplete reads; remove verified expired or absent offers only under the shared lifecycle rules. Keep history and uncertain action records.
3. Implement an Amex action adapter through the existing reservation, restriction, cancellation and issuer-confirmation contracts. Default-on adding remains the owner policy for every independently eligible card. A genuine campaign-level single-card restriction requires its own selection handling; identical merchant text is not a restriction or a cross-card deduplication key. No speculative click may be treated as successful enrollment.
4. Verify real reader/action boundaries, exact-card refresh, app-open scheduling, Stop/progress, dashboard/list agreement and regression preservation. Complete the canonical local, native, coverage, Search, security and integration gates before delivery. Use adb install -r for final phone installation and keep all instrumentation on the verified emulator.

## Admission and Queue

The approved v0.6.0 plan delivers Chase and retains a separate Amex integration with an issuer-permitted-path requirement. This intake does not change that condition, enable live Amex automation, widen signed authority or claim that permission is established. The full requested Amex behavior remains the goal; a disabled or capture-only prototype is not delivery.

The deterministic current-worktree inventory contains in-progress v0.6.0 and planned v0.7.0. The unrelated primary checkout's v0.8 planning commits remain preserved. v0.6.1 is a candidate slot after Chase, subject to the concrete source-admission result, queue review and upfront approval; no new canonical member or version has been admitted here and no existing plan is renumbered. Production integration shares AppContainer.kt, domain/Offers.kt and ui/offers/OffersViewModel.kt with the current Offers work, so it must use the verified integrated base rather than mutate the source while Chase qualification is running. Read-only capture admission and local schema-probe work can proceed independently now.

## Current Chase Verification

Source de75a8f4 passes all seven canonical full-local groups: 831 unit cases, zero failures/errors and 14 existing skips. Seven affected native safety cases, 14 freshness unit cases and eight scoped review lenses also pass. The original full-native process lost result collection during the tool-turn interruption and has no complete receipt; no pass is inferred from retained device events. Only the 280-case native and paired-coverage portion is restarted under a hidden, separately owned controller, preserving the full-local result and the original partial evidence. Search and final report reconciliation remain separate. No new build is installed or released by this intake.
