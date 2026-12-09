package com.bendourthe.milestone.ui.auth

import com.bendourthe.milestone.sync.extract.ChaseBenefitsReader
import com.bendourthe.milestone.sync.extract.BindingHasher
import com.bendourthe.milestone.sync.extract.ChaseOfferAccount
import com.bendourthe.milestone.sync.webview.HostPolicy
import java.net.URI
import java.net.URLDecoder
import java.util.Locale
import java.security.SecureRandom

private val accountFields = setOf("accountid", "accountidentifier", "selectedaccountid", "cardid", "cardidentifier")
private val routeParameter = Regex("(?:^|[?;&])([A-Za-z][A-Za-z0-9_-]{0,47})=([^&;]*)")

/** Session-only pseudonyms. The random key stays in memory and is never saved or exposed. */
private object CaptureAccountTags {
    private val random = SecureRandom()
    private val hasher = BindingHasher(ByteArray(32).also(random::nextBytes))
    private val session = ByteArray(16).also(random::nextBytes).joinToString("") { "%02x".format(it) }
    fun metadata(account: String) = " data-milestone-route-session=\"$session\"" +
        " data-milestone-route-account-tag=\"${hasher.hash("chase", account)}\""
}

/** Diagnostic only: fixed counts/session tags, never a URL, raw identifier or source-admission grant. */
internal fun captureRouteMetadata(programId: String, url: String?, savedBenefitsControl: String? = null): String {
    if (programId != "chase" || url == null || url.length > 8192 || !HostPolicy.isAllowed(url, listOf("chase.com"))) return ""
    val uri = try { URI(url) } catch (_: java.net.URISyntaxException) { return "" }
    val fields = sortedSetOf<String>()
    val values = mutableMapOf<String, MutableSet<String>>()
    for (part in listOfNotNull(uri.rawQuery, uri.rawFragment)) {
        for (match in routeParameter.findAll(part)) {
            val name = match.groupValues[1].lowercase(Locale.ROOT)
            if (name !in accountFields) continue
            fields.add(name)
            val value = try { URLDecoder.decode(match.groupValues[2], "UTF-8") } catch (_: IllegalArgumentException) { continue }
            if (value.length < 6 || !ChaseBenefitsReader.isControl(value)) continue
            values.getOrPut(name) { mutableSetOf() }.add(value)
        }
    }
    val count = values.values.flatten().toSet().size
    val conflicts = values.values.count { it.size > 1 }
    val account = values["accountid"]?.singleOrNull()?.takeIf { count == 1 && conflicts == 0 }
    val saved = savedBenefitsControl?.takeIf { it.length >= 6 && ChaseBenefitsReader.isControl(it) }
    val comparison = when {
        saved == null || account == null || fields != setOf("accountid") || ChaseOfferAccount.fromPage(url) == null -> "unknown"
        saved == account -> "match"
        else -> "different"
    }
    return " data-milestone-route-account-fields=\"${fields.joinToString(",")}\"" +
        " data-milestone-route-account-count=\"$count\"" +
        " data-milestone-route-account-conflicts=\"$conflicts\"" +
        " data-milestone-benefits-archive-control-available=\"${if (saved != null) 1 else 0}\"" +
        " data-milestone-benefits-archive-control-comparison=\"$comparison\"" +
        (account?.let(CaptureAccountTags::metadata) ?: "")
}
