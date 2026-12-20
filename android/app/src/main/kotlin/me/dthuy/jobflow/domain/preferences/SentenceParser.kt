package me.dthuy.jobflow.domain.preferences

/** The kinds of part a sentence can hold, in the order their chips show. Each maps to a field of the preferences. */
enum class PartKind { ROLE, LEVEL, PLACE, MODE, SALARY, EXCLUDE }

/**
 * One understood part: [start] inclusive and [end] exclusive in the sentence as typed. [value] is what it stands for:
 * the canonical place ("Quận 7" is "TP. Hồ Chí Minh", "Thủ Dầu Một" is the former "Bình Dương"), the contract's
 * seniority or work mode, otherwise the text. A [guessed] role holds no word the lexicon knows.
 */
data class SentencePart(
    val kind: PartKind,
    val start: Int,
    val end: Int,
    val value: String,
    val guessed: Boolean = false,
)

data class ParsedSentence(val text: String, val parts: List<SentencePart>) {
    /** What the user typed for [kind]: the role's pieces together, otherwise the first part. */
    fun textOf(kind: PartKind): String? = joined(kind) { text.substring(it.start, it.end) }

    /** What [kind] stands for, ready for the preferences. */
    fun valueOf(kind: PartKind): String? = joined(kind) { it.value }

    /** True when every part of [kind] is a guess, so the screen can ask instead of assert. */
    fun isGuessed(kind: PartKind): Boolean = parts.filter { it.kind == kind }.let {
        it.isNotEmpty() &&
            it.all { p -> p.guessed }
    }

    /** A role, even a guessed one, is all that is needed to send: nobody gets stuck on an unusual job. */
    val hasRole: Boolean get() = parts.any { it.kind == PartKind.ROLE }

    private fun joined(kind: PartKind, read: (SentencePart) -> String): String? {
        val found = parts.filter { it.kind == kind }
        if (found.isEmpty()) return null
        return if (kind == PartKind.ROLE) found.joinToString(" ", transform = read) else read(found.first())
    }
}

/**
 * Reads one job-search sentence, Vietnamese or English, on the device as it is typed: a few dictionaries and a small
 * pay grammar, no model and no network. It tags each part, the way search engines tag a query; a later pass on the
 * server may read the sentence again. Steps: fold the text, read pay, match places, modes and levels, scope each
 * exclusion, then make roles of what is left.
 */
object SentenceParser {
    private val gazetteer = Gazetteer(
        buildMap {
            fun add(kind: PartKind, entries: Map<String, List<String>>) = entries.forEach { (value, aliases) ->
                (aliases + value).forEach { put(it, Meaning(kind, value)) }
            }
            ROLE_WORDS.forEach { put(it, Meaning(PartKind.ROLE, it)) }
            add(PartKind.LEVEL, LEVELS)
            add(PartKind.MODE, MODES)
            add(PartKind.PLACE, COUNTRIES)
            (PROVINCES + FORMER_PROVINCES).forEach { (name, aliases) ->
                (aliases + name + prefixed(name)).forEach { put(it, Meaning(PartKind.PLACE, name)) }
            }
        },
    )

    fun parse(text: String): ParsedSentence {
        val folded = fold(text)
        val tokens = tokenize(folded.text)
        val matches = gazetteer.matches(tokens).map { (first, end, meaning) ->
            Span(meaning.kind, tokens[first].start, tokens[end - 1].end, meaning.value)
        }
        val known = resolve(pay(folded.text) + matches.filter { it.kind != PartKind.ROLE })
        val roleWords = matches.filter { it.kind == PartKind.ROLE && known.none(it::overlaps) }
        val withExclusions = exclusions(folded.text, tokens, known)
        val spans = withExclusions + roles(folded.text, tokens, withExclusions, roleWords)
        return ParsedSentence(
            text,
            spans.sortedBy { it.start }.map { span ->
                val start = folded.originalStart(span.start)
                val end = folded.originalEnd(span.end)
                val value = span.value ?: text.substring(span.valueFrom?.let(folded::originalStart) ?: start, end)
                SentencePart(span.kind, start, end, value, span.guessed)
            },
        )
    }

    /** A part in folded coordinates. A null [value] means the typed text, from [valueFrom] when set. */
    private data class Span(
        val kind: PartKind,
        val start: Int,
        val end: Int,
        val value: String? = null,
        val guessed: Boolean = false,
        val valueFrom: Int? = null,
    ) {
        fun overlaps(other: Span) = start < other.end && other.start < end
    }

    // "tp. X", "thành phố X", "tỉnh X", "X city": how a province is often written.
    private fun prefixed(name: String) = fold(name.removePrefix("TP. ")).text.let {
        listOf("tp $it", "thanh pho $it", "tinh $it", "$it city", "$it province")
    }

