package me.dthuy.jobflow

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import androidx.work.WorkManager
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import me.dthuy.jobflow.core.common.ErrorReporter
import me.dthuy.jobflow.core.common.ReportingTree
import me.dthuy.jobflow.data.push.PushSetup
import me.dthuy.jobflow.data.sync.TrackerSyncSetup
import me.dthuy.jobflow.domain.auth.AuthenticationService
import timber.log.Timber

@HiltAndroidApp
class MainApplication :
    Application(),
    Configuration.Provider {
    // Created at start, so the session is read from the device before any screen asks for it.
    @Inject
    lateinit var authentication: AuthenticationService

    @Inject
    lateinit var errorReporter: ErrorReporter

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var push: PushSetup

    @Inject
    lateinit var trackerSync: TrackerSyncSetup

    // WorkManager starts on demand with this configuration, so workers get their dependencies from Hilt.
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun onCreate() {
        super.onCreate()
        // Debug builds log everything and rethrow unexpected errors; release builds only report them.
        Timber.plant(if (BuildConfig.DEBUG) Timber.DebugTree() else ReportingTree(errorReporter))
        val workManager = WorkManager.getInstance(this)
        push.start(workManager)
        trackerSync.start(workManager)
    }
}
