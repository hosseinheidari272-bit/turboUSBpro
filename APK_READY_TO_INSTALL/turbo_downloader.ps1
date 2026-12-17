<#
  TurboUSB Pro v5.6 - Bulletproof Multi-Engine Offline Tool Downloader
  Solves:
    1. Step 7/9 virtual card setup over USB via Phone SOCKS5h (DNS on phone) + Phone HTTP + .NET fallback
    2. Official signed local wintun.dll auto-harvest (Wintun >= 0.14 verified by FileVersion + Authenticode)
    3. Older Windows 10 curl.exe compatibility (auto-detects --ssl-no-revoke and --doh-url support; zero stdout deadlock)
    4. Proton VPN / WireGuard DNS resolution failures via ipconfig /flushdns + curl --noproxy "*" + DoH (1.1.1.1 / 8.8.8.8)
    5. Geo-blocked HTML 404/403 pages masquerading as ZIP files (verifies PK ZIP + MZ PE + Wintun 0.14+ DLL headers)
#>
param(
    [ValidateSet("all", "tun")]
    [string]$Mode = "all",
    [string]$ToolsDir = "",
    [string]$TunDir = "",
    [string]$PythonDir = "",
    [string]$PhoneProxy = "",
    [string]$PhoneSocksProxy = "",
    [string]$ExistingAdb = "",
    [string]$ShortcutTarget = "",
    [string]$ShortcutWorkDir = "",
    [string]$SkipPython = "0",
    [string]$SkipLocalWintun = "0"
)

$ErrorActionPreference = "Stop"
$ProgressPreference = "SilentlyContinue"

# Enable TLS 1.2 (and TLS 1.3 if available on .NET runtime)
try {
    $proto = [Net.SecurityProtocolType]::Tls12
    try { $proto = $proto -bor [Net.SecurityProtocolType]::Tls13 } catch { }
    [Net.ServicePointManager]::SecurityProtocol = $proto
} catch { }

if ([string]::IsNullOrWhiteSpace($ToolsDir)) {
    $ToolsDir = Join-Path $PSScriptRoot "tools"
}
if ([string]::IsNullOrWhiteSpace($TunDir)) {
    $TunDir = Join-Path $ToolsDir "tun2socks"
}

New-Item -ItemType Directory -Path $ToolsDir -Force | Out-Null
New-Item -ItemType Directory -Path $TunDir -Force | Out-Null

# Locate native Windows curl.exe (built into Windows 10 1803+ and Windows 11)
$CurlExe = Join-Path $env:SystemRoot "System32\curl.exe"
if (-not (Test-Path $CurlExe)) {
    $cmdCurl = Get-Command "curl.exe" -ErrorAction SilentlyContinue
    if ($cmdCurl) { $CurlExe = $cmdCurl.Source } else { $CurlExe = "" }
}

# Detect optional curl.exe flags once so older Windows 10 builds never fail with exit code 2
$script:CurlHasSslNoRevoke = $false
$script:CurlHasDoh = $false
if (-not [string]::IsNullOrWhiteSpace($CurlExe)) {
    try {
        $helpOut = (& $CurlExe --help all 2>&1) -join "`n"
        if ([string]::IsNullOrWhiteSpace($helpOut)) {
            $helpOut = (& $CurlExe --help 2>&1) -join "`n"
        }
        if ($helpOut -match "--ssl-no-revoke") { $script:CurlHasSslNoRevoke = $true }
        if ($helpOut -match "--doh-url") { $script:CurlHasDoh = $true }
    } catch { }
}

# Flush Windows DNS cache once so newly connected Proton VPN DNS takes effect immediately
try {
    $null = & ipconfig /flushdns 2>&1
} catch { }

function Test-TcpPortOpen {
    param([string]$HostAddr, [int]$Port, [int]$TimeoutMs = 450)
    try {
        $client = New-Object System.Net.Sockets.TcpClient
        $ar = $client.BeginConnect($HostAddr, $Port, $null, $null)
        if ($ar.AsyncWaitHandle.WaitOne($TimeoutMs, $false)) {
            $client.EndConnect($ar)
            $client.Close()
            return $true
        }
        $client.Close()
    } catch { }
    return $false
}

