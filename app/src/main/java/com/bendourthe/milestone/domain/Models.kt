package com.bendourthe.milestone.domain

import java.math.BigDecimal
import java.net.URI
import java.text.NumberFormat
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import java.util.Locale

enum class ProgramCategory(val label: String) {
    CREDIT_CARD("Credit cards"),
    AIRLINE("Airlines"),
    HOTEL("Hotels"),
}

enum class SelectorStrategy { CSS, XPATH }

/** How a program's balance is located on its dashboard page. */
sealed interface ExtractionSpec {
    data class Selector(
        val strategy: SelectorStrategy,
        val expression: String,
        val loggedInUrlPattern: Regex,
        val loginUrlPattern: Regex,
        /** A CSS selector for the control that shows the balance (Marriott's account panel), pressed once if needed. */
        val revealSelector: String? = null,
        /** Explicit signed-out account state; a generic sign-in link is not sufficient. */
        val signedOutSelector: String? = null,
        /** Probe the existing issuer login route when a home page has no reliable signed-out signal. Never grants credential filling. */
        val checkSessionAtLogin: Boolean = false,
    ) : ExtractionSpec
}

/** What a balance counts. Cash balances are stored as whole cents. */
enum class BalanceUnit(val typeLabel: String) {
    POINTS("Points and miles"),
    CASH_CENTS("Cash back"),
}

/**
 * Where and how a program's card benefits are read (ADR-0008). [entryUrl] opens the read; card and benefit
 * messages are accepted only from https pages on [host] whose path starts with one of [paths]. [selectors] are
 * CSS selectors the page script reads by name (keys listed in [SELECTOR_KEYS]).
 */
data class BenefitsSpec(
    val entryUrl: String,
    val host: String,
    val paths: Set<String>,
    val selectors: Map<String, String>,
    /** Which page script mode and reader handle this program's benefits (ADR-0008 Amex, ADR-0009 Chase). */
    val adapter: BenefitsAdapter = BenefitsAdapter.AMEX,
) {
    init {
        require(entryUrl.startsWith("https://$host/")) { "benefits entryUrl must be https on $host" }
        require(paths.isNotEmpty() && paths.all { it.startsWith("/") }) { "benefits paths must be absolute" }
        val keys = if (adapter == BenefitsAdapter.AMEX) SELECTOR_KEYS else CHASE_SELECTOR_KEYS
        require(selectors.keys == keys) { "benefits selectors must be exactly $keys" }
    }

    /** True only for an https address on [host] whose path is one of [paths] or below it. */
    fun accepts(url: String?): Boolean {
        val uri = runCatching { URI(url ?: return false) }.getOrNull() ?: return false
        if (uri.scheme != "https" || uri.host != host || uri.port != -1) return false
        val path = uri.rawPath.orEmpty()
        return paths.any { path == it || path.startsWith("$it/") }
    }

    /**
     * The benefits page kind of [url] by path prefix, as `extract.js` classifies it (ADR-0008, 2026-11-12
     * clarification): activity, then viewAll, then rewards; null for any other address.
     */
    fun kindOf(url: String?): String? {
        val path = runCatching { URI(url ?: return null) }.getOrNull()?.rawPath ?: return null
        return listOf("terms" to "termsPath", "activity" to "activityPath", "viewAll" to "viewAllPath", "rewards" to "rewardsPath")
            .firstOrNull { (_, key) -> selectors[key]?.let { path.startsWith(it) } == true }?.first
    }

    companion object {
        val SELECTOR_KEYS = setOf(
            "combobox", "option", "optionName", "optionDigits", "selected",
            "tracker", "trackerHeading", "trackerSpent", "trackerSpentSection", "trackerRemaining", "trackerBadge", "trackerDone",
            "trackerDescription", "listLink", "listMore", "listDescription", "activityLink", "activityPath", "viewAllLink",
            "rewardsPath", "viewAllPath",
            // The card's benefit terms page (v0.10.0 Phase 5): its link on the view-all page, its path, its headings.
            "termsLink", "termsPath", "termsHeading",
        )

        /** Chase benefits page structure (ADR-0009, from the 2026-11-15 captures and the owner's navigation path). */
        val CHASE_SELECTOR_KEYS = setOf(
            "page", "selectorButton", "sheet", "sheetOption", "group", "row", "rowTitle", "rowTag", "rowValue", "tracker",
            "moreLabel", "benefitsLabel", "homeGroup", "creditGroup", "creditDetail", "creditTracker", "creditStatus",
            // One benefit's terms block on the Benefits page, holding its own h3 title (v0.10.0 Phase 5).
            "terms",
        )
    }
}

