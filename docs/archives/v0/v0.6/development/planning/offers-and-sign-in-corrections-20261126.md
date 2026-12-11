# Offers and Sign-In Corrections

## Owner Report

The owner completed the installed manual check. Hyatt connected after membership number, password and surname were entered manually. Automatic and manual Refresh still fail before that manual path. Alaska's opening and manual reads time out. Offers now contains some data but lacks all saved Chase cards, a graphic summary, obvious program sections and issuer-focused details. No repeated capture is needed.

## Evidence

The installed APK is 87ce424a2a03cc888bf0d69b131a027a4d43fea388cbb0daa795c6da86d69174. Safe report phone-installed-startup-021332.json records Hyatt's one recognized password field and disabled submit, successful manual reconnection followed by current startup selection, Alaska's outer 30-second read racing a signed-out event, and repeated Chase account-list-unavailable results. The encrypted-vault source persists all three Hyatt fields; no private vault contents were inspected. The manual source request is fulfilled.

## Correction Scope

1. Replace the single-line Offers summary with compact Programs, Cards and Offers count tiles. Make expanded program groups clear tiles with existing program/card artwork. Remove Counts incomplete and raw internal status labels from the requested display.
2. Show issuer offer title, description, expiration and terms in both expanded and dedicated details. Remove duplicate enrollment/eligibility diagnostics, raw source timestamps and technical history from user-facing details. Internal exact-card, freshness and issuer-control checks remain necessary for adding; discovery alone does not authorize an unrelated card or account.
3. Reproduce and correct the source-deadline race without changing the existing outer limits. Page navigation must use the remaining fetch budget, preserving a valid-session read and allowing a timely signed-out result to reach the existing sign-in continuation.
4. Reuse the existing definitive session-ended result when Offers needs authentication, with the existing refusal/cooldown protections. Verify all-card traversal using synthetic arbitrary card sets; do not use owner names, counts or order as production coverage.
5. Check actual filled field-role metadata for Hyatt without values, and correct supported native text-field semantics and form association only where a reproduced structure justifies it. Do not force a disabled submit, guess verification methods, inspect credential values or claim live success from a fixture.

## Validation

Preserve the dirty worktree and frozen plan narrative. Use edit_guard.py before edits. Run focused regressions, scoped JVM/JavaScript checks, then APK/lint and separate emulator tests. Inspect Offers screenshots at normal and enlarged text, including expanded summary and offer details. Bind the candidate to source/APK hashes and install only with adb install -r on the authorized phone. Phone instrumentation tests remain prohibited. Continue final Phase 5/source/controller/integration gates separately; no phase, release or live issuer completion is implied by this correction pass.


## Reproduction and Implementation

The initial emulator runs failed on both the semantic-field fixture and the slow-first-document fixture. The first field test was later found to have a confounding three-second deadline; the equal-budget control below isolates the actual selector defect. The slow first login document lost its signed-out result to the outer source deadline. The failed XML is retained under reports/offers-signin-corrections-20261126/regression-red-results. Field selection now uses native text semantics, limits password-form identity entry to its form, and recognizes a uniquely identified membership field independently of DOM order. This proves a structural defect, not the actual live Hyatt cause. Prepared roles and saved-field presence are recorded as fixed roles/booleans without values; preparing fields does not acknowledge submission. The old submitted-before-submit log wording is corrected.

Each page now receives the actual remaining source budget, including load/navigation time, with the existing native-delivery margin. No outer limit changes. Offers verifies an existing session once per process through the read-only path, then uses existing serialized sign-in continuation only after definitive expiry; actual successful checks are reused, and refusal/cooldown protections remain. This also works after a process restart, when cached reward data cannot establish a live session. The source's existing current issuer Add control already supplies action eligibility, independently of the removed display labels.

The Offers dashboard now has graphic Programs, Cards and Offers counters and elevated program tiles. Expanded and dedicated offer details show issuer content, readable expiration and available terms; internal enrollment/eligibility/history labels are removed. The focused unit/APK and native UI/traversal results are recorded below.


## Review Corrections

The second focused JVM run passes all 148 cases. Android-test compilation then found a test-only OfferSnapshot.copy call; that fixture now uses the actual constructor. Review also found that a positive session result must not be cached for an entire process: an issuer session can end between Offers requests without a keep-alive event. Each new Offers request now uses the existing read-only session check, joins active program/Offers work, and types saved credentials only after definitive expiry under the existing protections. A new between-refresh expiration regression covers that case. No timestamp-based session heuristic is introduced. The earlier per-process-cache wording above records the superseded intermediate implementation.