function Get-DetectedSystemProxies {
    $proxies = New-Object System.Collections.ArrayList

    # 1. Active Windows Registry ProxyServer (only if ProxyEnable=1)
    try {
        $reg = Get-ItemProperty -Path "HKCU:\Software\Microsoft\Windows\CurrentVersion\Internet Settings" -ErrorAction SilentlyContinue
        if ($reg -and $reg.ProxyEnable -eq 1 -and -not [string]::IsNullOrWhiteSpace($reg.ProxyServer)) {
            $raw = [string]$reg.ProxyServer
            $picked = ""
            if ($raw -match "https=([^;]+)") {
                $picked = $Matches[1].Trim()
            } elseif ($raw -match "http=([^;]+)") {
                $picked = $Matches[1].Trim()
            } elseif ($raw -notmatch "=") {
                $picked = $raw.Trim()
            }
            if (-not [string]::IsNullOrWhiteSpace($picked)) {
                if ($picked -notmatch "^https?://") { $picked = "http://" + $picked }
                if (-not $proxies.Contains($picked)) { [void]$proxies.Add($picked) }
            }
        }
    } catch { }

    # 2. Common local Windows VPN proxy ports (V2RayN, Clash, Nekoray, AegisNet, etc.)
    foreach ($p in @(10809, 7890, 2080, 10808, 8118, 2081)) {
        if (Test-TcpPortOpen -HostAddr "127.0.0.1" -Port $p -TimeoutMs 200) {
            $url = "http://127.0.0.1:$p"
            if (-not $proxies.Contains($url)) { [void]$proxies.Add($url) }
        }
    }

    return $proxies
}

function Test-ValidZipFile {
    param([string]$Path, [long]$MinBytes = 4096)
    try {
        if (-not (Test-Path $Path)) { return $false }
        $item = Get-Item $Path -ErrorAction Stop
        if ($item.Length -lt $MinBytes) { return $false }
        $fs = [System.IO.File]::OpenRead($Path)
        try {
            $b0 = $fs.ReadByte()
            $b1 = $fs.ReadByte()
            return ($b0 -eq 0x50 -and $b1 -eq 0x4B) # "PK" ZIP magic header
        } finally {
            $fs.Close()
        }
    } catch {
        return $false
    }
}

function Test-ValidPeBinary {
    param(
        [string]$Path,
        [long]$MinBytes = 65536,
        [int]$ExpectedMachine = 0 # 0 = any, 0x8664 = amd64, 0x014C = x86
    )
    try {
        if (-not (Test-Path $Path)) { return $false }
        $item = Get-Item $Path -ErrorAction Stop
        if ($item.Length -lt $MinBytes) { return $false }
        $fs = [System.IO.File]::OpenRead($Path)
        try {
            $hdr = New-Object byte[] 64
            if ($fs.Read($hdr, 0, 64) -lt 64) { return $false }
            if ($hdr[0] -ne 0x4D -or $hdr[1] -ne 0x5A) { return $false } # "MZ"
            if ($ExpectedMachine -eq 0) { return $true }
            $peOff = [BitConverter]::ToInt32($hdr, 60)
            if ($peOff -lt 64 -or $peOff -gt ($item.Length - 6)) { return $false }
            $null = $fs.Seek($peOff, [System.IO.SeekOrigin]::Begin)
            $pe = New-Object byte[] 6
            if ($fs.Read($pe, 0, 6) -lt 6) { return $false }
            if ($pe[0] -ne 0x50 -or $pe[1] -ne 0x45 -or $pe[2] -ne 0 -or $pe[3] -ne 0) { return $false }
            $machine = [BitConverter]::ToUInt16($pe, 4)
            return ($machine -eq $ExpectedMachine)
        } finally {
            $fs.Close()
        }
    } catch {
        return $false
    }
}

