# Phase 2 Evidence: Test Reliability

Plan: `docs/releases/v0/v0.11/plans/v0.11.0-gap-cleanup-and-fixes.md`, Phase 2 (T003 to T006). Emulator: `emulator-5554` (`milestone_api36`). Raw outputs stay on the build machine in the ignored `runs/` folder; the numbers below are taken from them.

## Verification

| Check | Result |
|---|---|
| `CardLibraryViewModelTest` in a loop | 20 of 20 runs passed |
| Full unit suite, three runs | 3 of 3: 1,216 tests, 0 failures, no `Dispatchers.Main is used concurrently` |
| `ChaseOffersSourceTest` as the first class after a cold boot | 3 of 3: `OK (19 tests)` each time |
| `SwipeNavigationTest` with the 20 s limit | `OK (3 tests)`; slowest logged step 2.756 s |
| Deliberately failing test through `run-instrumented.ps1` | exit 1; `instrument.txt` holds the stack, `logcat.txt` and `device-report.tar` saved; test removed afterwards |
| Fast checks | `python scripts/validate.py --profile fast --quiet`: `fast: PASS` |

## First Chase test timing

Seconds from the first test's start, from logcat:

| Run | Connections line | Card list (`accounts=2`) |
|---|---|---|
| Before the warm-up | 6.9 | 10.1 |
| After, cold boot 1 | 3.9 | 5.5 |
| After, cold boot 2 | 3.2 | 6.7 |
| After, cold boot 3 | 5.9 | 8.4 |

The "before" figure is one run, so the gain is an indication, not a benchmark. The 23-second start of the original report did not come back in either state.

## Runs that did not count

Two cold runs ended with `Process crashed`: one before the change, one after. In both, the tests started while the emulator was still busy after its boot (load average 28 in the second). The counted runs waited until the load average fell below 6, which took 266 to 479 s, so each class was the first test work after its boot but not the first command.

## Swipe limit

The limit is 20 s, three times the slowest passing CI case (6.662 s, `docs/releases/v0/v0.11/development/planning/ci-test-durations-20261222.csv`). MT-3 stays open until a full CI run passes with it.

## Compose threading failure

No saved failure holds the `SnapshotStateObserver` stack, so no test was changed. MT-1 stays open and points to the helper.

## Cuts

None.
