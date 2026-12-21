package com.lateinlabs.pocketdrive.data.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.lateinlabs.pocketdrive.data.local.DownloadQuality
import com.lateinlabs.pocketdrive.data.local.ServerConfig
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

enum class NetworkProfile {
    UNMETERED_WIFI,
    CELLULAR_OR_METERED,
    DATA_SAVER_ACTIVE,
    OFFLINE
}

data class NetworkStatusSnapshot(
    val profile: NetworkProfile = NetworkProfile.UNMETERED_WIFI,
    val isMetered: Boolean = false,
    val isDataSaverOn: Boolean = false,
    val isRoaming: Boolean = false,
    val isConnected: Boolean = true,
    val displayLabel: String = "Wi-Fi (Unmetered)",
    val detailLabel: String = "Full-speed connection detected"
)

object NetworkQualityManager {

    fun currentNetworkStatus(context: Context): NetworkStatusSnapshot {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return NetworkStatusSnapshot(
                profile = NetworkProfile.UNMETERED_WIFI,
                isConnected = true,
                displayLabel = "Network unavailable",
                detailLabel = "Using default quality"
            )

        val activeNetwork = cm.activeNetwork
            ?: return NetworkStatusSnapshot(
                profile = NetworkProfile.OFFLINE,
                isMetered = false,
                isDataSaverOn = isSystemDataSaverEnabled(cm),
                isRoaming = false,
                isConnected = false,
                displayLabel = "Offline",
                detailLabel = "Showing cached & local vault files"
            )

        val caps = cm.getNetworkCapabilities(activeNetwork)
        val hasInternet = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) ?: false
        if (!hasInternet) {
            return NetworkStatusSnapshot(
                profile = NetworkProfile.OFFLINE,
                isMetered = false,
                isDataSaverOn = isSystemDataSaverEnabled(cm),
                isRoaming = false,
                isConnected = false,
                displayLabel = "Offline",
                detailLabel = "No active internet route"
            )
        }

        val isDataSaverOn = isSystemDataSaverEnabled(cm)
        val isWifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        val isEthernet = caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        val isCellular = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
        val isNotMetered = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        val isMetered = cm.isActiveNetworkMetered || !isNotMetered
        val isRoaming = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING)

        return when {
            isDataSaverOn -> NetworkStatusSnapshot(
                profile = NetworkProfile.DATA_SAVER_ACTIVE,
                isMetered = true,
                isDataSaverOn = true,
                isRoaming = isRoaming,
                isConnected = true,
                displayLabel = "Android Data Saver on",
                detailLabel = if (isCellular) "Mobile data restricted" else "Metered network saving data"
            )
            isRoaming -> NetworkStatusSnapshot(
                profile = NetworkProfile.CELLULAR_OR_METERED,
                isMetered = true,
                isDataSaverOn = false,
                isRoaming = true,
                isConnected = true,
                displayLabel = "Roaming cellular",
                detailLabel = "Reducing download sizes to save data"
            )
            (isWifi || isEthernet) && !isMetered -> NetworkStatusSnapshot(
                profile = NetworkProfile.UNMETERED_WIFI,
                isMetered = false,
                isDataSaverOn = false,
                isRoaming = false,
                isConnected = true,
                displayLabel = if (isEthernet) "Ethernet (Unmetered)" else "Wi-Fi (Unmetered)",
                detailLabel = "High-bandwidth link detected"
            )
            else -> NetworkStatusSnapshot(
                profile = NetworkProfile.CELLULAR_OR_METERED,
                isMetered = true,
                isDataSaverOn = false,
                isRoaming = false,
                isConnected = true,
                displayLabel = if (isCellular) "Mobile data" else "Metered Wi-Fi",
                detailLabel = "Adaptive download sizing active"
            )
        }
    }

    fun observeNetworkStatus(context: Context): Flow<NetworkStatusSnapshot> = callbackFlow {
        val appContext = context.applicationContext
        trySend(currentNetworkStatus(appContext))

        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        if (cm == null) {
            awaitClose { }
            return@callbackFlow
        }

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                trySend(currentNetworkStatus(appContext))
            }

            override fun onLost(network: Network) {
                trySend(currentNetworkStatus(appContext))
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                trySend(currentNetworkStatus(appContext))
            }
        }

        val registered = runCatching {
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.registerNetworkCallback(request, callback)
        }.isSuccess

        awaitClose {
            if (registered) {
                runCatching { cm.unregisterNetworkCallback(callback) }
            }
        }
    }.distinctUntilChanged()

    /**
     * Picks the smartest download quality based on the current network condition,
     * roaming status, Android Data Saver mode, and the user's Wi-Fi/mobile preferences.
     */
    fun resolveDownloadQuality(config: ServerConfig, snapshot: NetworkStatusSnapshot): DownloadQuality {
        if (config.respectSystemDataSaver && snapshot.isDataSaverOn) {
            return DownloadQuality.LOW
        }
        if (config.respectSystemDataSaver && snapshot.isRoaming) {
            return minQuality(config.downloadQualityMetered, DownloadQuality.LOW)
        }
        return when (snapshot.profile) {
            NetworkProfile.UNMETERED_WIFI -> config.downloadQualityWifi
            NetworkProfile.CELLULAR_OR_METERED -> config.downloadQualityMetered
            NetworkProfile.DATA_SAVER_ACTIVE -> if (config.respectSystemDataSaver) {
                DownloadQuality.LOW
            } else {
                config.downloadQualityMetered
            }
            NetworkProfile.OFFLINE -> config.downloadQualityMetered
        }
    }

    private fun minQuality(a: DownloadQuality, b: DownloadQuality): DownloadQuality {
        // Enum order: ORIGINAL (0) -> HIGH (1) -> MEDIUM (2) -> LOW (3)
        return if (a.ordinal >= b.ordinal) a else b
    }

    private fun isSystemDataSaverEnabled(cm: ConnectivityManager): Boolean {
        return runCatching {
            cm.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
        }.getOrDefault(false)
    }
}