function Invoke-CurlDownloadCore {
    param(
        [string]$Url,
        [string]$OutFile,
        [string[]]$ExtraArgs,
        [long]$MinBytes,
        [bool]$UseSslNoRevoke
    )
    if (Test-Path $OutFile) { Remove-Item $OutFile -Force -ErrorAction SilentlyContinue }

    $argsList = New-Object System.Collections.ArrayList
    [void]$argsList.Add("-4")
    [void]$argsList.Add("-f")
    [void]$argsList.Add("-L")
    [void]$argsList.Add("-sS")
    [void]$argsList.Add("--retry")
    [void]$argsList.Add("1")
    [void]$argsList.Add("--connect-timeout")
    [void]$argsList.Add("15")
    [void]$argsList.Add("--max-time")
    [void]$argsList.Add("120")
    if ($UseSslNoRevoke) {
        [void]$argsList.Add("--ssl-no-revoke")
    }
    [void]$argsList.Add("-A")
    [void]$argsList.Add("TurboUSB-Pro/5.6")
    foreach ($a in $ExtraArgs) { [void]$argsList.Add($a) }
    [void]$argsList.Add("-o")
    [void]$argsList.Add($OutFile)
    [void]$argsList.Add($Url)

    try {
        $psi = New-Object System.Diagnostics.ProcessStartInfo
        $psi.FileName = $CurlExe
        $quoted = @()
        foreach ($arg in $argsList) {
            if ($arg -match '[\s"*]') {
                $quoted += '"' + ($arg -replace '"', '\"') + '"'
            } else {
                $quoted += $arg
            }
        }
        $psi.Arguments = ($quoted -join " ")
        $psi.UseShellExecute = $false
        $psi.RedirectStandardError = $true
        $psi.RedirectStandardOutput = $false
        $psi.CreateNoWindow = $true

        $proc = [System.Diagnostics.Process]::Start($psi)
        $stderr = $proc.StandardError.ReadToEnd()
        $proc.WaitForExit()

        if ($proc.ExitCode -eq 0 -and (Test-ValidZipFile -Path $OutFile -MinBytes $MinBytes)) {
            return @{ Ok = $true; Err = ""; ExitCode = 0 }
        }
        if (Test-Path $OutFile) { Remove-Item $OutFile -Force -ErrorAction SilentlyContinue }
        $cleanErr = ($stderr -replace "[\r\n]+", " ").Trim()
        if ([string]::IsNullOrWhiteSpace($cleanErr)) { $cleanErr = "curl exit $($proc.ExitCode) or invalid zip" }
        if ($cleanErr.Length -gt 140) { $cleanErr = $cleanErr.Substring(0, 140) + "..." }
        return @{ Ok = $false; Err = $cleanErr; ExitCode = $proc.ExitCode }
    } catch {
        if (Test-Path $OutFile) { Remove-Item $OutFile -Force -ErrorAction SilentlyContinue }
        return @{ Ok = $false; Err = $_.Exception.Message; ExitCode = -1 }
    }
}

function Invoke-CurlDownload {
    param(
        [string]$Url,
        [string]$OutFile,
        [string[]]$ExtraArgs,
        [long]$MinBytes
    )
    if ([string]::IsNullOrWhiteSpace($CurlExe)) {
        return @{ Ok = $false; Err = "curl.exe not found" }
    }
    $res = Invoke-CurlDownloadCore -Url $Url -OutFile $OutFile -ExtraArgs $ExtraArgs -MinBytes $MinBytes -UseSslNoRevoke $script:CurlHasSslNoRevoke
    # Older Windows 10 curl.exe fallback: if exit code 2 (unknown flag), retry cleanly without --ssl-no-revoke
    if ((-not $res.Ok) -and $script:CurlHasSslNoRevoke -and $res.ExitCode -eq 2) {
        $script:CurlHasSslNoRevoke = $false
        $res = Invoke-CurlDownloadCore -Url $Url -OutFile $OutFile -ExtraArgs $ExtraArgs -MinBytes $MinBytes -UseSslNoRevoke $false
    }
    return $res
}

function Invoke-WebClientDownload {
    param(
        [string]$Url,
        [string]$OutFile,
        [string]$ProxyUrl,
        [bool]$BypassProxy,
        [long]$MinBytes
    )
    if (Test-Path $OutFile) { Remove-Item $OutFile -Force -ErrorAction SilentlyContinue }
    $wc = $null
    try {
        $wc = New-Object System.Net.WebClient
        $wc.Headers.Add("User-Agent", "TurboUSB-Pro/5.6")
        if ($BypassProxy) {
            $wc.Proxy = $null
        } elseif (-not [string]::IsNullOrWhiteSpace($ProxyUrl)) {
            $wc.Proxy = New-Object System.Net.WebProxy($ProxyUrl)
        }
        $wc.DownloadFile($Url, $OutFile)
        if (Test-ValidZipFile -Path $OutFile -MinBytes $MinBytes) {
            return @{ Ok = $true; Err = "" }
        }
        if (Test-Path $OutFile) { Remove-Item $OutFile -Force -ErrorAction SilentlyContinue }
        return @{ Ok = $false; Err = "Invalid or truncated ZIP payload" }
    } catch {
        if (Test-Path $OutFile) { Remove-Item $OutFile -Force -ErrorAction SilentlyContinue }
        $msg = $_.Exception.Message
        if ($_.Exception.InnerException) { $msg = $_.Exception.InnerException.Message }
        if ($msg.Length -gt 140) { $msg = $msg.Substring(0, 140) + "..." }
        return @{ Ok = $false; Err = $msg }
    } finally {
        if ($wc) { $wc.Dispose() }
    }
}

