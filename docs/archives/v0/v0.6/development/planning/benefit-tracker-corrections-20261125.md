# Benefit Tracker Corrections

## Scope

The owner reported that Search benefit results hide trackers and that some Benefits credits, including the Amex Platinum airline credit, lack progress. These corrections remain part of the open v0.6 owner-acceptance work.

## Findings

Search built canonical benefit display data but rendered only its title. The result now includes the shared progress bar, current amount/limit and period used on the card page. Search matching still excludes current financial amounts. The credit display previously required a separately stored used amount and limit; it now derives used credit from a trustworthy limit and remaining credit, or derives the limit from known used and remaining amounts. Missing or inconsistent numeric data stays unknown. No current progress is inferred from an advertised credit title.

## Verification

- [x] Copy canonical tracker fields into Search entries and render the shared tracker.
- [x] Calculate credit progress from known numeric pairs without inventing missing source data.
- [x] Verify unknown amounts and invalid remaining amounts do not produce progress.
- [x] Verify Search matching remains independent of current financial amounts.
- [x] Run full JVM suite: 704 cases, zero failures/errors, 14 existing skips.
- [x] Run lint: zero errors.
- [x] Run five affected emulator cases: zero failures/errors/skips, including normal and 1.8x text Search and two card tracker cases.
- [x] Inspect fresh normal and enlarged-text screenshots: tracker, amount/limit and period are visible without an obscuring system dialog.
- [x] Install the current tested APK on the phone using adb install -r: Success; SHA256 182d78830f1c5477d8f25092928eb1bb5fef02157f0f0bcf652073fada9e045d. No phone tests ran.
- [ ] Verify the actual Amex Platinum airline credit and other reported missing trackers; establish whether any source numeric fields remain absent.

Evidence: reports/owner-acceptance-corrections-20261125/benefit-progress-qualified, benefit-progress-screens, benefit-progress-final.log and benefit-progress-native-corrected.log. Failed test attempts remain retained: the old remaining-only unit expectation changed with the intended display, a broad query selected the program category, and the first large-text test incorrectly waited for an off-screen lazy result before scrolling. The final checks retain real progress semantics and amount assertions.

## Remaining Work

The live Amex credit is not claimed fixed from synthetic test data. The phone is connected and the update installed. Owner confirmation of the actual Search/Benefits tracker display is pending. No new capture is requested. Startup/Hyatt/Amex live acceptance, zero live Offers, native record repair, scanner scope approval, hosted latency and final publication gates remain open. No task, phase, release, commit or push is declared complete by this correction.
