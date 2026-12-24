# Known Gaps - v0.12

**Project**: MileStone
**Status**: in-progress
**Last updated**: 2026-12-24
**Open items**: 45

## v0.12.0

### Summary

| Category | Open | Resolved |
|---|---|---|
| Not implemented (NI) | 2 | 0 |
| Deferred (DF) | 40 | 0 |
| Bugs / regressions (BG) | 0 | 0 |
| Warnings (WN) | 0 | 0 |
| Missing tests / coverage gaps (MT) | 1 | 0 |
| Quality-gate gaps (QG) | 2 | 0 |

### Open Items

#### QG-1 - Benefit terms device check not run

- **Source phase**: v0.10.0 Phase 5
- **Plan reference**: docs/archives/v0/v0.10/plans/v0.10.0-refresh-and-benefits-fixes.md, Phase 5 Verification Expectation
- **Reason**: The terms reader was built from the owner's 2026-12-17 captures and proven on synthetic fixtures; no live Benefits refresh ran, because the emulator has no signed-in program and the owner's phone is in the v0.9.0 test. The Amex terms page's load time and the share of benefits whose title matches a terms heading (82 of 100 headings in the captures) are not yet measured live.
- **Update 2026-12-23**: on the owner's phone a Benefits refresh read 4 Amex and 3 Chase cards, Amex credits showed their long terms, and Chase stored 38 terms with `termsPanels=1` on each card. The Amex terms page did not open, so its load time is still not measured; terms read less than 30 days ago are not read again. "Load terms now" was not used, because the Amex card opened already had terms. Chase terms are DF-54.
- **Suggested next step**: What is left: the Amex terms page's log line and one "Load terms now". Original text: In the last phase's human testing on the phone: run a Benefits refresh with Amex and Chase; read the `benefits terms page: headings=N stored=M elapsed=` and `terms stored=` log lines; open several credits and check their terms and "Details read <date>"; on a card with no terms, tap "Load terms now" and check the terms arrive.

- **Migrated from**: v0.10.0#QG-4 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.10.0, the last plan of v0.10

- **Migrated from**: v0.11.0#QG-4 on 2026-12-24 (reason: user-deferred)
- **Migration evidence**: left open by v0.11.0, the last plan of v0.11

#### DF-1 - Chase terms are taken from the whole page, and an old product's terms stay until the next terms read

- **Source phase**: v0.10.0 Phase 6 (Tier 3 hostile review)
- **Plan reference**: docs/archives/v0/v0.10/plans/v0.10.0-refresh-and-benefits-fixes.md, Phase 5
- **Reason**: The Chase script reads every `div.termsAndConditions` block in the document. In the owner's captures all blocks sit in one panel for the selected card, but if Chase kept an earlier card's panel in the page after a card switch, that card's terms could be stored under the next card. Separately, a card whose product changed with the same last digits keeps the old product's terms until its next terms read (at most 30 days, or at once with "Load terms now"); a terms read now replaces the card's whole set (fixed in Phase 6).
- **Update 2026-12-22 (v0.11.0 Phase 4)**: the Chase benefits log line now reports `termsPanels=<n>`, the number of page panels that held terms blocks. The query itself is unchanged.
- **Suggested next step**: Limit the query to the selected card's panel only after a live log shows `termsPanels` above 1. The old product's terms stay until the next terms read, as described above.

- **Migrated from**: v0.10.0#DF-5 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.10.0, the last plan of v0.10

- **Migrated from**: v0.11.0#DF-1 on 2026-12-24 (reason: user-deferred)
- **Migration evidence**: left open by v0.11.0, the last plan of v0.11

#### DF-2 - Terms freshness is per card, and missing terms are inferred from a title match

- **Source phase**: v0.10.0 Phase 6 (Goal review)
- **Plan reference**: docs/archives/v0/v0.10/plans/v0.10.0-refresh-and-benefits-fixes.md, owner decision D5
- **Reason**: D5 says terms are read for benefits with none stored. The Amex terms page holds a whole product's terms, so the tier asks per card: a card with any terms younger than 30 days is not asked again, and a benefit whose title matches no heading (18 of 100 in the captures) has no terms in the app although the issuer may publish them under another heading. "Load terms now" appears only on a card with no terms at all.
- **Update 2026-12-22 (v0.11.0 Phase 4)**: such a benefit now says "No terms found for this benefit on <Issuer>'s terms page", which states only what is known.
- **Suggested next step**: After QG-4 measures the live match share, choose between loading terms per benefit and a wider title match (for example on the benefit's description words).

- **Migrated from**: v0.10.0#DF-6 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.10.0, the last plan of v0.10

- **Migrated from**: v0.11.0#DF-2 on 2026-12-24 (reason: user-deferred)
- **Migration evidence**: left open by v0.11.0, the last plan of v0.11

#### MT-1 - A details navigation test fails rarely with a Compose threading check

- **Source phase**: v0.10.0 Phase 6 (device profile run 2)
- **Plan reference**: docs/archives/v0/v0.10/plans/v0.10.0-refresh-and-benefits-fixes.md, Phase 4 Stability Gate
- **Reason**: `BenefitsCategoryNavigationTest.aChangedPeriodStillOpensAndARemovedBenefitSaysSo` failed once in a 377-test run with `Detected multithreaded access to SnapshotStateObserver`, then passed in 3 class runs (27 of 27) and in every earlier run. The test changes the database from the test thread while `waitUntil` reads semantics from the test thread and the screen recomposes; the app code drives every UI change on the main thread.
- **Seen again 2026-12-18**: a run of `BenefitsCategoryNavigationTest` and `AmexOffersPageReaderTest` on `emulator-5554` failed 2 of 11 with the same `Detected multithreaded access to SnapshotStateObserver` error (main thread against thread 55); the rerun passed 11 of 11. The run printed no test names, so the next attempt should run with `-r` and keep the names.
- **Seen again 2026-12-19**: `AmexOffersPageReaderTest.readsOnlyTheSelectedCardsConfirmedMerchantRows` failed once in a 52-test run with `ChaseOfferActionPortTest` and `ChaseOffersSourceTest` (51 of 52 passed), then passed in 3 class runs (2 of 2 each). The page script it tests was not changed in that commit.
- **Update 2026-12-22 (v0.11.0 Phase 2)**: no saved failure holds the `SnapshotStateObserver` stack, so no test was changed. `docs/releases/v0/v0.11/development/gap-cleanup-and-fixes/run-instrumented.ps1` now runs instrumented classes on `emulator-5554` with `-r` and keeps the raw output, log and device report of every run in a new dated folder.
- **Suggested next step**: Run device tests through that helper. When one fails with this error, read its saved stack; if it shows the test's own database change, move that change onto `composeRule.runOnIdle`. The app collects the details state on the main thread, and a search found no documented Compose test pattern for this error, so a test change without the stack would be a guess.

- **Migrated from**: v0.10.0#MT-2 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.10.0, the last plan of v0.10

- **Migrated from**: v0.11.0#MT-1 on 2026-12-24 (reason: user-deferred)
- **Migration evidence**: left open by v0.11.0, the last plan of v0.11

#### DF-3 - Legacy G01

- **Legacy ID**: G01
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G01); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G01 | Citi ThankYou Points shows Unsupported: sign-in has not been tested yet. | An account to run a feasibility session against. | Feasibility record; carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-1 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-1 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-1 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-1 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-1 on 2026-12-12

