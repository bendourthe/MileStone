# Sign-In Recovery

## Step Detection

MileStone first reads the existing session. If sign-in is required, its bridge uses visible fields, accessible control roles, form ownership and verification headings to select a supported step. A timeout is a deadline, not evidence that a particular sign-in method failed. A code-only page can belong to a resumed session and does not require a password submission in the current bridge session.

| Observed step | Behavior | User involvement |
| --- | --- | --- |
| Existing session shows its balance | Save the verified read | None |
| Username or member identity comes before password | Fill the recognized identity fields, then detect the next step | Unknown fields remain unresolved |
| Password form | Submit once through the recognized form control | An explicit issuer refusal stops automatic password attempts |
| One text-delivery choice | With text-reading permission, follow the choice and its rendered send control; otherwise request user verification | Multiple destinations require a choice by the user |
| Verification-code field | Detect the field independently of text-reading permission; use one authorized matching text code when permission is enabled | Otherwise show that a texted code is needed |
| Several verification methods offered | Choose by the method router below; never a method with several destinations | Only when no allowed method remains |
| App approval | Wait up to 2 minutes without clicking, only when the user is present or the site pushed by itself | Approve in the issuer's app |
| Robot check (CAPTCHA) | Stop at once and pause automatic sign-in for the program | Retry opens the sign-in page |
| Unrecognized form or page | Preserve saved data and report the unresolved sign-in | Inspect the actual page; do not repeatedly submit the password |

## Form Readiness

A recognized username-first page can report that sign-in is required without typing or clicking during a session read. A newsletter or search field alone is insufficient. Saved credentials are filled only with the existing native permission. The current page run waits for valid fields, completed validation, a non-busy form and an enabled submit control before one submission. Navigation or replacement cancels a pending action. Identity fields use their native HTML text type, including blank or unknown type attributes that the browser treats as text. Password-form identity candidates must belong to the same form; a uniquely identified membership field can follow the password in document order. A fixed post-fill delay does not establish readiness, and an unresolved form remains unqualified rather than receiving repeated password submissions.

## Limits and Diagnostics

Only active source work consumes its existing source deadline; queue waiting does not become a false issuer timeout. Each loaded or navigated page receives the actual remaining source budget, with the existing native-event delivery margin. Loading does not restart a full page window. A failed read or network request does not by itself prove that credentials are needed. Manual, scheduled and startup refreshes do not silently restart the whole authentication attempt. A session read that times out is read once more in the same run, with its own 30-second budget. That second read cannot sign in, and there is none when the run already started a sign-in or read the saved password; when it lands signed out, a program with a saved sign-in keeps the timeout and its Retry, no password is typed in that refresh (the Offers page included), and the next refresh signs in. The tile says signed out when no sign-in is saved, or when the user's own Retry ends this way. A program's existing data stays when the read does not finish. Password refusals stop saved-password attempts immediately, and repeated unfinished attempts stop automatic attempts until the owner requests another try. These limits do not establish issuer coverage. Logs record only program/host names, fixed step names and structural counts, never field values, codes, cookies or account balances. Debug diagnostics distinguish fixed prepared field roles from an acknowledged submission and report only whether the saved username, password and surname are present. Prepared roles do not establish that a password was submitted.

A future issuer layout change must be tied to an observed step and a boundary regression before it is called repaired. Synthetic WebView tests establish the behavior of the covered structures, not live issuer acceptance. Capture already saved evidence first; request a new manual capture only when the required structure is absent and explain exactly what it adds.

## Current Qualification

Local fixtures establish only the structures they exercise. Candidate-specific installed outcomes and remaining failures belong in the [v0.6 evidence](../archives/v0/v0.6/development/planning/offers-and-sign-in-corrections-20261126.md); a successful build or synthetic fixture does not qualify a live issuer. Chase Offers reuses uniquely matching Benefits cards through complete same-connection inventories and the card catalog. No card is created or merged by that association, and names or endings alone do not establish a match. Ambiguous identities remain unresolved.


## Flow Update Recovery

An unfinished saved sign-in stopped by an older flow revision receives one recovery after the flow changes. Opening MileStone prepares that release, and the next scheduled or manual run uses it; a persisted revision marker prevents a repeated release, including after cancellation or storage failure. Explicit password refusal is never cleared by this recovery. Known unfinished accounts enter saved sign-in directly instead of waiting through an old-session read; other accounts may still reuse their current session. Only the released older unfinished stops get that one recovery; password-refusal stops and unrelated programs receive no such exception. A manual Refresh continues to use the same authentication flow. Live success and timing must be measured separately from local tests.


## Opening the App