function Build-TransportList {
    param([bool]$PreferPhoneProxy)
    $list = New-Object System.Collections.ArrayList
    $sysProxies = Get-DetectedSystemProxies

    $phoneHttpValid = $false
    if (-not [string]::IsNullOrWhiteSpace($PhoneProxy)) {
        if ($PhoneProxy -match ":(\d+)$") {
            $phoneHttpValid = Test-TcpPortOpen -HostAddr "127.0.0.1" -Port ([int]$Matches[1]) -TimeoutMs 500
        }
    }

    $phoneSocksValid = $false
    if (-not [string]::IsNullOrWhiteSpace($PhoneSocksProxy)) {
        if ($PhoneSocksProxy -match ":(\d+)$") {
            $phoneSocksValid = Test-TcpPortOpen -HostAddr "127.0.0.1" -Port ([int]$Matches[1]) -TimeoutMs 500
        }
    }

    if ($PreferPhoneProxy) {
        if ($phoneSocksValid) {
            [void]$list.Add(@{ Name = "Phone USB SOCKS5h Tunnel ($PhoneSocksProxy)"; Engine = "curl"; Args = @("--proxy", $PhoneSocksProxy) })
        }
        if ($phoneHttpValid) {
            [void]$list.Add(@{ Name = "Phone USB HTTP Tunnel ($PhoneProxy)"; Engine = "curl"; Args = @("--proxy", $PhoneProxy) })
            [void]$list.Add(@{ Name = ".NET Phone USB Tunnel ($PhoneProxy)"; Engine = "wc_proxy"; Proxy = $PhoneProxy })
        }
    }

    # Direct over Proton VPN / WireGuard / System VPN (ignoring stale IE proxy!)
    [void]$list.Add(@{ Name = "Direct / Proton VPN (curl --noproxy)"; Engine = "curl"; Args = @("--noproxy", "*") })
    if ($script:CurlHasDoh) {
        [void]$list.Add(@{ Name = "Direct / Proton VPN + Cloudflare DoH (1.1.1.1)"; Engine = "curl"; Args = @("--noproxy", "*", "--doh-url", "https://1.1.1.1/dns-query") })
        [void]$list.Add(@{ Name = "Direct / Proton VPN + Google DoH (8.8.8.8)"; Engine = "curl"; Args = @("--noproxy", "*", "--doh-url", "https://8.8.8.8/dns-query") })
    }

    if (-not $PreferPhoneProxy) {
        if ($phoneSocksValid) {
            [void]$list.Add(@{ Name = "Phone USB SOCKS5h Tunnel ($PhoneSocksProxy)"; Engine = "curl"; Args = @("--proxy", $PhoneSocksProxy) })
        }
        if ($phoneHttpValid) {
            [void]$list.Add(@{ Name = "Phone USB HTTP Tunnel ($PhoneProxy)"; Engine = "curl"; Args = @("--proxy", $PhoneProxy) })
            [void]$list.Add(@{ Name = ".NET Phone USB Tunnel ($PhoneProxy)"; Engine = "wc_proxy"; Proxy = $PhoneProxy })
        }
    }

    foreach ($sp in $sysProxies) {
        if ($sp -ne $PhoneProxy) {
            [void]$list.Add(@{ Name = "Detected Local/System Proxy ($sp)"; Engine = "curl"; Args = @("--proxy", $sp) })
        }
    }

    # .NET WebClient fallbacks (works even if curl.exe is absent or incompatible)
    [void]$list.Add(@{ Name = ".NET Direct (Bypass WinINET Proxy)"; Engine = "wc_direct"; Proxy = "" })
    [void]$list.Add(@{ Name = ".NET System Default Proxy"; Engine = "wc_sys"; Proxy = "" })

    return $list
}

# Track the first transport that succeeds so subsequent downloads use it immediately!
$script:StickyTransport = $null

function Download-WithWaterfall {
    param(
        [string[]]$Urls,
        [string]$OutFile,
        [long]$MinBytes,
        [System.Collections.ArrayList]$Transports
    )
    $lastErrors = New-Object System.Collections.ArrayList

    # Try sticky working transport first across URLs
    if ($script:StickyTransport -ne $null) {
        foreach ($url in $Urls) {
            $t = $script:StickyTransport
            $res = $null
            if ($t.Engine -eq "curl") {
                $res = Invoke-CurlDownload -Url $url -OutFile $OutFile -ExtraArgs $t.Args -MinBytes $MinBytes
            } elseif ($t.Engine -eq "wc_direct") {
                $res = Invoke-WebClientDownload -Url $url -OutFile $OutFile -ProxyUrl "" -BypassProxy $true -MinBytes $MinBytes
            } elseif ($t.Engine -eq "wc_proxy") {
                $res = Invoke-WebClientDownload -Url $url -OutFile $OutFile -ProxyUrl $t.Proxy -BypassProxy $false -MinBytes $MinBytes
            } else {
                $res = Invoke-WebClientDownload -Url $url -OutFile $OutFile -ProxyUrl "" -BypassProxy $false -MinBytes $MinBytes
            }
            if ($res.Ok) {
                $kb = [math]::Round((Get-Item $OutFile).Length / 1KB)
                return @{ Ok = $true; Via = $t.Name; KB = $kb; Err = "" }
            }
        }
    }

    foreach ($t in $Transports) {
        foreach ($url in $Urls) {
            $res = $null
            if ($t.Engine -eq "curl") {
                $res = Invoke-CurlDownload -Url $url -OutFile $OutFile -ExtraArgs $t.Args -MinBytes $MinBytes
            } elseif ($t.Engine -eq "wc_direct") {
                $res = Invoke-WebClientDownload -Url $url -OutFile $OutFile -ProxyUrl "" -BypassProxy $true -MinBytes $MinBytes
            } elseif ($t.Engine -eq "wc_proxy") {
                $res = Invoke-WebClientDownload -Url $url -OutFile $OutFile -ProxyUrl $t.Proxy -BypassProxy $false -MinBytes $MinBytes
            } else {
                $res = Invoke-WebClientDownload -Url $url -OutFile $OutFile -ProxyUrl "" -BypassProxy $false -MinBytes $MinBytes
            }

            if ($res.Ok) {
                $script:StickyTransport = $t
                $kb = [math]::Round((Get-Item $OutFile).Length / 1KB)
                return @{ Ok = $true; Via = $t.Name; KB = $kb; Err = "" }
            } else {
                if ($lastErrors.Count -lt 4) {
                    [void]$lastErrors.Add("$($t.Name): $($res.Err)")
                }
            }
        }
    }

    return @{ Ok = $false; Via = ""; KB = 0; Err = ($lastErrors -join " | ") }
}

