package me.dthuy.jobflow.ui.components

import androidx.compose.ui.test.junit4.createComposeRule
import me.dthuy.jobflow.domain.model.Salary
import me.dthuy.jobflow.domain.model.SalaryPeriod
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SalaryTextTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `says which end is known, and keeps the half million when compact`() {
        val texts = mutableListOf<String?>()
        compose.setContent {
            texts += vnd(20_000_000.0, null).text()
            texts += vnd(null, 28_000_000.0).text()
            texts += vnd(12_500_000.0, 28_000_000.0).text(compact = true)
            texts += vnd(9_500.0, 9_500.0).text(compact = true)
            texts += vnd(null, null).text()
        }
        compose.waitForIdle()

        assertEquals(
            listOf(
                "From 20,000,000 VND per month",
                "Up to 28,000,000 VND per month",
                "12.5M – 28M VND per month",
                "9,500 VND per month",
                null,
            ),
            texts.take(5),
        )
    }

    private fun vnd(min: Double?, max: Double?) = Salary(min, max, "VND", SalaryPeriod.MONTH)
}
