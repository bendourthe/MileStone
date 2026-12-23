# Changelog

All notable changes to this project are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

## [0.11.0] - 2026-12-23

### Added

- A program read that times out is tried once more, without signing in again. If your saved sign-in could still repair it, the tile shows "Timed out" with Retry instead of signed out.

### Changed

- A large drop in a balance is held until a second read confirms it, so one bad page cannot replace a correct balance.
- Search says why a card's amounts are missing, and a benefit without terms says only what MileStone knows.

### Fixed

- Tapping a benefit reminder opens its card when MileStone is already running, and a reminder is answered only once.
- Saved sign-ins and sign-in pauses stay correct when Android's key store or a file save fails.
- A paused sign-in whose reason was not recorded shows "Sign-in paused".
- The first benefits read of a card that is cut short keeps the trackers it found, and one that covered no section is shown as incomplete.
- After an unfinished refresh, the opening summary lists only the programs that finished.

## [0.10.2] - 2026-12-22

### Fixed

- The "MileStone requested this code" notice appears only while a MileStone refresh is signing in to that program. In 0.10.1 MileStone judged every code text and could label a code from your own sign-in elsewhere (for example on a computer) as its own; it now does nothing with texts outside its own sign-ins.
- Every refresh shows the MileStone icon in the status bar, silently: Programs, Benefits and Offers refreshes are no longer filed by Android's notification organizer as silent suggestions, and the background scheduled refresh and keep-alive rounds now show the icon too ("MileStone is refreshing programs", "MileStone is checking your programs' sign-ins").

## [0.10.1] - 2026-12-21

### Added

- For every sign-in code text from one of your programs, MileStone says whether it requested that code: "MileStone requested this United code" when it was signing in to that program then or within 10 minutes, or "MileStone did not request this United code" otherwise. It works at any time, also when MileStone is closed and for background and scheduled refreshes. The notice is silent, private on the lock screen, and never shows or keeps the code.

### Fixed

- A texted code typed one digit per box is recognized when the boxes set no length limit (United), so United signs in on its own instead of showing Retry.

## [0.10.0] - 2026-12-21

### Changed

- Opening MileStone no longer refreshes anything, except one catch-up when a scheduled refresh did not run in its period. Each page refreshes only its own data, in a service that keeps running when you leave the app; if Android stops it, the next open offers Continue, Start over or Not now.
- Offers appear only on the Offers page. The Offers refresh shows one bar from 0 to 100% that follows the expected time of sign-in, reading cards, adding offers and removing outdated ones.
- Refresh notifications never play a sound or vibrate, and show the MileStone logo, in one color, in the status bar.

### Added

- A details screen for every benefit and offer. Benefits show the issuer's terms; offers show an Offer details section and a Terms and conditions section.
- Amex offer terms are read for every offer, and Chase offer terms are read for every offer: when Chase gives no separate terms, they are taken from the end of the offer's text ("Offer expires...", "Offer valid...").
- Offers limited by card are added to every card that shows them.

### Fixed

- Benefits progress counts the cards first, so it no longer shows "0 of 7 cards checked" at the start.
- Spending goals read "spent" instead of "earned".
- Amex offer lists read without a total count no longer show "Offer list partially read".
- After a texted code, MileStone declines Amex's offer to save the device.
- On the first open after this update, current Chase and Amex offers are cleared once and listed again by the next Offers refresh with their text split into details and terms; the record of offers MileStone added is kept.

## [0.9.0] - 2026-12-21

### Added

- Saved sign-ins try another method when the first is not offered: a texted code read from the phone's messages, the issuer's app approval when the issuer offers it, or the saved password alone.
- Background re-sign-in keeps sessions alive without codes, at most 3 times per program per day and never between 22:00 and 07:00.
- A Retry dialog on a stopped tile offers Continue and Cancel and names why the sign-in stopped; it suggests turning on texted-code reading when a program texts codes.
- Swipe back and forward in the sign-in browser.

### Changed

- A visible robot check stops the sign-in and asks you to finish it; robot checks the page cannot see are not reported.
- Sign-ins and long reads (Benefits, Offers) run in separate lanes, so a long read never holds up a sign-in.

### Fixed

- A sign-in blocked right after the password counts as unfinished, not as a refused password.
- When the page after the password shows no balance, MileStone loads the balance page once more.
- Keep-alive results no longer change the tiles unless a sign-in is paused.

## [0.8.1] - 2026-12-14

### Fixed