/** The benefits page script mode and reader for a program. */
enum class BenefitsAdapter { AMEX, CHASE }

sealed interface SyncCapability {
    data class Automatic(val spec: ExtractionSpec) : SyncCapability
    data class ManualOnly(val reason: String) : SyncCapability
}

data class Program(
    val programId: String,
    val displayName: String,
    val category: ProgramCategory,
    val monogram: String,
    val logoKey: String?,
    val isPopular: Boolean,
    val brandColorArgb: Long,
    val unitLabel: String,
    val loginUrl: String,
    val dashboardUrl: String,
    val allowedHosts: Set<String>,
    val identityProviderHosts: Set<String>,
    val syncCapability: SyncCapability,
    val balanceUnit: BalanceUnit = BalanceUnit.POINTS,
    /** Lowercase names a verification text from this program contains; empty means codes are never read for it. */
    val textKeywords: Set<String> = emptySet(),
    /** The site's password sign-in also asks for the member's last name (Hyatt). */
    val asksLastName: Boolean = false,
    /** The short name of the issuer's own app, as in "Approve in your Amex app"; null uses the program name. */
    val approvalAppName: String? = null,
    /** Where the program's card benefits are read; null for programs without a Benefits tab entry. */
    val benefits: BenefitsSpec? = null,
) {
    init {
        require(programId.isNotBlank()) { "programId is blank" }
        require(monogram.length in 1..3) { "$programId: monogram must be 1 to 3 characters" }
        require(isHttps(loginUrl)) { "$programId: loginUrl must be https" }
        require(isHttps(dashboardUrl)) { "$programId: dashboardUrl must be https" }
        require(allowedHosts.isNotEmpty()) { "$programId: allowedHosts is empty" }
    }

    val canSync: Boolean get() = syncCapability is SyncCapability.Automatic

    /** "142,500 pts" for points, "$4.56 cash" for cash held in cents. */
    fun formatBalance(value: Long, locale: Locale): String = when (balanceUnit) {
        BalanceUnit.POINTS -> "${NumberFormat.getIntegerInstance(locale).format(value)} $unitLabel"
        BalanceUnit.CASH_CENTS -> "${NumberFormat.getCurrencyInstance(Locale.US).format(BigDecimal.valueOf(value, 2))} $unitLabel"
    }

    private companion object {
        fun isHttps(url: String): Boolean =
            runCatching { URI(url) }.getOrNull()?.let { it.scheme.equals("https", ignoreCase = true) && !it.host.isNullOrEmpty() } == true
    }
}

enum class BalanceOrigin { SCRAPED }

enum class AccountStatus { CONNECTED, NEEDS_RECONNECT, ERROR, UNSUPPORTED }

enum class SortMode(val label: String) {
    BY_CATEGORY("By category"),
    BY_TYPE("By type"),
    ALPHABETICAL("Alphabetical"),
    CUSTOM("Custom"),
}

/**
 * When every program refreshes by itself, at local midnight; the refresh button and a tile's menu refresh any time.
 * Opening MileStone catches up only on a refresh the phone missed.
 */
enum class RefreshInterval(val label: String) {
    DAILY("Every day at midnight"),
    WEEKLY("Every Sunday at midnight"),
    MONTHLY("Last day of the month at midnight");

