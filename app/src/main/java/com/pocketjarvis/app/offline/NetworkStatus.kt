package com.pocketjarvis.app.offline

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Lightweight online/offline state. Uses the system connectivity service and
 * never assumes a connection based on the user's words.
 */
class NetworkStatus(context: Context) {
    private val appContext = context.applicationContext
    private val connectivity = appContext.getSystemService(ConnectivityManager::class.java)

    private val _online = MutableStateFlow(false)
    val online: StateFlow<Boolean> = _online.asStateFlow()

    private var started = false

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            if (network == connectivity.activeNetwork) {
                _online.value = connectivity.getNetworkCapabilities(network)?.let(::hasInternet) ?: false
            }
        }

        override fun onLost(network: Network) {
            if (network == connectivity.activeNetwork) _online.value = false
        }

        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            if (network == connectivity.activeNetwork) _online.value = hasInternet(capabilities)
        }
    }

    fun start() {
        if (started) return
        started = true
        refresh()
        runCatching { connectivity.registerDefaultNetworkCallback(callback) }
    }

    fun stop() {
        if (!started) return
        started = false
        runCatching { connectivity.unregisterNetworkCallback(callback) }
    }

    fun refresh(): Boolean {
        val network = connectivity.activeNetwork ?: run { _online.value = false; return false }
        val capabilities = connectivity.getNetworkCapabilities(network) ?: run { _online.value = false; return false }
        _online.value = hasInternet(capabilities)
        return _online.value
    }

    fun isOnline(): Boolean = refresh()

    private fun hasInternet(capabilities: NetworkCapabilities): Boolean =
        capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED)
}