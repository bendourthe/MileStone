# Phase 8 Evidence: Program Sign-In Gaps

Plan: [v0.9.0-sign-in-robustness.md](../../plans/v0.9.0-sign-in-robustness.md), Phase 8 (T029 to T032).

## Verification

| Check | Command | Result |
|---|---|---|
| Emulator fixtures | `.\gradlew.bat :app:connectedDebugAndroidTest -P...class=...BridgeFixtureTest` on `emulator-5554` | 73 tests: 72 passed; the hang case lost a timing race, then its fixture was made deterministic and it passed 3 runs of 3 (`am instrument`) |
| JVM full suite | `.\gradlew.bat -q testDebugUnitTest` (includes `ExtractorFixtureTest`, `BridgeSessionTest`) | 1,121 tests, 0 failures |
| Lint and builds | `.\gradlew.bat -q lintDebug assembleDebug compileDebugAndroidTestKotlin` | exit 0, 0 error-level lint findings |
| Fast profile | `python scripts/validate.py --profile fast --quiet` | PASS (after `build_handbooks.py`) |
| Refusal wording | Node check of `REFUSAL_TEXT` from `extract.js` | 5 refusal wordings match; "Forgot your password?", "Sign in to your account", "Enter your password", "Password must be 8 characters", "Show password" and "We could not find that account" do not |

## Per gap

| Gap | Result | Fixture or test | Ledger match |
|---|---|---|---|
| G22: refusal only in a plain element | Fixed | `refused-plain-text.html`, `aRefusalShownOnlyAsPlainTextStopsAsRefused` (REFUSED) | Matches the row: "a refusal the site shows only in a plain element ... is not recognized" |
| G22: refusal on the username box | Fixed | `refused-username-box.html`, `aRefusalShownOnTheUsernameBoxStopsAsRefused` (REFUSED) | Matches "or on the username box" |
| G22: standing text is not a refusal (guard for the fix) | Holds | `standing-help-text-signin.html`, `standingTextThatReadsLikeARefusalIsNotJudgedRefused` (UNFINISHED, one press) | Keeps ADR-0005's "appeared or changed after typing" rule |
| G22: standing alert judged refused | Already covered | `standing-notice-signin.html`, `refused-in-standing-notice.html` (existing tests) | Matches "a standing alert on the page after a sign-in can count as refused" |
| G22: refusal whose diagnostics callback never returns | Fixed | `refused-diagnostics-hang.html`, `aRefusalIsDeliveredEvenWhenThePageHangsBeforeItsDiagnosticsAnswer` (REFUSED, plus the log line `sign-in stopped (REFUSED); diagnostics unavailable: the page did not answer`) | Matches "can end as a retryable timeout without blocking" |
| G22: Keystore error deletes the saved sign-in | Open, out of scope | none (a vault change) | Unchanged |
| G22: opening summary lists a cancelled refresh | Open, out of scope | none (a dashboard change) | Unchanged |
| G14 Air Canada | Open | none: no capture exists (`fixtures-private` holds only Amex pages) | Needed: capture-build captures of the signed-out `www.aircanada.com` page and of the near-empty page after "Sign in" |
| G12 Capital One | Open | none: no capture of its verification page | Needed: the owner's-phone `methods=` and `sign-in stopped` lines of one Capital One verification stop, or a capture of that page |
| G16 Hyatt | Open | device-only (Kasada on the emulator) | Host question outdated (`world.hyatt.com` allowed since v0.1.0). Needed: the owner's-phone diagnostics of one Hyatt keep-alive after its session ends |

## Functional exercise (gate 5)

- The real `LoginBridge`, `BridgeSession` and `extract.js` ran each new fixture on the emulator:
  - The plain-text and username-box refusals stopped as REFUSED after one press, so automatic sign-in pauses and the refused password is never typed again.
  - The standing help text did not count and stopped as UNFINISHED after one press.
  - The hung page still delivered REFUSED, about 3 s after its diagnostics went unanswered.
- Each fixture was checked against its ledger row (table above).
