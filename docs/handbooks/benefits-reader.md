# Benefits Reader

The Amex sections below describe the American Express read; the Chase sections describe the Chase read ([ADR-0009](../decisions/0009-chase-benefits.md)). The Amex benefits read runs in a Benefits refresh or the scheduled refresh, once the American Express session is confirmed, in the same program profile ([ADR-0013](../decisions/0013-refresh-on-schedule-or-request.md)). It reads cards and benefit sections from the site's existing controls. It never signs in, composes an account-key URL, or fetches account data from another service.

## Page Kinds

| Page | Role | Successful result |
|---|---|---|
| Rewards | Lists the cards and starts a card read | Follows the card's activity link, or posts trackers before following its view-all link |
| Activity | Holds the full tracker set and list for cards that offer it | Stores every covered section for that card |
| View-all | Holds the full list for cards without an activity page | Joins an awaited list to Rewards trackers, or admits only listed benefits for a qualified native-requested card |

Navigation presses the page's own link or card-switcher option. The app accepts benefits messages only on the configured Amex host and page paths, with the expected message nonce and page kind.

## Readiness

The script scrolls to load lower sections. A shape is steady when tracker count, listed-link count, and page height stay unchanged for two seconds. A page with no trackers gets a longer empty settle.

- Rewards requires an activity or view-all link, a reached bottom, and settled content. At its 15-second readiness cap, an available activity link is still followed, and so is a view-all link when trackers are on screen, since some Rewards pages keep growing and never reach their bottom. A missing lower section may wait up to the supplied page timeout, capped at 20 seconds. At that unchanged deadline, a confirmed selected card with no trackers can still follow its existing Benefits view-all link when no activity navigation is pending and a view-all page is allowed. This fallback supplies no Rewards tracker coverage.
- Activity requires its own content: the Rewards activity link must be absent, and at least one tracker or listed link must exist. Rewards content under an activity address is never accepted as an activity read.
- View-all requires listed content whose count differs from the page it was opened from, then bottom and settle checks. A capped empty list does not erase the previous list.

Before pressing a link, the script leaves a document-local handoff note. An in-place address change adopts that note; a full document load drops it. After pressing an activity link, the script waits for navigation or a bounded unreadable result instead of posting partial Rewards trackers.

A card switch may land directly on its View-all page without a preceding Rewards message. The native reader must have requested that same card, and the selected card must match on the current qualified View-all page. A full document reload or an already-selected card does not need a page-local switch flag; the native requested-card, origin, current-page and nonce checks remain required. Only listed benefits are accepted from this path. A wrong-card, unsolicited or unsettled empty list establishes no coverage; the card is marked unread and traversal advances. Previously stored trackers remain unless a separate qualified product change has retired them. No page address is reconstructed, and no timeout is extended.

## Card Switching

The selected card must match the target, and its tracker fingerprint must be nonempty and different from the previous card's. The fingerprint stays inside the script and is never posted. An emptied tracker area is not proof that the new card has loaded.

The switch cap is 12 seconds. A settled empty tracker area with the right markers may become an empty read after that cap. Old trackers still on screen produce a mismatch, preserving the stored card rather than assigning another card's trackers to it.

A qualified standalone Amex list supplies listed benefits only. When the existing read budget allows, native code may follow an existing same-origin Rewards anchor once for the requested card. The anchor must classify as Rewards, excluding Activity and View-all paths. The selected card, current page and fresh nonce must still agree on every returned message. No issuer address is constructed or exported. Missing or non-navigating links leave the qualified list intact and allow later cards to proceed with partial feedback. If the revisit supplies trackers but its second list fails, the first qualified list remains; a successful second list replaces those rows without duplicates.

Card tiles and details use the matching stored section generations to show Spending and credit trackers were not updated when the latest qualified read did not cover trackers. A list timestamp alone does not certify their freshness. Stale section metadata cannot manufacture that warning or freshness.

## Run Budget

One deadline covers the whole benefits read, with margins for script and app cleanup. `SyncManager` sizes it once, before the read, from the number of cards stored for the program: per card, 20 seconds for the first page, 20 for an activity page, and 10 for navigation, plus a margin. A missing or empty card list counts as one card. The total is never below 120 seconds and never above 8 minutes, and the same value bounds the read's timeout. A one-card read and a card-list read keep 120 seconds. A longer read holds one of the two fetch permits for longer, which the 8-minute limit bounds. Each page gets at most 20 seconds and cannot extend the shared deadline.

