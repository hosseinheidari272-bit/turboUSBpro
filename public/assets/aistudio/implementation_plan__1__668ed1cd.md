# TurboUSB Pro v5.7.0 — High-Speed Multi-Lane Virtual Card & Instant Proton VPN Plan

Eliminates the `0.01 MB/s` speed bottleneck, Google/YouTube white-screen stalling, and Proton VPN connection timeouts across both Mode 1 (Fair-Share) and Mode 2 (Double-VPN) Virtual Network Card flows—while strictly preserving the working Wintun adapter mount, zero-interference USB isolation, and auto-wake pipeline.

## User Review & Critical Decisions

> [!IMPORTANT]
> **Confirmed Decisions from Your Answers**:
> 1. **Confirmed Decision 1 — Priority DNS & Multi-Lane UDP Speed**: Add a dedicated express DNS (`:53`) UDP-Mux channel plus 4 parallel bulk-UDP Mux lanes (partitioned by session hash) so Chrome QUIC / streaming bursts never block DNS lookups or Proton VPN WireGuard/Stealth handshakes.
> 2. **Confirmed Decision 2 — Stronger Fair-Share Baseline + Instant Upshift**: Upgrade Fair-Share's starting buffer and chunk floor (from `32 KB` / `256 KB` up to `64 KB` / `512 KB` at baseline, scaling up to `256 KB` / `1 MB`) and lower upshift thresholds so laptop browsing, YouTube, and Proton VPN hit full throughput immediately without starving the phone.
> 3. **Preserved Reliability**: Wintun `0.14+` mounting (`tun://TurboUSB` ↔ `wintun`), 35s Firewall wait, scoped Defender exclusion, Samsung USB auto-wake, `PdaNet+` isolation, and instant Step 9 readiness remain completely unchanged.

## 1. Overview & Core Concept

- **What It Does**: Removes the four bottlenecks inside the Virtual Network Card data path (`Wintun -> tun2socks -> Native Windows Bridge -> Android Proxy Engine`):
  1. Enables `tun2socks` TCP window auto-tuning with 2 MB netstack send/receive buffers and sets a Double-VPN-safe `MTU 1280` across `tun2socks` and the Windows Wintun interface to stop QUIC/WireGuard UDP packet fragmentation.
  2. Replaces blocking per-socket threads in the Windows native SOCKS5 bridge with non-blocking asynchronous socket I/O completion (`Socket.BeginReceive` / `BeginSend`) plus a 512-worker minimum ThreadPool floor so 50+ simultaneous browser/YouTube/Proton streams never stall.
  3. Splits the single UDP-Mux pipe into a dedicated Priority DNS (`:53`) channel + 4 parallel bulk-UDP channels, paired with pooled buffers and smart flushing on the Android UDP relay.
  4. Tunes Android's Fair-Share baseline gear, copy chunk sizes, and adaptive upshift curve so laptop load jumps straight to `BOOST` / `HYPER_SURGE` without initial sluggishness.
- **Target Audience / Persona**: Windows 10/11 + non-root Android users running Mode 1 (Fair-Share Virtual Card) or Mode 2 (Double-VPN with Phone VPN + Proton VPN / AegisNet).
- **Key Value**: Brings full phone-grade speed (fast Google search, instant YouTube playback, reliable Proton VPN connection) to the full-system Windows Virtual Network Card.

## 2. User Experience & Visual Design

- **Android Dashboard & Live Telemetry**:
  - Preserves the existing Material 3 Persian/English UI, permission gateway, VPN scenario selector, and live speed graph—only refining the live gear telemetry and buffer defaults so `0.01 MB/s` stalls disappear and real-time throughput rises immediately when pages or videos load on the laptop.
- **Windows Console Experience**:
  - Retains the exact clean v5.6.0 Step 1–9 flow, zero-error Step 8 Wintun mounting, and instant Step 9 readiness, updating the displayed build banner and MTU/status readouts (`MTU=1280`, Multi-Lane DNS+UDP + IOCP Async Bridge) to reflect the tuned virtual adapter configuration.

## 3. Key Product Decisions & Trade-Offs

- **Decision 1 — Async Non-Blocking Windows Bridge vs. Per-Socket Blocking Threads**
  - *Chosen Approach*: Refactor TCP stream piping in the Windows native bridge to event-driven async socket callbacks (`BeginReceive`/`BeginSend`) using pure C# 5.0 named state classes (zero inline delegates for universal `csc.exe` compatibility) and raise `ThreadPool` minimum workers to `512`.
  - *Why*: Previously, each TCP connection blocked 3 ThreadPool threads (`WaitOne` + 2 synchronous pipe workers). Modern Chrome/YouTube pages open 40–100+ sockets at once, exhausting the 128-thread floor and starving all new requests down to `0.01 MB/s`. Async callbacks hold **zero** threads per active socket.
  - *Alternatives Considered*: Only increasing `ThreadPool.SetMinThreads` without async piping, which consumes excessive memory and still hits hill-climbing delays under heavy tab/video concurrency.

