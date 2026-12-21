package me.dthuy.jobflow.core.common

import android.content.ActivityNotFoundException
import android.content.Context
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.net.toUri

/** The action a new-jobs notification opens the app with: show the Job tab. */
const val OPEN_JOBS_ACTION = "me.dthuy.jobflow.action.OPEN_JOBS"

/**
 * Opens a web page in a Custom Tab, so the user stays in the app's task. False when [url] is not a web address or the
 * phone has no browser to show it.
 */
fun Context.openWebPage(url: String): Boolean {
    val page = url.toUri()
    if (page.scheme?.lowercase() !in setOf("http", "https")) return false
    return try {
        CustomTabsIntent.Builder().build().launchUrl(this, page)
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}
