package eu.kanade.tachiyomi.util.system

import android.content.Context
import android.net.ConnectivityManager.NetworkCallback
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow

data class NetworkState(
    val isConnected: Boolean,
    val isValidated: Boolean,
    val isWifi: Boolean,
) {
    val isOnline: Boolean = isConnected && isValidated
}

/**
 * Reads the current network state defensively. Connectivity can change while a screen is being
 * composed, and a restricted device can reject a connectivity query; neither case should crash UI.
 */
fun Context.activeNetworkState(): NetworkState {
    return runCatching {
        val manager = connectivityManager
        val activeNetwork = manager.activeNetwork
        val capabilities = activeNetwork?.let(manager::getNetworkCapabilities)
        val connected =
            activeNetwork != null &&
                capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        val validated = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        val isWifi = capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        NetworkState(
            isConnected = connected,
            isValidated = validated,
            isWifi = isWifi,
        )
    }.getOrDefault(NetworkState(isConnected = false, isValidated = false, isWifi = false))
}

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
fun Context.networkStateFlow() = callbackFlow {
    // Emit a snapshot even if callback registration is unavailable on this device.
    trySend(activeNetworkState())

    val manager = runCatching { connectivityManager }.getOrNull()
    if (manager == null) {
        awaitClose { }
        return@callbackFlow
    }

    val networkCallback = object : NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            trySend(activeNetworkState())
        }

        override fun onLost(network: Network) {
            trySend(activeNetworkState())
        }

        override fun onUnavailable() {
            trySend(activeNetworkState())
        }
    }

    val registered = runCatching {
        manager.registerDefaultNetworkCallback(networkCallback)
    }.isSuccess

    awaitClose {
        if (registered) {
            runCatching { manager.unregisterNetworkCallback(networkCallback) }
        }
    }
}
