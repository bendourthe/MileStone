# ADR-0010: Merchant Offers and Exact-Card Enrollment

- **Status**: Accepted policy, qualified discovery and guarded foreground enrollment; final live app acceptance remains open
- **Date**: 2026-11-22
- **Author**: Benjamin Dourthe
- **Origin**: v0.6.0 T002
- **Related**: [plan](../archives/v0/v0.6/plans/v0.6.0-merchant-offers.md), [source evidence](../archives/v0/v0.6/development/v0.6.0-offer-capture-record.md), [ADR-0009](0009-chase-benefits.md)

## Owner Scope | 2026-11-23

The owner chose Chase first, then Amex. v0.6.0 delivers Chase offers in the dedicated Offers tab, with all-card stored search and By card, By merchant and By category views. Amex offer integration remains a separate explicit follow-up; its permission requirement is not a Chase release prerequisite. Exact-card, per-eligible-card default-on adding and all existing native mutation boundaries remain unchanged. Search/grouping operate on canonical stored data only and never trigger issuer reads or enrollment. Verified categories or Unclassified preserve uncertain data. Existing Amex Benefits remain in the v0.7 cross-card Welcome bonus/Credits/Spend tracker views.

## Context

The owner requires automatic adding ON by default, including existing eligible cards on upgrade. The same merchant or campaign may be independently eligible on more than one card. Current Chase evidence establishes offer-specific identity and current-collection completeness with per-read checks. Runtime all-card traversal and the guarded Chase foreground enrollment adapter are implemented. Final live app acceptance remains open; issuer authorization for live Amex interaction remains separate.

## Accepted Policy

Add each verified eligible offer independently on every eligible exact card. Deduplicate only the same offer on the same verified card across overlapping connections. Matching text, merchants, amounts or campaign identifiers never suppress another eligible card. An explicit issuer account-level restriction can prevent an action; keep the affected targets visibly pending instead of selecting a preferred card or bypassing that restriction.

Provide a visible global pause and sticky per-card off control. Pause prevents future attempts; it does not promise to undo an issuer enrollment. Stop controls must be checked immediately before dispatch, not only when scheduling. A removed card or disconnected profile invalidates queued work.

Only ordinary merchant cashback/points offers are in scope. Purchases, payments, paid services and unrelated benefit enrollment are excluded. Capture and test builds reject real mutation at both the adapter and native execution boundary. Live Amex interaction remains blocked until an issuer-authorized path is established.

## Command Contract

OfferCommand implements a closed version-1 schema for four fixed operations: read_list, read_details, add_offer and confirm_offer. Every object contains version, action, requestId, connection, program, card, generation and nonce; all except read_list also require offer. Unknown and duplicate keys, missing fields, incorrect JSON types, trailing documents and inputs over 2,048 characters are rejected. Android JsonReader and JsonWriter provide strict parsing and safe serialization. Request and offer handles use r_ or o_ followed by 32 lowercase hexadecimal characters; the nonce is 32 lowercase hexadecimal characters. Connection handles use the existing native Connection bounds; program identifiers are at most 48 ASCII characters, exact-card handles use the existing opaque c_ plus 16 hexadecimal format, and generation is a positive signed 64-bit integer. Legacy display endings are rejected as command card identity. These local handle formats are independent of captured issuer identifiers.

OfferCommandGuard validates native callback origin/main-frame metadata, native current connection/card/request/generation/nonce and offer binding. Native source admission, verified binding, freshness and pending-request defaults deny access. Enrollment additionally requires production mode, enrollment admission, current global/card enablement, explicit eligibility, not-added state and cleared restrictions. Detail reads require an explicitly verified non-enrolling route. Capture/test modes deny enrollment. Context flags cannot be supplied through the wire schema. The foreground executor creates contexts from trusted state, consumes requests once and repeats these checks immediately before dispatch. The standalone guard remains a separate admission component and never dispatches an action itself.

The wire format contains no executable expression, script, CSS selector, navigation URL, arbitrary action or raw issuer identifier. Reject unknown operations, extra fields, duplicate fields, wrong types, missing values, oversized input and invalid handle membership before dispatch. Adapter code and selectors are fixed implementation assets, not strings supplied by offer text, terms, identifiers or links. Use structured serialization rather than interpolating data into script.

