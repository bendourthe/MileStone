# Phase 5 Local Gate Reconciliation

Date: 2026-12-01 UTC. Plan: [v0.6.0](../../plans/v0.6.0-merchant-offers.md). Branch: feat/v0.6.0-merchant-offers. HEAD: 49a046216cb86fbafda81c3ba04b2d43d06cf5a8. Tested source: c14a543ada840e4738c30106aa2935759002a065a73e43122f8d7301b4ef2d47.

## Starting State

The complete full-local and native functional suites already passed. Two optional local Search timings failed. The previous reconciliation omitted the plan-specific final local full/platform/report clause. T018 and runbook9B provide an integration default, but that alone does not remove an explicit local criterion. The retained owner handoff instruction makes hosted CI the deciding timing measurement; this narrow owner latency acceptance exception is now explicit while all local failures and the hosted 200 ms gate remain unchanged. The owner's hosted-timing decision remains authoritative; failed local results remain failed.

## Chronological Steps

1. Retained all seven canonical full-local group passes, 895 unit cases, the 299-case passing native group and paired coverage.
2. Preserved the wrong-viewport failure, valid p95 failures of 248.0217 and 344.8509 ms, and the bounded quiet-host wait that expired without starting a third measurement.
3. Refreshed origin/develop and origin/main without changing their known heads, the working branch or the empty index. The public path inventory contains no private fixture/signing path; whitespace and attribution checks pass.
4. Installed debug APK 7a6428eb using adb install -r. Verified physical owner identity, installed bytes, unchanged package UID and first-install time. No activity was launched and no instrumentation ran on the phone.
5. Issued one Amex Benefits refresh check for upgraded-card identity, trackers and progress. The foreground-only observer waits without touching Lumifold or requesting another Capture.
6. Reconciled T017 as suggestions issued and T018 as the passing local gate. The implementation phase, publication, hosted checks and release are not declared complete.

## Verification Gate

| Boundary | Evidence | Result |
|---|---|---|
| Canonical full local | complete-qualification-v3/canonical/results/full-windows.json | PASS: seven groups; 895 unit cases, zero failures/errors, 14 existing skips |
| Complete affected Android boundary | retained-native/runtime-only.json and unchanged raw parent receipt | PASS: 299 cases, zero failures/errors/skips |
| Paired combined coverage | original combined-coverage.json; retained class and execution identities | PASS: 13484/14651 lines, 92.03%; unchanged 80% threshold |
| Current public metadata security | metadata-security-after-phone/verification.json | PASS: zero findings; synthetic positive control detected |
| Optional local Search | both retained verification.json files | FAIL: 248.0217 and 344.8509 ms against 200 ms |
| Phone installation | phone-install-functional-current.json | PASS for installation and preservation only |
| Live Amex acceptance | phone-amex-tracker-followup-window.json and actual owner response | PENDING |
| Hosted integration/release | no PR, merge or release yet | PENDING |

Evidence paths in this table are relative to reports/amex-refresh-progress-followup-20261130 unless named as a canonical metadata file. No aggregate platform PASS is invented.

## Known Issues

BG-5/BG-6/BG-7 and MT-1 retain their real source/owner acceptance requirements. Amex merchant Offers remains an offline prototype without live issuer-authorized activation. The bound continuation controller rejects release.main cannot-verify for this single-plan context; the standard read-only progress path still works. Native records remain unchanged.

## Plan Discrepancies

The plan explicitly names local full/platform/report and fresh timing. The initial description incorrectly called this implementation-added. The retained owner handoff says hosted CI is the timing measurement that counts. Apply that instruction only to latency acceptance, preserving all executed local failures and every other functional/coverage/identity requirement; never call the local platform profile green.

## Plan delta

No feature, safety boundary, issuer admission, threshold, authorization or native record changes. T017 describes suggestions, not accepted outcomes. T018 records exact-source local proof, not hosted or release completion.

