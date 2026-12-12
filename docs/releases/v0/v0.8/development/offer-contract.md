# Offer Contract for Purchase Recommendations - v0.8.0

Plan task T013. This file records the canonical v0.6 offer contract the purchase calculator reads. It lists the fields that contract lacks and specifies the read-only terms reader that derives them from the offer text, as the owner decided on 2026-12-11.

## Upstream Contract

- **Merged source**: v0.6.0 tag at `35e72deba005baed9763e7da03c7ce77f23146ce`, present on develop at the plan base `cc7e710`.
- **Model**: `domain/Offers.kt`, `MerchantOffer`, with these fields:
  - identity: `card: CardKey`, `id`;
  - display text: `merchant`, `title`, `description`, `terms`, `category`, `expiryLabel`;
  - state: `eligibility` (UNKNOWN, ELIGIBLE, INELIGIBLE), `enrollment` (UNKNOWN, NOT_ADDED, ADDED), `presence` (LISTED, NO_LONGER_LISTED, EXPIRED);
  - dates and freshness: `expiryEpochDay`, `sourceFresh`, `lastConfirmedAddedEpochMs`;
  - binding: `sourceVersion`, `campaignHash`.
- **Snapshot**: `OfferSnapshot(card, status, offers, observedEpochMs)`, where status is NOT_CHECKED, PARTIAL, COMPLETE or FAILED.
- **Read boundary**: `OffersRepository.observeOffers(card)` and the batch form `observeOffers(cards)`. Both are read-only. Observing never navigates or enrolls.
- **Actions**: enrollment and its ledger (`AmexOffersEnrollment`, `RoomOfferActionLedger`) are separate and are not referenced by this feature.

## Missing Semantics

The v0.6 model has no structured fields for any of the following:

- reward amount, percent or points;
- minimum spend and whether it applies per purchase or in total;
- verified qualifying-spend progress;
- maximum reward;
- remaining uses;
- channel restrictions.

The reward exists only as text.

| Needed by the calculator | Source in v0.8 |
|---|---|
| Fixed amount, percent, points, points per dollar | `OfferTermsReader` from title, description and terms |
| Minimum spend and threshold scope | Reader; a minimum without a stated scope is LOW confidence |
| Maximum reward | Reader ("up to $40", "up to 6,000 points") |
| Maximum uses | Reader ("up to 3 times", "one-time use", "limit 1") |
| Channel | Reader ("online only", "in-store only"); both together is LOW confidence |
| Remaining uses | Assumption A2 below; otherwise unknown |
| Prior qualifying progress | Not available from any source; always unknown |
| Exact-card identity | `MerchantOffer.card` and the card's own snapshot |
| Issuer confirmation time | `OfferSnapshot.observedEpochMs`, only when status is COMPLETE and `sourceFresh` is true |
| Expiry | `expiryEpochDay` (inclusive) and `presence == EXPIRED` |
| Expiry time zone | Not stored; the expiry day is treated as a calendar day in the device's zone |

## Reader Phrasings

`domain/OfferTermsReader.kt` recognizes these shapes. They are written generically, with no captured offer text. The synthetic fixtures are in `OfferTermsReaderTest`.

| Issuer style | Phrasing | Reading |
|---|---|---|
| Amex | "Spend $X or more, get $Y back" | Fixed $Y, minimum $X |
| Amex | "Spend $X or more, earn N ... points" | N points, minimum $X |
| Amex | "Get P% back on purchases ... up to a total of $C" | Percent P, maximum $C |
| Amex | "Earn +R ... points per eligible dollar ... up to N points" | R points per dollar, maximum N points |
| Chase | "P% cash back ... up to $C" | Percent P, maximum $C |
| Chase | "$Y cash back on a purchase of $X or more" | Fixed $Y, minimum $X, per purchase |
| Both | "single purchase", "a purchase of", "per transaction" | Per-purchase scope |
| Both | "one or more purchases", "in total", "cumulative" | Campaign (cumulative) scope |
| Both | "up to N times", "one-time use", "limit 1" | Maximum uses |
| Both | "online only", "in-store only" | Channel |

Confidence:

- **HIGH**: exactly one reward and one consistent value, a stated scope whenever a minimum exists, and no conflicting restrictions.
- **LOW**: two rewards, two values, an unstated scope, or conflicting channels.
- **UNPARSED**: no recognized reward, a percent above 100, or more than 32,768 characters.

The reader never throws.

## Projection Assumptions

- **A1. Exact card.** A card's offers come only from its own snapshot. Two cards with the same merchant text never share an offer, and manual cards have no issuer offers.
- **A2. Remaining uses.** Consider an offer that is ADDED and still LISTED on a COMPLETE, source-fresh read. When its text says one use, or says nothing about uses, at least one use remains: the issuer stops listing a single-use offer once it is used. When the text allows several uses, the remaining count is unknown and the offer stays conditional.
- **A3. Prior progress.** It is always unknown, so a cumulative offer whose threshold the current purchase alone does not reach is never confirmed.
- **A4. Merchant match.** Words must be equal, ignoring case, accents and punctuation. A merchant that is not named means no offer is considered.
- **A5. No longer listed.** An offer with presence NO_LONGER_LISTED is excluded, the same as expired, redeemed and ineligible offers.
- **A6. Freshness.** The calculator treats a confirmation older than 24 hours, or a missing one, as conditional (Phase 4).

## Enrollment Policy

The calculator and projection never call an enrollment or action path. The v0.6 owner policy of default-on adding for every independently eligible card is unchanged, and nothing here prefers or enrolls a card.