Native code owns the trusted context. Verify the current main frame, an admitted HTTPS origin, active connection/profile, exact card, source generation and unpredictable nonce for every command and result. Frame and origin information must come from the WebView's trusted callback, not from fields a page asserts. Navigation, profile/card switching or reconnect increments the generation and invalidates old work. No action may be authorized by a page merely echoing an offer or nonce.

Mutation additionally requires current issuer admission, fresh eligibility and applicable campaign restrictions, production mode, unpaused global/card policy, and an unambiguous exact-card offer binding. If any condition is missing, retain a pending reason. A command acknowledgement, click, toast or missing list row does not establish successful enrollment. Only an issuer-state read bound to the same current card and offer can confirm it.

## Chase Action Classification

The owner reports that both the plus control and the tile body of an unadded Chase offer enroll it. Classify both as RequestAddOffer, regardless of a control's presentation or a navigation-like label. A command named ReadOfferDetail may not click either target. Detail reads are limited to data already present or a source-verified non-enrolling path. Capture/test automation must never use an unadded tile click to discover its terms or test navigation. Missing eligibility/terms remain unknown and block enrollment rather than being obtained through a premature enrollment action.

Required contract tests must include a tile-body click as a mutation, capture/test refusal for both tile and plus activation, and ordinary list reads that issue neither action. After an authorized production attempt, a new issuer-state read must confirm the exact card and offer. The owner's cross-card observation does not remove per-card eligibility, identity or issuer restriction checks.

Discovery must combine the verified main grid and carousel within the exact card, deduplicating only matching opaque issuer offer IDs on that card. Comparison of 18 saved Chase captures found both repeated carousel offers and two carousel-only offers in several older lists; grid-only discovery would omit candidates. Prefer the grid target when both sections contain the same offer; a carousel-only target needs its own verified, unambiguous action binding. Never use document-global getElementById or interpolate an issuer identifier into a selector/script. Missing or conflicting matches stay pending. Cross-document ID matches do not establish card binding or completeness, and must never deduplicate across cards. Source generation and confirmation checks remain mandatory.

Filtered original SVG geometry verified that commerce-tile-icon renders a checked circle and commerce-tile-button renders a plus circle in the current saved list. The grid contains 151 checkmarks and seven plus glyphs; its two carousel offers repeat checked grid offers. These are snapshot observations, not a production eligibility or completeness guarantee. Unknown future glyphs remain unknown, and the hook name alone grants no action authority.

## Native Request Admission

OfferCommandGate reads current native context for each claim and atomically consumes an accepted request once. Parallel repeated requests yield one accepted claim; later attempts are rejected. Rejected policy/frame/binding checks do not consume the request. Budget exhaustion refuses further claims without evicting old requests, so replay protection is not silently lost. Capture/test enrollment, stale document state, inactive requests and pauses are checked before admission. This gate returns a typed claim only. The implemented foreground adapter and durable action ledger own dispatch, persistent intent, exact-card issuer confirmation and process-loss reconciliation. No action may be retried merely because the gate returned a claim before a failure.

## Recovery and Data

Persist intent before a permitted mutation. After network failure, timeout, cancellation or process restart, reconcile issuer state before considering another attempt. Do not blindly resend a request with an uncertain outcome. Confirmation on one card never confirms another independently eligible card. An ambiguous or restricted outcome stays pending.

Only a complete valid section may remove old offers. Partial, failed, malformed or budget-limited reads preserve earlier stored data and action history, with visible incompleteness. Ordinary viewing, grouping, searching and valuation enqueue no issuer mutation. Logs carry program/host, bounded counts and fixed outcomes only; command objects must not reveal their bindings in diagnostics.

## Verification and Open Proof

T002's policy decision and standalone native command contract are complete. The parser and standalone guard have executable synthetic cases for malformed and unknown commands/fields, duplicate keys, injection strings, unexpected frames/origins, forged bindings, cross-card and cross-connection handles, stale generations/nonces, inactive requests, capture/test mutation rejection, pause/off, explicit restrictions and uncertain state. OfferCommandGate additionally provides atomic in-memory request consumption and reads current native context before each claim; reports/offers-command-gate-final/verification.json retains the 14 passing cases and source hashes, rechecked against the unchanged files on 2026-11-23. These T002 results describe the original standalone guard. Phase 4 subsequently implemented the foreground executor, checks immediately before dispatch, persistent intent and uncertain-outcome recovery in commit 49a0462. Its focused evidence contains 104 unique JVM cases and 32 native control, action-port and source cases, plus nine retained navigation cases. A successful claim still does not establish executed or confirmed enrollment. Final whole-plan validation and owner acceptance of the installed app remain open.


