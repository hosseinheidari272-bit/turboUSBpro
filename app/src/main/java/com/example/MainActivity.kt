package com.example

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.model.AppLanguage
import com.example.model.ConnectionMode
import com.example.ui.screens.MainDashboardScreen
import com.example.ui.screens.PermissionGatewayScreen
import com.example.ui.strings.AppStrings
import com.example.ui.theme.TurboUsbProTheme
import com.example.util.PermissionManager
import com.example.util.WindowsCompanionExporter
import com.example.viewmodel.TurboUsbViewModel

/**
 * STRICT LIFECYCLE RULE:
 * MainActivity.onPause(), onStop(), and onDestroy() MUST NEVER stop TurboUsbForegroundService,
 * LocalPriorityVpnService, or HighSpeedProxyEngine. Pressing Back while connected cleanly
 * minimizes the task via moveTaskToBack(true) so the active connection & VPN stay 100% alive.
 */
class MainActivity : ComponentActivity() {

    private val pendingAutoWake = mutableStateOf<Triple<Long, String?, String?>?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        captureAutoWakeIntent(intent)

        setContent {
            val vm: TurboUsbViewModel = viewModel()
            val state by vm.uiState.collectAsStateWithLifecycle()
            val context = LocalContext.current
            val lifecycleOwner = LocalLifecycleOwner.current
            val wakeRequest = pendingAutoWake.value

            LaunchedEffect(wakeRequest) {
                if (wakeRequest != null) {
                    vm.handleUsbAutoStart(
                        modeName = wakeRequest.second,
                        scenarioName = wakeRequest.third,
                    )
                    pendingAutoWake.value = null
                }
            }

            val notificationLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission(),
            ) {
                vm.refreshSystemStatuses()
            }

            val vpnLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.StartActivityForResult(),
            ) { result ->
                vm.onVpnPrepareResult(result.resultCode == Activity.RESULT_OK)
            }

            val settingsLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.StartActivityForResult(),
            ) {
                vm.refreshSystemStatuses()
            }

            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) {
                        vm.refreshSystemStatuses()
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }

            val layoutDirection = if (state.language == AppLanguage.PERSIAN) {
                LayoutDirection.Rtl
            } else {
                LayoutDirection.Ltr
            }
            val mainStrings = AppStrings.mainFor(state.language)

            TurboUsbProTheme {
                CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
                    if (state.showPermissionGateway) {
                        // Back on Permission Gateway NEVER starts or stops any VPN/service!
                        BackHandler(enabled = true) {
                            if (state.canNavigateBackFromGateway) {
                                vm.completePermissionGateway()
                            } else {
                                moveTaskToBack(true)
                            }
                        }
                        PermissionGatewayScreen(
                            permissions = state.permissions,
                            strings = mainStrings,
                            onToggleLanguage = vm::toggleLanguage,
                            onRequestNotification = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    runCatching {
                                        notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    }.onFailure {
                                        vm.refreshSystemStatuses()
                                    }
                                } else {
                                    vm.refreshSystemStatuses()
                                }
                            },
                            onRequestVpnSpeedControl = {
                                val prepareIntent = vm.requestOptionalVpnConsent()
                                if (prepareIntent != null) {
                                    runCatching { vpnLauncher.launch(prepareIntent) }
                                }
                            },
                            onRequestBatteryUnrestricted = {
                                val intent = PermissionManager.createBatteryOptimizationIntent(context)
                                runCatching { settingsLauncher.launch(intent) }
                                    .onFailure { PermissionManager.safeStartActivity(context, intent) }
                            },
                            onOpenUsbTethering = {
                                PermissionManager.safeStartActivity(
                                    context,
                                    PermissionManager.createUsbTetheringSettingsIntent(context),
                                )
                            },
                            onOpenDeveloperOptions = {
                                PermissionManager.safeStartActivity(
                                    context,
                                    PermissionManager.createDeveloperOptionsIntent(context),
                                )
                            },
                            onEnterDashboard = vm::completePermissionGateway,
                        )
                    } else {
                        // CRITICAL FIX: Pressing Back on Main Dashboard while connected minimizes
                        // cleanly (moveTaskToBack) so Foreground Service & VPN stay 100% alive!
                        BackHandler(enabled = state.connectionMode != ConnectionMode.IDLE) {
                            moveTaskToBack(true)
                        }
                        MainDashboardScreen(
                            state = state,
                            onToggleLanguage = vm::toggleLanguage,
                            onOpenPermissions = vm::openPermissionGateway,
                            onSelectVpnScenario = vm::selectVpnScenario,
                            onDismissAutoSwitchNotice = vm::dismissAutoSwitchNotice,
                            onStartFairShare = vm::startFairShare,
                            onStartFullLaptop = {
                                val prepareIntent = vm.requestStartFullLaptop()
                                if (prepareIntent != null) {
                                    runCatching { vpnLauncher.launch(prepareIntent) }
                                }
                            },
                            onDisableAll = vm::disableAllAndRollback,
                            onToggleWhitelistPackage = vm::toggleWhitelistedPackage,
                            onOpenUsbTethering = {
                                PermissionManager.safeStartActivity(
                                    context,
                                    PermissionManager.createUsbTetheringSettingsIntent(context),
                                )
                            },
                            onOpenDataSaver = {
                                PermissionManager.safeStartActivity(
                                    context,
                                    PermissionManager.createDataSaverSettingsIntent(context),
                                )
                            },
                            onExportLaptopCompanion = {
                                vm.exportLaptopCompanion { exported ->
                                    val shareIntent = WindowsCompanionExporter.createShareIntent(
                                        uri = exported.shareUri,
                                        chooserTitle = mainStrings.shareBatchChooserTitle,
                                    )
                                    runCatching { context.startActivity(shareIntent) }
                                }
                            },
                            onClearFeedback = vm::clearFeedback,
                            onClearLogs = vm::clearDiagnosticLogs,
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        captureAutoWakeIntent(intent)
    }

    private fun captureAutoWakeIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_AUTO_START, false) == true) {
            pendingAutoWake.value = Triple(
                System.nanoTime(),
                intent.getStringExtra(EXTRA_AUTO_MODE),
                intent.getStringExtra(EXTRA_AUTO_SCENARIO),
            )
            intent.removeExtra(EXTRA_AUTO_START)
        }
    }

    companion object {
        const val EXTRA_AUTO_START = "turbo_autostart"
        const val EXTRA_AUTO_MODE = "turbo_mode"
        const val EXTRA_AUTO_SCENARIO = "turbo_scenario"
    }
}
