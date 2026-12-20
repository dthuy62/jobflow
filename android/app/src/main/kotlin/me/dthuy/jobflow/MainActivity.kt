package me.dthuy.jobflow

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import dagger.hilt.android.AndroidEntryPoint
import me.dthuy.jobflow.core.common.OPEN_JOBS_ACTION
import me.dthuy.jobflow.navigation.AppNavigation
import me.dthuy.jobflow.ui.theme.JobFlowTheme

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    // Counts taps on a new-jobs notification; each new value shows the Job tab. Not restored after a rotation, so
    // the tab the user picked since stays.
    private var openJobs by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) takeOpenJobs(intent)
        // The notification brings an open app forward instead of starting a second one.
        addOnNewIntentListener(::takeOpenJobs)
        setContent {
            JobFlowTheme { AppNavigation(openJobs = openJobs) }
        }
    }

    private fun takeOpenJobs(intent: Intent) {
        if (intent.action == OPEN_JOBS_ACTION) openJobs++
    }
}
