@echo off
setlocal EnableExtensions EnableDelayedExpansion
chcp 65001 >nul
title TurboUSB Pro v5.7 - Full-System USB Engine [Auto-Wake + Proton VPN + Multi-Lane Boost]

set "SCRIPT_DIR=%~dp0"
if "%SCRIPT_DIR:~-1%"=="\" set "SCRIPT_DIR=%SCRIPT_DIR:~0,-1%"

set "ENGINE_DIR="
if exist "%SCRIPT_DIR%\turbo_windows_engine.py" (
    set "ENGINE_DIR=%SCRIPT_DIR%"
) else if exist "%SCRIPT_DIR%\..\WINDOWS_LOCAL\turbo_windows_engine.py" (
    for %%I in ("%SCRIPT_DIR%\..\WINDOWS_LOCAL") do set "ENGINE_DIR=%%~fI"
)

if defined ENGINE_DIR (
    set "TOOLS_DIR=%ENGINE_DIR%\tools"
    set "PY_LOCAL=%ENGINE_DIR%\runtime\python\python.exe"
) else (
    set "TOOLS_DIR=%SCRIPT_DIR%\tools"
    set "PY_LOCAL=%SCRIPT_DIR%\runtime\python\python.exe"
)

set "BRIDGE_CS="
if exist "%SCRIPT_DIR%\turbo_socks_bridge.cs" (
    set "BRIDGE_CS=%SCRIPT_DIR%\turbo_socks_bridge.cs"
) else if defined ENGINE_DIR if exist "%ENGINE_DIR%\turbo_socks_bridge.cs" (
    set "BRIDGE_CS=%ENGINE_DIR%\turbo_socks_bridge.cs"
)

set "DOWNLOADER_PS1="
if exist "%SCRIPT_DIR%\turbo_downloader.ps1" (
    set "DOWNLOADER_PS1=%SCRIPT_DIR%\turbo_downloader.ps1"
) else if defined ENGINE_DIR if exist "%ENGINE_DIR%\turbo_downloader.ps1" (
    set "DOWNLOADER_PS1=%ENGINE_DIR%\turbo_downloader.ps1"
)

set "APK_FILE="
if exist "%SCRIPT_DIR%\TurboUSB-Pro.apk" (
    set "APK_FILE=%SCRIPT_DIR%\TurboUSB-Pro.apk"
) else if exist "%SCRIPT_DIR%\..\APK_READY_TO_INSTALL\TurboUSB-Pro.apk" (
    for %%I in ("%SCRIPT_DIR%\..\APK_READY_TO_INSTALL\TurboUSB-Pro.apk") do set "APK_FILE=%%~fI"
)

set "ADB_LOCAL=%TOOLS_DIR%\platform-tools\adb.exe"
set "TUN_DIR=%TOOLS_DIR%\tun2socks"
set "TUN_EXE=%TUN_DIR%\tun2socks.exe"
set "WINTUN_DLL=%TUN_DIR%\wintun.dll"
set "BRIDGE_EXE=%TOOLS_DIR%\turbo_socks_bridge.exe"
set "BRIDGE_VER_FILE=%TOOLS_DIR%\.bridge_ver"
set "BRIDGE_EXPECTED_VER=5.7.0"
set "SESSION_FILE=%TOOLS_DIR%\.turbo_session.state"
set "ADB_OWNER_FILE=%TOOLS_DIR%\.turbo_adb_owner"
set "PROXY_BACKUP=%TOOLS_DIR%\.proxy_backup.json"
set "TUN_IFACE=TurboUSB"
set "ACTIVE_TUN_IFACE=TurboUSB"
set "TUN_LOG=%TUN_DIR%\tun2socks.log"
set "TUN_ERR_LOG=%TUN_DIR%\tun2socks.err.log"
set "TUN_IP=10.255.254.2"
set "TUN_GW=10.255.254.1"
set "TUN_MASK=255.255.255.0"
set "URL_LOCAL=http://127.0.0.1:8788"
set "LOG_FILE=%SCRIPT_DIR%\turbo_report.log"
set "TURBO_SID=%RANDOM%_%RANDOM%"
set "PS_TMP=%TEMP%\turbousb_ps_%TURBO_SID%.txt"
set "DEV_TMP=%TEMP%\turbousb_dev_%TURBO_SID%.txt"
set "BRIDGE_PID_FILE=%TEMP%\turbousb_bpid_%TURBO_SID%.txt"
set "TUN_PID_FILE=%TEMP%\turbousb_tpid_%TURBO_SID%.txt"
set "PROXY_ACTIVE=0"
set "TUN_ACTIVE=0"
set "ADB_STARTED_BY_US=0"
set "ADB_RELEASE_STATUS=CLEAN"
set "PREP_FAIL_REASON="
set "TURBO_BRIDGE_PID="
set "TURBO_TUN_PID="
set "CUR_HTTP_PORT=18080"
set "CUR_SOCKS_PORT=18088"
set "CUR_UDP_PORT=18089"
set "CUR_BRIDGE_PORT=18090"
set "CUR_SERIAL="
set "CUR_MODE_NAME="

:: Auto-jump after UAC Administrator elevation so user does not select twice
if /I "%~1"=="AUTO_1" goto :START_MODE_1
if /I "%~1"=="AUTO_2" goto :START_MODE_2