    /** The latest scheduled refresh time at or before [nowMs]. */
    fun lastAt(nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): Long {
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val date = when (this) {
            DAILY -> today
            WEEKLY -> today.with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY))
            MONTHLY -> today.with(TemporalAdjusters.lastDayOfMonth()).let { if (it.isAfter(today)) today.minusMonths(1).with(TemporalAdjusters.lastDayOfMonth()) else it }
        }
        return date.atStartOfDay(zone).toInstant().toEpochMilli()
    }

    /** The first scheduled refresh time after [nowMs]. */
    fun nextAt(nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): Long {
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val date = when (this) {
            DAILY -> today.plusDays(1)
            WEEKLY -> today.with(TemporalAdjusters.next(DayOfWeek.SUNDAY))
            MONTHLY -> today.with(TemporalAdjusters.lastDayOfMonth()).let { if (!it.isAfter(today)) today.plusMonths(1).with(TemporalAdjusters.lastDayOfMonth()) else it }
        }
        return date.atStartOfDay(zone).toInstant().toEpochMilli()
    }
}

sealed class FailureReason(val code: String) {
    data object Timeout : FailureReason("timeout")
    data object NeedsAttention : FailureReason("needs_attention")
    data class Network(val httpCode: Int?) : FailureReason("network")
    data object Tls : FailureReason("tls")
    data object Unparseable : FailureReason("unparseable")
    data object SelectorAmbiguous : FailureReason("selector_ambiguous")
    data object Implausible : FailureReason("implausible")
    data object RendererGone : FailureReason("renderer_gone")
    data object Unexpected : FailureReason("unexpected")

    /** The site showed its sign-in form again after MileStone submitted the saved password. */
    data object PasswordRefused : FailureReason("password_refused")

    /** The site asked for a texted code that MileStone could not enter. */
    data object CodeMissing : FailureReason("code_missing")

    /** The issuer requires app approval or a verification method the user must complete. */
    data object VerificationRequired : FailureReason("verification_required")

    /** MileStone's sign-in stopped on a page it does not recognize, or found no form to fill. */
    data object SignInUnfinished : FailureReason("signin_unfinished")

    /** The site showed a robot check (CAPTCHA); MileStone never solves one and pauses automatic sign-in (ADR-0012). */
    data object ChallengeShown : FailureReason("challenge_shown")

    /** A verification step offered nothing MileStone recognizes: the site changed its sign-in steps. */
    data object UnknownStep : FailureReason("unknown_step")

    /** The site rejected an entered code; automatic sign-in pauses so code entry is not locked. */
    data object CodeRejected : FailureReason("code_rejected")

    /** Only app approval remains; the tile offers "Approve sign-in", one tap that sends one push (ADR-0012). */
    data object ApprovalNeeded : FailureReason("approval_needed")

    /**
     * A background sign-in that never finished, because Android stopped it or the process ended. It is shown instead
     * of a second attempt for the same session end, and never pauses automatic sign-in (ADR-0012).
     */
    data object Interrupted : FailureReason("interrupted")

    /** The phone could not open the saved sign-in, so nothing was typed. Not a sign-in stop: it is tried again later. */
    data object VaultUnavailable : FailureReason("vault_unavailable")

    /** A stopped automatic sign-in, as opposed to a failure reading the balance. */
    val isSignInStop: Boolean get() = this == PasswordRefused || this == CodeMissing || this == VerificationRequired ||
        this == SignInUnfinished || this == ChallengeShown || this == UnknownStep || this == CodeRejected || this == ApprovalNeeded

