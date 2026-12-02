# Known Gaps - v0.6

**Project**: MileStone
**Status**: in-progress
**Last updated**: 2026-12-01
**Open items**: 0

## v0.6.0

### Summary

| Category | Open | Resolved |
|---|---|---|
| Not implemented (NI) | 0 | 1 |
| Deferred (DF) | 0 | 1 |
| Bugs / regressions (BG) | 0 | 7 |
| Warnings (WN) | 0 | 1 |
| Missing tests / coverage gaps (MT) | 0 | 1 |
| Quality-gate gaps (QG) | 0 | 5 |

### Open Items

#### DF-1 - Legacy G01 - MIGRATED to v0.7.0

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

#### DF-2 - Legacy G02 - MIGRATED to v0.7.0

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

#### DF-3 - Legacy G03 - MIGRATED to v0.7.0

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

#### DF-4 - Legacy G04 - MIGRATED to v0.7.0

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

#### DF-5 - Legacy G05 - MIGRATED to v0.7.0

- **Legacy ID**: G05
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G05); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G05 | Delta SkyMiles needed a sync approach other than manual entry, which was rejected as a decision. Its page went blank after sign-in. Root cause found for United (G06): MileStone's WebViews laid pages out with a zero viewport height, so every `vh` length was 0. Fixed in `WebViewConfig`. Signing in over Site check then showed that Delta asks for a personal or business account and afterward shows its home page with the miles in the header, and the catalog now reads them (`DELTA_XPATH`, synthetic fixture `delta.html`). The first Add program attempt timed out because the hidden browser stayed on the signed-out home page, which shows no form; a headless session with a saved sign-in now opens the program's sign-in page once when its balance page times out signed out. The hidden sign-in then reached the personal or business choice and stopped there (a page with 5 buttons and no fields); after Personal was chosen in the sign-in window, Delta read its miles on every refresh. The hidden sign-in now presses Personal when a page offers Personal and Business. A later remove and re-add of Delta still ended in the sign-in window after 2 to 3 minutes of hidden sign-in, and the stop reason was lost because the phone's log had rotated; since then MileStone keeps its own diagnostics file (hosts, page shapes, stop reasons only). Its first record: the hidden sign-in submitted, landed on a page with 5 buttons and no fields, and waited 2 minutes before stopping as unfinished; the in-run retry then read the miles in 3 s, so the sign-in had worked. Since then, a page after the password that asks for nothing opens the balance page once (unit test in `AutoSignInSessionTest`). Delta's session ends within about 30 minutes, so every keep-alive after that lands signed out; since the quiet keep-alive clarification of [ADR-0005](../../../decisions/0005-sign-in-only-on-open-with-stop-reasons.md), those misses leave the tile unchanged. A manual Refresh took about 98 s; a hidden sign-in now starts at Delta's sign-in page and skips the session read once a read has found the session ended (same ADR, faster sign-in clarification). | One Add program sign-in that finishes without anyone using the phone. | Feasibility record; carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-5 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-5 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

#### DF-6 - Legacy G06 - MIGRATED to v0.7.0

- **Legacy ID**: G06
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G06); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G06 | United MileagePlus does not sync yet. The empty sign-in had one cause: `100vh` measured 0 px in MileStone's WebViews (emulator), collapsing United's sign-in panel. Fixed; the panel now renders, and the catalog opens `/en/us/myunited`, which shows sign-in by itself (the old address was a 404 page). Signing in over Site check (MileagePlus number, password, texted code) showed the number under the MILES heading, and the catalog now reads it (`UNITED_CSS`, synthetic fixture `united.html`). A later remove and re-add still opened the sign-in window. A texted-code box named only by its label (no code-like name or autocomplete) was not recognized; the page script now reads field labels (instrumented fixture `code-by-label.html`), unconfirmed on the live site. The diagnostics file shows the hidden sign-in filling the username, then the password, then stopping on a page with 6 text boxes, no box marked as a code, a "remember this device" checkbox, and text-message wording; United most likely splits the code into one box per digit. The page script now types a code into 4 to 8 single-character boxes (instrumented fixture `code-by-digits.html`), and a stop logs each text box's type, autocomplete token, length limit, and input mode. | One Add program sign-in and one balance read on a device, or the diagnostics file of the next attempt. | Feasibility record; carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-6 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-6 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

#### DF-7 - Legacy G17 - MIGRATED to v0.7.0

- **Legacy ID**: G17
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G17); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G17 | Amex and Capital One stopped as `Password refused` although the saved sign-in worked from the tile menu, and their menus offered no Refresh. Any password form seen after submit counted as refused. Now only a visible site error counts; a form back with no error is unfinished and may be retried, Refresh shows on every syncing tile, and Refresh clears a paused sign-in ([ADR-0005](../../../decisions/0005-sign-in-only-on-open-with-stop-reasons.md), clarification). Why their hidden sign-in leaves the form on screen is not yet known. Capital One stopped as refused again with the same shape (username and password typed, form up about 16 s later, one checkbox, six buttons, no code box, no HTTP error after submit). Since then only an on-screen marker that appeared or changed after typing counts as a refusal, and each stop logs error-marker counts ([ADR-0005](../../../decisions/0005-sign-in-only-on-open-with-stop-reasons.md), error-marker clarification; fixtures `standing-notice-signin.html` and `refused-in-standing-notice.html`). Refresh on the Capital One tile was confirmed on a device to reconnect it with that build. A later global refresh stopped Capital One as refused again, with no message and one non-password box marked invalid; such a box no longer counts as a refusal (ADR-0005, Capital One username clarification), but why Capital One rejects the typed username is unknown. | One Amex stop or success with this build; one Capital One global refresh with the build that ignores a username marked invalid. | ADR-0005; carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-7 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-7 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

#### DF-8 - Legacy G16 - MIGRATED to v0.7.0

- **Legacy ID**: G16
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G16); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G16 | World of Hyatt's automatic sign-in is judged refused after filling only the password. One attempt logged no HTTP error after submit, so Hyatt rejected nothing: the page found no username box, and a password box was still showing afterward. On the emulator Hyatt serves a bot-protection challenge page (two scripts and an iframe, matching Kasada), so its form can be inspected only on a physical device. Since then, a stop like this opens the site instead of asking for the password again. Later attempts met a page with one password box and two buttons; the fill pressed the form's first button, which can be a typeless show-password toggle, so the submit now prefers a Sign in style label and skips reveal toggles (fixture `identity-first.html` proves it). The real flow was then found: Hyatt's email step emails a sign-in link that cannot open in MileStone, and its "Sign in with password" choice, which is not a button or a link with an address, leads to email, password, and last name; signing in by hand that way succeeded. The route search now covers any visible element labeled exactly as the route (fixture `password-route.html` proves it). After a manual sign-in, a refresh on opening reads the balance, but every background keep-alive refresh is sent to `world.hyatt.com`, which is outside Hyatt's allowed hosts, then times out on a near-empty `www.hyatt.com` page. | Confirm the next automatic Hyatt sign-in on a device; find why only the background refresh is sent to `world.hyatt.com` before deciding whether that host belongs in the feasibility record. | Phase 9; carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-8 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-8 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

#### DF-9 - Legacy G08 - MIGRATED to v0.7.0

- **Legacy ID**: G08
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G08); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G08 | The portrait lock does not apply on unfolded foldable screens: Android 16 ignores orientation locks on screens 600 dp wide or more. | None; platform behavior. | Phase 4; carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-9 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-9 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

#### DF-10 - Legacy G11 - MIGRATED to v0.7.0

- **Legacy ID**: G11
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G11); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G11 | Texted-code entry and the "text me" choice have unit coverage but have not run on a live page: no bank asked for a code during the automatic sign-ins tried so far. | A bank that sends a verification text during an automatic sign-in. | ADR-0004; carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-10 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-10 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

#### DF-11 - Legacy G12 - MIGRATED to v0.7.0

- **Legacy ID**: G12
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G12); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G12 | Capital One's first automatic sign-in after a save stopped twice on its verification site and then worked; the controls left on the page were not captured because the phone's log buffer rotated. | The sign-in shape log on the next stop. | ADR-0004; carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-11 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-11 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

#### DF-12 - Legacy G14 - MIGRATED to v0.7.0

