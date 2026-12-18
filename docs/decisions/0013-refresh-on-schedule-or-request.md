# ADR-0013: Refresh on Schedule or Request

- **Status**: Accepted
- **Date**: 2026-12-16
- **Template**: MADR
- **Origin**: owner decisions D1 to D5 of 2026-12-12 after testing v0.7.0 (v0.10.0 refresh plan)
- **Supersedes**: in [ADR-0005](0005-sign-in-only-on-open-with-stop-reasons.md):
  - the requirement that MileStone connect when the app is opened;
  - the chosen option's "sign-in runs when the app is opened afresh";
  - the outcome bullet that each time MileStone comes on screen it refreshes every program;
  - the 2026-11-11 rule that opening MileStone refreshes a program not updated or tried since the scheduled time.
- **Superseded by**: -

## Context and Problem Statement

Opening MileStone refreshed every due program and retried every failed one, so each open could take minutes and contact every issuer. A refresh started from one page (Programs, Benefits or Offers) also did other pages' work. The owner wants an open to show the stored data at once, and each refresh to do only what was asked.

## Decision Drivers

- Opening the app has no delay and contacts no issuer.
- Data still stays current: the scheduled refresh runs whether or not the app is opened.
- A refused password is never typed again by a scheduled run or a catch-up.
- The sign-in rules of [ADR-0012](0012-background-sign-in-and-method-fallback.md), including the keep-alive's one sign-in per session end, are unchanged.

## Considered Options

1. **Refresh on schedule or request, with one catch-up per period (chosen).** Pros: instant opens; a missed scheduled refresh still happens once. Cons: a balance can be up to one period old until the user refreshes.
2. **Keep the per-program check on each open (2026-11-11 rule).** Cons: opens stay slow and contact issuers.
3. **No catch-up.** Cons: a phone that missed the alarm (off, or battery-restricted) would never refresh by itself.

## Decision Outcome

Chosen: option 1.

- **App open (D1)**: opening MileStone does only local work: the benefit-reminder check, the saved sign-in vault, the sign-in flow-update release (applied to the next scheduled or manual run), and the debug coverage log. It contacts no issuer, except one catch-up per schedule period when that period's scheduled refresh did not run.
  - The catch-up is a scheduled refresh in the keep-alive service, so leaving the app does not cancel it.
  - The "Refresh offers on open" setting is removed.
  - The open summary names only programs a catch-up refreshed.
- **One run per period**: a single stored claim (`SyncRunLog`) decides whether a schedule period's scheduled refresh ran, and the first caller wins: the alarm, its retry, or the catch-up.
  - A first run after an upgrade, with no stored claim, counts as claimed when every account was already tried in the period.
  - A claim later than the current time (clock moved back) counts as claimed.
  - A claim that cannot be written starts no run.
  - This replaces the 2026-11-11 per-program check on each open with one catch-up per period for the whole app.
- **The scheduled run finishes its work**: it returns only after every program's balance, Benefits and Offers work ends, each bounded by its own budget, so the keep-alive service releases its WebView last.
  - Its balance and Benefits work runs on the service's display, so leaving the app does not cancel it.
  - An automatic run never starts a second Offers pass beside the user's own Offers refresh.
- **Page scope (D2, Phase 2 of the plan)**: a manual page refresh updates only that page's data and keeps running after the user leaves the app. After a forced stop, the next open asks whether to continue or start over, and connects only after the user chooses.
  - Two pages share one sign-in per program; Stop on a page cancels that sign-in only when no other running page holds it.
  - A refresh continues from the first unfinished program: a Benefits or Offers read covers all of a program's cards at once.
  - Each service owns the jobs it keeps through an activity stop, so ending a page refresh never cancels the catch-up's work.
- **Balances during Benefits or Offers (D3)**: a balance read by such a refresh's sign-in is saved, and a failed sign-in may set the Programs tile to an error.
- **Safety**: a scheduled run or catch-up never signs in to a program whose saved sign-in is paused after a refused password. Benefits and Offers refreshes never lift such a pause.
- **Retired**: the `ON_START` refresh reason, the app-open Offers pass, the open-time selection rules, and the "recovering on open" state.

## Consequences

**Positive**

- Opening MileStone is instant and contacts no issuer in the usual case.
- A missed scheduled refresh still runs once, in the background.

**Negative**

- A balance can be up to one schedule period old (a day, a week or a month, by the setting) until the user refreshes.
- An Offers read started by a catch-up that the user then leaves can be cut off; it is marked interrupted and resumes at the next run.

## Clarifications

### 2026-12-17: Finished Runs and Automatic Offers

- **A period counts as run when its run ends**: the claim is stored when the run starts, and the run records its end, including a cancelled end, while the app process lives.
  - A claim with no recorded end means Android ended the process mid-run. The next caller (the alarm's retry or the app-open catch-up) runs the period once.
  - While a scheduled run is active in the process, every other caller starts nothing; MileStone runs in one process, so this check is in memory.
  - This replaces a time limit: a run's length varies with card count, and only a lost process leaves an unfinished claim.
- **Automatic Offers work keeps the run's window**: a scheduled run on a service window starts its Offers reads, the Offers pass after a card inventory, and the restart of interrupted Benefits and Offers reads on that window. Leaving MileStone no longer cuts them off, so the second negative consequence above no longer applies.
  - Only the user's Offers page pass shows the Offers summary; an Offers refresh asked during an automatic read runs its own pass after it.

### 2026-12-18: Offers Only on the Offers Page

- **Owner decision**: offers appear on the Offers page only; the Benefits page drops its `Merchant offers` category.
- **What reads offers**: an Offers page refresh, a card-match refresh and the scheduled refresh. Adding a program (a sign-in through Add program or the sign-in browser) now reads the balance and the benefits only, so a new program is ready sooner; its offers arrive with the next Offers refresh or the scheduled refresh. A Benefits refresh already read no offers.
