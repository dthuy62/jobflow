package me.dthuy.jobflow.ui.feed

import org.junit.Assert.assertEquals
import org.junit.Test

class JobScoreTest {
    @Test
    fun `a 0 to 100 score reads out of five with one decimal, rounded half up`() {
        assertEquals(
            listOf("0.0", "0.1", "4.1", "4.6", "5.0"),
            listOf(0, 1, 82, 92, 100).map { JobScore.Scored(it).outOfFive() },
        )
    }
}
