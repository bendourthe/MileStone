package com.bendourthe.milestone.sync.background

import android.content.Context
import android.content.Intent
import com.bendourthe.milestone.domain.CardKey
import com.bendourthe.milestone.ui.MainActivity
import java.security.MessageDigest
import java.util.UUID

/**
 * The intent a benefit reminder uses to open its card page. MainActivity is exported as the launcher, so any app can
 * send it an intent: only one carrying this installation's own random token is honored.
 */
object CardLinks {
    const val ACTION_OPEN_CARD = "com.bendourthe.milestone.action.OPEN_CARD"
    const val EXTRA_PROGRAM_ID = "programId"
    const val EXTRA_LAST_DIGITS = "lastDigits"
    const val EXTRA_TOKEN = "token"
    private const val TOKEN_KEY = "token"

    /** Reuses the running app: Android delivers it to the open activity instead of starting MileStone again. */
    fun intent(context: Context, card: CardKey): Intent = Intent(context, MainActivity::class.java)
        .setAction(ACTION_OPEN_CARD)
        .putExtra(EXTRA_PROGRAM_ID, card.programId)
        .putExtra(EXTRA_LAST_DIGITS, card.cardId)
        .putExtra(EXTRA_TOKEN, token(context))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    /** The card [intent] asks for, or null when it is not a reminder's own intent or names an unknown program. */
    fun cardOf(context: Context, intent: Intent?, isKnownProgram: (String) -> Boolean): CardKey? = runCatching {
        // Reading any extra unpacks all of them, and an unknown class from another app throws below Android 13.
        if (intent?.action != ACTION_OPEN_CARD) return null
        val sent = intent.getStringExtra(EXTRA_TOKEN) ?: return null
        if (!MessageDigest.isEqual(sent.toByteArray(), token(context).toByteArray())) return null
        val programId = intent.getStringExtra(EXTRA_PROGRAM_ID)?.takeIf(isKnownProgram) ?: return null
        // The extra carries the card's id: its last digits for Amex, a local card id for Chase (ADR-0009).
        val cardId = intent.getStringExtra(EXTRA_LAST_DIGITS)?.takeIf(CardKey::isValidCardId) ?: return null
        CardKey(programId, cardId)
    }.getOrNull()

    @Synchronized
    private fun token(context: Context): String {
        val prefs = context.getSharedPreferences("card_links", Context.MODE_PRIVATE)
        return prefs.getString(TOKEN_KEY, null)
            ?: UUID.randomUUID().toString().also { prefs.edit().putString(TOKEN_KEY, it).commit() }
    }
}
