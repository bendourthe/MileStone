# Owner Acceptance Corrections

**Status**: Superseded by the second owner acceptance failure; see [Second Owner Corrections](second-owner-corrections-20261125.md). Earlier verification is retained as historical.
**Authority**: The owner's 2026-11-25 report explicitly requests these local corrections. Preserve the existing v0.6 run, original approved plan/hash, commits, pending scanner decision and subsequent v0.7/v0.8 sequence. This document does not grant publication, scanner-policy changes or a native-record waiver.
**Prior evidence**: The installed candidate failed owner acceptance. Earlier synthetic checks and the three recorded deep-pass correction cycles remain historical; they cannot certify the changed source. This newly requested correction pass requires fresh affected tests and qualification.
**Working label assumption**: Programs with a wallet icon, pending the owner's optional preference. No answer is inferred.

## Work

- [ ] AC01 Recover recent recoverable sign-in failures on app open before displaying stale technical errors; preserve bounded retries and genuine verification/password stops.
- [ ] AC02 Diagnose Hyatt's unfinished sign-in from privacy-safe events and repair the demonstrated transition; do not mask it or read credentials/captured page contents.
- [ ] AC03 Align Programs, Benefits and Offers headers with the accepted dashboard design and distinct navigation icons.
- [ ] AC04 Default the main Offers page to all stored offers, with a top program filter and offer Search entry.
- [ ] AC05 Add a compact collapsible summary of supported programs, detected/linked cards and per-card/total added offers; make unresolved matching clear without duplicate normal card tiles.
- [x] AC06 Show actual provider capability, currently Chase, rather than imply live Amex Offers support.
- [x] AC07 Move generic Automatically add offers controls into Settings, preserving existing global/per-card choices and default-on behavior; keep action failures on the corresponding card.
- [x] AC08 Add a separate persistent default-on Refresh offers when app opens setting, independent of the global refresh interval.
- [ ] AC09 Refresh Offers independently of Benefits completion during program refresh and configured app opens; read existing added/available offers before actions and refresh confirmed outcomes.
- [x] AC10 Refresh after safe card confirmation, preserving exact source/card identity and never auto-linking by product name or owner inventory.
- [ ] AC11 Verify meaningful recovery/settings/store/UI cases, synthetic emulator flows and rendered layouts; install the tested update with adb install -r and obtain actual owner acceptance.

## Verification

Cover a recent failed account with a fresh attempt timestamp; no repeated wrong-password/code submissions; lifecycle cancellation and concurrent refresh deduplication; independent default-on/off settings and persistence; known and future injected provider capabilities; arbitrary card counts, duplicate products and multiple connections; existing added offers plus available-to-confirmed transitions; ambiguous matching; default all-offer filtering/search/details-and-Back; accessible narrow and large-text screens. Use only emulator-5554 after qemu verification for connected tests. Keep private captures and signing data untouched. Do not reuse old full/profile passes or weaken the 200 ms benchmark limit. The existing native publication and genuine approval prerequisites remain open.

## Local checkpoint

Recent recoverable failures now enter bounded app-open recovery with stale errors suppressed during recovery. Existing refusal/code safeguards remain. Offers defaults to stored offers with a top program filter, local Search and a compact collapsible card summary. Only configured provider capability is shown. Generic automatic adding and the independent default-on app-open refresh preference live in Settings; program refresh and confirmed matching trigger independent Offers reads.

Fresh evidence in `reports/owner-acceptance-corrections-20261125/`: 700 unit cases, 0 failures, 0 errors and 14 existing skips; lint has zero errors. The clean emulator run passes 15 distinct native cases with zero failures/errors/skips. The final count-label change passes 2 rerun cases; those overlap the 15 and are not additional distinct coverage. Handbook rendering passes 2,635 checks. Failed runs and System UI-obscured screenshots are retained and explicitly invalid for visual qualification. Closing the emulator's stalled System UI process restored it; clean screenshots were then inspected. At double text size the Programs label uses the existing ellipsis behavior, with its full accessible label retained.

AC02 remains open: a failed manual Hyatt sign-in is not explained or repaired by the scheduling change. Existing bridge stages must be read from the connected phone before changing that transition. AC11 remains open for final whole-profile/coverage qualification, the tested phone update and actual owner acceptance. No new capture, sign-in, native-record waiver, scanner-policy change, commit, push or release occurred.
