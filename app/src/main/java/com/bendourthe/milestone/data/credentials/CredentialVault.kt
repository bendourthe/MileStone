package com.bendourthe.milestone.data.credentials

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import com.bendourthe.milestone.DiagnosticLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import java.security.UnrecoverableKeyException
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** A saved sign-in; [lastName] is empty unless the program asks for it. [toString] never prints the values. */
class Credentials(val username: String, val password: String, val lastName: String = "") {
    override fun toString() = "Credentials(username=<redacted>, password=<redacted>)"
}

/** What asking for a saved sign-in found. */
sealed interface VaultRead {
    class Available(val credentials: Credentials) : VaultRead

    /** Nothing is saved, or automatic sign-in is paused. */
    data object None : VaultRead

    /** Something is saved but the phone could not open it now; the sign-in is not used and not lost by this. */
    data object Unavailable : VaultRead
}

/** Whether a program can sign itself in, without exposing the saved values. */
data class AutoSignInStatus(
    val saved: Boolean,
    val blocked: Boolean,
    val readTexts: Boolean,
    /** Saved, but the phone's key store did not answer when it was last read. */
    val unavailable: Boolean = false,
    /** Nothing usable is left of a saved sign-in, because the phone lost its key; the user has to save it again. */
    val lost: Boolean = false,
)

/** Saved sign-ins, encrypted on this phone only; nothing here is backed up, logged, or sent anywhere. */
interface CredentialVault {
    /** Program id to status, for the UI; holds no secrets. */
    val statuses: StateFlow<Map<String, AutoSignInStatus>>

    /** The saved sign-in; [VaultRead.None] when none is saved or automatic sign-in is blocked. Never throws. */
    suspend fun usable(programId: String): VaultRead
    suspend fun save(programId: String, credentials: Credentials, readTexts: Boolean)
    /** Updates only code-reading consent; unsupported stores or a missing record return false. */
    suspend fun setReadTexts(programId: String, enabled: Boolean): Boolean = false
    suspend fun delete(programId: String)

    /** Stops automatic sign-in after a refused or unfinished attempt, until the user signs in or saves again. */
    suspend fun block(programId: String)
    suspend fun unblock(programId: String)
}

/** Seals bytes so only this app on this phone can open them. */
interface SecretBox {
    /** A missing key is created only with [mayCreateKey]; otherwise it throws [KeyMissingException]. */
    fun seal(plaintext: ByteArray, associatedData: ByteArray, mayCreateKey: Boolean): ByteArray
    fun open(ciphertext: ByteArray, associatedData: ByteArray): ByteArray

    /** Forgets a key that can no longer open anything. */
    fun deleteKey() {}
}

/** The sealed bytes themselves are damaged; no key can open them. */
class CorruptSealException(message: String) : GeneralSecurityException(message)

/** The key the files were sealed with no longer exists on this phone. */
class KeyMissingException : UnrecoverableKeyException("Key missing")

/** What a failed open means for the saved file. */
internal enum class VaultFault {
    /** The file is damaged: delete it. */
    CORRUPT,

    /** The key store did not answer: keep the file and try again later. */
    TRANSIENT,

    /** The key is gone for good: every sealed file is useless. */
    KEY_LOST;

    companion object {
        /** Anything not known to be damage or a lost key counts as transient, because that keeps the saved sign-in. */
        fun of(error: Throwable): VaultFault {
            val chain = generateSequence(error) { it.cause }.take(8).toList()
            return when {
                chain.any { it is KeyPermanentlyInvalidatedException } -> KEY_LOST
                // Android also wraps a passing key store failure in UnrecoverableKeyException, with that failure as the cause.
                chain.any { it is UnrecoverableKeyException } -> if (chain.any(::mayPass)) TRANSIENT else KEY_LOST
                error is CorruptSealException || error is AEADBadTagException -> CORRUPT
                else -> TRANSIENT
            }
        }

        /**
         * Compared by name, because Android's own type is public only from Android 13. Its isTransientFailure is not
         * asked: it is false for a plain key store system error, which does pass, and a wrong "lost" deletes everything.
         */
        private fun mayPass(error: Throwable): Boolean = error is java.security.KeyStoreException || error is ProviderException ||
            error is IOException || error.javaClass.name == "android.security.KeyStoreException"
    }
}

/**
 * [legacyBlocked] was set by any stopped sign-in before ADR-0005 and is ignored, so those programs try once more;
 * [stopped] is set for a refused password, a robot check, a rejected code, or a third unfinished sign-in in a row; the
 * account record keeps which (ADR-0012).
 */
