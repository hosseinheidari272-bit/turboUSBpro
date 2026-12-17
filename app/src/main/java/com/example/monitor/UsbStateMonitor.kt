package com.example.monitor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import com.example.model.UsbConnectionStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.NetworkInterface

class UsbStateMonitor {
    private val _status = MutableStateFlow(UsbConnectionStatus())
    val status: StateFlow<UsbConnectionStatus> = _status.asStateFlow()

    private var receiver: BroadcastReceiver? = null
    private var appContext: Context? = null

    fun start(context: Context) {
        if (receiver != null) return
        val ctx = context.applicationContext
        appContext = ctx

        val filter = IntentFilter(ACTION_USB_STATE)
        val sticky = runCatching {
            ContextCompat.registerReceiver(ctx, null, filter, ContextCompat.RECEIVER_EXPORTED)
        }.getOrNull()
        updateFromIntent(sticky)

        val rx = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == ACTION_USB_STATE) {
                    updateFromIntent(intent)
                }
            }
        }
        receiver = rx
        runCatching {
            ContextCompat.registerReceiver(ctx, rx, filter, ContextCompat.RECEIVER_EXPORTED)
        }
    }

    fun refresh() {
        val ctx = appContext ?: return
        val sticky = runCatching {
            ContextCompat.registerReceiver(
                ctx,
                null,
                IntentFilter(ACTION_USB_STATE),
                ContextCompat.RECEIVER_EXPORTED,
            )
        }.getOrNull()
        updateFromIntent(sticky)
    }

    fun stop() {
        val ctx = appContext
        val rx = receiver
        if (ctx != null && rx != null) {
            runCatching { ctx.unregisterReceiver(rx) }
        }
        receiver = null
        appContext = null
    }

    private fun updateFromIntent(intent: Intent?) {
        val connected = intent?.getBooleanExtra(USB_CONNECTED, false) ?: false
        val configured = intent?.getBooleanExtra(USB_CONFIGURED, false) ?: false
        val rndis = intent?.getBooleanExtra(USB_FUNCTION_RNDIS, false) ?: false
        val hasRndisIface = detectActiveUsbNetworkInterface()
        _status.value = UsbConnectionStatus(
            connected = connected || hasRndisIface,
            configured = configured || hasRndisIface,
            tetheringActive = rndis || hasRndisIface,
        )
    }

    private fun detectActiveUsbNetworkInterface(): Boolean {
        return runCatching {
            val ifaces = NetworkInterface.getNetworkInterfaces() ?: return false
            while (ifaces.hasMoreElements()) {
                val iface = ifaces.nextElement()
                val name = iface.name.lowercase()
                if (iface.isUp && !iface.isLoopback && (name.startsWith("rndis") || name.startsWith("usb"))) {
                    return true
                }
            }
            false
        }.getOrDefault(false)
    }

    companion object {
        const val ACTION_USB_STATE = "android.hardware.usb.action.USB_STATE"
        const val USB_CONNECTED = "connected"
        const val USB_CONFIGURED = "configured"
        const val USB_FUNCTION_RNDIS = "rndis"
    }
}
