package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.AppLanguage
import com.example.model.ConnectionMode
import com.example.model.InstalledAppInfo
import com.example.model.SpeedGear
import com.example.model.TurboUsbUiState
import com.example.model.VpnScenario
import com.example.ui.components.SpeedGraphCard
import com.example.ui.components.TechnicalDrawerSheet
import com.example.ui.strings.AppStrings
import com.example.ui.strings.MainUiStrings
import com.example.ui.theme.CalmEmerald
import com.example.ui.theme.CrimsonReset
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.SkyBlue
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TurboIcons
import com.example.ui.theme.WarmAmber

@Composable
fun MainDashboardScreen(
    state: TurboUsbUiState,
    onToggleLanguage: () -> Unit,
    onOpenPermissions: () -> Unit,
    onSelectVpnScenario: (VpnScenario) -> Unit,
    onDismissAutoSwitchNotice: () -> Unit,
    onStartFairShare: () -> Unit,
    onStartFullLaptop: () -> Unit,
    onDisableAll: () -> Unit,
    onToggleWhitelistPackage: (String) -> Unit,
    onOpenUsbTethering: () -> Unit,
    onOpenDataSaver: () -> Unit,
    onExportLaptopCompanion: () -> Unit,
    onClearFeedback: () -> Unit,
    onClearLogs: () -> Unit,
) {
    val strings = AppStrings.mainFor(state.language)
    val techStrings = AppStrings.technicalFor(state.language)
    val haptics = LocalHapticFeedback.current
    val snackbarHostState = remember { SnackbarHostState() }

    var showWhitelistPicker by remember { mutableStateOf(false) }
    var whitelistSearchQuery by remember { mutableStateOf("") }
    var showLaptopCompanion by remember { mutableStateOf(false) }
    var showTechnicalDrawer by remember { mutableStateOf(false) }

    BackHandler(enabled = showTechnicalDrawer || showWhitelistPicker || showLaptopCompanion) {
        when {
            showTechnicalDrawer -> showTechnicalDrawer = false
            showWhitelistPicker -> showWhitelistPicker = false
            showLaptopCompanion -> showLaptopCompanion = false
        }
    }

    LaunchedEffect(state.statusFeedback) {
        val msg = state.statusFeedback
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            onClearFeedback()
        }
    }

    Scaffold(
        containerColor = ObsidianCanvas,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = {
            SafeDisableBottomBar(
                isActive = state.connectionMode != ConnectionMode.IDLE,
                strings = strings,
                onDisableAll = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onDisableAll()
                },
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(ObsidianCanvas, Color(0xFF0C1220), ObsidianCanvas),
                    ),
                )
                .padding(innerPadding),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    modifier = Modifier.widthIn(max = 640.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    // Top Bar + Live USB & Phone VPN Status Pills
                    DashboardTopBar(
                        strings = strings,
                        usbConnected = state.usbStatus.connected,
                        externalPhoneVpnActive = state.externalPhoneVpnActive,
                        allCorePermissionsGranted = state.permissions.allCoreGranted,
                        onToggleLanguage = onToggleLanguage,
                        onOpenPermissions = onOpenPermissions,
                        onOpenTechnicalDrawer = { showTechnicalDrawer = true },
                    )

                    // Calm 1-Line Auto-Switch Banner if Phone VPN was detected
                    AnimatedVisibility(visible = state.autoSwitchedToPhoneVpnNotice) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = CalmEmerald.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, CalmEmerald.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("auto_switch_vpn_banner"),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = TurboIcons.VpnLock,
                                    contentDescription = null,
                                    tint = CalmEmerald,
                                    modifier = Modifier.size(20.dp),
                                )
                                Text(
                                    text = strings.autoSwitchVpnNotice,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextPrimary,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(
                                    onClick = onDismissAutoSwitchNotice,
                                    modifier = Modifier.size(28.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = null,
                                        tint = TextSecondary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    }

                    // Hero Live Telemetry Card
                    SpeedGraphCard(
                        snapshot = state.speedSnapshot,
                        mode = state.connectionMode,
                        activeStreams = state.proxyTelemetry.activeConnections,
                        strings = strings,
                    )

                    // Live Demand-Adaptive 4-Gear Speed Boost Strip
                    AnimatedVisibility(visible = state.connectionMode != ConnectionMode.IDLE) {
                        AdaptiveGearStrip(
                            gear = state.proxyTelemetry.speedGear,
                            language = state.language,
                            activeUdpSessions = state.proxyTelemetry.activeUdpSessions,
                        )
                    }

                    // 3-Scenario Selector: Laptop VPN / Phone VPN / Double VPN
                    VpnScenarioSelectorCard(
                        selectedScenario = state.vpnScenario,
                        externalPhoneVpnActive = state.externalPhoneVpnActive,
                        strings = strings,
                        onSelectScenario = { scenario ->
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectVpnScenario(scenario)
                        },
                        onOpenUsbTethering = onOpenUsbTethering,
                    )

                    // Mode 1: Fair Share
                    ModeCard(
                        title = strings.fairShareTitle,
                        description = strings.fairShareDesc,
                        icon = TurboIcons.WifiTethering,
                        accentColor = SkyBlue,
                        isActive = state.connectionMode == ConnectionMode.FAIR_SHARE,
                        actionLabel = if (state.connectionMode == ConnectionMode.FAIR_SHARE) {
                            strings.fairShareActiveBtn
                        } else {
                            strings.fairShareStartBtn
                        },
                        buttonTestTag = "fair_share_button",
                        onAction = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onStartFairShare()
                        },
                    )

                    // Mode 2: Full Laptop Priority
                    val isPhoneVpnCoexistence = state.vpnScenario != VpnScenario.LAPTOP_VPN ||
                        state.externalPhoneVpnActive
                    ModeCard(
                        title = strings.fullLaptopTitle,
                        description = strings.fullLaptopDesc,
                        icon = TurboIcons.Rocket,
                        accentColor = WarmAmber,
                        isActive = state.connectionMode == ConnectionMode.FULL_LAPTOP,
                        actionLabel = if (state.connectionMode == ConnectionMode.FULL_LAPTOP) {
                            strings.fullLaptopActiveBtn
                        } else {
                            strings.fullLaptopStartBtn
                        },
                        buttonTestTag = "full_laptop_button",
                        onAction = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onStartFullLaptop()
                        },
                        extraContent = {
                            if (isPhoneVpnCoexistence) {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = ObsidianElevated,
                                    border = BorderStroke(1.dp, WarmAmber.copy(alpha = 0.35f)),
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = strings.dataSaverHelper,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextSecondary,
                                        )
                                        OutlinedButton(
                                            onClick = onOpenDataSaver,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(48.dp)
                                                .testTag("data_saver_button"),
                                            shape = RoundedCornerShape(12.dp),
                                            border = BorderStroke(1.dp, WarmAmber.copy(alpha = 0.6f)),
                                        ) {
                                            Icon(
                                                imageVector = TurboIcons.DataSaver,
                                                contentDescription = null,
                                                tint = WarmAmber,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Spacer(modifier = Modifier.size(8.dp))
                                            Text(
                                                text = strings.dataSaverBtn,
                                                style = MaterialTheme.typography.labelLarge,
                                                color = TextPrimary,
                                            )
                                        }
                                    }
                                }
                            } else {
                                WhitelistPickerSection(
                                    expanded = showWhitelistPicker,
                                    onToggleExpand = { showWhitelistPicker = !showWhitelistPicker },
                                    query = whitelistSearchQuery,
                                    onQueryChange = { whitelistSearchQuery = it },
                                    installedApps = state.installedApps,
                                    selectedPackages = state.whitelistedPackages,
                                    onTogglePackage = onToggleWhitelistPackage,
                                    strings = strings,
                                )
                            }
                        },
                    )

                    // 1-Click Windows Laptop Companion Card
                    WindowsCompanionCard(
                        expanded = showLaptopCompanion,
                        onToggleExpand = { showLaptopCompanion = !showLaptopCompanion },
                        strings = strings,
                        onOpenUsbTethering = onOpenUsbTethering,
                        onExportBatch = onExportLaptopCompanion,
                    )

                    Spacer(modifier = Modifier.height(6.dp))
                }
            }
        }
    }

    if (showTechnicalDrawer) {
        TechnicalDrawerSheet(
            telemetry = state.proxyTelemetry,
            logs = state.diagnosticLogs,
            strings = techStrings,
            onClearLogs = onClearLogs,
            onDismiss = { showTechnicalDrawer = false },
        )
    }
}

