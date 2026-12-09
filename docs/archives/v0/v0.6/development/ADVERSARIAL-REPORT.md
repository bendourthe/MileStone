# v0.6.0 Adversarial Report

**Date**: 2026-11-25.
**Scope**: The approved Chase-first merchant-offer implementation, its stored-data UI, native enrollment boundaries, capture support and validation evidence. Amex offer activation is separate approved follow-up work.
**Verdict**: CONDITIONAL PASS for the bounded exercised cases. The demonstrated policy findings are resolved in code and affected JVM/native tests. Complete final qualification and delivery remain open.

## Attack Surface

| Entry | Input and boundary | Evidence and limits |
|---|---|---|
| E1 Offline inspector | Untrusted HTML through stdin; saved-file loader | Seven actual hostile CLI probes cover malicious text/javascript links, invalid UTF-8, depth 513, 100001 nodes, input beyond MAX_BYTES, duplicate attributes and nested tiles. Expected bounded counts or fixed errors occur without canary leakage. The saved-path error route is source-reviewed, not a newly executed private-file test. |
| E2 Native commands | JSON and actual WebView frame metadata | Closed bounded schema, native card/connection/request/generation/nonce comparisons and synchronized replay protection are source-reviewed against retained command/control proof. No page-supplied field grants native authority. |
| E3 Issuer observation | URL, React metadata, DOM targets and document witness | Retained control/source cases exercise conflicting fields, duplicate or changed controls, wrong routes/accounts, recreated documents and incomplete data. Source uncertainty prevents action or preserves partial data. No live issuer page was attacked. |
| E4 Restriction policy | Merchant terms after native source checks | Confirmed quantity-language misses are detailed below. Compiled red/green controls, 12 JVM cases and 12 native action-port cases close the demonstrated inputs. Future language is not exhaustively recognized or refuted. |
| E5 Stored reads and aliases | Source/generation/version data and requested card-key sets | Transaction checks and source-specific presence preserve prior rows/history. Retained Room cases cover exact separator/non-BMP identities, equal-count updates, 128-card query budgets and 1200 requested keys without truncation. |
| E6 Lifecycle and recovery | Pause/off, foreground loss, cancellation and uncertain responses | Current native port cases exercise actual lifecycle stop, view cleanup, separate uncached confirmation, wrong-account/renderer rejection and reconciliation without blind resend. These use intercepted synthetic issuer traffic. |
| E7 Search and navigation | Literal text, queries and exact destinations | Retained navigation proof exercises literal content, rapid query changes, exact card/offer/version destinations and stable row/offset restoration across grouping, details and Back. Compose text does not execute supplied terms or URLs. |
| E8 Build modes | Capture, benchmark and production admission | Explicit factory, native-port and command checks deny mutation outside the admitted foreground path. Native mode cases observe no mutation-view loans or issuer actions. |
| E9 Coverage trust | Execution data and original class bytes | The real installed JaCoCo engine reports a deliberately mismatched isolated fixture; the production checker rejects its complete warning output. Original class and unit execution data remain unchanged. This control supplies no coverage percentage. |

## Demonstrated Findings

### P1 Card-Capacity Language

The original compiled policy returned Ordinary for `Offer limited to a pair of eligible cards.` and `Only a pair of cards may receive this offer.`. Ordinary and numeric-limit control inputs matched expectations. The actual source-launcher assertion fails with two mismatches in `reports/phase5-adversarial-policy-control/observed.txt`. This is a reachable synthetic policy-input failure, not an observed live Chase clause.

A follow-up confirms the same issue for `Offer valid for a few eligible cards.` and `Offer available on a few eligible cards.` in `reports/phase5-adversarial-policy-followup/observed-red.txt`. These terms could admit every eligible card despite an explicit or ambiguous card limit. The application must not choose a preferred subset itself.

The correction folds wrapped whitespace and applies conservative bounded card-capacity/group grammar without enumerating every quantity word. Purchase/payment conditions, gift-card references and monetary amounts are excluded from card-count spans. Longer ambiguous capacity clauses remain unverified. This is a bounded grammar, not universal understanding of future issuer language.

All six compiled controls now match in `reports/phase5-cycle3-policy/compiled-policy-green.txt`. All 12 policy JVM cases pass with zero failures/errors/skips, including three-card variation, unknown group nouns, wrapped and long clauses, and seven ordinary countercases. All 12 native action-port cases pass in `reports/phase5-cycle3-native-port/verification.json`. The new cases retain a restricted card as Pending with RESTRICTION_UNVERIFIED while an independent ordinary card is added and confirmed. Existing two-card ordinary enrollment, confirmation and recovery cases also pass. The independent Goal review closes the demonstrated findings in `reports/phase5-independent-goal-review/final-policy-followup.json`.

## Live Validation Boundaries

Live issuer role, current source completeness and arbitrary future terms remain unobserved by this adversarial pass. The safe acceptance boundary is the installed app using the owner's existing sign-in: ordinary verified offers may proceed independently; ambiguous restrictions must remain Pending and issue no add request. A vulnerable result would grant Ordinary admission and dispatch despite a limiting clause. Potential severity is P1 for violating the stated cross-card restriction; no purchase, payment or live issuer bypass was demonstrated. New captures or intentional enrollment of a restricted live offer are not requested.

## Remaining Qualification

The original failed test-selector attempt and policy red controls remain retained. Passing affected cases do not replace the complete platform suite, combined coverage threshold, optimized Search measurement, scanner approval, owner installation/acceptance, green integration or release checks. The current scanner exception remains unapplied pending genuine approval. No private captured body, credential, code, cookie or signing configuration was read for this pass. No production code was changed by the independent breaker.
