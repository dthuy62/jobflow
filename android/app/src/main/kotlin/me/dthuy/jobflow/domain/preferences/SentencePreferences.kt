package me.dthuy.jobflow.domain.preferences

import me.dthuy.jobflow.domain.model.MinimumSalary
import me.dthuy.jobflow.domain.model.Preferences

private const val MAX_TEXT = 200
private const val MAX_AIM = 1000
private const val VIETNAM = "VN"

/**
 * The preferences a sentence asks for, or null without a role: Get Started must save at least one field, or the user
 * looks new again. The sentence itself goes as `aim`, so the server can read it again later.
 */
fun ParsedSentence.toPreferences(): Preferences? {
    if (!hasRole) return null
    fun values(kind: PartKind) = parts.filter { it.kind == kind }.map { it.value.take(MAX_TEXT) }.distinct()
    val places = values(PartKind.PLACE)
    return Preferences(
        roles = listOfNotNull(valueOf(PartKind.ROLE)?.take(MAX_TEXT)),
        keywordsExclude = values(PartKind.EXCLUDE),
        locations = places.filter { it in PROVINCES },
        remotePolicies = values(PartKind.MODE),
        countries = places.mapNotNull { if (it in PROVINCES) VIETNAM else COUNTRY_CODES[it] }.distinct(),
        minimumSalary = textOf(PartKind.SALARY)?.let(::salaryOf),
        seniority = values(PartKind.LEVEL),
        aim = text.trim().take(MAX_AIM).ifEmpty { null },
    )
}

private val COUNTRY_CODES = mapOf("Việt Nam" to VIETNAM, "Singapore" to "SG")

private val AMOUNT = Regex("(\\d+(?:[.,]\\d+)*)\\s?(k|nghin|ngan|trieu|tr|cu|million|mil|m|ty|ti|billion)?(?![\\p{L}])")
private val MULTIPLIERS = mapOf(
    "k" to 1e3, "nghin" to 1e3, "ngan" to 1e3,
    "tr" to 1e6, "trieu" to 1e6, "cu" to 1e6, "m" to 1e6, "mil" to 1e6, "million" to 1e6,
    "ty" to 1e9, "ti" to 1e9, "billion" to 1e9,
)
private val PERIODS = listOf(
    "hour" to Regex("\\b(gio|h|hour)\\b"),
    "day" to Regex("\\b(ngay|day)\\b"),
    "week" to Regex("\\b(tuan|week)\\b"),
    "year" to Regex("\\b(nam|year|yr)\\b"),
)

/**
 * The amount, currency and period of a pay part such as "từ 40 triệu", "50tr/tháng" or "$2,000/month". Dollars when
 * written, otherwise dong; a month unless another period is written. Null when no amount can be read.
 */
internal fun salaryOf(text: String): MinimumSalary? {
    val folded = fold(text).text
    val match = AMOUNT.find(folded)
    val amount = match?.let { number(it.groupValues[1])?.times(MULTIPLIERS[it.groupValues[2]] ?: 1.0) }
    if (match == null || amount == null || amount <= 0) return null
    val currency = if ('$' in folded || "usd" in folded) "USD" else "VND"
    val period = PERIODS.firstOrNull { (_, words) -> words.containsMatchIn(folded.substring(match.range.last + 1)) }
    return MinimumSalary(amount, currency, period?.first ?: "month")
}

// "2,000" and "30.000.000" group thousands; "1.5" and "1,5" are decimals.
private fun number(digits: String): Double? = if (digits.matches(
        THOUSANDS,
    )
) {
    digits.filter(Char::isDigit).toDoubleOrNull()
} else {
    digits.replace(',', '.').toDoubleOrNull()
}

private val THOUSANDS = Regex("\\d{1,3}([.,]\\d{3})+")