Opening MileStone signs in to nothing and retries nothing ([ADR-0013](../decisions/0013-refresh-on-schedule-or-request.md)). It contacts an issuer only for one catch-up per schedule period, when that period's scheduled refresh did not run, or Android ended the app before it finished; the catch-up is that scheduled refresh, run in the keep-alive service, and it never signs in to a program paused after a refused password. A successful snapshot at or after the selected schedule boundary is current. A background reader finding an expired session preserves the saved data and its existing status; it does not manufacture a sign-in issue. Its observed session expiry still lets the next scheduled or explicit refresh sign in without repeating the signed-out read. Explicit manual refresh bypasses freshness and backoff selection. An idle program shows no green connection label merely because other programs are recovering. Password refusal, ambiguous verification and saved-sign-in stops retain their independent protections. An unchanged post-password page receives no extra full waiting windows; a real navigation or an authorized code wait is handled by its existing state.


## Offers Session Checks

Every independent Chase Offers refresh verifies the actual current session through the existing read-only path, even when cached reward data is current. It joins active program or Offers work instead of creating duplicate discovery. A successful ordinary program refresh already supplies discovery; a keep-alive checks only the session. A definitive signed-out result can enter the existing serialized saved-sign-in flow, subject to permission, password-refusal and cooldown protections. Network errors, missing data or elapsed time do not authorize password submission. A session check is not cached for the whole process because an issuer session can expire between requests.

## Hyatt Password Entry

