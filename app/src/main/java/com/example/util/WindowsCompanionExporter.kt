package com.example.util

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.example.engine.HighSpeedProxyEngine
import java.io.File
import java.nio.charset.StandardCharsets

data class ExportedScriptResult(
    val shareUri: Uri,
    val savedToDownloads: Boolean,
    val displayLocation: String,
)

object WindowsCompanionExporter {

    const val SCRIPT_FILENAME = "TurboUSB_Laptop.bat"

    fun buildBatchScript(
        httpPort: Int = HighSpeedProxyEngine.DEFAULT_HTTP_PORT,
        socksPort: Int = HighSpeedProxyEngine.DEFAULT_SOCKS_PORT,
    ): String {
        val d = '$'
        val raw = """
@echo off
setlocal EnableExtensions EnableDelayedExpansion
chcp 65001 >nul
cd /d "%~dp0"
title TurboUSB Pro v2.0 — Laptop Control Center
color 0B

set "TOOLS_DIR=%~dp0tools"
set "PT_DIR=%TOOLS_DIR%\platform-tools"
set "ADB_CMD="
set "TTL_MODIFIED=0"

:MENU
cls
echo ============================================================
echo            TurboUSB Pro v2.0 - Laptop Control Center
echo ============================================================
echo  [1] Ettesal baraye AegisNet One / VPN rooye Laptop (MAX RAW SPEED)
echo      - Direct wire-speed USB (NO Windows proxy clash with AegisNet One!)
echo      - Opens phone USB Tethering automatically ^& boosts Windows TCP speed
echo      - Optional carrier anti-throttle (TTL=65) when run as Admin
echo.
echo  [2] Enteghal VPN Gooshi be Laptop ba Hadaksar Sorat (Replace PdaNet)
echo      - Uses latest high-speed USB tunnel (breaks 2 MB/s PdaNet cap!)
echo      - Sets Windows proxy automatically (Iranian *.ir sites stay direct)
echo      - Auto-restores normal Windows internet safely when closed
echo.
echo  [3] Amadesazi Offline Yek-Bare (Download Fast Google USB Engine)
echo      - Run ONCE while online so [1] and [2] work 100%% offline forever
echo      - Creates Desktop shortcut (TurboUSB Laptop.lnk)
echo.
echo  [4] Gha't va Bazgasht Kamel be Halat Adi (Safe Full Reset)
echo      - Resets Windows proxy, restores default TTL=128 ^& cleans USB tunnels
echo.
echo  [0] Khorooj (Exit - Auto-Cleans Everything Safely)
echo ============================================================
echo.
set "CHOICE="
set /p "CHOICE=Shomare gozine ra vared konid [1/2/3/4/0]: "

if "%CHOICE%"=="1" goto :MODE_LAPTOP_VPN
if "%CHOICE%"=="2" goto :MODE_PHONE_VPN
if "%CHOICE%"=="3" goto :OFFLINE_SETUP
if "%CHOICE%"=="4" goto :SAFE_RESET_MENU
if "%CHOICE%"=="0" goto :EXIT_CLEAN
goto :MENU

:MODE_LAPTOP_VPN
cls
echo [Mode 1] AegisNet One / VPN rooye Laptop (MAX RAW SPEED)
echo.
call :CLEAN_PDANET_CONFLICT
call :CLEAR_WINDOWS_PROXY
echo [OK] Windows proxy cleared so AegisNet One runs with zero conflict.

net session >nul 2>&1
if %errorlevel%==0 (
    echo [Admin] Applying high-speed TCP tuning ^& carrier anti-throttle (TTL=65)...
    netsh int tcp set global autotuninglevel=normal >nul 2>nul
    netsh int ipv4 set glob defaultcurhoplimit=65 >nul 2>nul
    set "TTL_MODIFIED=1"
) else (
    echo [Info] Not running as Admin - skipping optional TTL=65 carrier tweak.
)

call :RESOLVE_ADB_OPTIONAL
if defined ADB_CMD (
    echo [USB] Opening USB Tethering settings on your phone...
    "%ADB_CMD%" start-server >nul 2>nul
    "%ADB_CMD%" get-state >nul 2>nul
    if !errorlevel!==0 (
        "%ADB_CMD%" shell am start -n com.android.settings/.TetherSettings >nul 2>nul
        if errorlevel 1 (
            "%ADB_CMD%" shell am start -a android.settings.WIRELESS_SETTINGS >nul 2>nul
        )
    ) else (
        echo [!] Phone USB debugging not authorized or not plugged yet.
        echo     Simply enable "USB Tethering" manually in phone settings!
    )
) else (
    echo [Info] Direct USB Tethering mode: turn ON "USB Tethering" on your phone now.
)

echo.
echo ============================================================
echo  AMADE AST! Now turn ON AegisNet One (or your Laptop VPN).
echo  Direct raw cellular speed active with ZERO proxy clash!
echo  Baraye bazgasht be menu ya gha't kardan yek kelid bezanid...
echo ============================================================
pause >nul
call :CLEANUP_ALL
goto :MENU

:MODE_PHONE_VPN
cls
echo [Mode 2] Enteghal VPN Gooshi be Laptop ba Hadaksar Sorat
echo.
call :CLEAN_PDANET_CONFLICT
call :RESOLVE_ADB_REQUIRED
if errorlevel 1 (
    echo [!] Unable to prepare ADB engine. Returning to menu...
    pause
    goto :MENU
)

echo [1/3] Checking modern ADB connection ^& forwarding collision-free ports...
"%ADB_CMD%" start-server >nul 2>nul
"%ADB_CMD%" wait-for-device
"%ADB_CMD%" forward --remove-all >nul 2>nul
"%ADB_CMD%" forward tcp:$httpPort tcp:$httpPort
if errorlevel 1 (
    echo [!] Failed to forward port $httpPort. Make sure USB Debugging is allowed on phone!
    call :CLEANUP_ALL
    pause
    goto :MENU
)
"%ADB_CMD%" forward tcp:$socksPort tcp:$socksPort

echo [2/3] Setting high-speed Windows proxy (127.0.0.1:$httpPort, *.ir direct)...
reg add "HKCU\Software\Microsoft\Windows\CurrentVersion\Internet Settings" /v ProxyEnable /t REG_DWORD /d 1 /f >nul
reg add "HKCU\Software\Microsoft\Windows\CurrentVersion\Internet Settings" /v ProxyServer /t REG_SZ /d "127.0.0.1:$httpPort" /f >nul
reg add "HKCU\Software\Microsoft\Windows\CurrentVersion\Internet Settings" /v ProxyOverride /t REG_SZ /d "localhost;127.*;*.ir;<local>" /f >nul
call :REFRESH_WININET

echo.
echo [3/3] MOTTESEL SHOD! In panjere ra nabandid.
echo       HTTP Proxy : 127.0.0.1:$httpPort
echo       SOCKS5     : 127.0.0.1:$socksPort
echo       Baraye gha't kardan yek kelid bezanid...
echo.
pause >nul
call :CLEANUP_ALL
goto :MENU

:OFFLINE_SETUP
cls
echo [Mode 3] Amadesazi Offline Yek-Bare (Google High-Speed USB Engine)
echo.
call :DOWNLOAD_GOOGLE_PLATFORM_TOOLS
if errorlevel 1 (
    echo [!] Download failed. Check laptop internet connection and try again.
    pause
    goto :MENU
)
echo [Verifying] "%PT_DIR%\adb.exe" version
"%PT_DIR%\adb.exe" version
echo.
echo [Creating] Desktop shortcut (TurboUSB Laptop.lnk)...
powershell -NoProfile -Command "${d}ws = New-Object -ComObject WScript.Shell; ${d}desk = [Environment]::GetFolderPath('Desktop'); ${d}sc = ${d}ws.CreateShortcut((Join-Path ${d}desk 'TurboUSB Laptop.lnk')); ${d}sc.TargetPath = '%~f0'; ${d}sc.WorkingDirectory = '%~dp0'; ${d}sc.Description = 'TurboUSB Pro v2.0 Laptop Control Center'; ${d}sc.Save()" >nul 2>nul
if %errorlevel%==0 (
    echo [OK] Desktop shortcut created: TurboUSB Laptop.lnk
) else (
    echo [Info] Could not create Desktop shortcut automatically.
)
echo.
echo Amadesazi kamel shod! Az in be bad [1] va [2] 100%% offline kar mikonand.
pause
goto :MENU

:SAFE_RESET_MENU
cls
echo [Mode 4] Safe Full Reset...
call :CLEANUP_ALL
echo [OK] Windows proxy disabled, TTL restored, and USB tunnels cleared.
pause
goto :MENU

:EXIT_CLEAN
call :CLEANUP_ALL
exit /b 0

:CLEAN_PDANET_CONFLICT
tasklist /FI "IMAGENAME eq PdaNetPC.exe" 2>nul | find /I "PdaNetPC.exe" >nul
if %errorlevel%==0 (
    echo [Notice] Stopping conflicting PdaNetPC.exe so USB port runs at full speed...
    taskkill /F /IM PdaNetPC.exe >nul 2>nul
)
exit /b 0

:RESOLVE_ADB_OPTIONAL
set "ADB_CMD="
if exist "%PT_DIR%\adb.exe" (
    set "ADB_CMD=%PT_DIR%\adb.exe"
    exit /b 0
)
for /f "delims=" %%I in ('where adb 2^>nul') do (
    if not defined ADB_CMD set "ADB_CMD=%%I"
)
if defined ADB_CMD exit /b 0
if exist "C:\Program Files (x86)\PdaNet for Android\adb.exe" (
    set "ADB_CMD=C:\Program Files (x86)\PdaNet for Android\adb.exe"
    exit /b 0
)
if exist "C:\Program Files\PdaNet for Android\adb.exe" (
    set "ADB_CMD=C:\Program Files\PdaNet for Android\adb.exe"
    exit /b 0
)
exit /b 0

:RESOLVE_ADB_REQUIRED
call :RESOLVE_ADB_OPTIONAL
if defined ADB_CMD exit /b 0
echo [Info] No ADB engine found locally. Downloading latest Google platform-tools...
call :DOWNLOAD_GOOGLE_PLATFORM_TOOLS
if errorlevel 1 exit /b 1
if exist "%PT_DIR%\adb.exe" (
    set "ADB_CMD=%PT_DIR%\adb.exe"
    exit /b 0
)
exit /b 1

:DOWNLOAD_GOOGLE_PLATFORM_TOOLS
if not exist "%TOOLS_DIR%" mkdir "%TOOLS_DIR%"
set "ZIP_FILE=%TOOLS_DIR%\platform-tools-latest-windows.zip"
powershell -NoProfile -ExecutionPolicy Bypass -Command "${d}ErrorActionPreference='Stop'; [Net.ServicePointManager]::SecurityProtocol=[Net.SecurityProtocolType]::Tls12; ${d}url='https://dl.google.com/android/repository/platform-tools-latest-windows.zip'; ${d}zip='%ZIP_FILE%'; ${d}dest='%TOOLS_DIR%'; ${d}ok=${d}false; for(${d}i=1; ${d}i -le 3; ${d}i++){ try { Write-Host ('Downloading Google platform-tools (Attempt ' + ${d}i + '/3)...'); Invoke-WebRequest -Uri ${d}url -OutFile ${d}zip -UseBasicParsing; ${d}ok=${d}true; break } catch { Start-Sleep -Seconds 2 } }; if(-not ${d}ok){ exit 1 }; if(Test-Path '%PT_DIR%'){ Remove-Item -Recurse -Force '%PT_DIR%' }; Expand-Archive -Path ${d}zip -DestinationPath ${d}dest -Force; Remove-Item -Force ${d}zip -ErrorAction SilentlyContinue"
if errorlevel 1 exit /b 1
if not exist "%PT_DIR%\adb.exe" exit /b 1
exit /b 0

:CLEAR_WINDOWS_PROXY
reg add "HKCU\Software\Microsoft\Windows\CurrentVersion\Internet Settings" /v ProxyEnable /t REG_DWORD /d 0 /f >nul 2>nul
reg delete "HKCU\Software\Microsoft\Windows\CurrentVersion\Internet Settings" /v ProxyServer /f >nul 2>nul
call :REFRESH_WININET
exit /b 0

:REFRESH_WININET
powershell -NoProfile -Command "Add-Type -TypeDefinition 'using System;using System.Runtime.InteropServices;public class WinInet{[DllImport(\"wininet.dll\",SetLastError=true)]public static extern bool InternetSetOptionW(IntPtr h,int o,IntPtr b,int l);}';[WinInet]::InternetSetOptionW([IntPtr]::Zero,39,[IntPtr]::Zero,0)|Out-Null;[WinInet]::InternetSetOptionW([IntPtr]::Zero,37,[IntPtr]::Zero,0)|Out-Null" >nul 2>nul
exit /b 0

:CLEANUP_ALL
call :CLEAR_WINDOWS_PROXY
net session >nul 2>&1
if %errorlevel%==0 (
    if "%TTL_MODIFIED%"=="1" (
        netsh int ipv4 set glob defaultcurhoplimit=128 >nul 2>nul
        set "TTL_MODIFIED=0"
    )
)
if defined ADB_CMD (
    "%ADB_CMD%" forward --remove-all >nul 2>nul
)
exit /b 0
""".trimStart()
        return raw.replace("\r\n", "\n").replace("\n", "\r\n")
    }

