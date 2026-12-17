package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.model.DiagnosticLogEntry
import com.example.model.ProxyTelemetry
import com.example.ui.strings.TechnicalDrawerStrings
import com.example.ui.theme.CalmEmerald
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TurboIcons
import com.example.ui.theme.WarmAmber
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TechnicalDrawerSheet(
    telemetry: ProxyTelemetry,
    logs: List<DiagnosticLogEntry>,
    strings: TechnicalDrawerStrings,
    onClearLogs: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val timeFormatter = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = ObsidianSurface,
        contentColor = TextPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
                .testTag("technical_drawer_content"),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = TurboIcons.Terminal,
                    contentDescription = null,
                    tint = CalmEmerald,
                    modifier = Modifier.size(22.dp),
                )
                Column {
                    Text(text = strings.title, style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = strings.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = ObsidianElevated,
                border = BorderStroke(1.dp, ObsidianBorder),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TechSpecRow(
                        label = strings.portsLabel,
                        value = if (telemetry.isRunning) {
                            val mirror = if (telemetry.legacyMirrorPort > 0) " (:${telemetry.legacyMirrorPort})" else ""
                            "HTTP :${telemetry.httpPort}$mirror | SOCKS5 :${telemetry.socksPort} | UDP :${telemetry.udpRelayPort}"
                        } else {
                            strings.statusStopped
                        },
                        highlight = if (telemetry.isRunning) CalmEmerald else TextMuted,
                    )
                    TechSpecRow(
                        label = strings.bufferLabel,
                        value = "${telemetry.bufferBytes / 1024} KB / ${telemetry.copyChunkBytes / 1024} KB (TCP_NODELAY)",
                    )
                    TechSpecRow(
                        label = strings.chainedLabel,
                        value = if (telemetry.chainedTunnelOptimized) strings.chainedOn else strings.chainedOff,
                        highlight = if (telemetry.chainedTunnelOptimized) ElectricViolet else TextSecondary,
                    )
                    TechSpecRow(
                        label = strings.activeConnectionsLabel,
                        value = "TCP ${telemetry.activeConnections} | UDP ${telemetry.activeUdpSessions} (${telemetry.totalConnections} total)",
                    )
                    TechSpecRow(
                        label = strings.relayedDataLabel,
                        value = formatBytesHuman(telemetry.relayedBytes),
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = WarmAmber.copy(alpha = 0.08f),
                border = BorderStroke(1.dp, WarmAmber.copy(alpha = 0.25f)),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = strings.checklistTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = WarmAmber,
                    )
                    Text(text = strings.checklistItem1, style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                    Text(text = strings.checklistItem2, style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                    Text(text = strings.checklistItem3, style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text = strings.logsTitle, style = MaterialTheme.typography.titleMedium)
                TextButton(
                    onClick = onClearLogs,
                    modifier = Modifier.testTag("clear_logs_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Delete,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.size(4.dp))
                    Text(text = strings.clearLogsBtn)
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 120.dp, max = 210.dp)
                    .background(ObsidianCanvas, RoundedCornerShape(14.dp))
                    .padding(12.dp),
            ) {
                if (logs.isEmpty()) {
                    Text(
                        text = strings.emptyLogsText,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                        modifier = Modifier.align(Alignment.Center),
                    )
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(logs.asReversed()) { entry ->
                            val time = timeFormatter.format(Date(entry.timestampMs))
                            Text(
                                text = "[$time] ${entry.message}",
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TechSpecRow(
    label: String,
    value: String,
    highlight: Color = TextPrimary,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        Text(
            text = value,
            fontFamily = JetBrainsMonoFontFamily,
            style = MaterialTheme.typography.bodySmall,
            color = highlight,
        )
    }
}
