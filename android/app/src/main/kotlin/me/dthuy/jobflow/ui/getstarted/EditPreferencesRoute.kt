package me.dthuy.jobflow.ui.getstarted

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

/** The editor of what the user wants, opened from the Job tab's empty state and from Settings. */
@Serializable
data object EditPreferencesRoute : NavKey