@Composable
private fun VpnScenarioSelectorCard(
    selectedScenario: VpnScenario,
    externalPhoneVpnActive: Boolean,
    strings: MainUiStrings,
    onSelectScenario: (VpnScenario) -> Unit,
    onOpenUsbTethering: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("vpn_scenario_selector"),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = ObsidianSurface),
        border = BorderStroke(1.dp, ObsidianBorder),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = strings.scenarioSelectorTitle,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = TextPrimary,
            )

            // Scenario 1: Laptop VPN Only
            ScenarioOptionTile(
                selected = selectedScenario == VpnScenario.LAPTOP_VPN,
                accentColor = CalmEmerald,
                icon = TurboIcons.Laptop,
                title = strings.scenarioLaptopTitle,
                subtitle = strings.scenarioLaptopSubtitle,
                testTag = "scenario_laptop_option",
                onClick = { onSelectScenario(VpnScenario.LAPTOP_VPN) },
                footerAction = if (selectedScenario == VpnScenario.LAPTOP_VPN && !externalPhoneVpnActive) {
                    {
                        OutlinedButton(
                            onClick = onOpenUsbTethering,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("scenario_raw_usb_tether_button"),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, CalmEmerald.copy(alpha = 0.55f)),
                        ) {
                            Icon(
                                imageVector = TurboIcons.Usb,
                                contentDescription = null,
                                tint = CalmEmerald,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.size(8.dp))
                            Text(
                                text = strings.scenarioLaptopTetherBtn,
                                style = MaterialTheme.typography.labelLarge,
                                color = TextPrimary,
                            )
                        }
                    }
                } else null,
            )

            // Scenario 2: Phone VPN Only
            ScenarioOptionTile(
                selected = selectedScenario == VpnScenario.PHONE_VPN,
                accentColor = SkyBlue,
                icon = TurboIcons.PhoneAndroid,
                title = strings.scenarioPhoneTitle,
                subtitle = strings.scenarioPhoneSubtitle,
                testTag = "scenario_phone_option",
                onClick = { onSelectScenario(VpnScenario.PHONE_VPN) },
            )

            // Scenario 3: Double VPN (Phone + Laptop)
            ScenarioOptionTile(
                selected = selectedScenario == VpnScenario.DOUBLE_VPN,
                accentColor = ElectricViolet,
                icon = TurboIcons.Layers,
                title = strings.scenarioDoubleTitle,
                subtitle = strings.scenarioDoubleSubtitle,
                testTag = "scenario_double_option",
                onClick = { onSelectScenario(VpnScenario.DOUBLE_VPN) },
                footerAction = if (selectedScenario == VpnScenario.DOUBLE_VPN) {
                    {
                        val badgeColor = if (externalPhoneVpnActive) CalmEmerald else ElectricViolet
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = badgeColor.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.4f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("double_vpn_status_badge"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = TurboIcons.VpnLock,
                                    contentDescription = null,
                                    tint = badgeColor,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = if (externalPhoneVpnActive) {
                                        strings.scenarioDoubleReadyBadge
                                    } else {
                                        strings.scenarioDoubleWaitingBadge
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextPrimary,
                                )
                            }
                        }
                    }
                } else null,
            )
        }
    }
}

