package com.bendourthe.milestone.data.credentials

import android.security.keystore.KeyPermanentlyInvalidatedException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStoreException
import java.security.ProviderException
import java.security.UnrecoverableKeyException
import javax.crypto.AEADBadTagException
import javax.crypto.IllegalBlockSizeException

@RunWith(RobolectricTestRunner::class)
class FileCredentialVaultTest {
    @get:Rule
    val folder = TemporaryFolder()

    /** Stands in for the Keystore: reversible, and refuses data sealed for a different program. */
    private class FakeBox(var fault: Exception? = null) : SecretBox {
        var keyDeletions = 0
        var sealFault: Exception? = null

        override fun deleteKey() {
            keyDeletions++
            fault = null
        }

        override fun seal(plaintext: ByteArray, associatedData: ByteArray, mayCreateKey: Boolean) =
            (sealFault ?: fault)?.let { throw it } ?: associatedData.size.toByte().let { byteArrayOf(it) } + associatedData + plaintext.map { (it.toInt() xor 0x5A).toByte() }

        override fun open(ciphertext: ByteArray, associatedData: ByteArray): ByteArray {
            fault?.let { throw it }
            val size = ciphertext[0].toInt()
            if (!ciphertext.copyOfRange(1, 1 + size).contentEquals(associatedData)) throw AEADBadTagException("Wrong program")
            return ciphertext.copyOfRange(1 + size, ciphertext.size).map { (it.toInt() xor 0x5A).toByte() }.toByteArray()
        }
    }

    private fun vault(box: SecretBox = FakeBox()) = FileCredentialVault(folder.root, box)

    private suspend fun FileCredentialVault.opened(programId: String) = (usable(programId) as VaultRead.Available).credentials

    private fun file(name: String) = folder.root.resolve(name)

    @Test
    fun savedSignInSurvivesARestartWithoutPlaintextOnDisk() = runTest {
        vault().save("chase", Credentials("owner@example.com", "hunter2-secret"), readTexts = true)
        val bytes = folder.root.listFiles()!!.single().readBytes().decodeToString()
        assertFalse(bytes.contains("hunter2-secret"))

        val reopened = vault().apply { load() }
        assertEquals(AutoSignInStatus(saved = true, blocked = false, readTexts = true), reopened.statuses.value["chase"])
        assertEquals("hunter2-secret", reopened.opened("chase").password)
    }

    @Test
    fun aWriteCutOffBeforeItsRenameNeitherCrashesTheLoadNorHidesTheOtherSignIns() = runTest {
        vault().save("chase", Credentials("owner", "pw"), readTexts = false)
        // What a process killed between writing and renaming leaves behind.
        java.io.File(folder.root, "amex.sealed.tmp").writeBytes(byteArrayOf(1, 2, 3))
        val reopened = vault().apply { load() }
        assertEquals(setOf("chase"), reopened.statuses.value.keys)
        assertFalse(java.io.File(folder.root, "amex.sealed.tmp").exists())
    }

    @Test
    fun aSavedLastNameIsSealedAndReturnedWithTheSignIn() = runTest {
        vault().save("hyatt", Credentials("owner", "pw", "Lastname-secret"), readTexts = false)
        assertFalse(folder.root.listFiles()!!.single().readBytes().decodeToString().contains("Lastname-secret"))
        assertEquals("Lastname-secret", vault().apply { load() }.opened("hyatt").lastName)
    }

    @Test
    fun blockedSignInIsNotUsableUntilUnblocked() = runTest {
        val vault = vault()
        vault.save("amex", Credentials("owner", "pw"), readTexts = false)
        vault.block("amex")
        assertEquals(VaultRead.None, vault.usable("amex"))
        assertTrue(vault.statuses.value["amex"]!!.blocked)
        vault.unblock("amex")
        assertEquals("pw", vault.opened("amex").password)
    }

    @Test
    fun aBlockFromBeforeStopReasonsIsIgnoredButANewBlockIsKept() = runTest {
        val legacy = """{"username":"owner","password":"pw","readTexts":false,"blocked":true}""".encodeToByteArray()
        java.io.File(folder.root, "chase.sealed").writeBytes(FakeBox().seal(legacy, "milestone-signin-v1:chase".encodeToByteArray(), mayCreateKey = true))
        val vault = vault().apply { load() }
        assertFalse(vault.statuses.value["chase"]!!.blocked)
        assertEquals("pw", vault.opened("chase").password)

        vault.block("chase")
        assertEquals(VaultRead.None, vault().apply { load() }.usable("chase"))
    }