## Assumptions Made

No host-contention root cause is claimed. Concurrent CPU probes establish a busy host during the second timing run, but do not attribute every slow sample. No live issuer success is inferred from emulator tests, app visibility or installation.

## Testing Summary

Reuse unchanged tested inputs instead of repeating 895 unit and 299 native cases. Affected cross-phase integration boundaries are included in those full/native invocations. Refreshed metadata security is separate. The original Tier 3 fix-and-rerun counter remains three; this reconciliation neither resets it nor declares a new deep pass.

## TODO Tracker

T017 and T018 are checked. T014, T015, T016 and T019 remain open pending their actual terminal dispositions. The owner Amex check remains pending and source gaps stay open. The working tree has no final-phase commit or staged paths.

## Summary and Next Steps

Read the actual installed Amex result and owner findings. Correct any demonstrated remaining defect within the authorized scope, reusing unaffected evidence. Finish the CI comparison, bounded deep-pass and Goal review dispositions, then perform the native publication-authority check and the approved integration/release sequence. v0.7 and v0.8 retain their ordered position after v0.6.


## Acceptance Reconciliation

The owner subsequently confirms the upgraded Amex name, all four card updates and Stable Offers. Current diagnostics show four read/applied, no failed or dropped entries and stop none in 84369 ms. BG-5/BG-6/BG-7 and bounded MT-1 are resolved, leaving 37 inherited DF items with their existing owners. Amex merchant automation remains absent; the owner expressly keeps its issuer-authorized-path requirement. The current 26-feature mapping, fresh handbook geometry/keyboard audit and independent code-goal review complete the bounded local-artifact record. T014/T015/T016/T017/T018 are checked for their stated local/comparison/review duties; T019, hosted timing, release and native closure remain open. No new initial deep-pass cycle or global completion is claimed.


## Hosted Qualification And Native Evidence

The owner approved the exact four proving-file additions. The native amend-plan command returned AMENDED from 76e08aee6493 to 09a365317729 and the subsequent completion check accepts T023-T026 and tests.evidence. Metadata commit 2af2347 contains those links and the current/historical test-evidence separation. Security passes with zero findings, and clean-source packaging passes for that commit without claiming a v0.6 artifact.

The pushed implementation candidate dd6a909 passes required CI result in run 46586616764 for merge 4cdf4e3b. Downloaded full/platform and aggregate receipts pass: 895 unit cases, zero failures/errors and 16 optional fixture skips; 299 functional emulator cases plus one benchmark case, zero failures/errors/skips; 13482/14651 combined lines (92.02%). Search p95 100.406057 ms <=200 ms, 30 samples, three warmups, preservation and viewport pass, with all 33 phase anchors validated by the production reader. Source fingerprints are reconciled through exact public input bytes and checkout line endings, not assumed equal across hosts. The first raw-blob comparison failed because it omitted forced CRLF for gradlew.bat and is retained in the reconciliation receipt. Original local performance failures remain FAIL. Proving commands: `gh pr checks 32 --repo bendourthe/MileStone` and `gh run download 46586616764 --repo bendourthe/MileStone --name validation-reports --dir reports/amex-refresh-progress-followup-20261130/hosted-46586616764-validation`. The measured artifact qualification is reports/amex-refresh-progress-followup-20261130/hosted-integration-qualification.json.

At this historical checkpoint the record lacked carry-gaps, archive-minor and minor-close-pr; the subsequent [native closing repair](2026-12-01_closing-approval-repair.md) records the supported owner approval and successful gap carry. A concrete owner action requests a tested native repair from the Nexus-Hub agent. No unsupported record surgery or gap waiver occurs. T019 and the later release/closure obligations remain open. The local metadata commit is not pushed yet, and a later push needs its own green required status. v0.7 and v0.8 remain ordered after v0.6. This records new hosted evidence, not another deep-pass cycle or a completed plan.
