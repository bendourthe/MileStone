# Amex Offers Follow-up

**Owner decision**: 2026-11-23, Chase first, then Amex.
**Status**: deferred integration; not delivered and not a Chase-first v0.6.0 release prerequisite.

## Goal

Extend the shared Offers tab, stored-offer search, grouping and per-eligible-card automatic adding to Amex after Chase is qualified. Reuse shared identity, lifecycle, pause/off controls and confirmation/recovery contracts. Do not replace automatic adding with manual-only behavior or deduplicate offers across independently eligible cards.

## Admission

Establish an Amex-permitted integration method, then verify exact card/profile binding, offer identity, complete-list traversal, eligibility/restrictions, safe readable terms, add controls and issuer-state confirmation from actual source. A signed-in browser page is a possible technical source; an API is not presumed mandatory. A visible page or owner login alone does not establish permission for third-party automated offer interaction. Keep live Amex automation disabled while that question is unresolved. Existing Amex Benefits are unaffected and remain eligible for v0.7 category views.

## Delivery Boundary

Create a separately scoped implementation/release plan after feasibility and queue placement are established. Do not invent a release version or mark this integration complete to close v0.6.0. Search/grouping must consume the same canonical Offers data and exact-card destinations; no parallel store, search engine or issuer action policy is introduced.