    /**
     * Pay as a small grammar, after Duckling's: [bound] NUMBER (MULTIPLIER | CURRENCY)+ [/PERIOD]. A bare number is
     * not pay ("5 năm kinh nghiệm"), and the period belongs to the pay, so "50tr/tháng" is one part.
     */
    private val PAY = Regex(
        "(?<![\\p{L}\\p{N}])" +
            "(?:(?:muc )?(?:luong|salary|pay)\\s+)?" +
            "(?:(?:tu|tren|toi thieu|it nhat|from|over|above|min|minimum|at least)\\s+|>=?\\s*)?" +
            "(?:\\$\\s?$NUMBER(?:\\s?(?:k|m|tr|trieu))?(?:\\s?usd)?" +
            "|$NUMBER\\s?(?:k|nghin|ngan|tr|trieu|cu|m|mil|million|ty|ti|billion)(?:\\s?(?:vnd|dong|d|usd|\\$))?" +
            "|$NUMBER\\s?(?:vnd|dong|d|usd|\\$))" +
            "(?:\\s?(?:/|mot|moi|per|a)\\s?(?:thang|th|month|mo|nam|year|yr|gio|h|hour|ngay|day|tuan|week))?" +
            "(?![\\p{L}\\p{N}])",
    )

    private fun pay(folded: String) =
        PAY.findAll(folded).map { Span(PartKind.SALARY, it.range.first, it.range.last + 1) }.toList()

    private val PRIORITY = listOf(PartKind.SALARY, PartKind.PLACE, PartKind.MODE, PartKind.LEVEL)

    /** Left to right, longest first; at equal length pay beats a place, a place a mode, a mode a level. */
    private fun resolve(spans: List<Span>): List<Span> {
        val kept = mutableListOf<Span>()
        spans.sortedWith(compareBy({ it.start }, { -(it.end - it.start) }, { PRIORITY.indexOf(it.kind) }))
            .forEach { span -> if (kept.none(span::overlaps)) kept += span }
        return kept
    }

    /**
     * Each negation opens a scope that runs to a comma, a conjunction, the next known part or the end: "không làm ca
     * đêm" excludes "làm ca đêm", not two words of it. A negation right before a known part excludes that part.
     */
    private fun exclusions(folded: String, tokens: List<Token>, known: List<Span>): List<Span> {
        val spans = known.toMutableList()
        var index = 0
        while (index < tokens.size) {
            val trigger = tokens[index]
            if (!opens(tokens, index, spans)) {
                index++
                continue
            }
            val last = scopeEnd(folded, tokens, index, spans)
            val absorbed = spans.filter { it.start >= trigger.end }.minByOrNull { it.start }
                ?.takeIf { last == index && it.kind != PartKind.SALARY && !breaks(folded, trigger.end, it.start) }
            when {
                absorbed != null -> {
                    spans -= absorbed
                    spans += Span(PartKind.EXCLUDE, trigger.start, absorbed.end, valueFrom = absorbed.start)
                }
                last > index ->
                    spans +=
                        Span(PartKind.EXCLUDE, trigger.start, tokens[last].end, valueFrom = tokens[index + 1].start)
            }
            index = last + 1
        }
        return spans
    }

    private fun opens(tokens: List<Token>, index: Int, spans: List<Span>): Boolean {
        val token = tokens[index]
        return token.text in NEGATIONS &&
            spans.none { token.start < it.end && it.start < token.end } &&
            tokens.getOrNull(index + 1)?.text != "can"
    }

    /** The last word of the scope opened at [index], trailing filler dropped; [index] itself when it is empty. */
    private fun scopeEnd(folded: String, tokens: List<Token>, index: Int, spans: List<Span>): Int {
        var last = index
        while (last + 1 < tokens.size) {
            val next = tokens[last + 1]
            val stops = breaks(folded, tokens[last].end, next.start) ||
                next.text in CONJUNCTIONS ||
                spans.any { it.start in tokens[last].end until next.end }
            if (stops) break
            last++
        }
        while (last > index && tokens[last].text in FILLER) last--
        return last
    }

    /**
     * What no other part took becomes a role, in runs between punctuation and known parts, trimmed of filler at both
     * ends. A run is a guess unless a role word is in it.
     */
    private fun roles(folded: String, tokens: List<Token>, taken: List<Span>, roleWords: List<Span>): List<Span> {
        val runs = mutableListOf<MutableList<Token>>()
        tokens.filter { token -> taken.none { token.start < it.end && it.start < token.end } }.forEach { token ->
            val previous = runs.lastOrNull()?.last()
            val split = previous == null ||
                breaks(folded, previous.end, token.start) ||
                taken.any { it.start >= previous.end && it.end <= token.start }
            if (split) runs += mutableListOf(token) else runs.last() += token
        }
        return runs.mapNotNull { run ->
            fun Token.isWord() = roleWords.any { start < it.end && it.start < end }
            fun Token.isFiller() = !isWord() && (text in FILLER || text in NEGATIONS || text.all(Char::isDigit))
            val words = run.dropWhile { it.isFiller() }.dropLastWhile { it.isFiller() }
            if (words.isEmpty()) return@mapNotNull null
            Span(PartKind.ROLE, words.first().start, words.last().end, guessed = words.none { it.isWord() })
        }
    }

    private fun breaks(folded: String, from: Int, to: Int) = folded.substring(from, to).any { it in ",;.!?\n" }
}

private const val NUMBER = "\\d+(?:[.,]\\d+)*"
