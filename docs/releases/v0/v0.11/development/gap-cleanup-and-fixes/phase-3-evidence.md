# Phase 3 Evidence: Sign-in and Refresh Fixes

Plan: `docs/releases/v0/v0.11/plans/v0.11.0-gap-cleanup-and-fixes.md`, Phase 3 (T007 to T015). Emulator: `emulator-5554` (`milestone_api36`). Raw outputs stay on the build machine in the ignored `runs/` folder. All balances and sign-ins in the tests are made up.

## Verification

| Check | Result |
|---|---|
| Focused unit tests for the changed classes | 281 tests, 0 failures |
| `SessionProfilesSignOutTest` before the 3.6 change | Failed, stack below |
| `SessionProfilesSignOutTest` after the change | `OK (1 test)` |
| `KeystoreVaultTest` on the emulator's Android Keystore | `OK (2 tests)` |
| App start on the emulator with the new build | Process alive, no `FATAL EXCEPTION` line |
| Fast checks | `python scripts/validate.py --profile fast --quiet`: `fast: PASS` |

The first focused run had 2 failures out of 281: two older tests expected one read and one time limit where the retry now makes two. Their expected values were changed to match decision D6.

## Rules and tests

| Rule | Test |
|---|---|
| An unrecorded pause reads "Sign-in paused" and is still skipped | `PagePausesTest`, `DashboardViewModelTest` |
| Each D5 limit | `HeldBalancesTest` |
| A held value survives a new `SyncManager` instance | `SyncManagerTest.aLargeDropIsAppliedByALaterRunEvenAfterTheAppRestarted` |
| One read-only retry; none after a password or during a code wait; a cancel wins | `SyncManagerTest` |
| The password is asked for at most once per run | `SyncManagerBackgroundSignInTest.aBackgroundSignInThatTimesOutAsksForThePasswordOnlyOnce` |
| Each vault error class, and start-up with every one of them | `FileCredentialVaultTest` |
| A pause set while the key store fails still blocks after it recovers | `FileCredentialVaultTest` |
| A cancelled program is not in the opening summary | `SyncManagerTest.onlyProgramsWhoseRefreshFinishedAreReportedAsFinished` |

## Sign-out crash before the fix

```text
java.lang.NullPointerException: Attempt to read from field 'java.lang.String WV.KI.b' on a null object reference in method 'java.lang.String WV.NR.getName()'
  at androidx.webkit.internal.ProfileStoreImpl.getProfile
  at WebViewProfileBackend.clearProfileData(SessionProfiles.kt:100)
```

`getProfile` itself throws for a profile that was never created, so the existing null check never ran.

## Not exercised

- The passing key store errors come from a fake key store; a real outage cannot be produced on demand.
- No program is signed in on the emulator, so the retry and the held balance were not seen on a live site.

## Cuts

None. The retry needed no `SyncLanes` change.
