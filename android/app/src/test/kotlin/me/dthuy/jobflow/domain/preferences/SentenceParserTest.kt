package me.dthuy.jobflow.domain.preferences

import me.dthuy.jobflow.domain.preferences.PartKind.EXCLUDE
import me.dthuy.jobflow.domain.preferences.PartKind.LEVEL
import me.dthuy.jobflow.domain.preferences.PartKind.MODE
import me.dthuy.jobflow.domain.preferences.PartKind.PLACE
import me.dthuy.jobflow.domain.preferences.PartKind.ROLE
import me.dthuy.jobflow.domain.preferences.PartKind.SALARY
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SentenceParserTest {
    /** What the chips show: the typed text of each part. */
    private fun typed(sentence: String) = SentenceParser.parse(sentence).let { parsed ->
        PartKind.entries.associateWith { parsed.textOf(it) }.filterValues { it != null }
    }

    private fun value(sentence: String, kind: PartKind) = SentenceParser.parse(sentence).valueOf(kind)

    // One sentence per row, with every part it should yield. Add a row for each sentence the parser gets wrong.
    private val golden = listOf(
        "Senior Android ở TP.HCM, remote, từ 40 triệu" to mapOf(
            LEVEL to "Senior",
            ROLE to "Android",
            PLACE to "TP.HCM",
            MODE to "remote",
            SALARY to "từ 40 triệu",
        ),
        "Nurse in Hanoi, no night shifts" to mapOf(ROLE to "Nurse", PLACE to "Hanoi", EXCLUDE to "no night shifts"),
        "Y tá ở Hà Nội, không làm ca đêm" to mapOf(ROLE to "Y tá", PLACE to "Hà Nội", EXCLUDE to "không làm ca đêm"),
        "Kế toán lương 50tr/tháng ở Quận 7" to mapOf(
            ROLE to "Kế toán",
            SALARY to "lương 50tr/tháng",
            PLACE to "Quận 7",
        ),
        "Thợ làm bánh ở Bình Dương" to mapOf(ROLE to "Thợ làm bánh", PLACE to "Bình Dương"),
        "ke toan o ha noi" to mapOf(ROLE to "ke toan", PLACE to "ha noi"),
        "C++ developer, hybrid" to mapOf(ROLE to "C++ developer", MODE to "hybrid"),
        "Team leader" to mapOf(ROLE to "Team leader"),
        "Designer \$2,000/month" to mapOf(ROLE to "Designer", SALARY to "\$2,000/month"),
        "Java developer 5 năm kinh nghiệm" to mapOf(ROLE to "Java developer"),
        "Lập trình viên không remote" to mapOf(ROLE to "Lập trình viên", EXCLUDE to "không remote"),
        "Fresher Flutter không cần kinh nghiệm" to mapOf(LEVEL to "Fresher", ROLE to "Flutter"),
        "Product designer, không outsource và không agency" to
            mapOf(ROLE to "Product designer", EXCLUDE to "không outsource"),
    )

    @Test
    fun `each golden sentence yields exactly its parts`() {
        golden.forEach { (sentence, parts) -> assertEquals(sentence, parts, typed(sentence)) }
    }

    @Test
    fun `places resolve to the province they belong to since 2025`() {
        assertEquals("TP. Hồ Chí Minh", value("Kế toán ở Quận 7", PLACE))
        assertEquals("Khánh Hòa", value("Kế toán ở Nha Trang", PLACE))
        assertEquals("Hà Nội", value("Kế toán ở thành phố Hà Nội", PLACE))
    }

    @Test
    fun `levels and modes carry the contract's values`() {
        assertEquals("junior", value("Fresher Android", LEVEL))
        assertEquals("lead", value("Trưởng nhóm kinh doanh", LEVEL))
        assertEquals("remote", value("Android làm từ xa", MODE))
        assertEquals("onsite", value("Android tại văn phòng", MODE))
    }

    @Test
    fun `an exclusion keeps every word up to the next part`() {
        assertEquals("làm ca đêm", value("Y tá không làm ca đêm ở Hà Nội", EXCLUDE))
        assertEquals("night shifts", value("Nurse, no night shifts", EXCLUDE))
        assertEquals("remote", value("Android không remote", EXCLUDE))
    }

    @Test
    fun `an unknown job is a guessed role, so nobody is stuck`() {
        val parsed = SentenceParser.parse("Thủ thư ở Huế")

        assertEquals("Thủ thư", parsed.textOf(ROLE))
        assertTrue(parsed.isGuessed(ROLE))
        assertTrue(parsed.hasRole)
        assertFalse(SentenceParser.parse("Kế toán ở Huế").isGuessed(ROLE))
    }

    @Test
    fun `filler alone leaves no role, so sending stays off`() {
        assertFalse(SentenceParser.parse("tìm việc ở Đà Nẵng").hasRole)
        assertFalse(SentenceParser.parse("").hasRole)
    }

    @Test
    fun `a bare number is not pay`() {
        assertEquals(null, value("Java 5 năm kinh nghiệm", SALARY))
        assertEquals("1.5k USD", SentenceParser.parse("Designer 1.5k USD").textOf(SALARY))
    }

    @Test
    fun `parts follow the sentence and never overlap`() {
        val parsed = SentenceParser.parse("Senior Android ở TP.HCM, remote, từ 40 triệu, không outsource")

        parsed.parts.zipWithNext().forEach { (a, b) -> assertTrue("$a overlaps $b", a.end <= b.start) }
    }

    @Test
    fun `a former province stays as typed, so the server keeps it apart from its siblings`() {
        assertEquals("Bình Dương", value("Kế toán ở Bình Dương", PLACE))
        assertEquals("Bình Dương", value("Kế toán ở Thủ Dầu Một", PLACE))
        assertEquals("Bà Rịa - Vũng Tàu", value("Kế toán ở Vũng Tàu", PLACE))
        assertEquals("Hà Nam", value("Kế toán ở tỉnh Hà Nam", PLACE))
        assertEquals("Quảng Nam", value("Kế toán ở Hội An", PLACE))
    }

    @Test
    fun `former provinces are the 29 merged in 2025`() {
        assertEquals(29, FORMER_PROVINCES.size)
        assertTrue(FORMER_PROVINCES.keys.none { it in PROVINCES })
    }

    @Test
    fun `every province is one of the 34`() {
        assertEquals(34, PROVINCES.size)
    }
}
