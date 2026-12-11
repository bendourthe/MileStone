# Refresh Efficiency Corrections

## Owner Report

The owner reports most programs timing out, unnecessarily frequent startup refreshes and inefficient global/single-program sign-in. The requested correction is state-based refresh and sign-in behavior, not a replacement numeric timeout.

## Observed Causes

The installed flow starts a 60-second overall startup deadline before either reader or sign-in admission. Queued work can therefore become a timeout before receiving a full attempt. The current selector retries ERROR and NEEDS_RECONNECT accounts at every opening without failed-attempt backoff. Generic Timeout, Network and Unexpected reads are accepted as reasons to submit saved credentials; manual/scheduled refresh can then repeat the attempt. The bridge gives an unchanged post-password page three extra page windows. These mechanisms are separate from issuer method handling and are not evidence that a password or session has expired.

Privacy-safe installed diagnostics are retained in reports/refresh-efficiency-20261126/phone-safe-initial.json. The latest opening selected eight programs and returned multiple timeout results together at the startup boundary. Chase completed a sign-in and retained partial Offers reads. Hyatt submitted credentials, then the structural probe found no recognized submit candidate. USB disconnected before a second fixed stop-reason probe; reconnect/unlock is pending, with no new refresh or capture requested.

## Local Work

- Respect successful-data freshness and the existing failed-attempt backoff when deciding startup work; manual refresh remains explicit.
- Remove queue time from source timeouts without increasing or inventing a new deadline.
- Require observed authentication evidence before saved sign-in and prevent an automatic duplicate whole attempt.
- End unchanged post-password waiting at the existing page limit; keep actual navigation, username/password steps and authorized code waiting.
- Verify deterministic scheduling/state regressions and real WebView flows on the emulator before installing a candidate. Do not claim live issuer success from those tests.

## Evidence

The first regression invocation failed in PowerShell argument parsing and did not execute tests. Its copied XML is marked historical, not red-test proof. The corrected invocation is running. No implementation, installation or release completion is claimed at this checkpoint. No frozen plan or native approval record was changed.

## Regression Checkpoint

The corrected initial regression run executed 74 cases and demonstrated all six new failures. After the production correction, the six new cases pass and four legacy assertions still expect the replaced retry/timeout policy. Those assertions now use observed sign-out for the long-authentication and ended-session cases, elapsed backoff for automatic recovery and one attempted sign-in for explicit refresh. A full JVM/lint/affected-native gate is running. A mistaken shared-import removal caused an intermediate compilation failure, retained separately with its stale copied XML explicitly marked not tested. No failure was treated as a passing gate.

## Hyatt Route Evidence

