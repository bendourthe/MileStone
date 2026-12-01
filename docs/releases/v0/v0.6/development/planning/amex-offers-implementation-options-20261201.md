# Amex Offers Implementation Options

Status: the owner chose A on 2026-12-01 UTC and kept the issuer-authorized-path requirement. The options below are historical. No live activation, native authority or release version is granted by this document.

## Current State

The installed Amex Benefits correction is accepted: the owner confirms the upgraded card name and all four card updates. Amex merchant Offers is separate. No Amex Offers source or action port is registered in production. The retained offline row-admission prototype has eight passing synthetic cases and explicitly reports app_implementation false and issuer_requests false. Existing saved captures and structure-only receipts identify the Offers area and card selector; no further capture is requested.

## Existing Constraint

The [approved v0.6.0 plan](../../plans/v0.6.0-merchant-offers.md) explicitly requires an issuer-authorized integration path before live Amex Offers interaction and assigns Amex to a separate integration after Chase. [Amex's current published terms](https://www.americanexpress.com/en-us/benefits/offers/partner-terms/) prohibit automated Offers interaction using tools Amex has not authorized. A signed-in browser page establishes a technical route, not Amex authorization. No supported consumer-enrollment API or issuer permission applicable to MileStone has been established. Smart Offer Partnerships documentation describes a partner product and does not itself establish access to an individual's existing consumer Offers.

## Required Implementation

1. Discover current Amex cards through the existing session and canonical card keys; preserve same-ending product updates, catalog names and artwork. Never hard-code the owner's inventory or card count.
2. Read and traverse the complete already-added Offers list independently for every card. Store it in the shared Offers repository, count added/current offers for the dashboard and show descriptions, terms and expiry through the existing Offers views and search.
3. Detect unadded offers from qualified current source state. Use the exact Amex Add control for the bound card and offer, then confirm added state through a fresh issuer-owned read. Optimistic UI, a click, cached state or navigation is not confirmation.
4. Add confirmed offers to the same per-card store and dashboard count. Preserve uncertain actions without resending blindly; honor Stop, foreground/session changes, the global default-on adding preference and independent card/campaign restrictions.
5. Remove expired offers according to issuer date/state. Authoritative complete disappearance can reconcile the stored list; partial or failed reads preserve prior data. Respect explicit Amex single-card or cardmember restrictions without deduplicating merely matching merchants.
6. Wire Amex into program refresh, Benefits refresh and Offers-only refresh with the owner's existing scoped controls and detailed card/offer progress. Do not add a separate issuer-specific setting.
7. Verify varied inventories, already-added/unadded states, unfamiliar merchants, pagination, duplicate merchant offers on independent cards, changed products, expired offers, partial reads, exact-card/offer confirmation, restrictions, cancellation and recovery. Existing captures remain private and are accessed only through approved sanitized/structural boundaries.
8. Qualify source admission and the complete integration before claiming delivery. Preserve the Chase release sequence and obtain native plan/publication authority for the separate Amex integration.

## Decision

| Option | Project policy | Consequence |
|---|---|---|
| A, recommended | Retain the issuer-authorized-path requirement | Continue Chase v0.6 and permitted Amex preparation; live Amex automation waits for an established authorized path. No request for more captures or account credentials. |
| B | Change the project's requirement and request a separate on-device browser integration plan | Prepare that explicit scope for native approval and implementation. This changes the prior project restriction; owner approval is not authorization from Amex and does not change its published terms. |

This is a product-policy decision, not a technical claim that an API is mandatory. Neither option authorizes purchases, credential export, access-control bypass, issuer contact, partner enrollment, publication or signing-record edits. The current frozen v0.6.0 run is not silently widened.
