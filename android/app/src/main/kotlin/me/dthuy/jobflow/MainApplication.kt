package me.dthuy.jobflow

import android.app.Application
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import me.dthuy.jobflow.core.common.ErrorReporter
import me.dthuy.jobflow.core.common.ReportingTree
import me.dthuy.jobflow.domain.auth.AuthenticationService
import timber.log.Timber

@HiltAndroidApp
class MainApplication : Application() {
    // Created at start, so the session is read from the device before any screen asks for it.
    @Inject
    lateinit var authentication: AuthenticationService

    @Inject
    lateinit var errorReporter: ErrorReporter

    override fun onCreate() {
        super.onCreate()
        // Debug builds log everything and rethrow unexpected errors; release builds only report them.
        Timber.plant(if (BuildConfig.DEBUG) Timber.DebugTree() else ReportingTree(errorReporter))
    }
}
