package me.dthuy.jobflow.data.repository

import me.dthuy.jobflow.core.network.ApiJson
import me.dthuy.jobflow.data.remote.dto.PreferencesDto
import me.dthuy.jobflow.data.remote.dto.toDomain
import me.dthuy.jobflow.data.remote.dto.toDto
import me.dthuy.jobflow.domain.model.Preferences
import me.dthuy.jobflow.testing.contractFixture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PreferencesDtoTest {
    private fun read(name: String) = ApiJson.decodeFromString<PreferencesDto>(contractFixture(name)).toDomain()

    @Test
    fun `the empty example is a new user`() {
        assertTrue(read("preferences.empty.json").isEmpty)
        assertFalse(read("preferences.valid.json").isEmpty)
    }

    @Test
    fun `a save sends all nine keys, nulls included`() {
        val json = ApiJson.encodeToString(PreferencesDto.serializer(), Preferences(roles = listOf("Nurse")).toDto())

        listOf(
            "roles", "keywordsInclude", "keywordsExclude", "locations", "remotePolicies", "countries",
            "minimumSalary\":null", "seniority", "aim\":null",
        ).forEach { assertTrue(json, "\"$it" in json) }
    }

    @Test
    fun `the valid example survives a round trip`() {
        val preferences = read("preferences.valid.json")

        assertEquals(preferences, preferences.toDto().toDomain())
    }
}