- **Decision 2 — Priority DNS Lane + 4 Parallel UDP-Mux Lanes vs. Single UDP Pipe**
  - *Chosen Approach*: Open 1 dedicated high-priority TCP mux tunnel on port `18089` exclusively for DNS (`port 53`) packets and 4 parallel mux tunnels for non-DNS UDP sessions (WireGuard, QUIC, video streams), while keeping the existing wire framing untouched and upgrading Android's UDP relay to use reusable buffers with smart burst flushing.
  - *Why*: Previously, every UDP session shared a single serialized TCP pipe with one lock; YouTube QUIC bursts delayed DNS queries and Proton VPN handshakes by minutes. The Android server already accepts multiple concurrent mux connections on `:18089`, so parallelizing client lanes removes head-of-line blocking with zero protocol incompatibility.
  - *Alternatives Considered*: Keeping a single UDP-Mux connection and only adding packet prioritization queues, which still hits TCP single-stream head-of-line blocking over USB ADB.

- **Decision 3 — `MTU 1280` + Netstack 2 MB TCP Auto-Tuning for Double-VPN**
  - *Chosen Approach*: Launch `tun2socks` with `--tcp-auto-tuning --tcp-rcvbuf 2m --tcp-sndbuf 2m --mtu 1280` and set the Windows Wintun interface MTU to `1280`.
  - *Why*: Double-VPN adds outer Phone VPN headers + inner Proton VPN WireGuard/Stealth headers; a `1500` MTU triggers silent UDP/QUIC packet fragmentation and drops, whereas `1280` fits cleanly inside both IPv4/IPv6 tunnels without fragmentation, and 2 MB TCP auto-tuning prevents BDP window collapse across ADB + Phone VPN RTT.
  - *Alternatives Considered*: `MTU 1500` without netstack buffer flags, which works for simple single HTTP proxy requests but collapses over virtual TUN + Double VPN.

- **Decision 4 — Stronger Fair-Share Floor & Instant Upshift Curve**
  - *Chosen Approach*: Raise `ECO` baseline from `32 KB` chunk / `256 KB` buffer to `64 KB` chunk / `512 KB` buffer (and scale `CRUISE -> BOOST -> HYPER_SURGE` up to `256 KB` chunk / `1 MB` buffer with lower `CRUISE` and `BOOST` thresholds and immediate stream-pressure upshift).
  - *Why*: Matches the confirmed Fair-Share choice—avoiding cold-start throttling when the laptop opens Google/YouTube while preserving fair balance and battery sanity when completely idle.
  - *Alternatives Considered*: Leaving `FAIR_SHARE` locked at `ECO` 32 KB chunks until `100 KB/s` sustained throughput, which prolonged cold starts on sluggish connections.

## 4. Technical Architecture & Data Strategy

```
┌────────────────────────────────────────────────────────────────────────────┐
│             Windows Laptop (Browsers, YouTube, Proton VPN)                 │
└───────────────────────────────────────┬────────────────────────────────────┘
                                        ▼
┌────────────────────────────────────────────────────────────────────────────┐
│       Wintun Adapter [TurboUSB, MTU 1280, Metric 5, DNS 1.1.1.1/8.8.8.8]   │
│     tun2socks (--tcp-auto-tuning --tcp-rcvbuf 2m --tcp-sndbuf 2m --mtu1280)│
└───────────────────────────────────────┬────────────────────────────────────┘
                                        ▼  127.0.0.1:BRIDGE_PORT
┌────────────────────────────────────────────────────────────────────────────┐
│            Native C# 5.0 IOCP Async SOCKS5 Bridge (Zero Thread Wait)       │
│  ┌─────────────────────────────┐   ┌────────────────────────────────────┐  │
│  │  TCP: Async BeginReceive /  │   │ UDP: [Express DNS :53 Lane]        │  │
│  │  BeginSend (0 blocked thds) │   │    + [4 Parallel Bulk-UDP Lanes]   │  │
│  └──────────────┬──────────────┘   └─────────────────┬──────────────────┘  │
└─────────────────┼────────────────────────────────────┼─────────────────────┘
                  ▼ ADB :18088                         ▼ ADB :18089 (5 Lanes)
┌────────────────────────────────────────────────────────────────────────────┐
│                Android TurboUSB Pro Engine v5.7.0                          │
│  • Fair-Share Stronger Base (64KB/512KB) + Instant Upshift -> HYPER_SURGE │
│  • Pooled-Buffer Smart-Flush UDP Relay -> Upstream Phone Net / Phone VPN   │
└────────────────────────────────────────────────────────────────────────────┘
```

- **State & Version Alignment**: Advance the coordinated build identity to **v5.7.0** (`versionCode = 16`, `versionName = "5.7.0"`) across the Android app, companion Windows bundle scripts, and single signed installer APK, ensuring unit tests (`AdaptiveSpeedGovernor`, proxy telemetry, and version checks) match the tuned gear parameters and async multi-lane pipeline.
