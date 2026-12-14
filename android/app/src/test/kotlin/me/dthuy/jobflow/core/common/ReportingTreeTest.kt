package me.dthuy.jobflow.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportingTreeTest {
    private val reported = mutableListOf<Pair<Throwable, String?>>()
    private val tree = ReportingTree { error, message -> reported += error to message }

    @Test
    fun `an error logged with its exception is reported`() {
        val bug = IllegalStateException("bug")

        tree.e(bug, "Unexpected")

        assertEquals(listOf(bug to "Unexpected"), reported.map { it.first to it.second?.lineSequence()?.first() })
    }

    @Test
    fun `warnings and errors without an exception are not reported`() {
        tree.w(IllegalStateException(), "expected failure")
        tree.e("no exception")

        assertTrue(reported.isEmpty())
    }
}