## Source Binding Namespaces

The owner-confirmed same-card comparison gives different Benefits control and Offers account identifiers. Direct equality or a shared hash namespace cannot establish a canonical-card link. ChaseOfferAccount uses the separate chase:offers-account HMAC namespace and resolves only a verified Offers-specific alias with the current connection and exact source hash to an existing opaque Chase CardKey. The default alias state is unverified; missing, ambiguous or mismatched aliases remain unresolved. The owner chose B on 2026-11-23: verified automatic links with a one-time explicit confirmation for uncertain correspondence. The persistent alias repository and confirmation screen are implemented and locally tested. A source observation remains pending until an existing reachable card is explicitly selected and confirmed; names and endings remain display context only. Confirmation is atomic, rejects stale generations and prevents two accounts from claiming the same card within one sign-in. A confirmed alias establishes identity only. The foreground adapter must separately verify fresh source state, eligibility, restrictions and current stop controls before any issuer action.


## Automatic Card Association

Owner amendment, 2026-11-25: repeated manual mapping of Chase Offers to the cards already present in Benefits is rejected as the normal workflow. The existing public CardProducts library owns canonical display names, issuer-name aliases and card artwork. Offers reuses the same stored CardKey and does not create or merge card records.

The Offers account identifier and Benefits selector identifier remain different namespaces. The automatic CATALOG association is based on a complete typed Offers inventory and an accepted complete Benefits inventory under the same connection, a known catalog product and matching observed card ending, and a unique match in both directions. It is a catalog-guided association, not a claim that the opaque issuer identifiers are equal. A name, ending, position or captured card count alone does not select a card. Unknown products, missing context, duplicate identities, stale observations, partial inventories and conflicts remain unresolved. Existing owner-confirmed links are preserved. A changed observed product or ending invalidates an old automatic association before a new read can use it.

A complete Benefits inventory starts a following Offers pass only after that inventory was accepted. This handles first-refresh ordering without asking the owner to rebuild the card mapping. Source freshness, eligibility, restriction, global/card-off and enrollment-confirmation checks remain required independently. New live issuer behavior is not qualified by this amendment or by synthetic fixtures.


## Issuer Detail Content

Implementation clarification, 2026-11-26: the exact pinned public Chase 8743 renderer displays rewardDescriptionText, marketingCopyText and termsAndConditionsText together in its detail/terms component. Each field is optional. The reader stores reward and marketing copy in description and the dedicated field in terms. The restriction check must inspect all available text from those fields, preserving the 8192-character description and 16384-character dedicated-terms bounds, normalization, unsafe-text rejection and unsupported-activation/cross-card checks. An absent dedicated field is not the same as absent issuer terms when ordinary terms are already in marketing details. Conversely, dedicated ordinary terms must not conceal a restriction in the description. Missing all detail content stays unverified. This clarification supplies no identity, source freshness, cardholder role, action admission or enrollment confirmation by itself.

The live source check found offers with no offerEndDate and an ISO offerEndTimestamp. Strict ISO date-time parsing may supply the issuer calendar expiry day only when the date-only field is absent. An explicit malformed date is not bypassed by a timestamp, unsupported/malformed timestamps stay unknown, and no current-date fallback is invented. Timestamp parsing alone supplies no eligibility or restriction permission. All original pre-dispatch and post-action confirmation checks remain required.


## Snapshot Consistency

The 2026-11-27 live read records offer-ID and account-list-completeness changes between manifest and row reads in the same issuer document. Rejecting those mismatches remains required. The action adapter now obtains a fresh snapshot of that same document/account and retries only IDS, ACCOUNT_COVERAGE or ACCOUNTS mismatches inside the existing poll/document budget. It requires qualified native freshness before reading the action row. A missing target, changed document, malformed response or decode failure stops the attempt; continuous changes expire without dispatch. The latest accepted snapshot supplies the guarded control projection. Exact card binding, source generation, expiry, terms, foreground, native reservation and independent issuer confirmation remain mandatory. No permission, issuer selector or application time limit is broadened.