@Composable
private fun ScenarioOptionTile(
    selected: Boolean,
    accentColor: Color,
    icon: ImageVector,
    title: String,
    subtitle: String,
    testTag: String,
    onClick: () -> Unit,
    footerAction: (@Composable () -> Unit)? = null,
) {
    val borderColor by animateColorAsState(
        targetValue = if (selected) accentColor else ObsidianBorder,
        label = "ScenarioBorder",
    )
    val bgColor by animateColorAsState(
        targetValue = if (selected) accentColor.copy(alpha = 0.11f) else ObsidianElevated,
        label = "ScenarioBg",
    )

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = bgColor,
        border = BorderStroke(width = if (selected) 1.5.dp else 1.dp, color = borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag(testTag),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = if (selected) TurboIcons.RadioChecked else TurboIcons.RadioUnchecked,
                    contentDescription = null,
                    tint = if (selected) accentColor else TextMuted,
                    modifier = Modifier.size(20.dp),
                )
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (selected) accentColor else TextSecondary,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = TextPrimary,
                    modifier = Modifier.weight(1f),
                )
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
            )
            footerAction?.invoke()
        }
    }
}

@Composable
private fun DashboardTopBar(
    strings: MainUiStrings,
    usbConnected: Boolean,
    externalPhoneVpnActive: Boolean,
    allCorePermissionsGranted: Boolean,
    onToggleLanguage: () -> Unit,
    onOpenPermissions: () -> Unit,
    onOpenTechnicalDrawer: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = TurboIcons.Bolt,
                    contentDescription = null,
                    tint = CalmEmerald,
                    modifier = Modifier.size(24.dp),
                )
                Text(
                    text = strings.appTitle,
                    style = MaterialTheme.typography.titleLarge,
                    color = TextPrimary,
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Surface(
                    onClick = onToggleLanguage,
                    shape = RoundedCornerShape(10.dp),
                    color = ObsidianElevated,
                    border = BorderStroke(1.dp, ObsidianBorder),
                    modifier = Modifier
                        .height(40.dp)
                        .testTag("language_toggle_button"),
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = strings.languageToggleLabel,
                            style = MaterialTheme.typography.labelLarge,
                            color = SkyBlue,
                        )
                    }
                }

                IconButton(
                    onClick = onOpenPermissions,
                    modifier = Modifier.testTag("open_permissions_button"),
                ) {
                    Icon(
                        imageVector = TurboIcons.Shield,
                        contentDescription = strings.permissionsBadgeDesc,
                        tint = if (allCorePermissionsGranted) CalmEmerald else WarmAmber,
                    )
                }

                IconButton(
                    onClick = onOpenTechnicalDrawer,
                    modifier = Modifier.testTag("open_technical_drawer_button"),
                ) {
                    Icon(
                        imageVector = TurboIcons.Tune,
                        contentDescription = strings.technicalDrawerDesc,
                        tint = TextSecondary,
                    )
                }
            }
        }

        // Live USB Cable & Phone VPN Status Pills
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val usbAccent = if (usbConnected) CalmEmerald else TextSecondary
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (usbConnected) CalmEmerald.copy(alpha = 0.14f) else ObsidianSurface,
                border = BorderStroke(
                    width = 1.dp,
                    color = if (usbConnected) CalmEmerald.copy(alpha = 0.45f) else ObsidianBorder,
                ),
                modifier = Modifier
                    .weight(1f)
                    .testTag("usb_status_pill"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Icon(
                        imageVector = if (usbConnected) TurboIcons.Usb else TurboIcons.UsbOff,
                        contentDescription = null,
                        tint = usbAccent,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = if (usbConnected) strings.usbConnected else strings.usbDisconnected,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (usbConnected) CalmEmerald else TextPrimary,
                        maxLines = 1,
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (externalPhoneVpnActive) SkyBlue.copy(alpha = 0.14f) else ObsidianSurface,
                border = BorderStroke(
                    width = 1.dp,
                    color = if (externalPhoneVpnActive) SkyBlue.copy(alpha = 0.45f) else ObsidianBorder,
                ),
                modifier = Modifier
                    .weight(1f)
                    .testTag("phone_vpn_status_pill"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Icon(
                        imageVector = TurboIcons.VpnLock,
                        contentDescription = null,
                        tint = if (externalPhoneVpnActive) SkyBlue else TextMuted,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = if (externalPhoneVpnActive) strings.phoneVpnDetectedPill else strings.phoneVpnOffPill,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (externalPhoneVpnActive) SkyBlue else TextSecondary,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun ModeCard(
    title: String,
    description: String,
    icon: ImageVector,
    accentColor: Color,
    isActive: Boolean,
    actionLabel: String,
    buttonTestTag: String,
    onAction: () -> Unit,
    extraContent: (@Composable () -> Unit)? = null,
) {
    val borderColor by animateColorAsState(
        targetValue = if (isActive) accentColor else ObsidianBorder,
        label = "ModeCardBorder",
    )
    val containerColor by animateColorAsState(
        targetValue = if (isActive) accentColor.copy(alpha = 0.09f) else ObsidianSurface,
        label = "ModeCardBg",
    )

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = BorderStroke(width = if (isActive) 1.5.dp else 1.dp, color = borderColor),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = accentColor.copy(alpha = 0.16f),
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier
                            .padding(10.dp)
                            .size(22.dp),
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = TextPrimary,
                    modifier = Modifier.weight(1f),
                )
                if (isActive) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = CalmEmerald,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }

            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
            )

            extraContent?.invoke()

            Button(
                onClick = onAction,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag(buttonTestTag),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isActive) CalmEmerald else accentColor,
                    contentColor = ObsidianCanvas,
                ),
            ) {
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                )
            }
        }
    }
}

