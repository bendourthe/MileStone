# ADR-0008: Amex Benefits Read, Card Navigation, and Benefit Pages

- **Status**: Accepted
- **Date**: 2026-11-12
- **Template**: MADR
- **Origin**: v0.2.0 plan, task 2.2 (T006), after the owner capture session
- **Supersedes**: -
- **Superseded by**: -

## Context and Problem Statement

The Benefits tab needs every card on the Amex account and each card's benefits. The v0.2.0 plan assumed one benefits page per program and asked how the read moves between cards. The capture session (7 sanitized pages from 4 cards, 2026-11-12) showed:

- Each page has a card switcher (`simple_switcher_combobox`). When opened, its list (`simple_switcher_listbox`) holds an "All accounts" entry and one option per card, each with a name (`simple_switcher_display_name`) and 5 last digits (`simple_switcher_display_number_val`). The closed switcher shows the current card the same way. Options carry no link; internally Amex keys each card by a 15-character account key, which also appears in option test ids.
- Every card-specific page address carries `account_key` in its query.
- Cards come in two shapes. Platinum and Business Platinum have a benefits activity page (`/card-benefits/activity`) with every tracker, grouped under "Spend Progress", "Credit Earned", and "Completed Benefits" headings, plus a "Browse benefits" tab holding the full benefits list with "Enrolled" or "Enrollment Required" ribbons. Their Rewards page shows only 2 of about 15 trackers. Hilton Surpass and Gold Delta SkyMiles have no activity page; their Rewards page (`/rewards`) shows all of their trackers under "Track Your Progress" and only one featured benefit, not a list.
- Trackers share one component on both pages: `container-<name>` (role group), `heading-<name>`, a `progress` element with `max`, `tracker-spent-amount` followed by a word and an optional period label ("Oct - Dec", "November"), a `tracker-remaining-section` ("$NN to go"), and `icon-check-*` on a completed item. A "Congratulations!" container is a yearly summary, not a benefit.
- The owner recalls a page load after picking a card, but is not certain.

## Decision Drivers

- The app never reads, stores, logs, or sends an account key or a full card number (plan privacy rules).
- Reading must cover every card on the account and every benefit Amex shows for it.
- One read must keep working whether a switch loads a new document or changes the page in place.

## Considered Options

1. **Press the switcher option whose last digits match the next card, then read the page it lands on; follow the page's own benefits-activity link when the card has one (chosen).**
2. **Build each card's address from the account key read from the page (plan fallback B).** Rejected: the key would pass through the page script and the app, and option 1 works without it.
3. **Read only the card the page shows.** Rejected: the account has 4 cards and the plan's Goal needs all of them.

## Decision Outcome

Chosen: option 1.

