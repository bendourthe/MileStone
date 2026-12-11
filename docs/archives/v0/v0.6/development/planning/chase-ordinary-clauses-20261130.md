# Chase Ordinary Purchase Clauses

## Evidence

Qualified installed source 6e315440 completes the request-bound 125.33-second phone window with fourteen samples and its APK hash verified. The window contains sixteen CARD_CAPACITY, nine ACTIVATION_CLAUSE and one CONTEXT rejection labels, plus five issuer-confirmed additions. The labels locate active branches, not the exact source wording or proof that all held offers are ordinary. One partial read remains separately unqualified. The original unsuccessful phone observation is preserved.

The [current Chase Offers FAQ](https://www.chase.com/personal/merchant-offers/faqs), verified 2026-11-30, separates adding from redeeming, describes per-card offer targeting and permits one-time-use redemption conditions. It also states that unused added offers have no penalty. These rules support distinguishing a per-card purchase/redemption condition from a limit on how many cards may enroll. No private account text supplies the proposed synthetic cases.

## Scope

First prove false holds with a new ChaseOrdinaryPurchaseClausesTest JVM class. Positive cases cover one purchase/redemption per card, ordinary eligible-instrument wording and adding before paying. Negative controls retain explicit card counts, unfamiliar card groups, paid enrollment, extra account actions, source/expiry/control failures and restrictions split across marketing/details fields.

Only after RED is causally verified, correct ChaseOfferActionPolicy.kt using bounded recognition of those ordinary clauses before the existing card-capacity checks. Keep original text for unsupported-action checks. Recognize only an anchored Add/activate-before-purchase sequence, not registration, paid services or another card. Unknown card-capacity words and explicit cross-card restrictions remain Unverified. Preserve exact-card identity, roles, expiry, current-source checks, issuer controls/confirmation, preferences and cancellation. Do not change issuer dispatch or treat every current held offer as Ordinary.

Reuse ChaseOfferActionPortTest's real synthetic issuer fixture for two new exact-card confirmation cases and existing explicit/unknown-limit controls. No merchant/product/owner inventory defines coverage. No new parser framework, dependency, timeout, user preference or approval scope is introduced.

## Sequence And Verification

1. Add seven JVM cases and run only that class against the unchanged classifier; retain actual RED JUnit and distinguish assertions from compilation/setup failures.
2. Make the smallest bounded classifier correction. Pass the new cases plus all twenty-seven existing policy/reason/purchase controls and lint; keep every negative assertion.
3. Exercise new ordinary purchase/add wording through the real WebView Add/issuer-confirmation/store path on emulator-5554 only, alongside explicit and unfamiliar card-limit controls.
4. Independently review the pinned delta. Run appropriate complete current-source qualification before installation, retain source/artifact identities and inspect live remaining holds without requesting another capture.
5. Keep MT-1 and live acceptance open until their actual source requirements pass. Do not inherit installed source 6e315440's qualification for the changed candidate, reset the Tier 3 counter or publish partial proof.

## Authority

This is an implementation detail of the owner's approved Offers bug-fixing request and T016-T018. Existing approval covers reversible local correction and verification; it grants no new issuer action, paid service, card choice, message deletion, publication or permission. The current release plan and signed native record are unchanged.

## Construction Limit

construction-debt: one existing classifier, one new JVM class and two methods in the existing native fixture; bounded regex recognition only. No captured page, offer text, balance, credential, code or cookie is logged.


## Boundary Review

Initial seven-case RED and 34-case GREEN are retained. Round 1 independently confirms person/cohort suffix stripping and separate immediate/recurring action-charge admission; both new negative groups fail before correction and merchant-cost positives pass. Corrected 37-case gate/lint pass. Round 2 adds two amount/recipient charge counterexamples to the same paid-action group. Current correction uses two bounded 80-character same-clause gaps. Independent compiled execution passes all ten new JVM cases and preserves ordinary purchase/merchant-cost controls. Current broader JVM/lint, focused native controls and complete qualification remain separate. First native attempt times out in startup before any current case. No phone tests or installation occur.

## Local Qualification Result

Source d1df55a9 passes all seven fresh full-local groups with 877 unit cases, zero failures/errors and 14 existing skips; all 292 native cases with zero failures/skips; paired coverage 13354/14504 (92.07%); optimized Search p95 41.8256 ms <=200 ms over thirty samples/three warmups with preservation and original display restored; metadata security and canonical report. All five current-run synthetic UI images are hash-verified and reviewed. QG-5 is locally resolved after the unchanged nine-case recovery and complete qualification; original failures remain retained. Independent compiled correction verification, final dedicated testing and bounded-regex performance review leave no unresolved finding in this three-file delta.

The qualified APK 96995f12 is installed with data preserved and its installed hash and owner hardware verified. The phone later disconnected; the read-only observer waits for reconnection and visible MileStone. Current live source acceptance remains unobserved. Remaining live source acceptance, final commit, green integration and release are not complete. No new capture or manual Refresh is requested. The original Tier 3 counter and native approval records remain unchanged. Evidence: reports/offers-dashboard-followup-20261127/ordinary-clauses-complete-qualification/result.json; current-ordinary-clauses-reconciliation-first-reconciled/summary.json; ordinary-clauses-ui/visual-review.json; chase-ordinary-clauses/review-final/consolidation.json.
