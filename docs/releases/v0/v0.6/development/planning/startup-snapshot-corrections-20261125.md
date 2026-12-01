# Startup and Snapshot Corrections

## Owner Report

The owner reports that Amex failed during app-open refresh, then succeeded after one manual Refresh, and requires both paths to work quickly. Repeated manual card mapping remains rejected. This record supersedes earlier uninstalled-build statements without erasing their historical results.

## Installed Evidence

The prior tested build f8242d3dbf72a336c64e7d782e6d60ebdb218352572b0ae066058ddf22772e2c was installed with adb install -r. Privacy-safe diagnostics show three Chase accounts automatically associated with the existing Benefits cards, followed by 170, 157 and 109 rows. All three reads were PARTIAL; completeness and automatic enrollment are not established. Amex's saved sign-in was blocked at that opening, so startup skipped it. A later manual Refresh submitted sign-in and reached the balance page 6.397 seconds later. That interval excludes the initial session read and is not the total refresh duration. Its Benefits read visited 11 pages in 88,645 ms, applied three cards and retained one failed card; the failed card's identity is not established.

## Corrections

- A saved unfinished sign-in from an older flow revision receives one recovery after the qualified flow update. The revision marker is persisted before releasing the stop. Explicit password refusal, unsaved credentials and healthy sign-ins are not unblocked; failed or cancelled recovery does not repeat on every opening.
- A known unfinished sign-in skips the old-session read and uses the same saved-sign-in flow as manual refresh. Other connected or reconnecting accounts can still reuse their current session. A read-only verification challenge may enter that one authorized flow; failed authentication does not gain an automatic second password submission.
- Form-owned buttons labeled Sign in with password are recognized before unrelated page-header sign-in controls. Permission, origin, nonce, text delivery and issuer handoff checks remain in force.
- A Chase list that grows between its manifest and row read is restarted within the same verified account and document generation, using the existing deadline. An unchanged unknown layout is not retried as if qualified. A partial continuation can read currently available rows even when all retained pending rows are unavailable; this does not delete stored offers or prove absence.
- A debug-only Chase layout probe exports eleven bounded structural counts. It exports no text, URL, identifier, amount, cookie or code and grants no enrollment or completeness permission.

## Qualification

Fresh local evidence is reports/owner-acceptance-corrections-20261125/startup-snapshot-qualified: 725 JVM cases, zero failures/errors and 14 existing skips; 52 emulator cases, zero failures/errors/skips; lint zero errors. The native run exercises real WebView password-route selection, changing Chase snapshots, count-only diagnostics, Room catalog links and Offers navigation. Failed predecessor runs remain retained. The checkpoint binds 259 main-source file hashes and the tested APK SHA256 2fe3f605358babae1540f2c5ad78161174b0cda48cb8939eacd23d8db7563296.

That exact APK was installed successfully with adb install -r on the owner phone. No phone tests ran. At 23:43:17 local time, the updated flow released Hyatt's old unfinished stop; saved Amex and Hyatt sign-ins were both unblocked. Startup selected both programs and skipped Hyatt's known-failed session read. The phone was later observed locked, so that attempt does not establish live completion or latency. The explicit pending manual check is to unlock the phone, open MileStone, leave it on screen without tapping Refresh, complete any issuer prompt personally and report the final Amex/Hyatt state. No capture or manual matching is requested.

## Open Gates

Actual startup Amex/Hyatt success, complete Chase reads, enrollment qualification and the Amex Business Platinum airline-credit source remain open. The owner has a separate pending check of the airline-credit entry after the successful Amex read. The old private captures lack that entry's required source structure; no amount or progress has been fabricated. Full phase qualification, independent review, scanner scope, supported native closure, hosted latency, integration and release remain open. No phase commit, push, release or plan completion is claimed.


## Owner Card Association Amendment

On 2026-11-25 the owner rejected repeated manual card matching. The [automatic association amendment](../../../../../decisions/0010-merchant-offers.md#automatic-card-association) and [third correction record](third-owner-corrections-20261125.md) supersede manual matching as the normal path: use the existing card library and uniquely reconcile complete issuer and Benefits inventories within one connection. Retain unresolved ambiguous matches, canonical card keys, saved Benefits and all enrollment safeguards. The owner accepted the Programs icon. Live Amex/Hyatt verification, actual airline-credit progress and installed acceptance remain open. This amendment does not check off phase or publication tasks.

## Frozen Plan Integrity

The native checker reported BLOCKED: record-tampered because a duplicate explanatory appendix changed the frozen plan content. The checker's own hash functions confirm HEAD and the current plan without that appendix match the frozen hash. The explanation is preserved above in release evidence and the existing decision amendment. Only the duplicate appendix was removed from the plan; task marks, actual behavior and native approval records were not changed. This repairs the misplaced documentation, not the separate historical native prerequisite.

## Closing Local Checks

The repository fast profile passes. The refreshed handbook passes all 2,635 browser checks with no findings; source/render freshness and changed-document local links pass. Main-source hashes still match the installed 2fe3 candidate. Following the duplicate appendix relocation, the supported native check again exits 3 with BLOCKED: platform-unavailable, not record-tampered. The old native prerequisite, exact scanner exception approval, hosted timing and release predicates remain open. The phone remains locked, and the explicit unlock/open startup check is pending. Nothing is described as running after the completed checks.
