package me.dthuy.jobflow.ui.getstarted

import me.dthuy.jobflow.ui.getstarted.PartKind.EXCLUDE
import me.dthuy.jobflow.ui.getstarted.PartKind.LEVEL
import me.dthuy.jobflow.ui.getstarted.PartKind.MODE
import me.dthuy.jobflow.ui.getstarted.PartKind.PLACE
import me.dthuy.jobflow.ui.getstarted.PartKind.ROLE
import me.dthuy.jobflow.ui.getstarted.PartKind.SALARY
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SentenceParserTest {
    private fun values(text: String) = SentenceParser.parse(text).let { parsed ->
        PartKind.entries.associateWith { parsed.valueOf(it) }.filterValues { it != null }
    }

    @Test
    fun `a Vietnamese sentence fills every part it names`() {
        assertEquals(
            mapOf(ROLE to "Android", LEVEL to "Senior", PLACE to "TP.HCM", MODE to "remote", SALARY to "từ 40 triệu"),
            values("Senior Android ở TP.HCM, remote, từ 40 triệu"),
        )
    }

    @Test
    fun `an English sentence does too`() {
        assertEquals(
            mapOf(ROLE to "Nurse", PLACE to "Hanoi", EXCLUDE to "no night shifts"),
            values("Nurse in Hanoi, no night shifts"),
        )
    }

    @Test
    fun `any occupation becomes the role, so nobody gets stuck`() {
        assertEquals("Y tá", values("Y tá ở Hà Nội, không trực đêm")[ROLE])
        assertEquals("Thợ làm bánh", values("Thợ làm bánh")[ROLE])
        assertEquals("C++ developer", values("C++ developer, hybrid")[ROLE])
    }

    @Test
    fun `filler is trimmed at the ends of the role and kept inside it`() {
        assertEquals("nurse", values("I want a job as a nurse in Hanoi")[ROLE])
        assertEquals("thợ làm bánh", values("Tìm việc thợ làm bánh")[ROLE])
    }

    @Test
    fun `filler words alone leave no role, so sending stays off`() {
        assertFalse(SentenceParser.parse("tìm việc ở Đà Nẵng").hasRole)
        assertFalse(SentenceParser.parse("").hasRole)
        assertTrue(SentenceParser.parse("kế toán ở Đà Nẵng").hasRole)
    }

    @Test
    fun `a dictionary word inside a longer word is not taken`() {
        assertEquals("Team leader", values("Team leader")[ROLE])
        assertNull(values("Team leader")[LEVEL])
    }

    @Test
    fun `pay is read with its unit in either language`() {
        assertEquals("from 30 million", values("Designer, from 30 million")[SALARY])
        assertEquals("\$2,000", values("Designer \$2,000")[SALARY])
        assertEquals("lương trên 25tr", values("Designer lương trên 25tr")[SALARY])
    }

    @Test
    fun `parts cover the sentence in order, without overlapping`() {
        val parsed = SentenceParser.parse("Senior Android ở TP.HCM, remote, từ 40 triệu, không outsource")

        parsed.parts.zipWithNext().forEach { (a, b) -> assertTrue("$a overlaps $b", a.end <= b.start) }
        assertEquals("không outsource", parsed.valueOf(EXCLUDE))
    }
}