    companion object {
        /** Maps a stored code back to a reason; unknown codes become [Unexpected]. */
        fun fromCode(code: String?): FailureReason? = when (code) {
            null -> null
            Timeout.code -> Timeout
            NeedsAttention.code -> NeedsAttention
            "network" -> Network(null)
            Tls.code -> Tls
            Unparseable.code -> Unparseable
            SelectorAmbiguous.code -> SelectorAmbiguous
            Implausible.code -> Implausible
            RendererGone.code -> RendererGone
            PasswordRefused.code -> PasswordRefused
            CodeMissing.code -> CodeMissing
            VerificationRequired.code -> VerificationRequired
            SignInUnfinished.code -> SignInUnfinished
            ChallengeShown.code -> ChallengeShown
            UnknownStep.code -> UnknownStep
            CodeRejected.code -> CodeRejected
            Interrupted.code -> Interrupted
            ApprovalNeeded.code -> ApprovalNeeded
            VaultUnavailable.code -> VaultUnavailable
            else -> Unexpected
        }
    }
}

sealed interface SyncResult {
    data class Success(val balance: Long) : SyncResult
    data object NeedsReconnect : SyncResult
    data class Failure(val reason: FailureReason) : SyncResult
    data object Unsupported : SyncResult
}

data class LoyaltyAccount(
    val programId: String,
    val balance: Long?,
    val balanceOrigin: BalanceOrigin?,
    val lastUpdatedEpochMs: Long?,
    val lastAttemptEpochMs: Long?,
    val consecutiveFailures: Int,
    val sortOrder: Int,
    val status: AccountStatus,
    val lastError: FailureReason?,
    /** Consecutive unfinished automatic sign-ins; any other stop or a success resets it (ADR-0012). */
    val consecutiveUnfinished: Int = 0,
    /** Why automatic sign-in last stopped, as recorded with the stop; null when none was recorded. */
    val signInStopReason: SignInStopReason? = null,
    /** The verification method name that last led to the balance; tried first next time (ADR-0012). */
    val preferredMethod: String? = null,
    /** Local epoch day of the counted app-approval pushes, how many, and the last one on the monotonic clock. */
    val approvalPushesDay: Long? = null,
    val approvalPushesCount: Int = 0,
    val lastApprovalPushElapsedMs: Long? = null,
) {
    /**
     * The reason a paused saved sign-in is paused. A pause recorded before v0.9.0 has no reason, so it reads as a
     * refused password unless the account's last error says the sign-in was merely unfinished or missed a code:
     * the safe reading never lets a later rule retype a password the site already refused.
     */
    val pauseReason: SignInStopReason
        get() = signInStopReason ?: when (lastError) {
            FailureReason.SignInUnfinished, FailureReason.CodeMissing, FailureReason.UnknownStep -> SignInStopReason.UNFINISHED
            FailureReason.CodeRejected -> SignInStopReason.CODE_REJECTED
            FailureReason.ChallengeShown -> SignInStopReason.CHALLENGE
            else -> SignInStopReason.REFUSED
        }

    /** False when [pauseReason] is only the safe reading of a pause stored without a reason, so no label states it as fact. */
    val pauseReasonRecorded: Boolean get() = signInStopReason != null
}

/** Why an automatic sign-in stopped, as the account record keeps it (ADR-0012). */
enum class SignInStopReason {
    REFUSED,
    CHALLENGE,
    UNFINISHED,
    CODE_REJECTED,
    /** A stop that never pauses: a missing code or a verification step the user must complete. */
    OTHER,
    ;

    companion object {
        /** Consecutive unfinished stops that pause automatic sign-in. */
        const val UNFINISHED_PAUSE_AT = 3

        fun fromName(name: String?): SignInStopReason? = entries.firstOrNull { it.name == name }

        /**
         * The unfinished count after a stop for [reason], and whether automatic sign-in pauses. Only an unfinished stop
         * counts toward the pause; any other stop resets the count.
         */
        fun afterStop(previousUnfinished: Int, reason: SignInStopReason): Pair<Int, Boolean> = when (reason) {
            UNFINISHED -> (previousUnfinished.coerceAtLeast(0) + 1).let { it to (it >= UNFINISHED_PAUSE_AT) }
            REFUSED, CHALLENGE, CODE_REJECTED -> 0 to true
            OTHER -> 0 to false
        }
    }
}

data class BalanceSnapshot(val programId: String, val balance: Long, val origin: BalanceOrigin, val epochMs: Long)