- **Legacy ID**: G14
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G14); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G14 | Air Canada Aeroplan cannot sign in by itself: its sign-in form opens only from a button on the Air Canada page, so the hidden sign-in lands on a page it does not recognize. The user signs in once on the site, and again whenever the session ends (it lasted under 26 hours in one test). The hidden sign-in now presses a visible "Sign in" control once on a page with no form; Aeroplan then reaches a third page with only 7 elements and no form, likely an interstitial. A later attempt submitted, went through 11 pages, and stopped on an Air Canada page that is not the account page: no password box, no choice buttons, no send-code button, three text boxes, one checkbox, and 21 buttons. The shape alone cannot tell a verification step from a signed-out page with a booking form. One hidden sign-in submitted on `www.aircanada.com` and read the balance 25 s later without help, the first automatic Aeroplan sign-in on record. | A capture of the signed-out Air Canada page and of the page after "Sign in", to see what the near-empty page waits for. | Phase 8; carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-12 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-12 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

#### DF-13 - Legacy G18 - MIGRATED to v0.7.0

- **Legacy ID**: G18
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G18); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G18 | Delta SkyMiles, Marriott Bonvoy, and United MileagePlus have no private capture, so `ExtractorFixtureTest` skips them by name (3 skips). Their selectors are checked by the synthetic fixtures `delta.html`, `marriott.html`, and `united.html`, and by live reads on a device. Live reads were chosen as the evidence over another capture session. | A capture of each balance page from the capture build, if a selector ever needs rework. | Decision; carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-13 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-13 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

#### DF-14 - Legacy G19 - MIGRATED to v0.7.0

- **Legacy ID**: G19
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G19); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G19 | The WebViews may still send an `X-Requested-With` header naming the app: `WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST` is a restricted API in the current `androidx.webkit` and fails lint `RestrictedApi`, so it is not cleared. Whether the header is absent on a device was never confirmed. | Check one program's request headers on a device, or clear the header once the API is public. | Phase 2; carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-14 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-14 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

#### DF-15 - Legacy G20 - MIGRATED to v0.7.0

- **Legacy ID**: G20
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G20); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G20 | The Phase 2 Site check tool (`SiteCheckActivity`, debug source set only, absent from release and capture builds) is kept, although plan 10.1 expected it gone: it is the tool for the open site evidence of G05, G06, G14, and G16. | Remove it when those gaps close. | Phase 10; carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-15 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-15 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

#### DF-16 - Legacy G21 - MIGRATED to v0.7.0

- **Legacy ID**: G21
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G21); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G21 | A real balance drop of more than 90% (spending nearly all points) is never accepted by a background or manual refresh: `checkPlausible` keeps the old balance as `Implausible`, and only an attended sign-in applies it. | Accept a repeated identical low read, or show the new value with a confirm action. | Tier 3 review; carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-16 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-16 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

#### DF-17 - Legacy G22 - MIGRATED to v0.7.0

- **Legacy ID**: G22
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G22); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G22 | Sign-in edge cases from the Tier 3 hostile review, not reproduced: a refusal the site shows only in a plain element or on the username box is not recognized, so the password may be pressed again and stops as unfinished (blocked on the third); a refusal whose diagnostics callback never returns can end as a retryable timeout without blocking; a standing alert on the page after a sign-in can count as refused; a transient Keystore error deletes the saved sign-in; the opening summary can list a program whose refresh was cancelled. | Watch the diagnostics file for these shapes; fix each with a fixture when one appears on a live site. | Tier 3 review; carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-17 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-17 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

#### DF-18 - Legacy G23 - MIGRATED to v0.7.0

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

#### DF-19 - Legacy G15 - MIGRATED to v0.7.0

- **Legacy ID**: G15
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G15); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G15 | CI cannot run the instrumented suite (`connectedDebugAndroidTest` needs a device) or the private fixture tests (their inputs are gitignored), so both run only on a developer machine. | Run both locally before each release and quote them in the last-phase evidence. | Phase 10; carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-19 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-19 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

#### DF-20 - Legacy G25 - MIGRATED to v0.7.0

- **Legacy ID**: G25
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G25); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G25 | Task T005 (the capture session) is done, but the completion checker can never mark it met: its plan line ends in `(gitignored)`, which the checker reads as the task's file path. Kept by the owner's decision (2026-11-12) rather than editing the frozen plan. | Future plans name a tracked file as the path of an owner step. | v0.2.0 Phase 2 (QG); carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-20 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-20 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

#### DF-21 - Legacy G26 - MIGRATED to v0.7.0

- **Legacy ID**: G26
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G26); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G26 | Task T025 (CI/CD reconciliation) names `.github/workflows/ci.yml` as its path; the comparison found no change needed, so no commit touches that file and the checker cannot mark T025 met. | Future plans name the evidence file as the path of a comparison that may change nothing. | v0.2.0 Phase 6 (QG); carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-21 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-21 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

#### DF-22 - Legacy G31 - MIGRATED to v0.7.0

- **Legacy ID**: G31
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G31); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G31 | A benefit reminder opens its card page by starting the app fresh (the intent clears the task), because `MainActivity` does not pass new intents on and was outside v0.2.0's write paths. | Handle `onNewIntent` in `MainActivity` and route to the card page without a restart. | v0.2.0 Phase 5 (NI); carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-22 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-22 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

#### DF-23 - Legacy G33 - MIGRATED to v0.7.0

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

#### DF-24 - Legacy G34 - MIGRATED to v0.7.0

- **Legacy ID**: G34
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G34); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G34 | During an all-programs refresh on 2026-11-12, Marriott Bonvoy and Hilton Honors stopped as `Timed out`; one or two manual refreshes then read them. A timed-out read is not retried by itself, and the owner expects it to be. | Read the diagnostics lines of the next such stop, then retry a timed-out read once within the same refresh if the cause is transient. | v0.3.0 Phase 1 owner session (BG); carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-24 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-24 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

#### DF-25 - Legacy G35 - MIGRATED to v0.7.0

- **Legacy ID**: G35
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G35); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G35 | A texted code that MileStone reads (Air Canada, 2026-11-12) stays in the phone's Messages. Android lets only the default SMS app delete texts, and MileStone reads them through the incoming-text broadcast, so it cannot delete them. | Decide between leaving the texts, offering a notification that opens Messages, or another code source; deletion itself needs MileStone to be the default SMS app. | v0.3.0 Phase 1 owner session (NI); carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-25 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-25 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

#### DF-26 - Legacy G38 - MIGRATED to v0.7.0

- **Legacy ID**: G38
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G38); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G38 | The capture build no longer saves a balance after a read: to keep the window open it holds back the read events, because `SignInViewModel` saves and closes in one step and is outside v0.3.0's write paths. The capture build is uninstalled after each session, so no stored data depends on it. | Split the save from the close in `SignInViewModel` in a plan that owns `ui/auth/`. | v0.3.0 Phase 1 T001 (NI); carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-26 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-26 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

#### DF-27 - Legacy G41 - MIGRATED to v0.7.0

- **Legacy ID**: G41
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G41); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G41 | Leaving MileStone during a refresh stops it: on 2026-11-12 a refresh whose balance was already read lost its benefits read after 16.8 s (`read=0 ... stop=budget`), and another stopped right after the automatic sign-in; the tile then showed the old update time with no message. | Keep a started refresh running when the app goes to the background (a foreground service or WorkManager work that owns the hidden WebView), or show that it stopped and offer to resume. | v0.3.0 Phase 4 owner check (BG); carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-27 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4
- **Mitigation in v0.5.0**: a benefits read cancelled because MileStone left the screen now starts again the next time MileStone returns, even when no balance is due (`SyncManager.resumeBenefits`; `SyncManagerBenefitsTest.aBenefitsReadCancelledByLeavingTheScreenStartsAgainOnReturn`, which fails without the fix). Observed on the phone on 2026-11-20: "Benefits read for amex started again after MileStone returned to the screen". The balance refresh itself still stops when MileStone leaves the screen, so this item stays open.

- **Migrated from**: v0.5.0#DF-27 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

#### DF-28 - Legacy G46 - MIGRATED to v0.7.0

- **Legacy ID**: G46
- **Source phase**: Inherited v0.3 ledger condition; original source is preserved in the exact legacy row below.
- **Plan reference**: docs/archives/v0/v0.3/known-gaps.md (G46); inherited v0.4 legacy snapshot.
- **Reason**: Existing condition carried into v0.4, outside the delivered Global Search change; preserve its original condition and source.
- **Suggested next step**: Follow the original Action or condition in the preserved legacy row.

