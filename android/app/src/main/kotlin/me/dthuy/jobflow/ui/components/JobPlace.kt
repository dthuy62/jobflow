package me.dthuy.jobflow.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.res.stringResource
import me.dthuy.jobflow.R
import me.dthuy.jobflow.domain.model.Job
import me.dthuy.jobflow.domain.model.JobRemotePolicy

/** Where a job is: the posting's location, or its work mode when it names no location. */
@Immutable
sealed interface JobPlace {
    data class Named(val name: String) : JobPlace

    data object Remote : JobPlace

    data object Hybrid : JobPlace

    data object OnSite : JobPlace
}

/** Null when the posting says nothing about place or work mode. */
fun Job.place(): JobPlace? = location?.let(JobPlace::Named) ?: when (remotePolicy) {
    JobRemotePolicy.REMOTE -> JobPlace.Remote
    JobRemotePolicy.HYBRID -> JobPlace.Hybrid
    JobRemotePolicy.ONSITE -> JobPlace.OnSite
    JobRemotePolicy.UNKNOWN -> null
}

/** "Acme · Hanoi", or the company alone when there is no place. */
@Composable
fun companyAndPlace(company: String, place: JobPlace?): String {
    val name = when (place) {
        is JobPlace.Named -> place.name
        JobPlace.Remote -> stringResource(R.string.feed_remote)
        JobPlace.Hybrid -> stringResource(R.string.feed_hybrid)
        JobPlace.OnSite -> stringResource(R.string.feed_onsite)
        null -> return company
    }
    return stringResource(R.string.feed_company_place, company, name)
}
