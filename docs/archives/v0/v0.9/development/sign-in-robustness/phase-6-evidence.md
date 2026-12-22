# Phase 6 Evidence: Emailed Codes

Plan: [v0.9.0-sign-in-robustness.md](../../plans/v0.9.0-sign-in-robustness.md), Phase 6 (T023 to T025).

## Decision: email codes

Result: emailed codes are not read. MileStone states the limit, and saved sign-ins never choose an emailed code. This is the plan's HIDDEN branch (6.3). The reason is the owner's mail-notification setting, not Android hiding the content.

Observations on 2026-12-16. The probe recorded only the package and booleans, never text or digits.

| Where | Android | Sender | Probe line |
|---|---|---|---|
| Test emulator `milestone_api36` | 16 | `cmd notification post` from the shell, text "Your verification code is ..." | `pkg=com.android.shell text=true bigText=false textLines=false hiddenPlaceholder=false digitRun=true` |
| Owner's phone (Pixel, by USB) | 17 | same shell test notification | `pkg=com.android.shell text=true bigText=false textLines=false hiddenPlaceholder=false digitRun=true` |
| Owner's phone | 17 | a self-test email to Gmail with a made-up code in its subject | none: Gmail posted no notification |

Per issuer:

| Issuer | Result | Why |
|---|---|---|
| Every program on the owner's phone | NOT_IN_PREVIEW | The owner reports that most programs reach the balance with the password alone (no text, email or push), and none was found to send an emailed code. The owner does not allow email notifications and will not turn them on, so no mail notification ever exists for a listener to read. |

Reading:

- On this phone, Android 17 did not hide a code-like notification from an ordinary listener. That was the shell test; a real issuer's email was not observed.
- A listener reads only notifications that exist. With mail notifications off, the notification-listener route (6.2) can never receive a code on the owner's phone, whatever Android does.
- Building 6.2 would add a notification-access permission and listener with no case it could serve, so it was not built. Known gap DF-44 records what would reopen it.

Probe lifecycle:

- The probe build type and `app/src/probe/` were added for the test and deleted afterwards. They were never committed.
- On the owner's phone, the probe's notification access was revoked and the probe uninstalled (`Success`). The owner's MileStone and capture apps were untouched.
- The probe was also removed from the test emulator.

## Changes (6.3)

- `AutoSignInDialog` states: "MileStone does not read emailed codes, because it could read them only from your mail app's notifications. A site that sends only an emailed code needs you to enter it."
- The dialog's first sentence now matches ADR-0012: "MileStone signs in with it now, and again by itself when the session ends." It used to say only "when you open MileStone".
- `AutoSignInSupport.forProgram` sets `readMail = false` explicitly, so the router never chooses `EMAIL_CODE` and never waits for one as a fallback.

## Verification

| Check | Command | Result |
|---|---|---|
| JVM focused | `.\gradlew.bat -q testDebugUnitTest --tests` (`AutoSignInDialogTest`, `BridgeSession*`, `AutoSignInSupportTest`, `OneTimeCodeInbox*`, `SignInMethodRouterTest`) | 55 tests, 0 failures |
| New tests | `AutoSignInDialogTest.theDialogStatesThatEmailedCodesAreNotRead`, `BridgeSessionVerificationTest.anEmailedCodeIsNeverChosenWhileMailIsNotRead` | pass |
| Real app | debug build on `emulator-5554`: Add program, Delta SkyMiles | the dialog shows the limit and the corrected sentence; the screenshot shows clean wrapping with all buttons visible |
| Probe removed | `git status` after deleting `app/src/probe` and the `probe` build type | no change left from the probe |

## Known gaps

- DF-44 added: emailed sign-in codes are not read.
