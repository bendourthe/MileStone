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
| App approval, email verification or an ambiguous method choice | Report verification needed; do not guess a destination or approval | Open Sign in and complete the issuer step |
| Unrecognized form or page | Preserve saved data and report the unresolved sign-in | Inspect the actual page; do not repeatedly submit the password |

## Form Readiness

A recognized username-first page can report that sign-in is required without typing or clicking during a session read. A newsletter or search field alone is insufficient. Saved credentials are filled only with the existing native permission. The current page run waits for valid fields, completed validation, a non-busy form and an enabled submit control before one submission. Navigation or replacement cancels a pending action. Identity fields use their native HTML text type, including blank or unknown type attributes that the browser treats as text. Password-form identity candidates must belong to the same form; a uniquely identified membership field can follow the password in document order. A fixed post-fill delay does not establish readiness, and an unresolved form remains unqualified rather than receiving repeated password submissions.

## Limits and Diagnostics

Only active source work consumes its existing source deadline; queue waiting does not become a false issuer timeout. Each loaded or navigated page receives the actual remaining source budget, with the existing native-event delivery margin. Loading does not restart a full page window. A failed read or network request does not by itself prove that credentials are needed. Manual, scheduled and startup refreshes do not silently restart the whole authentication attempt. A program's existing data stays when the read does not finish. Password refusals stop saved-password attempts immediately, and repeated unfinished attempts stop automatic attempts until the owner requests another try. These limits do not establish issuer coverage. Logs record only program/host names, fixed step names and structural counts, never field values, codes, cookies or account balances. Debug diagnostics distinguish fixed prepared field roles from an acknowledged submission and report only whether the saved username, password and surname are present. Prepared roles do not establish that a password was submitted.

A future issuer layout change must be tied to an observed step and a boundary regression before it is called repaired. Synthetic WebView tests establish the behavior of the covered structures, not live issuer acceptance. Capture already saved evidence first; request a new manual capture only when the required structure is absent and explain exactly what it adds.

## Current Qualification

Local fixtures establish only the structures they exercise. Candidate-specific installed outcomes and remaining failures belong in the [v0.6 evidence](../archives/v0/v0.6/development/planning/offers-and-sign-in-corrections-20261126.md); a successful build or synthetic fixture does not qualify a live issuer. Chase Offers reuses uniquely matching Benefits cards through complete same-connection inventories and the card catalog. No card is created or merged by that association, and names or endings alone do not establish a match. Ambiguous identities remain unresolved.


## Flow Update Recovery

An unfinished saved sign-in stopped by an older flow revision receives one recovery after the flow changes. A persisted revision marker prevents repeated attempts on every opening, including after cancellation or storage failure. Explicit password refusal is never cleared by this recovery. Known unfinished accounts enter saved sign-in directly instead of waiting through an old-session read; other accounts may still reuse their current session. The returned set of actually released older unfinished stops supplies that opening's single recovery admission; password-refusal stops and unrelated programs receive no such exception. A manual Refresh continues to use the same authentication flow. Live success and timing must be measured separately from local tests.


## Startup Selection

A successful snapshot at or after the selected schedule boundary is current. Opening MileStone skips current connected programs and refreshes due data or a genuine visible issue, subject to the existing failed-attempt backoff. A background reader finding an expired session preserves the saved data and its existing status; it does not manufacture a startup sign-in issue. Its observed session expiry still lets the next due or explicit refresh sign in without repeating the signed-out read. Foreground work starts only when the activity is resumed and the device is unlocked, once per visible visit. A qualified flow update can grant one turn to an older unfinished state, including an unblocked state whose earlier update turn was interrupted; later openings use ordinary backoff again. Explicit manual refresh bypasses freshness/backoff selection. An idle program shows no green connection label merely because other programs are recovering. Password refusal, ambiguous verification and saved-sign-in stops retain their independent protections. An unchanged post-password page receives no extra full waiting windows; a real navigation or an authorized code wait is handled by its existing state.


## Offers Session Checks

Every independent Chase Offers refresh verifies the actual current session through the existing read-only path, even when cached reward data is current. It joins active program or Offers work instead of creating duplicate discovery. A successful ordinary program refresh already supplies discovery; a keep-alive checks only the session. A definitive signed-out result can enter the existing serialized saved-sign-in flow, subject to permission, password-refusal and cooldown protections. Network errors, missing data or elapsed time do not authorize password submission. A session check is not cached for the whole process because an issuer session can expire between requests.

## Hyatt Password Entry

For saved-password sign-in, Hyatt uses its published [traditional form](https://www.hyatt.com/en-US/member/sign-in/traditional) and the existing account dashboard as the same-issuer return page. The required surname remains part of the saved sign-in. Email-link, passkey or additional verification may still require the user; the password route does not authorize bypassing an issuer challenge. Synthetic route qualification and live issuer acceptance are separate evidence.


## Manual Sign-In

In the normal app, Sign in myself opens the issuer page without looking up or filling the saved password. Existing permission to read one matching texted code remains available. A manual Refresh still uses the automatic refresh flow; it is distinct from choosing manual sign-in. Capture retains its existing visible saved-sign-in behavior.

## Text Messages

MileStone receives authorized text codes in memory and does not log or store message bodies. It cannot delete a message from the system SMS store with receive permission: [Android restricts provider writes to the default SMS app](https://developer.android.com/reference/android/provider/Telephony). MileStone does not request that role.


## Existing Text-Code Settings

For an existing saved program, its three-dot menu includes Automatic sign-in. The dialog can change text-code reading without asking for the saved username, password or surname again. Enabling it requests Android RECEIVE_SMS only when needed. A text-only setting change does not request notifications or battery exemptions, replace credentials, or clear a stopped-sign-in state. An unblocked saved sign-in resumes once after enabling text reading. Change saved sign-in remains available for replacing credentials explicitly.

The shared verifier recognizes pre-password Confirm it's you, verification and identity-confirmation headings. A single text-code method can continue under the existing text-reading grant. Set up email is a security-setting change and remains a user step. Email retrieval and app approvals have no automatic integration here; the app must surface those methods rather than silently setting up an address or approving another app. An unrecognized future step remains unresolved until its behavior is qualified. Program text keywords are issuer-bound, including Alaska and Atmos aliases; this does not establish every live issuer message format.

A KEEP_ALIVE read that returns an unrecognized page without usable data preserves the existing status and error, just like a quiet timeout or parse miss. Manual refresh continues to report such a failure. This prevents a background miss from manufacturing a new sign-in warning; it does not clear an older failure without successful evidence.
