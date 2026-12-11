# Selection and Form Follow-up

## Owner Report

The installed recovery build refreshed Amex quickly. The owner reports remaining failures and asks that startup refresh only programs with due data or a real issue. No balances from the supplied screenshot are transcribed.

## Live Evidence

Fixed diagnostics confirm successful sign-ins for Amex, Chase and Hilton, and Alaska/Marriott session-read timeouts plus an unfinished Capital One sign-in. The background reader currently writes NeedsReconnect for expired sessions, which can create startup authentication work despite current successful data. Lifecycle work begins at ON_START, including before actual unlock/resume. The source waits a fixed 500 ms after filling a form; it does not wait for client validation and does not cancel that delayed action when a same-document navigation stops the old script run. Username-first detection is gated on permission to open sign-in, so a read-only page can miss that sign-in step.

## Public Inspection

Anonymous fresh-browser inspection exported hosts, response statuses and structural counts only. No credentials were typed, no user storage was opened and no page text or raw redirect parameters were retained. The three public sign-in pages rendered password and identity controls. This browser evidence is not Android WebView or signed-in source qualification. The current own-extractor observation and native stop metadata will narrow that difference.

## Scope

- Keep background session expiry separate from a real failed data refresh; retain explicit/scheduled recovery.
- Begin foreground refresh only after resume and actual unlock.
- Detect a recognized username-first sign-in without typing or clicking in read-only mode, while ignoring newsletter/search inputs.
- Wait for form readiness before one submit and cancel pending submission on page replacement.
- Preserve source limits, credential/MFA permissions, exact origins, refusal protection and privacy. Any new diagnostic exports only fixed enums, hosts and bounded counts.

## Verification

Before production edits, 61 focused JVM cases recorded two regressions: background expiry changed a connected tile to NeedsReconnect, and STARTED triggered refresh before resume. Four native cases recorded three failures: read-only username-first detection, asynchronous validation readiness and pending-submit cancellation. The newsletter negative control passed. Results are retained under reports/refresh-selection-followup-20261126/regression-red-results.

The follow-up preserves current data/status on a background signed-out read, selects due data or a genuine issue under backoff, gates foreground work on resume/unlock and suppresses duplicate pause/resume admission. Saved-form submission is now owned by the current page run and waits for validity, validation completion and an enabled control. A page change cancels it. The cancellation fixture explicitly holds validation busy to exercise pending work. Flow revision 4 admits an older unfinished state once, including the prior unblocked state interrupted while locked, without releasing password refusal. A fixed debug close summary records host, script-ready/document counts, load progress, completion and timeout state so an outer timeout is visible without reading private content.

The first focused rerun passed 70 JVM cases and three of four native cases. The remaining validation case exceeded its eight-second outer test deadline; the synthetic browser observed one valid submit, zero ignored submits and the expected result. Its outer semantic-test deadline was aligned to the existing 15-second native pattern; no production deadline changed. Negative controls then proved that removing readiness causes an ignored submit and placing submission outside the current run allows a stale action after navigation.

The combined qualification command recorded 741 JVM cases, zero failures/errors and 14 existing skips; lint zero errors and 53 warnings; and 42 native cases with one failure. That new disabled-submit case actually exposed a separate action after success: the form was gone, the configured balance was readable, and the remaining header Sign in was clicked before the balance's stability window ended. The final change adds one readable-balance guard to that opener. Eight affected native cases then passed with zero failures/errors/skips, covering the failed case, positive signed-out navigation, form ownership, readiness, cancellation, read-only identity and newsletter exclusion. The original failed run is retained in qualification-first-results. Full native qualification has not been repeated after the final one-line guard; complete Phase 5 gates remain open.

The checkpoint at reports/refresh-selection-followup-20261126/qualified/checkpoint.json binds all 260 main/build input hashes to APK 934269cffbf701f7a33c7020b52cc6666abcf708fe1b9fabccc3f0d1f74f9468. It verifies that the final change is exactly the one-line JavaScript guard; unchanged Kotlin/resource/build inputs retain the preceding 741-case unit and lint evidence. The rebuilt handbook is current and its 2,635 render checks have zero findings. The APK and every source hash were checked again immediately before installation admission. ADB no longer sees the phone, so installation was not started. The explicit pending manual step is reconnect by USB and unlock; no capture, sign-out or repeated Refresh is requested. The earlier ac080 APK remains the last installed artifact until a Success receipt exists.

