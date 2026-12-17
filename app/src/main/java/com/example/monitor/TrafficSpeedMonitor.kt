package com.example.monitor

import android.net.TrafficStats
import com.example.model.ProxyTelemetry
import com.example.model.SpeedSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class TrafficSample(
    val mobileBytes: Long,
    val totalBytes: Long,
    val timestampMs: Long,
)

interface TrafficSampleProvider {
    fun readSample(): TrafficSample
}

object AndroidTrafficSampleProvider : TrafficSampleProvider {
    override fun readSample(): TrafficSample {
        val mobileRx = TrafficStats.getMobileRxBytes().takeIf { it >= 0L } ?: 0L
        val mobileTx = TrafficStats.getMobileTxBytes().takeIf { it >= 0L } ?: 0L
        val totalRx = TrafficStats.getTotalRxBytes().takeIf { it >= 0L } ?: 0L
        val totalTx = TrafficStats.getTotalTxBytes().takeIf { it >= 0L } ?: 0L
        return TrafficSample(
            mobileBytes = mobileRx + mobileTx,
            totalBytes = totalRx + totalTx,
            timestampMs = System.currentTimeMillis(),
        )
    }
}

class TrafficSpeedMonitor(
    private val sampleProvider: TrafficSampleProvider = AndroidTrafficSampleProvider,
) {
    private val _snapshot = MutableStateFlow(SpeedSnapshot())
    val snapshot: StateFlow<SpeedSnapshot> = _snapshot.asStateFlow()

    private var scope: CoroutineScope? = null
    private var monitorJob: Job? = null

    private var lastSample: TrafficSample? = null
    private var lastRelayBytes: Long = 0L
    private var peakMbPerSec: Double = 0.0
    private var sessionBytes: Long = 0L
    private var sessionStartMs: Long = 0L
    private var plateauSeconds: Int = 0
    private val historyWindow = ArrayDeque<Float>(HISTORY_SIZE)

    init {
        repeat(HISTORY_SIZE) { historyWindow.addLast(0f) }
    }

    fun startTracking(proxyTelemetryFlow: StateFlow<ProxyTelemetry>) {
        if (monitorJob?.isActive == true) return
        resetSession(sampleProvider.readSample(), proxyTelemetryFlow.value.relayedBytes)

        val monitorScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        scope = monitorScope
        monitorJob = monitorScope.launch {
            while (isActive) {
                delay(SAMPLE_INTERVAL_MS)
                recordSample(
                    sample = sampleProvider.readSample(),
                    relayTotalBytes = proxyTelemetryFlow.value.relayedBytes,
                    isProxyActive = proxyTelemetryFlow.value.isRunning,
                )
            }
        }
    }

    fun resetSession(initialSample: TrafficSample = sampleProvider.readSample(), initialRelayBytes: Long = 0L) {
        lastSample = initialSample
        lastRelayBytes = initialRelayBytes.coerceAtLeast(0L)
        peakMbPerSec = 0.0
        sessionBytes = 0L
        sessionStartMs = initialSample.timestampMs
        plateauSeconds = 0
        historyWindow.clear()
        repeat(HISTORY_SIZE) { historyWindow.addLast(0f) }
        _snapshot.value = SpeedSnapshot()
    }

    fun recordSample(
        sample: TrafficSample,
        relayTotalBytes: Long,
        isProxyActive: Boolean,
    ): SpeedSnapshot {
        val prev = lastSample
        if (prev == null) {
            resetSession(sample, relayTotalBytes)
            return _snapshot.value
        }

        val elapsedMs = (sample.timestampMs - prev.timestampMs).coerceAtLeast(1L)
        val deltaMobile = if (sample.mobileBytes >= prev.mobileBytes) sample.mobileBytes - prev.mobileBytes else 0L
        val deltaTotal = if (sample.totalBytes >= prev.totalBytes) sample.totalBytes - prev.totalBytes else 0L
        val deltaRelay = if (relayTotalBytes >= lastRelayBytes) relayTotalBytes - lastRelayBytes else 0L

        // Prefer proxy relay bytes when proxy is actively carrying traffic,
        // or cellular/total traffic when direct USB tethering (RNDIS) is active.
        val effectiveDeltaBytes = maxOf(deltaRelay, deltaMobile, deltaTotal)
        val bytesPerSecond = effectiveDeltaBytes.toDouble() * 1000.0 / elapsedMs.toDouble()
        val mbPerSec = bytesPerSecond / BYTES_PER_MB

        lastSample = sample
        lastRelayBytes = relayTotalBytes.coerceAtLeast(0L)
        sessionBytes += effectiveDeltaBytes
        if (mbPerSec > peakMbPerSec) {
            peakMbPerSec = mbPerSec
        }

        if (isProxyActive && mbPerSec in 0.8..2.15 && deltaRelay > 0L) {
            plateauSeconds++
        } else if (mbPerSec > 2.4) {
            plateauSeconds = 0
        }

        if (historyWindow.size >= HISTORY_SIZE) {
            historyWindow.removeFirst()
        }
        historyWindow.addLast(mbPerSec.toFloat())

        val durationSec = ((sample.timestampMs - sessionStartMs) / 1000L).coerceAtLeast(0L)
        val updated = SpeedSnapshot(
            currentMbPerSec = mbPerSec,
            peakMbPerSec = peakMbPerSec,
            sessionBytes = sessionBytes,
            relayBytes = relayTotalBytes,
            sessionSeconds = durationSec,
            history = historyWindow.toList(),
            bottleneckWarning = plateauSeconds >= BOTTLENECK_PLATEAU_SECONDS,
        )
        _snapshot.value = updated
        return updated
    }

    fun stopTracking() {
        monitorJob?.cancel()
        monitorJob = null
        scope = null
    }

    companion object {
        const val BYTES_PER_MB = 1_048_576.0
        const val HISTORY_SIZE = 30
        const val SAMPLE_INTERVAL_MS = 1_000L
        private const val BOTTLENECK_PLATEAU_SECONDS = 6

        val instance: TrafficSpeedMonitor by lazy { TrafficSpeedMonitor() }
    }
}
