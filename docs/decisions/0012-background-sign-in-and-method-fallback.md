# ADR-0012: Background Sign-In and Verification Method Fallback

- **Status**: Accepted
- **Date**: 2026-12-16
- **Template**: MADR
- **Origin**: owner requirement of 2026-12-13 (no manual sign-in steps except an app-only approval tap) and the v0.9.0 sign-in robustness plan, owner decisions D1 to D9 of 2026-12-15
- **Supersedes**: in [ADR-0005](0005-sign-in-only-on-open-with-stop-reasons.md), the decision driver "No password is typed while the user is away from the app", the outcome bullet "The keep-alive never types a password", and the 2026-11-11 sentence "The keep-alive never reaches the sign-in step"
- **Superseded by**: -

## Context and Problem Statement

Under ADR-0005 a session that ended while MileStone was closed waited for the next open, and every open after such an end signed in again. Amex stopped at its second verification step on some refreshes, because the hidden sign-in pressed the first offered method and never tried another. Several sites offer a texted code, an emailed code, or an approval in the issuer's app, sometimes on one page with a "try another way" link. A user who must open the issuer's site, choose a method, and type a code gains nothing from MileStone.

The owner's requirement is that no sign-in step is left to the user except one tap that approves a sign-in inside the issuer's own app, and that MileStone keeps sessions alive while the phone is idle without locking accounts, raising fraud flags, or meeting robot checks.

## Decision Drivers

- A refused password is never typed again automatically, so the account cannot be locked.
- MileStone never approves anything in another app and never solves a robot check.
- An app approval push reaches the phone only when the user asked for it, so a push the user did not start is never something to approve by habit.
- Background sign-ins stay rare: once per session end, a few per day, never at night.
- Credentials, codes, cookies, and page content never leave the phone, the logs, or the repository.

## Considered Options

1. **Code-free background re-sign-in with method fallback, app approval only after a tap (chosen).** Pros: most session ends heal while the phone is idle; a missing text falls back to another offered method; the user taps only to approve. Cons: a password is typed while the user is away; a site that pushes an approval by itself can push at that time.
2. **Keep ADR-0005: sign in only when the app opens.** Cons: every open after a session end waits on a sign-in, and a second step the script does not handle stays manual.
3. **Background re-sign-in including app approval.** Cons: pushes arrive with nobody waiting, which trains the user to approve prompts they did not start. Rejected.

## Decision Outcome

Chosen: option 1.

### Verification methods (D2, D7)

- The page script lists every method a verification page offers and reports a code sent, an approval pending, an unknown step, or a robot check, each after the page settles.
- The method router tries, in order: the program's last successful method, a texted code, an emailed code when mail reading is on (it is off, decision 6.1), then app approval. App approval needs presence (below). Voice calls, authenticator apps, and passkeys are never chosen. A method with several destinations is never guessed.
- At most 3 methods per sign-in, each once, and at most 2 presses of the site's own "another way" control. Browser back is never used.
- A choice is clicked by name and inventory id; the page classifies the control again before the click, and only an allowlisted continue control is pressed after a radio choice is confirmed. Controls labelled "not me", "report", "lock", "freeze", "recover", "reset" or "cancel" are never pressed.
- Waits: a texted code 60 s when another method remains, 120 s when it is the last; an emailed code 90 s (unused while mail reading is off); an app approval 120 s. A code counts only from when its method was chosen or the password was sent in this sign-in.
- A sign-in has 180 s of active page work. Each code or approval wait pauses that clock up to its own limit, and a hard cap of 6 minutes covers the whole sign-in.
- Emailed codes are not read (decision 6.1, below). Saved sign-ins never choose an emailed code, and the Automatic sign-in dialog says so.
- Stops: a rejected code, a robot check, or a refused password pauses automatic sign-in for that program; an unfinished sign-in pauses on its third stop in a row; a missing code, an unknown step, or approval needed does not pause.
- A stopped sign-in shows a Retry dialog (D7). Continue depends on the reason: a timeout reads again without signing in; an unfinished sign-in, a missing code, or a verification step signs in once with presence, then opens the browser; a robot check or changed steps open the browser; a refused password asks for the password.

### Robot checks (D6)

- MileStone never solves a robot check. It stops at the first visible challenge and pauses automatic sign-in for that program until the user's Refresh or Retry. Challenges stay rare because of the background limits below, no repeated failed attempts, and "remember this device".
- Kasada challenges and a silent Cloudflare Turnstile cannot be seen by the page and end as a timeout or an unfinished sign-in (known gap DF-42).

### App approval and presence (D5)

- A program is present for 2 minutes after the user taps "Approve sign-in" on its tile, and while a user Refresh joins a background sign-in that already sent the password (below). Opening or resuming the app never counts, and a tap for one program gives no presence to another.
- A push uses up the tap. At most 1 push per program per 10 minutes and 3 per local day; the counts are stored with the account, so a restart does not reset them.
- During the wait the tile reads "Approve in your <app> app" with Cancel, and the sign-in runs on a display a service owns, so it survives MileStone leaving the screen while the user approves.
- When only app approval remains and the user is not present, the sign-in stops as "Approval needed" and the tile offers "Approve sign-in". No notification is posted.

### Background re-sign-in (D3, D4)