## Focused Results

The final admission/concurrency check passes 153 JVM cases with zero failures, errors or skips, and both debug and test APKs build. This includes unsupported/null-adapter admission, concurrent ordinary and keep-alive refreshes, expiration between independent Offers requests, and duplicate-discovery prevention after reauthentication. Node syntax validation passes. The first native batch has 26 passing cases and one failing semantic-field case; the source-deadline regression, graphic UI/details checks and four every-card discovery/freshness cases pass. The semantic test used a three-second page deadline, which expired before its next submit scan.

A controlled browser experiment gives both current and legacy field selectors eight seconds on the same synthetic form. The current selector prepares all three fields at 2.536 seconds, acknowledges submission at 3.050 seconds and reaches the expected result at 4.575 seconds. The legacy-selector control prepares only the password and times out at 8.021 seconds with the other two fields empty and submit disabled. This isolates the field-selection defect from the initially confounding three-second fixture deadline. Only that native test deadline changes to eight seconds; production timers remain unchanged. The focused native rerun passes: one case, zero failures/errors/skips. Its main runtime input hashes match the first batch, so the latest scoped union is 27 distinct passing native cases, not a claim about the entire platform suite.

Six emulator screenshots were inspected at normal and 1.8x Compose text scale: expanded graphic summary, inline issuer details and dedicated issuer details. The metric tiles and program group are distinct, long card names wrap, and the issuer description, readable expiry and available terms remain legible. The existing bottom Programs label ellipsizes at enlarged text; the affected dashboard/details do not introduce that existing navigation behavior. No phone or issuer contents appear in these synthetic images.


## Local Qualification Boundary

The generated handbook is current and its browser checks pass all 2,635 assertions with zero findings. A focused manual security/reliability review covers the application corrections and diagnostic/scanner scripts; searchBenchmark, unchanged CI, Gradle tooling, documentation and artwork are explicitly omitted from that runtime security review. The 7-component inventory has 2 covered, 5 omitted and zero uncovered components. This is neither an independent review panel nor a whole-application security audit. Fresh lint, the existing pinned local secrets scan and installation are tracked by candidate-bound receipts in reports/offers-signin-corrections-20261126. The earlier 87ce424a installed runtime remains unaccepted; actual issuer/source results must be observed on the corrected candidate.


## Candidate Checkpoint

APK SHA-256 39fece78c332c0530330c6ab15c03d767194706ff6033aa2daae37d330f04745 is bound to 260 unchanged main/build input hashes and exactly 12 changed runtime files compared with the installed 87ce424a candidate. The full JVM run passes 758 cases, zero failures/errors and 14 existing skips. Unit-only line coverage is 10,088 of 13,299 lines, 75.86 percent; this is not the combined native coverage gate. The script suite passes 105 cases with one platform-specific skip. Lint has zero errors/fatal findings and 53 warnings. The pinned local secrets scan passes with zero findings and its deliberate synthetic secret detected. All 21 diagnostic allowlist patterns compile; two positive and four negative controls pass without reading any private diagnostics.

Installation is waiting on the owner connection step: the authorized handset disappeared from ADB and its prior wireless service no longer resolves. The unrelated discovered device is excluded. No phone instrumentation, new capture, sign-out or repeated refresh is requested. The required app-wide emulator run and Capture compilation are active on emulator-5554 with ro.kernel.qemu=1. Optimized Search timing remains a separate hosted gate with its unchanged 200 ms limit. Current candidate-bound receipts are retained in reports/offers-signin-corrections-20261126/qualified/checkpoint-final.json. Actual issuer acceptance, final native-controller qualification, integration and release remain open.


## Installation

The authorized handset reappeared on its existing wireless debugging service. Its hardware identity and all 260 runtime/build hashes were reverified before adb install -r installed APK 39fece78c332c0530330c6ab15c03d767194706ff6033aa2daae37d330f04745 successfully at 7:31 PM Pacific on November 26. Data was preserved; no phone instrumentation ran. Receipt: reports/offers-signin-corrections-20261126/phone-install-20261127T033142Z.json. The phone was locked afterward, so the agent did not launch MileStone. The connection prerequisite is fulfilled and replaced by one concrete manual step: unlock, open MileStone, keep it visible and connected, and inspect the new Offers dashboard/details. No global Refresh, repeated capture or sign-out is requested. The first safe post-install diagnostic read contains no events, so actual startup/source acceptance is still open. The app-wide emulator run remains active independently.