@Serializable
private data class StoredSignIn(
    val username: String,
    val password: String,
    val readTexts: Boolean,
    @SerialName("blocked") val legacyBlocked: Boolean = false,
    val stopped: Boolean = false,
    val lastName: String = "",
)

/**
 * One sealed file per program, so a damaged file loses only that program's sign-in. A pause is also a plain
 * `<id>.stopped` file, so it can be recorded and is respected while the phone's key store does not answer.
 */
class FileCredentialVault(private val directory: File, private val box: SecretBox) : CredentialVault {
    private val mutex = Mutex()
    private val _statuses = MutableStateFlow<Map<String, AutoSignInStatus>>(emptyMap())
    override val statuses: StateFlow<Map<String, AutoSignInStatus>> = _statuses.asStateFlow()

    /** Pauses of this process, which hold even when the marker file could not be written. */
    private val paused = mutableSetOf<String>()

    /** Reads every file once so [statuses] is current; call before showing the UI. Never throws. */
    suspend fun load() = mutex.withLock {
        val names = withContext(Dispatchers.IO) {
            val files = directory.listFiles().orEmpty()
            // A write cut off between writing and renaming leaves a temporary file; it never holds a usable sign-in.
            files.filter { it.name.endsWith("$SUFFIX.tmp") }.forEach { it.delete() }
            files.map { it.name }
        }
        fun ids(suffix: String) = names.filter { it.endsWith(suffix) }.map { it.removeSuffix(suffix) }.filter { ID.matches(it) }
        _statuses.value = ids(LOST).associateWith { LOST_STATUS }
        ids(SUFFIX).forEach { read(it) }
    }

    /** Reads again the files the key store could not open, so a passing failure ends without a restart. */
    suspend fun reloadUnavailable() = mutex.withLock {
        _statuses.value.filterValues { it.unavailable }.keys.forEach { read(it) }
    }

    override suspend fun usable(programId: String): VaultRead = mutex.withLock {
        if (isPaused(programId)) return@withLock VaultRead.None
        when (val found = read(programId)) {
            is Found.Record -> if (found.signIn.stopped) VaultRead.None else
                VaultRead.Available(found.signIn.let { Credentials(it.username, it.password, it.lastName) })
            Found.Nothing -> VaultRead.None
            Found.Unavailable -> VaultRead.Unavailable
        }
    }

    override suspend fun save(programId: String, credentials: Credentials, readTexts: Boolean) = mutex.withLock {
        val stored = StoredSignIn(credentials.username, credentials.password, readTexts, lastName = credentials.lastName)
        try {
            write(programId, stored)
        } catch (e: Exception) {
            if (VaultFault.of(e) != VaultFault.KEY_LOST) throw e
            // The user is saving again, which is what a lost key needs: a new key replaces it.
            loseKey()
            write(programId, stored)
        }
        // The pause ends only once the new sign-in is on the phone.
        withContext(Dispatchers.IO) {
            marker(programId, LOST).delete()
            marker(programId, QUARANTINE).delete()
            marker(programId, STOPPED).delete()
        }
        paused -= programId
        _statuses.value += programId to stored.status(programId)
    }

    override suspend fun setReadTexts(programId: String, enabled: Boolean): Boolean = mutex.withLock {
        val stored = (read(programId) as? Found.Record)?.signIn ?: return@withLock false
        if (stored.readTexts != enabled) {
            val changed = stored.copy(readTexts = enabled)
            try {
                write(programId, changed)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DiagnosticLog.w(TAG, "Text choice for $programId not saved: ${e.javaClass.simpleName}")
                return@withLock false
            }
            _statuses.value += programId to changed.status(programId)
        }
        true
    }

    override suspend fun delete(programId: String) = mutex.withLock {
        withContext(Dispatchers.IO) {
            val sealed = file(programId)
            listOf(LOST, QUARANTINE).forEach { marker(programId, it).delete() }
            if (sealed.delete() || !sealed.exists()) marker(programId, STOPPED).delete()
            // A sign-in that could not be removed must not come back into use after a restart.
            else {
                DiagnosticLog.w(TAG, "Saved sign-in for $programId not deleted; it stays paused")
                // Emptied where possible, so lifting the pause later cannot bring the password back.
                try {
                    sealed.writeBytes(ByteArray(0))
                } catch (e: IOException) {
                    DiagnosticLog.w(TAG, "Saved sign-in for $programId not emptied")
                }
                try {
                    marker(programId, STOPPED).createNewFile()
                } catch (e: IOException) {
                    DiagnosticLog.w(TAG, "Pause for $programId not written")
                }
            }
        }
        paused -= programId
        _statuses.value -= programId
    }

