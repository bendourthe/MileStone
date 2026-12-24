package com.bendourthe.milestone.sync.webview

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.webkit.ProfileStore
import com.bendourthe.milestone.data.db.MileStoneDatabase
import com.bendourthe.milestone.data.RoomAccountRepository
import com.bendourthe.milestone.data.session.ReSignInClaim
import com.bendourthe.milestone.data.session.SessionRecord
import com.bendourthe.milestone.data.session.SessionStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertFalse
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Signing out a program that never had a session profile (DF-44). */
@RunWith(AndroidJUnit4::class)
class SessionProfilesSignOutTest {
    @Test
    fun signingOutAProgramWhoseProfileWasNeverCreatedDoesNothing() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = androidx.room.Room.inMemoryDatabaseBuilder(context, MileStoneDatabase::class.java).build()
        try {
            withContext(Dispatchers.Main) {
                assumeTrue(WebViewConfig.supportsProfiles)
                val name = SessionProfiles.profileName("never_created")
                assertFalse(name in ProfileStore.getInstance().allProfileNames)
                SessionProfiles(WebViewProfileBackend(), NoSessions, RoomAccountRepository(database)).signOut("never_created")
                assertFalse(name in ProfileStore.getInstance().allProfileNames)
            }
        } finally {
            database.close()
        }
    }
}

private object NoSessions : SessionStore {
    override suspend fun get(programId: String): SessionRecord? = null
    override suspend fun all(): Map<String, SessionRecord> = emptyMap()
    override suspend fun markConnected(programId: String, nowEpochMs: Long) = Unit
    override suspend fun markVerified(programId: String, nowEpochMs: Long) = Unit
    override suspend fun clear(programId: String) = Unit
    override suspend fun clearAll() = Unit
    override suspend fun claimReSignIn(programId: String) = ReSignInClaim.NoSession
    override suspend fun recordReSignInOutcome(programId: String, outcome: String) = Unit
}