- Credits on the Benefits tab show their progress after one Benefits refresh. MileStone opens each benefits page's own "Show more", "View more", "See all" and "Load more" sections before reading, so trackers hidden below the first few are read too. It never presses links to other pages, offers, enrollment or other account buttons.
- Every Chase credit's own page is read, including credits marked "Activate" or "Enroll"; nothing on those pages is pressed.
- A credit the issuer has not started tracking ("Not Unlocked", not enrolled, not activated) shows $0 of its stated amount with an empty bar, until a real tracker replaces it.
- A monthly credit shown only as "earned this year", such as Walmart+, gets a bar against 12 months of its monthly cost including tax.
- Membership credits read their "Earned this Year" amount, and a credit renamed on the issuer's site ("formerly known as") still matches its tracker.
- A credit without amounts says "Amounts not read yet" or "Not read in the last refresh", instead of "Progress has not been read".
- The Benefits read time grows with the number of cards (2 to 8 minutes), so later cards are no longer cut short.

### Changed

- Spend trackers is renamed Spending goals and shown above Credits.

## [0.8.0] - 2026-12-12

### Added

- A card library of 268 credit cards from 14 US and Canadian banks, each with its sourced earning rules, reward program and the date its source was reviewed. Products whose rules are only partly known, or whose bank page blocks reading, are labeled instead of hidden.
- Add a card from any bank without connecting to it: pick it from the library or enter a custom card. Manual cards stay on the phone, survive restarts, and ask for confirmation before removal.
- A Purchase comparison, opened with "Compare cards" from the Search header: enter an amount, category and channel, and MileStone estimates what each of your cards would return, using the library's rules, your own point values, and offers already added to that exact card. Each result is marked confirmed, conditional (with the conditions shown), or incomplete (with what is missing); only a confirmed result is named best.
- Set a point value for any points card; the comparison asks for it when a card needs one.

### Changed

- Nothing in your connected programs, sign-ins, refreshes or Search tabs changes. The Purchase comparison and card library only read what is already stored; they never sign in, refresh, open a bank page or add an offer.

## [0.7.0] - 2026-12-10

### Added

- Browse Benefits by Welcome bonus, Credits, Spend trackers, Merchant offers, or Other benefits. Each category starts collapsed and opens to expanded card groups.
- Switch between By category and By program. The app remembers your choice and uses By category when there is no valid saved selection.

## [0.6.0] - 2026-12-08

### Added

- A dedicated Offers tab shows confirmed Chase and American Express merchant offers across cards, with a collapsible count dashboard, All offers and By program views, offer search, program and card filters, and sorting by merchant, card, or expiration.
- MileStone automatically adds verified eligible Chase offers to each eligible card and single-card American Express offers by default, confirming enrollment on a fresh issuer page before showing them. For shared American Express offers available on multiple cards, MileStone opens a card chooser with a reusable choice option. Settings lets you turn off automatic adding and control whether Offers refreshes when MileStone opens.
- Programs, Benefits, and Offers have consistent toolbar controls. Refresh shows what it will update, continues across app switches with shared Stop controls in the app and notification, and reports live progress while finding cards, reading benefits, and adding offers. On Benefits, it can refresh the selected program or card.
- A redesigned Offers refresh summary scrolls with the page and shows per-card bordered artwork, a single four-metric row (Found, Already added, Newly added, Removed), and a collapsed-by-default warning banner when any offers remain unadded.

### Changed

- Startup refresh selects programs that are due or need recovery and respects prior failures. Stored data stays visible during refresh.
- Notifications use a monochrome MileStone stone-and-airplane mark.

### Fixed

- The Offers dashboard and offer list count the same confirmed offers for each card. Partial updates keep earlier confirmed offers, while expired and withdrawn offers leave the current list once complete coverage confirms removal.
- American Express offers already added on another card are treated as claimed across sibling cards so they do not appear as unadded warnings or retry failed enrollments.
- Amex Benefits follows the selected card's full benefits list and recognizes upgraded card products, including Hilton Honors Aspire. Benefits Search displays saved tracker progress.
- Saved sign-in recovery handles more observed issuer steps, including session checks for Delta and Aeroplan.

## [0.5.1] - 2026-11-21

### Changed

- Cards the product catalog recognizes show the catalog's product name, shortened to the product ("Platinum", "Sapphire Preferred", "Ink Business Preferred"); other cards show the issuer's name without the issuer's own words or a trailing "Card", in capitalized words.
- A card Chase lists as "CHASE SAPPHIRE" is matched to Sapphire Preferred; the separate classic Sapphire entry is removed, leaving 69 catalog products.
- Pages change with a sideways fade: the page being left fades out in the swipe's direction before the next fades in, so two pages never show together.

### Added

- Below a tab's first page, swiping right goes back one page and follows the finger; swiping left reopens the page last left.
- During a Chase refresh, MileStone opens each credit's own page, reads how much of the credit is used, and goes back, at most 8 credits per card. The card's log line counts the credit pages planned and the used amounts read.

