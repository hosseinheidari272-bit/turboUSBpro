package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import com.example.model.PermissionStatus
import com.example.ui.strings.MainUiStrings
import com.example.ui.theme.CalmEmerald
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.SkyBlue
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TurboIcons
import com.example.ui.theme.WarmAmber

@Composable
fun PermissionGatewayScreen(
    permissions: PermissionStatus,
    strings: MainUiStrings,
    onToggleLanguage: () -> Unit,
    onRequestNotification: () -> Unit,
    onRequestVpnSpeedControl: () -> Unit,
    onRequestBatteryUnrestricted: () -> Unit,
    onOpenUsbTethering: () -> Unit,
    onOpenDeveloperOptions: () -> Unit,
    onEnterDashboard: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(ObsidianCanvas, Color(0xFF0B111C), ObsidianCanvas),
                ),
            ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier.widthIn(max = 640.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = CalmEmerald.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, CalmEmerald.copy(alpha = 0.35f)),
                        ) {
                            Icon(
                                imageVector = TurboIcons.Shield,
                                contentDescription = null,
                                tint = CalmEmerald,
                                modifier = Modifier
                                    .padding(8.dp)
                                    .size(22.dp),
                            )
                        }
                        Text(
                            text = strings.appTitle,
                            style = MaterialTheme.typography.titleLarge,
                            color = TextPrimary,
                        )
                    }

                    OutlinedButton(
                        onClick = onToggleLanguage,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, ObsidianBorder),
                        modifier = Modifier.testTag("gateway_language_toggle"),
                    ) {
                        Icon(
                            imageVector = TurboIcons.Language,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text(text = strings.languageToggleLabel)
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = strings.gatewayTitle,
                        style = MaterialTheme.typography.headlineSmall,
                        color = TextPrimary,
                    )
                    Text(
                        text = strings.gatewaySubtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                    )
                }

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("security_guarantee_banner"),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = CalmEmerald.copy(alpha = 0.12f)),
                    border = BorderStroke(1.dp, CalmEmerald.copy(alpha = 0.45f)),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(
                            imageVector = TurboIcons.VerifiedUser,
                            contentDescription = null,
                            tint = CalmEmerald,
                            modifier = Modifier.size(26.dp),
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = strings.securityBannerTitle,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = CalmEmerald,
                            )
                            Text(
                                text = strings.securityBannerBody,
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextPrimary,
                            )
                        }
                    }
                }

                PermissionItemCard(
                    icon = Icons.Rounded.Notifications,
                    accent = SkyBlue,
                    title = strings.notifPermTitle,
                    description = strings.notifPermDesc,
                    actionLabel = strings.notifPermAction,
                    grantedLabel = strings.grantedBadge,
                    isGranted = permissions.notificationGranted,
                    buttonTestTag = "grant_notification_button",
                    onAction = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onRequestNotification()
                    },
                )

                PermissionItemCard(
                    icon = TurboIcons.Speed,
                    accent = WarmAmber,
                    title = strings.speedPermTitle,
                    description = strings.speedPermDesc,
                    actionLabel = strings.speedPermAction,
                    grantedLabel = strings.grantedBadge,
                    isGranted = permissions.vpnGranted,
                    buttonTestTag = "grant_vpn_speed_button",
                    onAction = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onRequestVpnSpeedControl()
                    },
                )

                PermissionItemCard(
                    icon = TurboIcons.BatteryCharging,
                    accent = CalmEmerald,
                    title = strings.batteryPermTitle,
                    description = strings.batteryPermDesc,
                    actionLabel = strings.batteryPermAction,
                    grantedLabel = strings.grantedBadge,
                    isGranted = permissions.batteryUnrestricted,
                    buttonTestTag = "grant_battery_button",
                    onAction = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onRequestBatteryUnrestricted()
                    },
                )

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = ObsidianSurface),
                    border = BorderStroke(1.dp, ObsidianBorder),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = SkyBlue.copy(alpha = 0.14f),
                            ) {
                                Icon(
                                    imageVector = TurboIcons.Usb,
                                    contentDescription = null,
                                    tint = SkyBlue,
                                    modifier = Modifier
                                        .padding(8.dp)
                                        .size(20.dp),
                                )
                            }
                            Text(
                                text = strings.usbPrepTitle,
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary,
                            )
                        }

                        Text(
                            text = strings.usbPrepGuide,
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedButton(
                                onClick = onOpenUsbTethering,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("gateway_usb_tether_button"),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, SkyBlue.copy(alpha = 0.5f)),
                            ) {
                                Icon(
                                    imageVector = TurboIcons.Usb,
                                    contentDescription = null,
                                    tint = SkyBlue,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.size(6.dp))
                                Text(
                                    text = strings.openUsbTetheringBtn,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = TextPrimary,
                                    maxLines = 1,
                                )
                            }

                            OutlinedButton(
                                onClick = onOpenDeveloperOptions,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("gateway_dev_options_button"),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, ObsidianBorder),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Build,
                                    contentDescription = null,
                                    tint = TextSecondary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.size(6.dp))
                                Text(
                                    text = strings.openDevOptionsBtn,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = TextSecondary,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                Button(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onEnterDashboard()
                    },
                    enabled = permissions.allCoreGranted,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("enter_dashboard_button"),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CalmEmerald,
                        contentColor = ObsidianCanvas,
                        disabledContainerColor = ObsidianElevated,
                        disabledContentColor = TextSecondary,
                    ),
                ) {
                    Text(
                        text = strings.enterDashboardBtn,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    )
                }

                if (!permissions.allCoreGranted) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = strings.enterLaterNote,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                        TextButton(
                            onClick = onEnterDashboard,
                            modifier = Modifier.testTag("skip_gateway_button"),
                        ) {
                            Text(
                                text = strings.skipForNowBtn,
                                color = SkyBlue,
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionItemCard(
    icon: ImageVector,
    accent: Color,
    title: String,
    description: String,
    actionLabel: String,
    grantedLabel: String,
    isGranted: Boolean,
    buttonTestTag: String,
    onAction: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = ObsidianSurface),
        border = BorderStroke(
            width = 1.dp,
            color = if (isGranted) CalmEmerald.copy(alpha = 0.5f) else ObsidianBorder,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = (if (isGranted) CalmEmerald else accent).copy(alpha = 0.14f),
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = if (isGranted) CalmEmerald else accent,
                            modifier = Modifier
                                .padding(8.dp)
                                .size(20.dp),
                        )
                    }
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                    )
                }

                if (isGranted) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = CalmEmerald.copy(alpha = 0.16f),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = CalmEmerald,
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                text = grantedLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = CalmEmerald,
                            )
                        }
                    }
                }
            }

            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
            )

            if (!isGranted) {
                Button(
                    onClick = onAction,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag(buttonTestTag),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accent,
                        contentColor = ObsidianCanvas,
                    ),
                ) {
                    Text(
                        text = actionLabel,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    )
                }
            }
        }
    }
}