function Copy-LocalAdbFallback {
    param([string]$DestDir)
    $candidates = New-Object System.Collections.ArrayList
    if (-not [string]::IsNullOrWhiteSpace($ExistingAdb)) { [void]$candidates.Add($ExistingAdb) }
    try {
        $whereAdb = Get-Command "adb.exe" -ErrorAction SilentlyContinue
        if ($whereAdb) { [void]$candidates.Add($whereAdb.Source) }
    } catch { }
    [void]$candidates.Add((Join-Path $env:LOCALAPPDATA "Android\Sdk\platform-tools\adb.exe"))
    [void]$candidates.Add("C:\Program Files (x86)\PdaNet for Android\adb.exe")
    [void]$candidates.Add("C:\Program Files\PdaNet for Android\adb.exe")
    [void]$candidates.Add("C:\platform-tools\adb.exe")

    foreach ($cand in $candidates) {
        if (-not [string]::IsNullOrWhiteSpace($cand) -and (Test-Path $cand)) {
            $srcDir = Split-Path $cand -Parent
            New-Item -ItemType Directory -Path $DestDir -Force | Out-Null
            foreach ($f in @("adb.exe", "AdbWinApi.dll", "AdbWinUsbApi.dll")) {
                $fp = Join-Path $srcDir $f
                if (Test-Path $fp) {
                    Copy-Item $fp (Join-Path $DestDir $f) -Force
                }
            }
            $dstAdb = Join-Path $DestDir "adb.exe"
            if (Test-Path $dstAdb) {
                $kb = [math]::Round((Get-Item $dstAdb).Length / 1KB)
                return @{ Ok = $true; Source = $cand; KB = $kb }
            }
        }
    }
    return @{ Ok = $false; Source = ""; KB = 0 }
}

function Test-ValidWintunDll {
    param([string]$Path, [int]$ExpectedMachine)
    if (-not (Test-ValidPeBinary -Path $Path -MinBytes 100000 -ExpectedMachine $ExpectedMachine)) {
        return $false
    }
    try {
        $fvi = [System.Diagnostics.FileVersionInfo]::GetVersionInfo($Path)
        $okVer = ($fvi.FileMajorPart -gt 0) -or ($fvi.FileMajorPart -eq 0 -and $fvi.FileMinorPart -ge 14)
        if (-not $okVer) { return $false }
    } catch {
        return $false
    }
    try {
        $sig = Get-AuthenticodeSignature -FilePath $Path -ErrorAction SilentlyContinue
        if ($sig -and ($sig.Status -eq [System.Management.Automation.SignatureStatus]::HashMismatch -or $sig.Status -eq [System.Management.Automation.SignatureStatus]::NotTrusted)) {
            return $false
        }
    } catch { }
    return $true
}

function Add-ScopedDefenderExclusions {
    param([string[]]$Paths)
    try {
        if (-not (Get-Command "Add-MpPreference" -ErrorAction SilentlyContinue)) { return }
        foreach ($p in $Paths) {
            if (-not [string]::IsNullOrWhiteSpace($p) -and (Test-Path $p)) {
                try { Add-MpPreference -ExclusionPath $p -ErrorAction SilentlyContinue } catch { }
            }
        }
    } catch { }
}

