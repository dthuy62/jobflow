package me.dthuy.jobflow.core.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/** Whether the device has a connection. Inject it where a feature checks before going online, so tests can fake it. */
fun interface NetworkMonitor {
    fun isOnline(): Boolean
}

/**
 * Reads the platform's active network. "Online" means it can reach the internet, not that it already has: Wi-Fi without
 * internet still counts, and the call that follows reports that failure itself.
 */
class ConnectivityNetworkMonitor @Inject constructor(@ApplicationContext private val context: Context) :
    NetworkMonitor {
    override fun isOnline(): Boolean {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val capabilities = connectivity?.getNetworkCapabilities(connectivity.activeNetwork)
        return capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }
}
