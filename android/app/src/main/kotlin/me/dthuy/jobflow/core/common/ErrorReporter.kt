package me.dthuy.jobflow.core.common

import android.util.Log
import javax.inject.Inject
import timber.log.Timber

/**
 * Where errors that mean a bug go in release builds. Bind a Crashlytics implementation in `di/ErrorReportingModule.kt`
 * to receive them as non-fatal reports; until then they reach logcat only.
 */
fun interface ErrorReporter {
    fun report(error: Throwable, message: String?)
}

class LogcatErrorReporter @Inject constructor() : ErrorReporter {
    override fun report(error: Throwable, message: String?) {
        Log.e("JobFlow", message, error)
    }
}

/**
 * The release builds' Timber tree: an error logged with its exception (as [unexpected] does) goes to [reporter];
 * everything else is dropped, so nothing sensitive is written to logcat.
 */
class ReportingTree(private val reporter: ErrorReporter) : Timber.Tree() {
    override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
        if (priority >= Log.ERROR && t != null) reporter.report(t, message)
    }
}