### Fixed

- A finished Amex tracker that Amex retitles "Congratulations!" (such as the Hilton Honors Surpass free night) is kept and named from the card's benefit list or its own wording, instead of being dropped as the yearly summary.
- An Amex Rewards page that keeps growing now still opens the card's view-all list at its readiness cap when trackers are on screen, so the list refreshes and the "Listed benefits did not refresh" alert clears.
- Chase spend trackers read their progress from the gauge's accessible text and take their title from the tile heading; a row's two-part value reads "$500 - Up to $250 per transaction", and listed credits appear under Credits.
- The Rewards tab returns to the Rewards page from a card page, and the Benefits tab opens its program page.
- Card artwork is clipped in proportion to its size, so no gray image corner or light edge shows on the card page.

## [0.5.0] - 2026-11-21

### Added

- Chase card benefits: after a saved Chase balance, MileStone reads each card's benefits, credits, and spend trackers from Chase's own Benefits page through every Chase sign-in, within the shared 120-second budget, and never signs in, presses a payment control, or answers an identity check.
- Up to four isolated Chase sign-ins, added as Personal or Business from a sign-ins sheet on the Chase page; extra sign-ins never write a balance, and signing one out removes only the cards no other sign-in reaches.
- Cards keep an opaque local id bound across sign-ins, so the same card seen by two sign-ins is stored once and two cards with the same ending stay distinct in tiles, Search, and reminders.
- Personal and Business sections, each collapsible, on every benefits program's page. A card's section follows the owner's Show under choice, a product name that says Business, a public list of 70 Chase and Amex products, the Chase home page's own grouping, and finally the sign-ins that reach it.
- Bundled offline artwork for the listed products; any other card shows a drawn card in the issuer's color with its ending.
- Rewards category and type headings collapse and expand.
- Swiping an alert to the right acknowledges it.

### Changed

- Benefits shows one Chase tile, with compact card tiles (artwork, name with an alert badge, ending and benefit count, last update) without the next-credit line.
- Program tiles show their alert count as a small corner badge, and a card's alerts appear as slim rows below its artwork with Acknowledge on the right.

### Fixed

- A benefits read cancelled because MileStone left the screen starts again when MileStone returns, even when no balance is due; its log line now says cancelled instead of budget.
- The Chase path waits for a menu that opens in place, presses Chase's components through their own buttons, matches labels kept in attributes, allows 25 seconds for the Benefits page, and restarts once from the dashboard, with count-only diagnostics when a step fails.

## [0.4.0] - 2026-11-19

### Added

- On-device search from a top-right icon finds added programs and their stored cards and displayed benefits, including contextual queries such as Delta lounge.
- Rewards Search shows program images and stored points. Benefits results use distinctly themed program headings with logos, compact clickable card headers with product images, independent chevrons, and single-line items in canonical section order.
- Program-only queries such as Amex include all stored card benefits; mixed contextual queries still require an item token.
- Exact result navigation highlights the destination temporarily; Back restores the query, selected tab, scroll and disclosure state. Search requests no issuer refresh or sign-in, and a new process starts with a blank query.

### Changed

- Completed credit tiles retain a full progress bar and target amount. Credit amounts sit beside progress, and Enrolled appears beside the title before the completion check.
- The pull-request gate includes the repository-native full validation profile and API 36 emulator execution before the required CI result.
- Local validation exports source-bound test, coverage and security reports, verifies the engineering handbook, and preserves committed text bytes in source archives.

### Fixed

- Search list resets wait for the new query's results instead of scrolling earlier results while matching is pending.
- The animated background uses one bounded, reusable image in its own layer, preserving its verified appearance while reducing drawing work.
- Successful password submissions receive the existing full sign-in page timeout window.
- Completed credits keep their actual earned amount when no target is known, while retaining the full progress bar.
- The opening coupon ribbon appears complete before the airplane arrives, then forms the final overlap as the plane settles.

## [0.3.1] - 2026-11-13

### Added

- Benefits starts with institution tiles, then cards, with offline images for Platinum, Business Platinum, Hilton Surpass, and Delta Gold and an unknown-card fallback.
- Welcome bonus, Credits, Spend trackers, and Other categories have outlined counted headers and independently saved Show/Hide controls.
- Four per-card sorts: Name A-Z, Name Z-A, Deadline soonest, and Largest amount remaining, with Completed last in a separate filter menu.
- Yellow alert counts and top-of-card alerts support individual saved acknowledgement and return after a relevant successful read.
- Optional local welcome-bonus setup supports grouped dollar and Reward values, whole-dollar amounts without automatic decimals, formatted dates, a calendar picker, and bounded validation.

