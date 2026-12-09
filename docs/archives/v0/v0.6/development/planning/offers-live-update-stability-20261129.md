# Offers Live Update Stability

## Evidence

The owner confirms Ink dashboard/list counts match, then reports repeated blinking on Offers. Independent source review identifies the cause in StoredOffersBrowser: a source object change invalidates prepared rows and then the grouped result, removing all visible rows while two background stages rebuild. The individual CardOffersScreen has the same temporary-null pattern. The ViewModel does not re-emit its initial Loading value, and hidden WebViews are transparent behind Compose.

## Correction

Retain the most recent computed rows only while grouping, query, filter, sorting and presentation mode still match. Revalidate retained rows against current exact program/card/offer/version, confirmed enrollment and presence/expiry admission. Withdraw removed or revoked rows immediately. Compare visible offer payload and card context, not whole snapshot equality or freshness, eligibility and confirmation timestamps; those metadata changes alone must not evict unchanged tiles. Legacy state filters still use current metadata.

Keep sorting and text normalization in the existing background workers. Cache bounded source validation per source/result, preserve stable item keys, scroll anchors and expanded details. Apply the same discipline to individual-card sorting. No timer, full-screen loading refresh, navigation animation change, new store or mutable global projection cache.

## Verification

A real Compose test freezes frame advancement after a source update and inspects the intermediate tree. Metadata updates must retain expanded details, confirmed additions must retain the scroll anchor and eventually appear, and withdrawn enrollment must disappear immediately. Include freshness/eligibility/timestamp-only changes, query/filter changes and exact-version controls. Run the affected browsing, card and large-text flows, then fresh current-source qualification before installation. The prior qualified installed artifact remains unchanged during local correction.

## Construction Limit

construction-debt: retain and validate existing computed projections. No additional scheduler or UI state engine.


## Focused Results

The original intermediate-frame reproduction fails before the Offers correction. After both corrections, all 52 selected unit cases, all 20 selected emulator cases and lint pass. All four Offers update cases and both new Amex fallback cases are included. The original focused aggregate receipt remains FAIL because updates to three handbook files changed the whole-input fingerprint during execution. Preserve that receipt and its passing case outputs without converting it to PASS. A separate full current-candidate qualification runs every required local and emulator check, coverage, Search, security and report reconciliation. No current-source phone installation or acceptance is claimed.

Evidence: reports/offers-dashboard-followup-20261127/amex-offers-stability-green/result.json; reports/offers-dashboard-followup-20261127/amex-offers-stability-current-complete-qualification/running.json.
