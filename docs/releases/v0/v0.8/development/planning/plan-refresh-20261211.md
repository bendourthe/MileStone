# Plan Refresh 2026-12-11

Plan: [v0.8.0 adoption-cardpointers](../../plans/v0.8.0-adoption-cardpointers.md)

The plan was written and reviewed on 2026-11-21, while v0.6.0 and v0.7.0 were unbuilt drafts. Both have since shipped, so the plan was re-validated against the integrated tree before publication. This record covers planning documents only; no implementation is approved.

## Base

- Develop: b03fcf85aaf47954c71ed12f4bbb7ff5b7cf1e5f.
- v0.6.0: tag at 35e72deba005baed9763e7da03c7ce77f23146ce, records in docs/archives/v0/v0.6/.
- v0.7.0: tag at 9139d0bd0df01cf0836af3136eb1410a2cb1a962, records in docs/archives/v0/v0.7/.
- Publication branch: publish/cardpointers-comparison-v0.8 (PR #27), with develop merged in; the only conflict, in docs/todos.md, kept both sides.

## Drift Found

| Area | Then (2026-11-21) | Now (2026-12-11) | Plan change |
|---|---|---|---|
| Queued predecessors | v0.6.0 and v0.7.0 queued, unmerged | Both shipped and archived | No queued predecessors; former predecessors listed with tag SHAs |
| Offer contract | Expected from v0.6 | `MerchantOffer` (domain/Offers.kt) has no structured value fields; value exists only as title, description and terms text | Phase 5.1 records the gap; owner decision 1 resolves it |
| Product matcher | Used for artwork | CardProducts.match drives retirement (data/db/RoomCardRepository.kt:72-85), Amex offer-source identity (sync/webview/AmexOffersSource.kt:97-102) and offer reconciliation | CardProducts frozen; library built beside it with a golden test |
| Search entry | One top Search icon | Search opens scoped by tab from four places (domain/GlobalSearch.kt:29, ui/MileStoneApp.kt:164-170) | Owner decision 2 |
| Read paths | docs/releases/v0/v0.6/ and v0.7/ | Moved to docs/archives/v0/ | Claims updated |
| Known gaps | v0.7 ledger | 37 inherited items now in docs/releases/v0/v0.8/known-gaps.md; DF-36 and DF-32 overlap this plan | Owner decision 3 |
| Model map | Fresh as of 2026-11-21 | Four cells moved to newer generations | Map refreshed; see below |

Checks that passed with no plan change: ADR number 0011 is free; every named source file and folder exists; the Room schema is additive (version 9, no destructive fallback); the 200 ms Search p95 gate is unchanged (SearchBenchmarkTest.java:79, scripts/search_benchmark.py:43); v0.6 added no manual-card concept; no v0.8 code exists yet.

## Review Findings

Two lenses ran on the refreshed draft, scoped to the drift. The full seven-lens panel of 2026-11-21 ([plan-review.md](plan-review.md)) remains the review of the unchanged sections.

| Severity | Lens | Finding | Disposition |
|---|---|---|---|
| P1 | Feasibility | Extending CardProducts would change match results that v0.6/v0.7 use for destructive retirement and offer identity | Applied: CardProducts frozen, legacy name-to-ID mapping, golden test (1.2, 2.1) |
| P1 | Feasibility | The purchase-workload p95 gate had no task, and its harness paths were unclaimed | Applied: new sub-task 6.3 and T018; tasks renumbered to T029; paths claimed |
| P2 | Feasibility | Purchase placement in the scoped Search was undefined | Owner decision 2, applied to 6.1 |
| P2 | Feasibility | Explicit template binding could disagree with the implicit product match | Applied: binding only when match() is null (6.2) |
| P2 | Feasibility | Refresh evidence file missing | Applied: this record |
| P3 | Feasibility | Fast profile does not exercise the catalog helper | Applied: explicit unittest run and coordinator delta (2.3) |
| P2 | Coherence | Stale v0.6 amendment wording (5.1, Overview, decisions) | Applied |
| P2 | Coherence | "Owner decisions (refresh)" referenced but absent | Applied: Owner decisions, 2026-12-11 |
| P2 | Coherence | 5.1 prompt still conditional on missing fields | Applied with owner decision 1 |
| P2 | Coherence | Phase 5 prerequisite and rationale treated v0.6 as unavailable | Applied |
| P2 | Coherence | Leftover model-map sentence named the wrong cells | Applied |
| P2 | Coherence | Map status said fresh while Cursor was unverified | Applied |
| P3 | Coherence | Empty predecessor table header | Applied |
| P3 | Coherence | Phase 7 checklist placement and T027 wording | Not changed: the plan template places Complexity Tracking before the last exit checklist; T027 wording predates the refresh |

## Owner Decisions

1. Offer values: derive them with a local read-only offer-terms reader (domain/OfferTermsReader.kt). Offers it cannot parse with confidence stay conditional and never count as confirmed value. Sign-in and offer-reading code are untouched.
2. Entry point: Purchase is its own screen, opened from a header action shown in every Search scope; Search tabs and routes are unchanged.
3. Known gaps: v0.8 closes DF-36 through the Phase 2 catalog workflow; DF-32 stays deferred.

## Model Map

Refreshed from official pages on 2026-12-11 ([model-map-20261211.json](model-map-20261211.json)): OpenAI frontier `gpt-6.3-astra`, OpenAI standard `gpt-6.1-terra`, Google strong `gemini-4-neon`, Google standard `gemini-4-hydrogen`. Anthropic and the remaining cells are unchanged. The Cursor page redirected to an unrelated host, so the Cursor column is carried from 2026-11-21 and marked unverified. `model-map.py validate` passed and `diff` reported no tier reclassification. Phase tiers and effort are unchanged (frontier, max).