    /** Needs no key store, so a refused password pauses sign-in even while the key store is failing. */
    override suspend fun block(programId: String) = mutex.withLock {
        val saved = withContext(Dispatchers.IO) { file(programId).exists() }
        if (!saved) return@withLock
        paused += programId
        _statuses.value += programId to (_statuses.value[programId]?.copy(blocked = true)
            ?: AutoSignInStatus(saved = true, blocked = true, readTexts = false, unavailable = true))
        withContext(Dispatchers.IO) {
            try {
                marker(programId, STOPPED).createNewFile()
            } catch (e: IOException) {
                DiagnosticLog.w(TAG, "Pause for $programId not written; it holds until MileStone restarts")
            }
        }
        Unit
    }

    override suspend fun unblock(programId: String) = mutex.withLock {
        withContext(Dispatchers.IO) { marker(programId, STOPPED).delete() }
        paused -= programId
        _statuses.value[programId]?.takeIf { it.unavailable }?.let { _statuses.value += programId to it.copy(blocked = false) }
        val stored = (read(programId) as? Found.Record)?.signIn ?: return@withLock
        // Pauses recorded before v0.11.0 are inside the sealed file.
        if (stored.stopped || stored.legacyBlocked) {
            val lifted = stored.copy(legacyBlocked = false, stopped = false)
            try {
                write(programId, lifted)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DiagnosticLog.w(TAG, "Pause for $programId not lifted: ${e.javaClass.simpleName}")
                return@withLock
            }
            _statuses.value += programId to lifted.status(programId)
        }
    }

    /** Ends the request to save a lost sign-in again, once the user signed in by hand instead. */
    suspend fun dismissLost(programId: String) = mutex.withLock {
        withContext(Dispatchers.IO) { marker(programId, LOST).delete() }
        if (_statuses.value[programId]?.lost == true) _statuses.value -= programId
    }

    private sealed interface Found {
        class Record(val signIn: StoredSignIn) : Found
        data object Nothing : Found
        data object Unavailable : Found
    }

    private suspend fun isPaused(programId: String) = programId in paused ||
        withContext(Dispatchers.IO) { marker(programId, STOPPED).exists() }

    /** Opens one file, keeps its status current and never throws; what a failure does to the file depends on its kind. */
    private suspend fun read(programId: String): Found = withContext(Dispatchers.IO) {
        val file = file(programId)
        if (!file.exists()) return@withContext Found.Nothing
        try {
            val opened = box.open(file.readBytes(), aad(programId)).decodeToString()
            val stored = try {
                Json.decodeFromString(StoredSignIn.serializer(), opened)
            } catch (_: SerializationException) {
                // The key worked, so the content is intact but not understood: it is set aside, never deleted.
                val aside = file.renameTo(marker(programId, QUARANTINE).also { it.delete() })
                DiagnosticLog.w(TAG, "Saved sign-in for $programId not understood; ${if (aside) "set aside" else "kept"}")
                if (aside) markLost(programId) else _statuses.value += programId to unavailable(programId)
                return@withContext Found.Unavailable
            }
            _statuses.value += programId to stored.status(programId)
            Found.Record(stored)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            when (VaultFault.of(e)) {
                VaultFault.CORRUPT -> {
                    DiagnosticLog.w(TAG, "Saved sign-in for $programId damaged; deleting it")
                    file.delete()
                    _statuses.value -= programId
                    Found.Nothing
                }
                VaultFault.TRANSIENT -> {
                    DiagnosticLog.w(TAG, "Saved sign-in for $programId unavailable: ${e.javaClass.simpleName}")
                    _statuses.value += programId to unavailable(programId)
                    Found.Unavailable
                }
                VaultFault.KEY_LOST -> {
                    loseKey()
                    Found.Unavailable
                }
            }
        }
    }

    private fun unavailable(programId: String) = AutoSignInStatus(saved = true,
        blocked = programId in paused || marker(programId, STOPPED).exists(),
        readTexts = _statuses.value[programId]?.readTexts == true, unavailable = true)