| G46 | An earlier full emulator run failed in BridgeFixtureTest teardown: ActivityScenario.close could not reach DESTROYED and last saw PAUSED. The exact case passed alone; no root cause is confirmed. After cold-booting only the unresponsive assigned emulator, the current full suite passes 35/35 without skips or suppression. | Owner: Android test infrastructure maintainer. Retain this historical stability warning; if it recurs, capture lifecycle callbacks and UI-thread state in the full-order run before changing timeouts or suppressing errors. The current local gate is green, but recovery alone does not prove a root-cause fix. | v0.3.0 Phase 4 T025, final-validation.json (WN); carried from [v0.3](../../../archives/v0/v0.3/known-gaps.md) by v0.3.1 on 2026-11-13. |

- **Migrated from**: v0.4.0#DF-28 on 2026-11-20 (reason: user-deferred)
- **Migration evidence**: left open by v0.4.0, the last plan of v0.4

- **Migrated from**: v0.5.0#DF-28 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

#### DF-29 - Extra sign-in success depends on the Rewards balance - MIGRATED to v0.7.0

- **Source phase**: v0.5.0 Phase 4 (T010)
- **Plan reference**: docs/archives/v0/v0.5/development/history/2026-11-20-v0.5.0-phase-4-personal-business.md, Plan delta
- **Reason**: An extra Chase sign-in is recorded as signed in when the site shows the Chase Rewards balance. A business-only login might not show it, and the sign-in would then stay "not signed in".
- **Suggested next step**: Owner adds a second (business) sign-in during live acceptance; if it stays "not signed in", record success on reaching the signed-in dashboard instead.

- **Migrated from**: v0.5.0#DF-30 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

#### DF-30 - Card-selector option ids are masked in captures - MIGRATED to v0.7.0

- **Source phase**: v0.5.0 Phase 3 (T008)
- **Plan reference**: docs/archives/v0/v0.5/development/planning/chase-capture-structure-20261120.json
- **Reason**: The sanitizer masks the selector sheet's radio ids with '#', so the private-capture test checks id presence only. The reader binds cards through an HMAC of the option id, which assumes the live id is stable across visits.
- **Suggested next step**: During live acceptance, refresh twice and confirm the same cards keep their benefits (no duplicate cards); if cards duplicate, bind on the card name and ending instead.
- **Mitigation in v0.5.0**: a complete list that shares no card with a sign-in's coverage now changes nothing (`InventoryOutcome.UNMATCHED`), so changing ids cannot delete every card. The cost is that an account whose cards are all genuinely replaced at once keeps the old cards until a later list shares one.

- **Migrated from**: v0.5.0#DF-31 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

#### DF-31 - Welcome offers are not classified from Chase text - MIGRATED to v0.7.0

- **Source phase**: v0.5.0 Phase 5 (T019 Goal-vs-codebase review)
- **Plan reference**: docs/archives/v0/v0.5/plans/v0.5.0-chase-benefits.md, Goal ("welcome information") and T008
- **Reason**: Chase rows map to listed benefits and the progress bar to a spend tracker; nothing marks a row or tracker as the welcome offer. The plan allows manual welcome setup where the source does not expose it, and that path is unchanged.
- **Suggested next step**: During live acceptance, note whether Chase labels the welcome offer; if it does, classify that wording as the welcome tracker.

- **Migrated from**: v0.5.0#DF-32 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

#### DF-32 - No way to link two cards the app keeps apart - MIGRATED to v0.7.0

- **Source phase**: v0.5.0 Phase 5 (T019)
- **Plan reference**: ADR-0009 identity rules; T004
- **Reason**: When a binding is ambiguous, the app keeps cards separate rather than merging them, and there is no user action to link them.
- **Suggested next step**: Add a "Same card as" action only if the owner sees a duplicate during live acceptance.

- **Migrated from**: v0.5.0#DF-33 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

#### DF-33 - Any phone or number field on the path ends the read as signed out - MIGRATED to v0.7.0

- **Source phase**: v0.5.0 Phase 5 (T018 adversarial pass)
- **Plan reference**: Phase 3 security review (identity-check stop)
- **Reason**: The script stops on any visible tel or number input, or a radio outside the selector, to avoid answering an identity check. A quick-pay amount field or a survey on the dashboard would make every Chase read stop as signed out. No data is lost.
- **Suggested next step**: If live reads stop as signed out while the site is signed in, narrow the check to code fields and radios inside dialogs or forms.

- **Migrated from**: v0.5.0#DF-34 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

#### DF-35 - Chase timing beyond the fixtures - MIGRATED to v0.7.0

- **Source phase**: v0.5.0 Phase 5 (T018)
- **Plan reference**: Owner Generalization Requirement (21+ cards, lazy inventories)
- **Reason**: A selector with more than 20 cards is posted as incomplete (no removals) and not tested; a ten-card account that reloads per card read in 25.4 s on the emulator, but larger accounts may reach the 120000 ms budget, leaving later cards unread until the next refresh.
- **Suggested next step**: Add a 21-card fixture case; read the live per-card time from count-only logs during acceptance.

- **Migrated from**: v0.5.0#DF-36 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Current v0.6 qualification, 2026-11-28**: The inherited 20-card cutoff is repaired with a Chase-only 128-option bound under the unchanged 256 KiB bridge limit. Valid 21-card unit/native input first fails, then all 13 parser/protocol JVM cases and 19 affected native cases pass on identical production APK 4c16fa26. The wrapped worst-case bound passes and bound-plus-one rejects. The 21-card full-reload fixture reads all cards in 53274 ms within the unchanged 120000 ms budget; native129 overflow remains partial128 with selection outside the prefix and preserves a stored absent tail, benefits and coverage. chase-inventory-bounded-proof.json retains all origins, including the corrected native-test constructor compile failure. This is synthetic coverage, not live timing or a guarantee of all128 benefit reads in one pass. DF-35 remains open for live source qualification; no new capture or budget increase is requested.

#### DF-36 - Chase path restart not yet measured live - MIGRATED to v0.7.0

- **Source phase**: v0.5.0 Phase 5 owner live acceptance (2026-11-20)
- **Plan reference**: Definition of Done item 4 (three live reads within 120000 ms)
- **Reason**: Before the fixes, live reads stopped at the menu sheet (`navigation at benefits`, then `noControl at benefits`) and twice at the Benefits page (`navigation at page`, 17161 ms and 27291 ms); one read listed and read all 3 cards in 18069 ms. The page step now waits 25 s and the path restarts once from the dashboard, both proven only on the Chase-shaped emulator fixture.
- **Suggested next step**: Read the count-only `chase benefits` lines after the next three phone refreshes; if `benefits path started over` is followed by another stop, compare its `counts (...)` line with the captured structure before changing selectors.

- **Migrated from**: v0.5.0#DF-37 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

#### DF-37 - Bundled card artwork and product list need upkeep - MIGRATED to v0.7.0

- **Source phase**: v0.5.0 Phase 5 owner live acceptance (2026-11-21)
- **Plan reference**: ADR-0009 amendment 2026-11-21
- **Reason**: `CardProducts` (70 products) and its JPEG artwork were researched on 2026-11-20: current products from the issuers' pages, five older Chase cards from card review sites, and some names written from the researcher's knowledge. No real image of the classic Chase Sapphire was found, so it shows the Sapphire Preferred image. The images are the issuers' trademarked artwork, bundled for this personal app. New or renamed products show the drawn card face until the list is refreshed.
- **Suggested next step**: Refresh the list when the owner adds a card that shows the drawn face; decide before any public distribution whether the issuers' artwork may ship.

- **Migrated from**: v0.5.0#DF-38 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

#### DF-38 - Chase home-page grouping seen in one capture - MIGRATED to v0.7.0

- **Source phase**: v0.5.0 Phase 5 owner live acceptance (2026-11-21)
- **Plan reference**: ADR-0009 amendment 2026-11-21 (`homeGroup` selector)
- **Reason**: The grouping (`[data-testid=account-accordion-subdivision]`, a "PERSONAL" heading, a business name for the other group) appears in the 3-card capture only; the 2-card personal-only capture has no groups. A page without groups simply sends no flags, and the product rules still apply.
- **Suggested next step**: After a live read, confirm the business card stays under Business when its name and the product list do not already say so.