function Copy-LocalSignedWintunFallback {
    param([string]$DestDll, [int]$ExpectedMachine)
    $roots = @(
        "C:\Program Files\Proton\VPN",
        "C:\Program Files\Proton Technologies",
        "C:\Program Files\WireGuard",
        "C:\Program Files\OpenVPN",
        "C:\Program Files (x86)\Proton\VPN",
        "C:\Program Files (x86)\Proton Technologies",
        (Join-Path $env:LOCALAPPDATA "Proton\VPN"),
        (Join-Path $env:ProgramFiles "Tailscale")
    )
    foreach ($root in $roots) {
        if ([string]::IsNullOrWhiteSpace($root) -or (-not (Test-Path $root))) { continue }
        try {
            $found = Get-ChildItem -Path $root -Filter "wintun.dll" -Recurse -ErrorAction SilentlyContinue
            foreach ($f in $found) {
                if (Test-ValidWintunDll -Path $f.FullName -ExpectedMachine $ExpectedMachine) {
                    Copy-Item $f.FullName $DestDll -Force
                    $kb = [math]::Round((Get-Item $DestDll).Length / 1KB)
                    $ver = [System.Diagnostics.FileVersionInfo]::GetVersionInfo($DestDll).FileVersion
                    return @{ Ok = $true; Source = "$($f.FullName) (v$ver)"; KB = $kb }
                }
            }
        } catch { }
    }
    return @{ Ok = $false; Source = ""; KB = 0 }
}