@Composable
private fun WhitelistPickerSection(
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    query: String,
    onQueryChange: (String) -> Unit,
    installedApps: List<InstalledAppInfo>,
    selectedPackages: Set<String>,
    onTogglePackage: (String) -> Unit,
    strings: MainUiStrings,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = ObsidianElevated,
        border = BorderStroke(1.dp, ObsidianBorder),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpand)
                    .padding(horizontal = 14.dp, vertical = 12.dp)
                    .testTag("whitelist_toggle_button"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = strings.whitelistExpanderTitle,
                        style = MaterialTheme.typography.labelLarge,
                        color = TextPrimary,
                    )
                    Text(
                        text = strings.whitelistSelectedCount(selectedPackages.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (selectedPackages.isEmpty()) TextSecondary else WarmAmber,
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                    contentDescription = null,
                    tint = TextSecondary,
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        placeholder = { Text(strings.whitelistSearchHint, color = TextMuted) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = null,
                                tint = TextSecondary,
                            )
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = WarmAmber,
                            unfocusedBorderColor = ObsidianBorder,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary,
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("whitelist_search_input"),
                    )

                    val filtered = remember(installedApps, query) {
                        if (query.isBlank()) installedApps
                        else installedApps.filter {
                            it.label.contains(query, ignoreCase = true) ||
                                it.packageName.contains(query, ignoreCase = true)
                        }
                    }

                    if (filtered.isEmpty()) {
                        Text(
                            text = strings.whitelistEmptyHint,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted,
                            modifier = Modifier.padding(8.dp),
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 200.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            items(filtered, key = { it.packageName }) { app ->
                                val checked = selectedPackages.contains(app.packageName)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onTogglePackage(app.packageName) }
                                        .padding(horizontal = 6.dp, vertical = 4.dp)
                                        .testTag("whitelist_app_${app.packageName}"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Checkbox(
                                        checked = checked,
                                        onCheckedChange = { onTogglePackage(app.packageName) },
                                        colors = CheckboxDefaults.colors(
                                            checkedColor = WarmAmber,
                                            uncheckedColor = TextMuted,
                                        ),
                                    )
                                    Text(
                                        text = app.label,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TextPrimary,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WindowsCompanionCard(
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    strings: MainUiStrings,
    onOpenUsbTethering: () -> Unit,
    onExportBatch: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = ObsidianSurface),
        border = BorderStroke(1.dp, ObsidianBorder),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpand)
                    .padding(16.dp)
                    .testTag("laptop_companion_toggle"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = SkyBlue.copy(alpha = 0.14f),
                ) {
                    Icon(
                        imageVector = TurboIcons.Laptop,
                        contentDescription = null,
                        tint = SkyBlue,
                        modifier = Modifier
                            .padding(8.dp)
                            .size(20.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = strings.laptopCompanionTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                    )
                    Text(
                        text = strings.laptopCompanionSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                    contentDescription = null,
                    tint = TextSecondary,
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = ObsidianElevated,
                        border = BorderStroke(1.dp, ObsidianBorder),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = strings.directMethodTitle,
                                style = MaterialTheme.typography.titleMedium,
                                color = CalmEmerald,
                            )
                            Text(
                                text = strings.directMethodDesc,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                            )
                            OutlinedButton(
                                onClick = onOpenUsbTethering,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("open_usb_tether_button"),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, CalmEmerald.copy(alpha = 0.6f)),
                            ) {
                                Icon(
                                    imageVector = TurboIcons.Usb,
                                    contentDescription = null,
                                    tint = CalmEmerald,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.size(8.dp))
                                Text(text = strings.directMethodBtn, color = TextPrimary)
                            }
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = ObsidianElevated,
                        border = BorderStroke(1.dp, ObsidianBorder),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = strings.tunnelMethodTitle,
                                style = MaterialTheme.typography.titleMedium,
                                color = SkyBlue,
                            )
                            Text(
                                text = strings.tunnelMethodDesc,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                            )
                            Button(
                                onClick = onExportBatch,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("export_windows_script_button"),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = SkyBlue,
                                    contentColor = ObsidianCanvas,
                                ),
                            ) {
                                Icon(
                                    imageVector = TurboIcons.Download,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.size(8.dp))
                                Text(
                                    text = strings.tunnelMethodBtn,
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SafeDisableBottomBar(
    isActive: Boolean,
    strings: MainUiStrings,
    onDisableAll: () -> Unit,
) {
    Surface(
        color = ObsidianSurface,
        border = BorderStroke(1.dp, if (isActive) CrimsonReset.copy(alpha = 0.45f) else ObsidianBorder),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier.widthIn(max = 640.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Button(
                    onClick = onDisableAll,
                    enabled = isActive,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("safe_disable_button"),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CrimsonReset,
                        contentColor = TextPrimary,
                        disabledContainerColor = ObsidianElevated,
                        disabledContentColor = TextMuted,
                    ),
                ) {
                    Icon(
                        imageVector = TurboIcons.Power,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(
                        text = strings.disableAllBtn,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    )
                }

                Text(
                    text = if (isActive) strings.disableAllCaption else strings.idleStateReadyCaption,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
            }
        }
    }
}

@Composable
private fun AdaptiveGearStrip(
    gear: SpeedGear,
    language: AppLanguage,
    activeUdpSessions: Int,
) {
    val isPersian = language == AppLanguage.PERSIAN
    val accentColor by animateColorAsState(
        targetValue = when (gear) {
            SpeedGear.ECO -> TextSecondary
            SpeedGear.CRUISE -> SkyBlue
            SpeedGear.BOOST -> CalmEmerald
            SpeedGear.HYPER_SURGE -> ElectricViolet
        },
        label = "adaptive_gear_color",
    )
    val gearName = when (gear) {
        SpeedGear.ECO -> if (isPersian) "دنده ۱ • آرام" else "Gear 1 • ECO"
        SpeedGear.CRUISE -> if (isPersian) "دنده ۲ • متعادل" else "Gear 2 • CRUISE"
        SpeedGear.BOOST -> if (isPersian) "دنده ۳ • توربو" else "Gear 3 • BOOST"
        SpeedGear.HYPER_SURGE -> if (isPersian) "دنده ۴ • حداکثر سرعت" else "Gear 4 • HYPER SURGE"
    }
    val subtitle = if (isPersian) {
        "افزایش سرعت پویا بر اساس مصرف لپ‌تاپ • بسته ${gear.copyChunkBytes / 1024}KB • بافر ${gear.socketBufferBytes / 1024}KB" +
            if (activeUdpSessions > 0) " • UDP: $activeUdpSessions" else ""
    } else {
        "Demand-adaptive phone boost • Chunk ${gear.copyChunkBytes / 1024}KB • Buffer ${gear.socketBufferBytes / 1024}KB" +
            if (activeUdpSessions > 0) " • UDP: $activeUdpSessions" else ""
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = ObsidianSurface,
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("adaptive_gear_strip"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = TurboIcons.Bolt,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = gearName,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = accentColor,
                    )
                }

                // 4-bar visual gear indicator
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    for (bar in 1..4) {
                        val active = bar <= gear.level
                        val barColor by animateColorAsState(
                            targetValue = if (active) accentColor else ObsidianBorder,
                            label = "gear_bar_$bar",
                        )
                        Box(
                            modifier = Modifier
                                .size(width = 16.dp, height = 6.dp)
                                .background(barColor, RoundedCornerShape(3.dp)),
                        )
                    }
                }
            }

            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
            )
        }
    }
}