- **Migrated from**: v0.5.0#DF-39 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

### Missing Tests And Source Qualification

### Quality-Gate Gaps

None.

### Resolved

#### BG-7 - Offers source updates temporarily remove visible rows

- **Source phase**: v0.6.0 Phase 5 owner report and independent source review, 2026-11-29.
- **Plan reference**: T016/T018 and development/planning/offers-live-update-stability-20261129.md.
- **Reason**: The owner confirms dashboard/list count agreement but sees Offers blinking. Source identity checks discard the preceding prepared/grouped results during asynchronous replacement, temporarily removing every offer tile. Metadata invalidations and enrollment confirmations can repeat this; the card-level sorter has the same issue. The projection-retention correction is implemented and the original intermediate-frame reproduction fails before the fix. All four real Compose live-update controls pass afterward, including metadata/expanded-details retention, addition/scroll retention, changed-query isolation and immediate withdrawal. The original focused aggregate remains FAIL on changed handbook inputs; no full-candidate or installed acceptance is inferred. Installed source 81715b31 passes full-local validation and all 290 native cases with paired combined coverage 13332/14481 (92.07%). The verified phone window completes, but absence of blinking has not been visually established, so live acceptance remains open. The later diagnostic source 6e315440 has separate qualification and cannot inherit this pass. Evidence: amex-offers-stability-green/result.json; amex-offers-stability-independent-review.json; chase-caller-budget-complete-qualification/running.json.
- **Suggested next step**: Retain matching computed content during background replacement, immediately withdraw removed/revoked/exact-version mismatches, preserve query/filter context, stable keys and expanded/scroll state, and verify intermediate Compose frames before current-source qualification.

- **Resolved in**: v0.6.0 Phase 5 source/installed qualification, 2026-12-01. The owner answers Stable for Offers on current installed APK 7a6428eb, after the unchanged live-update projection retention and current full/native qualification. The actual four intermediate-frame controls and current299-case suite remain the automated evidence; owner-offers-stability-acceptance.json is the installed visual source fact. Evidence: reports/amex-refresh-progress-followup-20261130/independent-final-review-dispositions.json, owner-offers-stability-acceptance.json and phone-amex-final-export-reference.json.

#### MT-1 - Chase policy holds and partial read need source qualification

- **Source phase**: v0.6.0 Phase 5 installed-source observation, 2026-11-30.
- **Plan reference**: T017/T018; development/planning/chase-policy-hold-reasons-20261130.md.
- **Reason**: The qualified installed build completes a 125.06-second visible window with 21 samples and current APK verification. Chase signs in successfully, reads three accounts and confirms two additions. One read is partial; 31 other prepared actions have Add, current expiry and details but remain Unverified. The generic policy result cannot identify the rejecting branch. This does not prove those offers ordinary or a production policy defect. Prior full qualification remains bound to installed source 81715b31.
- **Current source evidence, 2026-11-30 UTC**: Qualified installed source 6e315440 completes the request-bound 125.33-second window with fourteen samples and APK verification. It records five issuer-confirmed additions, sixteen CARD_CAPACITY, nine ACTIVATION_CLAUSE and one CONTEXT label. Only events inside that window are counted. A partial 168-row read and complete 158/106-row reads remain distinct. These labels identify branches, not proof that every held offer is ordinary. The owner phone step is fulfilled.
- **Local correction evidence**: Public-rule ordinary-clause regressions reproduce the held purchase/add wording. Two independently confirmed person-scope and paid-action boundary findings are corrected; the final 37-case JVM gate and lint pass, and fresh independent compiled execution confirms all ten new cases plus the policy probe. Two native startup failures retain zero current cases; the current controlled attempt clears all startup guards and runs the selected nine-case Gradle command. No current native or whole-candidate pass is claimed.
- **Suggested next step**: Complete the selected native flows and fresh full-source qualification, then inspect remaining live holds. Preserve every explicit restriction, role, identity and issuer-confirmation guard. Keep unknown context and partial-read qualification separate; no new capture or manual Refresh is requested.

- **Resolved in**: v0.6.0 Phase 5 source/installed qualification, 2026-12-01. Current source c14a543a passes the full local895-case and native299-case functional/coverage gates. The current installed APK reads a later complete/APPLIED cycle of169/159/102 rows and records one issuer-confirmed ADDED/applied action. Named CARD_CAPACITY, ACTIVATION_CLAUSE and CONTEXT outcomes provide the requested branch-level live inspection. Unknown eligibility is distinct from zero unknown enrollment in those list summaries: UNKNOWN/UNVERIFIED offers remain conservative pending outcomes, not added offers. Neither every hold nor every term is declared correct/ordinary; a demonstrated false hold would be a new actionable finding. Earlier PARTIAL observations remain retained. Independent standards review supports this bounded qualification disposition only; no new capture, timing waiver or release approval. Evidence: reports/amex-refresh-progress-followup-20261130/independent-final-review-dispositions.json, owner-offers-stability-acceptance.json and phone-amex-final-export-reference.json.


#### BG-5 - Same-ending Amex product change retains old product data

- **Source phase**: v0.6.0 Phase 5 owner follow-up, 2026-11-28.
- **Plan reference**: T016 and the refresh-targets follow-up plan.
- **Reason**: The owner confirms the changed Amex card kept its ending. The same-key known-product reset and partial-name deferral defects were reproduced and corrected. The real coordinator/Room boundary then exposed partial-product benefits overwriting old data before its new product name qualified; that is also corrected. All 21 repository/integration cases now pass, preserving identity/preferences, confirmed history, uncertain actions and partial old-product data. Current full-local and complete native runtime pass with 92.0% paired combined coverage. Installed source acceptance remains open.
- **November 30 follow-up**: The catalog gives generic Hilton Honors and Hilton Aspire equal keyword scores; the full Aspire name reproduces the wrong match. A reviewed one-line specificity correction is implemented after genuine owner approval of its first preservation baseline. Focused tests and actual source acceptance of the upgraded card remain separate; this item stays open.

- **Suggested next step**: Reproduce a known catalog product change with the same key, retain the card identity/preferences, retire old product-specific data only on authoritative evidence, and verify complete, partial, cosmetic-rename and uncertain-action preservation controls.

- **Resolved in**: v0.6.0 Phase 5 installed acceptance, 2026-12-01. The owner confirms the upgraded card name is correct on installed APK 7a6428eb. The approved catalog specificity correction and same-key preservation controls pass in current full/native qualification; no account values are exported. Evidence: reports/amex-refresh-progress-followup-20261130/owner-amex-benefits-acceptance.json, phone-amex-card-counts-current.json and phone-amex-final-export-reference.json.

#### BG-6 - Empty Amex Rewards prevents reading its Benefits View all list

- **Source phase**: v0.6.0 Phase 5 source stabilization, 2026-11-29.
- **Plan reference**: T018 and development/planning/amex-empty-rewards-view-all-20261129.md.
- **Reason**: The installed source confirms the fourth card switch but logs zero Rewards trackers/listed entries, View all present, bottom false and timeout after 22962 ms. The card fails before opening its existing Benefits list. This does not identify it as the owner's changed product. The exact-card fallback and unread-section preservation are implemented; both new real WebView fallback controls and the other 18 selected native controls pass. The original focused aggregate remains FAIL because handbook inputs changed during that attempt; it is not a whole-candidate pass. Installed source 81715b31 separately passes all full-local groups (859 cases, zero failures/errors, 14 existing skips), all 290 native cases with zero failures/skips and paired combined coverage 13332/14481 (92.07%). Its verified 125.06-second phone window has 21 samples, but does not observe this fallback, so live source acceptance remains open. The later diagnostic source 6e315440 has separate qualification and cannot inherit this pass. Evidence: phone-installed-startup-222142.json; amex-offers-stability-green/result.json; canonical-full-chase-caller-budget/results/full-windows.json.
- **November 30 follow-up**: Current safe diagnostics show one activity read followed by a switched standalone View all response, then a budget stop with one applied and three failed cards. The state machine rejects an otherwise readable list because no preceding Rewards message announced it. The current correction requires the native requested card, qualified current View-all page and fresh nonce, admits LISTED coverage only, preserves unread trackers and advances to later cards. A page-local switch flag is not required after a full document reload. Its core reproduction fails before correction; focused and real WebView qualification are in progress. This item stays open.

