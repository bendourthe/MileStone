# Card Library Coverage - v0.8.0

Coverage of the bundled card library (`app/src/main/assets/card-products.json`), reported by region, institution, product and verification state. Contract: [ADR-0011](../../../../decisions/0011-card-library-and-purchase-recommendations.md). The owner's own cards never define coverage.

## Coverage Contract

- **Unit of coverage**: one advertised card product of one institution in one country, frozen from that institution's own public pages on a recorded date.
- **Complete for an institution and region**: every product in the frozen source inventory has a library record with reviewed earning rules, or is listed below as blocked with its named source condition.
- **Verification states**: `REVIEWED` (all advertised categories sourced and reviewed), `PARTIAL` (some categories reviewed; the rest unknown, not zero), `UNKNOWN` (record exists for recognition or artwork only; never produces a value).
- **Freshness**: a review older than 30 days, or a rule outside its effective dates, is reported stale and never treated as current.
- **Legacy records**: the 69 products recognized before v0.8 are mapped one to one through `legacy` links. Their artwork is not earning coverage, so they start as `UNKNOWN` until reviewed.

## Initial Coverage Floor

The floor is a starting inventory, not an issuer allowlist or a market ceiling.

| Region | Institutions |
|---|---|
| US | American Express, Chase, Capital One, Citi, Bank of America, Wells Fargo, U.S. Bank, Discover |
| CA | RBC, TD, CIBC, Scotiabank, BMO, National Bank |

Other countries and providers are representable at once through data records or custom manual entries in their own currency.

## Capability Table

Catalog coverage comes from the library. Balance, benefits and offers come only from an existing connector's adapters (`RewardRules.capabilities`), so a library record never makes a bank look connected.

| Institution | Catalog | Automatic balance | Benefits | Offers |
|---|---|---|---|---|
| American Express (US) | Library | Connector `amex` | Connector `amex` | Connector `amex` |
| Chase (US) | Library | Connector `chase` | Connector `chase` | Connector `chase` |
| Every other institution | Library (from Phase 2) | Not available | Not available | Not available |

## Coverage Report

Phase 1 state (revision 1, published 2026-12-11):

| Region | Institution | Products | Reviewed | Partial | Unknown | Blocked |
|---|---|---|---|---|---|---|
| US | American Express | 24 | 0 | 0 | 24 | 0 |
| US | Chase | 45 | 0 | 0 | 45 | 0 |

Phase 2 replaces this table with the frozen source inventory for every institution in the floor.

## Unresolved Source Conditions

None recorded yet; Phase 2 records each blocked product here with its institution, region, source URL, date and condition.
