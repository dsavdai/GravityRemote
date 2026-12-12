package com.antigravity.remote.service

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import com.antigravity.remote.model.DiscoveredHost
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * 局域网 mDNS / Bonjour 自动发现服务（监听 _antigravity._tcp.），对应 iOS BonjourDiscoveryService
 */
class NsdDiscoveryService(
    context: Context,
    private val scope: CoroutineScope
) {
    private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private val stateLock = Any()
    private var multicastLock: WifiManager.MulticastLock? = null

    private val _discoveredHosts = MutableStateFlow<List<DiscoveredHost>>(emptyList())
    val discoveredHosts: StateFlow<List<DiscoveredHost>> = _discoveredHosts.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var scanSessionId: Long = 0L
    private val resolveExecutor = Executors.newSingleThreadExecutor()
    private val infoCallbacks = ConcurrentHashMap<String, Any>()

    // API < 34 串行化 resolveService，避免并发触发 FAILURE_ALREADY_ACTIVE
    private val legacyResolveQueue = ArrayDeque<Pair<Long, NsdServiceInfo>>()
    private var legacyResolving = false

    private fun isCurrentSession(sessionId: Long): Boolean =
        synchronized(stateLock) { scanSessionId == sessionId }

    fun startScanning() {
        stopScanning()
        val mgr = nsdManager ?: run {
            _lastError.value = "当前设备不支持局域网 mDNS 发现，请改用手动配置"
            return
        }
        _discoveredHosts.value = emptyList()
        _lastError.value = null

        val mySession = synchronized(stateLock) {
            scanSessionId += 1
            val sid = scanSessionId
            try {
                multicastLock = wifiManager?.createMulticastLock("antigravity_mdns")?.apply {
                    setReferenceCounted(false)
                    acquire()
                }
            } catch (_: Exception) {
                multicastLock = null
            }
            sid
        }
        _isScanning.value = true

        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {
                if (!isCurrentSession(mySession)) return
                _isScanning.value = true
            }

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (!isCurrentSession(mySession)) return
                if (serviceInfo.serviceType.contains("_antigravity._tcp")) {
                    resolveService(mgr, serviceInfo, mySession)
                }
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                if (!isCurrentSession(mySession)) return
                removeDiscoveredByName(serviceInfo.serviceName, mySession)
            }

            override fun onDiscoveryStopped(serviceType: String) {
                finishSessionIfCurrent(mySession)
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                _lastError.value = "局域网扫描启动失败（错误码 $errorCode），请检查 Wi-Fi 或改用手动配置"
                finishSessionIfCurrent(mySession)
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                finishSessionIfCurrent(mySession)
            }
        }

        synchronized(stateLock) {
            if (scanSessionId != mySession) return
            discoveryListener = listener
        }
        try {
            mgr.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (e: Exception) {
            _lastError.value = e.message ?: "无法启动局域网扫描，请改用手动配置"
            finishSessionIfCurrent(mySession)
        }
    }

    private fun finishSessionIfCurrent(sessionId: Long) {
        val shouldClean = synchronized(stateLock) {
            if (scanSessionId != sessionId) return@synchronized false
            discoveryListener = null
            releaseMulticastLockLocked()
            true
        }
        if (shouldClean) {
            _isScanning.value = false
        }
    }

    fun stopScanning() {
        val mgr = nsdManager
        val listener = synchronized(stateLock) {
            scanSessionId += 1
            val l = discoveryListener
            discoveryListener = null
            legacyResolveQueue.clear()
            legacyResolving = false
            releaseMulticastLockLocked()
            l
        }
        if (mgr != null && listener != null) {
            try {
                mgr.stopServiceDiscovery(listener)
            } catch (_: Exception) {
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && mgr != null) {
            val snapshot = infoCallbacks.entries.toList()
            infoCallbacks.clear()
            snapshot.forEach { (_, cb) ->
                try {
                    @Suppress("UNCHECKED_CAST")
                    mgr.unregisterServiceInfoCallback(cb as NsdManager.ServiceInfoCallback)
                } catch (_: Exception) {
                }
            }
        } else {
            infoCallbacks.clear()
        }
        _isScanning.value = false
    }

    private fun releaseMulticastLockLocked() {
        try {
            if (multicastLock?.isHeld == true) {
                multicastLock?.release()
            }
        } catch (_: Exception) {
        }
        multicastLock = null
    }

    private fun removeDiscoveredByName(serviceName: String, sessionId: Long) {
        scope.launch(Dispatchers.Main) {
            if (!isCurrentSession(sessionId)) return@launch
            _discoveredHosts.value = _discoveredHosts.value.filterNot {
                it.name == serviceName
            }
        }
    }

    private fun resolveService(mgr: NsdManager, serviceInfo: NsdServiceInfo, sessionId: Long) {
        if (!isCurrentSession(sessionId)) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val targetName = serviceInfo.serviceName
            val cb = object : NsdManager.ServiceInfoCallback {
                override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                    infoCallbacks.remove(targetName, this)
                }

                override fun onServiceUpdated(resolved: NsdServiceInfo) {
                    if (!isCurrentSession(sessionId)) return
                    handleResolved(resolved, sessionId)
                }

                override fun onServiceLost() {
                    infoCallbacks.remove(targetName, this)
                    if (!isCurrentSession(sessionId)) return
                    removeDiscoveredByName(targetName, sessionId)
                }

                override fun onServiceInfoCallbackUnregistered() {
                    infoCallbacks.remove(targetName, this)
                }
            }
            val prev = infoCallbacks.put(targetName, cb)
            if (prev != null) {
                try {
                    @Suppress("UNCHECKED_CAST")
                    mgr.unregisterServiceInfoCallback(prev as NsdManager.ServiceInfoCallback)
                } catch (_: Exception) {
                }
            }
            try {
                mgr.registerServiceInfoCallback(serviceInfo, resolveExecutor, cb)
            } catch (_: Exception) {
                infoCallbacks.remove(targetName, cb)
            }
        } else {
            synchronized(stateLock) {
                if (scanSessionId != sessionId) return
                legacyResolveQueue.addLast(sessionId to serviceInfo)
                if (!legacyResolving) {
                    legacyResolving = true
                    drainNextLegacyResolveLocked(mgr)
                }
            }
        }
    }

    private fun drainNextLegacyResolveLocked(mgr: NsdManager) {
        val nextPair = legacyResolveQueue.removeFirstOrNull()
        if (nextPair == null) {
            legacyResolving = false
            return
        }
        val (itemSession, next) = nextPair
        if (itemSession != scanSessionId) {
            drainNextLegacyResolveLocked(mgr)
            return
        }
        try {
            @Suppress("DEPRECATION")
            mgr.resolveService(next, object : NsdManager.ResolveListener {
                override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                    synchronized(stateLock) { drainNextLegacyResolveLocked(mgr) }
                }

                override fun onServiceResolved(resolved: NsdServiceInfo) {
                    if (isCurrentSession(itemSession)) {
                        handleResolved(resolved, itemSession)
                    }
                    synchronized(stateLock) { drainNextLegacyResolveLocked(mgr) }
                }
            })
        } catch (_: Exception) {
            drainNextLegacyResolveLocked(mgr)
        }
    }

    private fun handleResolved(info: NsdServiceInfo, sessionId: Long) {
        if (!isCurrentSession(sessionId)) return
        val attrs = info.attributes
        val version = attrs["version"]?.toString(Charsets.UTF_8)
        val lanTxt = attrs["lan"]?.toString(Charsets.UTF_8)
        val tsTxt = attrs["ts"]?.toString(Charsets.UTF_8)

        val port = if (info.port > 0) info.port else 8765
        val resolvedAddr: String? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            selectBestAddress(info.hostAddresses, lanTxt)
        } else {
            @Suppress("DEPRECATION")
            val single = info.host
            selectBestAddress(listOfNotNull(single), lanTxt)
        }

        val finalHost = resolvedAddr ?: lanTxt
        if (finalHost.isNullOrBlank()) return

        val tsAddress = if (!tsTxt.isNullOrBlank()) "http://$tsTxt:$port" else null
        val item = DiscoveredHost(
            id = "$finalHost:$port",
            name = info.serviceName,
            host = finalHost,
            port = port,
            version = version,
            tailscaleAddress = tsAddress
        )
        scope.launch(Dispatchers.Main) {
            if (!isCurrentSession(sessionId)) return@launch
            val cur = _discoveredHosts.value.toMutableList()
            val idx = cur.indexOfFirst { it.id == item.id || it.name == item.name }
            if (idx >= 0) cur[idx] = item else cur.add(item)
            _discoveredHosts.value = cur
        }
    }

    private fun selectBestAddress(addresses: List<InetAddress>, txtLan: String?): String? {
        val v4 = addresses.filterIsInstance<Inet4Address>()
            .mapNotNull { it.hostAddress }
            .firstOrNull { !it.startsWith("169.254.") && !it.startsWith("127.") }
        if (!v4.isNullOrBlank()) return v4
        if (!txtLan.isNullOrBlank()) return txtLan
        val first = addresses.firstOrNull()?.hostAddress?.substringBefore('%') ?: return null
        return if (first.contains(':')) "[$first]" else first
    }

    companion object {
        private const val SERVICE_TYPE = "_antigravity._tcp."
    }
}
