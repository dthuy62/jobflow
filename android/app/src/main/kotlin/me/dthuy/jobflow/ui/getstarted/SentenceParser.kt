package me.dthuy.jobflow.ui.getstarted

import androidx.compose.runtime.Immutable

/** The kinds of part a sentence can hold, in the order their chips show. Each maps to a field of the preferences. */
enum class PartKind { ROLE, LEVEL, PLACE, MODE, SALARY, EXCLUDE }

/** [start] inclusive, [end] exclusive, in the sentence's characters. */
@Immutable
data class SentencePart(val kind: PartKind, val start: Int, val end: Int)

@Immutable
data class ParsedSentence(val text: String, val parts: List<SentencePart>) {
    /** What a chip shows: the role's words together, otherwise the first part of [kind]. */
    fun valueOf(kind: PartKind): String? {
        val found = parts.filter { it.kind == kind }.map { text.substring(it.start, it.end) }
        if (found.isEmpty()) return null
        return if (kind == PartKind.ROLE) found.joinToString(" ") else found.first()
    }

    /** Nothing but a role is needed to send. */
    val hasRole: Boolean get() = parts.any { it.kind == PartKind.ROLE }
}

/**
 * Reads a sentence on the device with rules and a small dictionary, so it is free and instant and causes no AI call
 * (UX spec, Get Started). It knows levels, work modes, places, pay and exclusions, never occupations: whatever words
 * are
 * left become the role, so any job works. Vietnamese and English words are both known, because people mix them.
 */
object SentenceParser {
    fun parse(text: String): ParsedSentence {
        val known = RULES.flatMap { (kind, rule) ->
            rule.findAll(text).map { SentencePart(kind, it.range.first, it.range.last + 1) }
        }
        // Left to right; a part that overlaps one already kept is dropped, so each character has one kind.
        val kept = mutableListOf<SentencePart>()
        known.sortedWith(compareBy({ it.start }, { -it.end })).forEach { part ->
            if (kept.none { it.end > part.start }) kept += part
        }
        return ParsedSentence(text, (kept + roles(text, kept)).sortedBy { it.start })
    }

    /**
     * The words between known parts and commas form runs; a run without the filler at its two ends is a role. Filler
     * inside a run stays, as in "Thợ làm bánh".
     */
    private fun roles(text: String, known: List<SentencePart>): List<SentencePart> {
        val runs = mutableListOf<MutableList<MatchResult>>(mutableListOf())
        var last = 0
        WORD.findAll(text).forEach { word ->
            val between = text.substring(last, word.range.first)
            val inKnown = known.any { word.range.first < it.end && word.range.last >= it.start }
            val brokenByKnown = known.any { it.start >= last && it.end <= word.range.first }
            if (inKnown || brokenByKnown || BREAK.containsMatchIn(between)) runs += mutableListOf<MatchResult>()
            if (!inKnown) runs.last() += word
            last = word.range.last + 1
        }
        return runs.mapNotNull { run ->
            val words = run.dropWhile { it.isFiller() }.dropLastWhile { it.isFiller() }
            if (words.isEmpty()) {
                null
            } else {
                SentencePart(
                    PartKind.ROLE,
                    words.first().range.first,
                    words.last().range.last + 1,
                )
            }
        }
    }

    private fun MatchResult.isFiller() = value.lowercase() in FILLER

    private val BREAK = Regex("[,;!?\\n]")

    // Letters only on both sides, so "lead" does not match inside "leader".
    private fun words(vararg options: String) = Regex("(?iu)(?<!\\p{L})(${options.joinToString("|")})(?!\\p{L})")

    private val RULES = listOf(
        PartKind.LEVEL to words(
            "thực tập sinh", "thực tập", "trưởng nhóm", "senior", "junior", "middle", "mid", "lead", "intern",
            "internship", "fresher", "principal",
        ),
        PartKind.PLACE to words(
            "hà nội", "ha noi", "hanoi", "tp\\.?\\s?hcm", "hcmc", "hcm", "hồ chí minh", "ho chi minh(?: city)?",
            "sài gòn",
            "saigon", "đà nẵng", "da nang", "cần thơ", "hải phòng", "việt nam", "vietnam", "singapore",
        ),
        PartKind.MODE to words(
            "remote", "hybrid", "onsite", "on-site", "từ xa", "tại văn phòng", "in office", "work from home", "wfh",
        ),
        PartKind.SALARY to Regex(
            "(?iu)(?<!\\p{L})(?:(?:lương|salary)\\s+)?(?:(?:từ|trên|from|over|at least)\\s+)?" +
                "(?:\\$\\s?\\d+(?:[.,]\\d+)*k?" +
                "|\\d+(?:[.,]\\d+)*\\s*(?:triệu|tr|million|usd|vnd|k)(?:\\s*(?:vnd|usd))?)" +
                "(?!\\p{L})",
        ),
        PartKind.EXCLUDE to Regex("(?iu)(?<!\\p{L})(?:không|trừ|no|not|except|without)\\s+\\p{L}+(?:\\s\\p{L}+)?"),
    )

    // A word, with what job titles use: C++, C#, Node.js, front-end.
    private val WORD = Regex("[\\p{L}\\p{N}+#]+(?:[.-][\\p{L}\\p{N}+#]+)*")

    private val FILLER = setOf(
        "tìm", "việc", "làm", "ở", "tại", "mình", "tôi", "muốn", "cần", "một", "và", "hoặc", "với", "cho", "lương",
        "từ",
        "job", "jobs", "i", "want", "a", "an", "the", "in", "at", "for", "looking", "find", "work", "as", "and", "or",
        "with", "from", "role", "position",
    )
}