At a card's first page (Rewards, which posts trackers), the scheduler decides that card's second page on its own. An activity page is allowed while the time left covers it (20 seconds) plus 20 seconds for every remaining first page, including the current one. A view-all page also needs 20 seconds of activity time for every waiting card, so view-all pages are always cut before activity pages; their trackers were already posted from Rewards, so the cut loses only list rows, which stay stored. A cut for one card never cuts a later card that fits. When a card's activity page is cut, its Rewards page posts only its own partial set of trackers; native code gives that message no tracker coverage, so the card keeps the trackers stored by its last full read. If fewer than 10 seconds remain for another card to start, it leaves that card unread. These cuts preserve stored sections that were not reached. Debug builds log one count-only coverage line per card: credits, credits without amounts, listed credits matching no tracker, and the second page's kind and outcome ([ADR-0008, 2026-12-12 clarification](../decisions/0008-amex-benefits-card-navigation.md)).

The 20-second first-page reserve includes a late Rewards lower section. Reserving only 15 seconds could spend time on an earlier activity page and leave the last card unread.

## Storing a Read

`BenefitsCardReads` records which sections a card's pages covered. A settled Rewards page covers tracker sections; a timed-out empty Rewards fallback covers none. A successful view-all adds only the listed section to coverage already verified. An activity page covers every section. A failed or mismatched view-all keeps any verified new trackers and the previous stored list. If Rewards was unread, both stored tracker progress and the stored list remain untouched.

Amex retitles a finished tracker "Congratulations!" and names the benefit only in its description ("You've earned a Free Night Reward"). Such a tracker is kept, checked as done, until it can be named: from the one listed benefit whose distinctive words its description contains, in the same read's list or the card's saved list, or else from the description's own "earned a ..." words when the card is saved. One whose description names nothing is dropped, as the yearly summary always was.

`SyncManager` sends those section sets to `RoomCardRepository`. The repository deletes and replaces only those sections in a transaction under the program lock. A failed card keeps its previous benefits. Cards disappear only when a complete card list no longer contains them.

## Display and Freshness

Completed credit tiles render full progress with the earned/target ratio inline beside the bar. Their display-only target uses a positive stored target first, then a positive stored earned amount, then a single leading dollar amount in the completed credit title. A title with multiple dollar amounts or no usable leading amount supplies no inferred target. The display does not rewrite issuer amounts or stored rows. Unfinished credits retain actual progress and their inline ratio; noncredit trackers retain their existing amount labels. Enrolled appears beside every enrolled item's title, before the completed check when present. Enrollment required remains a body status.

Issuer sections remain the replacement boundary; display categories do not change stored rows. The card's successful-write generation increments inside the same Room transaction as section replacement. After that write, SyncManager records covered section generations in DataStore, bound to the exact Room generation and read time. If the outcome write is unavailable or cancelled, the UI labels list freshness unknown; equal timestamps cannot reuse an earlier generation. Tracker-only success preserves both old listed rows and their older source generation.

The presentation transform retains the original enrollment source when it merges a listed row into a tracker. Alert identity and acknowledgement use that source row and successful section generation, so a changed tracker period cannot revive acknowledged enrollment from an unchanged list. Separate local keys retain sort, collapse, welcome setup, and acknowledgement changes under concurrent writes. The version 3 to 4 migration adds the counter without deleting existing data.

On the Benefits overview, a labeled `By category` / `By program` selector (category first, and the default) switches between the cross-card five-category view (`Welcome bonus`, `Spending goals`, `Credits`, `Merchant offers`, `Other benefits`) and the existing institution view. The grouping mode persists locally under the separate global DataStore key `benefitsDisplay:overviewGrouping` (defaulting missing or invalid values to `By category` without altering per-card preferences). Category mode projects stored benefits through `BenefitsViewModel.page` and stored offers through `OffersBrowsing.isCurrent` on `Dispatchers.Default`, keeping category collapse (all five categories start collapsed on a new entry, each shown as a filled header with indented card headers and further-indented item tiles), per-category card collapse (cards start expanded, so opening a category shows its cards open), and per-mode scroll anchors inside the Benefits navigation entry with zero grouping-triggered issuer calls.

## Chase Path

The Chase read runs in a Benefits refresh or the scheduled refresh and visits each Chase sign-in in its own WebView profile, within the shared benefits deadline (sized by card count, as above). A sign-in starts only with 20 seconds left, and a card only with 8 seconds left. The page script is re-entrant on every page of the path:

- Dashboard: note how the home page groups the cards (under "Personal" or under a business name) and post only each ending with a true/false business flag, then press the first card entry, skipping forms, dialogs, and payment or transfer controls.
- Card page: press More, then "Card benefits" in the menu sheet that opens in place. Labels are matched against the element's own text and its label attributes, and a component is pressed through the button inside its shadow root. A step waits for a visible change, including more visible controls for the next step, for up to 15 seconds (25 seconds for the Benefits page itself). A missing control (`noControl`) or no change (`navigation`) before the card list restarts the path once from the dashboard; a second failure ends the sign-in as unreadable with no card list, with count-only diagnostics.
- Benefits: open the card selector, post the listed cards (name, ending, and which one is selected) once the list has stayed unchanged for 2 seconds, then read the selected card's benefit groups, rows (title, tag, value), and welcome tracker.

Chase selector messages accept up to 128 validated card options within the existing 256 KiB bridge limit. Overflow or a selected card outside the reported prefix keeps the inventory incomplete; malformed messages are rejected. Validated partial inventories update observed cards while preserving absent cards and their stored benefits. The shared benefits deadline still applies, so a full selector packet does not guarantee every benefit can be read in one pass. An Offers-only inventory refresh stops after the validated list and does not visit benefit trackers.

For the next card, the app sends the target option and the script presses it in the selector, at most once every 1.5 seconds, and waits for the page to change before reading. A handoff note survives single-page route changes. The script stops on any code, phone, or number field or a radio outside the selector (an identity check) and never chooses a delivery option. A page that keeps reloading stops the sign-in: the limit is 8 page loads plus 2 per listed card, so a site that reloads per card still finishes. After the card list, that stop is a budget stop, and unread cards keep their stored benefits; later sign-ins still start while the shared deadline allows. A card page with more than 30 groups, 150 rows, or 20 trackers is reported unreadable (overflow) and keeps its stored benefits instead of being stored partially.

Chase states how much of a credit is used only on the credit's own page. For each row in a list whose test id contains "Credit", with an amount and no Redeemed, Locked, Activate, or Enroll tag, the script presses the row, reads the page's gauge ("$X/$Y", its fill percentage, and its status line), and goes back, at most 8 credits per card and only while time remains to read the list. Only the row is pressed, never a control on the credit's page. A credit page with no gauge adds nothing. The card's log line counts the credit pages planned and the ones that gave a used amount.

`ChaseBenefitsReader` turns rows into listed benefits and the tracker into a spend tracker, taking amounts, periods, and status only from stated text. A row with a used amount becomes a credit with its earned, remaining, and total amounts. A tracker's title comes from its tile heading. A tracker's earned amount comes from "$X of $Y" wording or from a progress bar whose maximum is the stated target; "Earn $300 after you spend $3,000" is a reward and a target, not progress. Half-year wording such as "every six months" is read before monthly wording. A row value made of several parts is joined with " - ". Oversized or malformed payloads are rejected.

## Chase Sign-ins and Coverage

The first Chase sign-in uses the program's own profile and owns the Rewards balance. Up to three more sign-ins (`chase_2` and up) each get an isolated profile and never write a balance; a phone that cannot isolate profiles refuses them. Each sign-in is Personal or Business, chosen when it is added from the Chase sign-ins sheet. A card's section follows, first match wins, the owner's Show under choice, a business product name, the `CardProducts` list, the home-page group recorded by the read (applied only to an ending that appears once in both lists), and finally the sign-ins that reach it.

Cards are bound by an HMAC-SHA256 of their selector option under a per-install key in `noBackupFilesDir`; the stored card gets an opaque `c_` id. Each sign-in's card list updates only its own coverage rows. Only a complete list removes coverage, and a card is deleted only when no sign-in reaches it. Partial lists preserve absent cards while applying validated observations. Empty, stale, duplicate, or unknown lists change nothing, and so does a complete list that shares no card with the sign-in's existing coverage: that looks like the selector's ids changing, and applying it would delete every card with its benefits, preferences, and reminder history. Removing Chase signs out every additional sign-in before its records are deleted. A card's segment is Personal when a Personal sign-in reaches it, otherwise Business; the user's choice from the card page's Show under menu wins and survives refreshes. A card already read through an earlier sign-in is not read again in the same refresh.

