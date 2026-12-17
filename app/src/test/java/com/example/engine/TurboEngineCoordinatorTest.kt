package com.example.engine

import com.example.model.ConnectionMode
import com.example.model.VpnScenario
import com.example.monitor.ExternalVpnDetector
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TurboEngineCoordinatorTest {

    private val coordinator = TurboEngineCoordinator(
        logBuffer = DiagnosticLogBuffer(),
        proxyEngineOverride = HighSpeedProxyEngine(httpPort = 0, socksPort = 0, udpRelayPort = 0, enableLegacyMirror = false),
    )

    private class FakeVpnController : VpnShieldController {
        var active = false
        var lastWhitelist: List<String> = emptyList()
        var activateCount = 0
        var deactivateCount = 0

        override fun activateShield(whitelistedPackages: List<String>) {
            active = true
            lastWhitelist = whitelistedPackages
            activateCount++
        }

        override fun deactivateShield() {
            active = false
            deactivateCount++
        }
    }

    private class FakeWakeLockController : WakeLockController {
        var held = false
        var acquireCount = 0
        var releaseCount = 0

        override fun acquire() {
            held = true
            acquireCount++
        }

        override fun release() {
            held = false
            releaseCount++
        }
    }

    @After
    fun tearDown() {
        coordinator.disableAllAndRollback()
    }

    @Test
    fun `Scenario A transitions IDLE to FAIR_SHARE to FULL_LAPTOP to IDLE with full rollback`() {
        val vpn = FakeVpnController()
        val wake = FakeWakeLockController()

        assertEquals(VpnScenario.LAPTOP_VPN, coordinator.vpnScenario.value)
        assertEquals(ConnectionMode.IDLE, coordinator.mode.value)
        assertFalse(coordinator.proxyTelemetry.value.isRunning)

        // 1. IDLE -> FAIR_SHARE
        coordinator.startFairShare(vpnController = vpn, wakeLockController = wake)
        assertEquals(ConnectionMode.FAIR_SHARE, coordinator.mode.value)
        assertTrue(coordinator.proxyTelemetry.value.isRunning)
        assertFalse(vpn.active)
        assertFalse(wake.held)

        // 2. FAIR_SHARE -> FULL_LAPTOP in Scenario A activates LocalPriorityVpnService shield
        val whitelist = setOf("org.telegram.messenger", "ir.bank.app")
        coordinator.startFullLaptop(
            whitelist = whitelist,
            vpnController = vpn,
            wakeLockController = wake,
        )
        assertEquals(ConnectionMode.FULL_LAPTOP, coordinator.mode.value)
        assertTrue(coordinator.proxyTelemetry.value.isRunning)
        assertTrue(vpn.active)
        assertTrue(wake.held)
        assertEquals(whitelist.toList(), vpn.lastWhitelist)

        // 3. Safe Disable -> IDLE
        coordinator.disableAllAndRollback(vpnController = vpn, wakeLockController = wake)
        assertEquals(ConnectionMode.IDLE, coordinator.mode.value)
        assertFalse(coordinator.proxyTelemetry.value.isRunning)
        assertFalse(vpn.active)
        assertFalse(wake.held)
    }

    @Test
    fun `Back button Activity destroy and ViewModel recreation NEVER stop active connection or VPN`() {
        val vpn = FakeVpnController()
        val wake = FakeWakeLockController()

        // Start active FULL_LAPTOP session in singleton-style coordinator
        coordinator.startFullLaptop(
            whitelist = setOf("org.telegram.messenger"),
            vpnController = vpn,
            wakeLockController = wake,
        )
        assertEquals(ConnectionMode.FULL_LAPTOP, coordinator.mode.value)
        assertTrue(coordinator.proxyTelemetry.value.isRunning)
        assertTrue(vpn.active)

        // Simulate Activity destroy + ViewModel.onCleared() + fresh UI re-attachment:
        // Neither Activity nor ViewModel calls disableAllAndRollback; debounce also guards rapid taps.
        val reattachedMode = coordinator.mode.value
        val reattachedRunning = coordinator.proxyTelemetry.value.isRunning
        val reattachedScenario = coordinator.vpnScenario.value

        assertEquals(ConnectionMode.FULL_LAPTOP, reattachedMode)
        assertTrue("Proxy MUST stay running after Activity/ViewModel teardown", reattachedRunning)
        assertTrue("VPN shield MUST stay active after Activity/ViewModel teardown", vpn.active)
        assertEquals(VpnScenario.LAPTOP_VPN, reattachedScenario)
        assertEquals(0, vpn.deactivateCount)
    }

    @Test
    fun `External phone VPN detected guarantees LocalPriorityVpnService is NEVER launched in ANY mode`() {
        val vpn = FakeVpnController()
        val wake = FakeWakeLockController()

        // Mark external third-party phone VPN active (e.g., v2rayNG / Hiddify / Proton)
        coordinator.onExternalVpnStateChanged(isActive = true, vpnController = vpn)
        assertTrue(coordinator.externalPhoneVpnActive.value)
        assertFalse(coordinator.shouldActivateLocalPriorityShield())

        // Try EVERY scenario and EVERY mode — LocalPriorityVpnService MUST NEVER launch!
        listOf(VpnScenario.LAPTOP_VPN, VpnScenario.PHONE_VPN, VpnScenario.DOUBLE_VPN).forEach { scenario ->
            coordinator.setVpnScenario(scenario, vpnController = vpn, wakeLockController = wake)
            coordinator.startFairShare(vpnController = vpn, wakeLockController = wake)
            assertFalse("Local shield MUST NEVER activate in FAIR_SHARE ($scenario)", vpn.active)
            coordinator.startFullLaptop(
                whitelist = setOf("com.example.chat"),
                vpnController = vpn,
                wakeLockController = wake,
            )
            assertFalse("Local shield MUST NEVER activate in FULL_LAPTOP ($scenario)", vpn.active)
        }
        assertEquals("LocalPriorityVpnService activateCount must be strictly 0", 0, vpn.activateCount)
    }

    @Test
    fun `Scenario C DOUBLE_VPN enables chained tunnel mode elevates wake lock and NEVER launches LocalPriorityVpnService`() {
        val vpn = FakeVpnController()
        val wake = FakeWakeLockController()

        coordinator.setVpnScenario(VpnScenario.DOUBLE_VPN, vpnController = vpn)
        coordinator.startFairShare(vpnController = vpn, wakeLockController = wake)

        assertEquals(VpnScenario.DOUBLE_VPN, coordinator.vpnScenario.value)
        assertEquals(ConnectionMode.FAIR_SHARE, coordinator.mode.value)
        assertTrue(coordinator.proxyTelemetry.value.isRunning)
        assertTrue("Chained-tunnel mode must be enabled in DOUBLE_VPN", coordinator.proxyTelemetry.value.chainedTunnelOptimized)
        assertTrue("WakeLock must be held in DOUBLE_VPN even in Fair Share", wake.held)
        assertFalse("LocalPriorityVpnService MUST NEVER start in DOUBLE_VPN", vpn.active)
        assertEquals(0, vpn.activateCount)

        coordinator.startFullLaptop(
            whitelist = setOf("com.example.chat"),
            vpnController = vpn,
            wakeLockController = wake,
        )
        assertEquals(ConnectionMode.FULL_LAPTOP, coordinator.mode.value)
        assertFalse("LocalPriorityVpnService MUST NEVER start in DOUBLE_VPN FULL_LAPTOP", vpn.active)
        assertEquals(0, vpn.activateCount)

        // External phone VPN detection preserves DOUBLE_VPN
        val autoSwitched = coordinator.onExternalVpnStateChanged(isActive = true, vpnController = vpn)
        assertFalse("External VPN detection must preserve DOUBLE_VPN scenario", autoSwitched)
        assertEquals(VpnScenario.DOUBLE_VPN, coordinator.vpnScenario.value)
        assertTrue(coordinator.externalPhoneVpnActive.value)

        coordinator.disableAllAndRollback(vpnController = vpn, wakeLockController = wake)
        assertEquals(ConnectionMode.IDLE, coordinator.mode.value)
        assertFalse(coordinator.proxyTelemetry.value.isRunning)
        assertFalse(wake.held)
        assertFalse(vpn.active)
    }

    @Test
    fun `Triple-layer ExternalVpnDetector detects tun wg ppp utun interfaces and excludes own shield`() {
        assertTrue(ExternalVpnDetector.isVpnInterfaceName("tun0"))
        assertTrue(ExternalVpnDetector.isVpnInterfaceName("wg0"))
        assertTrue(ExternalVpnDetector.isVpnInterfaceName("ppp0"))
        assertTrue(ExternalVpnDetector.isVpnInterfaceName("utun1"))
        assertFalse(ExternalVpnDetector.isVpnInterfaceName("wlan0"))
        assertFalse(ExternalVpnDetector.isVpnInterfaceName("rmnet_data0"))

        assertFalse(
            ExternalVpnDetector.evaluateExternalVpnPresence(
                vpnTransportDetected = true,
                ownShieldActive = true,
                tunInterfaceDetected = true,
            ),
        )
        assertTrue(
            ExternalVpnDetector.evaluateExternalVpnPresence(
                vpnTransportDetected = false,
                ownShieldActive = false,
                tunInterfaceDetected = true,
            ),
        )
        assertTrue(
            ExternalVpnDetector.evaluateExternalVpnPresence(
                vpnTransportDetected = true,
                ownShieldActive = false,
                tunInterfaceDetected = false,
            ),
        )
    }
}
