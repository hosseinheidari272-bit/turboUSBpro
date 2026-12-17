package com.example.engine

import android.content.Context
import com.example.model.ConnectionMode
import com.example.model.VpnScenario
import com.example.monitor.ExternalVpnDetector
import com.example.monitor.TrafficSpeedMonitor
import com.example.monitor.UsbStateMonitor
import com.example.service.LocalPriorityVpnService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Process-wide singleton repository decoupled completely from MainActivity & ViewModel lifecycles.
 * MainActivity.onPause/onStop/onDestroy and ViewModel.onCleared() MUST NEVER stop services,
 * VPN, USB monitoring, or the proxy engine. Re-opening the Activity re-attaches seamlessly.
 */
object TurboUsbRuntimeRepository {

    private const val PREFS_NAME = "turbousb_prefs"
    private const val KEY_WHITELIST_PACKAGES = "whitelist_packages"
    private const val KEY_VPN_SCENARIO = "vpn_scenario"
    private const val ACTION_DEBOUNCE_MS = 500L

    val coordinator: TurboEngineCoordinator = TurboEngineCoordinator.instance
    val speedMonitor: TrafficSpeedMonitor = TrafficSpeedMonitor.instance
    val usbMonitor: UsbStateMonitor = UsbStateMonitor()
    val externalVpnDetector: ExternalVpnDetector = ExternalVpnDetector {
        LocalPriorityVpnService.isTunnelRunning
    }

    private val initialized = AtomicBoolean(false)
    private val lastActionTimestampMs = AtomicLong(0L)
    val transitionMutex = Mutex()

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _autoSwitchedNotice = MutableStateFlow(false)
    val autoSwitchedNotice: StateFlow<Boolean> = _autoSwitchedNotice.asStateFlow()

    @Volatile
    private var appContext: Context? = null

    fun createVpnShieldController(context: Context): VpnShieldController {
        val ctx = context.applicationContext
        return object : VpnShieldController {
            override fun activateShield(whitelistedPackages: List<String>) {
                LocalPriorityVpnService.start(ctx, whitelistedPackages)
            }

            override fun deactivateShield() {
                LocalPriorityVpnService.stop(ctx)
            }
        }
    }

    /**
     * Initializes process-wide monitors & restores saved preferences ONCE per process.
     * Crucially: never overwrites an active running connection when MainActivity is recreated!
     */
    fun ensureInitialized(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        if (!initialized.compareAndSet(false, true)) {
            refreshMonitors()
            return
        }

        val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val savedWhitelist = prefs.getStringSet(KEY_WHITELIST_PACKAGES, emptySet()).orEmpty()
        coordinator.updateWhitelist(savedWhitelist)

        // Only restore saved scenario if idle; never disturb an active tunnel
        if (coordinator.mode.value == ConnectionMode.IDLE) {
            val savedName = prefs.getString(KEY_VPN_SCENARIO, VpnScenario.LAPTOP_VPN.name)
            val savedScenario = runCatching {
                VpnScenario.valueOf(savedName ?: VpnScenario.LAPTOP_VPN.name)
            }.getOrDefault(VpnScenario.LAPTOP_VPN)
            coordinator.setVpnScenario(savedScenario, vpnController = null)
        }

        usbMonitor.start(ctx)
        externalVpnDetector.start(ctx)

        val vpnController = createVpnShieldController(ctx)
        appScope.launch {
            externalVpnDetector.externalVpnActive.collect { active ->
                val autoSwitched = coordinator.onExternalVpnStateChanged(active, vpnController)
                if (autoSwitched) {
                    prefs.edit().putString(KEY_VPN_SCENARIO, VpnScenario.PHONE_VPN.name).apply()
                    _autoSwitchedNotice.value = true
                } else if (!active) {
                    _autoSwitchedNotice.value = false
                }
            }
        }
    }

    fun refreshMonitors(): Boolean {
        usbMonitor.refresh()
        val extActive = externalVpnDetector.refresh()
        val ctx = appContext
        if (ctx != null) {
            val autoSwitched = coordinator.onExternalVpnStateChanged(
                extActive,
                createVpnShieldController(ctx),
            )
            if (autoSwitched) {
                ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_VPN_SCENARIO, VpnScenario.PHONE_VPN.name)
                    .apply()
                _autoSwitchedNotice.value = true
            }
        }
        return extActive
    }

    fun dismissAutoSwitchNotice() {
        _autoSwitchedNotice.value = false
    }

    fun markAutoSwitchNotice() {
        _autoSwitchedNotice.value = true
    }

    fun allowDebouncedAction(nowMs: Long = System.currentTimeMillis()): Boolean {
        val prev = lastActionTimestampMs.get()
        if (nowMs - prev < ACTION_DEBOUNCE_MS) return false
        return lastActionTimestampMs.compareAndSet(prev, nowMs)
    }

    suspend fun withTransitionLock(block: suspend () -> Unit) {
        transitionMutex.withLock {
            block()
        }
    }
}
