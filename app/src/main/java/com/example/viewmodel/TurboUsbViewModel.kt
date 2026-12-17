package com.example.viewmodel

import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.engine.TurboUsbRuntimeRepository
import com.example.model.AppLanguage
import com.example.model.ConnectionMode
import com.example.model.TurboUsbUiState
import com.example.model.VpnScenario
import com.example.service.TurboUsbForegroundService
import com.example.util.ExportedScriptResult
import com.example.util.PermissionManager
import com.example.util.WindowsCompanionExporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class TurboUsbViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = application.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val repo = TurboUsbRuntimeRepository
    private val coordinator = repo.coordinator
    private val speedMonitor = repo.speedMonitor
    private val usbMonitor = repo.usbMonitor
    private val externalVpnDetector = repo.externalVpnDetector
    private val vpnShieldController = repo.createVpnShieldController(application)

    private val _language = MutableStateFlow(loadSavedLanguage())
    private val _gatewayCompleted = MutableStateFlow(
        prefs.getBoolean(KEY_GATEWAY_COMPLETED, false) || coordinator.mode.value != ConnectionMode.IDLE,
    )
    private val _showGateway = MutableStateFlow(!_gatewayCompleted.value)
    private val _permissions = MutableStateFlow(PermissionManager.checkPermissions(application))
    private val _installedApps = MutableStateFlow<List<com.example.model.InstalledAppInfo>>(emptyList())
    private val _statusFeedback = MutableStateFlow<String?>(null)
    private val _pendingFullLaptopAfterVpn = MutableStateFlow(false)

    init {
        repo.ensureInitialized(application)
        loadInstalledApps()
    }

    private val coreMetaFlow = combine(
        _language,
        _showGateway,
        _gatewayCompleted,
        _permissions,
        _installedApps,
    ) { lang, showGateway, gatewayCompleted, perms, apps ->
        MetaSlice(lang, showGateway, gatewayCompleted, perms, apps)
    }

    private val scenarioMetaFlow = combine(
        coordinator.vpnScenario,
        coordinator.externalPhoneVpnActive,
        repo.autoSwitchedNotice,
        _statusFeedback,
    ) { scenario, extVpn, autoNotice, feedback ->
        ScenarioSlice(scenario, extVpn, autoNotice, feedback)
    }

    private val engineFlow = combine(
        coordinator.mode,
        usbMonitor.status,
        speedMonitor.snapshot,
        coordinator.proxyTelemetry,
        coordinator.whitelistedPackages,
    ) { mode, usb, speed, telemetry, whitelist ->
        EngineSlice(mode, usb, speed, telemetry, whitelist)
    }

    val uiState: StateFlow<TurboUsbUiState> = combine(
        coreMetaFlow,
        scenarioMetaFlow,
        engineFlow,
        coordinator.logBuffer.logs,
    ) { meta, scenarioSlice, engine, logs ->
        TurboUsbUiState(
            language = meta.language,
            showPermissionGateway = meta.showGateway,
            canNavigateBackFromGateway = meta.gatewayCompleted,
            permissions = meta.permissions,
            vpnScenario = scenarioSlice.scenario,
            externalPhoneVpnActive = scenarioSlice.externalVpnActive,
            autoSwitchedToPhoneVpnNotice = scenarioSlice.autoNotice,
            connectionMode = engine.mode,
            usbStatus = engine.usbStatus,
            speedSnapshot = engine.speedSnapshot,
            proxyTelemetry = engine.proxyTelemetry,
            installedApps = meta.installedApps,
            whitelistedPackages = engine.whitelist,
            diagnosticLogs = logs,
            statusFeedback = scenarioSlice.feedback,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = TurboUsbUiState(
            language = _language.value,
            showPermissionGateway = _showGateway.value,
            canNavigateBackFromGateway = _gatewayCompleted.value,
            permissions = _permissions.value,
            vpnScenario = coordinator.vpnScenario.value,
            connectionMode = coordinator.mode.value,
        ),
    )

    fun refreshSystemStatuses() {
        val ctx = getApplication<Application>()
        _permissions.value = PermissionManager.checkPermissions(ctx)
        repo.refreshMonitors()
    }

    fun selectVpnScenario(scenario: VpnScenario) {
        viewModelScope.launch {
            repo.withTransitionLock {
                if (scenario == VpnScenario.LAPTOP_VPN && externalVpnDetector.refresh()) {
                    coordinator.onExternalVpnStateChanged(true, vpnShieldController)
                    repo.markAutoSwitchNotice()
                    _statusFeedback.value = if (_language.value == AppLanguage.PERSIAN) {
                        "فیلترشکن گوشی هم‌اکنون روشن است؛ برای قطع نشدن آن از حالت «فقط روی گوشی» یا «روی هر دو» استفاده کنید."
                    } else {
                        "A phone VPN is active right now; use Phone VPN or Double-VPN mode so it stays connected."
                    }
                    return@withTransitionLock
                }
                repo.dismissAutoSwitchNotice()
                prefs.edit().putString(KEY_VPN_SCENARIO, scenario.name).apply()
                coordinator.setVpnScenario(scenario, vpnShieldController)
                TurboUsbForegroundService.refreshScenario(getApplication())
            }
        }
    }

    fun dismissAutoSwitchNotice() {
        repo.dismissAutoSwitchNotice()
    }

    fun toggleLanguage() {
        val next = if (_language.value == AppLanguage.PERSIAN) AppLanguage.ENGLISH else AppLanguage.PERSIAN
        _language.value = next
        prefs.edit().putString(KEY_LANGUAGE, next.name).apply()
        TurboUsbForegroundService.updateLanguage(getApplication(), next)
    }

    fun completePermissionGateway() {
        prefs.edit().putBoolean(KEY_GATEWAY_COMPLETED, true).apply()
        _gatewayCompleted.value = true
        _showGateway.value = false
    }

    fun openPermissionGateway() {
        refreshSystemStatuses()
        _showGateway.value = true
    }

    fun startFairShare() {
        if (!repo.allowDebouncedAction()) return
        viewModelScope.launch {
            repo.withTransitionLock {
                val ctx = getApplication<Application>()
                _pendingFullLaptopAfterVpn.value = false
                speedMonitor.startTracking(coordinator.proxyTelemetry)
                TurboUsbForegroundService.startFairShare(ctx, _language.value)
            }
        }
    }

    /**
     * PdaNet/Tetrd-style USB Auto-Wake triggered by Windows companion over ADB.
     * Starts the local USB TCP+UDP proxy immediately without EVER calling VpnService.prepare()
     * or disconnecting an active phone VPN!
     */
    fun handleUsbAutoStart(modeName: String?, scenarioName: String?) {
        viewModelScope.launch {
            repo.withTransitionLock {
                val ctx = getApplication<Application>()
                completePermissionGateway()
                _pendingFullLaptopAfterVpn.value = false

                val extActive = externalVpnDetector.refresh()
                val requestedScenario = runCatching {
                    scenarioName?.let { VpnScenario.valueOf(it.uppercase()) }
                }.getOrNull()

                val safeScenario = when {
                    requestedScenario == VpnScenario.DOUBLE_VPN -> VpnScenario.DOUBLE_VPN
                    requestedScenario == VpnScenario.PHONE_VPN -> VpnScenario.PHONE_VPN
                    extActive -> if (coordinator.vpnScenario.value == VpnScenario.DOUBLE_VPN) {
                        VpnScenario.DOUBLE_VPN
                    } else {
                        VpnScenario.PHONE_VPN
                    }
                    else -> coordinator.vpnScenario.value
                }
                coordinator.setVpnScenario(safeScenario, vpnShieldController)
                prefs.edit().putString(KEY_VPN_SCENARIO, safeScenario.name).apply()

                val requestedMode = runCatching {
                    modeName?.let { ConnectionMode.valueOf(it.uppercase()) }
                }.getOrNull() ?: ConnectionMode.FAIR_SHARE

                speedMonitor.startTracking(coordinator.proxyTelemetry)
                coordinator.logBuffer.add("USB Auto-Wake received from laptop (mode=$requestedMode, scenario=$safeScenario)")

                if (requestedMode == ConnectionMode.FULL_LAPTOP && !coordinator.shouldActivateLocalPriorityShield()) {
                    TurboUsbForegroundService.startFullLaptop(
                        context = ctx,
                        whitelist = coordinator.whitelistedPackages.value,
                        language = _language.value,
                    )
                } else {
                    TurboUsbForegroundService.startFairShare(ctx, _language.value)
                }
            }
        }
    }

    /**
     * Optional manual button on Permission Gateway: refuses to call VpnService.prepare()
     * if any phone VPN is currently active so the user's VPN is NEVER disconnected!
     */
    fun requestOptionalVpnConsent(): Intent? {
        val ctx = getApplication<Application>()
        val extActive = externalVpnDetector.refresh()
        if (extActive) {
            _statusFeedback.value = if (_language.value == AppLanguage.PERSIAN) {
                "فیلترشکن گوشی شما الان روشن است؛ نیازی به این مجوز نیست و هیچ تغییری روی VPN گوشی داده نشد ✅"
            } else {
                "Your phone VPN is currently active — this optional permission was skipped so your VPN stays connected."
            }
            return null
        }
        _pendingFullLaptopAfterVpn.value = false
        val intent = PermissionManager.prepareVpnIntentSafely(ctx)
        refreshSystemStatuses()
        return intent
    }

    /**
     * Returns a VpnService.prepare Intent ONLY when Scenario 1 (LAPTOP_VPN) is active
     * with NO third-party phone VPN and VPN consent hasn't been granted yet; otherwise starts immediately.
     * NEVER touches VpnService.prepare() or LocalPriorityVpnService during Mode 2, Mode 3, or when any phone VPN is active!
     */
    fun requestStartFullLaptop(): Intent? {
        if (!repo.allowDebouncedAction()) return null
        val ctx = getApplication<Application>()
        val extActive = externalVpnDetector.refresh()
        if (extActive) {
            val autoSwitched = coordinator.onExternalVpnStateChanged(true, vpnShieldController)
            if (autoSwitched) {
                repo.markAutoSwitchNotice()
            }
        }

        if (!extActive && coordinator.shouldActivateLocalPriorityShield()) {
            val prepareIntent = PermissionManager.prepareVpnIntentSafely(ctx)
            if (prepareIntent != null) {
                _pendingFullLaptopAfterVpn.value = true
                return prepareIntent
            }
        }

        _pendingFullLaptopAfterVpn.value = false
        viewModelScope.launch {
            repo.withTransitionLock {
                speedMonitor.startTracking(coordinator.proxyTelemetry)
                TurboUsbForegroundService.startFullLaptop(
                    context = ctx,
                    whitelist = coordinator.whitelistedPackages.value,
                    language = _language.value,
                )
            }
        }
        return null
    }

    fun onVpnPrepareResult(granted: Boolean) {
        val ctx = getApplication<Application>()
        if (granted) {
            PermissionManager.recordVpnConsent(ctx, true)
        }
        refreshSystemStatuses()
        // CRITICAL: Only start LocalPriorityVpnService if user explicitly clicked Full Laptop Connect
        // AND still qualifies for local shield (Mode 1 + NO third-party phone VPN).
        if (granted && _pendingFullLaptopAfterVpn.value && !externalVpnDetector.refresh() && coordinator.shouldActivateLocalPriorityShield()) {
            _pendingFullLaptopAfterVpn.value = false
            viewModelScope.launch {
                repo.withTransitionLock {
                    speedMonitor.startTracking(coordinator.proxyTelemetry)
                    TurboUsbForegroundService.startFullLaptop(
                        context = ctx,
                        whitelist = coordinator.whitelistedPackages.value,
                        language = _language.value,
                    )
                }
            }
        } else {
            _pendingFullLaptopAfterVpn.value = false
        }
    }

    fun disableAllAndRollback() {
        if (!repo.allowDebouncedAction()) return
        viewModelScope.launch {
            repo.withTransitionLock {
                val ctx = getApplication<Application>()
                _pendingFullLaptopAfterVpn.value = false
                speedMonitor.stopTracking()
                TurboUsbForegroundService.disableAll(ctx)
                coordinator.disableAllAndRollback(vpnShieldController)
                _statusFeedback.value = if (_language.value == AppLanguage.PERSIAN) {
                    "تمام محدودیت‌ها برداشته شد و اینترنت گوشی به حالت عادی برگشت."
                } else {
                    "All limits cleared and normal phone internet restored."
                }
            }
        }
    }

    fun toggleWhitelistedPackage(packageName: String) {
        val updated = coordinator.whitelistedPackages.value.toMutableSet()
        if (!updated.add(packageName)) {
            updated.remove(packageName)
        }
        coordinator.updateWhitelist(updated)
        prefs.edit().putStringSet(KEY_WHITELIST_PACKAGES, updated).apply()

        if (coordinator.mode.value == ConnectionMode.FULL_LAPTOP) {
            TurboUsbForegroundService.startFullLaptop(
                context = getApplication(),
                whitelist = updated,
                language = _language.value,
            )
        }
    }

    fun exportLaptopCompanion(onReady: (ExportedScriptResult) -> Unit) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                WindowsCompanionExporter.exportAndPrepareShare(getApplication())
            }
            _statusFeedback.value = if (_language.value == AppLanguage.PERSIAN) {
                if (result.savedToDownloads) {
                    "فایل TurboUSB_Laptop.bat در پوشه Downloads ذخیره شد."
                } else {
                    "فایل TurboUSB_Laptop.bat آماده اشتراک‌گذاری با لپ‌تاپ است."
                }
            } else {
                if (result.savedToDownloads) {
                    "Saved TurboUSB_Laptop.bat to Downloads."
                } else {
                    "TurboUSB_Laptop.bat is ready to share with your laptop."
                }
            }
            onReady(result)
        }
    }

    fun clearFeedback() {
        _statusFeedback.value = null
    }

    fun clearDiagnosticLogs() {
        coordinator.logBuffer.clear()
    }

    private fun loadInstalledApps() {
        viewModelScope.launch(Dispatchers.IO) {
            val apps = PermissionManager.loadLaunchableApps(getApplication())
            _installedApps.value = apps
        }
    }

    private fun loadSavedLanguage(): AppLanguage {
        val saved = prefs.getString(KEY_LANGUAGE, AppLanguage.PERSIAN.name)
        return runCatching { AppLanguage.valueOf(saved ?: AppLanguage.PERSIAN.name) }
            .getOrDefault(AppLanguage.PERSIAN)
    }

    /**
     * STRICT LIFECYCLE DECOUPLING:
     * ViewModel.onCleared() MUST NEVER stop TurboUsbForegroundService, LocalPriorityVpnService,
     * HighSpeedProxyEngine, UsbStateMonitor, or ExternalVpnDetector!
     * All active services & monitors live in TurboUsbRuntimeRepository until explicit Disable.
     */
    override fun onCleared() {
        super.onCleared()
    }

    private data class MetaSlice(
        val language: AppLanguage,
        val showGateway: Boolean,
        val gatewayCompleted: Boolean,
        val permissions: com.example.model.PermissionStatus,
        val installedApps: List<com.example.model.InstalledAppInfo>,
    )

    private data class ScenarioSlice(
        val scenario: VpnScenario,
        val externalVpnActive: Boolean,
        val autoNotice: Boolean,
        val feedback: String?,
    )

    private data class EngineSlice(
        val mode: ConnectionMode,
        val usbStatus: com.example.model.UsbConnectionStatus,
        val speedSnapshot: com.example.model.SpeedSnapshot,
        val proxyTelemetry: com.example.model.ProxyTelemetry,
        val whitelist: Set<String>,
    )

    companion object {
        private const val PREFS_NAME = "turbousb_prefs"
        private const val KEY_LANGUAGE = "app_language"
        private const val KEY_GATEWAY_COMPLETED = "gateway_completed"
        private const val KEY_WHITELIST_PACKAGES = "whitelist_packages"
        private const val KEY_VPN_SCENARIO = "vpn_scenario"
    }
}