No frozen plan, native authority record, commit, push or release was changed. No native tests ran on the owner's phone. Amex/Chase/Hilton success on the earlier installed build is retained separately from still-unverified Capital One, Alaska, Marriott and Hyatt outcomes on this candidate.

## Scoped Safety Review

This assessment covers the refresh follow-up, not the complete repository. Two of four components are covered; two are omitted for the reasons below; zero remain UNCOVERED within this declared inventory.

| Component | Kind | Status | Review Action or Omission |
| --- | --- | --- | --- |
| app, including its main/Capture flavors | Android module | COVERED | Reviewed the six changed runtime files: native admission, one revision claim, refusal exclusion, cancellation, exact-origin/nonce command boundary and debug host/count-only close events. The final opener guard prevents an extra action after a readable result. Existing credential/text permissions, account storage and origin rules are unchanged. Synthetic native and JVM evidence has the limits above. |
| searchBenchmark | Benchmark module | OMITTED | No follow-up edit; hosted latency and the existing 200 ms gate remain separate. |
| validation, CI and build infrastructure | Tooling | OMITTED | No follow-up edit; the earlier terminal CI work and pending scanner/native gates retain their existing status. |
| living handbook and release evidence | Documentation | COVERED | Checked that current behavior and failed/positive/negative-control proof remain distinct from live issuer acceptance and release completion. No private page or screenshot balance is transcribed. |

## Efficiency

The initial combined command took 15 minutes 8 seconds. The final correction changed one JavaScript opener predicate, so the rerun targets eight affected native cases and rebuilds the APK. Hash verification permits reuse of unchanged JVM and lint inputs; no second full suite or performance measurement was started. The live dependency is a disconnected phone, with a concrete reconnect/unlock request pending. There is no claimed running background job or completed release behind that wait.


## Installed Readiness Evidence

The earlier USB wait is fulfilled. APK 934269cffbf701f7a33c7020b52cc6666abcf708fe1b9fabccc3f0d1f74f9468 installed at 22:21 UTC. Its safe live events record Capital One, Marriott, United and Chase success in about 9-14 seconds each; Aeroplan and Delta were skipped as current. The subsequent diagnostic APK 275f98f3eb5923bc52dbd80296fe2c73230812d7d57eb84282c72a207261b1ac installed at 23:13 UTC with adb install -r, preserving data. No phone tests ran. Its checkpoint retains 48 passing JVM cases, lint with zero errors, and seven distinct passing native cases. Two loaded batch runs each timed out in the same verification fixture; the unchanged isolated fixture passed its original deadline. That is scoped union evidence, not a complete native-suite pass.

The owner then completed the requested source check. Amex succeeded quickly after an authorized text, and Hilton succeeded. Hyatt still ended unfinished, including a manual Refresh. Structural counts show a password, one form, a disabled form control and submit candidate, no reported invalid fields, and no aria-busy marker; no password-refusal evidence was observed. Alaska's manual attempt ended signed out after a read and a sign-in attempt; neither exposed a usable form. Its old saved data remained unchanged, but the final result was hidden. These observations do not establish the issuer-side cause or qualify live sign-in.

The approved next corrections are limited to explicit failure reporting for an automatic attempt without a usable form, removing idle green status, reusing persisted signed-out evidence to avoid a duplicate session read, and preventing saved-password filling in normal manual sign-in. Existing authorized text-code reading and Capture behavior remain available. No issuer control is force-enabled; no production deadline or permission is expanded. Regression checks precede the source fixes, followed by scoped unit/build/lint and a separate emulator boundary check.

The exact public-source checksum exception received genuine native approval from the owner's whole-message Approve reply and is applied to .gitleaks.toml. Its fresh positive-control security scan is still pending; no blanket source-path exception is added. The SMS deletion request is assessed separately: Android permits SMS-provider writes only to the default messaging app, so MileStone's existing receive permission cannot delete a stored message. No messaging role or deletion workaround is added.


## Session Reuse Correction

The first broader follow-up run covered 118 JVM cases and found two failures in the proposed persisted NEEDS_RECONNECT shortcut. Existing coverage proves a saved signed-out flag can coexist with a working current session, which must remain readable without waiting behind a sign-in. The new shortcut and its narrow regression were removed; the original controller behavior is preserved. Explicit SignInUnfinished already bypasses the duplicate read, so the newly explicit automatic-form failure uses that existing mechanism. Four runtime files remain changed relative to the installed diagnostic APK. The first run is retained; the affected checks are rerun before APK and native qualification.


## Observed Startup Selection

