package com.example.model

enum class ConnectionMode {
    IDLE,
    FAIR_SHARE,
    FULL_LAPTOP,
}

enum class VpnScenario {
    LAPTOP_VPN,
    PHONE_VPN,
    DOUBLE_VPN,
}

enum class AppLanguage {
    PERSIAN,
    ENGLISH,
}

enum class SpeedGear(
    val level: Int,
    val copyChunkBytes: Int,
    val socketBufferBytes: Int,
    val maxStreams: Int,
    val highPerfLock: Boolean,
    val urgentPriority: Boolean,
) {
    ECO(
        level = 1,
        copyChunkBytes = 65_536,
        socketBufferBytes = 524_288,
        maxStreams = 256,
        highPerfLock = false,
        urgentPriority = false,
    ),
    CRUISE(
        level = 2,
        copyChunkBytes = 131_072,
        socketBufferBytes = 524_288,
        maxStreams = 384,
        highPerfLock = false,
        urgentPriority = false,
    ),
    BOOST(
        level = 3,
        copyChunkBytes = 196_608,
        socketBufferBytes = 786_432,
        maxStreams = 512,
        highPerfLock = true,
        urgentPriority = true,
    ),
    HYPER_SURGE(
        level = 4,
        copyChunkBytes = 262_144,
        socketBufferBytes = 1_048_576,
        maxStreams = 512,
        highPerfLock = true,
        urgentPriority = true,
    ),
}

data class UsbConnectionStatus(
    val connected: Boolean = false,
    val configured: Boolean = false,
    val tetheringActive: Boolean = false,
)

data class SpeedSnapshot(
    val currentMbPerSec: Double = 0.0,
    val peakMbPerSec: Double = 0.0,
    val sessionBytes: Long = 0L,
    val relayBytes: Long = 0L,
    val sessionSeconds: Long = 0L,
    val history: List<Float> = List(30) { 0f },
    val bottleneckWarning: Boolean = false,
)

data class InstalledAppInfo(
    val packageName: String,
    val label: String,
)

data class PermissionStatus(
    val notificationGranted: Boolean = false,
    val vpnGranted: Boolean = false,
    val batteryUnrestricted: Boolean = false,
) {
    // Never require local VPN permission to enter dashboard (Mode 2 & Mode 3 phone VPN users do not need it!)
    val allCoreGranted: Boolean
        get() = notificationGranted
}

data class ProxyTelemetry(
    val isRunning: Boolean = false,
    val httpPort: Int = 18080,
    val socksPort: Int = 18088,
    val udpRelayPort: Int = 18089,
    val legacyMirrorPort: Int = 0,
    val bufferBytes: Int = 524_288,
    val copyChunkBytes: Int = 131_072,
    val activeConnections: Int = 0,
    val activeUdpSessions: Int = 0,
    val totalConnections: Long = 0L,
    val relayedBytes: Long = 0L,
    val chainedTunnelOptimized: Boolean = false,
    val speedGear: SpeedGear = SpeedGear.CRUISE,
)

data class DiagnosticLogEntry(
    val timestampMs: Long,
    val message: String,
)

data class TurboUsbUiState(
    val language: AppLanguage = AppLanguage.PERSIAN,
    val showPermissionGateway: Boolean = true,
    val canNavigateBackFromGateway: Boolean = false,
    val permissions: PermissionStatus = PermissionStatus(),
    val vpnScenario: VpnScenario = VpnScenario.LAPTOP_VPN,
    val externalPhoneVpnActive: Boolean = false,
    val autoSwitchedToPhoneVpnNotice: Boolean = false,
    val connectionMode: ConnectionMode = ConnectionMode.IDLE,
    val usbStatus: UsbConnectionStatus = UsbConnectionStatus(),
    val speedSnapshot: SpeedSnapshot = SpeedSnapshot(),
    val proxyTelemetry: ProxyTelemetry = ProxyTelemetry(),
    val installedApps: List<InstalledAppInfo> = emptyList(),
    val whitelistedPackages: Set<String> = emptySet(),
    val diagnosticLogs: List<DiagnosticLogEntry> = emptyList(),
    val statusFeedback: String? = null,
)
