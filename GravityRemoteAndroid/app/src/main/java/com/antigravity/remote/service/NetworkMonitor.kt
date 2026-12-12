package com.antigravity.remote.service

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap

data class NetworkSnapshot(
    val isConnected: Boolean = true,
    val interfaceDescription: String = "在线",
    val changeToken: Int = 0
)

class NetworkMonitor(context: Context) {
    private val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val availableNetworks = ConcurrentHashMap<Network, NetworkCapabilities>()

    private val _snapshot = MutableStateFlow(readCurrentSnapshot())
    val snapshot: StateFlow<NetworkSnapshot> = _snapshot.asStateFlow()

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            try {
                cm.getNetworkCapabilities(network)?.let { caps ->
                    availableNetworks[network] = caps
                }
            } catch (_: Exception) {
            }
            refresh()
        }

        override fun onLost(network: Network) {
            availableNetworks.remove(network)
            refresh()
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            availableNetworks[network] = networkCapabilities
            refresh()
        }
    }

    init {
        try {
            cm.activeNetwork?.let { active ->
                cm.getNetworkCapabilities(active)?.let { caps ->
                    availableNetworks[active] = caps
                }
            }
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.registerNetworkCallback(request, callback)
        } catch (_: Exception) {
            try {
                cm.registerDefaultNetworkCallback(callback)
            } catch (_: Exception) {
                // 忽略特定裁剪系统注册失败
            }
        }
        refresh()
    }

    private fun refresh() {
        val next = readCurrentSnapshot()
        val prev = _snapshot.value
        if (prev.isConnected != next.isConnected || prev.interfaceDescription != next.interfaceDescription) {
            _snapshot.value = next.copy(changeToken = prev.changeToken + 1)
        }
    }

    private fun readCurrentSnapshot(): NetworkSnapshot {
        val active = try {
            cm.activeNetwork
        } catch (_: Exception) {
            null
        }
        val activeCaps = if (active != null) {
            try {
                cm.getNetworkCapabilities(active)?.also { availableNetworks[active] = it }
            } catch (_: Exception) {
                availableNetworks[active]
            }
        } else null

        val trackedCaps = availableNetworks.values.toList()
        val hasTransportOrInternet = { c: NetworkCapabilities ->
            c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) ||
                c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
                c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        }

        val isOnline = (activeCaps != null && hasTransportOrInternet(activeCaps)) ||
            trackedCaps.any(hasTransportOrInternet)

        val physicalDesc = resolvePhysicalTransportLabel(activeCaps)
            ?: trackedCaps.firstNotNullOfOrNull(::resolvePhysicalTransportLabel)

        val desc = when {
            !isOnline -> "无网络"
            physicalDesc != null -> physicalDesc
            else -> "已联网"
        }
        return NetworkSnapshot(isConnected = isOnline, interfaceDescription = desc)
    }

    private fun resolvePhysicalTransportLabel(caps: NetworkCapabilities?): String? {
        if (caps == null) return null
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "蜂窝网络"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "有线网络"
            else -> null
        }
    }

    fun release() {
        availableNetworks.clear()
        try {
            cm.unregisterNetworkCallback(callback)
        } catch (_: Exception) {
        }
    }
}
