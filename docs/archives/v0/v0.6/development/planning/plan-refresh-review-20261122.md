# Offers Plan Refresh Review

**Date**: 2026-11-22
**Document**: ../../plans/v0.6.0-merchant-offers.md
**Scope**: The approved separate Offers tab and local read-only foundation, preserving issuer admission and the full automatic-adding goal.

## Findings

| Severity | Lenses | Location | Finding | Confidence | Resolution |
|---|---|---|---|---|---|
| P1 | Coherence, feasibility, scope, security, adversarial | Phase 3 and Phase 4 prerequisites | Inserting the foundation shifted the original phases, but discovery still depended on Phase 1 and activation on Phase 2. Those references could bypass source or lifecycle evidence. | 100 | Require Phase 2 T001-T003 before discovery and Phase 3 T004-T006 before activation, retaining issuer admission and the independent Amex authorization gate. |

Deduplication used the plan path, phase-prerequisite section bucket and normalized dependency finding. Five independent lenses agreed, so their duplicate reports were promoted to the highest reported severity, P1. The late confidence gate retained the finding at anchor 100. No findings were suppressed. Coherence and security independently rechecked the corrected draft and returned empty finding arrays.

## Coverage

| Lens | Result | Reviewed area |
|---|---|---|
| Coherence | One dependency finding, resolved on recheck | Goal, numbering, prerequisites and completion claims |
| Feasibility | Same dependency finding | Existing card/account projections, nullable classification, navigation and meaningful emulator tests |
| Product | No findings | Owner intent, scaffold limits and retained full-delivery obligations |
| Scope guardian | Same dependency finding | Local-only cut-line, admission and activation sequence |
| Design | No findings | UI/state boundaries, exact-card identity and evolution into adapters |
| Security | Same dependency finding, resolved on recheck | Issuer authorization, source admission and mutation boundary |
| Adversarial | Same dependency finding | Malformed data, partial reads, identity ambiguity and gate bypass |

All four always-on lenses and all three applicable design/security/adversarial lenses ran independently, read-only, over the same draft. No lens was skipped and no plan section was excluded. Reviewers performed no issuer access, private-fixture or signing-file reads, device actions or edits. Only the author applied the prerequisite correction after all seven reports.

## Reuse Evidence

Use existing opaque CardKey identity and account/card observation. RoomCardRepository already projects effective nullable classification; Offers must keep unknown classification explicit instead of copying Benefits' Personal fallback. Reuse catalog naming/artwork and BenefitsHeader where appropriate. MileStoneApp owns root/child route membership and PageMotion. PageSwipes has an explicit typed forward-route whitelist that must include Offers children. A real app navigation test must cover tab and Back/forward restoration; an isolated screen test alone is insufficient.

## Verdict

READY for the bounded read-only foundation, with zero unresolved P0/P1 findings. Issuer-authorized Amex integration, source evidence, persistence, live actions and complete v0.6 delivery remain open. The existing owner approval covers the technical sequencing correction; no new consequential choice was introduced.
