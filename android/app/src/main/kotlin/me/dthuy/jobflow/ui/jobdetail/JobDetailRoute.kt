package me.dthuy.jobflow.ui.jobdetail

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

/** One job's detail. The id is in the key, so the back stack keeps the selected job across rotation and fold. */
@Serializable
data class JobDetailRoute(val jobId: String) : NavKey