- **Migrated from**: v0.8.1#DF-41 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-1 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

- **Migrated from**: v0.10.0#DF-9 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.10.0, the last plan of v0.10

- **Migrated from**: v0.11.0#DF-3 on 2026-12-24 (reason: user-deferred)
- **Migration evidence**: left open by v0.11.0, the last plan of v0.11

#### DF-4 - Legacy G02

- **Legacy ID**: G02
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G02); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G02 | Bilt Rewards shows Unsupported: sign-in has not been tested yet. | An account to run a feasibility session against. | Feasibility record; carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-2 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-2 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-2 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-2 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-2 on 2026-12-12

- **Migrated from**: v0.8.1#DF-42 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-2 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

- **Migrated from**: v0.10.0#DF-10 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.10.0, the last plan of v0.10

- **Migrated from**: v0.11.0#DF-4 on 2026-12-24 (reason: user-deferred)
- **Migration evidence**: left open by v0.11.0, the last plan of v0.11

#### DF-5 - Legacy G03

- **Legacy ID**: G03
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G03); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G03 | American Airlines AAdvantage shows Unsupported: sign-in has not been tested yet. | An account to run a feasibility session against. | Feasibility record; carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-3 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-3 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-3 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-3 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-3 on 2026-12-12

- **Migrated from**: v0.8.1#DF-43 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-3 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

- **Migrated from**: v0.10.0#DF-11 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.10.0, the last plan of v0.10

- **Migrated from**: v0.11.0#DF-5 on 2026-12-24 (reason: user-deferred)
- **Migration evidence**: left open by v0.11.0, the last plan of v0.11

#### DF-6 - Legacy G04

- **Legacy ID**: G04
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G04); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G04 | British Airways Club shows Unsupported: sign-in has not been tested yet. | An account to run a feasibility session against. | Feasibility record; carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-4 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-4 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-4 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-4 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-4 on 2026-12-12

- **Migrated from**: v0.8.1#DF-44 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-4 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

- **Migrated from**: v0.10.0#DF-12 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.10.0, the last plan of v0.10

- **Migrated from**: v0.11.0#DF-6 on 2026-12-24 (reason: user-deferred)
- **Migration evidence**: left open by v0.11.0, the last plan of v0.11

#### DF-7 - Legacy G17: Capital One rejects the typed username

- **Legacy ID**: G17
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G17); inherited v0.4 legacy snapshot.
- **Reason**: Capital One's automatic sign-in stopped as refused with one username box marked invalid. MileStone no longer counts that as a refusal, but why Capital One rejects the typed username is unknown. The Amex half of G17 is resolved as DF-47.
- **Suggested next step**: Read the sign-in log lines of the next Capital One refresh that has to sign in, and close this entry when it succeeds.

| G17 | Amex and Capital One stopped as `Password refused` although the saved sign-in worked from the tile menu, and their menus offered no Refresh. Any password form seen after submit counted as refused. Now only a visible site error counts; a form back with no error is unfinished and may be retried, Refresh shows on every syncing tile, and Refresh clears a paused sign-in ([ADR-0005](../../../decisions/0005-sign-in-only-on-open-with-stop-reasons.md), clarification). Why their hidden sign-in leaves the form on screen is not yet known. Capital One stopped as refused again with the same shape (username and password typed, form up about 16 s later, one checkbox, six buttons, no code box, no HTTP error after submit). Since then only an on-screen marker that appeared or changed after typing counts as a refusal, and each stop logs error-marker counts ([ADR-0005](../../../decisions/0005-sign-in-only-on-open-with-stop-reasons.md), error-marker clarification; fixtures `standing-notice-signin.html` and `refused-in-standing-notice.html`). Refresh on the Capital One tile was confirmed on a device to reconnect it with that build. A later global refresh stopped Capital One as refused again, with no message and one non-password box marked invalid; such a box no longer counts as a refusal (ADR-0005, Capital One username clarification), but why Capital One rejects the typed username is unknown. | One Amex stop or success with this build; one Capital One global refresh with the build that ignores a username marked invalid. | ADR-0005; carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-7 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-7 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-7 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-7 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-7 on 2026-12-12

- **Migrated from**: v0.8.1#DF-47 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-7 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

- **Migrated from**: v0.10.0#DF-15 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.10.0, the last plan of v0.10

- **Migrated from**: v0.11.0#DF-9 on 2026-12-24 (reason: user-deferred)
- **Migration evidence**: left open by v0.11.0, the last plan of v0.11

#### DF-8 - Legacy G16

- **Legacy ID**: G16
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G16); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G16 | World of Hyatt's automatic sign-in is judged refused after filling only the password. One attempt logged no HTTP error after submit, so Hyatt rejected nothing: the page found no username box, and a password box was still showing afterward. On the emulator Hyatt serves a bot-protection challenge page (two scripts and an iframe, matching Kasada), so its form can be inspected only on a physical device. Since then, a stop like this opens the site instead of asking for the password again. Later attempts met a page with one password box and two buttons; the fill pressed the form's first button, which can be a typeless show-password toggle, so the submit now prefers a Sign in style label and skips reveal toggles (fixture `identity-first.html` proves it). The real flow was then found: Hyatt's email step emails a sign-in link that cannot open in MileStone, and its "Sign in with password" choice, which is not a button or a link with an address, leads to email, password, and last name; signing in by hand that way succeeded. The route search now covers any visible element labeled exactly as the route (fixture `password-route.html` proves it). After a manual sign-in, a refresh on opening reads the balance, but every background keep-alive refresh is sent to `world.hyatt.com`, which is outside Hyatt's allowed hosts, then times out on a near-empty `www.hyatt.com` page. | Confirm the next automatic Hyatt sign-in on a device; find why only the background refresh is sent to `world.hyatt.com` before deciding whether that host belongs in the feasibility record. | Phase 9; carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **v0.9.0 Phase 8 (2026-12-16)**: still open; it closes only on a physical-device result, because the emulator gets Hyatt's Kasada challenge. The row's host question is outdated: `world.hyatt.com` has been in Hyatt's allowed hosts since v0.1.0 (commit `a3de3e4`). What remains is why a background read stops on a near-empty `www.hyatt.com` page. Since Phase 5, a keep-alive read that lands on Hyatt's sign-in page signs in once by itself. Needed: on the owner's phone, the Phase 1 diagnostics lines (`page shape`, `methods=`, `sign-in stopped`) from one Hyatt keep-alive after its session ends.
- **Migrated from**: v0.4.0#DF-8 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-8 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-8 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-8 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-8 on 2026-12-12

