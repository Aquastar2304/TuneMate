package com.tunemate.app.core.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The app's one view of connectivity (F-087, F-075): [online] is true while the default network
 * has internet access that Android has validated. Registered once by AppContainer; screens and
 * the playback service read [online] instead of registering their own callbacks.
 */
class NetworkMonitor(context: Context) {
    private val connectivity: ConnectivityManager? = context.applicationContext.getSystemService(ConnectivityManager::class.java)
    private val _online = MutableStateFlow(readNow())
    val online: StateFlow<Boolean> = _online.asStateFlow()
    private var started = false

    /** The current answer, read straight from the system (for callers off the main thread). */
    fun isOnlineNow(): Boolean = readNow()

    /** Starts listening; [onAvailable] runs whenever a default network appears (any thread). */
    fun start(onAvailable: () -> Unit) {
        val cm = connectivity ?: return
        if (started) return
        started = true
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                onAvailable()
            }

            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                _online.value = usable(caps)
            }

            override fun onLost(network: Network) {
                _online.value = false
                _online.value = readNow()
            }
        }
        try {
            cm.registerDefaultNetworkCallback(callback)
        } catch (_: RuntimeException) {
            // SecurityException on some OEM builds, or the per-app callback limit: keep the
            // value read at start; the API calls still report offline errors themselves.
            started = false
        }
    }

    private fun readNow(): Boolean {
        val cm = connectivity ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return usable(caps)
    }

    private fun usable(caps: NetworkCapabilities): Boolean =
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
}
