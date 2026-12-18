package com.example.engine

import com.example.model.ConnectionMode
import com.example.model.SpeedGear
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveSpeedGovernorTest {

    @Test
    fun `fair share starts at ECO upshifts immediately on laptop demand holds hysteresis and steps down smoothly`() {
        val gov = AdaptiveSpeedGovernor()
        var t = 1_000L
        var bytes = 0L

        assertEquals(SpeedGear.ECO, gov.reset(ConnectionMode.FAIR_SHARE, nowMs = t))

        // Light browsing burst: ~200 KB/s -> CRUISE immediately
        t += 1_000L
        bytes += 200L * 1024L
        assertEquals(
            SpeedGear.CRUISE,
            gov.sample(
                totalRelayedBytes = bytes,
                activeTcpStreams = 2,
                activeUdpSessions = 0,
                mode = ConnectionMode.FAIR_SHARE,
                chainedTunnelMode = false,
                nowMs = t,
            ),
        )

        // Heavier video / multi-tab load: ~1.5 MB/s -> BOOST immediately
        t += 1_000L
        bytes += 1_500L * 1024L
        assertEquals(
            SpeedGear.BOOST,
            gov.sample(
                totalRelayedBytes = bytes,
                activeTcpStreams = 6,
                activeUdpSessions = 1,
                mode = ConnectionMode.FAIR_SHARE,
                chainedTunnelMode = false,
                nowMs = t,
            ),
        )

        // Heavy laptop download burst: 6 MB/s -> HYPER_SURGE immediately (256KB chunk / 1MB socket buffer)
        t += 1_000L
        bytes += 6L * 1024L * 1024L
        val surgeGear = gov.sample(
            totalRelayedBytes = bytes,
            activeTcpStreams = 12,
            activeUdpSessions = 1,
            mode = ConnectionMode.FAIR_SHARE,
            chainedTunnelMode = false,
            nowMs = t,
        )
        assertEquals(SpeedGear.HYPER_SURGE, surgeGear)
        assertEquals(262_144, surgeGear.copyChunkBytes)
        assertEquals(1_048_576, surgeGear.socketBufferBytes)
        assertTrue(surgeGear.highPerfLock)

        // Laptop goes idle: must HOLD HYPER_SURGE during 8s hysteresis (no gear hunting)
        t += 5_000L
        assertEquals(
            SpeedGear.HYPER_SURGE,
            gov.sample(
                totalRelayedBytes = bytes,
                activeTcpStreams = 0,
                activeUdpSessions = 0,
                mode = ConnectionMode.FAIR_SHARE,
                chainedTunnelMode = false,
                nowMs = t,
            ),
        )

        // Decay EMA with realistic 500ms idle ticks past the 8s hold -> steps down from HYPER_SURGE
        repeat(20) {
            t += 500L
            gov.sample(bytes, 0, 0, ConnectionMode.FAIR_SHARE, false, t)
        }
        assertTrue(
            "Expected gentle step-down from HYPER_SURGE, got ${gov.currentGear}",
            gov.currentGear.level < SpeedGear.HYPER_SURGE.level,
        )

        // Continue idle across two more 8s hysteresis windows -> returns cleanly to ECO
        repeat(36) {
            t += 500L
            gov.sample(bytes, 0, 0, ConnectionMode.FAIR_SHARE, false, t)
        }
        assertEquals(SpeedGear.ECO, gov.currentGear)
    }

    @Test
    fun `full laptop mode keeps BOOST floor surges instantly to HYPER_SURGE on demand and never drops below BOOST`() {
        val gov = AdaptiveSpeedGovernor()
        var t = 10_000L
        var bytes = 0L

        assertEquals(SpeedGear.BOOST, gov.reset(ConnectionMode.FULL_LAPTOP, nowMs = t))

        // Even moderate laptop demand (~1.2 MB/s) in Full-Laptop triggers HYPER_SURGE immediately
        t += 1_000L
        bytes += 1_200L * 1024L
        assertEquals(
            SpeedGear.HYPER_SURGE,
            gov.sample(
                totalRelayedBytes = bytes,
                activeTcpStreams = 4,
                activeUdpSessions = 1,
                mode = ConnectionMode.FULL_LAPTOP,
                chainedTunnelMode = true,
                nowMs = t,
            ),
        )

        // Hold for 10s (< 12s FULL_LAPTOP_HOLD_MS): still HYPER_SURGE
        t += 10_000L
        assertEquals(
            SpeedGear.HYPER_SURGE,
            gov.sample(
                totalRelayedBytes = bytes,
                activeTcpStreams = 0,
                activeUdpSessions = 0,
                mode = ConnectionMode.FULL_LAPTOP,
                chainedTunnelMode = true,
                nowMs = t,
            ),
        )

        // Long idle (> 60s): drops to BOOST floor, NEVER below BOOST in Full-Laptop mode
        repeat(6) {
            t += AdaptiveSpeedGovernor.FULL_LAPTOP_HOLD_MS
            gov.sample(bytes, 0, 0, ConnectionMode.FULL_LAPTOP, true, t)
        }
        assertEquals(SpeedGear.BOOST, gov.currentGear)
    }

    @Test
    fun `double vpn Proton UDP traffic triggers BOOST in Fair-Share and HYPER_SURGE in Full-Laptop`() {
        val gov = AdaptiveSpeedGovernor()
        var t = 5_000L
        gov.reset(ConnectionMode.FAIR_SHARE, nowMs = t)

        // Active Proton VPN UDP + Double-VPN chained mode in Fair-Share -> BOOST
        t += 1_000L
        assertEquals(
            SpeedGear.BOOST,
            gov.sample(
                totalRelayedBytes = 50L * 1024L,
                activeTcpStreams = 1,
                activeUdpSessions = 2,
                mode = ConnectionMode.FAIR_SHARE,
                chainedTunnelMode = true,
                nowMs = t,
            ),
        )

        // Switching to Full-Laptop with Proton UDP active -> HYPER_SURGE
        t += 1_000L
        assertEquals(
            SpeedGear.HYPER_SURGE,
            gov.sample(
                totalRelayedBytes = 100L * 1024L,
                activeTcpStreams = 1,
                activeUdpSessions = 2,
                mode = ConnectionMode.FULL_LAPTOP,
                chainedTunnelMode = true,
                nowMs = t,
            ),
        )

        // Idle mode resets to ECO
        t += 1_000L
        assertEquals(
            SpeedGear.ECO,
            gov.sample(
                totalRelayedBytes = 100L * 1024L,
                activeTcpStreams = 0,
                activeUdpSessions = 0,
                mode = ConnectionMode.IDLE,
                chainedTunnelMode = false,
                nowMs = t,
            ),
        )
    }

    @Test
    fun `v57 fair share baseline ECO uses 64KB chunk and 512KB buffer and upshifts immediately on 5 streams`() {
        val gov = AdaptiveSpeedGovernor()
        val t = 2_000L
        val eco = gov.reset(ConnectionMode.FAIR_SHARE, nowMs = t)
        assertEquals(SpeedGear.ECO, eco)
        assertEquals(65_536, eco.copyChunkBytes)
        assertEquals(524_288, eco.socketBufferBytes)

        // Opening 5 browser tabs/connections immediately boosts to BOOST in Fair-Share
        val boosted = gov.sample(
            totalRelayedBytes = 64L * 1024L,
            activeTcpStreams = 5,
            activeUdpSessions = 0,
            mode = ConnectionMode.FAIR_SHARE,
            chainedTunnelMode = false,
            nowMs = t + 250L,
        )
        assertEquals(SpeedGear.BOOST, boosted)
        assertEquals(196_608, boosted.copyChunkBytes)
        assertEquals(786_432, boosted.socketBufferBytes)
    }
}