- The 15-minute keep-alive may sign in again when its own session read lands on a sign-in page of a program that was connected. A timeout, a network or renderer error, an unknown page, or a balance that has not appeared never opens a sign-in.
- Once per session end: the session store records, for each program, the `connectedAt` of the session whose end was already tried, and the attempt's outcome. The attempt is recorded before the first page loads, so two keep-alive runs cannot both sign in for one session end. A new sign-in starts a new session, which ends the generation.
- At most 3 background sign-ins per program per local day, and none between 22:00 and 07:00 local time. A keep-alive run stops starting new sign-ins 20 minutes after it began, below the foreground-service time limit.
- The background never chooses app approval and never lifts a pause. A program without a usable saved sign-in, or one whose sign-in is paused, is skipped.
- A site that pushes an approval by itself after the password (D4, the owner's choice over the recommended exclusion) stays in background sign-in. The run waits up to 2 minutes without clicking anything, then stops quietly and the tile shows "Approve sign-in". The daily cap and quiet hours bound how often a push can arrive while the user is away.
- An attempt cut off by the system or by the process ending leaves no outcome; the next keep-alive shows "Interrupted" on the tile instead of trying again.
- Timeouts and balances that have not appeared stay quiet on the tile, as before. A sign-in stop from the background shows on the tile with Retry and never posts a notification.
- A user run (Refresh, Approve sign-in) or an app open during a background sign-in that already sent the password joins it instead of cancelling it, so the password is sent once. A joining tap gives the sign-in presence; an app open does not. Before the password is sent, a user run still replaces the keep-alive.

### Sign-in lanes

- Session reads (2 slots), sign-ins (2 slots, of which background sign-ins use at most 1, so one is always free for a sign-in the user started), and long reads for Benefits, Offers, and card inventory (2 slots) run in separate lanes, with a WebView cap equal to their sum. A per-program step lock keeps one program's reads and sign-ins one at a time. Queued user sign-ins go first, then background sign-ins of programs that need no tap, then ones that last needed approval. A queued sign-in shows "Waiting to sign in". Each step logs its wait and its work separately; a step's budget starts after admission.

## Decision 6.1: emailed codes (2026-12-16)

The plan proposed reading emailed codes from the notifications of one mail app the user picks (D2), if Android shows them to an ordinary listener. A temporary probe found that Android 17 on the owner's phone passed a code-like test notification to an ordinary listener without hiding it. The owner keeps mail notifications off and will not turn them on, and none of the owner's programs sent an emailed code, so a listener could never receive one. The listener was not built, and ADR-0004's rejection of reading codes through another app's notifications stands. Known gap DF-44 records what would reopen this.

## Consequences

**Positive**

- A session that ends while the phone is idle usually heals before the next open.
- A missing text or an unavailable method falls back to another offered method without the user.
- The user taps only to approve a push they asked for, or one an issuer sent by itself.

**Negative**

- A saved password is typed while the user is away, up to 3 times per program per day.
- On an issuer that pushes an approval by itself, a push can arrive while the user is away, outside 22:00 to 07:00.
- A robot check, a refused password, or a rejected code still needs the user.

## Risks

| Risk | Likelihood | Impact | Mitigation |
|---|---|---|---|
| An issuer flags repeated background sign-ins | Low | Medium | Once per session end, 3 per day, none at night; a refused password or robot check pauses at once. |
| A push arrives while the user is away and is approved by habit | Low | High | MileStone never chooses app approval in the background; only auto-push sites can push, within the cap and outside quiet hours. |
| Android stops the keep-alive mid sign-in | Medium | Low | The attempt is recorded first, the next run shows "Interrupted", and no second attempt runs for that session end. |

## Clarification (2026-12-18, background results stay off the tiles)

On the owner's phone, Air Canada, Capital One and Amex showed Retry, Hilton showed "Password refused", and Marriott and Chase showed "Site didn't load", although no refresh had run on opening. The diagnostics file showed that the 15-minute keep-alive had written them: background sign-ins that stopped unfinished, page loads that failed, and a Hilton sign-in whose submit got HTTP 403 from a bot check while the same saved password had signed in 48 minutes earlier.

Decision (owner, 2026-12-18): a keep-alive result is written to the diagnostics file only and leaves the tile, its error and its failure count as they were, with one exception: the sign-in stop that paused automatic sign-in (a refused password, a robot check, or the third unfinished stop in a row) shows, because only the user can lift it. A refresh the user starts and the scheduled refresh still show every result. This supersedes, for the keep-alive only, the bullets above that say the tile shows "Approve sign-in" after an expired automatic push, that the next keep-alive shows "Interrupted", and that a background sign-in stop shows with Retry. Unit tests: `aBackgroundPageThatFailsToLoadLeavesTheTileUnchanged`, `aBackgroundSignInThatStopsUnfinishedLeavesTheTileUnchanged`, `aBackgroundSignInThatNeedsAnApprovalLeavesTheTileUnchanged`, `aBackgroundStopThatPausedTheSavedSignInShowsOnTheTile`, `aPageMissOfAnAlreadyPausedProgramStaysQuiet`.

A sign-in error shown after a POST that got HTTP 403 or 429 now counts as unfinished, not refused: the bot check answered, not the password check, so it pauses only after repeated stops. A 401, or a 403 on an image or tracker, leaves a refusal as refused. Unit tests: `anErrorAfterABotCheckRejectedTheSubmitIsUnfinishedNotRefused`, `aBlockBeforeTheSubmitOrOnAGetDoesNotExcuseALaterRefusal`.