- **Suggested next step**: At the existing deadline, use only the qualified Benefits View all control for the exact selected card, preserve unread tracker coverage and the second-page cutoff, then verify actual bridge, storage preservation and current qualification. No new timeout, capture or merchant-offer action.

- **December 1 local proof**: The corrected same-card route passes 47 affected unit cases, both APK builds/lint and all eight actual emulator cases with unchanged pinned inputs. When the unchanged budget permits, it follows an existing same-origin Rewards anchor once to read trackers; no address is constructed or exported. Missing, stalled, unavailable-card and budget-cutoff cases preserve qualified listed data, report partial freshness and continue later cards. A successful second list replaces the first without duplicates. Matching section generations prevent list-only timestamps from implying fresh trackers. Six exact-run progress images are visually reviewed. The first full attempt retains one stale unit-label failure and a handbook focus failure; the label is corrected and isolated unchanged handbook proof passes. New full qualification and installed acceptance remain open, so this gap is not resolved.

- **Resolved in**: v0.6.0 Phase 5 installed acceptance, 2026-12-01. The current installed read finishes in 84369 ms within the unchanged 120000 ms budget: four cards read/applied, complete inventory, zero failed cards, zero dropped entries and stop none. Count-only page diagnostics observe trackers on all four card routes. The owner confirms all four cards updated. No universal future-source claim or per-credit-value assertion is made. Evidence: reports/amex-refresh-progress-followup-20261130/owner-amex-benefits-acceptance.json, phone-amex-card-counts-current.json and phone-amex-final-export-reference.json.


#### QG-5 - Current ordinary-clause candidate native failures

- **Source phase**: v0.6.0 Phase 5 ordinary-clause correction, 2026-11-30.
- **Plan reference**: T016-T018; development/planning/chase-ordinary-clauses-20261130.md.
- **Reason**: The current 37-case JVM/lint gate passes, with independent compiled verification of both corrected review findings. Two native startup attempts fail before any current case. The controlled nine-case run finishes with six assertion failures and zero skips, including an unchanged ordinary-offer control with no mutations. Current fixture output shows main-thread frame stalls up to 10882 ms, and host memory load is 94%; this is not a demonstrated policy regression or a passing native gate. The automatic full-validation chain correctly stops before full qualification.
- **Recovery evidence, before final qualification**: reports/offers-dashboard-followup-20261127/chase-ordinary-clauses/fee-boundary-native-controlled/result.json and native-stall-measurement.json retain failures. The verified owned emulator is cold-restarted without wiping data or changing its 2048 MB/four-core settings; recovery PASS. The same nine cases pass on the recovered emulator with zero failures/skips and unchanged source d1df55a9. The fresh full-local profile passes all seven groups with 877 unit cases, zero failures/errors and 14 existing skips. Responsive System UI preflight passes, and all 292 declared native cases with paired coverage are running; Search/security/report and the final chain result remain pending. No phone tests, new installation, source edit, weakened assertion or deadline change occurs during recovery.
- **Suggested next step**: Require the unchanged selected native cases to pass, then complete fresh full-source local/native/coverage/Search/security/report qualification. If recovery does not resolve the failures, reproduce the actual failing stage before another change or retry. Keep this gap open until current-candidate proof is complete.

- **Resolved in**: v0.6.0 current ordinary-clause qualification, 2026-11-30 UTC. Source d1df55a9 passes all seven fresh full-local groups (877 unit cases, zero failures/errors and 14 existing skips), all 292 native cases with zero failures/skips, combined coverage 13354/14504 (92.07%), optimized Search p95 41.8256 ms <=200 ms with thirty samples, three warmups, preservation and original display restored, current metadata security and canonical report reconciliation. Five exact-run synthetic images are visually reviewed with the retained large-text navigation limitation. The failed six-assertion attempt and both startup failures remain preserved; no source, assertion, app deadline or emulator-setting changes occur during recovery. This closes the local current-candidate quality gate, not MT-1 live source acceptance or release. Evidence: reports/offers-dashboard-followup-20261127/ordinary-clauses-complete-qualification/result.json; current-ordinary-clauses-reconciliation-first-reconciled/summary.json; ordinary-clauses-ui/visual-review.json.

#### QG-4 - System UI startup ANR invalidates current native rendering proof

- **Source phase**: v0.6.0 Phase 5 diagnostic qualification, 2026-11-30.
- **Plan reference**: T018 and development/planning/chase-policy-hold-reasons-20261130.md.
- **Reason**: Source 6e315440 passes all 867 full-local cases but its complete 290-case native run ends FAIL with 23 failures, zero skips and unchanged source. Failure element text, rather than empty JUnit message attributes, identifies 22 screenshot guards detecting the actual System UI ANR dialog and one IME-visibility timeout. The emulator-only screenshot confirms that dialog holds focus. Android DropBox records SystemUIService startup exceeding 20059 ms just after boot, before the later UI failures. Boot completion alone therefore did not establish responsive System UI. No claim is made that this explains every possible platform failure or the live Chase holds.
- **Recovery evidence, 2026-11-30 UTC**: The first controlled attempt cannot attach after the old emulator disappears; none of its four selected cases executes. The owned AVD is restarted with unchanged settings and no data wipe, and all four unchanged rendering/IME controls then pass. The responsive System UI preflight passes before hidden recovery controller PID 34020 starts complete native/coverage. This gap remains open pending complete current qualification.
- **Suggested next step**: Preserve the failed run and assert the owned emulator has no active instrumentation before recovery. After the observed Wait action, verify the ANR window is gone and the System UI client dump completes; run the unchanged normal/large and IME controls, then complete current native/coverage, Search, security and report qualification. Retain valid unchanged full-local proof. Never remove the screenshot guard, increase app/test limits, wipe data or infer a full pass from focused recovery checks.

- **Resolved in**: v0.6.0 current diagnostic qualification, 2026-11-30 UTC. The responsive owned emulator passes all four unchanged affected controls, then all 290 native cases with zero failures/skips and combined coverage 13342/14492 (92.06%). Exact source 6e315440 also retains its valid 867-case full-local proof, passes Search p95 70.2218 ms <=200 ms with 30 samples, three warmups and preservation, passes current security and canonical report reconciliation. The seven-stage recovery receipt is PASS and explicitly identifies retained steps as not executed. Five exact-run synthetic UI images are visually reviewed without a System UI obstruction. Original ANR/IME and attach failures remain unchanged; no universal startup-cause claim, assertion relaxation or timeout change is made. This closes current local qualification, not MT-1 source acceptance or release. Evidence: reports/offers-dashboard-followup-20261127/policy-reasons-recovered-qualification/result.json; current-policy-reasons-recovered-reconciliation-first-reconciled/summary.json; policy-reasons-recovered-ui/visual-review.json.