The retained safe diagnostic report phone-installed-startup-232030.json shows that the 15:15 opening selected Amex and Hilton for issue recovery. Alaska was skipped for backoff and Hyatt for sign-in-stopped. Chase, Capital One, Aeroplan, Delta, United and Marriott were skipped as current. On the 15:17 return, Amex and Hilton were also current; Alaska and Hyatt retained their respective skip reasons. The global idle Checking sign-in label therefore misrepresented selection for skipped accounts. Its removal changes presentation to reflect actual per-program work; it does not remove a required refresh or assert that the later manual attempts succeeded.


## Refresh Result Qualification

The final four-runtime-file candidate builds as APK 87ce424a2a03cc888bf0d69b131a027a4d43fea388cbb0daa795c6da86d69174 with test APK 236b4a739db6eb33cefeab7374cf52177a3c12a1b740435f729c2c419dd35efa. All 117 affected JVM cases pass with zero failures/errors/skips after removing the unsafe persisted signed-out shortcut. Eight focused native cases pass on emulator-5554 with ro.kernel.qemu=1, including the manual password boundary, retained authorized text-code flow, existing external submit, verification handoff and count-only diagnostics. The handbook has 2,635 passing browser checks and zero findings. All 260 runtime/build hashes match the checkpoint. This is scoped proof; live issuer acceptance and whole Phase 5 qualification remain open.

The combined unit/lint/build command was interrupted in lint after repeated Windows file-access samples. It is incomplete, not a passing lint run. Later timestamp inspection found partial lint outputs from that run, so a fully hung process or definitive environment cause was not established. APK assembly and native checks then ran separately and passed. A single isolated lint task is now running through the normal task with those existing partial results. No production deadline, lint rule or source-exclusion policy is changed. Installation remains pending because ADB sees only the emulator. The previous owner source check is fulfilled; only reconnecting and unlocking the phone is requested now.


## Final Scoped Checkpoint

The isolated lint task completed successfully with zero errors and 53 warnings. The changed-input security reconciliation also passes with zero findings and its synthetic-secret control detected; the exact approved AuthWebViewModal checksum exception is unchanged. checkpoint-final.json retains the original interrupted receipt and binds the successful isolated lint result, 117 passing JVM cases, eight passing emulator cases, both APK builds, 2,635 passing handbook checks and all 260 unchanged runtime/build hashes. Handbook freshness passes. No production timeout or scanner rule beyond the approved exact exception changed.

The current phone inventory still contains only emulator-5554. Installation of APK 87ce424a2a03cc888bf0d69b131a027a4d43fea388cbb0daa795c6da86d69174 has not started; connecting by USB and unlocking is the sole pending manual prerequisite now. No local validation job remains running. The owner source check is fulfilled; no capture, repeated Refresh, verification code or further approval is requested. After installation, live issuer/source acceptance, remaining Offers qualification and full Phase 5/controller/integration/release gates still remain. No commit, push, merge or release occurred.


## Wireless Installation

The owner supplied wireless debugging instead of USB. Both ADB aliases identify the same authorized phone; installation used one alias only. Immediately before installation, all 260 runtime/build input hashes and the tested APK hash were verified against checkpoint-final.json. APK 87ce424a2a03cc888bf0d69b131a027a4d43fea388cbb0daa795c6da86d69174 installed successfully with adb install -r at 4:42 PM Pacific on November 26. Existing app data is preserved, no phone tests ran, and no app launch was issued. reports/refresh-result-followup-20261126/phone-install-wireless-20261127T004230Z.json retains the UTC receipt. The earlier USB wait is fulfilled.

The existing safe diagnostic reader now accepts an explicit ADB transport and verifies the authorized handset before reading the app's diagnostic file. Its fixed allowlist and value suppression are unchanged. The first post-install read succeeded and contained no new allowlisted events. The next manual source check is Hyatt only: tap the existing unfinished-sign-in chip, let its one automatic precheck end if it runs, and complete the opened issuer page once. Normal manual bridge password entry is left to the owner; the saved-sign-in dialog's Sign in myself button is not incorrectly presented as an existing saved-account menu item. No repeated Refresh, sign-out, capture, password or verification code is requested. Actual live issuer success remains unqualified until observed; native completion and remaining release gates stay open.


The wireless reader boundary check also rejects emulator-5554 before diagnostic access. Its first negative control exposed that PowerShell returned zero despite the Python rejection; the wrapper now propagates the Python exit code. The repeated wrong-device control returns failure, while the authorized wireless read succeeds and still has no new allowlisted events. wireless-reader-boundary-check.json retains these results. No production app source or permission changed for this tooling correction.
