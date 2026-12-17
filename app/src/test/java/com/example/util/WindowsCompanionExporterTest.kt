package com.example.util

import org.junit.Assert.assertTrue
import org.junit.Test

class WindowsCompanionExporterTest {

    @Test
    fun `generated v2 menu script includes 4 options Google ADB auto-download PdaNet cleaner AegisNet mode and rollback`() {
        val script = WindowsCompanionExporter.buildBatchScript(httpPort = 8080, socksPort = 10808)

        // Menu & encoding
        assertTrue(script.contains("chcp 65001"))
        assertTrue(script.contains("[1]"))
        assertTrue(script.contains("[2]"))
        assertTrue(script.contains("[3]"))
        assertTrue(script.contains("[4]"))
        assertTrue(script.contains("[0]"))
        assertTrue(script.contains("AegisNet One"))

        // Auto Google platform-tools download & resolution order
        assertTrue(script.contains("https://dl.google.com/android/repository/platform-tools-latest-windows.zip"))
        assertTrue(script.contains("%TOOLS_DIR%\\platform-tools"))
        assertTrue(script.contains("PdaNetPC.exe"))

        // Option [1] ensures proxy is cleared for AegisNet One + optional TTL=65
        assertTrue(script.contains(":MODE_LAPTOP_VPN"))
        assertTrue(script.contains(":CLEAR_WINDOWS_PROXY"))
        assertTrue(script.contains("defaultcurhoplimit=65"))

        // Option [2] forwards ports + sets proxy + .ir bypass + WinINet refresh
        assertTrue(script.contains(":MODE_PHONE_VPN"))
        assertTrue(script.contains("forward tcp:8080 tcp:8080"))
        assertTrue(script.contains("forward tcp:10808 tcp:10808"))
        assertTrue(script.contains("/v ProxyEnable /t REG_DWORD /d 1 /f"))
        assertTrue(script.contains("127.0.0.1:8080"))
        assertTrue(script.contains("*.ir"))
        assertTrue(script.contains("InternetSetOptionW"))

        // Option [3] creates Desktop shortcut
        assertTrue(script.contains("TurboUSB Laptop.lnk"))

        // Unconditional cleanup & TTL=128 rollback
        assertTrue(script.contains(":CLEANUP_ALL"))
        assertTrue(script.contains("/v ProxyEnable /t REG_DWORD /d 0 /f"))
        assertTrue(script.contains("defaultcurhoplimit=128"))
        assertTrue(script.contains("forward --remove-all"))
    }
}
