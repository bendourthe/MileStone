# Phase 7 Evidence: Retry Dialog and Browser Swipes

Plan: [v0.9.0-sign-in-robustness.md](../../plans/v0.9.0-sign-in-robustness.md), Phase 7 (T026 to T028).

## Verification

| Check | Command | Result |
|---|---|---|
| JVM full suite | `.\gradlew.bat -q testDebugUnitTest` | 1,121 tests, 0 failures |
| JVM focused | `--tests` `SwipeTrackerTest`, `BridgeSession*`, `DashboardScreenTest`, `DashboardViewModelTest`, `SignInViewModelTest` | 80 tests, 0 failures |
| Emulator swipes | `.\gradlew.bat :app:connectedDebugAndroidTest -P...class=com.bendourthe.milestone.ui.auth.SwipeNavigationTest` on `emulator-5554` | 3 tests, 0 failures |
| Lint and builds | `.\gradlew.bat -q lintDebug assembleDebug compileDebugAndroidTestKotlin` | exit 0, 0 error-level lint findings |
| Fast profile | `python scripts/validate.py --profile fast --quiet` | PASS (after `build_handbooks.py`) |

## Stability gate

| Gate case | Test |
|---|---|
| `SignInUnfinished`, `Timeout`, `ChallengeShown`, `CodeMissing`, `CodeRejected`, `VerificationRequired`, `UnknownStep`, and `Interrupted` show Retry and no red text; each dialog's second line matches its Continue; Cancel changes nothing | `DashboardScreenTest.everySignInStopAndTimeoutShowsRetryWhoseDialogSaysWhatContinueDoes` (every case: the chip label is absent; the title, body, and second line are shown; Cancel reports nothing; Continue reports the reason's action) |
| `PasswordRefused` keeps its password prompt | `aRefusedPasswordKeepsItsChipThatOpensSignInAndLongPressExplains` |
| Retry gives way to "Signing in..." while the program syncs | `retryIsReplacedBySigningInWhileTheProgramSyncs` (the dialog also does not come back when the sync ends) |
| The texted-code suggestion | `retrySuggestsTextReadingOnlyWhenTheProgramTextsCodesAndReadingIsOff` |
| Continue after a timeout reads without signing in | `SyncManagerTest.retryAfterATimeoutReadsAgainWithoutSigningIn` |
| Swipe moves back only when `canGoBack` and forward only when `canGoForward` | `SwipeNavigationTest.aRightSwipeMovesBackAndALeftSwipeMovesForwardOnlyAfterBack` (emulator); `SwipeTrackerTest.forwardNeedsHistoryAheadAndBackNeedsHistoryBehind` |
| A horizontal slider on the page still works | `SwipeNavigationTest.aSwipeOnTheSliderMovesTheSliderNotThePage`: the slider value changed and the page stayed |
| Swipes do nothing while a challenge is shown | `SwipeNavigationTest.swipesDoNothingWhileARobotCheckIsShown`; `SwipeTrackerTest.swipesDoNothingWhileARobotCheckIsShown`; `BridgeSessionVerificationTest.aRobotCheckTurnsSwipesOffUntilTheNextPageOrAHistoryMove` |
| The system edge gesture stays Back; short or vertical drags do nothing; a page that can still scroll keeps the drag | `SwipeTrackerTest` (7 cases) |

## Functional exercise (gate 5)

- **Swipes:** a real WebView in `SwipeNavigation`, driven by Compose touch injection on the emulator:
  - A right swipe on page two moved back to page one, and a left swipe then moved forward.
  - A left swipe with no history ahead stayed on page two.
  - A swipe that started on the slider moved the slider and stayed on the page.
- **Screenshots:** rendered on the emulator, pulled, and inspected. The capture test was temporary and deleted afterwards.
  - Tile with Retry (World of Hyatt, `ChallengeShown`): the first capture used an outlined button whose label measured 3.0:1 against the tile, below WCAG AA (4.5:1). Retry now uses the filled tonal style of "Approve sign-in", and its label measures 8.35:1. The tile title measures 5.02:1.
  - The `ChallengeShown` dialog: title "Automatic sign-in failed", body "You may need to sign in manually.", second line "The site showed a robot check. Continue opens the sign-in page.", then Cancel and Continue. The text wraps cleanly and nothing is clipped.
