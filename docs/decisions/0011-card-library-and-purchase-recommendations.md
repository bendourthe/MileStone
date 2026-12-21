# ADR-0011: Card Library and Purchase Recommendations

- **Status**: Accepted (2026-12-11)
- **Date**: 2026-12-11
- **Author**: Benjamin Dourthe
- **Template**: MADR
- **Origin**: v0.8.0 card library and purchase recommendations, T001
- **Related**: [ADR-0003](0003-sync-only-catalog-and-reconnect.md), [ADR-0009](0009-chase-benefits.md), [ADR-0010](0010-merchant-offers.md), [CardPointers comparison](../archives/v0/v0.8/comparisons/v0.8.0-comparison-cardpointers.md)
- **Supersedes**: -
- **Superseded by**: -

## Context and Problem Statement

MileStone knows 69 Amex and Chase card products only as recognition keywords and artwork (`domain/CardProducts.kt`). The owner wants to know which owned card returns the most value for a purchase. They also want to add a card from any provider without waiting for a sign-in connector. Answering that needs public earning rules for many providers, and it must not change what the app does with sign-ins, issuer pages or the Search corpus.

`CardProducts.match()` already decides several things:

- Card retirement: `RoomCardRepository.productChanged`.
- Amex offer-source identity: `AmexOffersSource` and `AmexOffersPageReader`.
- Offer reconciliation: `OfferCardReconciliation`.
- Notification titles and offline artwork.

Changing its answers would silently move a saved card or its offers.

## Decision Drivers

- Grow to many institutions and regions through data, without a new issuer enum, schema change or calculator branch per provider.
- Keep catalog, balance, benefits and offers as four separate capabilities per provider.
- Never let library data add a host, a selector, an action or a dashboard program.
- Keep every existing recognition and artwork answer unchanged.
- Show unknown, partial and stale facts as such, never as a guaranteed value.

## Considered Options

| Option | Benefits | Costs and limitations |
|---|---|---|
| Extend `CardProducts` with rules | One list to maintain. | Mixes recognition with earning facts; every rule edit risks changing `match()` answers that drive retirement and offers. |
| Import a third-party card database | Large coverage at once. | No database export is exposed by the inspected product; data rights, sourcing and freshness are unknown; adds a dependency the plan forbids. |
| Separate bundled library with stable ids and a legacy link (chosen) | Rules grow independently; `match()` stays frozen; new providers are data. | Two lists to keep consistent, checked by a validator rule and a golden test. |

## Decision

### Identities

Four kinds of record, each with its own stable string id:

- **Institution** (`us.amex`, `ca.maple`): one provider in one country (ISO 3166 alpha-2). It records the legal issuer when that differs from the brand, an optional `brandOf` link, and aliases. `connectorProgramId` names the existing dashboard program whose adapters decide automatic capabilities; it is null for a provider with no connector.
- **Reward program** (`amex.membership-rewards`): the units a card earns, as points, miles or cash (cash carries an ISO 4217 currency). A program can exist without a co-brand card, and many products can earn one program.
- **Card product** (`us.amex.platinum-card`): a public template. It carries country, spending currency, segment, status (current or legacy), reward program, annual fee, rule coverage, earning rules, dated sources, review date and an optional legacy link.
- **Owned instance**: a card the person holds. A connected card keeps its existing `CardKey`. A manual card (Phase 3) gets its own local id that cannot collide with a `CardKey`. Neither is stored in the library.

Ids are lowercase words joined by `.` or `-`. They never change once published; a withdrawn product becomes `LEGACY` rather than being renamed.

### Earning rules

A rule names a category from the library's own category list, a total rate per major currency unit (the base point is included, so rules never double count), an optional cap with its period and the rate after the cap, a purchase channel, whether activation is required (null when the source does not say), exclusions and effective dates. The base rule uses the category `base`.

Rule coverage is `REVIEWED`, `PARTIAL` or `UNKNOWN`:

- `UNKNOWN` products carry no rules and never produce a value.
- `PARTIAL` products have some reviewed categories, and the rest are unknown, not zero.

### Freshness

A rule is current only inside its effective dates and for at most 30 days after its product's last review, counted inclusively. A missing review, a review dated in the future or unknown coverage makes the rule unreviewed. These are product heuristics from the plan's freshness contract, not issuer guarantees.

### Capabilities

`RewardRules.capabilities` reports catalog, balance, benefits and offers separately:

- **Catalog** is available once the library holds a product for the institution.
- **Balance, benefits and offers** come only from the connector program's existing adapters: an automatic sync spec, a benefits spec, and an offers reader wired in `AppContainer`.
- **No connector:** these three are not available.
- **Connector program missing from the catalog:** they are unknown.

Library data never turns any of them on.

### Storage and loading

The library ships as `app/src/main/assets/card-products.json` (schema 1) and is read by `data/catalog/CardLibraryLoader`:

- **Unknown fields are rejected.** A record therefore cannot carry a host, a selector or an action.
- **Decimals are bounded strings.** At most 32 characters, 18 significant digits and 6 fractional digits, with no sign or exponent. The length check runs before anything is parsed.
- **Catalogs above 8 MiB are rejected.**
- **Every problem is reported.** `CardLibraryValidator` checks ids, references, rate and cap bounds, currencies, https sources without credentials, and review requirements, and lists every fault it finds.

`CardLibraryStore` replaces the library whole and only with a newer revision. A rejected or older catalog leaves the previous valid one in place. There is no remote catalog service: updates ship as reviewed app data releases.

### Legacy recognition

`CardProducts.kt` is frozen. Each of its 69 products maps to exactly one library product through `legacy`, which the validator checks. Library data never feeds `match()`. `LegacyRecognitionGoldenTest` pins 720 recorded `match()` answers from the v0.7.0 recognizer. Every caller listed in Context reads those answers, so the golden test covers all of them.

## Consequences

- New providers, regions and products are data additions reviewed against dated sources (Phase 2 owns the maintenance workflow).
- A connected card reaches its library template only through the legacy mapping; an explicit user binding is allowed only where `match()` returns null (Phase 6).
- Manual card entry never becomes manual balance entry and never creates a connection.
- Two lists must stay consistent; the validator and the golden test fail when they drift.

## Verification

- `CardLibraryLoaderTest`, `RewardRulesTest`, `LegacyRecognitionGoldenTest` and the unchanged `CardProductsTest` (JVM).
- `CardLibraryDeviceTest` on an emulator: the installed app reads its bundled library, accepts a synthetic catalog from four regions and a later revision adding an unseen provider, and keeps that revision when a malformed one arrives.
