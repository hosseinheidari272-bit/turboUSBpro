package com.example.engine

import com.example.model.ConnectionMode
import com.example.model.SpeedGear
import java.util.concurrent.atomic.AtomicReference

/**
 * Demand-Adaptive 4-Gear Speed Governor (runs on the Android phone in BOTH modes).
 *
 * Solves PdaNet's core bottleneck (static low throughput that never scales up when laptop
 * load surges):
 * - Samples real laptop throughput (bytes/sec) and active TCP+UDP stream pressure every ~250ms.
 * - Immediately upshifts copy chunk size (64KB -> 128KB -> 192KB -> 256KB), socket buffers
 *   (512KB -> 512KB -> 768KB -> 1MB), concurrency headroom (up to 512 streams), Wi-Fi
 *   Low-Latency / High-Perf lock, CPU WakeLock, and relay I/O priority as laptop demand rises.
 * - Uses hysteresis hold (8s Fair-Share / 12s Full-Laptop) before gently stepping down one gear
 *   at a time when the laptop becomes idle, preventing gear-hunting mid-download.
 * - Works in BOTH Fair-Share (stronger 64KB/512KB ECO floor <-> HYPER_SURGE on demand) and
 *   Full-Laptop (BOOST floor <-> HYPER_SURGE instant surge).
 */
class AdaptiveSpeedGovernor {

    private val lock = Any()
    private val currentGearRef = AtomicReference(SpeedGear.CRUISE)

    private var lastSampleBytes: Long = 0L
    private var lastSampleTimeMs: Long = 0L
    private var smoothedBytesPerSec: Double = 0.0
    private var lastUpshiftOrDemandMs: Long = 0L

    val currentGear: SpeedGear
        get() = currentGearRef.get()

    val currentSmoothedBytesPerSec: Double
        get() = synchronized(lock) { smoothedBytesPerSec }

    fun reset(mode: ConnectionMode = ConnectionMode.FAIR_SHARE, nowMs: Long = System.currentTimeMillis()): SpeedGear =
        synchronized(lock) {
            lastSampleBytes = 0L
            lastSampleTimeMs = nowMs
            smoothedBytesPerSec = 0.0
            lastUpshiftOrDemandMs = nowMs
            val initial = floorGearFor(mode)
            currentGearRef.set(initial)
            initial
        }

    fun applyModeFloor(mode: ConnectionMode, nowMs: Long = System.currentTimeMillis()): SpeedGear =
        synchronized(lock) {
            val floor = floorGearFor(mode)
            val current = currentGearRef.get()
            val next = if (mode == ConnectionMode.IDLE) {
                SpeedGear.ECO
            } else if (current.level < floor.level) {
                lastUpshiftOrDemandMs = nowMs
                floor
            } else {
                current
            }
            currentGearRef.set(next)
            next
        }

    fun sample(
        totalRelayedBytes: Long,
        activeTcpStreams: Int,
        activeUdpSessions: Int,
        mode: ConnectionMode,
        chainedTunnelMode: Boolean,
        nowMs: Long = System.currentTimeMillis(),
    ): SpeedGear = synchronized(lock) {
        if (mode == ConnectionMode.IDLE) {
            currentGearRef.set(SpeedGear.ECO)
            smoothedBytesPerSec = 0.0
            lastSampleBytes = totalRelayedBytes
            lastSampleTimeMs = nowMs
            return@synchronized SpeedGear.ECO
        }

        if (lastSampleTimeMs == 0L || totalRelayedBytes < lastSampleBytes) {
            lastSampleBytes = totalRelayedBytes
            lastSampleTimeMs = nowMs
            val floor = floorGearFor(mode)
            currentGearRef.set(floor)
            return@synchronized floor
        }

        val elapsedMs = (nowMs - lastSampleTimeMs).coerceAtLeast(1L)
        val deltaBytes = (totalRelayedBytes - lastSampleBytes).coerceAtLeast(0L)
        val instantBps = (deltaBytes * 1000.0) / elapsedMs.toDouble()

        // Fast attack (0.75) on rising bursts, gentle decay (0.25) when demand eases
        val alpha = if (instantBps >= smoothedBytesPerSec) 0.75 else 0.25
        smoothedBytesPerSec = (alpha * instantBps) + ((1.0 - alpha) * smoothedBytesPerSec)

        lastSampleBytes = totalRelayedBytes
        lastSampleTimeMs = nowMs

        val totalStreams = activeTcpStreams.coerceAtLeast(0) + activeUdpSessions.coerceAtLeast(0)
        val demandGear = computeTargetGear(
            bps = smoothedBytesPerSec,
            totalStreams = totalStreams,
            activeUdpSessions = activeUdpSessions,
            mode = mode,
            chainedTunnelMode = chainedTunnelMode,
        )

        val current = currentGearRef.get()
        val floor = floorGearFor(mode)
        val desired = if (demandGear.level >= floor.level) demandGear else floor

        val next = when {
            // Instant upshift with zero lag when laptop demand rises
            desired.level > current.level -> {
                lastUpshiftOrDemandMs = nowMs
                desired
            }
            // Demand matches current gear: refresh hold timer
            desired.level == current.level -> {
                if (desired.level > floor.level) {
                    lastUpshiftOrDemandMs = nowMs
                }
                current
            }
            // Demand dropped below current gear: hold for hysteresis window, then step down 1 gear at a time
            else -> {
                val holdMs = if (mode == ConnectionMode.FULL_LAPTOP) FULL_LAPTOP_HOLD_MS else FAIR_SHARE_HOLD_MS
                if (nowMs - lastUpshiftOrDemandMs >= holdMs) {
                    lastUpshiftOrDemandMs = nowMs
                    stepDownOneGear(current, floor)
                } else {
                    current
                }
            }
        }

        currentGearRef.set(next)
        next
    }