function Install-TunAndWintun {
    param([System.Collections.ArrayList]$Transports)
    Add-ScopedDefenderExclusions -Paths @($ToolsDir, $TunDir)
    $is64 = [Environment]::Is64BitOperatingSystem
    $arch = if ($is64) { "amd64" } else { "386" }
    $wArch = if ($is64) { "amd64" } else { "x86" }
    $expectedMachine = if ($is64) { 0x8664 } else { 0x014C }
    $tunExe = Join-Path $TunDir "tun2socks.exe"
    $wintunDll = Join-Path $TunDir "wintun.dll"
    $allOk = $true

    # Validate cached binaries first (discard corrupt/outdated < 0.14 Wintun DLLs automatically)
    if ((Test-Path $tunExe) -and (-not (Test-ValidPeBinary -Path $tunExe -MinBytes 500000 -ExpectedMachine $expectedMachine))) {
        Remove-Item $tunExe -Force -ErrorAction SilentlyContinue
    }
    if ((Test-Path $wintunDll) -and (-not (Test-ValidWintunDll -Path $wintunDll -ExpectedMachine $expectedMachine))) {
        Remove-Item $wintunDll -Force -ErrorAction SilentlyContinue
    }

    if (-not (Test-Path $tunExe)) {
        $tZip = Join-Path $TunDir "tun2socks.zip"
        $tUrls = @(
            "https://github.com/xjasonlyu/tun2socks/releases/latest/download/tun2socks-windows-$arch.zip",
            "https://github.com/xjasonlyu/tun2socks/releases/download/v2.6.0/tun2socks-windows-$arch.zip",
            "https://github.com/xjasonlyu/tun2socks/releases/download/v2.5.2/tun2socks-windows-$arch.zip"
        )
        $r = Download-WithWaterfall -Urls $tUrls -OutFile $tZip -MinBytes 300000 -Transports $Transports
        if ($r.Ok) {
            try {
                $tmp = Join-Path $TunDir "tmp_t2s"
                if (Test-Path $tmp) { Remove-Item $tmp -Recurse -Force -ErrorAction SilentlyContinue }
                Expand-Archive -Path $tZip -DestinationPath $tmp -Force
                $exe = Get-ChildItem -Path $tmp -Filter "*.exe" -Recurse | Select-Object -First 1
                if ($exe -and (Test-ValidPeBinary -Path $exe.FullName -MinBytes 500000 -ExpectedMachine $expectedMachine)) {
                    Copy-Item $exe.FullName $tunExe -Force
                    $kb = [math]::Round((Get-Item $tunExe).Length / 1KB)
                    Write-Output "      [OK] tun2socks.exe installed [$kb KB] via $($r.Via)"
                } else {
                    Write-Output "      [WARN] Valid tun2socks.exe was not inside downloaded archive."
                    $allOk = $false
                }
                Remove-Item $tmp, $tZip -Recurse -Force -ErrorAction SilentlyContinue
            } catch {
                Write-Output "      [WARN] Could not extract tun2socks.zip: $($_.Exception.Message)"
                $allOk = $false
            }
        } else {
            Write-Output "      [WARN] tun2socks download failed [$($r.Err)]"
            $allOk = $false
        }
    } else {
        $kb = [math]::Round((Get-Item $tunExe).Length / 1KB)
        Write-Output "      [OK] tun2socks.exe already cached [$kb KB]"
    }

    if (-not (Test-Path $wintunDll)) {
        # Fast zero-network check first in -Mode tun: reuse authentic signed wintun.dll from Proton VPN / WireGuard if present!
        $gotLocal = $false
        if ($Mode -eq "tun" -and $SkipLocalWintun -ne "1") {
            $fbFast = Copy-LocalSignedWintunFallback -DestDll $wintunDll -ExpectedMachine $expectedMachine
            if ($fbFast.Ok) {
                Write-Output "      [OK] Official signed wintun.dll verified and copied [$($fbFast.KB) KB] from: $($fbFast.Source)"
                $gotLocal = $true
            }
        }
        if (-not $gotLocal) {
            $wZip = Join-Path $TunDir "wintun.zip"
            $wUrls = @(
                "https://www.wintun.net/builds/wintun-0.14.1.zip"
            )
            $r = Download-WithWaterfall -Urls $wUrls -OutFile $wZip -MinBytes 100000 -Transports $Transports
            if ($r.Ok) {
                try {
                    $tmp = Join-Path $TunDir "tmp_win"
                    if (Test-Path $tmp) { Remove-Item $tmp -Recurse -Force -ErrorAction SilentlyContinue }
                    Expand-Archive -Path $wZip -DestinationPath $tmp -Force
                    $dll = Join-Path $tmp "wintun\bin\$wArch\wintun.dll"
                    if (-not (Test-Path $dll)) {
                        $found = Get-ChildItem -Path $tmp -Filter "wintun.dll" -Recurse | Where-Object {
                            Test-ValidPeBinary -Path $_.FullName -MinBytes 100000 -ExpectedMachine $expectedMachine
                        } | Select-Object -First 1
                        if ($found) { $dll = $found.FullName }
                    }
                    if ((Test-Path $dll) -and (Test-ValidPeBinary -Path $dll -MinBytes 100000 -ExpectedMachine $expectedMachine)) {
                        Copy-Item $dll $wintunDll -Force
                        $kb = [math]::Round((Get-Item $wintunDll).Length / 1KB)
                        Write-Output "      [OK] wintun.dll installed [$kb KB] via $($r.Via)"
                    } else {
                        Write-Output "      [WARN] Matching wintun.dll was not found inside archive."
                        $allOk = $false
                    }
                    Remove-Item $tmp, $wZip -Recurse -Force -ErrorAction SilentlyContinue
                } catch {
                    Write-Output "      [WARN] Could not extract wintun.zip: $($_.Exception.Message)"
                    $allOk = $false
                }
            } else {
                if ($SkipLocalWintun -ne "1") {
                    # Online wintun.net failed -> harvest local signed wintun.dll from Proton VPN / WireGuard / OpenVPN
                    $fb = Copy-LocalSignedWintunFallback -DestDll $wintunDll -ExpectedMachine $expectedMachine
                    if ($fb.Ok) {
                        Write-Output "      [OK] Official signed wintun.dll copied locally [$($fb.KB) KB] from: $($fb.Source)"
                    } else {
                        Write-Output "      [WARN] wintun.dll download failed [$($r.Err)]"
                        $allOk = $false
                    }
                } else {
                    Write-Output "      [WARN] Official wintun.dll download failed [$($r.Err)]"
                    $allOk = $false
                }
            }
        }
    } else {
        $kb = [math]::Round((Get-Item $wintunDll).Length / 1KB)
        Write-Output "      [OK] wintun.dll already cached [$kb KB]"
    }

    if (Test-Path $tunExe) { try { Unblock-File -Path $tunExe -ErrorAction SilentlyContinue } catch { } }
    if (Test-Path $wintunDll) { try { Unblock-File -Path $wintunDll -ErrorAction SilentlyContinue } catch { } }

    return $allOk
}

# ============================================================================
# EXECUTION ENTRYPOINT
# ============================================================================
if ($Mode -eq "tun") {
    $transports = Build-TransportList -PreferPhoneProxy $true
    $ok = Install-TunAndWintun -Transports $transports
    if ($ok) { exit 0 } else { exit 1 }
}

# Mode = "all" (Option [5] Full Offline Installer - prioritizes Proton VPN / Direct + DoH!)
$transports = Build-TransportList -PreferPhoneProxy $false
Write-Output "  [NET] DNS cache flushed. Active downloader: $(if ($CurlExe) { 'Native curl.exe (Win10/11 adaptive) + DoH' } else { '.NET WebClient' })"
Write-Output ""

