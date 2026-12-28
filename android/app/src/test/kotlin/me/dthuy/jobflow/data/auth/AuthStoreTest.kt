package me.dthuy.jobflow.data.auth

import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import me.dthuy.jobflow.testing.GUEST_ID
import me.dthuy.jobflow.testing.MEMBER_ID
import me.dthuy.jobflow.testing.storedSession
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Real DataStore on a real file, because what matters here is what survives on disk and what a broken file does. */
class AuthStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val scopes = mutableListOf<CoroutineScope>()

    @After
    fun tearDown() = scopes.forEach { it.cancel() }

    private fun file() = File(folder.root, "auth.preferences_pb")

    // DataStore frees a file only once its scope has finished, not when it is asked to cancel: reopening sooner throws.
    private suspend fun closeStores() {
        scopes.forEach { it.coroutineContext.job.cancelAndJoin() }
        scopes.clear()
    }

    private fun store(file: File = file()): DataStore<Preferences> {
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob()).also { scopes += it }
        return PreferenceDataStoreFactory.create(
            corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
            scope = scope,
            produceFile = { file },
        )
    }

    @Test
    fun `a session is on disk once saved, so a new process sees it`() = runTest {
        DataStoreSessionStore(store()).save(member)
        closeStores()

        assertEquals(member, DataStoreSessionStore(store()).read())
    }

    @Test
    fun `a new access token lands only while its session is still the stored one`() = runTest {
        val sessions = DataStoreSessionStore(store())
        sessions.save(member)

        sessions.updateAccessToken(member.refreshToken, "fresh", 42)
        assertEquals(member.copy(accessToken = "fresh", expiresAt = 42), sessions.read())

        sessions.updateAccessToken("refresh_of_an_ended_session", "stale", 1)
        assertEquals("fresh", sessions.read()?.accessToken)
    }

    @Test
    fun `the guest a session was merged from is kept with it, and replaced with it`() = runTest {
        DataStoreSessionStore(store()).save(member.copy(mergedFrom = GUEST_ID))
        closeStores()
        val sessions = DataStoreSessionStore(store())

        assertEquals(GUEST_ID, sessions.read()?.mergedFrom)

        sessions.save(member)

        assertNull(sessions.read()?.mergedFrom)
    }

    @Test
    fun `a guest no sign-in named leaves nothing behind when cleared`() = runTest {
        val store = store()
        val sessions = DataStoreSessionStore(store)
        val guest = storedSession(GUEST_ID, isGuest = true)
        sessions.save(guest)

        sessions.clear(onlyIf = guest.refreshToken)

        assertNull(sessions.endedGuest())
        assertEquals(emptyPreferences(), store.data.first())
    }

    @Test
    fun `naming a guest is forgotten with their session, and a member is never named`() = runTest {
        val store = store()
        val sessions = DataStoreSessionStore(store)
        sessions.save(storedSession(GUEST_ID, isGuest = true))
        sessions.markGuestNamed()
        sessions.save(member)
        sessions.markGuestNamed()

        sessions.clear()

        assertEquals(emptyPreferences(), store.data.first())
    }

    @Test
    fun `a guest a sign-in named is remembered once cleared, until a session is saved`() = runTest {
        val guest = storedSession(GUEST_ID, isGuest = true)
        DataStoreSessionStore(store()).run {
            save(guest)
            markGuestNamed()
            clear(onlyIf = guest.refreshToken)
        }
        closeStores()
        val sessions = DataStoreSessionStore(store())

        assertNull(sessions.read())
        assertEquals(GuestProof(GUEST_ID, guest.refreshToken), sessions.endedGuest())
        assertFalse(sessions.endedGuest().toString().contains(guest.refreshToken))

        sessions.save(member)

        assertNull(sessions.endedGuest())
    }

    @Test
    fun `clearing removes every part of the session`() = runTest {
        val store = store()
        val sessions = DataStoreSessionStore(store)
        sessions.save(member.copy(mergedFrom = GUEST_ID))

        sessions.clear()

        assertNull(sessions.read())
        assertEquals(emptyPreferences(), store.data.first())
    }

    @Test
    fun `clearing for an ended session leaves a newer one`() = runTest {
        val sessions = DataStoreSessionStore(store())
        sessions.save(member)

        sessions.clear(onlyIf = "refresh_of_an_ended_session")

        assertEquals(member, sessions.read())
    }

    @Test
    fun `the guest mark remembers across processes`() = runTest {
        val sessions = DataStoreSessionStore(store())
        assertFalse(sessions.isGuestUsed())
        sessions.markGuestUsed()
        closeStores()

        assertTrue(DataStoreSessionStore(store()).isGuestUsed())
    }

    @Test
    fun `clearing the session keeps the guest mark`() = runTest {
        val sessions = DataStoreSessionStore(store())
        sessions.save(storedSession())
        sessions.markGuestUsed()

        sessions.clear()

        assertTrue(sessions.isGuestUsed())
    }

    @Test
    fun `a corrupt file starts empty, which only signs this device out`() = runTest {
        file().writeText("not a preferences file")

        assertNull(DataStoreSessionStore(store()).read())
    }

    @Test
    fun `a file that cannot be used reads as nothing, and saving says it failed`() = runTest {
        val blocked = File(folder.newFile("not_a_folder"), "auth.preferences_pb")
        val sessions = DataStoreSessionStore(store(blocked))

        assertNull(sessions.read())
        assertThrows(IOException::class.java) { runBlocking { sessions.save(member) } }
        // These run while a request waits or a session ends, where a throw would fail the wrong thing.
        sessions.updateAccessToken(member.refreshToken, "fresh", 1)
        sessions.clear()
    }

    @Test
    fun `an unreadable file reads as nothing, but a sign-in's read says it failed`() = runTest {
        DataStoreSessionStore(store()).save(member)
        closeStores()
        file().setReadable(false)

        val sessions = DataStoreSessionStore(store())

        assertNull(sessions.read())
        assertThrows(IOException::class.java) { runBlocking { sessions.readOrThrow() } }
    }

    private companion object {
        val member = storedSession(MEMBER_ID, isGuest = false, expiresAt = 1_000)
    }
}
