package com.bendourthe.milestone.data.catalog

import com.bendourthe.milestone.domain.BalanceUnit
import com.bendourthe.milestone.domain.BenefitsAdapter
import com.bendourthe.milestone.domain.BenefitsSpec
import com.bendourthe.milestone.domain.CatalogRepository
import com.bendourthe.milestone.domain.CatalogSearch
import com.bendourthe.milestone.domain.ExtractionSpec
import com.bendourthe.milestone.domain.Program
import com.bendourthe.milestone.domain.ProgramCategory
import com.bendourthe.milestone.domain.ProgramCategory.AIRLINE
import com.bendourthe.milestone.domain.ProgramCategory.CREDIT_CARD
import com.bendourthe.milestone.domain.ProgramCategory.HOTEL
import com.bendourthe.milestone.domain.SelectorStrategy
import com.bendourthe.milestone.domain.SyncCapability

/**
 * The 14 supported programs. URLs, hosts, and capabilities come from
 * `docs/releases/v0/v0.1/development/v0.1.0-site-feasibility.md`; hosts must never be added from anywhere else.
 */
class StaticCatalogRepository : CatalogRepository {
    override val programs: List<Program> = PROGRAMS.sortedBy { it.displayName.lowercase() }

    private val byId = programs.associateBy { it.programId }

    override fun program(programId: String): Program? = byId[programId]

    override fun search(query: String): List<Program> = CatalogSearch.filter(programs, query)