- **Migrated from**: v0.8.1#DF-48 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-8 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

- **Migrated from**: v0.10.0#DF-16 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.10.0, the last plan of v0.10

- **Migrated from**: v0.11.0#DF-10 on 2026-12-24 (reason: user-deferred)
- **Migration evidence**: left open by v0.11.0, the last plan of v0.11

#### DF-9 - Legacy G12

- **Legacy ID**: G12
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G12); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G12 | Capital One's first automatic sign-in after a save stopped twice on its verification site and then worked; the controls left on the page were not captured because the phone's log buffer rotated. | The sign-in shape log on the next stop. | ADR-0004; carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **v0.9.0 Phase 8 (2026-12-16)**: still open; no capture of Capital One's verification page exists, so no `capitalone-verification.html` fixture could be built. Needed: from the owner's phone, the Phase 1 `methods=` line and the `sign-in stopped` shape and error-marker lines of one Capital One sign-in that reaches its verification site, or a capture-build capture of that page (structure only, kept in `fixtures-private`). With those, the method router either handles the page or the page becomes a fixture.
- **Migrated from**: v0.4.0#DF-11 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-11 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-11 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-11 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-11 on 2026-12-12

- **Migrated from**: v0.8.1#DF-51 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-11 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

- **Migrated from**: v0.10.0#DF-19 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.10.0, the last plan of v0.10

- **Migrated from**: v0.11.0#DF-13 on 2026-12-24 (reason: user-deferred)
- **Migration evidence**: left open by v0.11.0, the last plan of v0.11

#### DF-10 - Legacy G14

- **Legacy ID**: G14
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G14); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G14 | Air Canada Aeroplan cannot sign in by itself: its sign-in form opens only from a button on the Air Canada page, so the hidden sign-in lands on a page it does not recognize. The user signs in once on the site, and again whenever the session ends (it lasted under 26 hours in one test). The hidden sign-in now presses a visible "Sign in" control once on a page with no form; Aeroplan then reaches a third page with only 7 elements and no form, likely an interstitial. A later attempt submitted, went through 11 pages, and stopped on an Air Canada page that is not the account page: no password box, no choice buttons, no send-code button, three text boxes, one checkbox, and 21 buttons. The shape alone cannot tell a verification step from a signed-out page with a booking form. One hidden sign-in submitted on `www.aircanada.com` and read the balance 25 s later without help, the first automatic Aeroplan sign-in on record. | A capture of the signed-out Air Canada page and of the page after "Sign in", to see what the near-empty page waits for. | Phase 8; carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **v0.9.0 Phase 8 (2026-12-16)**: still open; no capture of the signed-out Air Canada page or of the page after "Sign in" exists in saved evidence (`fixtures-private` holds only Amex pages), so no `aeroplan-open-form-button.html` fixture was built and `extract.js` was not changed. Needed: capture-build captures of the signed-out `www.aircanada.com` page and of the near-empty page after the "Sign in" press, structure only.
- **Migrated from**: v0.4.0#DF-12 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-12 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-12 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-12 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-12 on 2026-12-12

- **Migrated from**: v0.8.1#DF-52 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-12 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

- **Migrated from**: v0.10.0#DF-20 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.10.0, the last plan of v0.10

- **Migrated from**: v0.11.0#DF-14 on 2026-12-24 (reason: user-deferred)
- **Migration evidence**: left open by v0.11.0, the last plan of v0.11

#### DF-11 - Legacy G19

- **Legacy ID**: G19
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G19); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Update 2026-12-22 (v0.11.0 Phase 5)**: tried again with `androidx.webkit` 1.18.0. An empty allow list in `WebViewConfig.configure()` compiles, but `lintDebug` fails: `Error: WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST can only be accessed from within the same library group (referenced groupId=androidx.webkit from groupId=MileStone) [RestrictedApi]`. The setter is also marked `@Deprecated(forRemoval = true)`. The call was removed and the lint rule was not silenced.
- **Suggested next step**: Try again when a stable `androidx.webkit` release makes this feature public. Until then, one program's request headers on a device would show whether the header is sent at all.

| G19 | The WebViews may still send an `X-Requested-With` header naming the app: `WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST` is a restricted API in the current `androidx.webkit` and fails lint `RestrictedApi`, so it is not cleared. Whether the header is absent on a device was never confirmed. | Check one program's request headers on a device, or clear the header once the API is public. | Phase 2; carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-14 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-14 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-14 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-14 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-14 on 2026-12-12

- **Migrated from**: v0.8.1#DF-54 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-14 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

- **Migrated from**: v0.10.0#DF-22 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.10.0, the last plan of v0.10

- **Migrated from**: v0.11.0#DF-16 on 2026-12-24 (reason: user-deferred)
- **Migration evidence**: left open by v0.11.0, the last plan of v0.11

#### DF-12 - Legacy G20

- **Legacy ID**: G20
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G20); inherited v0.4 legacy snapshot.
- **Reason**: The debug-only Site check tool is kept because the live-site evidence for Delta (G05), Air Canada (G14) and Hyatt (G16) is still open.
- **Suggested next step**: Remove the tool when those three gaps close.

| G20 | The Phase 2 Site check tool (`SiteCheckActivity`, debug source set only, absent from release and capture builds) is kept, although plan 10.1 expected it gone: it is the tool for the open site evidence of G05, G06, G14, and G16. | Remove it when those gaps close. | Phase 10; carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-15 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-15 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-15 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-15 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-15 on 2026-12-12

- **Migrated from**: v0.8.1#DF-55 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-15 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

- **Migrated from**: v0.10.0#DF-23 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.10.0, the last plan of v0.10

