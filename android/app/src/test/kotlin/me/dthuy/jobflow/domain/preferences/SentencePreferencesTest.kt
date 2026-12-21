package me.dthuy.jobflow.domain.preferences

import me.dthuy.jobflow.domain.model.MinimumSalary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SentencePreferencesTest {
    private fun preferences(sentence: String) = SentenceParser.parse(sentence).toPreferences()

    @Test
    fun `a sentence fills the contract's fields`() {
        val sentence = "Senior Android ở Quận 7, remote, từ 40 triệu, không outsource"

        val preferences = preferences(sentence)!!

        assertEquals(listOf("Android"), preferences.roles)
        assertEquals(listOf("senior"), preferences.seniority)
        assertEquals(listOf("TP. Hồ Chí Minh"), preferences.locations)
        assertEquals(listOf("VN"), preferences.countries)
        assertEquals(listOf("remote"), preferences.remotePolicies)
        assertEquals(listOf("outsource"), preferences.keywordsExclude)
        assertEquals(MinimumSalary(40_000_000.0, "VND", "month"), preferences.minimumSalary)
        assertEquals(sentence, preferences.aim)
    }

    @Test
    fun `no role means nothing to save`() {
        assertNull(preferences("tìm việc ở Đà Nẵng, remote"))
    }

    @Test
    fun `a former province is a location in Vietnam`() {
        val preferences = preferences("Thợ làm bánh ở Bình Dương")!!

        assertEquals(listOf("Bình Dương"), preferences.locations)
        assertEquals(listOf("VN"), preferences.countries)
    }

    @Test
    fun `a country is a country, not a location`() {
        val preferences = preferences("Designer ở Singapore")!!

        assertEquals(emptyList<String>(), preferences.locations)
        assertEquals(listOf("SG"), preferences.countries)
    }

    @Test
    fun `pay reads amount, currency and period`() {
        assertEquals(MinimumSalary(50_000_000.0, "VND", "month"), minimumSalaryOf("lương 50tr/tháng"))
        assertEquals(MinimumSalary(2000.0, "USD", "month"), minimumSalaryOf("\$2,000/month"))
        assertEquals(MinimumSalary(1500.0, "USD", "month"), minimumSalaryOf("1.5k USD"))
        assertEquals(MinimumSalary(30_000_000.0, "VND", "month"), minimumSalaryOf("30.000.000 đ"))
        assertEquals(MinimumSalary(1_200_000_000.0, "VND", "year"), minimumSalaryOf("1,2 tỷ/năm"))
        assertEquals(MinimumSalary(25.0, "USD", "hour"), minimumSalaryOf("\$25/h"))
    }
}