For saved-password sign-in, Hyatt uses its published [traditional form](https://www.hyatt.com/en-US/member/sign-in/traditional) and the existing account dashboard as the same-issuer return page. The required surname remains part of the saved sign-in. Email-link, passkey or additional verification may still require the user; the password route does not authorize bypassing an issuer challenge. Synthetic route qualification and live issuer acceptance are separate evidence.


## Manual Sign-In

In the normal app, Sign in myself opens the issuer page without looking up or filling the saved password. Existing permission to read one matching texted code remains available. A manual Refresh still uses the automatic refresh flow; it is distinct from choosing manual sign-in. Capture retains its existing visible saved-sign-in behavior.

## Text Messages

MileStone receives authorized text codes in memory and does not log or store message bodies. It cannot delete a message from the system SMS store with receive permission: [Android restricts provider writes to the default SMS app](https://developer.android.com/reference/android/provider/Telephony). MileStone does not request that role.

While a MileStone refresh is signing in to a program, from the start of that sign-in to its end, a code text naming that program gets one silent "Sign-in codes" notification, "MileStone requested this <program> code", with its time, so the text is not mistaken for someone else signing in (owner rule 2026-12-21). Outside MileStone's own sign-ins nothing is announced: session reads, the owner's own sign-in window and any sign-in elsewhere, such as the owner on a computer, produce no notification. A text counts when it reads as a code (the same wording and digit rules as code reading) and names the program as a whole word, also for programs with text-code reading off; the code and the text are never kept. `SignInActivity` holds, in memory only, the programs being signed in to right now. The notification is private on the lock screen. An earlier version judged every code text and labeled the owner's own computer sign-in to Chase as MileStone's; it was replaced the same day. Android lists text conversations above other apps' notifications, and only the default SMS app can silence or delete a text; Google Messages can delete one-time codes after 24 hours in its own settings.


## Existing Text-Code Settings

For an existing saved program, its three-dot menu includes Automatic sign-in. The dialog can change text-code reading without asking for the saved username, password or surname again. Enabling it requests Android RECEIVE_SMS only when needed. A text-only setting change does not request notifications or battery exemptions, replace credentials, or clear a stopped-sign-in state. An unblocked saved sign-in resumes once after enabling text reading. Change saved sign-in remains available for replacing credentials explicitly.

The shared verifier recognizes pre-password Confirm it's you, verification and identity-confirmation headings. A single text-code method can continue under the existing text-reading grant. Set up email is a security-setting change and remains a user step. Emailed codes are not read (ADR-0012, decision 6.1), and MileStone never approves anything in another app; an app approval is the user's one tap. An unrecognized future step remains unresolved until its behavior is qualified. Program text keywords are issuer-bound, including Alaska and Atmos aliases; this does not establish every live issuer message format.

A KEEP_ALIVE read that returns an unrecognized page without usable data preserves the existing status and error, just like a quiet timeout or parse miss. Manual refresh continues to report such a failure. This prevents a background miss from manufacturing a new sign-in warning; it does not clear an older failure without successful evidence.

## Verification Methods and Fallback

The page script lists every method a verification page offers, after the page settles, and reports a code sent, an approval pending, an unknown step or a robot check. The router tries the program's last successful method, then a texted code, then app approval when the user is present; emailed codes are not read. Voice calls, authenticator apps and passkeys are never chosen. At most 3 methods per sign-in, each once, and at most 2 presses of the site's own "another way" control; browser back is never used. A choice is clicked by name and inventory id after the page classifies the control again, and controls labelled "not me", "report", "lock", "freeze", "recover", "reset" or "cancel" are never pressed. A texted code waits 60 s when another method remains and 120 s when it is the last; an approval waits 120 s. A sign-in has 180 s of active page work; code and approval waits pause that clock, and a 6-minute cap covers the whole sign-in. Full rules: [ADR-0012](../decisions/0012-background-sign-in-and-method-fallback.md).

## Refusals and Robot Checks

A refused password, a rejected code or a robot check pauses automatic sign-in for the program; an unfinished sign-in pauses on its third stop in a row. A refusal counts when an accessible error marker, or a short plain text saying the sign-in details were wrong, appeared or changed after the password was typed; standing text never counts. A stopped sign-in is delivered within 3 s even when the page stops answering, so a refusal never becomes a retryable timeout. A robot check is never solved; Kasada and a silent Turnstile cannot be seen by the page (a known gap).

A pause is lifted only by the user: Refresh on the Programs page or on the program's tile lifts every pause. A Benefits or Offers refresh lifts other pauses but skips a program paused after a refused password and shows "Sign-in paused: password refused. Refresh from Programs or update the password." ([ADR-0013](../decisions/0013-refresh-on-schedule-or-request.md)).

A pause recorded before v0.9.0 has no stored reason. It keeps the protection of a refused password, but the tile and the notice say only "Sign-in paused", because the reason is not known.

## Saved Sign-In Storage Failures

Each saved sign-in is one sealed file, opened with a key in the Android Keystore. A failure to open it never stops MileStone from starting, and what happens to the file depends on the failure:

| Failure | File | What the user sees |
| --- | --- | --- |
| Damaged file | Deleted, for that program only | "Sign-in needed" once the session ends |
| The key store does not answer, or an unknown error | Kept and tried again later | "Saved sign-in unavailable" when a refresh needed it |
| The key is gone for good | Every sealed file and the key are deleted | "Save sign-in again" on each affected tile |
| The file opens but its content is not understood | Set aside, never deleted by the app until sign-out, removal or a new save | "Save sign-in again" |

"Saved sign-in unavailable" is not a sign-in stop: nothing was typed, and the usual waiting time between attempts applies. A pause is also written as a plain `<program>.stopped` file next to the sealed one, which needs no key, so a refused password stays paused even when the key store fails at that moment. A new key is never created while sealed files exist, except when the user saves a sign-in after the old key was lost.

## Large Balance Drops

A read of 0, or one more than 90 percent below the saved balance, is held instead of shown. A later refresh run that reads the same value, at least 1 hour and at most 7 days after the first, applies it, and the tile says "Balance re-checked and updated" for 24 hours. A read of 0 is never applied by itself; a sign-in the user starts applies any value. Rules and limits: [ADR-0014](../decisions/0014-large-balance-drop.md).

## App Approval and Presence

A program is present for 2 minutes after the user taps Approve sign-in on its tile, or taps Retry, then Continue, for a sign-in that tries once more. Opening the app never counts. A push uses up the tap; at most 1 push per program per 10 minutes and 3 per local day, stored with the account. While waiting, the tile reads "Approve in your <app> app" with Cancel, and the sign-in runs on a display a service owns, so it survives MileStone leaving the screen.

## Background Re-Sign-In

The 15-minute keep-alive signs a program in again when its own read lands on the sign-in page, once per session end, at most 3 times per program per local day, never between 22:00 and 07:00, and only in the first 20 minutes of a run. It never chooses app approval and never lifts a pause; a site that pushes an approval by itself is waited for quietly. An attempt cut off by the system is not tried again for that session end. Keep-alive results stay off the tiles (they are written to the diagnostics file only), except the sign-in stop that paused automatic sign-in, which only the user can lift ([ADR-0012](../decisions/0012-background-sign-in-and-method-fallback.md), 2026-12-18). A sign-in error shown after the submit got HTTP 403 or 429 counts as unfinished, not as a refused password. A user Refresh, Approve sign-in or app open during a background sign-in that already sent the password joins it, so the password is sent once.

## Sign-In Lanes

Session reads, sign-ins and long reads (Benefits, Offers, card inventory, one card) have separate lanes of 2 slots each, so a long read never holds up a balance read or a sign-in. Background sign-ins use at most one sign-in slot, leaving one for a sign-in the user starts; tap-free programs go before one that last needed approval. A queued sign-in shows "Waiting to sign in". Each step logs `wait=<ms> work=<ms>`, and its budget starts after admission.

## Retry Dialog

A timeout or a stopped sign-in other than a refused password shows Retry on the tile. The dialog, "Automatic sign-in failed", says what Continue does: a timeout reads again without signing in; an unfinished sign-in, a missing code, a verification step or an interrupted attempt signs in once with the user present, then opens the sign-in page; a robot check, changed steps or a rejected code open the sign-in page. A refused password keeps its chip, which asks for the password.

## Browser Swipes

In the sign-in browser, a horizontal swipe past the page edge moves back, and forward only after going back. The system edge gesture stays Back, a swipe that starts on the page's own slider or sideways-scrolling area belongs to the page, and swipes are off while a robot check shows. A history move resets the session's sign-in flags, so the page reached that way is handled fresh.
