# Amex Offers Adapter Contract

Status: source-admission design from the owner-provided captures and the completed Capture-only field-name window. This is not an admitted release plan, an app implementation, or permission to enable live Amex automation.

## Evidence

Eight sanitized saved pages cover Home, selected-card dashboard, Offers preview, card selector, another card and the expanded Added to Card list. One expanded saved page contains 106 distinct added rows. The completed live Capture-only observation contains 75 details controls and 75 added markers. These are different selected-page observations; neither count defines production coverage. The field-name result is reports/amex-offers-capture-admission-20261128/capture-field-names-1795924345651.json. No private values are reproduced here.

The observed React component has offersList, enrollmentQueue, offersToEnroll and offerEnrollmentFailure fields. The first two bounded list objects expose offerId, offerType, image, title, terms, expiration and enrollmentDetails; one also exposes merchantCtaDetails. Only field names were observed. Primitive types, nested display shapes and identifier stability across page loads are not yet qualified. The optional type-only probe subsequently found no Capture target and is not a successful source observation. No repeated capture is required to preserve the successful observation.

## Mapping

| Source | Shared destination | Admission requirement |
| --- | --- | --- |
| Existing Benefits card selector and catalog | CardKey and issuer source link | Unique exact selected-card binding in the same connection; no display-text-only or merchant-only match |
| offersList item offerId | MerchantOffer.id | Bounded nonblank opaque ID, stable on repeat read and unique within the exact card; no synthesized row-index identity |
| title and other verified display fields | MerchantOffer.merchant, title and description | Qualify actual source types and semantics before mapping; do not assume title means merchant or reward |
| terms | MerchantOffer.terms | Qualify full safe readable content; remove active markup and preserve issuer wording; absence remains absent |
| expiration | expiryLabel and expiryEpochDay | Parse only a verified date shape with issuer-local date semantics; ambiguous dates do not trigger removal |
| enrollmentDetails and visible added state | enrollment and lastConfirmedAddedEpochMs | Qualify state meanings and agreement with selected-card rows; a button press alone never confirms success |
| Complete added and available sections | OfferRead.status | Separate section completeness; Added to Card alone cannot prove completeness of the entire card inventory |

## Read Boundary

Reuse OffersSource.read and readCard, the native WebView host, selected-card scheduling and the shared store. An exact-card request must not fall back to program-wide navigation. Add an Amex source kind only with its exact connection/account binding and migration coverage. Reuse Benefits selector controls and product naming/artwork. Reject ambiguous or conflicting source links while preserving stored data. The owner should not have to manually map cards already qualified by Benefits.

A selected-card transition invalidates earlier document evidence. Accept a read only when the native connection, selected card, document generation and fresh issuer evidence agree. Missing IDs, duplicate IDs, mixed-card rows, a loaded preview, an unfinished list, a navigation error or cancellation yields a partial or failed result. Preserve known offers and details on partial reads. A complete added subsection can update confirmed added rows without deleting available or previously stored rows outside that subsection. Do not equate the absence of an offer in Added to Card with expiry.

## Action Boundary

Reuse OffersAutomation, the existing reservation ledger, execution mode, Stop checks and source-confirmation contracts. Keep the global Settings toggle and default-on policy. Automatically add each independently eligible card offer only when its source action is qualified and live Amex activation is permitted. A genuine campaign restriction is handled explicitly; identical merchants or titles are not campaign identity and never justify cross-card deduplication.

Enrollment must bind exact card, offer ID and fresh source state before dispatch. Confirm from a fresh issuer read for that card and offer. Cancellation, backgrounding, navigation failure, uncertain response or missing confirmation stays uncertain and must not lead to blind redispatch. The shared ledger retains action history. Do not inspect function internals, call arbitrary React callbacks or infer authorization from component field names.

## Presentation and Lifecycle

Register Amex through provider-aware composition in AppContainer and OffersViewModel rather than copying the Chase-only UI or adding a second store. Dashboard, filters, search, sorting, card images and details consume the same canonical rows. Counts use the same confirmed-added rule as the list. Do not show technical enrollment/eligibility timestamps in offer details. Display qualified merchant, reward, card identity, expiry, description and terms using the approved Offers layout.

Refresh new and existing cards through the shared inventory reconciliation. A same-ending product change updates catalog naming/artwork and dependent data under the existing partial-inventory safeguards. Remove expired rows using qualified expiry evidence; remove disappeared cards/offers only after the appropriate complete authoritative inventory. Preserve historical action records and uncertain work.

## Verification

1. Source tests cover varied synthetic IDs, card counts, order, identical merchants across cards, loaded previews, complete subsections, missing fields, ambiguous dates, mixed documents, malformed IDs and partial inventory. No owner name, ending, ordering or captured count is a production rule.
2. Native emulator tests exercise actual WebView selection and reader boundaries, exact-card dispatch, cancellation before and after issuer interaction, uncertain confirmation and reopening. Never run instrumentation on the owner phone.
3. Repository tests prove partial reads preserve offers/terms, complete verified expiry removes only affected rows, new-card discovery and same-ending product replacement reconcile correctly, and dashboard/list counts agree.
4. Shared UI tests cover program/card filters, offer-only search, sort defaults, details, scoped refresh, Stop and progress. No parallel search or enrollment policy is introduced.
5. Final integration uses current full-local, complete emulator, combined coverage, unchanged 200 ms Search threshold, security, source acceptance and required hosted merge checks. Install on the owner phone only with adb install -r after a qualified build; installation and local tests are not release completion.

## Queue and Activation

Chase v0.6.0 qualification continues independently with its source frozen. Amex production work must use the verified integrated base. This contract does not assign v0.6.1, renumber v0.7/v0.8, amend signed authority or claim a disabled foundation is delivered. A separately scoped canonical plan follows source feasibility and queue review. The approved requirement for an Amex-permitted path remains open; the owner-provided captures establish technical evidence, not that permission. No live enrollment is enabled here.

## Local Prototype Proof

Eight synthetic offline admission cases pass in reports/amex-offers-capture-admission-20261128/offline-row-admission-verification.json. They cover wrong-card rejection, partial-only admission, duplicate/missing IDs, independent same-merchant offers on two cards, preservation of stored terms and absent rows, accessor rejection without getter execution, unknown display/date shapes, failed-read preservation and the 5000-row limit. The immutable receipt includes input hashes. This prototype reads no real captures, issues no issuer requests, has no app registration and establishes neither production readiness nor live activation authority.
