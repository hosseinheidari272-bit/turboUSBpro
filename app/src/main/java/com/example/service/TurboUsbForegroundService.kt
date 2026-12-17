package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.engine.TurboEngineCoordinator
import com.example.engine.TurboUsbRuntimeRepository
import com.example.engine.VpnShieldController
import com.example.engine.WakeLockController
import com.example.model.AppLanguage
import com.example.model.ConnectionMode
import com.example.model.SpeedGear
import com.example.monitor.TrafficSpeedMonitor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale

class TurboUsbForegroundService : Service() {

    private val coordinator = TurboEngineCoordinator.instance
    private var serviceScope: CoroutineScope? = null
    private var tickerJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var activeLanguage: AppLanguage = AppLanguage.PERSIAN
    private var explicitDisableRequested: Boolean = false

    private val vpnController = object : VpnShieldController {
        override fun activateShield(whitelistedPackages: List<String>) {
            LocalPriorityVpnService.start(applicationContext, whitelistedPackages)
        }

        override fun deactivateShield() {
            LocalPriorityVpnService.stop(applicationContext)
        }
    }

    private val wakeLockController = object : WakeLockController {
        @Suppress("DEPRECATION")
        override fun acquire() {
            if (wakeLock?.isHeld != true) {
                runCatching {
                    val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return@runCatching
                    wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG).apply {
                        setReferenceCounted(false)
                        acquire(MAX_WAKELOCK_DURATION_MS)
                    }
                }
            }
            if (wifiLock?.isHeld != true) {
                runCatching {
                    val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return@runCatching
                    val lockType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                    } else {
                        WifiManager.WIFI_MODE_FULL_HIGH_PERF
                    }
                    wifiLock = wm.createWifiLock(lockType, WIFI_LOCK_TAG).apply {
                        setReferenceCounted(false)
                        acquire()
                    }
                }
            }
        }

        override fun release() {
            runCatching {
                if (wakeLock?.isHeld == true) {
                    wakeLock?.release()
                }
            }
            wakeLock = null
            runCatching {
                if (wifiLock?.isHeld == true) {
                    wifiLock?.release()
                }
            }
            wifiLock = null
        }
    }

    private fun applyAdaptiveGearHardware(gear: SpeedGear) {
        val currentMode = coordinator.mode.value
        if (currentMode == ConnectionMode.IDLE) {
            wakeLockController.release()
            return
        }
        val needBoostHardware = gear.highPerfLock || coordinator.shouldElevateIoAndWakeLock(currentMode)
        if (needBoostHardware) {
            wakeLockController.acquire()
        } else {
            wakeLockController.release()
        }
        runCatching {
            android.os.Process.setThreadPriority(
                if (gear.urgentPriority || needBoostHardware) {
                    android.os.Process.THREAD_PRIORITY_URGENT_DISPLAY
                } else {
                    android.os.Process.THREAD_PRIORITY_DEFAULT
                },
            )
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        TurboUsbRuntimeRepository.ensureInitialized(applicationContext)
        ensureNotificationChannel()
        serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        coordinator.proxyEngine.onSpeedGearChanged = { gear ->
            applyAdaptiveGearHardware(gear)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        intent?.getStringExtra(EXTRA_LANGUAGE)?.let { langName ->
            runCatching { activeLanguage = AppLanguage.valueOf(langName) }
        }

        when (intent?.action) {
            ACTION_START_FAIR_SHARE -> {
                explicitDisableRequested = false
                val elevate = coordinator.shouldElevateIoAndWakeLock(ConnectionMode.FAIR_SHARE)
                runCatching {
                    android.os.Process.setThreadPriority(
                        if (elevate) android.os.Process.THREAD_PRIORITY_URGENT_AUDIO
                        else android.os.Process.THREAD_PRIORITY_DEFAULT,
                    )
                }
                promoteToForeground(ConnectionMode.FAIR_SHARE, 0.0)
                coordinator.startFairShare(vpnController, wakeLockController)
                startNotificationTicker()
            }
            ACTION_START_FULL_LAPTOP -> {
                explicitDisableRequested = false
                val whitelist = intent.getStringArrayListExtra(EXTRA_WHITELIST_PACKAGES).orEmpty().toSet()
                runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO) }
                promoteToForeground(ConnectionMode.FULL_LAPTOP, 0.0)
                coordinator.startFullLaptop(whitelist, vpnController, wakeLockController)
                startNotificationTicker()
            }
            ACTION_REFRESH_SCENARIO -> {
                val currentMode = coordinator.mode.value
                if (currentMode != ConnectionMode.IDLE) {
                    val elevate = coordinator.shouldElevateIoAndWakeLock(currentMode)
                    runCatching {
                        android.os.Process.setThreadPriority(
                            if (elevate) android.os.Process.THREAD_PRIORITY_URGENT_AUDIO
                            else android.os.Process.THREAD_PRIORITY_DEFAULT,
                        )
                    }
                    if (elevate) wakeLockController.acquire() else wakeLockController.release()
                }
            }
            ACTION_UPDATE_LANGUAGE -> {
                val currentMode = coordinator.mode.value
                if (currentMode != ConnectionMode.IDLE) {
                    notifySafe(buildNotification(currentMode, TrafficSpeedMonitor.instance.snapshot.value.currentMbPerSec))
                }
            }
            ACTION_DISABLE_ALL -> {
                explicitDisableRequested = true
                performSafeDisableAndStop()
                return START_NOT_STICKY
            }
            null -> {
                // System restarted START_STICKY service after low-memory trim: resume foreground cleanly if active
                val currentMode = coordinator.mode.value
                if (currentMode != ConnectionMode.IDLE) {
                    promoteToForeground(currentMode, TrafficSpeedMonitor.instance.snapshot.value.currentMbPerSec)
                    startNotificationTicker()
                }
            }
        }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // STRICT RULE: Never stop the active foreground service or VPN when the user presses Back
        // or swipes the Activity out of Recents. Connection stays 100% alive until explicit Disable!
    }

    private fun startNotificationTicker() {
        tickerJob?.cancel()
        val monitor = TrafficSpeedMonitor.instance
        monitor.startTracking(coordinator.proxyEngine.telemetry)
        tickerJob = serviceScope?.launch {
            while (isActive) {
                val mode = coordinator.mode.value
                if (mode == ConnectionMode.IDLE) break
                val speed = monitor.snapshot.value.currentMbPerSec
                notifySafe(buildNotification(mode, speed))
                delay(1_000L)
            }
        }
    }

    private fun performSafeDisableAndStop() {
        runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DEFAULT) }
        tickerJob?.cancel()
        tickerJob = null
        TrafficSpeedMonitor.instance.stopTracking()
        coordinator.disableAllAndRollback(vpnController, wakeLockController)
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    private fun promoteToForeground(mode: ConnectionMode, speedMb: Double) {
        val notification = buildNotification(mode, speedMb)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }
    }

    private fun notifySafe(notification: Notification) {
        runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.notify(NOTIFICATION_ID, notification)
        }
    }

    private fun ensureNotificationChannel() {
        runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.notif_channel_name),
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = getString(R.string.notif_channel_desc)
                    setShowBadge(false)
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    private fun buildNotification(mode: ConnectionMode, speedMb: Double): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            100,
            Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val disableIntent = PendingIntent.getService(
            this,
            101,
            Intent(this, TurboUsbForegroundService::class.java).apply { action = ACTION_DISABLE_ALL },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val formattedSpeed = String.format(Locale.US, "%.2f MB/s", speedMb)
        val isPersian = activeLanguage == AppLanguage.PERSIAN
        val gear = coordinator.proxyEngine.adaptiveGovernor.currentGear
        val gearLabel = when (gear) {
            SpeedGear.ECO -> if (isPersian) "آرام" else "ECO"
            SpeedGear.CRUISE -> if (isPersian) "متعادل" else "CRUISE"
            SpeedGear.BOOST -> if (isPersian) "توربو" else "BOOST"
            SpeedGear.HYPER_SURGE -> if (isPersian) "حداکثر سرعت" else "HYPER"
        }
        val title = when (mode) {
            ConnectionMode.FULL_LAPTOP -> if (isPersian) "اتصال کامل لپ‌تاپ • $gearLabel" else "Full Laptop • $gearLabel"
            ConnectionMode.FAIR_SHARE -> if (isPersian) "اتصال منصفانه USB • $gearLabel" else "Fair Share • $gearLabel"
            ConnectionMode.IDLE -> "TurboUSB Pro"
        }
        val body = if (isPersian) {
            "سرعت لحظه‌ای: $formattedSpeed • افزایش سرعت پویا فعال"
        } else {
            "Live speed: $formattedSpeed • Adaptive speed boost active"
        }
        val disableLabel = if (isPersian) "غیرفعال کردن" else "Disable"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_upload_done)
            .setContentTitle(title)
            .setContentText(body)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .addAction(0, disableLabel, disableIntent)
            .build()
    }

    override fun onDestroy() {
        coordinator.proxyEngine.onSpeedGearChanged = null
        tickerJob?.cancel()
        tickerJob = null
        serviceScope?.cancel()
        serviceScope = null
        wakeLockController.release()
        if (explicitDisableRequested) {
            coordinator.disableAllAndRollback(vpnController, wakeLockController)
            TrafficSpeedMonitor.instance.stopTracking()
        }
        super.onDestroy()
    }

    companion object {
        const val ACTION_START_FAIR_SHARE = "com.example.action.START_FAIR_SHARE"
        const val ACTION_START_FULL_LAPTOP = "com.example.action.START_FULL_LAPTOP"
        const val ACTION_REFRESH_SCENARIO = "com.example.action.REFRESH_SCENARIO"
        const val ACTION_DISABLE_ALL = "com.example.action.DISABLE_ALL"
        const val ACTION_UPDATE_LANGUAGE = "com.example.action.UPDATE_LANGUAGE"
        const val EXTRA_WHITELIST_PACKAGES = "extra_whitelist_packages"
        const val EXTRA_LANGUAGE = "extra_language"

        private const val CHANNEL_ID = "turbousb_active_channel"
        private const val NOTIFICATION_ID = 4201
        private const val WAKE_LOCK_TAG = "TurboUSBPro::LaptopPriorityWakeLock"
        private const val WIFI_LOCK_TAG = "TurboUSBPro::LowLatencyWifiLock"
        private const val MAX_WAKELOCK_DURATION_MS = 12 * 60 * 60 * 1000L

        fun startFairShare(context: Context, language: AppLanguage) {
            val intent = Intent(context, TurboUsbForegroundService::class.java).apply {
                action = ACTION_START_FAIR_SHARE
                putExtra(EXTRA_LANGUAGE, language.name)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun startFullLaptop(context: Context, whitelist: Set<String>, language: AppLanguage) {
            val intent = Intent(context, TurboUsbForegroundService::class.java).apply {
                action = ACTION_START_FULL_LAPTOP
                putStringArrayListExtra(EXTRA_WHITELIST_PACKAGES, ArrayList(whitelist))
                putExtra(EXTRA_LANGUAGE, language.name)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun refreshScenario(context: Context) {
            if (TurboEngineCoordinator.instance.mode.value == ConnectionMode.IDLE) return
            val intent = Intent(context, TurboUsbForegroundService::class.java).apply {
                action = ACTION_REFRESH_SCENARIO
            }
            runCatching { context.startService(intent) }
        }

        fun updateLanguage(context: Context, language: AppLanguage) {
            if (TurboEngineCoordinator.instance.mode.value == ConnectionMode.IDLE) return
            val intent = Intent(context, TurboUsbForegroundService::class.java).apply {
                action = ACTION_UPDATE_LANGUAGE
                putExtra(EXTRA_LANGUAGE, language.name)
            }
            runCatching { context.startService(intent) }
        }

        fun disableAll(context: Context) {
            val intent = Intent(context, TurboUsbForegroundService::class.java).apply {
                action = ACTION_DISABLE_ALL
            }
            runCatching { context.startService(intent) }
        }
    }
}
