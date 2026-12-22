package com.bendourthe.milestone.sync.mfa

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import com.bendourthe.milestone.MileStoneApplication
import kotlinx.coroutines.launch

/**
 * Passes incoming texts to the in-memory code inbox and, only while a MileStone refresh is signing in to a program,
 * announces that program's code text as MileStone's; texts are never stored, logged, or sent anywhere.
 */
class SmsCodeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val body = Telephony.Sms.Intents.getMessagesFromIntent(intent)?.joinToString("") { it.messageBody.orEmpty() } ?: return
        val container = (context.applicationContext as MileStoneApplication).container
        container.codeInbox.offer(body)
        val pending = goAsync()
        container.scope.launch {
            try { container.reportCodeText(body) } finally { pending.finish() }
        }
    }
}