    @Test
    fun savingAgainClearsTheBlock() = runTest {
        val vault = vault()
        vault.save("amex", Credentials("owner", "pw"), readTexts = false)
        vault.block("amex")
        vault.save("amex", Credentials("owner", "new"), readTexts = false)
        assertEquals("new", vault.opened("amex").password)
    }

    @Test
    fun fileSwappedFromAnotherProgramIsRejectedAndDeleted() = runTest {
        val vault = vault()
        vault.save("amex", Credentials("owner", "pw"), readTexts = false)
        val amex = folder.root.listFiles()!!.single()
        amex.copyTo(folder.root.resolve("chase.sealed"))
        assertEquals(VaultRead.None, vault.usable("chase"))
        assertFalse(folder.root.resolve("chase.sealed").exists())
        assertEquals("pw", vault.opened("amex").password)
    }

    @Test
    fun deleteRemovesTheFileAndStatus() = runTest {
        val vault = vault()
        vault.save("chase", Credentials("owner", "pw"), readTexts = false)
        vault.delete("chase")
        assertEquals(VaultRead.None, vault.usable("chase"))
        assertNull(vault.statuses.value["chase"])
        assertEquals(0, folder.root.listFiles()!!.size)
    }

    @Test
    fun changingTextConsentPreservesSavedCredentialsAndTheStopAcrossRestart() = runTest {
        val original = vault()
        original.save("alaska", Credentials("synthetic-member", "synthetic-password", "Synthetic"), readTexts = false)
        original.block("alaska")
        assertTrue(original.setReadTexts("alaska", true))
        val reopened = vault().apply { load() }
        assertEquals(AutoSignInStatus(saved = true, blocked = true, readTexts = true), reopened.statuses.value["alaska"])
        assertEquals(VaultRead.None, reopened.usable("alaska"))
        reopened.unblock("alaska")
        val saved = reopened.opened("alaska")
        assertEquals("synthetic-member", saved.username)
        assertEquals("synthetic-password", saved.password)
        assertEquals("Synthetic", saved.lastName)
        assertTrue(reopened.setReadTexts("alaska", false))
        assertFalse(vault().apply { load() }.statuses.value["alaska"]!!.readTexts)
    }

    @Test
    fun changingTextConsentDoesNotCreateAMissingSignIn() = runTest {
        val original = vault()
        assertFalse(original.setReadTexts("alaska", true))
        assertTrue(original.statuses.value.isEmpty())
        assertEquals(0, folder.root.listFiles().orEmpty().size)
    }

    @Test
    fun credentialsNeverPrintTheirValues() {
        assertEquals("Credentials(username=<redacted>, password=<redacted>)", Credentials("owner", "pw").toString())
    }

    private fun androidKeyStoreError(code: Int) = Class.forName("android.security.KeyStoreException")
        .getDeclaredConstructor(Int::class.javaPrimitiveType, String::class.java).apply { isAccessible = true }
        .newInstance(code, "System error") as Exception

    @Test
    fun aSignInThatCannotBeRemovedStaysPausedAfterARestart() = runTest {
        // A folder with a file in it cannot be deleted by File.delete().
        file("chase.sealed").mkdirs()
        file("chase.sealed").resolve("kept").writeText("x")
        val vault = vault()
        vault.delete("chase")
        assertNull(vault.statuses.value["chase"])
        assertTrue(file("chase.stopped").exists())
        assertEquals(VaultRead.None, vault().usable("chase"))
    }

    @Test
    fun aTextChoiceThatCannotBeSavedIsReportedInsteadOfThrown() = runTest {
        val box = FakeBox()
        val vault = vault(box)
        vault.save("chase", Credentials("owner", "pw"), readTexts = false)
        box.sealFault = ProviderException("busy")
        assertFalse(vault.setReadTexts("chase", true))
        assertFalse(vault.statuses.value.getValue("chase").readTexts)
    }

    private val transient = listOf(
        KeyStoreException("busy"),
        ProviderException("busy"),
        IllegalBlockSizeException("busy").apply { initCause(KeyStoreException("busy")) },
        IOException("disk"),
        GeneralSecurityException("not known"),
        IllegalStateException("not known"),
        // How Android reports a key store that did not answer.
        UnrecoverableKeyException("Failed to obtain information about key").apply { initCause(KeyStoreException("busy")) },
        // The real cause is Android's own type of the same name; a system error (code 4) is not marked transient there.
        UnrecoverableKeyException("Failed to obtain information about key").apply { initCause(androidKeyStoreError(4)) },
    )
    private val keyLost = listOf(UnrecoverableKeyException("gone"), KeyMissingException(), KeyPermanentlyInvalidatedException())
    private val corrupt = listOf(AEADBadTagException("damaged"), CorruptSealException("Empty"))

