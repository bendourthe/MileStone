# Card Library Coverage - v0.8.0

Coverage of the bundled card library (`app/src/main/assets/card-products.json`), reported by region, institution, product and verification state. Contract: [ADR-0011](../../../../decisions/0011-card-library-and-purchase-recommendations.md). The owner's own cards never define coverage.

## Coverage Contract

- **Unit of coverage**: one advertised card product of one institution in one country, frozen from that institution's own public pages on a recorded date.
- **Complete for an institution and region**: every product in the frozen source inventory has a library record with reviewed earning rules, or is listed below as blocked with its named source condition.
- **Verification states**:
  - `REVIEWED`: all advertised categories are sourced and reviewed.
  - `PARTIAL`: some categories are reviewed; the rest are unknown, not zero.
  - `UNKNOWN`: the record exists for recognition or artwork only and never produces a value.
- **Freshness**: a review older than 30 days, or a rule outside its effective dates, is reported stale and never treated as current.
- **Legacy records**: the 69 products recognized before v0.8 are mapped one to one through `legacy` links. Their artwork is not earning coverage.

## Initial Coverage Floor

The floor is a starting inventory, not an issuer allowlist or a market ceiling.

| Region | Institutions |
|---|---|
| US | American Express, Chase, Capital One, Citi, Bank of America, Wells Fargo, U.S. Bank, Discover |
| CA | RBC, TD, CIBC, Scotiabank, BMO, National Bank |

Other countries and providers are representable at once through data records or custom manual entries in their own currency.

## Coverage Report

Revision 3, published 2026-12-12, from the frozen inventories in [catalog/inventory-2026-12-12.json](catalog/inventory-2026-12-12.json). That file is the 2026-12-11 inventory with BMO replaced by its 2026-12-12 direct-fetch research. Command:

```
python scripts/card_catalog.py coverage app/src/main/assets/card-products.json docs/releases/v0/v0.8/development/catalog/inventory-2026-12-12.json
```

It ran with no reconciliation problem.

| Region | Institution | Inventory | Reviewed | Partial | Unknown | Not reward | Blocked |
|---|---|---|---|---|---|---|---|
| CA | ca.bmo | 22 | 12 | 6 | 0 | 3 | 1 |
| CA | ca.cibc | 27 | 18 | 4 | 0 | 5 | 0 |
| CA | ca.nbc | 11 | 3 | 3 | 1 | 4 | 0 |
| CA | ca.rbc | 25 | 17 | 3 | 0 | 5 | 0 |
| CA | ca.scotiabank | 23 | 7 | 11 | 0 | 5 | 0 |
| CA | ca.td | 13 | 9 | 2 | 0 | 2 | 0 |
| US | us.amex | 28 | 19 | 1 | 0 | 0 | 8 |
| US | us.bofa | 25 | 17 | 5 | 0 | 3 | 0 |
| US | us.capitalone | 35 | 24 | 7 | 0 | 2 | 2 |
| US | us.chase | 42 | 38 | 3 | 0 | 1 | 0 |
| US | us.citi | 23 | 9 | 8 | 0 | 4 | 2 |
| US | us.discover | 11 | 3 | 5 | 0 | 0 | 3 |
| US | us.usbank | 16 | 2 | 12 | 0 | 1 | 1 |
| US | us.wellsfargo | 8 | 7 | 0 | 0 | 1 | 0 |

**Totals.**

- The bundle holds 268 products: 256 in the inventories above (185 reviewed, 70 partial, 1 unknown), plus 12 legacy records no current inventory lists. Those legacy records are artwork and recognition only: Slate, IHG Traveler, IHG Premier Business, Amex Green, Blue Business Cash, three Delta business cards, Chase Freedom, Ink Plus, Ink Bold and Marriott Rewards Premier Plus.
- The inventories list 36 non-reward cards and 17 blocked entries.
- Partial products give the reason in their rule notes: rotating or chosen categories, unnamed category lists, a cap with no stated amount, or a missing rate after a cap.

**Revision history.**

| Revision | Date | Change |
|---|---|---|
| 1 | 2026-12-11 | The 69 legacy products, with rules unknown |
| 2 | 2026-12-11 | Thirteen floor institutions from issuer-page research |
| 3 | 2026-12-12 | BMO from its own pages, fetched directly with curl. 64 text corrections: 62 products, 1 program and 1 institution whose names or notes had been mis-decoded as Windows-1252 in the revision 2 import, for example "Bank of America" with a stray A-circumflex. Source: [catalog/candidate-2026-12-12.json](catalog/candidate-2026-12-12.json) |

## Unresolved Source Conditions

Each blocked entry below has a named condition; none is hidden as covered.