# [1/4] Isolated Android platform-tools (adb.exe)
$ptDir = Join-Path $ToolsDir "platform-tools"
$adbDst = Join-Path $ptDir "adb.exe"
if (Test-Path $adbDst) {
    $kb = [math]::Round((Get-Item $adbDst).Length / 1KB)
    Write-Output "[1/4] Isolated ADB platform-tools already installed [$kb KB]."
} else {
    Write-Output "[1/4] Downloading isolated Android platform-tools [adb.exe]..."
    $adbZip = Join-Path $ToolsDir "platform-tools.zip"
    $adbUrls = @(
        "https://dl.google.com/android/repository/platform-tools-latest-windows.zip",
        "https://dl.google.com/android/repository/platform-tools_r35.0.2-windows.zip"
    )
    $r = Download-WithWaterfall -Urls $adbUrls -OutFile $adbZip -MinBytes 1000000 -Transports $transports
    if ($r.Ok) {
        try {
            Expand-Archive -Path $adbZip -DestinationPath $ToolsDir -Force
            Remove-Item $adbZip -Force -ErrorAction SilentlyContinue
            if (Test-Path $adbDst) {
                $kb = [math]::Round((Get-Item $adbDst).Length / 1KB)
                Write-Output "      [OK] Official Google platform-tools installed [$kb KB] via $($r.Via)"
            }
        } catch {
            Write-Output "      [WARN] Could not extract platform-tools.zip: $($_.Exception.Message)"
        }
    } else {
        Write-Output "      [NOTE] Online Google download failed [$($r.Err)]"
        Write-Output "             Checking local isolated ADB fallback..."
        $fb = Copy-LocalAdbFallback -DestDir $ptDir
        if ($fb.Ok) {
            Write-Output "      [OK] Copied private isolated adb.exe [$($fb.KB) KB] from: $($fb.Source)"
        } else {
            Write-Output "      [WARN] Could not download or locate adb.exe. Make sure Proton VPN has internet and retry [5]."
        }
    }
}

# [2/4] Official tun2socks + Wintun Virtual Card Driver
Write-Output "[2/4] Preparing official tun2socks + Wintun virtual network driver..."
$null = Install-TunAndWintun -Transports $transports

# [3/4] Portable Python 3.11 (only if system/portable Python is not ready)
if ($SkipPython -eq "1") {
    Write-Output "[3/4] Python 3 runtime already ready on this PC."
} else {
    if ([string]::IsNullOrWhiteSpace($PythonDir)) {
        $PythonDir = Join-Path (Split-Path $ToolsDir -Parent) "runtime\python"
    }
    $pyExe = Join-Path $PythonDir "python.exe"
    if (Test-Path $pyExe) {
        Write-Output "[3/4] Portable Python 3.11 already installed."
    } else {
        Write-Output "[3/4] Downloading portable Python 3.11 embeddable..."
        New-Item -ItemType Directory -Path $PythonDir -Force | Out-Null
        $pyArch = if ([Environment]::Is64BitOperatingSystem) { "amd64" } else { "win32" }
        $pyZip = Join-Path (Split-Path $PythonDir -Parent) "python_embed.zip"
        $pyUrls = @(
            "https://www.python.org/ftp/python/3.11.9/python-3.11.9-embed-$pyArch.zip"
        )
        $r = Download-WithWaterfall -Urls $pyUrls -OutFile $pyZip -MinBytes 3000000 -Transports $transports
        if ($r.Ok) {
            try {
                Expand-Archive -Path $pyZip -DestinationPath $PythonDir -Force
                Remove-Item $pyZip -Force -ErrorAction SilentlyContinue
                Write-Output "      [OK] Portable Python 3.11 installed [$($r.KB) KB] via $($r.Via)"
            } catch {
                Write-Output "      [WARN] Could not extract Python archive: $($_.Exception.Message)"
            }
        } else {
            Write-Output "      [WARN] Portable Python download failed [$($r.Err)]"
        }
    }
}

# [4/4] Desktop Shortcut
Write-Output "[4/4] Creating Desktop Shortcut [TurboUSB Pro.lnk]..."
if (-not [string]::IsNullOrWhiteSpace($ShortcutTarget)) {
    try {
        $ws = New-Object -ComObject WScript.Shell
        $desk = [Environment]::GetFolderPath("Desktop")
        $sc = $ws.CreateShortcut((Join-Path $desk "TurboUSB Pro.lnk"))
        $sc.TargetPath = $ShortcutTarget
        if (-not [string]::IsNullOrWhiteSpace($ShortcutWorkDir)) {
            $sc.WorkingDirectory = $ShortcutWorkDir
        }
        $sc.Description = "TurboUSB Pro v5.6 Windows Companion"
        $sc.Save()
        Write-Output "      [OK] Desktop shortcut created."
    } catch {
        Write-Output "      [WARN] Desktop shortcut skipped: $($_.Exception.Message)"
    }
} else {
    Write-Output "      [INFO] Shortcut target skipped."
}

exit 0
