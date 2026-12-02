# Offers Card Binding Choice

## Evidence

The owner-confirmed original/other/original Offers capture sequence has two distinct account tags and returns to the first tag. The selected Benefits control and the Offers account identifier differ on the owner-confirmed same card. The latest comparison contains one valid saved control, one valid route account and no route conflict. Reports are `reports/chase-card-switch-comparison/verification.json` and `reports/chase-archive-binding-capture/verification.json`. These observations establish separate source namespaces, not an automatic crosswalk between them. The latest list contains 170 distinct root IDs; counts remain observations rather than production coverage limits.

The sanitized Benefits snapshot has no match for the fixed Chase Offers, Offers, See offers or More navigation labels. This does not prove no live navigation exists. Public-script investigation could not read the older saved originals because USB was unavailable; no public asset was requested. Further automatic mapping remains unqualified.

## Current Contract

Offers identifiers use an independent HMAC namespace, `chase:offers-account`. Resolution requires an Offers-specific verified alias with the current connection, matching source hash and an existing opaque Chase CardKey. A Benefits-control hash, an unverified alias, a different connection or display details cannot resolve an Offers account. Alias persistence and the explicit confirmation screen are now implemented and locally tested. Real source discovery and the issuer dispatcher remain unfinished.

## Options

| Option | User experience | Consequence |
|---|---|---|
| A: Automatic linking only | No card-matching step. | An issuer-provided crosswalk must be proved before an unlinked account can attach to an existing card. Qualification remains blocked while that proof is missing. |
| B: Automatic linking with confirmation fallback | Use proved automatic links; ask the user to identify an existing card once when correspondence is uncertain. | Persist a verified source-specific alias after explicit confirmation. Unconfirmed accounts stay visibly pending. This follows ADR-0009's uncertain-correspondence fallback. |

Recommend B. It preserves existing card identity without guessing that two issuer identifier types are interchangeable. Card confirmation is identity setup, not a preferred-card list or a change to default-on enrollment. Every independently verified eligible card remains in scope. Card names and endings may help a person recognize a card but must not become automatic identity or discovery keys.

## Owner Decision

The owner chose B on 2026-11-23: use verified automatic links and a one-time card confirmation for uncertain correspondence. Unconfirmed accounts stay pending. The choice authorizes the identity-confirmation fallback, not issuer actions without the existing admission checks. It does not authorize card renaming, preferred-card selection, raw issuer-key persistence or automatic display-text matching.

## Implementation Sequence

1. Add a distinct source-link table keyed by connection, source kind and keyed account hash. Reference existing card coverage and clear a link when that coverage is removed. Add a non-destructive database migration and repository checks for stale observations, changed selections and cross-connection targets.
2. Record a native source observation separately from its canonical-card link. Confirmation changes the link only; it never creates a duplicate card, rewrites Benefits or sends an issuer command. A missing or conflicting link remains unresolved.
3. Add a pending-card entry and a select-then-confirm dialog to Offers. Show source display context and only cards reachable through the same connection. Recheck the source generation and coverage transactionally when confirming. Cancel performs no write.
4. Exercise real repository persistence and the Compose confirmation flow on the verified emulator, including same-ending distinct cards, stale confirmation, coverage removal and relaunch. Reuse the existing Offers navigation tests and run affected migration checks. Live discovery, complete-list qualification and enrollment remain unfinished until their own gates pass.

The persistent confirmation boundary is necessary to qualify the owner-selected source-binding policy. Implementing that boundary during the current evidence/contract work does not declare the full Phase 3 offer store, discovery or lifecycle complete. The frozen release plan's scope and final gates remain intact.

## Admission

The owner-approved fallback may now be implemented. It does not waive complete-list qualification, current eligibility/restriction checks, Capture/test mutation refusal or issuer-state confirmation. No issuer action runs while those checks remain unmet, and v0.7/v0.8 remain ordered behind v0.6. This decision alone does not complete a task, phase, publication or release.

## Local Verification

Owner option B is approved and implemented locally: a separate hashed Offers account link can be explicitly confirmed to an existing card through the same sign-in. Database migration 5 to 6 preserves existing data; pending sources cannot resolve a card. Confirmation rechecks source generation and coverage, excludes cards already linked to another account in that sign-in, and writes no issuer action. Ten repository cases and three real matching-screen cases, lintDebug and assembleDebug pass. reports/offer-card-confirmation-one-to-one/verification.json retains copied XML. Real source discovery, complete-list qualification, the offer store and enrollment remain unfinished. No new capture, decision, phone installation, phase commit, push or release is claimed.