- **Migrated from**: v0.11.0#DF-17 on 2026-12-24 (reason: user-deferred)
- **Migration evidence**: left open by v0.11.0, the last plan of v0.11

#### DF-13 - Legacy G23

- **Legacy ID**: G23
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G23); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G23 | Accessibility items needing a device: at 200% font the tile name may shrink to one or two letters and the header title may overlap the centered mark; the monogram text scales with font size inside a fixed badge; turning animations off mid-session is only picked up on the next start; sign-in messages raised outside the dashboard show only on return to it. | Check on a device at the largest font size and fix what shows. | Tier 3 review; carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-18 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-18 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-18 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-18 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-18 on 2026-12-12

- **Migrated from**: v0.8.1#DF-58 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-18 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

- **Migrated from**: v0.10.0#DF-26 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.10.0, the last plan of v0.10

- **Migrated from**: v0.11.0#DF-20 on 2026-12-24 (reason: user-deferred)
- **Migration evidence**: left open by v0.11.0, the last plan of v0.11

#### DF-14 - Legacy G15: private fixture tests run only on a developer machine

- **Legacy ID**: G15
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G15); inherited v0.4 legacy snapshot.
- **Reason**: CI has run the instrumented suite on an emulator since `3221e79` (2026-11-15), so only the private fixture tests are still local-only, because their inputs are real page captures that are never committed.
- **Suggested next step**: Run the private fixture tests on the developer machine before each release and quote the result in the last-phase evidence.

| G15 | CI cannot run the instrumented suite (`connectedDebugAndroidTest` needs a device) or the private fixture tests (their inputs are gitignored), so both run only on a developer machine. | Run both locally before each release and quote them in the last-phase evidence. | Phase 10; carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-19 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-19 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-19 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-19 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-19 on 2026-12-12

- **Migrated from**: v0.8.1#DF-59 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-19 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

- **Migrated from**: v0.10.0#DF-27 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.10.0, the last plan of v0.10

- **Migrated from**: v0.11.0#DF-21 on 2026-12-24 (reason: user-deferred)
- **Migration evidence**: left open by v0.11.0, the last plan of v0.11

#### DF-15 - Legacy G33

- **Legacy ID**: G33
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G33); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G33 | Period labels near their edges: a single-month label read in the next month (for example "Dec" read on Jan 2) resolves to the next December, and yearly labels ("Annual") are understood but the page script reports only month labels. Tiles skip ended periods and reminders need a period end within the lead time, so no wrong reminder results. | Adjust once a live capture shows such a label. | v0.2.0 Phase 6 deep pass (WN); carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-23 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-23 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-23 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-23 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-23 on 2026-12-12

- **Migrated from**: v0.8.1#DF-63 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-23 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

- **Migrated from**: v0.10.0#DF-31 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.10.0, the last plan of v0.10

- **Migrated from**: v0.11.0#DF-25 on 2026-12-24 (reason: user-deferred)
- **Migration evidence**: left open by v0.11.0, the last plan of v0.11

#### DF-16 - Legacy G35

- **Legacy ID**: G35
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G35); inherited v0.4 legacy snapshot.
- **Reason**: Android lets only the default SMS app delete texts, so a code MileStone reads stays in the phone's Messages.
- **Suggested next step**: Leave the texts in place unless the owner decides MileStone should offer a shortcut to Messages.

| G35 | A texted code that MileStone reads (Air Canada, 2026-11-12) stays in the phone's Messages. Android lets only the default SMS app delete texts, and MileStone reads them through the incoming-text broadcast, so it cannot delete them. | Decide between leaving the texts, offering a notification that opens Messages, or another code source; deletion itself needs MileStone to be the default SMS app. | v0.3.0 Phase 1 owner session (NI); carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-25 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-25 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-25 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-25 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-25 on 2026-12-12

- **Migrated from**: v0.8.1#DF-65 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-25 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

- **Migrated from**: v0.10.0#DF-33 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.10.0, the last plan of v0.10

- **Migrated from**: v0.11.0#DF-27 on 2026-12-24 (reason: user-deferred)
- **Migration evidence**: left open by v0.11.0, the last plan of v0.11

#### DF-17 - Extra sign-in success depends on the Rewards balance

- **Source phase**: v0.5.0 Phase 4 (T010)
- **Plan reference**: docs/archives/v0/v0.5/development/history/2026-11-20-v0.5.0-phase-4-personal-business.md, Plan delta
- **Reason**: An extra Chase sign-in is recorded as signed in when the site shows the Chase Rewards balance. A business-only login might not show it, and the sign-in would then stay "not signed in".
- **Suggested next step**: Owner adds a second (business) sign-in during live acceptance; if it stays "not signed in", record success on reaching the signed-in dashboard instead.

- **Migrated from**: v0.5.0#DF-30 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-29 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-29 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-29 on 2026-12-12

- **Migrated from**: v0.8.1#DF-69 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-29 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

- **Migrated from**: v0.10.0#DF-37 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.10.0, the last plan of v0.10

- **Migrated from**: v0.11.0#DF-31 on 2026-12-24 (reason: user-deferred)
- **Migration evidence**: left open by v0.11.0, the last plan of v0.11

#### DF-18 - Card-selector option ids are masked in captures

- **Source phase**: v0.5.0 Phase 3 (T008)
- **Plan reference**: docs/archives/v0/v0.5/development/planning/chase-capture-structure-20261120.json
- **Reason**: The sanitizer masks the selector sheet's radio ids with '#', so the private-capture test checks id presence only. The reader binds cards through an HMAC of the option id, which assumes the live id is stable across visits.
- **Suggested next step**: During live acceptance, refresh twice and confirm the same cards keep their benefits (no duplicate cards); if cards duplicate, bind on the card name and ending instead.
- **Mitigation in v0.5.0**: a complete list that shares no card with a sign-in's coverage now changes nothing (`InventoryOutcome.UNMATCHED`), so changing ids cannot delete every card. The cost is that an account whose cards are all genuinely replaced at once keeps the old cards until a later list shares one.

- **Migrated from**: v0.5.0#DF-31 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-30 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-30 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-30 on 2026-12-12

- **Migrated from**: v0.8.1#DF-70 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-30 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

- **Migrated from**: v0.10.0#DF-38 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.10.0, the last plan of v0.10

- **Migrated from**: v0.11.0#DF-32 on 2026-12-24 (reason: user-deferred)
- **Migration evidence**: left open by v0.11.0, the last plan of v0.11

#### DF-19 - Welcome offers are not classified from Chase text