    @Test
    fun aPassingKeyStoreErrorKeepsTheSavedSignInAndEndsWithoutARestart() = runTest {
        for (error in transient) {
            vault().save("chase", Credentials("owner", "pw"), readTexts = true)
            val box = FakeBox(error)
            val vault = vault(box).apply { load() }
            assertEquals(error.toString(), VaultRead.Unavailable, vault.usable("chase"))
            val status = vault.statuses.value.getValue("chase")
            assertTrue(status.saved && status.unavailable && !status.blocked)
            assertTrue(file("chase.sealed").exists())
            box.fault = null
            vault.reloadUnavailable()
            assertEquals(AutoSignInStatus(saved = true, blocked = false, readTexts = true), vault.statuses.value["chase"])
            assertEquals("pw", vault.opened("chase").password)
        }
    }

    @Test
    fun damagedDataIsDeletedForThatProgramOnly() = runTest {
        for (error in corrupt) {
            vault().save("chase", Credentials("owner", "pw"), readTexts = false)
            assertEquals(VaultRead.None, vault(FakeBox(error)).usable("chase"))
            assertFalse(file("chase.sealed").exists())
        }
    }

    @Test
    fun aLostKeyRemovesEverySealedFileAndAsksToSaveAgainAcrossRestarts() = runTest {
        for (error in keyLost) {
            vault().save("chase", Credentials("owner", "pw"), readTexts = false)
            vault().save("amex", Credentials("owner", "pw"), readTexts = false)
            val box = FakeBox(error)
            assertEquals(VaultRead.Unavailable, vault(box).usable("chase"))
            assertEquals(1, box.keyDeletions)
            assertFalse(file("chase.sealed").exists() || file("amex.sealed").exists())
            val reopened = vault().apply { load() }
            assertEquals(setOf("chase", "amex"), reopened.statuses.value.filterValues { it.lost && !it.saved }.keys)
            reopened.save("chase", Credentials("owner", "new"), readTexts = false)
            reopened.dismissLost("amex")
            assertEquals(setOf("chase"), vault().apply { load() }.statuses.value.keys)
            reopened.delete("chase")
        }
    }

    @Test
    fun contentThatOpensButIsNotUnderstoodIsSetAsideAndNeverDeleted() = runTest {
        val sealed = FakeBox().seal("{\"other\":1}".encodeToByteArray(), "milestone-signin-v1:chase".encodeToByteArray(), mayCreateKey = true)
        file("chase.sealed").writeBytes(sealed)
        val vault = vault().apply { load() }
        assertTrue(vault.statuses.value.getValue("chase").lost)
        assertTrue(file("chase.sealed.unreadable").readBytes().contentEquals(sealed))
        // Signing out forgets the saved sign-in, the set-aside copy included.
        vault.delete("chase")
        assertEquals(0, folder.root.listFiles()!!.size)
    }

    @Test
    fun aPauseSetWhileTheKeyStoreFailsStillBlocksThePasswordAfterItRecovers() = runTest {
        vault().save("chase", Credentials("owner", "pw"), readTexts = false)
        val box = FakeBox(ProviderException("busy"))
        val vault = vault(box).apply { load() }
        vault.block("chase")
        assertTrue(vault.statuses.value.getValue("chase").blocked)
        box.fault = null
        vault.reloadUnavailable()
        assertEquals(VaultRead.None, vault.usable("chase"))
        val reopened = vault().apply { load() }
        assertTrue(reopened.statuses.value.getValue("chase").blocked)
        assertEquals(VaultRead.None, reopened.usable("chase"))
        reopened.unblock("chase")
        assertEquals("pw", reopened.opened("chase").password)
    }

    @Test
    fun startUpNeverThrowsWhateverTheVaultErrorIs() = runTest {
        for (error in transient + keyLost + corrupt) {
            vault().save("chase", Credentials("owner", "pw"), readTexts = false)
            vault(FakeBox(error)).load()
        }
    }

    @Test
    fun savingAgainWithALostKeyReplacesTheKeyInsteadOfFailing() = runTest {
        vault().save("amex", Credentials("owner", "pw"), readTexts = false)
        val box = FakeBox(KeyMissingException())
        val vault = vault(box)
        vault.save("chase", Credentials("owner", "new"), readTexts = false)
        assertEquals("new", vault.opened("chase").password)
        assertEquals(1, box.keyDeletions)
        assertTrue(vault.statuses.value.getValue("amex").lost)
    }
}
