package com.antigravity.remote.model

import kotlinx.serialization.Serializable
import java.net.URI
import java.util.UUID

sealed interface ConnectionHealth {
    data object Idle : ConnectionHealth
    data object Connecting : ConnectionHealth
    data class Connected(val latencyMs: Int? = null) : ConnectionHealth
    data class Reconnecting(val attempt: Int) : ConnectionHealth
    data class Offline(val reason: String) : ConnectionHealth

    val label: String
        get() = when (this) {
            is Idle -> "未连接"
            is Connecting -> "连接中"
            is Connected -> if (latencyMs != null) "已连接 · $latencyMs 毫秒" else "已连接"
            is Reconnecting -> "重连中 ($attempt)"
            is Offline -> "已断开"
        }

    val isConnected: Boolean
        get() = this is Connected
}

data class ProbeEndpoint(
    val url: String,
    val isRemote: Boolean
)

@Serializable
data class HostProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val baseURLString: String,
    val remoteURLString: String? = null,
    val useTLS: Boolean = false,
    val lastConnectedEpochMs: Long? = null,
    val isBonjourDiscovered: Boolean = false,
    val deviceSubtitle: String = "桌面主机"
) {
    val normalizedBaseUrl: String?
        get() = normalize(baseURLString, defaultHTTPS = useTLS)

    val normalizedRemoteUrl: String?
        get() = remoteURLString?.let { normalizeRemote(it) }

    val tokenKeychainAccount: String
        get() = "host.token.$id"

    /** 供局域网/外网并发竞速探测的端点集合（包含无显式协议外网地址的反向协议兜底） */
    fun probeEndpoints(): List<ProbeEndpoint> {
        val list = mutableListOf<ProbeEndpoint>()
        val seen = mutableSetOf<String>()

        fun appendUnique(url: String?, isRemote: Boolean) {
            if (url.isNullOrBlank()) return
            val key = url.lowercase()
            if (seen.add(key)) {
                list.add(ProbeEndpoint(url = url, isRemote = isRemote))
            }
        }

        appendUnique(normalizedBaseUrl, isRemote = false)
        val primaryRemote = normalizedRemoteUrl
        appendUnique(primaryRemote, isRemote = true)

        val rawRemote = remoteURLString?.trim().orEmpty()
        if (rawRemote.isNotEmpty() &&
            !rawRemote.startsWith("http://", ignoreCase = true) &&
            !rawRemote.startsWith("https://", ignoreCase = true) &&
            primaryRemote != null
        ) {
            val flipped = if (primaryRemote.startsWith("https://")) {
                "http://" + primaryRemote.removePrefix("https://")
            } else {
                "https://" + primaryRemote.removePrefix("http://")
            }
            appendUnique(flipped, isRemote = true)
        }
        return list
    }

    companion object {
        /**
         * 智能外网地址协议推断：
         * - IPv4（如 Tailscale 100.x.x.x、公网 IP:端口）或带非 443 显式端口默认 http://
         * - 纯域名无端口或 :443 默认 https://（适配 Cloudflare Tunnel / Tailscale Funnel / Nginx 反代）
         */
        fun normalizeRemote(raw: String): String? {
            val trimmed = raw.trim().trimEnd('/')
            if (trimmed.isEmpty()) return null
            if (trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true)
            ) {
                return validateUri(trimmed)
            }

            val hostPart = trimmed.substringBefore('/')
            val colonIdx = hostPart.lastIndexOf(':')
            val bareHost: String
            val explicitPort: Int?
            if (colonIdx > 0 && !hostPart.contains(']')) {
                bareHost = hostPart.substring(0, colonIdx)
                explicitPort = hostPart.substring(colonIdx + 1).toIntOrNull()
            } else {
                bareHost = hostPart
                explicitPort = null
            }

            val isIPv4 = isIPv4Address(bareHost)
            val preferHTTPS = if (explicitPort != null) {
                explicitPort == 443
            } else {
                !isIPv4 && bareHost.contains('.')
            }
            val candidate = (if (preferHTTPS) "https://" else "http://") + trimmed
            return validateUri(candidate)
        }

        fun normalize(raw: String, defaultHTTPS: Boolean): String? {
            val trimmed = raw.trim().trimEnd('/')
            if (trimmed.isEmpty()) return null
            val candidate = if (trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true)
            ) {
                trimmed
            } else {
                (if (defaultHTTPS) "https://" else "http://") + trimmed
            }
            return validateUri(candidate)
        }

        private fun validateUri(raw: String): String? {
            return try {
                val uri = URI(raw)
                if (uri.scheme.isNullOrBlank() || uri.host.isNullOrBlank()) null else raw
            } catch (_: Exception) {
                null
            }
        }

        private fun isIPv4Address(s: String): Boolean {
            val parts = s.split('.')
            if (parts.size != 4) return false
            return parts.all { part ->
                val n = part.toIntOrNull() ?: return@all false
                n in 0..255
            }
        }
    }
}

data class DiscoveredHost(
    val id: String,
    val name: String,
    val host: String,
    val port: Int,
    val version: String? = null,
    val tailscaleAddress: String? = null
) {
    val addressString: String
        get() = "http://$host:$port"
}
