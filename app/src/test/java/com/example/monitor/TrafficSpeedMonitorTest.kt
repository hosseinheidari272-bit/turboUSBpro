package com.example.monitor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrafficSpeedMonitorTest {

    @Test
    fun `calculates MB per sec and retains peak speed accurately`() {
        val monitor = TrafficSpeedMonitor()
        val t0 = 1_000_000L
        monitor.resetSession(
            initialSample = TrafficSample(mobileBytes = 10_000_000L, totalBytes = 10_000_000L, timestampMs = t0),
            initialRelayBytes = 0L,
        )

        // 5 MiB over 1000 ms => 5.00 MB/s
        val fiveMb = (5L * 1024L * 1024L)
        val snap1 = monitor.recordSample(
            sample = TrafficSample(mobileBytes = 10_000_000L + fiveMb, totalBytes = 10_000_000L + fiveMb, timestampMs = t0 + 1_000L),
            relayTotalBytes = fiveMb,
            isProxyActive = true,
        )
        assertEquals(5.0, snap1.currentMbPerSec, 0.01)
        assertEquals(5.0, snap1.peakMbPerSec, 0.01)
        assertEquals(fiveMb, snap1.sessionBytes)

        // Next second drops to 2 MiB/s -> current updates, peak remains 5.00 MB/s
        val twoMb = (2L * 1024L * 1024L)
        val snap2 = monitor.recordSample(
            sample = TrafficSample(
                mobileBytes = 10_000_000L + fiveMb + twoMb,
                totalBytes = 10_000_000L + fiveMb + twoMb,
                timestampMs = t0 + 2_000L,
            ),
            relayTotalBytes = fiveMb + twoMb,
            isProxyActive = true,
        )
        assertEquals(2.0, snap2.currentMbPerSec, 0.01)
        assertEquals(5.0, snap2.peakMbPerSec, 0.01)
        assertEquals(fiveMb + twoMb, snap2.sessionBytes)
        assertEquals(30, snap2.history.size)
    }

    @Test
    fun `handles counter resets safely without negative throughput or corrupted totals`() {
        val monitor = TrafficSpeedMonitor()
        val t0 = 5_000_000L
        monitor.resetSession(
            initialSample = TrafficSample(mobileBytes = 50_000_000L, totalBytes = 60_000_000L, timestampMs = t0),
            initialRelayBytes = 20_000_000L,
        )

        // Simulated counter reset where new counters are smaller than previous counters
        val snap = monitor.recordSample(
            sample = TrafficSample(mobileBytes = 1_000L, totalBytes = 1_000L, timestampMs = t0 + 1_000L),
            relayTotalBytes = 0L,
            isProxyActive = false,
        )

        assertEquals(0.0, snap.currentMbPerSec, 0.001)
        assertEquals(0L, snap.sessionBytes)
    }

    @Test
    fun `detects sustained bottleneck near 1_8 MB per sec and clears when speed breaks past cap`() {
        val monitor = TrafficSpeedMonitor()
        var time = 10_000L
        var relay = 0L
        monitor.resetSession(
            initialSample = TrafficSample(mobileBytes = 0L, totalBytes = 0L, timestampMs = time),
            initialRelayBytes = relay,
        )

        val plateauChunk = (1.8 * 1024 * 1024).toLong()
        var latest = monitor.snapshot.value
        repeat(6) {
            time += 1_000L
            relay += plateauChunk
            latest = monitor.recordSample(
                sample = TrafficSample(mobileBytes = relay, totalBytes = relay, timestampMs = time),
                relayTotalBytes = relay,
                isProxyActive = true,
            )
        }
        assertTrue(latest.bottleneckWarning)

        // Speed surges to 6 MB/s -> bottleneck warning clears
        time += 1_000L
        relay += 6L * 1024L * 1024L
        val fastSnap = monitor.recordSample(
            sample = TrafficSample(mobileBytes = relay, totalBytes = relay, timestampMs = time),
            relayTotalBytes = relay,
            isProxyActive = true,
        )
        assertFalse(fastSnap.bottleneckWarning)
    }
}