| Region | Institution | Product or source | Condition |
|---|---|---|---|
| US | us.amex | American Express Green Card | Product page renders its fee and rates in JavaScript only; the fetched page has no rate text |
| US | us.amex | Cash Magnet Card | Same JavaScript-only condition |
| US | us.amex | Amex EveryDay Credit Card | Same JavaScript-only condition |
| US | us.amex | Amex EveryDay Preferred Credit Card | Same JavaScript-only condition |
| US | us.amex | Delta SkyMiles Gold Business | Shared compare layout cannot be attributed card by card; no fee text |
| US | us.amex | Delta SkyMiles Platinum Business | Same shared-layout condition |
| US | us.amex | Delta SkyMiles Reserve Business | Same shared-layout condition |
| US | us.amex | Blue Business Cash Card | No product URL found; the Blue Business URL serves Blue Business Plus |
| US | us.capitalone | Discover it Cash Back | Listed on Capital One's compare page; product page is on discover.com (covered under us.discover) |
| US | us.capitalone | SavorOne Rewards | No dedicated product page found |
| US | us.citi | Citi Strata Premier Card | Page fetched as an empty shell (title only), twice |
| US | us.citi | Citi / AAdvantage Platinum Select | Same empty-shell condition |
| US | us.usbank | Skypass Visa Business | Partner domain (skypassvisa.com), outside the issuer-owned source policy |
| US | us.discover | Three "for Good Credit" variants | No product page; only a pre-approval form |
| CA | ca.nbc | National Bank World Mastercard (rules unknown) | Its earning rate changes with 12-month spending tiers that the page states only as tiers, so no single rate can be recorded; the product is listed with rules unknown and never produces a value |
| CA | ca.bmo | BMO Support Our Troops Mastercard | Linked from the menu but not on the all-cards list; its page states no earning rate or fee |

Next step for each condition:

- **JavaScript-only and empty-shell pages:** need a reviewed source that renders the terms, such as the issuer's terms PDF.

## Capability Table

Catalog coverage comes from the library. Balance, benefits and offers come only from an existing connector's adapters (`RewardRules.capabilities`), so a library record never makes a bank look connected.

| Institution | Catalog | Automatic balance | Benefits | Offers |
|---|---|---|---|---|
| American Express (US) | Library | Connector `amex` | Connector `amex` | Connector `amex` |
| Chase (US) | Library | Connector `chase` | Connector `chase` | Connector `chase` |
| Capital One, Citi (US) | Library | Not available (catalog program exists without card connector) | Not available | Not available |
| Bank of America, Wells Fargo, U.S. Bank, Discover (US) | Library | Not available | Not available | Not available |
| RBC, TD, CIBC, Scotiabank, National Bank (CA) | Library | Not available | Not available | Not available |
| BMO (CA) | Library | Not available | Not available | Not available |

The existing dashboard catalog lists Capital One and Citi programs. They are not wired as library connectors, because no card-level adapter exists for them.

## Provider Onboarding Queue

Enabling an automatic capability for a new provider is separate, authorized work with its own verified source contract. No adapter is enabled in v0.8. The queue records what each would need.

| Provider | Capability | Evidence required before enabling | Consent and scope |
|---|---|---|---|
| Capital One | Card inventory, balance | Signed-in capture of card list and rewards balance; stable selectors; host list from the v0.1 feasibility process | Owner sign-in on the phone only; read-only |
| Citi | Card inventory, balance | Same as Capital One | Same |
| Any library provider | Benefits | A benefits page contract like ADR-0008 or ADR-0009, verified per section | Read-only; section-scoped replacement |
| Any library provider | Offers | An offers source contract like ADR-0010, including exact-card identity and enrollment policy | Enrollment needs its own owner decision |

## Maintenance Workflow

The workflow uses `scripts/card_catalog.py`, standard library only, on reviewed public sources:

1. **Research** each institution from its own pages into a dated research file (`catalog/research-<date>/`). Rates come only from fetched issuer pages, never from search snippets or memory.
2. **Turn research into a candidate and an inventory** with `from-research`. A renamed product names its earlier name in `legacy_name`, and shared hotel and airline programs map through `SHARED_PROGRAMS`.
3. **Apply the candidate** with `merge --date`. It writes the next revision only when the result is valid; otherwise it writes a `.rejected.json` quarantine file and leaves the catalog unchanged.
4. **Check the result** with `validate` and `coverage`, and update this file.
5. **Look for source changes** with `fetch catalog/sources.json --snapshot <new> --previous <last>`. A changed or failed source is listed in `reviewNeeded` for a person to review; nothing is edited automatically.

Corrections and missing cards from users go through the same `merge` path as `corrections` entries, each with a reason and an https source. A person who needs a card now adds it as a custom manual card (Phase 3). That entry stays on the phone and is labeled user supplied.

## Research Normalizations

Edits made to the research files before import, each traceable in the stored files:

- **Discover:** one product URL was `http://www.discover.com/...`, and it now uses `https://` on the same host. The import refuses non-https sources.
- **CIBC:** the U.S. Dollar Aventura Gold card is marked `"currency": "USD"`. Its fee and spending are in U.S. dollars.
- **Chase renames** carry `legacy_name`:
  - Air Canada Aeroplan Card was the Aeroplan Credit Card.
  - Amazon Visa was the Amazon Rewards Visa Signature.
  - United Club Card was the United Club Infinite Card.
- **Names:** the import removes trademark marks and replacement characters.