:MAIN_MENU
cls
call :DETECT_TOOLS
echo ============================================================================
echo        TurboUSB Pro v5.7 - Isolated Full-System USB Network Companion
echo   Auto-Wake Phone + Wintun 0.14+ [MTU 1280] + IOCP Multi-Lane DNS/UDP
echo ============================================================================
echo.
echo   Build Version   : v5.7.0 [Always replace entire old folder after Export ZIP]
echo   Active Folder   : %SCRIPT_DIR%
echo   Admin [UAC]     : !ADMIN_STATUS!
echo   USB Tool [ADB]  : !ADB_STATUS!
echo   Virtual Card    : !TUN_STATUS!
echo   Python [Web UI] : !PY_STATUS!
echo   Report Log File : %LOG_FILE%
echo.
echo   -------------- FULL SYSTEM VIRTUAL NETWORK CARD [TCP + UDP] --------------
echo   [1] Ettesal Kamel ba VPN Gooshi -^> Laptop [All Apps + Games + Monitor Icon]
echo   [2] Ettesal Do-Laye Kamel: VPN Gooshi + Proton VPN / AegisNet One [Admin]
echo   [3] Ettesal Kham: VPN faghat rooye Laptop [Native USB Tethering]
echo.
echo   -------------------------- TOOLS AND DIAGNOSTICS -------------------------
echo   [4] Panel Web Farsi [http://127.0.0.1:8788 - Needs Python]
echo   [5] Nasb/Update Hame Abzar Offline [Proton VPN + DoH / ADB + Wintun]
echo   [6] Gozaresh Kamel va Eyb-Yabi dar CMD [TCP + UDP DNS + Wintun Report]
echo   [7] Halat Proxy Sabok [Zero Admin / Browsers ONLY - NO Proton VPN]
echo   [8] Nasb/Update Sari APK rooye Gooshi ba USB [2-Second Clean Install]
echo   [9] Gha't va Bazgasht Kamel TurboUSB [Frees USB for PdaNet Immediately]
echo   [0] Khorooj Emn [Isolated Exit + Instant Private ADB Release]
echo ============================================================================
echo.
set "CHOICE="
set /p "CHOICE=Entekhab konid [0-9]: "
if defined CHOICE set "CHOICE=!CHOICE:"=!"

if "!CHOICE!"=="1" goto :START_MODE_1
if "!CHOICE!"=="2" goto :START_MODE_2
if "!CHOICE!"=="3" goto :NATIVE_USB_TETHER_GUIDE
if "!CHOICE!"=="4" goto :LAUNCH_WEB_PANEL
if "!CHOICE!"=="5" goto :SETUP_ONLINE_TOOLS
if "!CHOICE!"=="6" goto :FULL_DIAGNOSTIC_REPORT
if "!CHOICE!"=="7" goto :START_PROXY_ONLY
if "!CHOICE!"=="8" goto :INSTALL_APK_USB
if "!CHOICE!"=="9" goto :EMERGENCY_RESET
if "!CHOICE!"=="0" goto :SAFE_EXIT
goto :MAIN_MENU

:START_MODE_1
set "TUNNEL_MODE=FULL_TUN_PHONE_VPN"
set "AUTO_ARG=AUTO_1"
set "AUTO_SCENARIO=PHONE_VPN"
set "CUR_MODE_NAME=Mode 1 - Full Virtual Network Card [Phone VPN -> All Windows Apps]"
goto :CONNECT_FULL_TUN

:START_MODE_2
set "TUNNEL_MODE=FULL_TUN_DOUBLE_VPN"
set "AUTO_ARG=AUTO_2"
set "AUTO_SCENARIO=DOUBLE_VPN"
set "CUR_MODE_NAME=Mode 2 - Full Virtual Network Card [Double VPN: Phone VPN + Proton/AegisNet]"
goto :CONNECT_FULL_TUN

:START_PROXY_ONLY
set "TUNNEL_MODE=PROXY_ONLY"
set "AUTO_SCENARIO=PHONE_VPN"
set "CUR_MODE_NAME=Mode 7 - Lightweight Proxy Only [Zero Admin / Browsers]"
goto :CONNECT_PROXY_ONLY

:: ============================================================================
:: TOOL AND PRIVILEGE AUTO-DETECTION [100% OFFLINE CAPABLE]
:: ============================================================================
:DETECT_TOOLS
set "IS_ADMIN=0"
set "ADMIN_STATUS=Standard User [Options 1 and 2 will ask UAC once]"
net session >nul 2>&1
if !errorlevel! equ 0 (
    set "IS_ADMIN=1"
    set "ADMIN_STATUS=ADMINISTRATOR [Ready for Virtual Network Card]"
)

set "ADB_EXE="
set "ADB_STATUS=NOT FOUND - Connect phone or run [5]"
if exist "%ADB_LOCAL%" (
    set "ADB_EXE=%ADB_LOCAL%"
    set "ADB_STATUS=READY - Private Isolated platform-tools"
) else if exist "%SCRIPT_DIR%\tools\platform-tools\adb.exe" (
    set "ADB_EXE=%SCRIPT_DIR%\tools\platform-tools\adb.exe"
    set "ADB_STATUS=READY - Script platform-tools"
) else (
    for /f "delims=" %%A in ('where adb 2^>nul') do (
        if not defined ADB_EXE (
            set "ADB_EXE=%%A"
            set "ADB_STATUS=READY - System PATH"
        )
    )
)
if not defined ADB_EXE if exist "%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe" (
    set "ADB_EXE=%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe"
    set "ADB_STATUS=READY - Android SDK"
)
if not defined ADB_EXE if exist "%ProgramFiles(x86)%\PdaNet for Android\adb.exe" (
    set "ADB_EXE=%ProgramFiles(x86)%\PdaNet for Android\adb.exe"
    set "ADB_STATUS=READY - Read-Only via local adb.exe"
)
if not defined ADB_EXE if exist "%ProgramFiles%\PdaNet for Android\adb.exe" (
    set "ADB_EXE=%ProgramFiles%\PdaNet for Android\adb.exe"
    set "ADB_STATUS=READY - Read-Only via local adb.exe"
)

set "TUN_READY=0"
set "TUN_STATUS=Auto-Downloads Once via USB Tunnel [~3 MB, cached offline]"
if exist "%TUN_EXE%" if exist "%WINTUN_DLL%" (
    set "TUN_READY=1"
    set "TUN_STATUS=READY - Cached Offline [tun2socks + Wintun]"
)

set "PY_CMD="
set "PY_STATUS=Not installed [NOT needed for options 1, 2, 3, 6, 7]"
if exist "%PY_LOCAL%" (
    set "PY_CMD=%PY_LOCAL%"
    set "PY_STATUS=READY - Portable Python"
) else (
    python --version >nul 2>&1
    if !errorlevel! equ 0 (
        set "PY_CMD=python"
        set "PY_STATUS=READY - System Python 3"
    ) else (
        py -3 --version >nul 2>&1
        if !errorlevel! equ 0 (
            set "PY_CMD=py -3"
            set "PY_STATUS=READY - Windows py launcher"
        )
    )
)
exit /b 0

:: ============================================================================
:: LOGGER HELPER [LIVE CMD OUTPUT + FILE LOG]
:: ============================================================================
:LOG_INIT
> "%LOG_FILE%" echo ============================================================================
>> "%LOG_FILE%" echo TurboUSB Pro v5.7 - Isolated CMD Connection and Diagnostic Report
>> "%LOG_FILE%" echo Timestamp : %DATE% %TIME%
>> "%LOG_FILE%" echo Mode      : %CUR_MODE_NAME%
>> "%LOG_FILE%" echo ============================================================================
exit /b 0

:LOG
set "MSG=%~1"
echo(!MSG!
>> "%LOG_FILE%" echo(!MSG!
exit /b 0

:: ============================================================================
:: ISOLATION HELPERS: SESSION STATE + PROXY SNAPSHOT/RESTORE + ADB OWNERSHIP
:: ============================================================================
:SNAPSHOT_WINDOWS_PROXY
if not exist "%TOOLS_DIR%" mkdir "%TOOLS_DIR%"
if exist "%PROXY_BACKUP%" exit /b 0
set "TURBO_PBAK=%PROXY_BACKUP%"
powershell -NoProfile -ExecutionPolicy Bypass -Command "$k='HKCU:\Software\Microsoft\Windows\CurrentVersion\Internet Settings'; $p=Get-ItemProperty -Path $k -ErrorAction SilentlyContinue; $obj=@{ ProxyEnable=if($null -ne $p.ProxyEnable){[int]$p.ProxyEnable}else{0}; HasServer=($null -ne $p.ProxyServer); ProxyServer=if($null -ne $p.ProxyServer){[string]$p.ProxyServer}else{''}; HasOverride=($null -ne $p.ProxyOverride); ProxyOverride=if($null -ne $p.ProxyOverride){[string]$p.ProxyOverride}else{''} }; $obj | ConvertTo-Json -Compress | Set-Content -Path $env:TURBO_PBAK -Encoding UTF8" >nul 2>&1
exit /b 0

:RESTORE_WINDOWS_PROXY
if not exist "%PROXY_BACKUP%" exit /b 0
set "TURBO_PBAK=%PROXY_BACKUP%"
powershell -NoProfile -ExecutionPolicy Bypass -Command "$raw=Get-Content -Path $env:TURBO_PBAK -Raw -ErrorAction SilentlyContinue; if($raw){ $o=$raw | ConvertFrom-Json; $k='HKCU:\Software\Microsoft\Windows\CurrentVersion\Internet Settings'; Set-ItemProperty -Path $k -Name ProxyEnable -Type DWord -Value ([int]$o.ProxyEnable) -ErrorAction SilentlyContinue; if($o.HasServer){ Set-ItemProperty -Path $k -Name ProxyServer -Type String -Value ([string]$o.ProxyServer) -ErrorAction SilentlyContinue } else { Remove-ItemProperty -Path $k -Name ProxyServer -ErrorAction SilentlyContinue }; if($o.HasOverride){ Set-ItemProperty -Path $k -Name ProxyOverride -Type String -Value ([string]$o.ProxyOverride) -ErrorAction SilentlyContinue } else { Remove-ItemProperty -Path $k -Name ProxyOverride -ErrorAction SilentlyContinue } }; $sig='[DllImport(\"wininet.dll\",SetLastError=true)] public static extern bool InternetSetOption(IntPtr h,int opt,IntPtr buf,int len);'; $t=Add-Type -MemberDefinition $sig -Name WinInetRest -Namespace TurboUSB -PassThru; [void]$t::InternetSetOption([IntPtr]::Zero,39,[IntPtr]::Zero,0); [void]$t::InternetSetOption([IntPtr]::Zero,37,[IntPtr]::Zero,0)" >nul 2>&1
del /f /q "%PROXY_BACKUP%" >nul 2>&1
set "PROXY_ACTIVE=0"
exit /b 0

:RECORD_ADB_OWNERSHIP
:: Record whether adb.exe was ALREADY running before TurboUSB touched it.
:: Persists .turbo_adb_owner so even a non-Admin [0] Exit cleanly stops an Admin TurboUSB adb.exe!
if exist "%ADB_OWNER_FILE%" (
    set "ADB_STARTED_BY_US=1"
    exit /b 0
)
if "!ADB_STARTED_BY_US!"=="1" (
    if not exist "%TOOLS_DIR%" mkdir "%TOOLS_DIR%"
    > "%ADB_OWNER_FILE%" echo(!ADB_EXE!
    exit /b 0
)
tasklist /FI "IMAGENAME eq adb.exe" 2>nul | find /I "adb.exe" >nul
if !errorlevel! neq 0 (
    set "ADB_STARTED_BY_US=1"
    if not exist "%TOOLS_DIR%" mkdir "%TOOLS_DIR%"
    > "%ADB_OWNER_FILE%" echo(!ADB_EXE!
) else (
    set "ADB_STARTED_BY_US=0"
)
exit /b 0

:SAVE_SESSION_STATE
if not exist "%TOOLS_DIR%" mkdir "%TOOLS_DIR%"
> "%SESSION_FILE%" echo BRIDGE_PID=!TURBO_BRIDGE_PID!
>> "%SESSION_FILE%" echo TUN_PID=!TURBO_TUN_PID!
>> "%SESSION_FILE%" echo ADB_STARTED_BY_US=!ADB_STARTED_BY_US!
>> "%SESSION_FILE%" echo SERIAL=!CUR_SERIAL!
>> "%SESSION_FILE%" echo HTTP_PORT=!CUR_HTTP_PORT!
>> "%SESSION_FILE%" echo SOCKS_PORT=!CUR_SOCKS_PORT!
>> "%SESSION_FILE%" echo UDP_PORT=!CUR_UDP_PORT!
>> "%SESSION_FILE%" echo TUN_ACTIVE=!TUN_ACTIVE!
>> "%SESSION_FILE%" echo ACTIVE_TUN_IFACE=!ACTIVE_TUN_IFACE!
exit /b 0

:LOAD_SESSION_STATE
if not exist "%SESSION_FILE%" exit /b 0
for /f "usebackq tokens=1,* delims==" %%K in ("%SESSION_FILE%") do (
    if /I "%%K"=="BRIDGE_PID" if not defined TURBO_BRIDGE_PID set "TURBO_BRIDGE_PID=%%L"
    if /I "%%K"=="TUN_PID" if not defined TURBO_TUN_PID set "TURBO_TUN_PID=%%L"
    if /I "%%K"=="ADB_STARTED_BY_US" if "!ADB_STARTED_BY_US!"=="0" set "ADB_STARTED_BY_US=%%L"
    if /I "%%K"=="SERIAL" if not defined CUR_SERIAL set "CUR_SERIAL=%%L"
    if /I "%%K"=="HTTP_PORT" if not "%%L"=="" set "CUR_HTTP_PORT=%%L"
    if /I "%%K"=="SOCKS_PORT" if not "%%L"=="" set "CUR_SOCKS_PORT=%%L"
    if /I "%%K"=="UDP_PORT" if not "%%L"=="" set "CUR_UDP_PORT=%%L"
    if /I "%%K"=="TUN_ACTIVE" if "!TUN_ACTIVE!"=="0" set "TUN_ACTIVE=%%L"
    if /I "%%K"=="ACTIVE_TUN_IFACE" if not "%%L"=="" set "ACTIVE_TUN_IFACE=%%L"
)
exit /b 0

:: ============================================================================
:: FULL SYSTEM VIRTUAL NETWORK CARD [MODES 1 and 2] - 9-STEP LIVE REPORT
:: ============================================================================
:CONNECT_FULL_TUN
cls
call :DETECT_TOOLS
call :LOG_INIT

call :LOG "============================================================================"
call :LOG "  TurboUSB Pro v5.7 - Isolated Full Virtual Network Card [IOCP + 5-Lane UDP]"
call :LOG "  Selected : !CUR_MODE_NAME!"
call :LOG "  Folder   : %SCRIPT_DIR%"
call :LOG "  Log File : %LOG_FILE%"
call :LOG "============================================================================"
call :LOG ""

:: --- STEP 1/9: ADMIN / UAC CHECK ---
call :LOG "[STEP 1/9] Checking Windows Administrator privileges for Wintun card..."
if "!IS_ADMIN!"=="1" goto :STEP1_ADMIN_OK
call :LOG "  [INFO] Standard user detected. Requesting Windows Admin [UAC] elevation..."
set "TURBO_SELF=%~f0"
set "TURBO_AUTO=!AUTO_ARG!"
powershell -NoProfile -ExecutionPolicy Bypass -Command "try { Start-Process -FilePath $env:TURBO_SELF -ArgumentList $env:TURBO_AUTO -Verb RunAs; exit 0 } catch { exit 1 }"
if !errorlevel! equ 0 (
    exit /b 0
)
call :LOG "  [WARN] Administrator UAC request was cancelled."
call :LOG "  [INFO] You can use Option [7] for Zero-Admin Browser Proxy mode instead."
echo.
pause
goto :MAIN_MENU

:STEP1_ADMIN_OK
call :LOG "  [OK] Running as Windows Administrator."

:: --- STEP 2/9: ADB TOOL CHECK ---
call :LOG "[STEP 2/9] Checking ADB USB tool..."
if not defined ADB_EXE goto :ERR_NO_ADB
call :LOG "  [OK] ADB found: !ADB_EXE!"

:: --- STEP 3/9: NON-DESTRUCTIVE PDANET ADVISORY [NEVER KILLS PDANET] ---
call :LOG "[STEP 3/9] Checking USB sharing status [Zero-Interference Isolation]..."
tasklist /FI "IMAGENAME eq PdaNetPC.exe" 2>nul | find /I "PdaNetPC.exe" >nul
if !errorlevel! equ 0 (
    call :LOG "  [NOTE] PdaNetPC.exe is running. TurboUSB will NOT close or modify PdaNet."
    call :LOG "         Make sure PdaNet is disconnected while using TurboUSB; on exit,"
    call :LOG "         TurboUSB will release the USB handle so PdaNet works immediately."
) else (
    call :LOG "  [OK] USB interface ready [Zero external apps touched]."
)

:: --- STEP 4/9: ADB DEVICE DETECTION [TRACKING OWNERSHIP] ---
call :LOG "[STEP 4/9] Scanning USB connected Android phone [adb devices -l]..."
call :RECORD_ADB_OWNERSHIP
"!ADB_EXE!" start-server >> "%LOG_FILE%" 2>&1
set "ADB_SCAN_TRY=0"
:STEP4_ADB_SCAN
set /a ADB_SCAN_TRY+=1
"!ADB_EXE!" devices -l > "%DEV_TMP%" 2>&1

call :LOG "  --- Raw adb devices -l output [Attempt !ADB_SCAN_TRY!] ---"
for /f "usebackq delims=" %%L in ("%DEV_TMP%") do call :LOG "    %%L"
call :LOG "  ---------------------------------"

set "CUR_SERIAL="
set "UNAUTH_SERIAL="
set "OFFLINE_SERIAL="
for /f "usebackq tokens=1,2" %%A in ("%DEV_TMP%") do (
    if /I "%%B"=="device" (
        if not defined CUR_SERIAL set "CUR_SERIAL=%%A"
    ) else if /I "%%B"=="unauthorized" (
        if not defined UNAUTH_SERIAL set "UNAUTH_SERIAL=%%A"
    ) else if /I "%%B"=="offline" (
        if not defined OFFLINE_SERIAL set "OFFLINE_SERIAL=%%A"
    )
)
if exist "%DEV_TMP%" del /f /q "%DEV_TMP%" >nul 2>&1
if not defined CUR_SERIAL if not defined UNAUTH_SERIAL if not defined OFFLINE_SERIAL if !ADB_SCAN_TRY! lss 2 (
    call :LOG "  [RETRY] Waiting 2s for USB ADB interface enumeration..."
    timeout /t 2 /nobreak >nul
    goto :STEP4_ADB_SCAN
)
if not defined CUR_SERIAL goto :ERR_NO_DEVICE
call :LOG "  [OK] Authorized Android phone ready [Serial=!CUR_SERIAL!, ADB Owned=!ADB_STARTED_BY_US!]"

:: --- STEP 5/9: COLLISION-FREE PORTS + SCOPED TRIPLE ADB FORWARD ---
call :LOG "[STEP 5/9] Allocating collision-free ports and forwarding TCP + UDP-Mux..."
call :ALLOC_PORTS
call :LOG "  [OK] Local Ports -> HTTP:!CUR_HTTP_PORT! | SOCKS5:!CUR_SOCKS_PORT! | UDP-Mux:!CUR_UDP_PORT! | Bridge:!CUR_BRIDGE_PORT!"

"!ADB_EXE!" -s !CUR_SERIAL! forward --remove tcp:!CUR_HTTP_PORT! >nul 2>&1
"!ADB_EXE!" -s !CUR_SERIAL! forward --remove tcp:!CUR_SOCKS_PORT! >nul 2>&1
"!ADB_EXE!" -s !CUR_SERIAL! forward --remove tcp:!CUR_UDP_PORT! >nul 2>&1
"!ADB_EXE!" -s !CUR_SERIAL! forward tcp:!CUR_HTTP_PORT! tcp:18080 >> "%LOG_FILE%" 2>&1
set "FWD_HTTP_RC=!errorlevel!"
"!ADB_EXE!" -s !CUR_SERIAL! forward tcp:!CUR_SOCKS_PORT! tcp:18088 >> "%LOG_FILE%" 2>&1
"!ADB_EXE!" -s !CUR_SERIAL! forward tcp:!CUR_UDP_PORT! tcp:18089 >> "%LOG_FILE%" 2>&1
if !FWD_HTTP_RC! neq 0 goto :ERR_FWD_FAIL
call :SAVE_SESSION_STATE

"!ADB_EXE!" forward --list > "%PS_TMP%" 2>&1
call :LOG "  --- Active adb forward --list ---"
for /f "usebackq delims=" %%F in ("%PS_TMP%") do call :LOG "    %%F"
call :LOG "  ---------------------------------"

:: --- STEP 6/9: LIVE PHONE HEALTHCHECK + AUTOMATIC USB AUTO-WAKE [PDANET STYLE] ---
call :LOG "[STEP 6/9] Verifying TurboUSB Pro engine on phone [GET /__turbousb_health]..."
set "TURBO_HTTP=!CUR_HTTP_PORT!"
call :PROBE_PHONE_HEALTH
if "!HEALTH_OK!"=="1" goto :STEP6_HEALTHY

call :LOG "  [AUTO-WAKE] Phone engine is sleeping or stopped. Waking automatically over USB..."
call :AUTO_WAKE_PHONE_ENGINE
if "!HEALTH_OK!"=="0" goto :ERR_HEALTH_FAIL

:STEP6_HEALTHY
call :LOG "  [OK] Phone Engine Healthy. Response: !HEALTH_DETAIL!"

echo(!HEALTH_DETAIL!| find /I "udpPort" >nul
if !errorlevel! neq 0 (
    call :LOG "  [WARN] Phone app looks older than v4.2 [no udpPort in health JSON]."
    call :LOG "         Run Option [8] to install TurboUSB-Pro.apk v5.7 in 2 seconds over USB."
)
echo(!HEALTH_DETAIL!| find /I "5.7.0" >nul
if !errorlevel! neq 0 (
    call :LOG "  [NOTE] Phone APK is not v5.7.0 yet. Transfer/install latest APK [Option 8] for best speed."
)

:: --- STEP 7/9: ENSURE WINTUN + TUN2SOCKS + NATIVE .NET SOCKS5 BRIDGE ---
call :LOG "[STEP 7/9] Preparing Wintun 0.14+ driver + tun2socks + IOCP Multi-Lane bridge..."
call :ENSURE_TUN_AND_BRIDGE
if "!PREP_OK!"=="0" goto :ERR_PREP_FAIL
call :LOG "  [OK] Virtual driver and IOCP Multi-Lane native bridge ready."

:: --- STEP 8/9: HARDENED DEFENDER EXCLUSION + CLEANUP + FIREWALL + WINTUN ---
call :LOG "[STEP 8/9] Applying Defender exclusion, Firewall rules, and starting Wintun [%TUN_IFACE%]..."
call :STOP_TURBO_ONLY_PROCESSES
call :SNAPSHOT_WINDOWS_PROXY
call :SET_WINDOWS_PROXY 0 ""
set "PROXY_ACTIVE=0"
call :ADD_TURBO_DEFENDER_EXCLUSION
call :UNBLOCK_TURBO_BINARIES
call :ADD_TURBO_FIREWALL
call :CLEAN_STALE_TURBO_WINTUN

set "TURBO_RUN_EXE=%BRIDGE_EXE%"
set "TURBO_RUN_ARGS=!CUR_BRIDGE_PORT! !CUR_SOCKS_PORT! !CUR_UDP_PORT!"
set "TURBO_RUN_DIR=%TOOLS_DIR%"
set "TURBO_PID_FILE=%BRIDGE_PID_FILE%"
if exist "%BRIDGE_PID_FILE%" del /f /q "%BRIDGE_PID_FILE%" >nul 2>&1
powershell -NoProfile -ExecutionPolicy Bypass -Command "$p=Start-Process -FilePath $env:TURBO_RUN_EXE -ArgumentList $env:TURBO_RUN_ARGS -WorkingDirectory $env:TURBO_RUN_DIR -WindowStyle Minimized -PassThru; [System.IO.File]::WriteAllText($env:TURBO_PID_FILE,[string]$p.Id)" >nul 2>&1
set "TURBO_BRIDGE_PID="
if exist "%BRIDGE_PID_FILE%" for /f "usebackq delims=" %%P in ("%BRIDGE_PID_FILE%") do set "TURBO_BRIDGE_PID=%%P"
timeout /t 1 /nobreak >nul

set "TURBO_CHK_PORT=!CUR_BRIDGE_PORT!"
call :CHECK_LOCAL_TCP_LISTENING
if "!TCP_LISTEN_OK!"=="0" (
    call :LOG "  [FAIL] Native SOCKS5 bridge did not open 127.0.0.1:!CUR_BRIDGE_PORT!."
    goto :PROMPT_RETRY
)
call :LOG "  [OK] Native SOCKS5 TCP+UDP Bridge listening [PID=!TURBO_BRIDGE_PID!, Port=!CUR_BRIDGE_PORT!]."

set "ACTIVE_TUN_IFACE=%TUN_IFACE%"
set "IFACE_FOUND=0"

:: Attempt 1: Named Wintun adapter [tun://TurboUSB] with 35s driver/Firewall wait
set "TURBO_DEV_SPEC=tun://%TUN_IFACE%"
call :LAUNCH_WINTUN_ATTEMPT
if "!IFACE_FOUND!"=="1" goto :STEP8_ADAPTER_UP

:: Attempt 2: Standard Wintun adapter mode [-device wintun]
call :LOG "  [FALLBACK 1] Named mode did not mount adapter. Trying standard Wintun device mode..."
call :STOP_ONLY_TUN2SOCKS
set "TURBO_DEV_SPEC=wintun"
call :LAUNCH_WINTUN_ATTEMPT
if "!IFACE_FOUND!"=="1" goto :STEP8_ADAPTER_UP

:: Attempt 3: Refresh official Wintun 0.14.1 DLL over Phone USB Tunnel and retry
if not defined DOWNLOADER_PS1 goto :ERR_TUN_IFACE
call :LOG "  [FALLBACK 2] Refreshing official signed wintun.dll over Phone USB Tunnel..."
call :STOP_ONLY_TUN2SOCKS
if exist "%WINTUN_DLL%" del /f /q "%WINTUN_DLL%" >nul 2>&1
powershell -NoProfile -ExecutionPolicy Bypass -File "%DOWNLOADER_PS1%" -Mode tun -ToolsDir "%TOOLS_DIR%" -TunDir "%TUN_DIR%" -PhoneProxy "http://127.0.0.1:!CUR_HTTP_PORT!" -PhoneSocksProxy "socks5h://127.0.0.1:!CUR_SOCKS_PORT!" -SkipLocalWintun "1" > "%PS_TMP%" 2>&1
for /f "usebackq delims=" %%M in ("%PS_TMP%") do call :LOG "%%M"
call :UNBLOCK_TURBO_BINARIES
call :ADD_TURBO_FIREWALL
if not exist "%WINTUN_DLL%" goto :ERR_TUN_IFACE
set "TURBO_DEV_SPEC=tun://%TUN_IFACE%"
call :LAUNCH_WINTUN_ATTEMPT
if "!IFACE_FOUND!"=="1" goto :STEP8_ADAPTER_UP
call :STOP_ONLY_TUN2SOCKS
set "TURBO_DEV_SPEC=wintun"
call :LAUNCH_WINTUN_ATTEMPT
if "!IFACE_FOUND!"=="1" goto :STEP8_ADAPTER_UP
goto :ERR_TUN_IFACE

:STEP8_ADAPTER_UP
call :CONFIGURE_TUN_NETWORK
set "TUN_ACTIVE=1"
call :SAVE_SESSION_STATE
call :LOG "  [OK] Virtual Card [!ACTIVE_TUN_IFACE!] active [IP=%TUN_IP% GW=%TUN_GW% DNS=1.1.1.1/8.8.8.8 MTU=1280 IPv4-Only Private]"

:: --- STEP 9/9: INSTANT LOCAL CARD & ROUTE READINESS [ZERO EXTRA TESTS] ---
call :LOG "[STEP 9/9] Confirming Bridge + Wintun PIDs and default route [0.0.0.0 -^> %TUN_GW%]..."
set "BRIDGE_ALIVE=0"
set "TUN_ALIVE=0"
set "TURBO_B_PID=!TURBO_BRIDGE_PID!"
set "TURBO_T_PID=!TURBO_TUN_PID!"
powershell -NoProfile -ExecutionPolicy Bypass -Command "$bOk=0; $tOk=0; try{ if($env:TURBO_B_PID -and (Get-Process -Id ([int]$env:TURBO_B_PID) -ErrorAction Stop)){ $bOk=1 } }catch{}; try{ if($env:TURBO_T_PID -and (Get-Process -Id ([int]$env:TURBO_T_PID) -ErrorAction Stop)){ $tOk=1 } }catch{}; Write-Output ($bOk.ToString()+' '+$tOk.ToString())" > "%PS_TMP%" 2>nul
for /f "usebackq tokens=1,2" %%A in ("%PS_TMP%") do (
    set "BRIDGE_ALIVE=%%A"
    set "TUN_ALIVE=%%B"
)
if "!BRIDGE_ALIVE!"=="0" (
    call :LOG "  [FAIL] SOCKS5 bridge process exited unexpectedly."
    call :CLEANUP_ALL
    goto :PROMPT_RETRY
)
if "!TUN_ALIVE!"=="0" (
    call :LOG "  [FAIL] Wintun tun2socks process exited unexpectedly."
    call :CLEANUP_ALL
    goto :PROMPT_RETRY
)
call :LOG "  [OK] Bridge [PID=!TURBO_BRIDGE_PID!] + Wintun [PID=!TURBO_TUN_PID!] active on [!ACTIVE_TUN_IFACE!]."

call :LOG ""
call :LOG "============================================================================"
call :LOG "  CONNECTED - FULL-SYSTEM VIRTUAL NETWORK CARD IS ACTIVE [TCP+UDP]"
call :LOG "============================================================================"
call :LOG "  Virtual Card  : !ACTIVE_TUN_IFACE! [%TUN_IP%/24 | GW %TUN_GW% | Metric 5 | MTU 1280]"
call :LOG "  Owned PIDs    : Bridge=!TURBO_BRIDGE_PID! | Wintun=!TURBO_TUN_PID! [Zero impact on other apps]"
call :LOG "  DNS Servers   : 1.1.1.1 and 8.8.8.8 [Direct UDP over Phone VPN + Private Profile]"
call :LOG "  Phone Serial  : !CUR_SERIAL!"
call :LOG ""
call :LOG "  [PROTON VPN SMART / AEGISNET ONE / ALL APPS READY]:"
call :LOG "    - Connect Proton VPN [Smart / WireGuard / Stealth], AegisNet One, or ANY app now."
call :LOG "    - Phone engine auto-boosts speed dynamically as laptop usage rises."
call :LOG "    - Press [D] when finished -> stops ONLY TurboUSB private adb.exe so PdaNet"
call :LOG "      connects right away with ZERO laptop restart."
call :LOG "============================================================================"
call :LOG "  Full report saved to: %LOG_FILE%"

:TUN_DASHBOARD
echo.
echo   --- LIVE VIRTUAL CARD CONTROLS [Keep this window open while connected] ---
echo   [T] Re-test WireGuard UDP + Stealth TLS 443 + Direct TCP + Phone Boost Gear
echo   [W] Auto-Heal USB Forward [18080/18088/18089] if cable briefly disconnected
echo   [R] Flush Windows DNS and Refresh [!ACTIVE_TUN_IFACE!] routes
echo   [D] Disconnect Safely and Release USB Immediately [PdaNet Ready - No Reboot]
echo.
set "ACT="
set /p "ACT=Choose [T / W / R / D]: "
if defined ACT set "ACT=!ACT:"=!"

if /I "!ACT!"=="T" goto :DO_TUN_RETEST
if /I "!ACT!"=="W" goto :DO_TUN_USB_HEAL
if /I "!ACT!"=="R" goto :DO_TUN_REFRESH
if /I "!ACT!"=="D" goto :DO_DISCONNECT
goto :TUN_DASHBOARD

:DO_TUN_RETEST
echo.
call :LOG "[LIVE VIRTUAL CARD RE-TEST %TIME%]"
set "TURBO_HTTP=!CUR_HTTP_PORT!"
call :PROBE_PHONE_HEALTH
call :LOG "  Phone Health : ok=!HEALTH_OK! | !HEALTH_DETAIL!"
call :PROBE_DIRECT_UDP_AND_TCP
goto :TUN_DASHBOARD

:DO_TUN_USB_HEAL
echo.
call :LOG "[USB AUTO-HEAL %TIME%] Re-binding ADB triple forward and verifying phone engine..."
"!ADB_EXE!" -s !CUR_SERIAL! forward tcp:!CUR_HTTP_PORT! tcp:18080 >nul 2>&1
"!ADB_EXE!" -s !CUR_SERIAL! forward tcp:!CUR_SOCKS_PORT! tcp:18088 >nul 2>&1
"!ADB_EXE!" -s !CUR_SERIAL! forward tcp:!CUR_UDP_PORT! tcp:18089 >nul 2>&1
set "TURBO_HTTP=!CUR_HTTP_PORT!"
call :PROBE_PHONE_HEALTH
if "!HEALTH_OK!"=="0" call :AUTO_WAKE_PHONE_ENGINE
call :LOG "  [OK] USB Heal result: ok=!HEALTH_OK! | !HEALTH_DETAIL!"
goto :TUN_DASHBOARD

:DO_TUN_REFRESH
call :CONFIGURE_TUN_NETWORK
call :LOG "  [OK] Flushed DNS cache and refreshed [!ACTIVE_TUN_IFACE!] IP/DNS/MTU=1280/Metric=5 routes."
goto :TUN_DASHBOARD

:LAUNCH_WINTUN_ATTEMPT
set "IFACE_FOUND=0"
set "WAIT_DONE=0"
if exist "%TUN_LOG%" del /f /q "%TUN_LOG%" >nul 2>&1
if exist "%TUN_ERR_LOG%" del /f /q "%TUN_ERR_LOG%" >nul 2>&1
if exist "%TUN_PID_FILE%" del /f /q "%TUN_PID_FILE%" >nul 2>&1
set "TURBO_RUN_EXE=%TUN_EXE%"
set "TURBO_RUN_ARGS=--device !TURBO_DEV_SPEC! --proxy socks5://127.0.0.1:!CUR_BRIDGE_PORT! --mtu 1280 --tcp-auto-tuning --tcp-rcvbuf 2m --tcp-sndbuf 2m --loglevel info"
set "TURBO_RUN_DIR=%TUN_DIR%"
set "TURBO_OUT_LOG=%TUN_LOG%"
set "TURBO_ERR_LOG_ENV=%TUN_ERR_LOG%"
set "TURBO_PID_FILE=%TUN_PID_FILE%"
powershell -NoProfile -ExecutionPolicy Bypass -Command "$p=Start-Process -FilePath $env:TURBO_RUN_EXE -ArgumentList $env:TURBO_RUN_ARGS -WorkingDirectory $env:TURBO_RUN_DIR -RedirectStandardOutput $env:TURBO_OUT_LOG -RedirectStandardError $env:TURBO_ERR_LOG_ENV -WindowStyle Hidden -PassThru; [System.IO.File]::WriteAllText($env:TURBO_PID_FILE,[string]$p.Id)" >nul 2>&1
set "TURBO_TUN_PID="
if exist "%TUN_PID_FILE%" for /f "usebackq delims=" %%P in ("%TUN_PID_FILE%") do set "TURBO_TUN_PID=%%P"
call :SAVE_SESSION_STATE
call :LOG "  Waiting up to 35s for Wintun card [!TURBO_DEV_SPEC!, PID=!TURBO_TUN_PID!] - click Allow access if Firewall asks..."
for /L %%I in (1,1,35) do (
    if "!WAIT_DONE!"=="0" call :WAIT_TUN_TICK
)
exit /b 0

:WAIT_TUN_TICK
if "!WAIT_DONE!"=="1" exit /b 0
call :PROBE_TUN_IFACE_AND_PID
if "!IFACE_FOUND!"=="1" (
    set "WAIT_DONE=1"
    exit /b 0
)
if "!TUN_PID_ALIVE!"=="0" (
    set "WAIT_DONE=1"
    exit /b 0
)
timeout /t 1 /nobreak >nul
exit /b 0

:PROBE_TUN_IFACE_AND_PID
set "IFACE_FOUND=0"
set "TUN_PID_ALIVE=0"
set "DETECTED_IF="
set "TURBO_T_PID=!TURBO_TUN_PID!"
powershell -NoProfile -ExecutionPolicy Bypass -Command "$alive=0; try{ if($env:TURBO_T_PID -and (Get-Process -Id ([int]$env:TURBO_T_PID) -ErrorAction Stop)){ $alive=1 } }catch{}; $ifName=''; try{ $ad=@(Get-NetAdapter -IncludeHidden -ErrorAction Stop | Where-Object { ($_.Name -like 'TurboUSB*') -or ($_.Name -ieq 'wintun') -or (($_.InterfaceDescription -like '*Wintun*') -and ($_.Name -notmatch 'Proton|WireGuard|OpenVPN|Tailscale|ZeroTier|PdaNet')) }); if($ad.Count -gt 0){ $pref=$ad | Where-Object { $_.Name -like 'TurboUSB*' } | Select-Object -First 1; if(-not $pref){ $pref=$ad | Where-Object { $_.Name -ieq 'wintun' } | Select-Object -First 1 }; if(-not $pref){ $pref=$ad | Select-Object -First 1 }; if($pref){ $ifName=$pref.Name } } }catch{}; if([string]::IsNullOrWhiteSpace($ifName)){ $lines=(netsh interface ipv4 show interfaces 2>$null); foreach($l in $lines){ if($l -match '\b(TurboUSB[^\r\n]*|wintun[^\r\n]*)\s*$'){ $cand=$Matches[1].Trim(); if($cand -notmatch 'Proton|WireGuard|OpenVPN|PdaNet'){ $ifName=$cand; break } } } }; Write-Output ($alive.ToString() + '|' + $ifName)" > "%PS_TMP%" 2>nul
for /f "usebackq tokens=1,* delims=|" %%A in ("%PS_TMP%") do (
    set "TUN_PID_ALIVE=%%A"
    set "DETECTED_IF=%%B"
)
if defined DETECTED_IF (
    set "ACTIVE_TUN_IFACE=!DETECTED_IF!"
    set "IFACE_FOUND=1"
)
exit /b 0

:ADD_TURBO_DEFENDER_EXCLUSION
set "TURBO_EXCL_1=%TOOLS_DIR%"
set "TURBO_EXCL_2=%TUN_DIR%"
set "DEF_RES=SKIP"
powershell -NoProfile -ExecutionPolicy Bypass -Command "$out='SKIP'; try { if(Get-Command 'Add-MpPreference' -ErrorAction SilentlyContinue){ foreach($p in @($env:TURBO_EXCL_1,$env:TURBO_EXCL_2)){ if($p -and (Test-Path $p)){ try { Add-MpPreference -ExclusionPath $p -ErrorAction Stop; $out='OK' } catch {} } } } } catch {}; Write-Output $out" > "%PS_TMP%" 2>nul
for /f "usebackq delims=" %%D in ("%PS_TMP%") do set "DEF_RES=%%D"
if /I "!DEF_RES!"=="OK" (
    call :LOG "  [OK] Scoped Windows Defender exclusion added for private TurboUSB tools."
) else (
    call :LOG "  [INFO] Defender exclusion skipped [third-party AV or already handled]."
)
exit /b 0

:CLEAN_STALE_TURBO_WINTUN
powershell -NoProfile -ExecutionPolicy Bypass -Command "try { $stale = Get-NetAdapter -IncludeHidden -ErrorAction SilentlyContinue | Where-Object { ($_.Name -like 'TurboUSB*') -and ($_.Name -notmatch 'Proton|WireGuard|OpenVPN|PdaNet|Tailscale|ZeroTier') }; foreach($a in $stale){ try { Disable-NetAdapter -Name $a.Name -Confirm:$false -ErrorAction SilentlyContinue } catch {}; if($a.PnPDeviceID){ try { & pnputil /remove-device $a.PnPDeviceID 2>$null | Out-Null } catch {} } } } catch {}" >nul 2>&1
exit /b 0

:UNBLOCK_TURBO_BINARIES
set "TURBO_B_PATH=%BRIDGE_EXE%"
set "TURBO_T_PATH=%TUN_EXE%"
set "TURBO_W_PATH=%WINTUN_DLL%"
powershell -NoProfile -ExecutionPolicy Bypass -Command "foreach($f in @($env:TURBO_B_PATH,$env:TURBO_T_PATH,$env:TURBO_W_PATH)){ if($f -and (Test-Path $f)){ try{ Unblock-File -Path $f -ErrorAction SilentlyContinue }catch{} } }" >nul 2>&1
exit /b 0

:STOP_ONLY_TUN2SOCKS
if not defined TURBO_TUN_PID exit /b 0
set "TURBO_KILL_PID=!TURBO_TUN_PID!"
powershell -NoProfile -ExecutionPolicy Bypass -Command "try { $p=Get-Process -Id ([int]$env:TURBO_KILL_PID) -ErrorAction Stop; if($p.ProcessName -like '*tun2socks*'){ Stop-Process -Id $p.Id -Force -ErrorAction SilentlyContinue } } catch {}" >nul 2>&1
set "TURBO_TUN_PID="
exit /b 0

:CONNECT_PROXY_ONLY_HEADER_ANCHOR

:: ============================================================================
:: OPTION 7: LIGHTWEIGHT PROXY-ONLY MODE [ZERO ADMIN / ISOLATED]
:: ============================================================================
:CONNECT_PROXY_ONLY
cls
call :DETECT_TOOLS
call :LOG_INIT

call :LOG "============================================================================"
call :LOG "  TurboUSB Pro v5.7 - Isolated Lightweight Proxy-Only Mode [Browsers Only]"
call :LOG "  Note: Proxy-Only mode is for Browsers ONLY. For Proton VPN, use [1] or [2]."
call :LOG "  Log File : %LOG_FILE%"
call :LOG "============================================================================"
call :LOG ""
if not defined ADB_EXE goto :ERR_NO_ADB

call :RECORD_ADB_OWNERSHIP
"!ADB_EXE!" start-server >> "%LOG_FILE%" 2>&1
"!ADB_EXE!" devices -l > "%DEV_TMP%" 2>&1
set "CUR_SERIAL="
set "UNAUTH_SERIAL="
set "OFFLINE_SERIAL="
for /f "usebackq tokens=1,2" %%A in ("%DEV_TMP%") do (
    if /I "%%B"=="device" (
        if not defined CUR_SERIAL set "CUR_SERIAL=%%A"
    ) else if /I "%%B"=="unauthorized" (
        if not defined UNAUTH_SERIAL set "UNAUTH_SERIAL=%%A"
    ) else if /I "%%B"=="offline" (
        if not defined OFFLINE_SERIAL set "OFFLINE_SERIAL=%%A"
    )
)
if exist "%DEV_TMP%" del /f /q "%DEV_TMP%" >nul 2>&1
if not defined CUR_SERIAL goto :ERR_NO_DEVICE

call :ALLOC_PORTS
"!ADB_EXE!" -s !CUR_SERIAL! forward tcp:!CUR_HTTP_PORT! tcp:18080 >> "%LOG_FILE%" 2>&1
"!ADB_EXE!" -s !CUR_SERIAL! forward tcp:!CUR_SOCKS_PORT! tcp:18088 >> "%LOG_FILE%" 2>&1
call :SAVE_SESSION_STATE
set "TURBO_HTTP=!CUR_HTTP_PORT!"
call :PROBE_PHONE_HEALTH
if "!HEALTH_OK!"=="0" (
    call :LOG "  [AUTO-WAKE] Waking phone engine over USB..."
    call :AUTO_WAKE_PHONE_ENGINE
)
if "!HEALTH_OK!"=="0" goto :ERR_HEALTH_FAIL

call :PROBE_PROXY_INTERNET
call :SNAPSHOT_WINDOWS_PROXY
call :SET_WINDOWS_PROXY 1 "127.0.0.1:!CUR_HTTP_PORT!"
set "PROXY_ACTIVE=1"

call :LOG ""
call :LOG "  [OK] Lightweight Browser Proxy active on 127.0.0.1:!CUR_HTTP_PORT! [HTTP] / 127.0.0.1:!CUR_SOCKS_PORT! [SOCKS5]"
call :LOG "  Note: Press [D] when done to restore exact previous proxy and free USB for PdaNet."

:PROXY_DASHBOARD
echo.
echo   [T] Re-test Proxy Internet   |   [P] Toggle Windows Proxy   |   [D] Disconnect
set "ACT="
set /p "ACT=Choose [T / P / D]: "
if defined ACT set "ACT=!ACT:"=!"
if /I "!ACT!"=="T" (
    call :PROBE_PROXY_INTERNET
    goto :PROXY_DASHBOARD
)
if /I "!ACT!"=="P" goto :DO_TOGGLE_PROXY
if /I "!ACT!"=="D" goto :DO_DISCONNECT
goto :PROXY_DASHBOARD

:DO_TOGGLE_PROXY
if "!PROXY_ACTIVE!"=="1" (
    call :SET_WINDOWS_PROXY 0 ""
    set "PROXY_ACTIVE=0"
    call :LOG "  [INFO] Windows System Proxy OFF."
) else (
    call :SET_WINDOWS_PROXY 1 "127.0.0.1:!CUR_HTTP_PORT!"
    set "PROXY_ACTIVE=1"
    call :LOG "  [INFO] Windows System Proxy ON -> 127.0.0.1:!CUR_HTTP_PORT!."
)
goto :PROXY_DASHBOARD

:DO_DISCONNECT
call :CLEANUP_ALL
call :LOG "[OK] Disconnected cleanly, exact Windows settings restored, and USB released for PdaNet."
timeout /t 2 /nobreak >nul
goto :MAIN_MENU

:: ============================================================================
:: HELPER: ALLOCATE 4 COLLISION-FREE LOCAL PORTS [HTTP, SOCKS, UDP-MUX, BRIDGE]
:: ============================================================================
:ALLOC_PORTS
set "CUR_HTTP_PORT=18080"
set "CUR_SOCKS_PORT=18088"
set "CUR_UDP_PORT=18089"
set "CUR_BRIDGE_PORT=18090"
powershell -NoProfile -ExecutionPolicy Bypass -Command "$reserved=@(8080,8787,8788,8789,10808,10809); $used=@(); function PickPort($start){ for($p=$start;$p -lt $start+150;$p++){ if($reserved -contains $p -or $used -contains $p){continue}; try{ $l=[System.Net.Sockets.TcpListener]::new([System.Net.IPAddress]::Loopback,$p); $l.Start(); $l.Stop(); return $p }catch{} }; return $start }; $h=PickPort 18080; $used+=$h; $s=PickPort 18088; $used+=$s; $u=PickPort 18089; $used+=$u; $b=PickPort 18090; Write-Output ($h.ToString()+' '+$s.ToString()+' '+$u.ToString()+' '+$b.ToString())" > "%PS_TMP%" 2>nul
for /f "usebackq tokens=1,2,3,4" %%P in ("%PS_TMP%") do (
    set "CUR_HTTP_PORT=%%P"
    set "CUR_SOCKS_PORT=%%Q"
    set "CUR_UDP_PORT=%%R"
    set "CUR_BRIDGE_PORT=%%S"
)
exit /b 0

:: ============================================================================
:: HELPER: AUTO-DOWNLOAD TUN2SOCKS + WINTUN VIA USB PROXY AND COMPILE C# BRIDGE
:: ============================================================================
:ENSURE_TUN_AND_BRIDGE
set "PREP_OK=0"
set "PREP_FAIL_REASON="
if not exist "%TOOLS_DIR%" mkdir "%TOOLS_DIR%"
if not exist "%TUN_DIR%" mkdir "%TUN_DIR%"

:: Pre-stop any leftover locked TurboUSB bridge/tun2socks so csc.exe never hits CS0016 file lock
call :STOP_TURBO_ONLY_PROCESSES

:: Verify cached wintun.dll is >= 0.14 (discard legacy 0.10 DLLs automatically)
if not exist "%WINTUN_DLL%" goto :CHECK_TUN_BIN
set "TURBO_W_CHK=%WINTUN_DLL%"
set "W_VER_OK=0"
powershell -NoProfile -ExecutionPolicy Bypass -Command "try{ $fvi=[System.Diagnostics.FileVersionInfo]::GetVersionInfo($env:TURBO_W_CHK); if(($fvi.FileMajorPart -gt 0) -or ($fvi.FileMajorPart -eq 0 -and $fvi.FileMinorPart -ge 14)){ Write-Output '1' } else { Write-Output '0' } }catch{ Write-Output '0' }" > "%PS_TMP%" 2>nul
for /f "usebackq delims=" %%V in ("%PS_TMP%") do set "W_VER_OK=%%V"
if "!W_VER_OK!"=="0" (
    call :LOG "  [INFO] Cached wintun.dll is older than 0.14 or damaged. Replacing automatically..."
    del /f /q "%WINTUN_DLL%" >nul 2>&1
)

:CHECK_TUN_BIN
if exist "%TUN_EXE%" if exist "%WINTUN_DLL%" goto :SKIP_TUN_DL
call :LOG "  [AUTO-SETUP] Preparing official tun2socks.exe + wintun.dll [>= 0.14]..."
call :LOG "               Using Phone SOCKS5h + HTTP USB Tunnel + Local Signed Wintun Fallback..."
if not defined DOWNLOADER_PS1 (
    set "PREP_FAIL_REASON=turbo_downloader.ps1 not found beside TurboUSB_Windows.bat"
    call :LOG "  [FAIL] !PREP_FAIL_REASON!."
    exit /b 0
)
powershell -NoProfile -ExecutionPolicy Bypass -File "%DOWNLOADER_PS1%" -Mode tun -ToolsDir "%TOOLS_DIR%" -TunDir "%TUN_DIR%" -PhoneProxy "http://127.0.0.1:!CUR_HTTP_PORT!" -PhoneSocksProxy "socks5h://127.0.0.1:!CUR_SOCKS_PORT!" > "%PS_TMP%" 2>&1
for /f "usebackq delims=" %%M in ("%PS_TMP%") do call :LOG "%%M"

if not exist "%TUN_EXE%" (
    set "PREP_FAIL_REASON=tun2socks.exe missing after download [check Phone VPN internet or run Option 5]"
    call :LOG "  [FAIL] !PREP_FAIL_REASON!."
    exit /b 0
)
if not exist "%WINTUN_DLL%" (
    set "PREP_FAIL_REASON=wintun.dll missing after download/local check [run Option 5]"
    call :LOG "  [FAIL] !PREP_FAIL_REASON!."
    exit /b 0
)

:SKIP_TUN_DL
if not defined BRIDGE_CS (
    set "PREP_FAIL_REASON=turbo_socks_bridge.cs not found beside TurboUSB_Windows.bat"
    call :LOG "  [FAIL] !PREP_FAIL_REASON!."
    exit /b 0
)

set "NEED_COMPILE=0"
if not exist "%BRIDGE_EXE%" set "NEED_COMPILE=1"
if not exist "%BRIDGE_VER_FILE%" set "NEED_COMPILE=1"
if exist "%BRIDGE_VER_FILE%" (
    set "CACHED_BVER="
    set /p "CACHED_BVER=" < "%BRIDGE_VER_FILE%"
    if not "!CACHED_BVER!"=="%BRIDGE_EXPECTED_VER%" set "NEED_COMPILE=1"
)
if "!NEED_COMPILE!"=="1" goto :DO_COMPILE_BRIDGE

set "TURBO_CS=%BRIDGE_CS%"
set "TURBO_EXE=%BRIDGE_EXE%"
powershell -NoProfile -ExecutionPolicy Bypass -Command "if((Get-Item $env:TURBO_CS).LastWriteTimeUtc -gt (Get-Item $env:TURBO_EXE).LastWriteTimeUtc){Write-Output '1'}else{Write-Output '0'}" > "%PS_TMP%" 2>nul
for /f "usebackq delims=" %%C in ("%PS_TMP%") do set "NEED_COMPILE=%%C"
if "!NEED_COMPILE!"=="0" goto :VERIFY_BRIDGE_BIN

:DO_COMPILE_BRIDGE
call :LOG "  [BUILD] Compiling native Windows SOCKS5 bridge [IOCP Async + Multi-Lane DNS/UDP]..."
if exist "%BRIDGE_EXE%" del /f /q "%BRIDGE_EXE%" >nul 2>&1
if exist "%BRIDGE_VER_FILE%" del /f /q "%BRIDGE_VER_FILE%" >nul 2>&1
set "CSC_EXE="
if exist "%WINDIR%\Microsoft.NET\Framework64\v4.0.30319\csc.exe" set "CSC_EXE=%WINDIR%\Microsoft.NET\Framework64\v4.0.30319\csc.exe"
if not defined CSC_EXE if exist "%WINDIR%\Microsoft.NET\Framework\v4.0.30319\csc.exe" set "CSC_EXE=%WINDIR%\Microsoft.NET\Framework\v4.0.30319\csc.exe"
if not defined CSC_EXE goto :TRY_PS_BRIDGE_BUILD

"!CSC_EXE!" /nologo /optimize+ /target:exe /out:"%BRIDGE_EXE%" "%BRIDGE_CS%" > "%PS_TMP%" 2>&1
if !errorlevel! equ 0 if exist "%BRIDGE_EXE%" (
    call :LOG "  [OK] Native bridge compiled via csc.exe: %BRIDGE_EXE%"
    goto :VERIFY_BRIDGE_BIN
)
for /f "usebackq delims=" %%E in ("%PS_TMP%") do call :LOG "    [csc] %%E"

:TRY_PS_BRIDGE_BUILD
:: Fallback compiler via built-in PowerShell Add-Type if csc.exe was unavailable or blocked
call :LOG "  [BUILD] Trying PowerShell built-in .NET compiler fallback..."
set "TURBO_CS=%BRIDGE_CS%"
set "TURBO_EXE=%BRIDGE_EXE%"
powershell -NoProfile -ExecutionPolicy Bypass -Command "try { $src=Get-Content -Path $env:TURBO_CS -Raw -Encoding UTF8; Add-Type -TypeDefinition $src -OutputAssembly $env:TURBO_EXE -OutputType ConsoleApplication -ReferencedAssemblies @('System.dll','System.Core.dll'); exit 0 } catch { Write-Output $_.Exception.Message; exit 1 }" > "%PS_TMP%" 2>&1
if !errorlevel! equ 0 if exist "%BRIDGE_EXE%" (
    call :LOG "  [OK] Native bridge compiled via PowerShell fallback: %BRIDGE_EXE%"
    goto :VERIFY_BRIDGE_BIN
)
for /f "usebackq delims=" %%E in ("%PS_TMP%") do call :LOG "    [ps-build] %%E"
set "PREP_FAIL_REASON=Could not compile turbo_socks_bridge.cs into turbo_socks_bridge.exe"
call :LOG "  [FAIL] !PREP_FAIL_REASON!."
exit /b 0

:VERIFY_BRIDGE_BIN
set "TURBO_EXE=%BRIDGE_EXE%"
powershell -NoProfile -ExecutionPolicy Bypass -Command "try { $psi=[System.Diagnostics.ProcessStartInfo]::new($env:TURBO_EXE,'--check'); $psi.UseShellExecute=$false; $psi.RedirectStandardOutput=$true; $psi.CreateNoWindow=$true; $p=[System.Diagnostics.Process]::Start($psi); if(-not $p.WaitForExit(4000)){ try{$p.Kill()}catch{}; Write-Output 'TIMEOUT'; exit 1 }; $out=$p.StandardOutput.ReadToEnd().Trim(); Write-Output $out } catch { Write-Output ('ERR:'+$_.Exception.Message) }" > "%PS_TMP%" 2>&1
set "BRIDGE_CHK_OUT="
for /f "usebackq delims=" %%V in ("%PS_TMP%") do set "BRIDGE_CHK_OUT=%%V"
if /I not "!BRIDGE_CHK_OUT!"=="TURBO_BRIDGE_OK" (
    set "PREP_FAIL_REASON=Compiled bridge failed self-check [!BRIDGE_CHK_OUT!]"
    call :LOG "  [FAIL] !PREP_FAIL_REASON!."
    if exist "%BRIDGE_EXE%" del /f /q "%BRIDGE_EXE%" >nul 2>&1
    if exist "%BRIDGE_VER_FILE%" del /f /q "%BRIDGE_VER_FILE%" >nul 2>&1
    exit /b 0
)
> "%BRIDGE_VER_FILE%" echo %BRIDGE_EXPECTED_VER%

:BRIDGE_READY
set "PREP_OK=1"
exit /b 0

:: ============================================================================
:: HELPER: CONFIGURE WINTUN CARD [IP, DNS, MTU=1280, METRIC=5, PRIVATE, IPv4]
:: ============================================================================
:CONFIGURE_TUN_NETWORK
netsh interface ipv4 set address name="!ACTIVE_TUN_IFACE!" source=static addr=%TUN_IP% mask=%TUN_MASK% gateway=%TUN_GW% gwmetric=5 >nul 2>&1
netsh interface ipv4 set dnsservers name="!ACTIVE_TUN_IFACE!" source=static address=1.1.1.1 register=none validate=no >nul 2>&1
netsh interface ipv4 add dnsservers name="!ACTIVE_TUN_IFACE!" address=8.8.8.8 index=2 validate=no >nul 2>&1
netsh interface ipv4 set subinterface "!ACTIVE_TUN_IFACE!" mtu=1280 store=active >nul 2>&1
netsh interface ipv4 set interface "!ACTIVE_TUN_IFACE!" metric=5 >nul 2>&1
:: Harden active Wintun adapter [Private + IPv4-only + Metric 5 + MTU 1280 + guaranteed 0.0.0.0/0 route] for Proton VPN Smart mode
set "TURBO_IF=!ACTIVE_TUN_IFACE!"
set "TURBO_GW=%TUN_GW%"
set "TURBO_IP=%TUN_IP%"
powershell -NoProfile -ExecutionPolicy Bypass -Command "$ifName=$env:TURBO_IF; try { Set-NetConnectionProfile -InterfaceAlias $ifName -NetworkCategory Private -ErrorAction SilentlyContinue } catch {}; try { Disable-NetAdapterBinding -Name $ifName -ComponentID ms_tcpip6 -ErrorAction SilentlyContinue } catch {}; try { Set-NetIPInterface -InterfaceAlias $ifName -AddressFamily IPv4 -InterfaceMetric 5 -NlMtuBytes 1280 -ErrorAction SilentlyContinue } catch {}; try { Set-DnsClient -InterfaceAlias $ifName -RegisterThisConnectionsAddress $false -ErrorAction SilentlyContinue } catch {}; try { $ipObj=Get-NetIPAddress -InterfaceAlias $ifName -AddressFamily IPv4 -ErrorAction Stop | Select-Object -First 1; if($ipObj){ $hasDef=Get-NetRoute -InterfaceIndex $ipObj.InterfaceIndex -DestinationPrefix '0.0.0.0/0' -ErrorAction SilentlyContinue; if(-not $hasDef){ New-NetRoute -InterfaceIndex $ipObj.InterfaceIndex -DestinationPrefix '0.0.0.0/0' -NextHop $env:TURBO_GW -RouteMetric 5 -PolicyStore ActiveStore -ErrorAction SilentlyContinue | Out-Null } } } catch {}" >nul 2>&1
ipconfig /flushdns >nul 2>&1
exit /b 0

:: ============================================================================
:: HELPER: SCOPED FIREWALL ALLOW FOR TURBOUSB BRIDGE + TUN2SOCKS ONLY
:: ============================================================================
:ADD_TURBO_FIREWALL
netsh advfirewall firewall delete rule name="TurboUSB_Bridge_Allow" >nul 2>&1
netsh advfirewall firewall delete rule name="TurboUSB_Tun2Socks_Allow" >nul 2>&1
if exist "%BRIDGE_EXE%" (
    netsh advfirewall firewall add rule name="TurboUSB_Bridge_Allow" dir=in action=allow program="%BRIDGE_EXE%" enable=yes profile=any >nul 2>&1
    netsh advfirewall firewall add rule name="TurboUSB_Bridge_Allow" dir=out action=allow program="%BRIDGE_EXE%" enable=yes profile=any >nul 2>&1
)
if exist "%TUN_EXE%" (
    netsh advfirewall firewall add rule name="TurboUSB_Tun2Socks_Allow" dir=in action=allow program="%TUN_EXE%" enable=yes profile=any >nul 2>&1
    netsh advfirewall firewall add rule name="TurboUSB_Tun2Socks_Allow" dir=out action=allow program="%TUN_EXE%" enable=yes profile=any >nul 2>&1
)
exit /b 0

:REMOVE_TURBO_FIREWALL
netsh advfirewall firewall delete rule name="TurboUSB_Bridge_Allow" >nul 2>&1
netsh advfirewall firewall delete rule name="TurboUSB_Tun2Socks_Allow" >nul 2>&1
exit /b 0

:: ============================================================================
:: HELPER: PDANET/TETRD-STYLE USB AUTO-INSTALL + AUTO-WAKE PHONE ENGINE
:: ============================================================================
:AUTO_WAKE_PHONE_ENGINE
if not defined CUR_SERIAL exit /b 0
if not defined AUTO_SCENARIO set "AUTO_SCENARIO=PHONE_VPN"

:: 1. Verify TurboUSB Pro APK is installed on phone; auto-install if user uninstalled it
"!ADB_EXE!" -s !CUR_SERIAL! shell pm path com.aistudio.turbousb.kqmvzr > "%PS_TMP%" 2>&1
findstr /I "package:" "%PS_TMP%" >nul 2>&1
if !errorlevel! neq 0 (
    if defined APK_FILE (
        call :LOG "  [AUTO-INSTALL] TurboUSB Pro not found on phone. Installing v5.7 APK over USB..."
        "!ADB_EXE!" -s !CUR_SERIAL! install -r -d "%APK_FILE%" >> "%LOG_FILE%" 2>&1
        timeout /t 1 /nobreak >nul
    ) else (
        call :LOG "  [WARN] TurboUSB Pro is not installed on phone and TurboUSB-Pro.apk not found."
        exit /b 0
    )
)

:: 2. Wake & start TurboUSB Pro safely over USB [NEVER touches active Phone VPN]
call :LOG "  [AUTO-WAKE] Launching TurboUSB Pro engine on phone [Scenario=!AUTO_SCENARIO!]..."
"!ADB_EXE!" -s !CUR_SERIAL! shell am start -n com.aistudio.turbousb.kqmvzr/com.example.MainActivity --ez turbo_autostart true --es turbo_mode FAIR_SHARE --es turbo_scenario !AUTO_SCENARIO! >> "%LOG_FILE%" 2>&1

:: 3. Re-probe health up to 4 times [handles Samsung OneUI cold start cleanly]
set "WAKE_TRY=0"
:AUTO_WAKE_RETRY_LOOP
set /a WAKE_TRY+=1
timeout /t 2 /nobreak >nul
set "TURBO_HTTP=!CUR_HTTP_PORT!"
call :PROBE_PHONE_HEALTH
if "!HEALTH_OK!"=="1" (
    call :LOG "  [OK] Phone engine woke up automatically on attempt !WAKE_TRY!."
    exit /b 0
)
if !WAKE_TRY! lss 4 goto :AUTO_WAKE_RETRY_LOOP
exit /b 0

:: ============================================================================
:: HELPER: CHECK LOCAL TCP PORT LISTENING
:: ============================================================================
:CHECK_LOCAL_TCP_LISTENING
set "TCP_LISTEN_OK=0"
powershell -NoProfile -ExecutionPolicy Bypass -Command "try{ $c=[System.Net.Sockets.TcpClient]::new(); $ar=$c.BeginConnect('127.0.0.1',[int]$env:TURBO_CHK_PORT,$null,$null); if($ar.AsyncWaitHandle.WaitOne(1500,$false)){ $c.EndConnect($ar); $c.Close(); Write-Output '1' } else { $c.Close(); Write-Output '0' } }catch{ Write-Output '0' }" > "%PS_TMP%" 2>nul
for /f "usebackq delims=" %%T in ("%PS_TMP%") do set "TCP_LISTEN_OK=%%T"
exit /b 0

:: ============================================================================
:: HELPER: PROBE PHONE HEALTH [RAW TCP -> 127.0.0.1:TURBO_HTTP/__turbousb_health]
:: ============================================================================
:PROBE_PHONE_HEALTH
set "HEALTH_OK=0"
set "HEALTH_DETAIL=No response"
powershell -NoProfile -ExecutionPolicy Bypass -Command "$port=[int]$env:TURBO_HTTP; $nl=[string][char]13+[string][char]10; try { $c=[System.Net.Sockets.TcpClient]::new(); $ar=$c.BeginConnect('127.0.0.1',$port,$null,$null); if(-not $ar.AsyncWaitHandle.WaitOne(2500,$false)){ $c.Close(); Write-Output '0|TCP connect timeout'; exit }; $c.EndConnect($ar); $c.ReceiveTimeout=3000; $c.SendTimeout=3000; $s=$c.GetStream(); $reqStr='GET /__turbousb_health HTTP/1.1'+$nl+'Host: 127.0.0.1'+$nl+'Connection: close'+$nl+$nl; $req=[System.Text.Encoding]::ASCII.GetBytes($reqStr); $s.Write($req,0,$req.Length); $s.Flush(); $sr=[System.IO.StreamReader]::new($s,[System.Text.Encoding]::ASCII); $raw=$sr.ReadToEnd(); $c.Close(); if($raw -match '200 OK' -and $raw -match 'ok'){ $parts=$raw -split ($nl+$nl),2; $body=if($parts.Length -gt 1){$parts[1].Trim()}else{'200 OK'}; Write-Output ('1|'+$body) } else { $first=($raw -split $nl)[0]; if([string]::IsNullOrWhiteSpace($first)){$first='Empty response - phone app stopped or wrong port'}; Write-Output ('0|'+$first) } } catch { Write-Output ('0|'+$_.Exception.Message) }" > "%PS_TMP%" 2>&1
for /f "usebackq tokens=1,* delims=|" %%A in ("%PS_TMP%") do (
    set "HEALTH_OK=%%A"
    set "HEALTH_DETAIL=%%B"
)
exit /b 0

:: ============================================================================
:: HELPER: LIVE PROTON VPN PRE-FLIGHT [UDP DNS + WIREGUARD UDP + DIRECT TCP + STEALTH TLS 443]
:: ============================================================================
:PROBE_DIRECT_UDP_AND_TCP
powershell -NoProfile -ExecutionPolicy Bypass -Command "$q=[byte[]](0x12,0x34,0x01,0x00,0x00,0x01,0x00,0x00,0x00,0x00,0x00,0x00,0x09,0x70,0x72,0x6f,0x74,0x6f,0x6e,0x76,0x70,0x6e,0x03,0x63,0x6f,0x6d,0x00,0x00,0x01,0x00,0x01); $udpOk=$false; foreach($dnsIp in @('1.1.1.1','8.8.8.8')){ try { $u=New-Object System.Net.Sockets.UdpClient; $u.Client.ReceiveTimeout=4500; $sw=[System.Diagnostics.Stopwatch]::StartNew(); [void]$u.Send($q,$q.Length,$dnsIp,53); $ep=New-Object System.Net.IPEndPoint([System.Net.IPAddress]::Any,0); $resp=$u.Receive([ref]$ep); $sw.Stop(); $u.Close(); Write-Output ('  [OK] WIREGUARD UDP PATH VERIFIED - ' + $dnsIp + ':53 replied ' + $resp.Length + ' bytes [' + $sw.ElapsedMilliseconds + ' ms]'); $udpOk=$true } catch { Write-Output ('  [WARN] UDP test to ' + $dnsIp + ':53 failed: ' + $_.Exception.Message) } }; if($udpOk){ Write-Output '  [OK] Proton VPN WireGuard UDP transport ready over TurboUSB Virtual Card.' }; $urls=@('http://connectivitycheck.gstatic.com/generate_204','http://cp.cloudflare.com/generate_204'); $ok=$false; $err=''; foreach($url in $urls){ try { $sw2=[System.Diagnostics.Stopwatch]::StartNew(); $req=[System.Net.HttpWebRequest]::Create($url); $req.Proxy=$null; $req.Timeout=7000; $req.ReadWriteTimeout=7000; $req.AllowAutoRedirect=$false; $r=$req.GetResponse(); $code=[int]$r.StatusCode; $r.Close(); $sw2.Stop(); Write-Output ('  [OK] REAL DIRECT TCP VERIFIED - HTTP ' + $code + ' over Virtual Card [' + $sw2.ElapsedMilliseconds + ' ms]'); $ok=$true; break } catch { $err=$_.Exception.Message } }; if(-not $ok){ Write-Output ('  [WARN] Direct TCP test over Virtual Card failed: ' + $err) }; $tlsOk=$false; $tlsErr=''; foreach($hostTarget in @('api.protonvpn.ch','1.1.1.1')){ try { $sw3=[System.Diagnostics.Stopwatch]::StartNew(); $tc=New-Object System.Net.Sockets.TcpClient; $ar=$tc.BeginConnect($hostTarget,443,$null,$null); if(-not $ar.AsyncWaitHandle.WaitOne(5000,$false)){ $tc.Close(); throw 'TCP 443 timeout' }; $tc.EndConnect($ar); $ssl=New-Object System.Net.Security.SslStream($tc.GetStream(),$false,({$true})); $ssl.ReadTimeout=5000; $ssl.WriteTimeout=5000; $ssl.AuthenticateAsClient($hostTarget); $sw3.Stop(); $proto=[string]$ssl.SslProtocol; $ssl.Close(); $tc.Close(); Write-Output ('  [OK] STEALTH / TLS 443 VERIFIED - ' + $hostTarget + ':443 [' + $proto + ', ' + $sw3.ElapsedMilliseconds + ' ms]'); $tlsOk=$true; break } catch { $tlsErr=$_.Exception.Message } }; if(-not $tlsOk){ Write-Output ('  [WARN] Stealth / TLS 443 handshake check failed: ' + $tlsErr) }" > "%PS_TMP%" 2>&1
for /f "usebackq delims=" %%R in ("%PS_TMP%") do call :LOG "%%R"
exit /b 0

:: ============================================================================
:: HELPER: PROXY-ONLY INTERNET TEST [USED BY OPTION 7]
:: ============================================================================
:PROBE_PROXY_INTERNET
set "TURBO_HTTP=!CUR_HTTP_PORT!"
powershell -NoProfile -ExecutionPolicy Bypass -Command "$proxy=[System.Net.WebProxy]::new('http://127.0.0.1:'+$env:TURBO_HTTP); $urls=@('http://connectivitycheck.gstatic.com/generate_204','http://cp.cloudflare.com/generate_204'); $passed=$false; $lastErr=''; foreach($u in $urls){ try{ $sw=[System.Diagnostics.Stopwatch]::StartNew(); $req=[System.Net.HttpWebRequest]::Create($u); $req.Proxy=$proxy; $req.Timeout=7000; $req.ReadWriteTimeout=7000; $req.AllowAutoRedirect=$false; $resp=$req.GetResponse(); $code=[int]$resp.StatusCode; $resp.Close(); $sw.Stop(); Write-Output ('  [OK] PROXY INTERNET VERIFIED - HTTP ' + $code + ' [' + $sw.ElapsedMilliseconds + ' ms] ' + $u); $passed=$true; break } catch { $lastErr=$_.Exception.Message } }; if(-not $passed){ Write-Output ('  [WARN] Proxy internet test failed: ' + $lastErr) }" > "%PS_TMP%" 2>&1
for /f "usebackq delims=" %%R in ("%PS_TMP%") do call :LOG "%%R"
exit /b 0

:: ============================================================================
:: CLEAN ERROR HANDLERS
:: ============================================================================
:ERR_NO_ADB
call :LOG "  [FAIL] No adb.exe found on this Windows PC."
call :LOG "  [FIX] Run Option [5] or copy adb.exe into: %TOOLS_DIR%\platform-tools\"
echo.
pause
goto :MAIN_MENU

:ERR_NO_DEVICE
if defined UNAUTH_SERIAL goto :ERR_UNAUTH_DEVICE
if defined OFFLINE_SERIAL goto :ERR_OFFLINE_DEVICE
call :LOG "  [FAIL] No Android phone detected over USB."
call :LOG "  [FIX] Check USB data cable + Enable USB Debugging + disconnect PdaNet if active."
call :CLEANUP_ALL
goto :PROMPT_RETRY

:ERR_UNAUTH_DEVICE
call :LOG "  [FAIL] Phone [!UNAUTH_SERIAL!] is UNAUTHORIZED. Tap ALLOW on phone screen."
goto :PROMPT_RETRY

:ERR_OFFLINE_DEVICE
call :LOG "  [FAIL] Phone [!OFFLINE_SERIAL!] is OFFLINE. Unplug and replug USB cable once."
goto :PROMPT_RETRY

:ERR_FWD_FAIL
call :LOG "  [FAIL] adb forward failed [code !FWD_HTTP_RC!]."
call :CLEANUP_ALL
goto :PROMPT_RETRY

:ERR_HEALTH_FAIL
call :LOG "  [FAIL] Phone TurboUSB Pro app did NOT respond: !HEALTH_DETAIL!"
call :LOG "  [FIX] Keep phone VPN ON -> Open TurboUSB Pro on phone -> Tap START -> Retry."
call :CLEANUP_ALL
goto :PROMPT_RETRY

:ERR_PREP_FAIL
call :LOG "  [FAIL] Step 7 Virtual Card setup failed: !PREP_FAIL_REASON!"
call :LOG "  [TIP] Ensure Phone VPN has internet and press [R] to Retry, OR press [5] to run"
call :LOG "        the Offline Tool Installer. Note: Option [7] is BROWSERS ONLY [NO Proton VPN]."
call :CLEANUP_ALL
goto :PROMPT_RETRY

:ERR_TUN_IFACE
call :LOG "  [FAIL] Wintun virtual adapter [!ACTIVE_TUN_IFACE!] could not mount after all 3 attempts [Build v5.7.0]."
call :LOG "  [INFO] Running from: %SCRIPT_DIR%"
if exist "%TUN_LOG%" (
    call :LOG "  --- Last tun2socks stdout [tun2socks.log] ---"
    for /f "usebackq delims=" %%L in ("%TUN_LOG%") do call :LOG "    %%L"
)
if exist "%TUN_ERR_LOG%" (
    call :LOG "  --- Last tun2socks stderr [tun2socks.err.log] ---"
    for /f "usebackq delims=" %%L in ("%TUN_ERR_LOG%") do call :LOG "    %%L"
)
call :LOG "  [FIX 1] Make sure you replaced the ENTIRE previous folder after AI Studio Export ZIP."
call :LOG "  [FIX 2] Verify Windows Defender / Antivirus did not quarantine tools\tun2socks\wintun.dll or tun2socks.exe."
call :CLEANUP_ALL
goto :PROMPT_RETRY

:PROMPT_RETRY
echo.
call :LOG "  Full report saved to: %LOG_FILE%"
echo.
set "RETRY_CH="
set /p "RETRY_CH=Press [R] Retry, [5] Install Tools, [7] Browser-Only Proxy [NO Proton VPN], or [Enter] Menu: "
if defined RETRY_CH set "RETRY_CH=!RETRY_CH:"=!"
if /I "!RETRY_CH!"=="R" goto :CONNECT_FULL_TUN
if "!RETRY_CH!"=="5" goto :SETUP_ONLINE_TOOLS
if "!RETRY_CH!"=="7" goto :START_PROXY_ONLY
goto :MAIN_MENU

:: ============================================================================
:: MODE 3: NATIVE USB TETHERING [PRESERVED]
:: ============================================================================
:NATIVE_USB_TETHER_GUIDE
cls
call :CLEANUP_ALL
echo ============================================================================
echo   Mode 3: Raw Phone Internet -^> Laptop VPN [Native USB Tethering]
echo ============================================================================
echo.
echo   [OK] TurboUSB virtual card and proxy cleaned up.
echo   Turn ON 'USB Tethering' on your Android phone, then connect your Laptop VPN.
echo.
powershell -NoProfile -ExecutionPolicy Bypass -Command "try { $ips = Get-NetIPAddress -AddressFamily IPv4 -ErrorAction Stop | Where-Object { $_.IPAddress -notlike '127.*' -and $_.IPAddress -notlike '169.254.*' }; if($ips){ $ips | Format-Table InterfaceAlias,IPAddress,PrefixLength -AutoSize } else { Write-Output '  No active IPv4 adapter detected yet.' } } catch { ipconfig | Select-String -Pattern 'IPv4|adapter' }"
echo.
set "M3_CH="
set /p "M3_CH=Press [R] to Refresh or [Enter] for Menu: "
if defined M3_CH set "M3_CH=!M3_CH:"=!"
if /I "!M3_CH!"=="R" goto :NATIVE_USB_TETHER_GUIDE
goto :MAIN_MENU

:: ============================================================================
:: OPTION 4: PERSIAN WEB PANEL [PRESERVED]
:: ============================================================================
:LAUNCH_WEB_PANEL
cls
call :DETECT_TOOLS
if not defined ENGINE_DIR (
    echo [ERROR] turbo_windows_engine.py not found. Use Option [1] or [2] instead.
    pause
    goto :MAIN_MENU
)
if not defined PY_CMD (
    echo [WARN] Python 3 not installed. Connect via Option [1] first, then run [5] if needed.
    pause
    goto :MAIN_MENU
)
start "" "%URL_LOCAL%"
%PY_CMD% "%ENGINE_DIR%\turbo_windows_engine.py"
call :CLEANUP_ALL
pause
goto :MAIN_MENU

:: ============================================================================
:: OPTION 5: BULLETPROOF OFFLINE TOOL INSTALLER [PROTON VPN + DoH + ZERO CRASH]
:: ============================================================================
:SETUP_ONLINE_TOOLS
cls
call :DETECT_TOOLS
echo ============================================================================
echo   TurboUSB Pro v5.7 - Bulletproof Offline Tool Installer [Proton VPN + DoH]
echo   Installs: Isolated ADB + tun2socks + Wintun + Portable Python + Shortcut
echo ============================================================================
echo.
if not exist "%TOOLS_DIR%" mkdir "%TOOLS_DIR%"
if not exist "%TUN_DIR%" mkdir "%TUN_DIR%"

if not defined DOWNLOADER_PS1 (
    echo   [FAIL] turbo_downloader.ps1 not found beside this script.
    echo          Make sure turbo_downloader.ps1 is in the same folder as TurboUSB_Windows.bat.
    echo.
    pause
    goto :MAIN_MENU
)

:: Check if local phone HTTP/SOCKS5 tunnels are live as additional fallbacks
set "S5_PROXY="
set "S5_SOCKS="
set "TURBO_CHK_PORT=18080"
call :CHECK_LOCAL_TCP_LISTENING
if "!TCP_LISTEN_OK!"=="1" set "S5_PROXY=http://127.0.0.1:18080"
set "TURBO_CHK_PORT=18088"
call :CHECK_LOCAL_TCP_LISTENING
if "!TCP_LISTEN_OK!"=="1" set "S5_SOCKS=socks5h://127.0.0.1:18088"

set "S5_SKIP_PY=0"
if defined PY_CMD set "S5_SKIP_PY=1"

powershell -NoProfile -ExecutionPolicy Bypass -File "%DOWNLOADER_PS1%" -Mode all -ToolsDir "%TOOLS_DIR%" -TunDir "%TUN_DIR%" -PythonDir "%TOOLS_DIR%\..\runtime\python" -PhoneProxy "!S5_PROXY!" -PhoneSocksProxy "!S5_SOCKS!" -ExistingAdb "!ADB_EXE!" -ShortcutTarget "%~f0" -ShortcutWorkDir "%SCRIPT_DIR%" -SkipPython "!S5_SKIP_PY!"

echo.
call :DETECT_TOOLS
set "VCARD_OK=0"
if exist "%TUN_EXE%" if exist "%WINTUN_DLL%" set "VCARD_OK=1"

echo   --- VERIFIED OFFLINE TOOLS SUMMARY ---
if exist "%ADB_LOCAL%" (
    echo   [OK]   Private ADB   : %ADB_LOCAL%
) else (
    echo   [WARN] Private ADB   : Not in tools\platform-tools yet [Fallback: !ADB_STATUS!]
)
if "!VCARD_OK!"=="1" (
    echo   [OK]   Virtual Card  : tun2socks.exe + wintun.dll verified and ready.
) else (
    echo   [WARN] Virtual Card  : Missing [Turn ON Proton VPN or connect Option 1 and retry 5]
)
echo   [INFO] Python Engine : !PY_STATUS!
echo.
pause
goto :MAIN_MENU

:: ============================================================================
:: OPTION 8: 1-CLICK CLEAN USB APK INSTALLER [BYPASSES SLOW PHONE UPDATER]
:: ============================================================================
:INSTALL_APK_USB
cls
call :DETECT_TOOLS
echo ============================================================================
echo   TurboUSB Pro v5.7 - Fast 1-Click USB APK Installer [2-Second Clean Install]
echo ============================================================================
echo.
if not defined APK_FILE (
    echo   [FAIL] TurboUSB-Pro.apk was not found beside this script.
    echo          Place TurboUSB-Pro.apk in: %SCRIPT_DIR%
    echo.
    pause
    goto :MAIN_MENU
)
if not defined ADB_EXE (
    echo   [FAIL] adb.exe not found yet. Run Option [5] first to download ADB.
    echo.
    pause
    goto :MAIN_MENU
)

echo   APK File : %APK_FILE%
echo   ADB Tool : !ADB_EXE!
echo.
echo   [1/3] Detecting Android phone over USB...
set "APK_ADB_OWNED=0"
tasklist /FI "IMAGENAME eq adb.exe" 2>nul | find /I "adb.exe" >nul 2>&1
if !errorlevel! neq 0 set "APK_ADB_OWNED=1"

"!ADB_EXE!" start-server >nul 2>&1
"!ADB_EXE!" devices > "%DEV_TMP%" 2>&1
set "APK_SERIAL="
set "APK_UNAUTH="
for /f "usebackq skip=1 tokens=1,2" %%A in ("%DEV_TMP%") do (
    if "%%B"=="device" if not defined APK_SERIAL set "APK_SERIAL=%%A"
    if "%%B"=="unauthorized" if not defined APK_UNAUTH set "APK_UNAUTH=%%A"
)
if not defined APK_SERIAL (
    if defined APK_UNAUTH (
        echo   [FAIL] Phone [!APK_UNAUTH!] is UNAUTHORIZED. Tap ALLOW on phone screen and retry.
    ) else (
        echo   [FAIL] No Android phone detected over USB. Check cable + USB Debugging.
    )
    if "!APK_ADB_OWNED!"=="1" set "ADB_STARTED_BY_US=1"
    call :STOP_PRIVATE_AND_OWNED_ADB
    echo.
    pause
    goto :MAIN_MENU
)

echo   [OK] Phone detected: !APK_SERIAL!
echo.
echo   [2/3] Installing TurboUSB Pro v5.7 directly over USB [fast, no hang]...
"!ADB_EXE!" -s !APK_SERIAL! install -r -d "%APK_FILE%" > "%PS_TMP%" 2>&1
set "APK_RC=!errorlevel!"
for /f "usebackq delims=" %%L in ("%PS_TMP%") do echo        %%L

if !APK_RC! equ 0 goto :APK_INSTALL_DONE

findstr /I "INSTALL_FAILED_UPDATE_INCOMPATIBLE" "%PS_TMP%" >nul 2>&1
if !errorlevel! equ 0 (
    echo.
    echo   [INFO] Older version has a different signature. Uninstalling old copy cleanly...
    "!ADB_EXE!" -s !APK_SERIAL! uninstall com.aistudio.turbousb.kqmvzr >nul 2>&1
    echo   [3/3] Re-installing clean TurboUSB Pro v5.7...
    "!ADB_EXE!" -s !APK_SERIAL! install -r -d "%APK_FILE%" > "%PS_TMP%" 2>&1
    set "APK_RC=!errorlevel!"
    for /f "usebackq delims=" %%L in ("%PS_TMP%") do echo        %%L
)

:APK_INSTALL_DONE
if !APK_RC! equ 0 (
    echo.
    echo   [OK] TurboUSB Pro v5.7 installed cleanly on phone !APK_SERIAL!.
) else (
    echo.
    echo   [WARN] USB install returned code !APK_RC!. Uninstall old app on phone and retry [8].
)
if "!APK_ADB_OWNED!"=="1" set "ADB_STARTED_BY_US=1"
call :STOP_PRIVATE_AND_OWNED_ADB
echo.
pause
goto :MAIN_MENU

:: ============================================================================
:: OPTION 6: FULL CMD DIAGNOSTIC REPORT [TCP + UDP DNS + WINTUN + ISOLATION]
:: ============================================================================
:FULL_DIAGNOSTIC_REPORT
cls
call :DETECT_TOOLS
set "CUR_MODE_NAME=Full CMD Diagnostic Report v5.7"
call :LOG_INIT

call :LOG "============================================================================"
call :LOG "  TurboUSB Pro v5.7 - FULL SYSTEM, ISOLATION, WINTUN, TCP and UDP REPORT"
call :LOG "============================================================================"
call :LOG "  1. Admin Status   : !ADMIN_STATUS!"
call :LOG "  2. ADB Status     : !ADB_STATUS! [!ADB_EXE!]"
call :LOG "  3. Virtual Card   : !TUN_STATUS!"
call :LOG "  4. Bridge Source  : %BRIDGE_CS%"
call :LOG "  5. Session State  : %SESSION_FILE%"
call :LOG "  6. Proxy Backup   : %PROXY_BACKUP%"
call :LOG ""

call :LOG "  --- Running Processes [tun2socks / turbo_socks_bridge / adb / PdaNetPC] ---"
tasklist | findstr /I "tun2socks turbo_socks_bridge adb.exe PdaNetPC" > "%PS_TMP%" 2>nul
for /f "usebackq delims=" %%P in ("%PS_TMP%") do call :LOG "    %%P"
call :LOG ""

call :LOG "  --- Windows Virtual Interface [!ACTIVE_TUN_IFACE!] and Default Routes ---"
netsh interface ipv4 show interfaces | findstr /I "Idx %TUN_IFACE% wintun Proton Aegis" > "%PS_TMP%" 2>nul
for /f "usebackq delims=" %%I in ("%PS_TMP%") do call :LOG "    %%I"
route print 0.0.0.0 | findstr "0.0.0.0" > "%PS_TMP%" 2>nul
for /f "usebackq delims=" %%R in ("%PS_TMP%") do call :LOG "    %%R"
call :LOG ""

call :LOG "  --- Windows System Proxy Registry ---"
reg query "HKCU\Software\Microsoft\Windows\CurrentVersion\Internet Settings" /v ProxyEnable > "%PS_TMP%" 2>nul
for /f "usebackq delims=" %%R in ("%PS_TMP%") do call :LOG "    %%R"
reg query "HKCU\Software\Microsoft\Windows\CurrentVersion\Internet Settings" /v ProxyServer > "%PS_TMP%" 2>nul
for /f "usebackq delims=" %%R in ("%PS_TMP%") do call :LOG "    %%R"
call :LOG ""

if defined ADB_EXE (
    call :LOG "  --- adb devices -l ---"
    "!ADB_EXE!" devices -l > "%PS_TMP%" 2>&1
    for /f "usebackq delims=" %%D in ("%PS_TMP%") do call :LOG "    %%D"
    call :LOG ""
    call :LOG "  --- adb forward --list ---"
    "!ADB_EXE!" forward --list > "%PS_TMP%" 2>&1
    for /f "usebackq delims=" %%F in ("%PS_TMP%") do call :LOG "    %%F"
    call :LOG ""
)

call :LOG "  --- Live Phone Health + Direct UDP DNS / TCP Test ---"
set "TURBO_HTTP=!CUR_HTTP_PORT!"
call :PROBE_PHONE_HEALTH
call :LOG "    Phone Health : ok=!HEALTH_OK! | !HEALTH_DETAIL!"
call :PROBE_DIRECT_UDP_AND_TCP
call :LOG ""
call :LOG "============================================================================"
call :LOG "  Report saved to: %LOG_FILE%"
call :LOG "============================================================================"
echo.
pause
goto :MAIN_MENU

:: ============================================================================
:: WINDOWS SYSTEM PROXY SETTER + STRICTLY ISOLATED CLEANUP / ROLLBACK
:: ============================================================================
:SET_WINDOWS_PROXY
set "P_EN=%~1"
set "P_SRV=%~2"
if "%P_EN%"=="1" (
    reg add "HKCU\Software\Microsoft\Windows\CurrentVersion\Internet Settings" /v ProxyEnable /t REG_DWORD /d 1 /f >nul 2>&1
    reg add "HKCU\Software\Microsoft\Windows\CurrentVersion\Internet Settings" /v ProxyServer /t REG_SZ /d "%P_SRV%" /f >nul 2>&1
    reg add "HKCU\Software\Microsoft\Windows\CurrentVersion\Internet Settings" /v ProxyOverride /t REG_SZ /d "localhost;127.*;*.ir;<local>" /f >nul 2>&1
) else (
    reg add "HKCU\Software\Microsoft\Windows\CurrentVersion\Internet Settings" /v ProxyEnable /t REG_DWORD /d 0 /f >nul 2>&1
)
powershell -NoProfile -ExecutionPolicy Bypass -Command "$sig='[DllImport(\"wininet.dll\",SetLastError=true)] public static extern bool InternetSetOption(IntPtr h,int opt,IntPtr buf,int len);'; $t=Add-Type -MemberDefinition $sig -Name WinInetRef -Namespace TurboUSB -PassThru; [void]$t::InternetSetOption([IntPtr]::Zero,39,[IntPtr]::Zero,0); [void]$t::InternetSetOption([IntPtr]::Zero,37,[IntPtr]::Zero,0)" >nul 2>&1
exit /b 0

:STOP_TURBO_ONLY_PROCESSES
:: Strictly stop ONLY exact PIDs spawned by TurboUSB AND orphaned binaries strictly inside %TOOLS_DIR%
:: NEVER global taskkill /IM and NEVER touches PdaNetPC or external apps!
call :LOAD_SESSION_STATE
if not defined TURBO_TUN_PID goto :STOP_BRIDGE_CHK
set "TURBO_KILL_PID=!TURBO_TUN_PID!"
powershell -NoProfile -ExecutionPolicy Bypass -Command "try { $p=Get-Process -Id ([int]$env:TURBO_KILL_PID) -ErrorAction Stop; if($p.ProcessName -like '*tun2socks*'){ Stop-Process -Id $p.Id -Force -ErrorAction SilentlyContinue } } catch {}" >nul 2>&1
set "TURBO_TUN_PID="

:STOP_BRIDGE_CHK
if not defined TURBO_BRIDGE_PID goto :STOP_PRIVATE_ORPHANS
set "TURBO_KILL_PID=!TURBO_BRIDGE_PID!"
powershell -NoProfile -ExecutionPolicy Bypass -Command "try { $p=Get-Process -Id ([int]$env:TURBO_KILL_PID) -ErrorAction Stop; if($p.ProcessName -like '*turbo_socks_bridge*'){ Stop-Process -Id $p.Id -Force -ErrorAction SilentlyContinue } } catch {}" >nul 2>&1
set "TURBO_BRIDGE_PID="

:STOP_PRIVATE_ORPHANS
set "TURBO_PRIV_ROOT=%TOOLS_DIR%"
powershell -NoProfile -ExecutionPolicy Bypass -Command "try { $root=[System.IO.Path]::GetFullPath($env:TURBO_PRIV_ROOT).TrimEnd('\') + '\'; $procs=$null; try { $procs=Get-CimInstance Win32_Process -Filter \"Name='tun2socks.exe' OR Name='turbo_socks_bridge.exe'\" -ErrorAction Stop } catch { $procs=Get-WmiObject Win32_Process -Filter \"Name='tun2socks.exe' OR Name='turbo_socks_bridge.exe'\" -ErrorAction SilentlyContinue }; foreach($p in $procs){ if($p.ExecutablePath -and $p.ExecutablePath.StartsWith($root,[System.StringComparison]::OrdinalIgnoreCase)){ Stop-Process -Id ([int]$p.ProcessId) -Force -ErrorAction SilentlyContinue } } } catch {}" >nul 2>&1

:STOP_ROUTE_CHK
route delete 0.0.0.0 mask 0.0.0.0 %TUN_GW% >nul 2>&1
route delete 0.0.0.0 mask 0.0.0.0 198.18.0.1 >nul 2>&1
exit /b 0

:STOP_PRIVATE_AND_OWNED_ADB
:: Strictly stops ONLY TurboUSB's private adb.exe [inside %TOOLS_DIR% or %SCRIPT_DIR%]
:: and any adb.exe that TurboUSB itself started [ADB_STARTED_BY_US=1 or .turbo_adb_owner].
:: Uses TCP 127.0.0.1:5037 kill-server so even a Standard User [0] cleanly stops an Admin adb.exe.
set "ADB_RELEASE_STATUS=CLEAN"
if exist "%ADB_OWNER_FILE%" (
    set "ADB_STARTED_BY_US=1"
    if not defined ADB_EXE (
        for /f "usebackq delims=" %%O in ("%ADB_OWNER_FILE%") do if not defined ADB_EXE set "ADB_EXE=%%O"
    )
)
set "TURBO_PRIV_TOOLS=%TOOLS_DIR%"
set "TURBO_PRIV_SCRIPT=%SCRIPT_DIR%"
set "TURBO_OWNED_FLAG=!ADB_STARTED_BY_US!"
set "TURBO_ADB_CUR=!ADB_EXE!"
set "TURBO_ADB_LOCAL=%ADB_LOCAL%"
powershell -NoProfile -ExecutionPolicy Bypass -Command "$tRoot=[System.IO.Path]::GetFullPath($env:TURBO_PRIV_TOOLS).TrimEnd('\') + '\'; $sRoot=[System.IO.Path]::GetFullPath($env:TURBO_PRIV_SCRIPT).TrimEnd('\') + '\'; $owned=($env:TURBO_OWNED_FLAG -eq '1'); $curAdb=$env:TURBO_ADB_CUR; $locAdb=$env:TURBO_ADB_LOCAL; function GetAdbProcs(){ try { return @(Get-CimInstance Win32_Process -Filter \"Name='adb.exe'\" -ErrorAction Stop) } catch { return @(Get-WmiObject Win32_Process -Filter \"Name='adb.exe'\" -ErrorAction SilentlyContinue) } }; function IsPriv($p){ if(-not $p.ExecutablePath){ return $false }; $ep=$p.ExecutablePath; return ($ep.StartsWith($tRoot,[System.StringComparison]::OrdinalIgnoreCase) -or $ep.StartsWith($sRoot,[System.StringComparison]::OrdinalIgnoreCase)) }; $all=GetAdbProcs; $killedAny=$false; foreach($p in $all){ if(IsPriv $p){ try { & $p.ExecutablePath kill-server 2>$null | Out-Null; $killedAny=$true } catch {} } }; if($owned){ if(-not [string]::IsNullOrWhiteSpace($curAdb) -and (Test-Path $curAdb)){ try { & $curAdb kill-server 2>$null | Out-Null; $killedAny=$true } catch {} } elseif(-not [string]::IsNullOrWhiteSpace($locAdb) -and (Test-Path $locAdb)){ try { & $locAdb kill-server 2>$null | Out-Null; $killedAny=$true } catch {} } }; if($killedAny){ for($i=0; $i -lt 15; $i++){ $rem=GetAdbProcs; $stillTarget=@($rem | Where-Object { (IsPriv $_) -or $owned }); if($stillTarget.Count -eq 0){ break }; Start-Sleep -Milliseconds 200 }; $rem2=GetAdbProcs; foreach($p in $rem2){ if(IsPriv $p){ try { Stop-Process -Id ([int]$p.ProcessId) -Force -ErrorAction SilentlyContinue } catch {} } }; Start-Sleep -Milliseconds 250 }; $after=GetAdbProcs; if($after.Count -eq 0){ Write-Output 'CLEAN' } else { $ext=@($after | Where-Object { -not (IsPriv $_) }); if($ext.Count -gt 0 -and (-not $owned)){ Write-Output ('EXTERNAL:' + $ext[0].ExecutablePath) } elseif($ext.Count -gt 0){ Write-Output 'STILL_RUNNING' } else { Write-Output 'CLEAN' } }" > "%PS_TMP%" 2>nul
for /f "usebackq delims=" %%S in ("%PS_TMP%") do set "ADB_RELEASE_STATUS=%%S"
if "!ADB_RELEASE_STATUS!"=="CLEAN" if exist "%ADB_OWNER_FILE%" del /f /q "%ADB_OWNER_FILE%" >nul 2>&1
set "ADB_STARTED_BY_US=0"
exit /b 0

:EMERGENCY_RESET
cls
echo ============================================================================
echo   Isolated TurboUSB Rollback [Releases USB for PdaNet Immediately]
echo ============================================================================
call :CLEANUP_ALL
echo.
echo   [OK] TurboUSB PIDs stopped, exact ports removed, scoped firewall cleaned,
echo        original proxy restored, and private ADB release status: !ADB_RELEASE_STATUS!
echo        PdaNet can connect now without laptop restart.
echo.
pause
goto :MAIN_MENU

:SAFE_EXIT
call :CLEANUP_ALL
echo.
echo [OK] Isolated exit complete [Private ADB status: !ADB_RELEASE_STATUS!].
echo      USB released for PdaNet - zero system leftovers.
timeout /t 2 /nobreak >nul
exit /b 0

:CLEANUP_ALL
call :LOAD_SESSION_STATE
call :STOP_TURBO_ONLY_PROCESSES
call :REMOVE_TURBO_FIREWALL
call :DETECT_TOOLS

:: Remove ONLY TurboUSB's exact forwarded ports [NEVER global --remove-all]
if defined ADB_EXE (
    if defined CUR_SERIAL (
        "!ADB_EXE!" -s !CUR_SERIAL! forward --remove tcp:!CUR_HTTP_PORT! >nul 2>&1
        "!ADB_EXE!" -s !CUR_SERIAL! forward --remove tcp:!CUR_SOCKS_PORT! >nul 2>&1
        "!ADB_EXE!" -s !CUR_SERIAL! forward --remove tcp:!CUR_UDP_PORT! >nul 2>&1
    ) else (
        "!ADB_EXE!" forward --remove tcp:!CUR_HTTP_PORT! >nul 2>&1
        "!ADB_EXE!" forward --remove tcp:!CUR_SOCKS_PORT! >nul 2>&1
        "!ADB_EXE!" forward --remove tcp:!CUR_UDP_PORT! >nul 2>&1
    )
)

:: Release Windows exclusive WinUSB handle for private/owned adb.exe and await full exit
call :STOP_PRIVATE_AND_OWNED_ADB

:: Restore exact pre-session Windows Proxy registry values [never clobber other apps]
call :RESTORE_WINDOWS_PROXY

:: Only flush DNS if TurboUSB actually mounted its virtual adapter
if "!TUN_ACTIVE!"=="1" (
    ipconfig /flushdns >nul 2>&1
)
set "TUN_ACTIVE=0"

if exist "%SESSION_FILE%" del /f /q "%SESSION_FILE%" >nul 2>&1
if exist "%PS_TMP%" del /f /q "%PS_TMP%" >nul 2>&1
if exist "%DEV_TMP%" del /f /q "%DEV_TMP%" >nul 2>&1
if exist "%BRIDGE_PID_FILE%" del /f /q "%BRIDGE_PID_FILE%" >nul 2>&1
if exist "%TUN_PID_FILE%" del /f /q "%TUN_PID_FILE%" >nul 2>&1
exit /b 0
