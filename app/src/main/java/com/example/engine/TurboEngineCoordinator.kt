package com.example.engine

import com.example.model.ConnectionMode
import com.example.model.ProxyTelemetry
import com.example.model.VpnScenario
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

interface VpnShieldController {
    fun activateShield(whitelistedPackages: List<String>)
    fun deactivateShield()
}

interface WakeLockController {
    fun acquire()
    fun release()
}

class TurboEngineCoordinator(
    val logBuffer: DiagnosticLogBuffer = DiagnosticLogBuffer(),
    proxyEngineOverride: HighSpeedProxyEngine? = null,
) {
    private val stateLock = Any()

    private val _mode = MutableStateFlow(ConnectionMode.IDLE)
    val mode: StateFlow<ConnectionMode> = _mode.asStateFlow()

    private val _vpnScenario = MutableStateFlow(VpnScenario.LAPTOP_VPN)
    val vpnScenario: StateFlow<VpnScenario> = _vpnScenario.asStateFlow()

    private val _externalPhoneVpnActive = MutableStateFlow(false)
    val externalPhoneVpnActive: StateFlow<Boolean> = _externalPhoneVpnActive.asStateFlow()

    private val _whitelistedPackages = MutableStateFlow<Set<String>>(emptySet())
    val whitelistedPackages: StateFlow<Set<String>> = _whitelistedPackages.asStateFlow()

    val proxyEngine: HighSpeedProxyEngine = proxyEngineOverride ?: HighSpeedProxyEngine(
        logBuffer = logBuffer,
        healthInfoProvider = {
            ProxyHealthInfo(
                version = HighSpeedProxyEngine.ENGINE_VERSION,
                mode = _mode.value.name,
                scenario = _vpnScenario.value.name,
                phoneVpn = _externalPhoneVpnActive.value,
            )
        },
    )

    val proxyTelemetry: StateFlow<ProxyTelemetry>
        get() = proxyEngine.telemetry

    /**
     * LocalPriorityVpnService is ONLY safe when the user is in LAPTOP_VPN (raw cellular)
     * and NO external third-party VPN is running on the phone.
     * In PHONE_VPN or DOUBLE_VPN, we NEVER launch LocalPriorityVpnService so Phone VPN #1 stays intact.
     */
    fun shouldActivateLocalPriorityShield(): Boolean {
        return _vpnScenario.value == VpnScenario.LAPTOP_VPN && !_externalPhoneVpnActive.value
    }

    /**
     * In FULL_LAPTOP mode OR DOUBLE_VPN mode, keep elevated I/O priority and PARTIAL_WAKE_LOCK
     * active so chained VPN-over-VPN or high-speed downloads never stall.
     */
    fun shouldElevateIoAndWakeLock(targetMode: ConnectionMode = _mode.value): Boolean {
        if (targetMode == ConnectionMode.IDLE) return false
        return targetMode == ConnectionMode.FULL_LAPTOP || _vpnScenario.value == VpnScenario.DOUBLE_VPN
    }

    fun setVpnScenario(
        scenario: VpnScenario,
        vpnController: VpnShieldController? = null,
        wakeLockController: WakeLockController? = null,
    ) = synchronized(stateLock) {
        if (scenario == VpnScenario.LAPTOP_VPN && _externalPhoneVpnActive.value) {
            // Never switch into LAPTOP_VPN while a third-party phone VPN is active
            return@synchronized
        }
        _vpnScenario.value = scenario
        proxyEngine.setChainedTunnelMode(scenario == VpnScenario.DOUBLE_VPN)
        logBuffer.add("VPN scenario selected: $scenario")

        val currentMode = _mode.value
        if (currentMode != ConnectionMode.IDLE) {
            if (shouldElevateIoAndWakeLock(currentMode)) {
                wakeLockController?.acquire()
            } else {
                wakeLockController?.release()
            }
        }

        if (currentMode == ConnectionMode.FULL_LAPTOP) {
            if (shouldActivateLocalPriorityShield()) {
                vpnController?.activateShield(_whitelistedPackages.value.toList())
            } else {
                vpnController?.deactivateShield()
                logBuffer.add("Phone VPN coexistence active ($scenario): local shield deactivated")
            }
        } else if (scenario != VpnScenario.LAPTOP_VPN) {
            vpnController?.deactivateShield()
        }
    }

    /**
     * Updates whether an external third-party VPN is currently running on the phone.
     * Returns true if Scenario 1 (LAPTOP_VPN) automatically switched to Scenario 2 (PHONE_VPN)
     * to protect the user's phone VPN. If the user already chose DOUBLE_VPN, it is preserved!
     */
    fun onExternalVpnStateChanged(
        isActive: Boolean,
        vpnController: VpnShieldController? = null,
    ): Boolean = synchronized(stateLock) {
        _externalPhoneVpnActive.value = isActive
        if (!isActive) return@synchronized false

        vpnController?.deactivateShield()
        val autoSwitched = _vpnScenario.value == VpnScenario.LAPTOP_VPN
        if (autoSwitched) {
            _vpnScenario.value = VpnScenario.PHONE_VPN
            proxyEngine.setChainedTunnelMode(false)
            logBuffer.add("Detected third-party phone VPN: auto-switched to PHONE_VPN scenario")
        }
        autoSwitched
    }

    fun startFairShare(
        vpnController: VpnShieldController? = null,
        wakeLockController: WakeLockController? = null,
    ) = synchronized(stateLock) {
        if (_mode.value == ConnectionMode.IDLE) {
            proxyEngine.resetSessionCounters()
        }
        vpnController?.deactivateShield()
        proxyEngine.setChainedTunnelMode(_vpnScenario.value == VpnScenario.DOUBLE_VPN)
        proxyEngine.setConnectionMode(ConnectionMode.FAIR_SHARE)
        if (shouldElevateIoAndWakeLock(ConnectionMode.FAIR_SHARE)) {
            wakeLockController?.acquire()
        } else {
            wakeLockController?.release()
        }
        if (!proxyEngine.telemetry.value.isRunning) {
            proxyEngine.start()
        }
        _mode.value = ConnectionMode.FAIR_SHARE
        logBuffer.add("Mode switched to FAIR_SHARE (scenario=${_vpnScenario.value}, adaptive boost ready)")
    }

    fun startFullLaptop(
        whitelist: Set<String> = _whitelistedPackages.value,
        vpnController: VpnShieldController? = null,
        wakeLockController: WakeLockController? = null,
    ) = synchronized(stateLock) {
        if (_mode.value == ConnectionMode.IDLE) {
            proxyEngine.resetSessionCounters()
        }
        _whitelistedPackages.value = whitelist
        proxyEngine.setChainedTunnelMode(_vpnScenario.value == VpnScenario.DOUBLE_VPN)
        proxyEngine.setConnectionMode(ConnectionMode.FULL_LAPTOP)
        if (!proxyEngine.telemetry.value.isRunning) {
            proxyEngine.start()
        }
        wakeLockController?.acquire()
        if (shouldActivateLocalPriorityShield()) {
            vpnController?.activateShield(whitelist.toList())
            logBuffer.add("Mode switched to FULL_LAPTOP with local priority shield (whitelisted=${whitelist.size})")
        } else {
            vpnController?.deactivateShield()
            logBuffer.add("Mode switched to FULL_LAPTOP (${_vpnScenario.value}: local shield skipped)")
        }
        _mode.value = ConnectionMode.FULL_LAPTOP
    }

    fun updateWhitelist(packages: Set<String>) = synchronized(stateLock) {
        _whitelistedPackages.value = packages
    }

    fun onVpnRevoked() = synchronized(stateLock) {
        if (_mode.value == ConnectionMode.FULL_LAPTOP && shouldActivateLocalPriorityShield()) {
            logBuffer.add("Priority shield revoked by system; keeping proxy active in FAIR_SHARE")
            proxyEngine.setConnectionMode(ConnectionMode.FAIR_SHARE)
            _mode.value = ConnectionMode.FAIR_SHARE
        }
    }

    fun disableAllAndRollback(
        vpnController: VpnShieldController? = null,
        wakeLockController: WakeLockController? = null,
    ) = synchronized(stateLock) {
        vpnController?.deactivateShield()
        proxyEngine.setConnectionMode(ConnectionMode.IDLE)
        proxyEngine.stop()
        wakeLockController?.release()
        _mode.value = ConnectionMode.IDLE
        logBuffer.add("Safe disable executed: full rollback complete")
    }

    companion object {
        val instance: TurboEngineCoordinator by lazy { TurboEngineCoordinator() }
    }
}