The current public [Hyatt sign-in page](https://www.hyatt.com/en-US/member/sign-in) offers email-link, passkey and password paths. Its [published password form](https://www.hyatt.com/en-US/member/sign-in/traditional) requires member identity, surname and password. The catalog had used the account dashboard for both login and dashboard. It now uses the published traditional route with the existing same-issuer dashboard as returnUrl. This is expected to avoid an unnecessary generic route selection; it does not bypass verification or establish a successful live sign-in. A synthetic native fixture verifies the three fields, one credential lookup and the exact login-to-dashboard navigation. No existing private Hyatt capture was present in the active or preserved fix fixture folders.

## Qualified Candidate

The final evidence bundle is reports/refresh-efficiency-20261126/qualified. Full JVM evidence contains 732 cases with zero failures/errors and 14 existing skips. The final three real WebView/Room acceptance checks pass with zero failures/errors/skips. Lint reports zero errors. The APK is SHA256 310928a5ec1396def1d96028ac50f4fd51ba8a79efe44bc807733cb7bbfec351, unchanged between the full unit/lint gate and final native run; all 259 main-source hashes match. The separate earlier 36-case native run retained 35 passing cases and the initial network-count expectation failure. It is not reported as an all-green platform gate.

The final native cases demonstrate: current data causes zero issuer-page loads at startup while explicit Refresh still works; a 503 page uses the existing bounded same-view reload but invokes the whole source once and requests credentials zero times; Hyatt's saved-password fixture uses its published route, fills the three required fields and returns to the dashboard. Android delivered a generic Network outcome before an HTTP code was retained, so the test asserts the network type while retaining exact whole-source, page-load and credential counts. The earlier failed exact-code assertion and test-only asset-manager compilation failure remain retained. Second-attempt copied unit XML is explicitly marked historical, not fresh proof. The final gate does not contain those failures.

The repository fast profile passes, handbook rendering passes all 2,635 checks without findings, changed-document local links resolve and git diff --check is clean. No phone tests ran. The candidate is not installed because USB is disconnected. The single pending manual step is reconnect/unlock and leave USB attached; no refresh, sign-in, capture, code disclosure or card matching is requested.

## Scoped Review

This is a scoped self-review, not the required independent whole-phase review or a complete deterministic security scan. The flat nine-component inventory remains explicit: 3 covered, 6 intentionally omitted and 0 unassigned within this scope.

| Component | Status | Review action or omission |
| --- | --- | --- |
| App bootstrap | COVERED | Checked that saved-sign-in stop logic, credential consent and code-reading permission are unchanged; only the stale retry explanation changed |
| App data/catalog | COVERED | Confirmed the new login URL stays on an existing allowed Hyatt host and its decoded returnUrl equals the established issuer dashboard; no storage or card-identity mutation |
| App sync/assets | COVERED | Traced successful-data freshness, failed-attempt backoff, permit-scoped source timeouts, parent cancellation, evidence-required sign-in, single whole attempts and unchanged-page termination; fixed diagnostics export no private values |
| App domain | OMITTED | No domain model, account identity or schema change in this correction |
| App UI/resources | OMITTED | No production screen, artwork or interaction change; the native checks exercise existing visible WebViews |
| searchBenchmark | OMITTED | No benchmark change; the 200 ms hosted gate remains open |
| Gradle/dependencies | OMITTED | No pipeline, permission, dependency or signing configuration edit |
| Project scripts/CI | OMITTED | Existing validators were exercised; no production script or scanner policy edit |
| Documentation | OMITTED | Non-executable records, checked separately for links and rendered freshness |

No additional demonstrated high-severity issue was identified in these reviewed changes. Current issuer-specific methods, real startup/manual timing, complete Offers reads, actual airline-credit progress and the independent/final release gates remain open. A saved-sign-in stop is not cleared repeatedly or treated as proof of a successful connection. The owner must reconnect the phone before existing safe failure reasons or a new installed result can be inspected. No approval record, frozen plan, commit, push or release was changed by this correction.

## Stopped Flow Follow-up

After USB was reconnected, existing privacy-safe diagnostics showed Hyatt saved=true, blocked=true and readTexts=false. Other observed saved programs were unblocked. The old installed flow had stopped Hyatt before the new password route could be attempted. No credentials, codes, cookies or balances were read. Evidence is reports/refresh-efficiency-20261126/phone-before-install-auth-safe.json.

The current flow revision advances to 3. Recovery returns only programs whose saved older unfinished stop was actually released. That native set is forwarded to the startup selector, granting one turn only for an ERROR account with SignInUnfinished and usable saved sign-in. A refused password, an unrelated recent failure or later openings receive no backoff exception. Persisting the revision before releasing the stop prevents repeated update attempts after failure or cancellation. The existing per-program running-job guard still coalesces foreground refresh requests.

Fresh full qualification records 734 JVM cases with zero failures/errors and 14 existing skips, three real WebView/Room cases with zero failures/errors/skips, and lint zero errors. New tests verify an older revision returns the released program once and that recovery admission cannot release another unfinished program or a refused-password program. The exact APK is ac08017e72a004731ff0e6d49b1b11932dec6d8a3f0cf207476cbf6d5296974f; main-source hashes and raw results are in reports/refresh-efficiency-20261126/qualified-flow-recovery. The earlier 310928 candidate remains historical qualification, not the current installation target.

USB was lost during verification. The final device check found it absent, so no installation was attempted and no live improvement is claimed. The owner has an explicit reconnect/unlock/leave-cable-attached step. No repeat refresh, capture or manual card association is requested. Native scope approval, source/issuer acceptance, final independent review, hosted latency and release gates remain open. The scoped review above is extended to the native bootstrap handoff, exact unfinished-state admission and refusal exclusions; no external page or new user-facing API receives this recovery set.

## Installed Checkpoint

The exact qualified ac08017e72a004731ff0e6d49b1b11932dec6d8a3f0cf207476cbf6d5296974f APK was installed successfully with adb install -r at 2026-11-26T19:44:16Z; launch was accepted and no phone tests ran. The installation receipt is reports/refresh-efficiency-20261126/phone-install-flow-recovery.json. Main-source and APK hashes were checked immediately before installation.

Privacy-safe startup evidence records the older Hyatt stop released once and startup selecting its sign-in. The two foreground planning passes coalesced the other running program jobs. Programs not selected included Aeroplan, Delta and United. No post-install refresh outcome or credential-submission event was recorded at this checkpoint, so no successful sign-in or timing is claimed.

The activity was subsequently observed STOPPED, not resumed, while the process remained alive. No matching crash or ANR marker was found in the inspected fixed event categories. The initial screen-awake/mDreamingLockscreen probe was insufficient to prove unlock. The authoritative KeyguardServiceDelegate fields report showing=true, inputRestricted=true and occluded=true. A normal foreground launch is pending the actual unlock. The explicit manual step is unlock with PIN/biometrics, open MileStone and leave it on screen with USB attached; the user completes any issuer prompt personally and sends no code. No new capture, manual Refresh or installation is requested. Installed source/issuer acceptance remains open.