### Changed

- Rewards and reminder entry preserve the institution/card navigation hierarchy and Back behavior.
- Matching trackers and listed entries render once with retained descriptions and enrollment; raw issuer rows and ambiguous matches remain intact.
- Listed-benefits freshness uses saved section outcomes bound to an atomic Room read generation; the additive schema migration preserves accounts, benefits, enrollment, and reminders.
- The offline handbook describes the redesigned navigation, controls, and local persistence.

## [0.3.0] - 2026-11-13

### Fixed

- A newly visible password refusal is classified at the existing sign-in page deadline instead of being lost as an unfinished sign-in.
- Benefits pages wait for their own content, and a card switch waits for the new card's trackers, within one 2-minute benefits-read deadline. Rewards follows an available activity link at its readiness cap and waits within the page budget for a late lower section.
- Hilton Surpass and Gold Delta SkyMiles read their full benefits list from the View all benefits page. A refresh that reaches only part of a card's pages keeps what the other pages stored.

### Added

- Offline product handbook with reading and presentation views, retained build sources, and a CI freshness check.
- Count-only page, card, and total-time diagnostics for benefits reads.
- The capture build keeps its window open after a read and shows a shortened page path. The capture runbook uses sanitization and structure-only inspection, and Python caches are ignored.

## [0.2.0] - 2026-11-12

Adds a Benefits tab for American Express cards and reminders before a card credit expires. Everything stays on the phone.

### Added

- Benefits tab between Rewards and Settings: one tile per American Express card with its last digits, next open credit, completed count, and freshness, plus a "Not updated since" note when a card's last read failed or is more than 8 days old.
- Card pages grouped like the Amex site: spend progress, credits, completed, other, and, for Platinum-type cards, the full benefits list with "Enrolled" or "Enrollment required".
- A separate benefits read after each saved Amex balance (never the 15-minute keep-alive). It visits every card by pressing the site's card switcher, never signs in, keeps a card whose page failed, and removes a card only when a complete card list no longer shows it (ADR-0008).
- Benefit reminders: one private notification per credit and period when money is left and the period ends within 7, 14, or 30 days by its length; never from benefits older than 8 days; a Settings switch, on by default, and a banner when notifications are not allowed.
- Room schema 3 with `cards`, `benefits`, and `benefit_reminders` tables, auto-migrated from 2 without changing accounts or balances.
- Capture tools for the developer PC: `sanitize_capture.py` strips identifiers while copying a page, and `inspect_capture.py` prints structure with text masked.

### Security

- A card is stored by its last digits only. The page script strips grouped digit runs, identifier-like tokens, and account-key-shaped runs before posting, never reads input values, cookies, storage, or link query strings, and its benefit messages are accepted only from the two Amex pages.
- This release changes no opt-in capability: Benefit reminders are on by default and need the system notification permission.

### Notes

- Known gaps G25 to G33 were found in this release; G24 is fixed. See `docs/releases/v0/v0.2/known-gaps.md`.

## [0.1.0] - 2026-11-11

First release: a native Android app that shows loyalty-program balances on one dashboard, with no server and nothing leaving the phone.

### Added

- Catalog of 14 programs (credit cards, airlines, hotels) with fixture-verified balance selectors for every program that syncs; programs not tested yet are listed but cannot be added.
- Login bridge: each program's own site in a WebView with exact-host rules, a per-program profile and cookie store, and a page script that only reads the balance and fills fixed sign-in fields.
- Automatic sign-in with a saved sign-in sealed by the Android Keystore (StrongBox when available), texted-code entry, and "remember this device" handling; a refused password pauses automatic sign-in until the user taps Refresh.
- Refresh rules: a midnight schedule (daily, Sunday by default, or month end), a 15-minute background keep-alive that never types a password and never changes a tile on a timeout, per-tile Refresh, and a pull-down refresh that asks first.
- Dashboard with category, type, alphabetical, and custom drag order; Add program with a filter and added-program outlines; Settings; an animated opening screen and a dark teal theme.
- Room database with migrations, encrypted session metadata, a private diagnostics file that names programs and hosts only, and no cloud backup or device transfer.
- Unit, Robolectric, and instrumented tests; GitHub Actions CI with one aggregate required check, a schema drift check, a private-fixture guard, and a secret scan.
- Docs: the v0.1.0 plan, decision records ADR-0001 to ADR-0007, the handbook, known gaps, and release evidence.

### Notes

- This release changes no opt-in capability, installer flag, or host surface beyond the app's own runtime permissions (texts, notifications), which the app requests in context.
- Known gaps carried to v0.2 are listed in `docs/releases/v0/v0.1/known-gaps.md`.
