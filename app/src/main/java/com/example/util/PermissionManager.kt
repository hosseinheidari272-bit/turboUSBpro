package com.example.util

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.example.model.InstalledAppInfo
import com.example.model.PermissionStatus
import com.example.monitor.ExternalVpnDetector
import com.example.service.LocalPriorityVpnService

object PermissionManager {

    private const val PREFS_NAME = "turbousb_prefs"
    private const val KEY_VPN_CONSENT_RECORDED = "vpn_consent_recorded"

    /**
     * CRITICAL ANDROID VPN SAFETY RULE:
     * NEVER call VpnService.prepare(context) inside checkPermissions()!
     * On Android OS, calling VpnService.prepare(context) when your app already holds VPN consent
     * IMMEDIATELY REVOKES AND KILLS the user's currently active third-party phone VPN (v2rayNG,
     * Hiddify, Proton, etc.)!
     * Therefore, checkPermissions() reads ONLY our harmless local flag and NEVER touches VpnService!
     */
    fun checkPermissions(context: Context): PermissionStatus {
        return PermissionStatus(
            notificationGranted = isNotificationGranted(context),
            vpnGranted = isVpnConsentRecorded(context),
            batteryUnrestricted = isBatteryUnrestricted(context),
        )
    }

    fun isNotificationGranted(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) == PackageManager.PERMISSION_GRANTED
            }.getOrDefault(false)
        } else {
            true
        }
    }

    fun isVpnConsentRecorded(context: Context): Boolean {
        return runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_VPN_CONSENT_RECORDED, false)
        }.getOrDefault(false)
    }

    fun recordVpnConsent(context: Context, granted: Boolean) {
        runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_VPN_CONSENT_RECORDED, granted)
                .apply()
        }
    }

    /**
     * IRONCLAD GUARDED VPN PREPARE:
     * NEVER calls VpnService.prepare(context) if ANY external third-party phone VPN is active!
     * Returns null (and does NOT touch Android's VPN slot) whenever a third-party phone VPN is running.
     */
    fun prepareVpnIntentSafely(context: Context): Intent? {
        if (ExternalVpnDetector.detectAnyActiveVpnNow(context, ownShieldActive = LocalPriorityVpnService.isTunnelRunning)) {
            return null
        }
        val intent = runCatching { VpnService.prepare(context) }.getOrNull()
        if (intent == null) {
            // Prepare succeeded without needing a dialog -> consent is active
            recordVpnConsent(context, true)
        }
        return intent
    }

    fun isBatteryUnrestricted(context: Context): Boolean {
        return runCatching {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
            pm.isIgnoringBatteryOptimizations(context.packageName)
        }.getOrDefault(false)
    }

    fun createBatteryOptimizationIntent(context: Context): Intent {
        val candidates = listOf(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:${context.packageName}")
            },
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
            },
            Intent(Settings.ACTION_SETTINGS),
        )
        return firstResolvable(context, candidates)
    }

    fun createUsbTetheringSettingsIntent(context: Context): Intent {
        val candidates = listOf(
            Intent().apply {
                component = ComponentName("com.android.settings", "com.android.settings.TetherSettings")
            },
            Intent(Settings.ACTION_WIRELESS_SETTINGS),
            Intent(Settings.ACTION_SETTINGS),
        )
        return firstResolvable(context, candidates)
    }

    fun createDeveloperOptionsIntent(context: Context): Intent {
        val candidates = listOf(
            Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS),
            Intent(Settings.ACTION_DEVICE_INFO_SETTINGS),
            Intent(Settings.ACTION_SETTINGS),
        )
        return firstResolvable(context, candidates)
    }

    fun createDataSaverSettingsIntent(context: Context): Intent {
        val candidates = listOf(
            Intent("android.settings.DATA_SAVER_SETTINGS"),
            Intent(Settings.ACTION_IGNORE_BACKGROUND_DATA_RESTRICTIONS_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
            },
            Intent(Settings.ACTION_WIRELESS_SETTINGS),
            Intent(Settings.ACTION_SETTINGS),
        )
        return firstResolvable(context, candidates)
    }

    fun safeStartActivity(context: Context, vararg intents: Intent): Boolean {
        val allCandidates = intents.toList() + listOf(
            Intent(Settings.ACTION_WIRELESS_SETTINGS),
            Intent(Settings.ACTION_SETTINGS),
        )
        for (intent in allCandidates) {
            val launched = runCatching {
                context.startActivity(intent)
                true
            }.getOrDefault(false)
            if (launched) return true
        }
        return false
    }

    private fun firstResolvable(context: Context, candidates: List<Intent>): Intent {
        val pm = context.packageManager
        for (intent in candidates) {
            val resolved = runCatching { intent.resolveActivity(pm) != null }.getOrDefault(false)
            if (resolved) return intent
        }
        return Intent(Settings.ACTION_SETTINGS)
    }

    fun loadLaunchableApps(context: Context): List<InstalledAppInfo> {
        return runCatching {
            val pm = context.packageManager
            val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(mainIntent, PackageManager.ResolveInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(mainIntent, 0)
            }

            resolved
                .mapNotNull { info ->
                    val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                    if (pkg == context.packageName) return@mapNotNull null
                    val label = info.loadLabel(pm).toString().trim().ifEmpty { pkg }
                    InstalledAppInfo(packageName = pkg, label = label)
                }
                .distinctBy { it.packageName }
                .sortedBy { it.label.lowercase() }
        }.getOrDefault(emptyList())
    }
}