    /** Every file was sealed with the lost key: removes them and asks the user to save each sign-in again. */
    private suspend fun loseKey() = withContext(Dispatchers.IO) {
        DiagnosticLog.w(TAG, "The key for saved sign-ins is gone; they have to be saved again")
        sealedIds().forEach { id -> file(id).delete(); markLost(id) }
        try {
            box.deleteKey()
        } catch (e: Exception) {
            DiagnosticLog.w(TAG, "Lost key not removed: ${e.javaClass.simpleName}")
        }
    }

    private fun markLost(programId: String) {
        try {
            marker(programId, LOST).createNewFile()
        } catch (_: IOException) {
            // The request then lasts until MileStone restarts.
        }
        _statuses.value += programId to LOST_STATUS
    }

    private fun sealedIds() = directory.listFiles().orEmpty().map { it.name }.filter { it.endsWith(SUFFIX) }
        .map { it.removeSuffix(SUFFIX) }.filter { ID.matches(it) }

    private suspend fun write(programId: String, stored: StoredSignIn) = withContext(Dispatchers.IO) {
        directory.mkdirs()
        // A new key while files sealed with the old one exist would make them unreadable for good.
        val sealed = box.seal(Json.encodeToString(StoredSignIn.serializer(), stored).encodeToByteArray(), aad(programId),
            mayCreateKey = sealedIds().isEmpty())
        val temp = File(directory, "$programId$SUFFIX.tmp")
        temp.writeBytes(sealed)
        if (!temp.renameTo(file(programId))) {
            file(programId).delete()
            check(temp.renameTo(file(programId))) { "Saved sign-in for $programId not written" }
        }
    }

    private fun marker(programId: String, suffix: String): File {
        require(ID.matches(programId)) { "Unexpected program id" }
        return File(directory, "$programId$suffix")
    }

    private fun file(programId: String): File {
        require(ID.matches(programId)) { "Unexpected program id" }
        return File(directory, "$programId$SUFFIX")
    }

    private fun StoredSignIn.status(programId: String) = AutoSignInStatus(saved = true,
        blocked = stopped || programId in paused || marker(programId, STOPPED).exists(), readTexts = readTexts)

    companion object {
        const val DIRECTORY = "signins"
        private const val TAG = "MileStoneSession"
        private const val SUFFIX = ".sealed"
        private const val STOPPED = ".stopped"
        private const val LOST = ".lost"
        private const val QUARANTINE = ".sealed.unreadable"
        private val LOST_STATUS = AutoSignInStatus(saved = false, blocked = false, readTexts = false, lost = true)
        private val ID = Regex("^[a-z0-9_]+$")

        /** Binds each file to its program, so one program's file cannot be swapped in for another's. */
        private fun aad(programId: String) = "milestone-signin-v1:$programId".encodeToByteArray()
    }
}

/**
 * AES-256-GCM with a key that never leaves the Android Keystore, in the StrongBox security chip when the phone has
 * one. The key cannot be exported, so a copy of the app's files is useless off this phone.
 */
class KeystoreSecretBox(private val alias: String = ALIAS) : SecretBox {
    override fun seal(plaintext: ByteArray, associatedData: ByteArray, mayCreateKey: Boolean): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key(mayCreateKey))
        cipher.updateAAD(associatedData)
        val iv = cipher.iv
        return byteArrayOf(iv.size.toByte()) + iv + cipher.doFinal(plaintext)
    }

    override fun open(ciphertext: ByteArray, associatedData: ByteArray): ByteArray {
        if (ciphertext.isEmpty()) throw CorruptSealException("Empty")
        val ivLength = ciphertext[0].toInt()
        if (ivLength !in 12..16 || ciphertext.size <= 1 + ivLength) throw CorruptSealException("Malformed")
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(mayCreate = false), GCMParameterSpec(TAG_BITS, ciphertext, 1, ivLength))
        cipher.updateAAD(associatedData)
        return cipher.doFinal(ciphertext, 1 + ivLength, ciphertext.size - 1 - ivLength)
    }

    @Synchronized
    private fun key(mayCreate: Boolean): SecretKey {
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        if (!mayCreate) throw KeyMissingException()
        return try {
            generate(strongBox = true)
        } catch (_: StrongBoxUnavailableException) {
            generate(strongBox = false)
        }
    }

    @Synchronized
    override fun deleteKey() {
        KeyStore.getInstance(KEYSTORE).apply { load(null) }.deleteEntry(alias)
    }

    private fun generate(strongBox: Boolean): SecretKey {
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .setIsStrongBoxBacked(strongBox)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).apply { init(spec) }.generateKey()
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "milestone_signin_key"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val TAG_BITS = 128
    }
}
