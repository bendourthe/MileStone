package com.bendourthe.milestone.data.session

import android.content.Context
import com.bendourthe.milestone.DiagnosticLog
import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.core.okio.OkioSerializer
import androidx.datastore.core.okio.OkioStorage
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okio.BufferedSink
import okio.BufferedSource
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException

/**
 * One program's session. [reSignInForConnectedAt] is the [connectedAtEpochMs] of the session whose end a background
 * sign-in already tried, and [reSignInOutcome] what that attempt ended with; null outcome with a matching generation
 * means the attempt never finished (ADR-0012). A new session is a new record, which ends the generation.
 */
@Serializable
data class SessionRecord(
    val connectedAtEpochMs: Long,
    val lastVerifiedEpochMs: Long,
    val reSignInForConnectedAt: Long? = null,
    val reSignInOutcome: String? = null,
) {
    val reSignInTried: Boolean get() = reSignInForConnectedAt == connectedAtEpochMs
}

/** The answer to a claim for one background sign-in per session end. */
sealed interface ReSignInClaim {
    /** This call recorded the attempt; no other run can claim this session end. */
    data object Claimed : ReSignInClaim

    /** The session end was already tried; [outcome] is null when that attempt never finished. */
    data class AlreadyTried(val outcome: String?) : ReSignInClaim

    /** No session is recorded for the program, so there is no session end to heal. */
    data object NoSession : ReSignInClaim
}

@Serializable
data class SessionRecords(val records: Map<String, SessionRecord> = emptyMap())

/** Encrypts the serialized records with [aead]; any decryption or parse failure is reported as corruption. */
class AeadJsonSerializer(private val aead: Aead, private val associatedData: ByteArray) : OkioSerializer<SessionRecords> {
    override val defaultValue = SessionRecords()

    override suspend fun readFrom(source: BufferedSource): SessionRecords {
        val ciphertext = source.readByteArray()
        if (ciphertext.isEmpty()) return defaultValue
        return try {
            Json.decodeFromString(SessionRecords.serializer(), aead.decrypt(ciphertext, associatedData).decodeToString())
        } catch (e: GeneralSecurityException) {
            throw CorruptionException("Session records could not be decrypted", e)
        } catch (e: SerializationException) {
            throw CorruptionException("Session records could not be parsed", e)
        }
    }

    override suspend fun writeTo(t: SessionRecords, sink: BufferedSink) {
        sink.write(aead.encrypt(Json.encodeToString(SessionRecords.serializer(), t).encodeToByteArray(), associatedData))
    }
}

/** Connection metadata per program. Never holds passwords, one-time codes, cookies, or page HTML. */
interface SessionStore {
    suspend fun get(programId: String): SessionRecord?
    suspend fun all(): Map<String, SessionRecord>
    suspend fun markConnected(programId: String, nowEpochMs: Long)
    suspend fun markVerified(programId: String, nowEpochMs: Long)
    suspend fun clear(programId: String)
    suspend fun clearAll()

    /** Records, in one update, that a background sign-in tries the current session's end, unless one already did. */
    suspend fun claimReSignIn(programId: String): ReSignInClaim

    /** Stores how the claimed attempt for the current session end ended; ignored once a new session exists. */
    suspend fun recordReSignInOutcome(programId: String, outcome: String)
}

class TinkSessionStore(
    file: File,
    aead: Aead,
    scope: CoroutineScope,
    private val onReset: suspend () -> Unit,
) : SessionStore {
    private val store: DataStore<SessionRecords> = DataStoreFactory.create(
        storage = OkioStorage(FileSystem.SYSTEM, AeadJsonSerializer(aead, ASSOCIATED_DATA)) { file.absoluteFile.toOkioPath() },
        corruptionHandler = ReplaceFileCorruptionHandler {
            DiagnosticLog.w(TAG, "Session store unreadable; resetting and asking for reconnect")
            scope.launch { onReset() }
            SessionRecords()
        },
        scope = scope,
    )

    override suspend fun get(programId: String): SessionRecord? = store.data.first().records[programId]

    override suspend fun all(): Map<String, SessionRecord> = store.data.first().records

    override suspend fun markConnected(programId: String, nowEpochMs: Long) {
        store.updateData { it.copy(records = it.records + (programId to SessionRecord(nowEpochMs, nowEpochMs))) }
    }

    override suspend fun markVerified(programId: String, nowEpochMs: Long) {
        store.updateData { current ->
            val record = current.records[programId] ?: return@updateData current
            current.copy(records = current.records + (programId to record.copy(lastVerifiedEpochMs = nowEpochMs)))
        }
    }

    override suspend fun clear(programId: String) {
        store.updateData { it.copy(records = it.records - programId) }
    }

    override suspend fun clearAll() {
        store.updateData { SessionRecords() }
    }

    override suspend fun claimReSignIn(programId: String): ReSignInClaim {
        var claim: ReSignInClaim = ReSignInClaim.NoSession
        store.updateData { current ->
            val record = current.records[programId] ?: return@updateData current.also { claim = ReSignInClaim.NoSession }
            if (record.reSignInTried) return@updateData current.also { claim = ReSignInClaim.AlreadyTried(record.reSignInOutcome) }
            claim = ReSignInClaim.Claimed
            current.copy(records = current.records + (programId to record.copy(reSignInForConnectedAt = record.connectedAtEpochMs, reSignInOutcome = null)))
        }
        return claim
    }

    override suspend fun recordReSignInOutcome(programId: String, outcome: String) {
        store.updateData { current ->
            val record = current.records[programId]?.takeIf { it.reSignInTried } ?: return@updateData current
            current.copy(records = current.records + (programId to record.copy(reSignInOutcome = outcome)))
        }
    }

    companion object {
        const val FILE_NAME = "session_records.pb"
        private const val TAG = "MileStoneSession"
        private val ASSOCIATED_DATA = FILE_NAME.encodeToByteArray()
        private const val MASTER_KEY_URI = "android-keystore://milestone_session_master"
        private const val KEYSET_NAME = "milestone_session_keyset"
        private const val KEYSET_PREFS = "milestone_session_keyset_prefs"

        /** Builds the Keystore-backed AEAD; an invalidated Keystore key deletes the keyset and the store, then rebuilds. */
        fun keystoreAead(context: Context, storeFile: File, onKeyLost: () -> Unit): Aead {
            AeadConfig.register()
            fun build() = AndroidKeysetManager.Builder()
                .withSharedPref(context, KEYSET_NAME, KEYSET_PREFS)
                .withKeyTemplate(KeyTemplates.get("AES256_GCM"))
                .withMasterKeyUri(MASTER_KEY_URI)
                .build()
                .keysetHandle
                .getPrimitive(RegistryConfiguration.get(), Aead::class.java)
            return try {
                build()
            } catch (e: Exception) {
                if (e !is GeneralSecurityException && e !is IOException) throw e
                DiagnosticLog.w(TAG, "Session key unavailable; resetting session store")
                context.deleteSharedPreferences(KEYSET_PREFS)
                storeFile.delete()
                onKeyLost()
                build()
            }
        }
    }
}