| ID | Title | Resolved in | Notes |
|---|---|---|---|
| BG-7 | Offers live updates remain stable | v0.6.0 Phase 5 installed acceptance | Current owner Stable answer and passing intermediate-frame controls; no absence-of-complaint inference. |
| MT-1 | Current Chase source and hold branches qualified | v0.6.0 Phase 5 bounded source qualification | Complete169/159/102 cycle and issuer confirmation; UNKNOWN/UNVERIFIED holds remain pending; no claim every hold correct/ordinary. |
| BG-5 | Same-ending Amex product name updates correctly | v0.6.0 Phase 5 installed acceptance | Owner confirms upgraded card name on APK 7a6428eb; preservation controls retained. |
| BG-6 | All Amex Benefits card routes update | v0.6.0 Phase 5 installed acceptance | Four read/applied, zero failures, complete inventory; owner confirms all four updated; 84369 ms within unchanged budget. |
| QG-5 | Current ordinary-clause candidate passes complete qualification | v0.6.0 local qualification | Source d1df55a9: 877 unit/292 native, 92.07% coverage, Search p95 41.8256 ms; security/report PASS; live source and release remain separate. |
| NI-1 | Stop and actual refresh progress qualified | v0.6.0 current local qualification | Independent evidence review; no hosted or live-source waiver. |
| BG-4 | Benefits refresh honors selected program/card | v0.6.0 current local qualification | Independent evidence review; no hosted or live-source waiver. |
| BG-1 | Current complete native runtime qualified | v0.6.0 current local qualification | Independent evidence review; no hosted or live-source waiver. |
| QG-3 | Complete current native qualification passes | v0.6.0 Phase 5 caller-budget correction | Source 81715b31: 859 local cases, 290 native cases, 92.07% combined coverage, Search p95 52.1335 ms, security and report PASS; installed-source acceptance is separate. |
| QG-1 | Fulfilled legacy Capture blocker repaired natively | v0.6.0 supported repair | Owner-approved native commands; current check verifies normal unmet predicates, without a blocker or completion claim. |
| QG-2 | Current optimized Search meets the unchanged local limit | v0.6.0 Phase 5 current qualification | Source d1824377 passes 30 measured samples and three warmups at the required viewport: p95 61.483759 ms <=200 ms. Hosted integration remains independently required. |
| BG-3 | Dashboard aggregate added-offer counts agree | v0.6.0 Phase 5 local repair | Actual RED, all 30 affected native cases, normal/large text visual review and independent review pass. Live Ink enrollment and complete qualification remain separate. |
| BG-2 | Startup Offers honors its on-open preference | v0.6.0 Phase 5 local repair | Actual RED, 115 affected unit cases and one real WebView/Room boundary case pass; full corrected-candidate qualification remains separate. |
| DF-34 | Legacy sign-out preserves the declared segment | v0.6.0 Phase 5 local repair | Expected RED, 39 JVM and 2 native cases pass; production APK matches. Full qualification remains separate. |
| WN-1 | Hosted Search benchmark p95 sits near its 200 ms limit | Search stability prerequisite, PR31 | Four guest CPUs and verified runtime compilation; first required hosted CI passes at p95 103.092919 ms, unchanged 200 ms limit. [Evidence](development/search-latency-stability.md). |

#### DF-34 - The first sign-in returns as Personal after it is signed out

- **Source phase**: v0.5.0 Phase 5 (T018)
- **Plan reference**: T005, T010
- **Reason**: Signing out the first Chase sign-in while extra sign-ins remain deletes its connection row; it is recreated as Personal on the next sync, so a Business declaration must be set again.
- **Suggested next step**: Keep the row and its declaration and clear only its coverage.

- **Migrated from**: v0.5.0#DF-35 on 2026-11-21 (reason: user-deferred)
- **Migration evidence**: left open by v0.5.0, the last plan of v0.5

- **Resolved in**: v0.6.0 Phase 5 local repair, 2026-11-28. The original declaration, identity, order and added time are retained while coverage/inventory freshness clear atomically. Shared benefits/reminders and other sign-ins remain; orphan data is removed; retained Offers links cannot resolve without coverage. legacy-declaration-proof.json maps the valid RED, 39 JVM cases and two real Android database cases to the same production APK 482056ab. Existing session/profile/vault sign-out is unchanged. Independent review supports this narrow resolution only.

#### WN-1 - Hosted Search benchmark p95 sits near its 200 ms limit

- **Source phase**: v0.5.0 release readiness, PR #23 attempt 1 (run 44883878887, 2026-11-21)
- **Plan reference**: CI `optimized-search-performance` group; v0.5.0 last-phase evidence, Publication and integration
- **Reason**: On unchanged Search code the hosted API 36 emulator measured p95 211.686723 ms (one run) and 185.321134 / 185.95769 ms (others), against the unchanged 200 ms limit; v0.4 hosted runs measured 170.9 to 182.8 ms. Interleaved local runs show no v0.5 regression (release head 115.1 and 138.0 ms, Phase 5 84.6 and 141.1 ms). The margin on hosted runners is about 15 ms, so ordinary runner variance can fail a release.
- **Suggested next step**: Profile the `all_entities` query (about 120 ms to results and 110 ms to draw in the hosted diagnostics) and cut main-thread work in result preparation or drawing, so hosted p95 has a clear margin without raising the limit.

- **Resolution**: PR31 integrated as 774a87b after required green run 45044336925. Scheduler evidence identified guest CPU contention; the benchmark now verifies four guest CPUs and AOT compilation. Hosted p95 is 103.092919 ms; a deliberate 250 ms delay still fails locally. The original warning and proposed investigation above are retained as history, not current open work. This single successful hosted qualification does not guarantee absence of all future runner variance.

#### BG-2 - Startup program work bypasses the Offers-on-open setting

- **Source phase**: v0.6.0 Phase 5 separate mandatory independent Goal review, 2026-11-28.
- **Plan reference**: T007/T016/T018, default-on independent Offers refresh preference and the current owner page-refresh contract.
- **Reason**: Static tracing of source7bd29d4f finds that AppContainer launches startup balances before reading the preference and gates only refreshOffersAll. Successful due/reconnect reads still schedule Offers through startBenefits and complete inventory; interrupted work can also replay. With Refresh offers when app opens off, startup can therefore still read and add Offers. current-goal-review-7bd29d4f.json records the independent P1 finding. Reproduction is being added; no fix is yet claimed.
- **Suggested next step**: Snapshot the preference before startup, carry immutable request scope through immediate/post-inventory/resumed/interrupted paths, and prove broader manual refresh still completes its full chain in either overlap ordering. Preserve default-on, source/action guards and pending work. This is an unfinished owner requirement, not an accepted deferral.

- **Resolved in**: v0.6.0 Phase 5 local repair, 2026-11-28. The preference is read before startup work and its immutable scope reaches immediate, resumed, interrupted and post-inventory paths. Original job scopes remain unchanged when broader manual work joins; that request performs its required follow-up. Queued post-inventory work is retained and joined outside the program lock. startup-off-policy-red records an actual behavior failure. startup-policy-functional-green passes all 115 affected cases, including the strengthened protected-result assertion, and one actual emulator WebView/Room startup-to-explicit-refresh case with no startup Offers reads/actions. Production APK ddcb891f is unchanged between the first focused pass and this strengthened check. The independent production review finds no additional defect; complete current qualification, BG-1 and all operational gates remain open.

#### BG-3 - Dashboard aggregate totals include unadded offers

- **Source phase**: v0.6.0 Phase 5 independent Goal review, 2026-11-28.
- **Plan reference**: T016 and the owner requirement for corresponding added offers per card and total, including program.
- **Reason**: Overall and program totals count every current offer while per-card rows count only ADDED offers. The real emulator regression summary-added-count-red reproduces four overall offers instead of two added offers; the stored list must continue displaying current unadded and unknown offers.
- **Suggested next step**: Apply the same current-and-added predicate to the two aggregate totals, pass the mixed-state native regression and normal/large-text UI cases, then qualify the resulting candidate. This is a new independent Goal finding; the original Tier 3 fix_rerun_cycles_used remains 3. Live Ink enrollment acceptance is separate.

- **Resolved in**: v0.6.0 Phase 5 local repair, 2026-11-28. The overall and program predicates now match the existing current-and-ADDED card predicate. summary-added-count-green passes all 30 actual Offers navigation cases, zero failures/skips, with source 8ba9df09 and APK aeb46fe2. The mixed-state regression verifies two aggregate added offers against card counts 1+1+0, keeps four current browsing results, excludes expired/unlisted records and preserves supplied snapshots. Three synthetic frames were inspected: mixed states and normal/large text. Independent review reports no further finding. Complete current qualification, live Ink/source acceptance and native approval reconciliation remain open.

#### QG-2 - Current local Search timing exceeds the unchanged limit

- **Source phase**: v0.6.0 Phase 5 full-plan qualification, 2026-11-25.
- **Plan reference**: T014/T015/T018 and the optimized-search-performance contract.
- **Reason**: The current candidate at source fingerprint c9a508d790ab221eb47ca2c227a767862bb171997460615e5eb5857d1bbf1197 completed all 30 samples and three warmups with preservation passing at the required 1080x2340 viewport, but p95 was 202.949559 ms against 200 ms. The actual native assertion failed. reports/phase5-search-fixed-viewport retains metrics, artifact hashes, JUnit and cleanup/restoration evidence. The earlier compiler wait and 2400-pixel viewport mismatch remain separate failed attempts and supply no timing qualification. No source regression or environment-only cause is established by this one valid run.
- **Suggested next step**: Finalize the pending scanner policy and supported native record repair, then qualify the same artifact-bound workload on the intended hosted integration runner, which the owner identifies as the deciding measurement. Retain this local failure, keep the 200 ms limit and require green CI result before merge. Do not blindly rerun locally, call the current full/platform gate green, or treat this entry as an accepted waiver.