- **Source phase**: v0.5.0 Phase 5 (T019 Goal-vs-codebase review)
- **Plan reference**: docs/archives/v0/v0.5/plans/v0.5.0-chase-benefits.md, Goal ("welcome information") and T008
- **Reason**: Chase rows map to listed benefits and the progress bar to a spend tracker; nothing marks a row or tracker as the welcome offer. The plan allows manual welcome setup where the source does not expose it, and that path is unchanged.
- **Suggested next step**: During live acceptance, note whether Chase labels the welcome offer; if it does, classify that wording as the welcome tracker.

- **Migrated from**: v0.5.0#DF-32 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-31 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-31 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-31 on 2026-12-12

- **Migrated from**: v0.8.1#DF-71 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-31 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

- **Migrated from**: v0.10.0#DF-39 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.10.0, the last plan of v0.10

- **Migrated from**: v0.11.0#DF-33 on 2026-12-24 (reason: user-deferred)
- **Migration evidence**: left open by v0.11.0, the last plan of v0.11

#### DF-20 - No way to link two cards the app keeps apart

- **Source phase**: v0.5.0 Phase 5 (T019)
- **Plan reference**: ADR-0009 identity rules; T004
- **Reason**: When a binding is ambiguous, the app keeps cards separate rather than merging them, and there is no user action to link them.
- **Suggested next step**: Add a "Same card as" action only if the owner sees a duplicate during live acceptance.

- **Migrated from**: v0.5.0#DF-33 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-32 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-32 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-32 on 2026-12-12

- **Migrated from**: v0.8.1#DF-72 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-32 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

- **Migrated from**: v0.10.0#DF-40 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.10.0, the last plan of v0.10

- **Migrated from**: v0.11.0#DF-34 on 2026-12-24 (reason: user-deferred)
- **Migration evidence**: left open by v0.11.0, the last plan of v0.11

#### DF-21 - Any phone or number field on the path ends the read as signed out

- **Source phase**: v0.5.0 Phase 5 (T018 adversarial pass)
- **Plan reference**: Phase 3 security review (identity-check stop)
- **Reason**: The script stops on any visible tel or number input, or a radio outside the selector, to avoid answering an identity check. A quick-pay amount field or a survey on the dashboard would make every Chase read stop as signed out. No data is lost.
- **Suggested next step**: If live reads stop as signed out while the site is signed in, narrow the check to code fields and radios inside dialogs or forms.

- **Migrated from**: v0.5.0#DF-34 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-33 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-33 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-33 on 2026-12-12

- **Migrated from**: v0.8.1#DF-73 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-33 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

- **Migrated from**: v0.10.0#DF-41 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.10.0, the last plan of v0.10

- **Migrated from**: v0.11.0#DF-35 on 2026-12-24 (reason: user-deferred)
- **Migration evidence**: left open by v0.11.0, the last plan of v0.11

#### DF-22 - Chase timing beyond the fixtures

- **Source phase**: v0.5.0 Phase 5 (T018)
- **Plan reference**: Owner Generalization Requirement (21+ cards, lazy inventories)
- **Reason**: A selector with more than 20 cards is posted as incomplete (no removals) and not tested; a ten-card account that reloads per card read in 25.4 s on the emulator, but larger accounts may reach the 120000 ms budget, leaving later cards unread until the next refresh.
- **Suggested next step**: Add a 21-card fixture case; read the live per-card time from count-only logs during acceptance.

- **Migrated from**: v0.5.0#DF-36 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Current v0.6 qualification, 2026-11-28**: The inherited 20-card cutoff is repaired with a Chase-only 128-option bound under the unchanged 256 KiB bridge limit. Valid 21-card unit/native input first fails, then all 13 parser/protocol JVM cases and 19 affected native cases pass on identical production APK 4c16fa26. The wrapped worst-case bound passes and bound-plus-one rejects. The 21-card full-reload fixture reads all cards in 53274 ms within the unchanged 120000 ms budget; native129 overflow remains partial128 with selection outside the prefix and preserves a stored absent tail, benefits and coverage. chase-inventory-bounded-proof.json retains all origins, including the corrected native-test constructor compile failure. This is synthetic coverage, not live timing or a guarantee of all128 benefit reads in one pass. DF-35 remains open for live source qualification; no new capture or budget increase is requested.

- **Migrated from**: v0.6.0#DF-35 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-34 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-34 on 2026-12-12

- **Migrated from**: v0.8.1#DF-74 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-34 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

- **Migrated from**: v0.10.0#DF-42 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.10.0, the last plan of v0.10

- **Migrated from**: v0.11.0#DF-36 on 2026-12-24 (reason: user-deferred)
- **Migration evidence**: left open by v0.11.0, the last plan of v0.11

#### DF-23 - Chase path restart not yet measured live

- **Source phase**: v0.5.0 Phase 5 owner live acceptance (2026-11-20)
- **Plan reference**: Definition of Done item 4 (three live reads within 120000 ms)
- **Reason**: Before the fixes, live reads stopped at the menu sheet (`navigation at benefits`, then `noControl at benefits`) and twice at the Benefits page (`navigation at page`, 17161 ms and 27291 ms); one read listed and read all 3 cards in 18069 ms. The page step now waits 25 s and the path restarts once from the dashboard, both proven only on the Chase-shaped emulator fixture.
- **Suggested next step**: Read the count-only `chase benefits` lines after the next three phone refreshes; if `benefits path started over` is followed by another stop, compare its `counts (...)` line with the captured structure before changing selectors.

- **Migrated from**: v0.5.0#DF-37 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-36 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-35 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7


- **Migrated from**: v0.6.0#DF-37 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-36 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-35 on 2026-12-12

- **Migrated from**: v0.8.1#DF-75 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-35 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

- **Migrated from**: v0.10.0#DF-43 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.10.0, the last plan of v0.10

- **Migrated from**: v0.11.0#DF-37 on 2026-12-24 (reason: user-deferred)
- **Migration evidence**: left open by v0.11.0, the last plan of v0.11

#### DF-24 - Chase home-page grouping seen in one capture

- **Source phase**: v0.5.0 Phase 5 owner live acceptance (2026-11-21)
- **Plan reference**: ADR-0009 amendment 2026-11-21 (`homeGroup` selector)
- **Reason**: The grouping (`[data-testid=account-accordion-subdivision]`, a "PERSONAL" heading, a business name for the other group) appears in the 3-card capture only; the 2-card personal-only capture has no groups. A page without groups simply sends no flags, and the product rules still apply.
- **Suggested next step**: After a live read, confirm the business card stays under Business when its name and the product list do not already say so.

