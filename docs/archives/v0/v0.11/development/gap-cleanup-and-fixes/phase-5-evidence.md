# Phase 5 Evidence: Tooling and Build Fixes

Plan: `docs/releases/v0/v0.11/plans/v0.11.0-gap-cleanup-and-fixes.md`, Phase 5 (T021 to T023).

## Verification

| Check | Result |
|---|---|
| `python -m unittest scripts.tests.test_card_catalog` | 31 tests, OK |
| Live requests through the new connection | Same result as the standard library on 4 public hosts; a certificate for another name was refused with `Hostname mismatch` |
| Sign-in window unit tests | 55 tests, 0 failures |
| `lintDebug` and `assembleCapture` on the final code | Both succeed |
| Fast checks | `python scripts/validate.py --profile fast --quiet`: `fast: PASS` |

## X-Requested-With header

The switch cannot be used. With the call added to `WebViewConfig.configure()`, `lintDebug` stopped with:

```text
WebViewConfig.kt:52: Error: WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST can only be accessed from within the same library group (referenced groupId=androidx.webkit from groupId=MileStone) [RestrictedApi]
```

The plan's rule for this result was applied: the call was removed and G19 (DF-16) reworded. No header test was written, because there is no change to prove. Whether the header is sent on a device is still unknown.

## Not exercised

The capture build was compiled, but its sign-in window was not run against a live program: the emulator has no signed-in program.

## Cuts

The plan's file trigger says that a sub-task needing a file its prompt does not name is cut. It was not checked at the start of this phase or before its commit; this was found in Phase 6. Sub-task 5.3 hit it: passing the save-only entry to the sign-in window needed `SignInUi.kt`. It was implemented anyway. The owner decided on 2026-12-22 to keep it.