- **Resolved in**: v0.6.0 Phase 5 current local qualification, 2026-11-28. current-summary-search-timing/verification.json records an actual PASS at source d1824377621ea10b12552ccba098e3f84d4092169a8ee8d9cddd2dfa8f7305a2. All 30 observations and three warmups match the canonical workload, artifact identity and 1080x2340 viewport, with preservation passing and p95 61.483759 ms against the unchanged 200 ms limit. The original 1080x2400 display is restored. The earlier valid c9a508d7 failure is retained; no cause is inferred from this newer candidate passing. This is one current-source check, not a retry of that older source. Required hosted Search and integration checks remain open.

#### QG-1 - Fulfilled technical Capture blocker has no recorded repair probe

- **Source phase**: v0.6.0 Phase 2 native continuation check.
- **Plan reference**: T003 and final native completion/publication gate.
- **Reason**: The saved platform-unavailable blocker requests Capture identity/coverage evidence and has an empty request object. That evidence is now obtained, but the installed record resolve command requires the exact previously recorded verification command. No such command exists; the legacy Continue resolver is limited to no-progress blockers. Do not invent a probe, forge an answer or edit the signed record. The owner request is fulfilled and no manual capture remains.
- **Suggested next step**: Use or repair the supported native continuation path for this exact legacy technical blocker. Retain the new phase qualification receipt. Authorized reversible local work can continue, but publication and native plan closure must verify after the record is repaired. This is not an accepted final-gate waiver.

- **Current verification, 2026-11-28**: The supported read-only `check_plan_completion.py check` for the original session now exits 3 with "BLOCKED: record-tampered" and empty predicates; `reports/offers-dashboard-followup-20261127/native-controller-current-page-controls-check.json` retains the exact result. The saved record predates the installed controller update, but no cause is inferred from that timing. The earlier technical Capture request is fulfilled; no new capture or approval replay is requested. Owner: Nexus-Hub native controller maintainer. Next step: verify or repair this exact existing record through a supported path, then rerun its verification. Do not hand-edit, re-sign, fabricate approval or waive publication/closure checks.

- **Resolved in**: v0.6.0 supported native repair, verified 2026-11-29. The owner-approved native plan amendment and legacy-blocker resolution are complete. The current supported check returns INCOMPLETE with the normal predicate list and approval.remote met, without platform-unavailable or record-tampered. reports/offers-dashboard-followup-20261127/native-controller-reviewed-normal-check.json retains the exact command, result and observation time. No record is edited or signed by hand and no approval is fabricated or replayed. Remaining local evidence, tasks, integration, release and cleanup predicates stay open; this resolves only the legacy-controller blocker.

#### NI-1 - Stop and actual refresh progress need qualification

- **Source phase**: v0.6.0 Phase 5 owner follow-up, 2026-11-28.
- **Plan reference**: T016/T023-T026 and development/planning/refresh-targets-progress-and-inventory-20261128.md.
- **Reason**: The owner requested a usable Stop action and actual connection, verification, Benefits and Offers progress. The old control was disabled while busy. Prior scoped proof passes 180 unit and 38 native cases plus lint, and four normal/large-text images were inspected. Actual reader/action card events are wired. The following ten-case concurrency check passes, including queued Stop and owned sign-in cleanup. Current full-local (829 unit cases) and complete native runtime (275 cases) pass, with 92.0% paired combined coverage and three current UI images inspected. Current optimized Search passes at p95 83.081212 ms <=200 ms with 30 measurements, three warmups, preservation and display restoration verified. Installed acceptance remains open.
- **Suggested next step**: Verify owned cancellation, unrelated-program preservation, actual stage transitions and normal/large-text feedback. Preserve uncertain issuer attempts; do not fabricate timer progress.

- **Resolved in**: v0.6.0 current local qualification, 2026-11-29. Current source fd3d53d6 passes all 284 native cases, including progressShowsActualStagesAndStopDoesNotOpenAConfirmation and lifecycle cancellation controls. All 10 ScopedPageRefreshTest JVM cases pass in current full-local JUnit, covering queued Stop, owned sign-in cleanup, unrelated-program preservation and event-driven stages. Existing normal/large-text refresh frames were visually reviewed. Independent review supports implementation-gap closure; additional owner-phone UI testing is optional acceptance. No universal issuer or hosted claim is made. Evidence: reports/offers-dashboard-followup-20261127/current-gap-evidence-review-20261129.json and complete-runtime-confirmed-offers-delta-reviewed/cases.json.

#### BG-4 - Benefits refresh ignores the selected program or card

- **Source phase**: v0.6.0 Phase 5 owner follow-up, 2026-11-28.
- **Plan reference**: T016/T023-T026 and the refresh-targets follow-up plan.
- **Reason**: ProgramBenefits uses the global Benefits handler and CardBenefits has no refresh handler in the installed build. The local target-aware coordinator, readers and action queue are implemented. The scoped 180-unit/38-native check verifies target propagation through confirmation, production readers and exact-card queue selection. A later ten-case correction prevents selected-card wait cycles and preserves another card when a queued request is stopped. Current full-local and complete 275-case native runtime pass, including selected scope and queued Stop; three rendered refresh states are inspected. Installed acceptance remains open.
- **Suggested next step**: Prove selected program/card propagation through header and pull confirmation, actual production readers, exact-card actions and local persistence. Unselected cards must not be read, enrolled or rewritten.

- **Resolved in**: v0.6.0 current local qualification, 2026-11-29. Current native 284 PASS includes benefitsRefreshFollowsTheFilteredProgramAndSelectedCard, selected Amex/Chase production readers and exactCardReadStoresAndQueuesOnlyTheSelectedCard. The current ScopedPageRefreshTest suite verifies that excluded programs and cards are not read, enrolled or rewritten, with header/pull confirmation coverage. Independent review supports this implementation-gap closure. Live Ink and other source acceptance remain separate. Evidence: reports/offers-dashboard-followup-20261127/current-gap-evidence-review-20261129.json and complete-runtime-confirmed-offers-delta-reviewed/cases.json.

#### BG-1 - Complete native run intermittently fails before restriction evaluation

- **Source phase**: v0.6.0 final stabilization after the owner page-controls update, 2026-11-28.
- **Plan reference**: T018 and independent-card enrollment/source qualification.
- **Reason**: The unchanged installed candidate source 663a99c5 completed all 262 native cases with one failure and zero skips. unverifiedRestrictionOnFirstCardDoesNotBlockIndependentSecondCard expected RESTRICTION_UNVERIFIED but retained SOURCE_UNVERIFIED. Both mutation/count assertions passed: only the independent second card added. The saved first-card event is stage OPEN, evidence DOCUMENT, renderer 0,0, failed true; the precise navigation cause is not established. Coverage did not execute. The exact unchanged APK then passes the isolated case, which is diagnosis only, not a fix. Preserve both receipts under complete-runtime-page-controls-standard-effects and action-policy-isolated-checked.
- **Suggested next step**: Owner: MileStone implementation maintainer. Use the bounded action-port-navigation-diagnostic run to distinguish blank-commit timeout, main-frame error or renderer loss; correct only the confirmed cause, preserve source/restriction guards and exact assertions, then run justified affected and complete qualification. No blind full rerun, timeout increase, waiver or retry-budget reset.

- **Current diagnosis, 2026-11-28**: The bounded diagnostic class completes all 28 cases with zero failures/skips at source 6b926a7e, APK f9131491, with no behavioral correction. navigation-event-classification.json records 114 blank events: only the intentional never-commit negative case is false (2004 ms); all actual commits complete within 769 ms. The original failed case now commits at 235/221/94 ms and passes. No main-frame error or renderer-gone event occurs. This does not explain or resolve the failed complete run. The diagnostic APK remains emulator-only. Preserve the stage logs for a causally informative recurrence; do not mark BG-1 resolved or blindly repeat comprehensive validation. The next required live issuer check still needs the owner to unlock the connected phone.