- **Migrated from**: v0.5.0#DF-39 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Migrated from**: v0.6.0#DF-38 on 2026-12-01 (reason: user-deferred)
- **Migration evidence**: left open by v0.6.0, the last plan of v0.6

- **Migrated from**: v0.7.0#DF-37 on 2026-12-11 (reason: user-deferred)
- **Migration evidence**: left open by v0.7.0, the last plan of v0.7

- **Carried from**: v0.8.0#DF-37 on 2026-12-12

- **Migrated from**: v0.8.1#DF-76 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-36 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

- **Migrated from**: v0.10.0#DF-44 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.10.0, the last plan of v0.10

- **Migrated from**: v0.11.0#DF-38 on 2026-12-24 (reason: user-deferred)
- **Migration evidence**: left open by v0.11.0, the last plan of v0.11

#### DF-25 - Decide whether issuer card artwork may ship publicly

- **Source phase**: v0.8.0 Phase 2 (T005), split from DF-36
- **Plan reference**: docs/archives/v0/v0.8/plans/v0.8.0-adoption-cardpointers.md, sub-task 2.2
- **Reason**: The bundled card pictures are the issuers' trademarked artwork, which is acceptable in this personal app but not cleared for a public build.
- **Suggested next step**: Before any public release, the owner decides whether to replace the pictures with drawn cards or ask the issuers for permission.

- **Carried from**: v0.8.0#DF-39 on 2026-12-12

- **Migrated from**: v0.8.1#DF-77 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#DF-37 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

- **Migrated from**: v0.10.0#DF-45 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.10.0, the last plan of v0.10

- **Migrated from**: v0.11.0#DF-39 on 2026-12-24 (reason: user-deferred)
- **Migration evidence**: left open by v0.11.0, the last plan of v0.11

#### NI-1 - No explicit library binding for an unrecognized connected card

- **Source phase**: v0.8.0 Phase 6 (T017)
- **Plan reference**: docs/archives/v0/v0.8/plans/v0.8.0-adoption-cardpointers.md, sub-task 6.2
- **Reason**: A connected card reaches its library template only through the frozen `CardProducts.match()`. The plan allows an explicit user binding where `match()` returns null, reusing the OfferCardMatchDialog pattern. It was not built, because it needs its own stored binding and conflict rules. Such a card shows "Card rules not in the library" and gets an incomplete estimate.
- **Suggested next step**: Add a per-card binding row (connected CardKey to a library product id), offered only when `match()` is null, with a test proving it never overrides a non-null match.

- **Carried from**: v0.8.0#NI-1 on 2026-12-12

- **Migrated from**: v0.8.1#NI-3 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#NI-1 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

- **Migrated from**: v0.10.0#NI-1 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.10.0, the last plan of v0.10

- **Migrated from**: v0.11.0#NI-1 on 2026-12-24 (reason: user-deferred)
- **Migration evidence**: left open by v0.11.0, the last plan of v0.11

#### NI-2 - No editors for cap usage or per-card rate overrides

- **Source phase**: v0.8.0 Phase 7 Tier 3 deep pass (implementation-convergence review, 2026-12-12)
- **Plan reference**: docs/archives/v0/v0.8/plans/v0.8.0-adoption-cardpointers.md, sub-tasks 3.2 and 6.2
- **Reason**: The repository stores cap usage and rate overrides per card, and the calculator uses them, but the screens only edit a card's point value. When cap usage is unknown, the Purchase screen says the cap assumes nothing spent yet and keeps that part conditional, so no value is overstated.
- **Suggested next step**: Add a per-card assumptions editor (cap usage per capped category, rate override per category) on the library's manual-card rows and in the Purchase estimate.

- **Carried from**: v0.8.0#NI-2 on 2026-12-12

- **Migrated from**: v0.8.1#NI-4 on 2026-12-15 (reason: user-deferred)
- **Migration evidence**: left open by v0.8.1, the last plan of v0.8

- **Migrated from**: v0.9.0#NI-2 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

- **Migrated from**: v0.10.0#NI-2 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.10.0, the last plan of v0.10

- **Migrated from**: v0.11.0#NI-2 on 2026-12-24 (reason: user-deferred)
- **Migration evidence**: left open by v0.11.0, the last plan of v0.11

#### DF-26 - Some bot checks cannot be seen from the page

- **Source phase**: v0.9.0 Phase 1 (T003)
- **Plan reference**: docs/archives/v0/v0.9/plans/v0.9.0-sign-in-robustness.md, 1.2 CAPTCHA stop
- **Reason**: The page script detects a robot check by visible frames, elements and text. Kasada challenges are invisible to the page (the site answers with HTTP 429 and no visible challenge), and a Cloudflare Turnstile widget's own checkbox sits inside a cross-origin frame, so an interactive Turnstile counts only when the page also says "verify you are human". Such a page ends as a timeout or an unfinished sign-in instead of a robot-check stop.
- **Suggested next step**: When the owner's 72-hour diagnostics (Phase 9.9) show an unfinished stop with HTTP 429 or a Turnstile frame, add that structure as a fixture and treat it as a challenge.

- **Migrated from**: v0.9.0#DF-42 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

- **Migrated from**: v0.10.0#DF-49 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.10.0, the last plan of v0.10

- **Migrated from**: v0.11.0#DF-43 on 2026-12-24 (reason: user-deferred)
- **Migration evidence**: left open by v0.11.0, the last plan of v0.11

#### DF-27 - Emailed sign-in codes are not read

- **Source phase**: v0.9.0 Phase 6 (T023, decision 6.1)
- **Plan reference**: docs/archives/v0/v0.9/plans/v0.9.0-sign-in-robustness.md, 6.1 to 6.3
- **Reason**: MileStone cannot read emailed codes, because that needs the mail app's notifications and the owner keeps those off.
- **Suggested next step**: Look at this again only if one of the owner's programs starts sending codes by email only.

- **Migrated from**: v0.9.0#DF-44 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.9.0, the last plan of v0.9

- **Migrated from**: v0.10.0#DF-51 on 2026-12-22 (reason: user-deferred)
- **Migration evidence**: left open by v0.10.0, the last plan of v0.10

- **Migrated from**: v0.11.0#DF-45 on 2026-12-24 (reason: user-deferred)
- **Migration evidence**: left open by v0.11.0, the last plan of v0.11

#### DF-28 - A sign-in pause can be lost if MileStone stops at the wrong moment

