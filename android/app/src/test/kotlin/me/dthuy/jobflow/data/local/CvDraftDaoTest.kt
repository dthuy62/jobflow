package me.dthuy.jobflow.data.local

import android.content.ContextWrapper
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import me.dthuy.jobflow.data.local.dao.CvDraftDao
import me.dthuy.jobflow.data.local.entity.CvDraftEntity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class CvDraftDaoTest {
    private lateinit var database: JobFlowDatabase
    private lateinit var dao: CvDraftDao

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder<JobFlowDatabase>(ContextWrapper(null))
            .setDriver(BundledSQLiteDriver())
            .build()
        dao = database.cvDraftDao()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `a user has one draft, and the newest text replaces it`() = runTest {
        dao.upsert(CvDraftEntity("user_a", "first"))
        dao.upsert(CvDraftEntity("user_a", "second"))

        assertEquals("second", dao.observe("user_a").first())
    }

    @Test
    fun `a draft is read and deleted only for its owner`() = runTest {
        dao.upsert(CvDraftEntity("user_a", "a's CV"))
        dao.upsert(CvDraftEntity("user_b", "b's CV"))

        dao.delete("user_a")

        assertNull(dao.observe("user_a").first())
        assertEquals("b's CV", dao.observe("user_b").first())
    }
}
