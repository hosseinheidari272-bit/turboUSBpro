package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.ConnectionMode
import com.example.model.SpeedSnapshot
import com.example.ui.strings.MainUiStrings
import com.example.ui.theme.CalmEmerald
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.SkyBlue
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TurboIcons
import com.example.ui.theme.WarmAmber
import java.util.Locale

@Composable
fun SpeedGraphCard(
    snapshot: SpeedSnapshot,
    mode: ConnectionMode,
    activeStreams: Int,
    strings: MainUiStrings,
    modifier: Modifier = Modifier,
) {
    val accentColor by animateColorAsState(
        targetValue = when (mode) {
            ConnectionMode.FULL_LAPTOP -> WarmAmber
            ConnectionMode.FAIR_SHARE -> SkyBlue
            ConnectionMode.IDLE -> CalmEmerald
        },
        label = "TelemetryAccent",
    )

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("speed_telemetry_card"),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = ObsidianSurface),
        border = BorderStroke(
            width = 1.dp,
            color = if (mode == ConnectionMode.IDLE) ObsidianBorder else accentColor.copy(alpha = 0.45f),
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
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
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .background(
                                color = if (mode == ConnectionMode.IDLE) TextMuted else accentColor,
                                shape = CircleShape,
                            ),
                    )
                    Text(
                        text = strings.liveSpeedLabel,
                        style = MaterialTheme.typography.titleMedium,
                        color = TextSecondary,
                    )
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = accentColor.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, accentColor.copy(alpha = 0.3f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = TurboIcons.Bolt,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = "${strings.peakSpeedLabel}: ${formatSpeed(snapshot.peakMbPerSec)} ${strings.unitMbPerSec}",
                            style = MaterialTheme.typography.labelSmall,
                            color = accentColor,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = formatSpeed(snapshot.currentMbPerSec),
                    style = MaterialTheme.typography.displayLarge,
                    color = TextPrimary,
                    modifier = Modifier.testTag("live_speed_value"),
                )
                Text(
                    text = strings.unitMbPerSec,
                    style = MaterialTheme.typography.titleMedium,
                    color = accentColor,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(92.dp)
                    .background(ObsidianElevated.copy(alpha = 0.65f), RoundedCornerShape(16.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                val hasTraffic = snapshot.history.any { it > 0.005f }
                SparklineCanvas(
                    values = snapshot.history,
                    lineColor = accentColor,
                    modifier = Modifier.fillMaxSize(),
                )
                if (!hasTraffic && mode == ConnectionMode.IDLE) {
                    Text(
                        text = strings.idleChartHint,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(horizontal = 12.dp),
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                MetricMiniPill(
                    label = strings.transferredLabel,
                    value = formatBytesHuman(snapshot.sessionBytes),
                    modifier = Modifier.weight(1f),
                )
                MetricMiniPill(
                    label = strings.sessionTimeLabel,
                    value = formatDuration(snapshot.sessionSeconds),
                    modifier = Modifier.weight(0.9f),
                )
                MetricMiniPill(
                    label = strings.activeStreamsLabel,
                    value = activeStreams.toString(),
                    modifier = Modifier.weight(0.85f),
                )
            }

            if (mode != ConnectionMode.IDLE) {
                Spacer(modifier = Modifier.height(12.dp))
                val isWarning = snapshot.bottleneckWarning
                val tipColor = if (isWarning) WarmAmber else CalmEmerald
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = tipColor.copy(alpha = 0.1f),
                    border = BorderStroke(1.dp, tipColor.copy(alpha = 0.28f)),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = if (isWarning) Icons.Rounded.Warning else Icons.Rounded.Info,
                            contentDescription = null,
                            tint = tipColor,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = if (isWarning) strings.speedBottleneckTip else strings.speedHealthyTip,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary.copy(alpha = 0.9f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricMiniPill(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = ObsidianElevated,
        border = BorderStroke(1.dp, ObsidianBorder),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = TextPrimary,
            )
        }
    }
}

@Composable
private fun SparklineCanvas(
    values: List<Float>,
    lineColor: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f || values.size < 2) return@Canvas

        // Subtle horizontal reference hairlines
        for (i in 1..3) {
            val y = h * (i / 4f)
            drawLine(
                color = ObsidianBorder.copy(alpha = 0.55f),
                start = Offset(0f, y),
                end = Offset(w, y),
                strokeWidth = 1.dp.toPx(),
            )
        }

        val maxVal = maxOf(values.maxOrNull() ?: 1f, 1.5f)
        val stepX = w / (values.size - 1).toFloat()
        val points = values.mapIndexed { idx, value ->
            val x = idx * stepX
            val normalized = (value / maxVal).coerceIn(0f, 1f)
            val y = h - (normalized * (h - 8.dp.toPx())) - 4.dp.toPx()
            Offset(x, y)
        }

        val linePath = Path().apply {
            moveTo(points.first().x, points.first().y)
            for (i in 1 until points.size) {
                val prev = points[i - 1]
                val curr = points[i]
                val midX = (prev.x + curr.x) / 2f
                cubicTo(midX, prev.y, midX, curr.y, curr.x, curr.y)
            }
        }

        val fillPath = Path().apply {
            addPath(linePath)
            lineTo(points.last().x, h)
            lineTo(points.first().x, h)
            close()
        }

        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(
                colors = listOf(
                    lineColor.copy(alpha = 0.30f),
                    lineColor.copy(alpha = 0.01f),
                ),
            ),
        )

        drawPath(
            path = linePath,
            color = lineColor,
            style = Stroke(
                width = 2.5.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            ),
        )

        val last = points.last()
        drawCircle(
            color = lineColor.copy(alpha = 0.35f),
            radius = 7.dp.toPx(),
            center = last,
        )
        drawCircle(
            color = lineColor,
            radius = 3.5.dp.toPx(),
            center = last,
        )
    }
}

fun formatSpeed(mbPerSec: Double): String =
    String.format(Locale.US, "%.2f", mbPerSec.coerceAtLeast(0.0))

fun formatBytesHuman(bytes: Long): String {
    val safe = bytes.coerceAtLeast(0L)
    val mb = safe / 1_048_576.0
    return if (mb >= 1024.0) {
        String.format(Locale.US, "%.2f GB", mb / 1024.0)
    } else {
        String.format(Locale.US, "%.1f MB", mb)
    }
}

fun formatDuration(seconds: Long): String {
    val safe = seconds.coerceAtLeast(0L)
    val hrs = safe / 3600
    val mins = (safe % 3600) / 60
    val secs = safe % 60
    return if (hrs > 0) {
        String.format(Locale.US, "%02d:%02d:%02d", hrs, mins, secs)
    } else {
        String.format(Locale.US, "%02d:%02d", mins, secs)
    }
}