- **Source phase**: v0.11.0 Phase 6 (review of the Phase 3 changes, 2026-12-22)
- **Plan reference**: docs/archives/v0/v0.11/plans/v0.11.0-gap-cleanup-and-fixes.md, sub-task 3.4
- **Reason**: After a site refuses a password, the pause is written to a marker file so MileStone does not type that password again. Three cases can lose it: the refresh is cancelled during the up to 3 seconds in which the page's diagnostics are collected, Android ends the process before the marker is written, or the marker cannot be written because storage is full. In the last case the pause holds until MileStone restarts. The next refresh could then type the refused password once more.
- **Suggested next step**: Write the marker as soon as the bridge reports the stop, before the diagnostics wait.

- **Migrated from**: v0.11.0#DF-48 on 2026-12-24 (reason: user-deferred)
- **Migration evidence**: left open by v0.11.0, the last plan of v0.11

#### DF-29 - A password key that can never encrypt is not replaced on save

- **Source phase**: v0.11.0 Phase 6 (review of the Phase 3 changes, 2026-12-22)
- **Plan reference**: docs/archives/v0/v0.11/plans/v0.11.0-gap-cleanup-and-fixes.md, sub-task 3.4
- **Reason**: When the phone's key for saved sign-ins is damaged so that it can no longer encrypt, saving a sign-in says "Couldn't save the <program> sign-in on this phone. Try again later." every time. The key is never replaced, because replacing it would delete every other saved sign-in, and Android reports a passing failure with the same error type. On Android 13 and later, versions before v0.11.0 replaced the key when Android called the failure permanent; that also deleted saved sign-ins after failures that later passed. Until this is fixed, the only way out is to clear MileStone's data in Android settings, which also removes its balances and sign-ins.
- **Suggested next step**: If this is ever seen, log the key store error code first, then offer to erase all saved sign-ins and create a new key.

- **Migrated from**: v0.11.0#DF-49 on 2026-12-24 (reason: user-deferred)
- **Migration evidence**: left open by v0.11.0, the last plan of v0.11

#### DF-30 - A pause from before v0.11 is not shown while the key store fails

- **Source phase**: v0.11.0 Phase 6 (review of the Phase 3 changes, 2026-12-22)
- **Plan reference**: docs/archives/v0/v0.11/plans/v0.11.0-gap-cleanup-and-fixes.md, sub-task 3.4
- **Reason**: Pauses set before v0.11.0 are stored only inside the encrypted sign-in file. While the phone's key store cannot open that file, the program does not show as paused. No password can be typed in that state, because the password is in the same file.
- **Suggested next step**: None unless seen. Each old pause disappears the next time its program signs in or pauses again.

- **Migrated from**: v0.11.0#DF-50 on 2026-12-24 (reason: user-deferred)
- **Migration evidence**: left open by v0.11.0, the last plan of v0.11

#### DF-31 - The card catalog tool does not notice a system proxy

- **Source phase**: v0.11.0 Phase 6 (review of the Phase 5 changes, 2026-12-22)
- **Plan reference**: docs/archives/v0/v0.11/plans/v0.11.0-gap-cleanup-and-fixes.md, sub-task 5.1
- **Reason**: `scripts/card_catalog.py fetch` stops with a clear message when `HTTPS_PROXY` or `ALL_PROXY` is set. A proxy set only in Windows or macOS settings is ignored, so on a network that requires it every source is reported as "unreachable". The stop is not extended to those settings because many such networks also allow direct connections, where the fetch works.
- **Suggested next step**: If a fetch reports every source as unreachable, check the system proxy settings first.

- **Migrated from**: v0.11.0#DF-51 on 2026-12-24 (reason: user-deferred)
- **Migration evidence**: left open by v0.11.0, the last plan of v0.11

#### DF-32 - CI test reports are kept for 7 days only

- **Source phase**: v0.11.0 Phase 6 (CI/CD comparison, 2026-12-22)
- **Plan reference**: docs/archives/v0/v0.11/plans/v0.11.0-gap-cleanup-and-fixes.md, sub-task 6.5
- **Reason**: `.github/workflows/ci.yml` deletes the `validation-reports` artifact after 7 days. The report of the #63 swipe test failure was gone before this plan could read it (MT-3).
- **Suggested next step**: Raise `retention-days` to 30 in the next change that edits the workflow.

- **Migrated from**: v0.11.0#DF-52 on 2026-12-24 (reason: user-deferred)
- **Migration evidence**: left open by v0.11.0, the last plan of v0.11

#### DF-33 - Refresh progress looks different on each page

