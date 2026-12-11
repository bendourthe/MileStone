# Chase Policy Hold Reasons

## Evidence

The current qualified source 81715b31 and installed APK bcde8ddd complete a 125.06-second visible phone window with 21 samples after the genuine owner Ready reply. Chase signs in successfully in 12299 ms, discovers three accounts, applies reads of 168 COMPLETE, 156 PARTIAL and 107 COMPLETE rows, and confirms two additions. All 33 prepared actions have an Add control, current expiry and details; two are Ordinary and 31 are Unverified. Existing diagnostics cannot identify the rejecting policy branch. These are observed counts, never production coverage limits or card identities. No complete issuer acceptance or Amex fallback acceptance is inferred.

## Investigation

Reuse ChaseOfferActionPolicy and the existing debug diagnostic log. Add one optional typed rejection callback and a closed reason enum for context, text size, empty text, unsafe characters, unsupported script, missing offer marker, card capacity and unsupported activation clause. Emit only that enum from the existing ChaseOfferActionPort preparation path, under its debug/current-document guard. Preserve every existing classification condition, identity and expiry check, issuer confirmation and cancellation behavior. Do not log offer text, card identifiers, private page contents, balances, credentials or codes.

Write tests with literal expected reason tokens and classification outcomes, including Ordinary producing no rejection callback. Demonstrate the missing observability contract before wiring callbacks, then pass the new tests plus existing purchase-policy and action-policy controls. Independently review the exact delta and verify native action guards before full current-source qualification. Only a qualified diagnostic build may replace the installed app, using adb install -r and preservation checks. Prefer automatic foreground verification on an unlocked, connected phone; ask only for a genuinely necessary manual step. The evidence is investigative, not an enrollment-policy fix or a release claim.

## Partial Reads

Keep the observed partial read separate. Inspect the existing manifest/completeness and stable snapshot boundaries without relaxing exact-card or row-set validation. No cause or repair is claimed from its row count alone. Existing partial reads must continue preserving stored data.

## Authority

This reversible diagnostic work implements the already approved Offers bug-fixing request. It adds no issuer action, enrollment permission, publication authority, timeout or signed-plan amendment. Prior failed qualification receipts remain unchanged; the completed qualification remains valid only for its original input.

## Construction Limit

construction-debt: one typed callback on the existing policy and one fixed debug log; no new preferences, endpoints, diagnostic framework, generic text export, authorization bypass or full-page capture.


## Contract And Review Results

The original nine-case RED receipt matches eight failures numerically, but only seven failures prove missing reason events; the oversized-text fixture fails earlier at MerchantOffer construction and is not diagnostic evidence. The first GREEN has only that fixture failure. The duplicate is removed because the existing action-policy test already proves the exact model bound. All eight reachable new tests and nineteen existing policy/purchase controls then pass, 27 cases total, with lint and unchanged source hashes. The retained failures are not overwritten or converted to passes. Safe extraction accepts only the eight closed enum tokens and rejects five non-enum/extra-text controls.

All six read-only lenses (correctness, maintainability, testing, project standards, security and reliability) review the pinned three-file delta and both directory bundles. Current hashes and bundle set equality verify, no actionable findings survive the normal scoring pipeline, and real rejected candidates are recorded. A reviewer approval is not owner or publication authority. Handbook freshness passes without regeneration. Source 6e315440 is frozen for the fresh six-stage qualification, with 867 local cases expected and the unchanged 290-case native inventory. No diagnostic installation or actual live rejection cause is yet claimed.