    private fun floorGearFor(mode: ConnectionMode): SpeedGear = when (mode) {
        ConnectionMode.IDLE -> SpeedGear.ECO
        ConnectionMode.FAIR_SHARE -> SpeedGear.ECO
        ConnectionMode.FULL_LAPTOP -> SpeedGear.BOOST
    }

    private fun computeTargetGear(
        bps: Double,
        totalStreams: Int,
        activeUdpSessions: Int,
        mode: ConnectionMode,
        chainedTunnelMode: Boolean,
    ): SpeedGear {
        val isFullLaptop = mode == ConnectionMode.FULL_LAPTOP
        return when {
            // Gear 4 (HYPER_SURGE): heavy download, streaming burst, Proton VPN full load, or Full-Laptop surge
            bps >= HYPER_SURGE_BPS ||
                totalStreams >= 12 ||
                (chainedTunnelMode && activeUdpSessions >= 2 && bps >= BOOST_BPS) ||
                (isFullLaptop && (bps >= FULL_LAPTOP_SURGE_BPS || totalStreams >= 4 || activeUdpSessions >= 1)) ->
                SpeedGear.HYPER_SURGE

            // Gear 3 (BOOST): active Proton VPN / video / multi-tab load, or Full-Laptop baseline
            isFullLaptop ||
                bps >= BOOST_BPS ||
                totalStreams >= 5 ||
                (chainedTunnelMode && (totalStreams >= 1 || bps >= CRUISE_BPS)) ||
                activeUdpSessions >= 2 ->
                SpeedGear.BOOST

            // Gear 2 (CRUISE): active browsing / messaging / light downloads
            bps >= CRUISE_BPS || totalStreams >= 2 || activeUdpSessions >= 1 ->
                SpeedGear.CRUISE

            // Gear 1 (ECO): laptop idle in Fair-Share mode (stronger 64KB/512KB floor)
            else -> SpeedGear.ECO
        }
    }

    private fun stepDownOneGear(current: SpeedGear, floor: SpeedGear): SpeedGear {
        val targetLevel = (current.level - 1).coerceAtLeast(floor.level)
        return SpeedGear.entries.firstOrNull { it.level == targetLevel } ?: floor
    }

    companion object {
        const val CRUISE_BPS: Double = 32.0 * 1024.0            // 32 KB/s
        const val BOOST_BPS: Double = 250.0 * 1024.0            // 250 KB/s
        const val FULL_LAPTOP_SURGE_BPS: Double = 250.0 * 1024.0 // 250 KB/s triggers HYPER_SURGE in Full-Laptop
        const val HYPER_SURGE_BPS: Double = 1.5 * 1024.0 * 1024.0 // 1.5 MB/s triggers HYPER_SURGE in Fair-Share
        const val FAIR_SHARE_HOLD_MS: Long = 8_000L
        const val FULL_LAPTOP_HOLD_MS: Long = 12_000L
    }
}
