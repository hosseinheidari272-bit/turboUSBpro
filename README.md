# TurboUSB Pro v5.7.0

Android + Windows high-speed USB network companion (`app/`, `WINDOWS_LOCAL/`, `APK_READY_TO_INSTALL/`), plus a lightweight React workspace preview page (`src/`).

## v5.7.0 Highlights

- **Non-Blocking IOCP Async Windows Bridge (`turbo_socks_bridge.cs`)**: Pure C# 5.0 `Socket.BeginReceive` / `BeginSend` half-pipe relay (zero blocked threads per TCP connection) with `ThreadPool.SetMinThreads(512, 512)`.
- **Express DNS (`:53`) + 4 Parallel Bulk-UDP Mux Lanes**: Eliminates UDP head-of-line blocking so Chrome QUIC / YouTube traffic never delays DNS queries or Proton VPN WireGuard/Stealth handshakes.
- **Wintun `MTU 1280` & `tun2socks` 2 MB Netstack Tuning (`TurboUSB_Windows.bat`)**: Prevents Double-VPN fragmentation while preserving Wintun `0.14+` mounting, 35s firewall wait, scoped Defender/Firewall rules, `PdaNet+` zero-interference isolation, and instant Step 9 readiness.
- **Android Fair-Share Baseline & Pooled UDP Relay (`app/`)**: `versionCode = 16`, `versionName = "5.7.0"`, stronger `ECO` baseline (`64 KB` chunk / `512 KB` buffer) scaling to `HYPER_SURGE` (`256 KB` / `1 MB`), faster upshift curve, and reduced-allocation `UdpOverTcpRelay`.