When the first sign-in is signed out while additional sign-ins remain, the normal sign-out path erases its session, cookies and saved credentials, then clears its card coverage and inventory freshness in one database transaction. Its connection identifier, Personal/Business declaration, order and added time remain for the next sign-in. Shared cards keep their benefits and reminder history; cards reached only by the signed-out connection are removed. An old Offers binding cannot resolve without that connection's card coverage.

The page refresh feedback uses actual reader events: card discovery, observed card count, opening the current card, reading trackers or benefit details, and success, partial or failed outcomes. Card positions are reported only with an observed total. Offer checking and adding are separate stages; neither is called confirmed enrollment. Queued-offer totals use a scalar count for one unambiguous native card hash through the existing index, not a reload of retained action history. Unknown or changed totals remain unknown in the UI rather than being invented. None of the card labels enters diagnostic logs.

## Diagnostics

Benefits diagnostics hold fixed page kinds, bounded counts, readiness reasons, wait times, card indexes, and the run total. They do not hold benefit text, amounts, card digits, account keys, page queries, or sign-in values. Card outcomes distinguish read, unread-list, and mismatch results; a read outcome alone does not prove that every benefit was loaded.

Card freshness alone does not prove that its list was refreshed: trackers can be new while a failed list keeps its older contents. The visible per-list freshness note is tracked separately from the extraction fix.

## Verification

Synthetic WebView fixtures exercise late lower sections, in-place address changes, card switching, view-all navigation, and failed-list preservation. The Chase fixture covers the card, More, Benefits path, a second sign-in, a missing More control, a payment control, an identity check, a sign-in without a session, a ten-card account that reloads the page per card, a selector that lists its cards in two batches, and a card with 151 rows. JVM tests cover the protocol, budget, card-read transitions, and real Room section replacement. Private-capture tests run locally, and their contents are never committed or printed.

Instrumented tests run on the emulator only. Running them on the owner's phone uninstalls the app and clears sign-ins. Live phone verification uses `adb install -r`, keeps the app in the foreground, and records only per-card section counts, enrollment counts, diagnostics, and read times. The database copy used for counts is deleted immediately afterward.

## Limits

The site can change or load too slowly for the budget. The read preserves sections explicitly left unread, while a capped page can contain only the content loaded before its cap. Card freshness alone is not proof of completeness. Background continuation and automatic retry policy remain separate work. The Benefits display supports card-specific sorting, grouping and collapse, conservative duplicate presentation, local welcome-bonus setup, and yellow acknowledgeable alerts; these do not extend the extraction deadline. The Chase path, its timing, and the stability of selector options are proven on fixtures and private captures, not yet on the live site. The architecture decisions are [ADR-0008](../decisions/0008-amex-benefits-card-navigation.md) and [ADR-0009](../decisions/0009-chase-benefits.md).

## Benefit Terms

A Benefits refresh or the scheduled refresh reads terms for each card with no stored terms or terms older than 30 days. A card refresh from a benefit's "Load terms now" asks for that card's terms while it has none. The reader clicks nothing on any terms page: no Enroll, Activate or expander control. It takes text only from the terms container, one line per block, drops any line holding the card's last digits, and keeps at most 16,384 characters per benefit. Terms are stored per card and normalized benefit title in `benefit_terms` (Room version 12), and a benefit finds its terms by exact title, or by the one stored title that contains its own or is contained in it.

- **American Express**: each card product has one terms page, `/card-benefits/terms/<product>`, linked from the card's Activity and View all pages (not from Rewards). Any benefits message can carry that link's path; native code accepts it only on the same origin and only when the product part matches `^[a-z0-9-]{1,80}$`, then loads the fixed path itself. The page opens once per product, after every card's progress, and only while 20 seconds of the read budget are left (`BenefitsReadBudget.TERMS_PAGE_RESERVE_MS`), so terms never take time from trackers or lists. The script waits until the page's benefit headings (`div.font-weight-bold`) stop changing for 1.5 seconds, posts each heading's text without footnote marks with the text up to the next heading, then reports the heading count. A sign-in page or an unreadable page ends the terms page without storing anything.
- **Chase**: each benefit's terms are a `div.termsAndConditions` block, with its own `h3` title, in the panel of the Benefits page the read already visits. The script posts them before it finishes the card, and they are stored under that card's binding. No extra page opens.

Count-only diagnostics log `benefits terms page: headings=N stored=M elapsed=T` and `Benefits for <program>: terms stored=N`.
