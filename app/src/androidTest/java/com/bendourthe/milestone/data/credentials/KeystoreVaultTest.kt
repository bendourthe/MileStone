package com.bendourthe.milestone.data.credentials

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** The real Android Keystore's errors, with a key and folder of the test's own: never the app's saved sign-ins. */
@RunWith(AndroidJUnit4::class)
class KeystoreVaultTest {
    private val box = KeystoreSecretBox("milestone_vault_test")
    private val folder = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "vault-test").apply { deleteRecursively() }

    private fun vault() = FileCredentialVault(folder, box).also { runBlocking { it.load() } }
    private fun save(vault: FileCredentialVault, id: String) = runBlocking { vault.save(id, Credentials("synthetic-user", "synthetic-pass"), false) }
    private fun read(vault: FileCredentialVault, id: String) = runBlocking { vault.usable(id) }

    @After
    fun tearDown() {
        box.deleteKey()
        folder.deleteRecursively()
    }

    @Test
    fun aSavedSignInOpensAgainAndADamagedOneIsDroppedAlone() {
        vault().let { save(it, "amex"); save(it, "chase") }
        File(folder, "chase.sealed").run { writeBytes(readBytes().also { it[it.size - 1] = (it.last() + 1).toByte() }) }
        val reopened = vault()
        assertTrue(read(reopened, "amex") is VaultRead.Available)
        assertEquals(VaultRead.None, read(reopened, "chase"))
        assertFalse(File(folder, "chase.sealed").exists())
        assertTrue(File(folder, "amex.sealed").exists())
    }

    @Test
    fun aDeletedKeyAsksForEverySignInAgainAndANewSaveWorks() {
        vault().let { save(it, "amex"); save(it, "chase") }
        box.deleteKey()
        val reopened = vault()
        assertTrue(reopened.statuses.value.getValue("amex").lost && reopened.statuses.value.getValue("chase").lost)
        save(reopened, "amex")
        assertTrue(read(vault(), "amex") is VaultRead.Available)
        assertTrue(vault().statuses.value.getValue("chase").lost)
    }
}