## Detail Binding And Readability

Description, dedicated terms, explicit date and timestamp are bound to the exact action snapshot at both arm and dispatch. A description change invalidates the action even when dedicated terms are unchanged. Duplicate source copies must agree on these fields. Optional absent fields remain supported; oversized, wrong-type, inherited or accessor policy fields leave an unadded offer unverified without invoking getters. The native reader preserves the actual Add and check controls, rejects contradictory enrollment evidence, and retains trustworthy already-added records. An unreadable explicit date never falls back to a timestamp. These checks authorize no action by themselves; exact-card binding, fresh source evidence, the restriction policy, native reservation and independent issuer confirmation still apply.


## Native Document Completion

Each card navigation completes the intermediate blank document before loading its issuer target. The native completion URL is recorded only when it matches the WebView's current URL; the blank step requires a completion specifically for about:blank. A late earlier-page completion cannot satisfy that step. After native completion, same-document router updates remain supported. Exact-account requests, pinned renderer evidence, source generation, time bounds, policy and independent issuer confirmation remain mandatory. No application deadline is extended.

Chromium's AwContents implementation uses the visible URL, which can represent pending navigation. This supports the controlled provisional-URL fault model. The two native controls fail against the previous driver and pass after URL-bound completion; physical-phone causality for the missing renderer evidence remains open. See [Chromium AwContents](https://chromium.googlesource.com/chromium/src/+/main/android_webview/java/src/org/chromium/android_webview/AwContents.java#2993).


## Renderer Routing And Confirmation Budget

Native renderer-load fallback is tied to the current native document generation and the exact secure.chase.com HTTPS host, rather than the original full route string. Same-document route changes cannot by themselves discard matching pinned resource notifications. The existing exact-account request, resource allowlist, age and document checks still qualify the source; callback evidence alone never admits an action.

The independent confirmation view is acquired, configured and registered before starting its existing five-second issuer-read window. Native setup remains inside the automation runner's overall pass budget and lifecycle cancellation. This moves the read clock without changing its five-second value or the overall pass limit; confirmation wall time can include native setup. Cleanup still unregisters the view and stops loading on every exit. Both changes have failing native controls against the old implementation; corrected native and physical-source acceptance remain required.

## 2026-12-18: Chase Script Names Not Pinned

Chase renamed its offer-page script files in a site release. MileStone only trusted a Chase read when the two pinned names (`1135.0747fd42168d0b222214.js`, `8743.565ff64536591b578dcf.js`) loaded, so every offer on the owner's phone became Unknown: nothing was added, and the Offers list showed no Chase offers. The owner decided that MileStone reads Chase's own list, adds every offer that is not added, reads the list again and replaces its saved list with it.

The script-name check is removed: `ChaseRendererResources`, the `RENDERER` freshness state and the pinned names are gone. A Chase read is current when it comes from a new, uncached page that sent the offers request for the exact account within 30 seconds. Chase's `offerStatusName` then decides the state (`ACTIVATED` is added; `NEW` and `SERVED` are not added), and the tile's own Add or check control must not contradict it. Adding still rereads Chase in a fresh page to confirm each offer.

## 2026-12-18: Card-Count Wording Is Added On Every Card

After the script-name fix, MileStone added 45 of 47 Chase offers. The two left (one merchant on two cards) matched the v0.6 card-capacity rule: wording such as "one per customer", "limited to one card" or "choose your card" kept an offer pending so MileStone would not pick a card. The owner decided that such offers are added on every card that shows them, like any other offer; if Chase refuses a second card, that card stays not added. The card-capacity rule and its `CARD_CAPACITY` reason are removed. Offers that need more than a tap (a paid action, a separate enrollment or registration, consent wording, an activation fee) still stay pending.

When Chase has no dedicated terms field, its marketing copy carries the offer's terms, so the reader stores the marketing copy as terms and keeps the reward text as the description. Each card read now waits, within its 10-second poll limit, for Chase's offer list to report complete before reading rows; removing the script-name wait had made the first card read too early ("Offer list partially read").
