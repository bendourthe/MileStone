# Second Owner Corrections

## Authority

The owner's latest report rejects the installed candidate: automatic sign-ins take 15-20 minutes, Amex/Hyatt remain unfinished, Offers stays empty, the wallet icon is unsuitable, root headers must name their pages, and Offers must use All offers or By program rather than an issuer filter or All states. This explicit request authorizes local corrections and the already requested tested phone update. It grants no scanner-policy exception, publication, release, native-record repair or waiver.

## Work

- [x] SC01 Bound startup session reads, sign-in and semaphore waiting to 60 seconds per program; remove startup's second sign-in pass and permit two distinct programs concurrently. Preserve same-program duplicate prevention, refusal/code safeguards and manual allowances.
- [x] SC02 End the balance-refresh summary independently of Offers completion.
- [x] SC03 Use a trophy for Programs and page names in Programs, Benefits and Offers headers.
- [x] SC04 Default to All offers: compact program/card-attributed tiles with inline expanded details and local search. Remove the grouping/state controls from this view.
- [x] SC05 By program shows programs, then the selected program's cards, then only that card's expandable offers. Avoid a duplicate card list in the program summary.
- [x] SC06 Repair standard form-associated submit buttons outside the form, preferring the actual form's submitter over an unrelated global Sign In control. Verify the demonstrated class synthetically; actual Amex/Hyatt acceptance remains required.
- [ ] SC07 Diagnose live empty Offers from safe discovery/profile/session/pending-match/storage counts, preserving exact card binding. No speculative title/ending-based automatic links.
- [ ] SC08 Verify the changed source, inspect clean screenshots, install with adb install -r, and obtain live sign-in/offer acceptance before completion.

## Findings

Startup previously queued every automatic sign-in through one semaphore, allowed 180 seconds per sign-in after queue waiting, and retried failed startup sign-ins. The combined path explains multi-program waits lasting many minutes. The new queue-inclusive startup ceiling and removal of the second pass address that amplification. A separate regression checks that one stalled issuer does not prevent another program signing in.

The owner performed the requested Hyatt refresh. Its new structural probe returns password=1, form=1, formCandidates=0, formMatches=0, globalMatches=0, target=0, submitTarget=0, sameForm=0, buttonTypeControls=1, invalidVisibleInputs=0. This establishes that the stopped page lacks a recognized submission target; it does not prove a rejected password or successful login. The external form-associated submit fix is a tested failure class and remains a live hypothesis for this issuer.

Offers discovery previously returned silently for missing profile support, unavailable account manifests and unresolved card links. Safe diagnostic stages now distinguish these paths and stored row counts. The live zero-offer cause is not yet verified or fixed.

## Verification

Initial timing checks: the new startup ceiling passes; three existing tests expected startup's former long/retry behavior and were moved to explicit manual-refresh cases to preserve those allowances. The first updated navigation run found missing eligibility details in expanded tiles; eligibility was restored. Removed merchant/state/viewport UI checks were replaced by the owner's All offers/By program and inline-version-reset flows; pure grouping/search logic remains separately tested. Prior failed runs are retained. Full current unit and affected native checks are running; no fresh full release or live-success claim is made.

## Local checkpoint

Local verification: 702 JVM cases, zero failures/errors, 14 existing skips; 24 affected native cases plus 2 final filter/mode cases, 25 distinct native cases total, zero failures/errors/skips. Lint has zero errors. Clean emulator screenshots show the page title, trophy, flat expandable offer tiles, program list and card list. The filter transition explicitly restores all saved offers from a zero-result stale Added filter.

The last filter test initially expected one Added offer, but the intentionally stale fixtures correctly produced zero. The corrected test proves the zero-to-all transition without changing freshness classification. Earlier failed timing/navigation/filter runs remain retained. The last production change is the hidden-filter correction; unchanged timing, source and broader unit evidence reuse the immediately preceding full run, with the affected view recompiled and checked again.

The phone disconnected before the new APK could be installed. A separate reconnect/unlock manual step is pending. No new installation, live sign-in success, live offer count, release completion, commit or publication is claimed. SC07/SC08 remain open, and the form-submission fix remains a live issuer hypothesis until verified.