- The benefits read opens `https://global.americanexpress.com/rewards` in the program's own profile. The page script opens the switcher, reports the card list (name and last digits only), and closes it.
- To reach another card, the app sends the target last digits; the script presses the matching option. If the page reloads, the next document's script receives the same target and continues; if it changes in place, the script watches the switcher's selected digits until they match. A switch that does not land on the target card within its budget fails that card only.
- On a card's page, when a link to `/card-benefits/activity` exists, the script presses it and reads the activity page; otherwise it reads the Rewards page's trackers. The script presses existing links and options only; it never reads or composes an address with a key.
- The app accepts card and benefit messages only from `global.americanexpress.com` with path `/rewards` or `/card-benefits/activity`.
- The script reads named elements only: tracker containers, the list entries in the Browse benefits tab (title, short description, ribbon, and the benefit's slug from its `/card-benefits/detail/<slug>/` link path), and the switcher's name and digits fields. Before posting it strips grouped digit runs of 6+ digits, tokens of 8+ characters with 4+ digits, and runs of 10+ uppercase letters and digits that contain a digit.

## Consequences

- The plan's single "benefits page" becomes two accepted paths; recorded as a plan delta in the Phase 2 history.
- The owner asked to keep every benefit, so the read also stores the full benefits list with its enrollment status where Amex shows one (Platinum and Business Platinum). Hilton Surpass and Gold Delta SkyMiles show trackers only; a capture of their "View all benefits" page, if Amex offers one, is a v0.2 known gap.
- Pressing a switcher option changes which card the site shows in that profile; the balance read is unaffected because it reads the account-level points balance.
- The capture build's "keep the window open after a read" and address stamp were used as an uncommitted build for this session; a permanent option is a v0.2 known gap.

## Clarification 2026-11-12: page-ready rules, switch invariant, and run deadline

Origin: v0.3.0 plan, task 2.1 (T006), from the [v0.3.0 capture record](../archives/v0/v0.3/development/v0.3.0-capture-record.md).

**What the live diagnostics showed.** Amex moves from Rewards to the activity page, and from one card to another, by changing the address inside the same document. The page script restarts on each address change while the previous content stays on screen for several seconds. The v0.2 rule ("trackers steady for 2 s") therefore read the Rewards page's 2 trackers under the activity address (`kind=activity trackers=2 activity=true`) and lost the fact that a switch had happened (`switched=false` on switched cards). The decision's assumption that the script watches an in-place switch to completion within one run does not hold.

**Page kinds by path.** The script classifies the page by its path prefix, from three spec values: `activityPath` (`/card-benefits/activity`), `viewAllPath` (`/card-benefits/view-all`), and `rewardsPath` (`/rewards`), checked in that order. Any other accepted path posts `benefitsUnreadable` with `why=page`. The app derives the same kind from the page address and rejects a message whose `page` or diagnostics `kind` differs, and any Rewards message that carries listed benefits.

**Ready rules.** A page counts as steady when its tracker count, listed-link count, and page height are unchanged for 2 s.

| Kind | Required marker | Bottom reached | Settle | Cap |
|---|---|---|---|---|
| rewards | a view-all or activity link (every captured Rewards page has one; it sits in the scroll-loaded lower section) | yes | 2 s steady; 6 s when it has no trackers | 15 s readiness cap; wait for a missing lower section up to min(20 s, the app's page timeout) |
| activity | no activity link (only the Rewards content has one) and at least one tracker or listed link | yes | 2 s steady | 20 s |
| viewAll (Phase 3) | at least one listed link, and the listed count differs from the page it was opened from | yes | 2 s steady | 20 s |

A ready Rewards page follows its activity link when it has one and the app allows a second page; otherwise it posts its own trackers. T007 reopened during Phase 4: the second live refresh after automatic sign-in reached the 15 s cap with `bottom=false activity=true reason=cap` and posted partial Rewards trackers. At the readiness cap, an available activity link is followed even if the page has not settled or reached the bottom, with the same handoff note as a ready navigation. A missing lower section can continue loading up to min(20 s, the app's page timeout); an activity link arriving during that wait is followed. Once the activity link is pressed, the script waits for navigation or reports timeout rather than posting Rewards trackers. If no activity link is followed, the page still posts what it has at the applicable cap with `reason=cap`. At its cap an activity page posts with `reason=cap` only when its marker holds; while it still shows the Rewards content it posts `benefitsUnreadable` (`reason=timeout`), so Rewards content is never stored as the activity page.

**Handoff across the restart.** Before pressing a link or a switcher option, the script notes, in its own document-scoped memory (not page storage), what it pressed, the target card, and a fingerprint of the trackers on screen (titles and amounts, never posted). The next run on the same document adopts a note younger than 30 s. A full document load drops the note, which is safe because a new document holds no old content.

**Switch invariant.** After a switch, whether watched in one run or adopted from a note, the page is ready only when the selected card's digits match the target and the tracker fingerprint is non-empty and different from the one before the switch. An emptied tracker area is not ready. After the 12 s switch cap: with the markers present and the tracker area steady and empty, the page posts an empty read with `reason=cap`; with the old fingerprint still on screen it posts `benefitsUnreadable` with `reason=switchMismatch`, so the old card's trackers are never stored under the new card. Two cards whose trackers match in title and amount therefore fail that card rather than risk a wrong read.

**Run deadline.** The source keeps one deadline for the whole read (`BENEFITS_TIMEOUT_MS` minus a 2 s margin) and sends each page `min(20 s, time left minus 2 s)`; the script also applies the cap of the page's kind. The measured worst case (card list plus 4 cards, 2 pages each; 7 to 16 s per card, at most 12.4 s per page) is about 60 s, so it fits. When time runs short the read cuts in this order, logging each cut:

1. When a card's Rewards page starts, its second page is allowed only while the time left covers 20 s for that page plus 20 s for this card's first page and for each card still waiting after it; otherwise that card's Rewards page posts its own trackers, and every later card also reads its first page only. The first-page reserve includes the late-lower-section allowance introduced by the Phase 4 T007 correction; the former 15 s reserve could spend time on a second page and leave the last card unread.
2. A new card starts only while at least 10 s remain; otherwise the read ends with the remaining cards unread, so their stored benefits stay.

**Rejected alternative (B).** One fixed longer settle for every page was rejected: the activity page's marker (no activity link) and the Rewards page's marker (a view-all or activity link) were present in every capture, and a longer settle alone would still read the Rewards content under the activity address, because that content stays steady for longer than any reasonable settle.

## Amendment 2026-11-12: the view-all page for cards without an activity page

Origin: v0.3.0 plan, task 3.1 (T012). This amends the outcome: a third page is read.

**Context.** The v0.3.0 capture record shows a "View all benefits" link on every card. On Platinum and Business Platinum the view-all page has the same structure as the activity page. On Hilton Surpass and Gold Delta SkyMiles it shows the card switcher, the selected card's own trackers, and a card-specific list (20 and 24 benefits) with no enrollment marks. Whether the bare `/card-benefits/view-all` address opens the selected card was not tested.

**Options.**

- **(A)** The source loads the bare `/card-benefits/view-all` address as a checked spec field. Rejected: untested, and a bare address may open the account's default card.
- **(B) Chosen.** The page script presses the page's own view-all link, as it presses the activity link.
- **(C)** A card whose Rewards page shows no view-all link keeps trackers only (the v0.2 behavior); it stays a known gap for that card.

**Outcome.**

- A ready Rewards page with an activity link follows it, as before; the activity page holds the full list.
- A ready Rewards page with no activity link but a view-all link, when the app allows a second page, posts its trackers with the control field `next=viewAll` (a message field, not a diagnostics value), then presses the view-all link with a handoff note. The link may carry the account key in its query: the app never logs, stores, or forwards an address beyond its host, and matches pages by path only.
- The app accepts `/card-benefits/view-all` on `global.americanexpress.com`. A view-all page is ready when its list is non-empty and differs in count from the page it was opened from, at the bottom, steady for 2 s (the table above). It posts its listed benefits with `page=viewAll`; the app takes only the listed benefits from it, because the trackers come from the Rewards page.
- `next` is accepted only on a Rewards message with no listed benefits.

**Per-card state.**

| State | Message | Result |
|---|---|---|
| awaitingRewards | Rewards or activity benefits for the card | Stored as read (the activity page covers every section; a Rewards page alone covers the tracker sections); the card is complete. |
| awaitingRewards | Rewards benefits with `next=viewAll` | Trackers held and stored for the tracker sections; state becomes awaitingViewAll for that message's last digits. |
| awaitingViewAll | View-all benefits with the same digits | The list joins the held trackers; the card covers every section and is complete. An empty list replaces the stored one only with `reason=stable`; otherwise the list counts as unread. |
| awaitingViewAll | View-all benefits with other digits | Dropped and logged as `switchMismatch`; the card keeps its stored list (listUnread). |
| awaitingViewAll | Rewards or activity benefits | Dropped and counted (a late message from the first page). |
| awaitingViewAll | Unreadable page, or no view-all message within that page's timeout plus 5 s | The list is unread; the card keeps its stored list and its new trackers, and is not counted as failed. |
| any other | View-all benefits | Dropped and counted. |

**Storage.** Each card read names the sections it covered: a Rewards page alone covers the tracker sections (spend progress, credits, completed, other); a list covers the listed section; an activity page, or Rewards plus view-all, covers all. Only those sections are replaced, in one transaction under the program's lock, so a read that reaches only part of a card's pages never erases what the other pages stored.

## Amendment 2026-11-30: Selected-Card Standalone Lists

The owner reports a refresh that applies one card and leaves three unread. Count-only source diagnostics identify a switched View-all response without the preceding Rewards-to-list message; rejecting it leaves the reader waiting until the unchanged whole-read budget expires. A card switch is allowed to land on that page directly.

The native reader can accept this standalone response only when its requested card matches the parsed selected card on the current qualified View-all page. Existing origin, current-page and nonce checks remain required. A full page reload or an already-selected requested card need not carry a page-local switch flag; that flag does not survive a new document. This path grants LISTED coverage only. It never treats the list page's repeated trackers as tracker coverage or erases stored unread sections. An unsolicited, wrong-card or unsettled empty standalone list remains rejected; traversal proceeds to later cards instead of waiting on a discarded response. The existing awaited View-all path remains unchanged, including same-card checking and empty-list readiness.

The decision does not admit Amex merchant offers, construct issuer addresses, extend read deadlines, change credentials or SMS permissions, or count a dispatched enrollment as confirmed. Actual card and page stages feed the existing page progress flow, with partial and failed outcomes distinguished from successful reads. Synthetic core, real WebView traversal and normal/large-text progress tests qualify the implementation separately from live source acceptance.

## Amendment 2026-12-01

LISTED-only admission prevents starvation but does not establish tracker freshness. When the unchanged read budget allows, the native reader may try one existing same-origin Rewards anchor on that requested card's qualified list. Returned pages keep the current-page, nonce and native card-binding requirements. Navigation that fails or never completes retains the list and proceeds with partial feedback; it does not retry indefinitely. A later Rewards read retains the already-qualified list until a new list replaces it, avoiding deletion or duplicate list entries. Matching section generations make unread trackers explicit on the card tile and detail page. No new credential, SMS, merchant-offer activation or address-construction authority follows from this amendment.

## Clarification 2026-12-12: read budget sized by card count

The owner reported that most credits showed "Progress has not been read". The private captures show why the run deadline of the 2026-11-12 clarification hurt: a Platinum card's Rewards page shows 2 trackers and no open credit, while its activity page shows 8 to 10. Once one second page was cut, every later card skipped its activity page, so those cards kept list rows without amounts. This clarification replaces that cut order; the rest of the 2026-11-12 clarification stands.

- **Sized budget**: the whole benefits read gets a budget sized once, before the read, from the number of cards stored for the program: per card, a first page (20 s), an activity page (20 s), and navigation (10 s), plus a margin. A missing or empty card list counts as one card. The budget is never below the earlier fixed 120 s and never above 8 minutes. The same value bounds the read in the sync manager. A one-card read and a card-list read keep 120 s.
- **First page reserved**: every waiting card keeps a 20 s slot for its Rewards page, which posts its trackers.
- **View-all cut first**: a card may open its view-all page only while the time left also keeps an activity page for every waiting card. Its trackers were already posted from Rewards, so cutting it loses only list rows, which stay stored.
- **Activity kept**: a card may follow its activity link while the time left covers that page plus each waiting card's first page.
- **A cut activity page keeps stored trackers**: when a card's activity page is cut, its Rewards page posts only a partial set (2 of 10 trackers on a Platinum card). A Rewards message that still shows the activity link therefore supplies no tracker coverage, as a timed-out Rewards page already did, so the trackers stored by the last full read stay, and the card shows "Not read in the last refresh".
- **Per card, not sticky**: each card's Rewards page decides for that card only. A cut for one card never cuts a later card that fits.
- **Fetch permit**: a longer read holds one of the two fetch permits for longer; the 8-minute limit bounds that.

Debug builds log one count-only coverage line per card (tag `MileStoneBenefits`): credits, credits without amounts, listed credits that matched no tracker, and the second page's kind and outcome. Its only text is the program id.

## Clarification 2026-12-13: in-page expansion before every read

Issuer pages often show part of a benefit list and hide the rest behind an in-page "Show more", "View more", "See all" or "Load more" control. The owner's direction is a general rule, not a rule per card: every benefits page is opened completely before it is read.

- **What is pressed**: a visible button (a `button`, a `role="button"` element, or a Chase `mds-button`) whose label starts with Show, View, See or Load followed by More or All, up to 40 characters.
- **What is never pressed**: a link to another address, a control in the site's navigation, header, footer or a dialog, a control already expanded, a control whose label names an offer, an enrollment, an activation, an application, a redemption, terms, transactions, statements, payments or activity, and on Amex any control under an "offers" heading.
- **Until nothing new appears**: the same control is pressed again only after the page grew since its last press, at most 12 presses per page. Each press restarts the settle wait, so the page is read only after it stops growing.
- **Within the page's time**: Amex presses only inside the page's own cap. Chase presses on the benefit list, again when the list draws itself collapsed after a credit visit, and stops leaving time to read the list.
- **Diagnostics**: debug builds add the press count and the count of progress bars of any kind on the page to the page line (Amex), and the planned, opened and missed credit-page visits plus the press count to the card line (Chase). These are counts only.
- **Most trackers wins**: when a card's Rewards page was read and its view-all page then settles showing more trackers (opened by its own "Show more"), the view-all page's trackers are kept. A view-all page reached directly, or after an unread Rewards page, still supplies only the list, because an unopened list page shows only some trackers.
- **No press loop**: a card's read loads at most 4 pages (Rewards, one second page, a Rewards revisit, its list). Past that, the card's later pages press nothing, since a pressed control changed the address; debug builds log `benefits expand off`.
- **Chase credit pages**: every credit row with an amount gets its page opened, except a fully redeemed one; a credit tagged "Activate", "Enroll" or "Locked" is opened too, and nothing on its page is pressed. Without its tracker box, the gauge is read from the credit's status tile, or from the page when the page shows exactly one bar.
- **Untracked credits show $0** (owner decision): a credit with no tracker anywhere on the issuer's pages has not been used yet ("Not Unlocked", not enrolled, not activated). It shows $0 of the dollar amount leading its title, else leading its description, until a tracker with real numbers replaces it. A credit with no stated amount keeps "Amounts not read yet".
- **Implied yearly maximum** (owner decision): a monthly credit the issuer states only as earned this year (Walmart+) gets a bar against 12 months of its monthly cost including tax. The monthly cost is the earnings so far divided by the months elapsed, never less than the monthly amount its description states; the maximum is never less than what was already earned.
- **Section order** (owner decision): the Benefits sections read Welcome bonus, Spending goals (formerly Spend trackers: spend an amount to unlock a reward), Credits, Merchant offers, Other benefits.