    companion object {
        /** Programs with a `res/drawable-nodpi/logo_<id>.png`; the rest show their monogram. */
        private val BUNDLED_LOGOS = setOf(
            "amex", "chase", "capitalone", "citi", "delta", "united", "alaska",
            "aeroplan", "aadvantage", "marriott", "hyatt", "hilton",
        )

        private const val NO_ACCOUNT = "Not verified: no account was available to test sign-in."

        private fun css(selector: String, loggedIn: String, login: String, signedOutSelector: String? = null) = SyncCapability.Automatic(
            ExtractionSpec.Selector(SelectorStrategy.CSS, selector, Regex(loggedIn), Regex(login), signedOutSelector = signedOutSelector),
        )

        /** Verified against a signed-in capture: the available points in the account overview's loyalty row. */
        const val ALASKA_CSS = ".loyalty-info-row .available-points .display-md"

        /** Verified against a signed-in capture: the points beside the member name in the signed-in account menu. */
        const val AEROPLAN_CSS = ".ac-account-menu-button-logged-in .ac-account-menu-user-name-points .ac-labels-l-bold"

        /**
         * Verified against a signed-in capture: the header member card repeats three times (drawer, mobile nav, tab
         * bar) with generated class names; only the drawer copy has a stable ARIA label.
         */
        const val HYATT_CSS = "[role=dialog][aria-label='Your account'] .hbe-header_member-card-points-balance"

        /** Verified against a signed-in capture: the points in the member info block at the top of My Account. */
        const val HILTON_CSS = "[data-testid=honorsPointsBlock] span.font-headline"

        private fun xpath(expression: String, loggedIn: String, login: String, checkSessionAtLogin: Boolean = false) = SyncCapability.Automatic(
            ExtractionSpec.Selector(SelectorStrategy.XPATH, expression, Regex(loggedIn), Regex(login), checkSessionAtLogin = checkSessionAtLogin),
        )

        /** Verified against a signed-in capture; the same overview also lists co-brand Delta and Hilton balances. */
        const val AMEX_XPATH = "//div[@data-testid='reward-balance']" +
            "[contains(following::text()[normalize-space()][1], 'Membership Rewards')]" +
            "/div[contains(@class, 'heading-sans-small-bold')]"

        /** The balance is only in the web component's `label` attribute; its text renders inside a shadow root. */
        const val CHASE_XPATH = "//mds-list[@data-testid='rewards-multi-navigation-tile-TileListId']" +
            "/mds-list-item[contains(@description, 'Ultimate Rewards')]/@label"

        /** Verified against a signed-in home page: the miles under the member name in the header account button. */
        const val DELTA_XPATH = "//div[@id='mach-core-login-flyout-name-container']/span[contains(., 'miles')]"

        /**
         * Verified against a signed-in My United page: the number under the MILES heading. Class names end
         * in a generated suffix, so only their stable prefix is matched; the header greeting and recent activity also
         * show miles and are left out.
         */
        const val UNITED_CSS = "[class*='MileageBalance__totalMiles'] > span"

        /** Verified against a signed-in home page: the points in the account panel the header's member button opens. */
        const val MARRIOTT_CSS = "[role=dialog][aria-labelledby=account-panel-label] h4[data-testid=points]"
        const val MARRIOTT_PANEL_BUTTON = "button[data-testid=common-static-SignInDrawer]"

        /** A card that earns Rewards cash: the amount is split into sign, dollars, and superscript cents. */
        const val CAPITALONE_XPATH = "//c1-ease-rewards-tile[.//*[contains(@class, 'labels__balance')][contains(., 'Rewards cash')]]" +
            "//div[contains(concat(' ', normalize-space(@class), ' '), ' primary-detail__balance ')]"

        private fun program(
            id: String,
            name: String,
            category: ProgramCategory,
            monogram: String,
            color: Long,
            unit: String,
            loginUrl: String,
            dashboardUrl: String,
            hosts: Set<String>,
            capability: SyncCapability,
            popular: Boolean,
            balanceUnit: BalanceUnit = BalanceUnit.POINTS,
            textKeywords: Set<String> = setOf(id, name.lowercase(java.util.Locale.ROOT)),
            asksLastName: Boolean = false,
            benefits: BenefitsSpec? = null,
            approvalAppName: String? = APPROVAL_APP_NAMES[id],
        ) = Program(
            programId = id,
            displayName = name,
            category = category,
            monogram = monogram,
            logoKey = "logo_$id".takeIf { id in BUNDLED_LOGOS },
            isPopular = popular,
            brandColorArgb = color,
            unitLabel = unit,
            loginUrl = loginUrl,
            dashboardUrl = dashboardUrl,
            allowedHosts = hosts,
            identityProviderHosts = emptySet(),
            syncCapability = capability,
            balanceUnit = balanceUnit,
            textKeywords = textKeywords,
            asksLastName = asksLastName,
            benefits = benefits,
            approvalAppName = approvalAppName,
        )

        /** Issuer apps that approve sign-ins, by program (ADR-0012); other programs use their display name. */
        private val APPROVAL_APP_NAMES = mapOf("amex" to "Amex", "chase" to "Chase", "capitalone" to "Capital One")

        /**
         * Verified against the 2026-11-12 captures of four cards (ADR-0008): Amex's own test ids, plus the h4 inside a
         * benefit's detail link and the utility class of its description. Hashed class names are never used.
         */
        val AMEX_BENEFITS = BenefitsSpec(
            entryUrl = "https://global.americanexpress.com/rewards",
            host = "global.americanexpress.com",
            paths = setOf("/rewards", "/card-benefits/activity", "/card-benefits/view-all", "/card-benefits/terms"),
            selectors = mapOf(
                "combobox" to "[data-testid=simple_switcher_combobox]",
                "option" to "[data-testid=simple_switcher_listbox] [role=option]",
                "optionName" to "[data-testid=simple_switcher_display_name]",
                "optionDigits" to "[data-testid=simple_switcher_display_number_val]",
                "selected" to "[data-testid=simple_switcher_selected_option_display]",
                "tracker" to "[role=group][data-testid^=container-]",
                "trackerHeading" to "[data-testid^=heading-]",
                "trackerSpent" to "[data-testid=tracker-spent-amount]",
                "trackerSpentSection" to "[data-testid=tracker-spent-section]",
                "trackerRemaining" to "[data-testid=tracker-remaining-section]",
                // A membership credit's tracker states its amount only in a badge ("Earned this Year: $N").
                "trackerBadge" to "[class*=MembershipTextBadge]",
                "trackerDone" to "[data-testid^=icon-check-]",
                "trackerDescription" to "[data-testid^=description-]",
                "listLink" to "a[href*='/card-benefits/detail/']",
                "listMore" to "[data-testid=learn-more-quick-view-list]",
                "listDescription" to ".color-text-subtle",
                "activityLink" to "a[href*='/card-benefits/activity']",
                "activityPath" to "/card-benefits/activity",
                "viewAllLink" to "a[href*='/card-benefits/view-all']",
                "rewardsPath" to "/rewards",
                "viewAllPath" to "/card-benefits/view-all",
                // The card product's terms page, one per product, linked from the view-all page (2026-12-17 captures).
                "termsLink" to "a[href*='/card-benefits/terms/']",
                "termsPath" to "/card-benefits/terms/",
                "termsHeading" to "main div.font-weight-bold",
            ),
        )

        /**
         * Chase (ADR-0009). The Benefits page is a route of the signed-in dashboard whose address carries account
         * parameters, so the read follows the owner's path instead: a card on the dashboard, then More, then Benefits.
         * [moreLabel] and [benefitsLabel] are anchored, case-insensitive patterns for those two fixed interface labels.
         * Page parts come from the 2026-11-15 captures: Chase's own test ids and stable class names, never hashed ones.
         */
        val CHASE_BENEFITS = BenefitsSpec(
            entryUrl = "https://secure.chase.com/web/auth/dashboard",
            host = "secure.chase.com",
            paths = setOf("/web/auth/dashboard"),
            selectors = mapOf(
                "page" to "[data-testid=benefits-hub-page]",
                "selectorButton" to "a[data-testid=card-selector-button]",
                "sheet" to "[data-testid=card-selector-sheet]",
                "sheetOption" to "li[data-selected]",
                "group" to "ul[data-testid^=nonFeaturedBenefits-]",
                "row" to "li.nonFeaturedListItem-listItem",
                "rowTitle" to ".nfli-text > p:not(.nfli-text-tag)",
                "rowTag" to ".nfli-text-tag",
                "rowValue" to ".nfli-value",
                "tracker" to "mds-progress-bar",
                // The home page's card groups: "Personal", or a business's name (2026-11-15 captures).
                "homeGroup" to "[data-testid=account-accordion-subdivision]",
                "moreLabel" to "^more$",
                "benefitsLabel" to "^(card )?benefits$",
                // A credit's own page, opened from its row (2026-11-21 captures): the status tile, its gauge with
                // "$X/$Y" beside it, and its status line ("Redeemed").
                "creditGroup" to "ul[data-testid*=Credit]",
                "creditDetail" to "[data-testid=benefit-status-tile]",
                "creditTracker" to "[data-testid=benefit-status-tracker-container]",
                "creditStatus" to "[data-testid=iconFooterTitle]",
                // Each benefit's terms, with its h3 title, in the page's slide-in panel (2026-12-17 captures).
                "terms" to "div.termsAndConditions",
            ),
            adapter = BenefitsAdapter.CHASE,
        )

        private val PROGRAMS = listOf(
            program(
                "amex", "American Express", CREDIT_CARD, "AX", 0xFF006FCF, "pts",
                loginUrl = "https://www.americanexpress.com/en-us/account/login",
                dashboardUrl = "https://global.americanexpress.com/overview",
                hosts = setOf("www.americanexpress.com", "global.americanexpress.com"),
                capability = xpath(AMEX_XPATH, "^https://global\\.americanexpress\\.com/overview", "/account/login"),
                popular = true,
                textKeywords = setOf("american express", "amex"),
                benefits = AMEX_BENEFITS,
            ),
            program(
                "chase", "Chase", CREDIT_CARD, "CH", 0xFF117ACA, "pts",
                loginUrl = "https://secure.chase.com/web/auth/dashboard",
                dashboardUrl = "https://secure.chase.com/web/auth/dashboard",
                hosts = setOf("secure.chase.com"),
                capability = xpath(CHASE_XPATH, "^https://secure\\.chase\\.com/web/auth/dashboard", "logon"),
                popular = true,
                textKeywords = setOf("chase"),
                benefits = CHASE_BENEFITS,
            ),
            program(
                "capitalone", "Capital One", CREDIT_CARD, "C1", 0xFF004977, "cash",
                loginUrl = "https://verified.capitalone.com/auth/signin",
                dashboardUrl = "https://myaccounts.capitalone.com/accountSummary",
                hosts = setOf("verified.capitalone.com", "myaccounts.capitalone.com"),
                capability = xpath(CAPITALONE_XPATH, "^https://myaccounts\\.capitalone\\.com/accountSummary", "^https://verified\\.capitalone\\.com/"),
                popular = true,
                balanceUnit = BalanceUnit.CASH_CENTS,
                textKeywords = setOf("capital one"),
            ),
            program(
                "citi", "Citi", CREDIT_CARD, "CT", 0xFF003B70, "pts",
                loginUrl = "https://www.citi.com/",
                dashboardUrl = "https://www.citi.com/",
                hosts = setOf("www.citi.com"),
                capability = SyncCapability.ManualOnly(NO_ACCOUNT),
                popular = false,
            ),
            program(
                "bilt", "Bilt", CREDIT_CARD, "BI", 0xFF1A1A1A, "pts",
                loginUrl = "https://www.bilt.com/login",
                dashboardUrl = "https://www.bilt.com/login",
                hosts = setOf("www.bilt.com"),
                capability = SyncCapability.ManualOnly(NO_ACCOUNT),
                popular = false,
            ),
            program(
                "delta", "Delta SkyMiles", AIRLINE, "DL", 0xFF003A70, "miles",
                loginUrl = "https://www.delta.com/login/loginPage",
                dashboardUrl = "https://www.delta.com/",
                hosts = setOf("www.delta.com", "signin.delta.com"),
                capability = xpath(DELTA_XPATH, "^https://www\\.delta\\.com/(\\?|#|$)", "^https://(www\\.delta\\.com/login/|signin\\.delta\\.com/)", checkSessionAtLogin = true),
                popular = true,
            ),
            program(
                "united", "United MileagePlus", AIRLINE, "UA", 0xFF002244, "miles",
                loginUrl = "https://www.united.com/en/us/myunited",
                dashboardUrl = "https://www.united.com/en/us/myunited",
                hosts = setOf("www.united.com"),
                capability = css(UNITED_CSS, "^https://www\\.united\\.com/[a-z]{2}/[a-z]{2}/myunited", "/(sign-?in|login)"),
                popular = true,
                textKeywords = setOf("united"),
            ),
            program(
                "alaska", "Alaska Atmos Rewards", AIRLINE, "AS", 0xFF01426A, "pts",
                loginUrl = "https://www.alaskaair.com/atmosrewards/account/overview/",
                dashboardUrl = "https://www.alaskaair.com/atmosrewards/account/overview/",
                hosts = setOf("www.alaskaair.com", "auth0.alaskaair.com"),
                textKeywords = setOf("alaska", "atmos"),
                capability = css(ALASKA_CSS, "^https://www\\.alaskaair\\.com/atmosrewards/account/overview", "^https://auth0\\.alaskaair\\.com/"),
                popular = false,
            ),
            program(
                "aeroplan", "Air Canada Aeroplan", AIRLINE, "AC", 0xFFD22630, "pts",
                loginUrl = "https://www.aircanada.com/aeroplan/member/dashboard",
                dashboardUrl = "https://www.aircanada.com/aeroplan/member/dashboard",
                hosts = setOf("www.aircanada.com", "login.aircanada.com", "auth.api-gw.dbaas.aircanada.com", "akamai-gw.dbaas.aircanada.com"),
                capability = css(
                    AEROPLAN_CSS,
                    "^https://www\\.aircanada\\.com/aeroplan/member/dashboard",
                    "^https://(login\\.aircanada\\.com|(auth\\.api|akamai)-gw\\.dbaas\\.aircanada\\.com)/",
                    signedOutSelector = ".ac-account-menu-button-not-logged-in",
                ),
                popular = false,
                textKeywords = setOf("air canada", "aeroplan"),
            ),
            program(
                "aadvantage", "American Airlines AAdvantage", AIRLINE, "AA", 0xFF0078D2, "miles",
                loginUrl = "https://www.aa.com/loyalty/login",
                dashboardUrl = "https://www.aa.com/loyalty/login",
                hosts = setOf("www.aa.com"),
                capability = SyncCapability.ManualOnly(NO_ACCOUNT),
                popular = false,
            ),
            program(
                "britishairways", "British Airways Club", AIRLINE, "BA", 0xFF075AAA, "Avios",
                loginUrl = "https://www.britishairways.com/travel/loginr/public/en_us",
                dashboardUrl = "https://www.britishairways.com/travel/loginr/public/en_us",
                hosts = setOf("www.britishairways.com"),
                capability = SyncCapability.ManualOnly(NO_ACCOUNT),
                popular = false,
            ),
            program(
                "marriott", "Marriott Bonvoy", HOTEL, "MB", 0xFF8E1A23, "pts",
                loginUrl = "https://www.marriott.com/sign-in.mi",
                dashboardUrl = "https://www.marriott.com/default.mi",
                hosts = setOf("www.marriott.com"),
                capability = SyncCapability.Automatic(
                    ExtractionSpec.Selector(
                        SelectorStrategy.CSS, MARRIOTT_CSS, Regex("^https://www\\.marriott\\.com/default\\.mi"), Regex("/sign-in\\.mi"),
                        revealSelector = MARRIOTT_PANEL_BUTTON,
                    ),
                ),
                popular = true,
            ),
            program(
                "hyatt", "World of Hyatt", HOTEL, "WH", 0xFF00436A, "pts",
                loginUrl = "https://www.hyatt.com/en-US/member/sign-in/traditional?returnUrl=https%3A%2F%2Fwww.hyatt.com%2Fprofile%2Fen-US%2Faccount-overview",
                dashboardUrl = "https://www.hyatt.com/profile/en-US/account-overview",
                hosts = setOf("www.hyatt.com", "world.hyatt.com"),
                capability = css(HYATT_CSS, "^https://www\\.hyatt\\.com/profile/[A-Za-z-]+/account-overview", "/(sign-?in|login)"),
                popular = false,
                asksLastName = true,
            ),
            program(
                "hilton", "Hilton Honors", HOTEL, "HH", 0xFF104C97, "pts",
                loginUrl = "https://www.hilton.com/en/hilton-honors/login/",
                dashboardUrl = "https://www.hilton.com/en/hilton-honors/guest/my-account/",
                hosts = setOf("www.hilton.com"),
                capability = css(HILTON_CSS, "^https://www\\.hilton\\.com/en/hilton-honors/guest/my-account", "/hilton-honors/login"),
                popular = false,
            ),
        )
    }
}