- **Source phase**: v0.11.0 Phase 6 (owner's phone check, 2026-12-23)
- **Plan reference**: docs/archives/v0/v0.11/plans/v0.11.0-gap-cleanup-and-fixes.md, sub-task 6.8; the display itself comes from v0.10.0 Phase 3
- **Reason**: Programs counts programs, Benefits counts cards and Offers shows a percentage. The owner found this inconsistent and chose to change it in the next version, not in v0.11.0.
- **Suggested next step**: Use one layout on Programs, Benefits and Offers, as the owner described it. Row 1: the program on the left, the current task on the right. Row 2: the progress bar. Row 3: on the left "program X of Y" (Programs) or "card X of Y" (Benefits and Offers, where Y counts the cards of all programs together), on the right the percentage. The percentage covers the entire refresh, not only the program or card count. The owner's screenshots of 2026-12-23 also show an empty card name while the first Amex card is read ("card 1 of 4"), the text "Counting cards: 0 of 2 programs done", and a separate "0 of 4 (0%)" line while offers are added after the card question.

- **Migrated from**: v0.11.0#DF-53 on 2026-12-24 (reason: user-deferred)
- **Migration evidence**: left open by v0.11.0, the last plan of v0.11

#### DF-34 - Chase credits show no real description and often no terms

- **Source phase**: v0.11.0 Phase 6 (owner's phone check, 2026-12-23)
- **Plan reference**: docs/archives/v0/v0.11/plans/v0.11.0-gap-cleanup-and-fixes.md, sub-task 6.9; the reader comes from v0.10.0 Phase 5
- **Reason**: The script reads only the title, tag and short value of each Chase benefit row, so the app has no description to show. Terms are stored under their own heading and linked to a benefit by title only. The phone stored 38 Chase terms on 2026-12-23, yet the credits the owner opened said that no terms were found. The owner chose the next version for this.
- **Suggested next step**: Read each Chase benefit's own description and link its terms by the panel or control that opens them, as the Offers reader does for offers. Measure the share of benefits with terms on the live site. Related: DF-1 and DF-2.

- **Migrated from**: v0.11.0#DF-54 on 2026-12-24 (reason: user-deferred)
- **Migration evidence**: left open by v0.11.0, the last plan of v0.11

#### DF-35 - The Amex card question comes after the refresh

- **Source phase**: v0.11.0 Phase 6 (owner's phone check, 2026-12-23)
- **Plan reference**: docs/archives/v0/v0.11/plans/v0.11.0-gap-cleanup-and-fixes.md, sub-task 6.9
- **Reason**: Amex lets a member add an offer to one eligible card only, so MileStone asks when several cards qualify. It knows the open choices before it adds anything, but publishes them after the automatic work. The answer then starts a second pass with another progress display. The owner asked for the question earlier and chose the next version.
- **Suggested next step**: Publish the choices as soon as every Amex card's offers are read, keep adding the other offers while the owner answers, and add the chosen offers in the same pass. Say in the dialog that Amex allows one card per offer. An unanswered question must not hold up the refresh.

- **Migrated from**: v0.11.0#DF-55 on 2026-12-24 (reason: user-deferred)
- **Migration evidence**: left open by v0.11.0, the last plan of v0.11

#### DF-36 - Benefit details say Terms, offer details say Terms and conditions

- **Source phase**: v0.11.0 Phase 6 (owner's phone check, 2026-12-23)
- **Plan reference**: docs/archives/v0/v0.11/plans/v0.11.0-gap-cleanup-and-fixes.md, sub-task 6.9
- **Reason**: The two details screens name the same section differently. The owner asked for one name and chose the next version.
- **Suggested next step**: Use the heading `Terms and conditions` in `BenefitDetailsScreen.kt` and in its tests.

- **Migrated from**: v0.11.0#DF-56 on 2026-12-24 (reason: user-deferred)
- **Migration evidence**: left open by v0.11.0, the last plan of v0.11

#### DF-37 - The unfinished refresh window waits for its own page

- **Source phase**: v0.11.0 Phase 6 (owner's phone check, 2026-12-23)
- **Plan reference**: docs/archives/v0/v0.11/plans/v0.11.0-gap-cleanup-and-fixes.md, sub-task 6.9; ADR-0013, page scope (D2)
- **Reason**: ADR-0013 says that the next open asks whether to continue or start over. `MileStoneApp.kt` shows the window only on the page that was refreshing. After a force stop during a Benefits refresh, MileStone opened on Programs without a question, and the owner saw the window only on Benefits. Continue then finished the refresh.
- **Suggested next step**: Show the window on the first screen after the app opens, whatever the page, and test it with the app opening on Programs.

- **Migrated from**: v0.11.0#DF-57 on 2026-12-24 (reason: user-deferred)
- **Migration evidence**: left open by v0.11.0, the last plan of v0.11

#### DF-38 - The sign-in check shows a notice every 15 minutes

- **Source phase**: v0.11.0 release (owner's question, 2026-12-23)
- **Plan reference**: docs/archives/v0/v0.11/plans/v0.11.0-gap-cleanup-and-fixes.md, release step; the notice comes from v0.10.2
- **Reason**: The keep-alive opens each program every 15 minutes so the sites do not end the sessions (ADR-0004). Since v0.10.2 its notice, "MileStone is checking your programs' sign-ins", appears at once. The owner sees it several times a day and took it for the weekly auto-refresh. The owner chose to hide short checks in the next version.
- **Suggested next step**: Keep the 15-minute check, but let Android delay its notice (about 10 seconds), so only a longer check shows one. The scheduled refresh and the page refreshes keep their notice at once. This replaces the part of the owner's rule of 2026-12-22 that covers the keep-alive.

- **Migrated from**: v0.11.0#DF-58 on 2026-12-24 (reason: user-deferred)
- **Migration evidence**: left open by v0.11.0, the last plan of v0.11

#### DF-39 - CI starts the device tests before its emulator has settled

- **Source phase**: v0.11.0 release (CI run 51510362900, 2026-12-23)
- **Plan reference**: docs/archives/v0/v0.11/plans/v0.11.0-gap-cleanup-and-fixes.md, release step
- **Reason**: The app process died in the 19th of 378 device tests, `BenefitTermsFixtureTest`, the first one that opens a web page. The workflow starts the tests as soon as Android reports that it has booted. On the local emulator the same test crashed right after a boot, because Android closed the app for not responding ("bg anr") under high load, and it passed 3 of 3 once the emulator had settled. CI keeps no device log, so the cause there is likely, not proven. The restarted run passed.
- **Suggested next step**: Before the device tests, wait until the emulator's load average falls below a set value, with a time limit, and keep the device log when a run fails. This changes the CI setup, so it needs the owner's approval.

- **Migrated from**: v0.11.0#DF-59 on 2026-12-24 (reason: user-deferred)
- **Migration evidence**: left open by v0.11.0, the last plan of v0.11

#### DF-40 - Release preparation does not check the script checksums

- **Source phase**: v0.11.0 release (pre-tag check, 2026-12-23)
- **Plan reference**: docs/archives/v0/v0.11/plans/v0.11.0-gap-cleanup-and-fixes.md, release step
- **Reason**: v0.11.0 changed `scripts/card_catalog.py` and its test, but `MANIFEST.sha256` still held their old checksums. No local or CI check compares them, so the pre-tag check found it only after the release was merged into `main`. The correction needed two more pull requests (#72 and #73).
- **Suggested next step**: Compare `MANIFEST.sha256` with the committed scripts in the fast validation profile, so a stale checksum fails before a pull request is opened.

- **Migrated from**: v0.11.0#DF-60 on 2026-12-24 (reason: user-deferred)
- **Migration evidence**: left open by v0.11.0, the last plan of v0.11

#### QG-2 - Reminder tap not checked on the phone

- **Source phase**: v0.11.0 Phase 6 (owner's phone check, 2026-12-23)
- **Plan reference**: docs/archives/v0/v0.11/plans/v0.11.0-gap-cleanup-and-fixes.md, sub-task 6.9
- **Reason**: No benefit reminder was available to tap during the owner's checks. `ReminderOpensCardTest` covers the same path on the emulator: app running, app start, Recents and a foreign intent.
- **Suggested next step**: Tap the next real reminder while MileStone is open and confirm that it opens the card. Close this entry then.

- **Migrated from**: v0.11.0#QG-5 on 2026-12-24 (reason: user-deferred)
- **Migration evidence**: left open by v0.11.0, the last plan of v0.11

### Resolved

| ID | Title | Resolved in | Notes |
|---|---|---|---|