- **Resolved in**: v0.6.0 current local qualification, 2026-11-29. Missing-renderer-callback RED/GREEN proves a real lost-notification defect. The later 280-case failure and deterministic delayed-blank RED/GREEN prove and correct the transition-deadline defect. Current native 284 PASS includes both former failing cases, both new regressions and paired combined coverage. Independent review finds no further local test obligation. The exact cause of the original 262-case incident was never reconstructed and is not retrospectively assigned to the separate notification reproduction. All original failures, diagnostic no-reproduction evidence and the original Tier 3 counter 3 are preserved. This closes current local runtime qualification only; live Ink/source acceptance, hosted CI and release remain open. Evidence: reports/offers-dashboard-followup-20261127/current-gap-evidence-review-20261129.json and complete-runtime-confirmed-offers-delta-reviewed/cases.json.

#### QG-3 - Current complete native qualification outlives its host and fails

- **Source phase**: v0.6.0 Phase 5 current Amex Benefits and Offers stability qualification, 2026-11-29.
- **Plan reference**: T018 and development/planning/offers-live-update-stability-20261129.md.
- **Reason**: Source a7b88b6d passes all seven full-local groups and 856 unit cases with zero failures/errors and 14 existing skips. The complete 290-case emulator command reaches its unchanged 5400-second host limit before producing final JUnit or coverage. Eight retained pre-timeout failures include five wait expirations and three Chase result assertions. Android instrumentation continues after the host tree stops and later reports 290 tests with 47 failures; 31 retained post-timeout failures are screenshot null-bitmap exceptions. These incomplete observations do not establish a full pass or a single common cause. Installation and its dependent observer stop at their prerequisites, without installing or reading the phone. Prior qualified baseline evidence remains distinct.
- **Suggested next step**: Owner: MileStone implementation maintainer. Reproduce the eight early failures with four Offers intermediate-frame controls on unchanged source, inspect native/host health and test-connection loss, correct only a demonstrated cause, then run affected and complete qualification with current coverage and artifact identities. Preserve failed receipts; do not raise production timeouts, weaken assertions, infer JUnit from logs or blindly rerun the whole suite. Evidence: reports/offers-dashboard-followup-20261127/amex-offers-stability-current-complete-qualification/result.json, amex-offers-stability-early-failure-causes.json and amex-offers-timeout-reproduction/running.json.

- **Current diagnosis**: The twelve-case unchanged-source reproduction retains all cases and has four failures: the late Amex activity link, headless structure readiness and two Chase renderer-resource assertions. All four Offers intermediate-frame controls pass. The collector fails on an empty XML message attribute after tests finish; original JUnit is hashed and collected without rerunning, preserving terminal FAIL. Comparison of 194 completed cases against prior durations gives median ratio 1.99; host paging and long-lived emulator memory are diagnostic correlations only. A gated same-configuration cold restart is running before the identical twelve cases. Source, assertions and time limits are unchanged; no phone or data wipe. QG-3 stays open.

- **Controlled comparison**: After the verified same-configuration cold restart, all twelve cases pass with zero failures/skips and unchanged source a7b88b6d. The four reproduced failures disappear, and all four blinking controls still pass. Eight cases have prior duration matches: total cold time 226.61 seconds versus warm 361.51 and prior 178.35 seconds; no universal environmental cause is inferred. The existing 90-minute host limit, test assertions, production budgets and 200 ms Search limit remain. Complete current qualification runs once on this restored environment with original failed receipts retained; full-local seven-group/856-case proof is reused only for its unchanged inputs. QG-3 stays open until full native/coverage and remaining gates pass. Evidence: amex-offers-controlled-emulator-comparison/result.json; amex-offers-cold-versus-warm-duration-comparison.json; amex-offers-cold-qualified-complete-qualification/running.json.

- **Interrupted-host follow-up**: The subsequent complete native producer loses its tool-session handle and matching Windows host processes during a turn interruption while Android instrumentation continues. A retained confirmation-budget assertion has no final host verdict. The verified owned orphaned app is stopped, and 123 partial files are retained without a pass. A replacement hidden Windows worker is verified live after the launch command exits, bound to its actual PID/worker ID and with console visibility false. It runs ten affected cases before complete native/coverage, Search, security and report. Source, assertions and limits are unchanged. Evidence: amex-offers-cold-qualified-complete-qualification/interruption.json and persistent-qualification-process-verification.json. QG-3 stays open.

- **Independent-worker affected gate**: All ten scoped native cases pass with zero failures/skips and unchanged source, including the interrupted confirmation-budget assertion and all four blinking controls. The worker PID is verified live after its launch call exits and has advanced to the complete native suite. No app source, assertion or time limit is changed, and no cause is retroactively assigned to the interrupted assertion. QG-3 stays open for complete current qualification. Evidence: native-confirmation-and-blink-checked/result.json and persistent-qualification-after-affected-pass.json.

- **Persistent-run finding**: The current independent run records pageTamperingCannotForgeMissingRendererResources failing its expected-two/actual-one read assertion. Its final host/JUnit/coverage result is pending; source remains frozen. The fixture passes 60,000 ms, while the sole connection receives at most 30,000 ms. Production callers already provide 90,000/120,000 ms under a 120,000 ms overall ceiling. The missing-renderer wait and retained 45.925-second warm failure versus 23.201-second cold pass support investigation of discarded caller budget, without proving the cancellation instant from incomplete logs. The proposed correction uses fair shares of the existing caller allowance rather than a larger numeric timeout; original security assertions stay intact. It will be applied only after retaining this attempt's terminal result and then verified against the unchanged safeguard. Evidence: development/planning/chase-caller-budget-20261130.md; persistent-native-tamper-failure-excerpt.json; persistent-native-live-activity-0531.json. QG-3 remains open.

- **Verified caller-budget correction**: The persistent attempt ends FAIL at exit 124 after the unchanged 5400-second host window; it has no final JUnit cases or coverage. Its observed two-card assertion is retained. After terminal collection, only the verified owned orphaned test process is stopped and 213 partial files are preserved. The source's extra fixed 30-second connection clamp is replaced by fair sharing of the caller's actual remaining allowance. Deterministic policy tests reproduce two failures among three cases, then pass all three. Seven unchanged native safeguards pass on the same warmed emulator, including the original two-card assertion and its renderer/account controls; six independent review lenses find no actionable defect in the two-file correction. Caller ceilings remain 90/120 seconds. Fresh complete qualification of source 81715b31 runs in an independent hidden worker, with a same-configuration cold restart immediately before the whole native suite and no intermediate focused tests. Native host 5400 seconds and Search p95 <=200 ms remain unchanged. The prior failure is not erased, no environmental cause is claimed proven, and QG-3 stays open until all complete gates pass. Evidence: chase-caller-budget/unit-red/result.json, unit-green/result.json, native-safeguards/result.json and independent-review.json; chase-caller-budget-complete-qualification/running.json; persistent-native-orphan-stop-by-identity.json.

- **Resolved in**: v0.6.0 Phase 5 current qualification, 2026-11-30 UTC.
- **Resolution evidence**: Source 81715b31 passes fresh full-local validation (859 cases, no failures/errors, 14 existing skips), complete native runtime (290 cases, zero failures/skips), paired coverage 13332/14481 (92.07%), optimized Search (30 samples, 3 warmups, p95 52.1335 ms <=200 ms, preservation and display restoration verified), current security (synthetic positive control detected, zero findings) and canonical report reconciliation. All six driver stages exit 0. Original failed attempts, original assertions, caller ceilings, 5400-second host limit and Tier 3 counter remain preserved. Exact-run images are visually reviewed; APK bcde8ddd is installed with data preserved and hash/UID/first-install checks. Installed-source acceptance, hosted integration and other bugs remain separate. Receipts are chase-caller-budget-complete-qualification/result.json, complete-runtime-chase-caller-budget/runtime-only.json, current-chase-caller-budget-search-timing/verification.json, current-chase-caller-budget-metadata-security-first/verification.json, current-chase-caller-budget-reconciliation-first-reconciled/summary.json, caller-budget-ui/visual-review.json and phone-install-qualified-caller-budget.json under reports/offers-dashboard-followup-20261127.


<!-- BG-6/BG-7 qualification wording reconciled against chase-caller-budget-complete-qualification/result.json, complete-runtime-chase-caller-budget/runtime-only.json and phone-caller-budget-window-v2.json on 2026-11-30 UTC; no gap disposition changed. -->
