# ADR-0014: Large Balance Drop

- **Status**: Accepted
- **Date**: 2026-12-22
- **Template**: MADR
- **Origin**: owner decisions D3 and D5 of 2026-12-22 (v0.11.0 gap cleanup plan), gap G21
- **Supersedes**: -
- **Superseded by**: -

## Context and Problem Statement

A page that has not finished loading can show 0 or a small number where the balance belongs. Since v0.1, a refresh nobody watches refuses a read of 0, or one more than 90 percent below the saved balance, and the tile says "Balance looked wrong". The same rule also refuses a real spend: after an award booking takes 100,000 points down to 4,000, every later refresh is refused until the user signs in by hand.

## Decision Drivers

- A misread must not replace a correct balance, even when the page misreads more than once in a row.
- A real spend should reach the tile without a manual sign-in.
- No balance leaves the phone or enters a log.

## Considered Options

1. **Hold the low read and apply it when a later refresh run reads the same value (chosen).** Pros: a real spend appears by itself within about an hour of refreshes; a one-time misread never does. Cons: the old balance stays on the tile until the second read.
2. **Keep refusing every large drop.** Cons: a real spend always needs a manual sign-in.
3. **Apply at once and offer an undo.** Cons: a misread is shown as fact until the user notices it.

## Decision Outcome

Chosen: option 1. A low read is held, and the saved balance stays. The held value is applied only when all of these are true:

- a new read returns the same value;
- the new read comes from a different refresh run;
- it comes at least 1 hour and at most 7 days after the held read;
- the value is not 0.

Details:

- **Different value**: the new low read replaces the held one and the wait starts again.
- **Early repeat**: the first read's time is kept, so frequent keep-alive reads cannot postpone the confirmation.
- **Older than 7 days**: the held read has expired, and the new one replaces it.
- **Zero**: a read of 0 is held but never applied by itself. A sign-in started by the user applies it.
- **End of a hold**: any read above the threshold, a sign-in started by the user, sign-out and removing the program all clear it.
- **Failure**: a held record that is missing or unreadable counts as none, and a record that cannot be written confirms nothing, so the saved balance stays.
- **Tile**: for 24 hours after a held drop is applied, the tile says "Balance re-checked and updated".

Example with made-up numbers: the saved balance is 100,000. A refresh at 09:00 reads 4,000, which is held. A refresh at 09:15 reads 4,000 and changes nothing. A refresh at 10:00 reads 4,000, so the tile shows 4,000.

## Privacy

The held value, its time and a random run id are stored in the app's private storage (`held_balances`, a DataStore file), next to the balance itself, and `android:allowBackup="false"` keeps them out of backups. Logs name the program and one of "held", "applied", "expired" or "cleared", never a value.

## Consequences

**Positive**

- A real spend of nearly all points reaches the tile without a manual sign-in.
- Closing the app does not lose the held read.

**Negative**

- The tile shows the old balance, with "Balance looked wrong", for at least an hour after a real large spend.
- A page that misreads the same non-zero value in two runs an hour apart is believed.
- The wait uses the phone's clock. Moving the clock forward by an hour between two runs satisfies it.

## Related

- Code: `SyncManager.checkPlausible`, `HeldBalances.kt`
- [ADR-0012](0012-background-sign-in-and-method-fallback.md), [ADR-0013](0013-refresh-on-schedule-or-request.md)
