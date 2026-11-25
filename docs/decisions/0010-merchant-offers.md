# ADR-0010: Merchant Offers and Exact-Card Enrollment

- **Status**: Accepted policy/native guard and qualified discovery contract; live activation adapter remains disabled
- **Date**: 2026-11-22
- **Author**: Benjamin Dourthe
- **Origin**: v0.6.0 T002
- **Related**: [plan](../releases/v0/v0.6/plans/v0.6.0-merchant-offers.md), [source evidence](../releases/v0/v0.6/development/v0.6.0-offer-capture-record.md), [ADR-0009](0009-chase-benefits.md)

## Owner Scope | 2026-11-23

The owner chose Chase first, then Amex. v0.6.0 delivers Chase offers in the dedicated Offers tab, with all-card stored search and By card, By merchant and By category views. Amex offer integration remains a separate explicit follow-up; its permission requirement is not a Chase release prerequisite. Exact-card, per-eligible-card default-on adding and all existing native mutation boundaries remain unchanged. Search/grouping operate on canonical stored data only and never trigger issuer reads or enrollment. Verified categories or Unclassified preserve uncertain data. Existing Amex Benefits remain in the v0.7 cross-card Welcome bonus/Credits/Spend tracker views.

## Context

The owner requires automatic adding ON by default, including existing eligible cards on upgrade. The same merchant or campaign may be independently eligible on more than one card. Current Chase evidence establishes offer-specific identity and current-collection completeness with per-read checks. Runtime all-card traversal and target eligibility/confirmation still require implementation; issuer authorization for live Amex interaction remains separate. The read-only foundation is implemented; this decision does not turn it into an enrollment adapter.

## Accepted Policy

Add each verified eligible offer independently on every eligible exact card. Deduplicate only the same offer on the same verified card across overlapping connections. Matching text, merchants, amounts or campaign identifiers never suppress another eligible card. An explicit issuer account-level restriction can prevent an action; keep the affected targets visibly pending instead of selecting a preferred card or bypassing that restriction.

Provide a visible global pause and sticky per-card off control. Pause prevents future attempts; it does not promise to undo an issuer enrollment. Stop controls must be checked immediately before dispatch, not only when scheduling. A removed card or disconnected profile invalidates queued work.

Only ordinary merchant cashback/points offers are in scope. Purchases, payments, paid services and unrelated benefit enrollment are excluded. Capture and test builds reject real mutation at both the adapter and native execution boundary. Live Amex interaction remains blocked until an issuer-authorized path is established.

## Command Contract

OfferCommand implements a closed version-1 schema for four fixed operations: read_list, read_details, add_offer and confirm_offer. Every object contains version, action, requestId, connection, program, card, generation and nonce; all except read_list also require offer. Unknown and duplicate keys, missing fields, incorrect JSON types, trailing documents and inputs over 2,048 characters are rejected. Android JsonReader and JsonWriter provide strict parsing and safe serialization. Request and offer handles use r_ or o_ followed by 32 lowercase hexadecimal characters; the nonce is 32 lowercase hexadecimal characters. Connection handles use the existing native Connection bounds; program identifiers are at most 48 ASCII characters, exact-card handles use the existing opaque c_ plus 16 hexadecimal format, and generation is a positive signed 64-bit integer. Legacy display endings are rejected as command card identity. These local handle formats are independent of captured issuer identifiers.

OfferCommandGuard validates native callback origin/main-frame metadata, native current connection/card/request/generation/nonce and offer binding. Native source admission, verified binding, freshness and pending-request defaults deny access. Enrollment additionally requires production mode, enrollment admission, current global/card enablement, explicit eligibility, not-added state and cleared restrictions. Detail reads require an explicitly verified non-enrolling route. Capture/test modes deny enrollment. Context flags cannot be supplied through the wire schema. The future executor must create contexts from trusted state, consume requests once and repeat these checks immediately before dispatch; the standalone guard neither creates that registry nor dispatches an action.

The wire format contains no executable expression, script, CSS selector, navigation URL, arbitrary action or raw issuer identifier. Reject unknown operations, extra fields, duplicate fields, wrong types, missing values, oversized input and invalid handle membership before dispatch. Adapter code and selectors are fixed implementation assets, not strings supplied by offer text, terms, identifiers or links. Use structured serialization rather than interpolating data into script.

Native code owns the trusted context. Verify the current main frame, an admitted HTTPS origin, active connection/profile, exact card, source generation and unpredictable nonce for every command and result. Frame and origin information must come from the WebView's trusted callback, not from fields a page asserts. Navigation, profile/card switching or reconnect increments the generation and invalidates old work. No action may be authorized by a page merely echoing an offer or nonce.

Mutation additionally requires current issuer admission, fresh eligibility and applicable campaign restrictions, production mode, unpaused global/card policy, and an unambiguous exact-card offer binding. If any condition is missing, retain a pending reason. A command acknowledgement, click, toast or missing list row does not establish successful enrollment. Only an issuer-state read bound to the same current card and offer can confirm it.

