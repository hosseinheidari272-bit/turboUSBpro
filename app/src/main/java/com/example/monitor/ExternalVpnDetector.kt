package com.example.monitor

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.NetworkInterface

/**
 * Triple-layer third-party Phone VPN detector:
 * 1. Active network NetworkCapabilities.TRANSPORT_VPN
 * 2. ConnectivityManager.allNetworks scan for split-tunnel VPNs (v2rayNG, Hiddify, Nekobox, Proton, Warp)
 * 3. NetworkInterface scan for UP tun, ppp, wg, utun interfaces
 * Always excludes TurboUSB Pro's own LocalPriorityVpnService when running.
 */
class ExternalVpnDetector(
    private val isOwnShieldActive: () -> Boolean,
) {
    private val _externalVpnActive = MutableStateFlow(false)
    val externalVpnActive: StateFlow<Boolean> = _externalVpnActive.asStateFlow()

    private var connectivityManager: ConnectivityManager? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    fun start(context: Context) {
        if (networkCallback != null) return
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return
        connectivityManager = cm

        refresh()

        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_VPN)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                refresh()
            }

            override fun onLost(network: Network) {
                refresh()
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                refresh()
            }
        }
        networkCallback = callback
        runCatching { cm.registerNetworkCallback(request, callback) }
    }

    fun refresh(): Boolean {
        val cm = connectivityManager
        val vpnTransportPresent = cm?.let { hasVpnTransport(it) } ?: false
        val tunInterfacePresent = hasActiveVpnNetworkInterface()
        val externalActive = evaluateExternalVpnPresence(
            vpnTransportDetected = vpnTransportPresent,
            tunInterfaceDetected = tunInterfacePresent,
            ownShieldActive = isOwnShieldActive(),
        )
        _externalVpnActive.value = externalActive
        return externalActive
    }

    fun stop() {
        val cm = connectivityManager
        val cb = networkCallback
        if (cm != null && cb != null) {
            runCatching { cm.unregisterNetworkCallback(cb) }
        }
        networkCallback = null
        connectivityManager = null
    }

    private fun hasVpnTransport(cm: ConnectivityManager): Boolean {
        return runCatching {
            // Layer 1: active default network
            val activeCaps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
            if (activeCaps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true) {
                return true
            }
            // Layer 2: all networks (catches split-tunnel VPNs)
            @Suppress("DEPRECATION")
            cm.allNetworks.any { network ->
                cm.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
            }
        }.getOrDefault(false)
    }

    private fun hasActiveVpnNetworkInterface(): Boolean {
        return runCatching {
            val ifaces = NetworkInterface.getNetworkInterfaces() ?: return false
            while (ifaces.hasMoreElements()) {
                val iface = ifaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                if (isVpnInterfaceName(iface.name)) {
                    return true
                }
            }
            false
        }.getOrDefault(false)
    }

    companion object {
        fun isVpnInterfaceName(rawName: String?): Boolean {
            val name = rawName?.lowercase()?.trim() ?: return false
            return name.startsWith("tun") ||
                name.startsWith("ppp") ||
                name.startsWith("wg") ||
                name.startsWith("utun")
        }

        fun evaluateExternalVpnPresence(
            vpnTransportDetected: Boolean,
            ownShieldActive: Boolean,
            tunInterfaceDetected: Boolean = false,
        ): Boolean = (vpnTransportDetected || tunInterfaceDetected) && !ownShieldActive

        /**
         * Synchronous triple-layer check usable anywhere before touching Android's VPN slot.
         * Guarantees TurboUSB Pro NEVER calls VpnService.prepare() while a third-party VPN is active.
         */
        fun detectAnyActiveVpnNow(context: Context, ownShieldActive: Boolean = false): Boolean {
            if (ownShieldActive) return false
            val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val hasTransport = if (cm != null) {
                runCatching {
                    val activeCaps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
                    if (activeCaps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true) {
                        true
                    } else {
                        @Suppress("DEPRECATION")
                        cm.allNetworks.any { network ->
                            cm.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
                        }
                    }
                }.getOrDefault(false)
            } else {
                false
            }
            if (hasTransport) return true

            val hasTun = runCatching {
                val ifaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching false
                while (ifaces.hasMoreElements()) {
                    val iface = ifaces.nextElement()
                    if (!iface.isUp || iface.isLoopback) continue
                    if (isVpnInterfaceName(iface.name)) return@runCatching true
                }
                false
            }.getOrDefault(false)

            return evaluateExternalVpnPresence(
                vpnTransportDetected = hasTransport,
                ownShieldActive = ownShieldActive,
                tunInterfaceDetected = hasTun,
            )
        }
    }
}