    fun exportAndPrepareShare(context: Context): ExportedScriptResult {
        val scriptBytes = buildBatchScript().toByteArray(StandardCharsets.UTF_8)

        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val cacheFile = File(exportDir, SCRIPT_FILENAME)
        cacheFile.writeBytes(scriptBytes)

        val shareUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            cacheFile,
        )

        var savedToDownloads = false
        var displayLocation = cacheFile.absolutePath

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, SCRIPT_FILENAME)
                put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val downloadUri = runCatching {
                resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            }.getOrNull()

            if (downloadUri != null) {
                runCatching {
                    resolver.openOutputStream(downloadUri)?.use { out ->
                        out.write(scriptBytes)
                        out.flush()
                    }
                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    resolver.update(downloadUri, values, null, null)
                    savedToDownloads = true
                    displayLocation = "Downloads/$SCRIPT_FILENAME"
                }.onFailure {
                    runCatching { resolver.delete(downloadUri, null, null) }
                }
            }
        }

        return ExportedScriptResult(
            shareUri = shareUri,
            savedToDownloads = savedToDownloads,
            displayLocation = displayLocation,
        )
    }

    fun createShareIntent(uri: Uri, chooserTitle: String): Intent {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/octet-stream"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, SCRIPT_FILENAME)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(sendIntent, chooserTitle)
    }
}