## Chase Action Classification

The owner reports that both the plus control and the tile body of an unadded Chase offer enroll it. Classify both as RequestAddOffer, regardless of a control's presentation or a navigation-like label. A command named ReadOfferDetail may not click either target. Detail reads are limited to data already present or a source-verified non-enrolling path. Capture/test automation must never use an unadded tile click to discover its terms or test navigation. Missing eligibility/terms remain unknown and block enrollment rather than being obtained through a premature enrollment action.

Required contract tests must include a tile-body click as a mutation, capture/test refusal for both tile and plus activation, and ordinary list reads that issue neither action. After an authorized production attempt, a new issuer-state read must confirm the exact card and offer. The owner's cross-card observation does not remove per-card eligibility, identity or issuer restriction checks.

Discovery must combine the verified main grid and carousel within the exact card, deduplicating only matching opaque issuer offer IDs on that card. Comparison of 18 saved Chase captures found both repeated carousel offers and two carousel-only offers in several older lists; grid-only discovery would omit candidates. Prefer the grid target when both sections contain the same offer; a carousel-only target needs its own verified, unambiguous action binding. Never use document-global getElementById or interpolate an issuer identifier into a selector/script. Missing or conflicting matches stay pending. Cross-document ID matches do not establish card binding or completeness, and must never deduplicate across cards. Source generation and confirmation checks remain mandatory.

Filtered original SVG geometry verified that commerce-tile-icon renders a checked circle and commerce-tile-button renders a plus circle in the current saved list. The grid contains 151 checkmarks and seven plus glyphs; its two carousel offers repeat checked grid offers. These are snapshot observations, not a production eligibility or completeness guarantee. Unknown future glyphs remain unknown, and the hook name alone grants no action authority.

## Native Request Admission

OfferCommandGate reads current native context for each claim and atomically consumes an accepted request once. Parallel repeated requests yield one accepted claim; later attempts are rejected. Rejected policy/frame/binding checks do not consume the request. Budget exhaustion refuses further claims without evicting old requests, so replay protection is not silently lost. Capture/test enrollment, stale document state, inactive requests and pauses are checked before admission. This gate returns a typed claim only: dispatch, persistent action intent, issuer confirmation and process-loss reconciliation remain later adapter/ledger work. No action may be retried merely because the gate returned a claim before a failure.

## Recovery and Data

Persist intent before a permitted mutation. After network failure, timeout, cancellation or process restart, reconcile issuer state before considering another attempt. Do not blindly resend a request with an uncertain outcome. Confirmation on one card never confirms another independently eligible card. An ambiguous or restricted outcome stays pending.

Only a complete valid section may remove old offers. Partial, failed, malformed or budget-limited reads preserve earlier stored data and action history, with visible incompleteness. Ordinary viewing, grouping, searching and valuation enqueue no issuer mutation. Logs carry program/host, bounded counts and fixed outcomes only; command objects must not reveal their bindings in diagnostics.

## Verification and Open Proof

T002's policy decision and standalone native command contract are complete. The parser and standalone guard have executable synthetic cases for malformed and unknown commands/fields, duplicate keys, injection strings, unexpected frames/origins, forged bindings, cross-card and cross-connection handles, stale generations/nonces, inactive requests, capture/test mutation rejection, pause/off, explicit restrictions and uncertain state. OfferCommandGate additionally provides atomic in-memory request consumption and reads current native context before each claim; reports/offers-command-gate-final/verification.json retains the 14 passing cases and source hashes, rechecked against the unchanged files on 2026-11-23. A qualified executor, checks immediately before actual dispatch, persistent intent and uncertain-outcome recovery remain unimplemented. A successful claim is not an executed or confirmed issuer action. T001 must supply real source identity/completeness and issuer-admission evidence before action adapters can be admitted. Later phases own offer persistence, scheduling and production adapters; none is represented as delivered by this decision. Completing T002 does not complete Phase 2 or authorize its commit before T001 and T003 pass.


## Source Binding Namespaces

The owner-confirmed same-card comparison gives different Benefits control and Offers account identifiers. Direct equality or a shared hash namespace cannot establish a canonical-card link. ChaseOfferAccount uses the separate chase:offers-account HMAC namespace and resolves only a verified Offers-specific alias with the current connection and exact source hash to an existing opaque Chase CardKey. The default alias state is unverified; missing, ambiguous or mismatched aliases remain unresolved. The owner chose B on 2026-11-23: verified automatic links with a one-time explicit confirmation for uncertain correspondence. The persistent alias repository and confirmation screen are implemented and locally tested. A source observation remains pending until an existing reachable card is explicitly selected and confirmed; names and endings remain display context only. Confirmation is atomic, rejects stale generations and prevents two accounts from claiming the same card within one sign-in. This does not admit issuer actions or complete live discovery.
