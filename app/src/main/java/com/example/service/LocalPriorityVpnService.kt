package com.example.service

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.IpPrefix
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import com.example.engine.TurboEngineCoordinator
import com.example.monitor.ExternalVpnDetector
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.FileInputStream
import java.io.IOException
import java.net.InetAddress

class LocalPriorityVpnService : VpnService() {

    private var vpnScope: CoroutineScope? = null
    private var drainJob: Job? = null
    private var tunInterface: ParcelFileDescriptor? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopTunnel()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                val externalVpnRunning = ExternalVpnDetector.detectAnyActiveVpnNow(
                    context = applicationContext,
                    ownShieldActive = isTunnelRunning,
                )
                // Ironclad guard: NEVER establish TUN if Mode 2/3 or ANY third-party phone VPN is active!
                if (externalVpnRunning || !TurboEngineCoordinator.instance.shouldActivateLocalPriorityShield()) {
                    TurboEngineCoordinator.instance.logBuffer.add(
                        "Priority Shield launch blocked: third-party Phone VPN or Mode 2/3 active",
                    )
                    stopTunnel()
                    stopSelf()
                    return START_NOT_STICKY
                }
                val whitelist = intent.getStringArrayListExtra(EXTRA_WHITELIST_PACKAGES).orEmpty()
                startTunnel(whitelist)
            }
        }
        return START_STICKY
    }

    private fun startTunnel(whitelistedPackages: List<String>) {
        stopTunnel()
        activeService = this

        val builder = Builder()
            .setSession("TurboUSB Pro Priority Shield")
            .addAddress(TUN_IPV4_ADDRESS, TUN_IPV4_PREFIX)
            .addRoute("0.0.0.0", 0)
            .addRoute("::", 0)
            .setMtu(TUN_MTU)
            .allowBypass()

        // On Android 13+ (API 33+), explicitly exclude loopback & local USB/LAN subnets
        // so ADB loopback (127.0.0.0/8) and USB tethering subnets NEVER get blackholed!
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            EXCLUDED_SUBNETS.forEach { (addr, prefixLen) ->
                runCatching {
                    builder.excludeRoute(IpPrefix(InetAddress.getByName(addr), prefixLen))
                }
            }
        }

        // Critical: TurboUSB Pro's own upstream sockets bypass the TUN completely
        // and ride directly on raw cellular hardware speed.
        runCatching { builder.addDisallowedApplication(packageName) }

        whitelistedPackages.distinct().forEach { pkg ->
            if (pkg != packageName) {
                try {
                    builder.addDisallowedApplication(pkg)
                } catch (_: PackageManager.NameNotFoundException) {
                    // Ignore uninstalled packages safely
                }
            }
        }

        val pfd = try {
            builder.establish()
        } catch (ex: Exception) {
            TurboEngineCoordinator.instance.logBuffer.add("VPN establish error: ${ex.message}")
            null
        }

        if (pfd == null) {
            TurboEngineCoordinator.instance.onVpnRevoked()
            stopSelf()
            return
        }

        tunInterface = pfd
        isTunnelRunning = true
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        vpnScope = scope
        drainJob = scope.launch {
            val buffer = ByteArray(DRAIN_BUFFER_BYTES)
            try {
                FileInputStream(pfd.fileDescriptor).use { input ->
                    while (isActive) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        // Packets from non-whitelisted background apps are safely dropped locally
                    }
                }
            } catch (_: IOException) {
                // Closed cleanly during rollback
            }
        }
        TurboEngineCoordinator.instance.logBuffer.add(
            "Priority Shield TUN active (allowBypass + excluded LAN/loopback + ${whitelistedPackages.size} apps)",
        )
    }

    private fun stopTunnel() {
        isTunnelRunning = false
        drainJob?.cancel()
        drainJob = null
        vpnScope?.cancel()
        vpnScope = null
        runCatching { tunInterface?.close() }
        tunInterface = null
        if (activeService === this) {
            activeService = null
        }
    }

    override fun onRevoke() {
        stopTunnel()
        TurboEngineCoordinator.instance.onVpnRevoked()
        stopSelf()
        super.onRevoke()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Intentionally do NOT stop tunnel when user swipes/minimizes app task!
    }

    override fun onDestroy() {
        stopTunnel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.example.action.VPN_START"
        const val ACTION_STOP = "com.example.action.VPN_STOP"
        const val EXTRA_WHITELIST_PACKAGES = "extra_whitelist_packages"

        private const val TUN_IPV4_ADDRESS = "10.215.0.1"
        private const val TUN_IPV4_PREFIX = 30
        private const val TUN_MTU = 1500
        private const val DRAIN_BUFFER_BYTES = 32_768

        private val EXCLUDED_SUBNETS = listOf(
            "127.0.0.0" to 8,
            "192.168.0.0" to 16,
            "10.0.0.0" to 8,
            "172.16.0.0" to 12,
        )

        @Volatile
        var isTunnelRunning: Boolean = false
            private set

        @Volatile
        private var activeService: LocalPriorityVpnService? = null

        fun start(context: Context, whitelistedPackages: List<String>) {
            if (!TurboEngineCoordinator.instance.shouldActivateLocalPriorityShield()) return
            if (ExternalVpnDetector.detectAnyActiveVpnNow(context, ownShieldActive = isTunnelRunning)) {
                TurboEngineCoordinator.instance.logBuffer.add(
                    "Priority Shield start() skipped: third-party phone VPN is active",
                )
                return
            }
            val intent = Intent(context, LocalPriorityVpnService::class.java).apply {
                action = ACTION_START
                putStringArrayListExtra(EXTRA_WHITELIST_PACKAGES, ArrayList(whitelistedPackages))
            }
            runCatching { context.startService(intent) }
        }

        fun stop(context: Context) {
            activeService?.let { service ->
                service.stopTunnel()
                service.stopSelf()
            }
            if (isTunnelRunning) {
                val intent = Intent(context, LocalPriorityVpnService::class.java).apply {
                    action = ACTION_STOP
                }
                runCatching { context.startService(intent) }
            }
        }
    }
}
