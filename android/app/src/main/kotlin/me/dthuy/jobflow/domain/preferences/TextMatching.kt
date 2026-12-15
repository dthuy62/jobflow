package me.dthuy.jobflow.domain.preferences

import java.text.Normalizer

/**
 * [text] folded for matching: lower case, without tone marks, "đ" as "d", so "Hà Nội", "ha noi" and "HÀ NỘI" read
 * the same. Each folded character remembers the original one it came from, so a match lands on the typed text.
 */
internal class Folded(val text: String, private val origin: IntArray) {
    fun originalStart(index: Int) = origin[index]

    fun originalEnd(endExclusive: Int) = origin[endExclusive - 1] + 1
}

internal fun fold(text: String): Folded {
    val folded = StringBuilder()
    val origin = ArrayList<Int>(text.length)
    text.forEachIndexed { index, char ->
        // "đ" has no decomposition in Unicode, so NFD alone keeps it.
        val base = if (char == 'đ' || char == 'Đ') {
            "d"
        } else {
            Normalizer.normalize(char.toString(), Normalizer.Form.NFD)
                .filterNot { Character.getType(it) == Character.NON_SPACING_MARK.toInt() }
        }
        base.lowercase().forEach {
            folded.append(it)
            origin += index
        }
    }
    return Folded(folded.toString(), origin.toIntArray())
}

/** A word of folded text, [start] inclusive and [end] exclusive. Keeps what titles use: C++, C#, Node.js, on-site. */
internal data class Token(val text: String, val start: Int, val end: Int)

private val WORD = Regex("[\\p{L}\\p{N}]+(?:[.\\-][\\p{L}\\p{N}]+)*[+#]*")

internal fun tokenize(folded: String): List<Token> =
    WORD.findAll(folded).map { Token(it.value, it.range.first, it.range.last + 1) }.toList()

/** One meaning a phrase can carry: its kind and the value it stands for. */
internal data class Meaning(val kind: PartKind, val value: String)

/**
 * Phrases as sequences of folded words, matched longest first from each word. A trie walk is enough for a sentence
 * of a few dozen words; Aho-Corasick would only pay off on long text.
 */
internal class Gazetteer(entries: Map<String, Meaning>) {
    private class Node {
        val next = HashMap<String, Node>()
        var meaning: Meaning? = null
    }

    private val root = Node()

    init {
        entries.forEach { (phrase, meaning) ->
            val words = tokenize(fold(phrase).text).map { it.text }
            val node = words.fold(root) { node, word -> node.next.getOrPut(word) { Node() } }
            node.meaning = meaning
        }
    }

    /** Every longest match starting at each word, as (first word, last word exclusive, meaning). */
    fun matches(tokens: List<Token>): List<Triple<Int, Int, Meaning>> = tokens.indices.mapNotNull { first ->
        var node = root
        var longest: Pair<Int, Meaning>? = null
        for (index in first until tokens.size) {
            node = node.next[tokens[index].text] ?: break
            node.meaning?.let { longest = index + 1 to it }
        }
        longest?.let { (end, meaning) -> Triple(first, end, meaning) }
    }
}
