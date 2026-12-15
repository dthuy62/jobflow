package me.dthuy.jobflow.domain.model

/** What the user wants, as the contract's `PreferencesDto`. Enum values stay the contract's strings. */
data class Preferences(
    val roles: List<String> = emptyList(),
    val keywordsInclude: List<String> = emptyList(),
    val keywordsExclude: List<String> = emptyList(),
    val locations: List<String> = emptyList(),
    val remotePolicies: List<String> = emptyList(),
    val countries: List<String> = emptyList(),
    val minimumSalary: MinimumSalary? = null,
    val seniority: List<String> = emptyList(),
    val aim: String? = null,
) {
    /** The server's answer before any save: such a user has not been through Get Started. */
    val isEmpty: Boolean get() = this == Preferences()
}

data class MinimumSalary(val amount: Double, val currency: String, val period: String)
