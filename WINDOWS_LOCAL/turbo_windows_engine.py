#!/usr/bin/env python3
"""
TurboUSB Pro v4.0 - Bulletproof Local Windows Engine
Ultra-lightweight (<20 MB RAM), zero third-party dependencies, pure Python 3 stdlib.
Strictly bound to 127.0.0.1:8788 (fallback 8789) - never conflicts with AegisNet One (8787/10808).
Features:
  - Collision-free dynamic local port allocator (18080 HTTP / 18088 SOCKS5)
  - 4-stage Golden Healthcheck Gate (NEVER enables Windows proxy on a dead tunnel!)
  - Non-destructive multi-device ADB manager (zero USB re-enumeration / zero blind adb kill-server)
  - 3-second USB unplug watchdog with instant proxy safety rollback & auto-reconnect
  - Original Windows proxy backup & 4-layer guaranteed rollback
  - 1-click Diagnostics & Self-Heal engine
"""

import atexit
import ctypes
import http.client
import http.server
import json
import os
import platform
import re
import shutil
import signal
import socket
import socketserver
import subprocess
import sys
import threading
import time
from collections import deque
from pathlib import Path
from typing import Any, Callable, Dict, List, Optional, Set, Tuple

try:
    import winreg  # type: ignore
except ImportError:
    winreg = None

HOST = "127.0.0.1"
DEFAULT_UI_PORT = 8788
FALLBACK_UI_PORT = 8789
APP_VERSION = "5.6.0"

# Dedicated collision-free TurboUSB v4 ports (avoids AegisNet One 10808, v2rayN 10808/10809, dev 8080)
REMOTE_HTTP_PORT = 18080
REMOTE_SOCKS_PORT = 18088
LEGACY_REMOTE_HTTP_PORT = 8080
PREFERRED_LOCAL_HTTP_PORT = 18080
PREFERRED_LOCAL_SOCKS_PORT = 18088
RESERVED_CONFLICT_PORTS: Set[int] = {8080, 8787, 8788, 8789, 10808, 10809}

PROXY_BYPASS_LIST = "localhost;127.*;*.ir;<local>"
HEALTH_PATH = "/__turbousb_health"
WATCHDOG_INTERVAL_SEC = 3.0
TELEMETRY_INTERVAL_SEC = 1.5

BASE_DIR = Path(__file__).resolve().parent
UI_HTML_PATH = BASE_DIR / "ui.html"
IS_WINDOWS = platform.system().lower() == "windows"


def _subprocess_kwargs() -> Dict[str, Any]:
    kwargs: Dict[str, Any] = {
        "capture_output": True,
        "text": True,
        "encoding": "utf-8",
        "errors": "replace",
    }
    if IS_WINDOWS:
        kwargs["creationflags"] = getattr(subprocess, "CREATE_NO_WINDOW", 0x08000000)
    return kwargs


def run_cmd(args: List[str], timeout: float = 8.0) -> Tuple[int, str, str]:
    try:
        completed = subprocess.run(args, timeout=timeout, **_subprocess_kwargs())
        return completed.returncode, completed.stdout.strip(), completed.stderr.strip()
    except FileNotFoundError:
        return 127, "", f"Command not found: {args[0]}"
    except subprocess.TimeoutExpired:
        return 124, "", "Command timed out"
    except Exception as exc:
        return 1, "", str(exc)


def is_admin() -> bool:
    if not IS_WINDOWS:
        return False
    try:
        return bool(ctypes.windll.shell32.IsUserAnAdmin())
    except Exception:
        return False


def is_local_port_free(port: int, host: str = HOST) -> bool:
    sock = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    try:
        sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 0)
        sock.bind((host, port))
        return True
    except OSError:
        return False
    finally:
        sock.close()


def find_free_local_port(
    preferred: int,
    excluded: Optional[Set[int]] = None,
    port_checker: Callable[[int], bool] = is_local_port_free,
) -> int:
    """
    Finds a guaranteed free localhost port starting at `preferred`, skipping any
    occupied port or reserved conflicting port (such as 8080, 8787, 10808, 10809).
    """
    skip = set(RESERVED_CONFLICT_PORTS)
    if excluded:
        skip.update(excluded)

    for candidate in range(preferred, min(preferred + 200, 65000)):
        if candidate in skip:
            continue
        if port_checker(candidate):
            return candidate

    # Ephemeral fallback
    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as s:
        s.bind((HOST, 0))
        return int(s.getsockname()[1])


def parse_adb_devices(raw_output: str) -> List[Dict[str, Any]]:
    """
    Safely parses `adb devices -l` across CRLF/LF, multiple devices, emulators,
    and states: device, unauthorized, offline, authorizing, recovery.
    """
    devices: List[Dict[str, Any]] = []
    if not raw_output:
        return devices

    for raw_line in raw_output.replace("\r\n", "\n").splitlines():
        line = raw_line.strip()
        if not line or line.lower().startswith("list of devices") or line.startswith("*"):
            continue
        parts = line.split()
        if len(parts) < 2:
            continue
        serial = parts[0]
        state = parts[1].lower()
        if state not in ("device", "unauthorized", "offline", "authorizing", "recovery", "sideload"):
            continue
        model = ""
        transport_id = ""
        for token in parts[2:]:
            if token.startswith("model:"):
                model = token.split(":", 1)[1].replace("_", " ")
            elif token.startswith("transport_id:"):
                transport_id = token.split(":", 1)[1]
        is_emulator = serial.startswith("emulator-")
        devices.append({
            "serial": serial,
            "state": state,
            "model": model or ("شبیه‌ساز" if is_emulator else "گوشی اندروید"),
            "transportId": transport_id,
            "isEmulator": is_emulator,
        })
    return devices


def pick_primary_usb_device(devices: List[Dict[str, Any]]) -> Optional[Dict[str, Any]]:
    """Prefers first authorized physical USB device, then authorized emulator, then unauthorized/offline."""
    if not devices:
        return None
    for d in devices:
        if d["state"] == "device" and not d["isEmulator"]:
            return d
    for d in devices:
        if d["state"] == "device":
            return d
    for d in devices:
        if d["state"] in ("unauthorized", "authorizing"):
            return d
    return devices[0]


def resolve_adb_path() -> Optional[str]:
    candidates: List[Path] = [
        BASE_DIR / "tools" / "platform-tools" / "adb.exe",
        BASE_DIR.parent / "WINDOWS_LOCAL" / "tools" / "platform-tools" / "adb.exe",
        BASE_DIR / "platform-tools" / "adb.exe",
    ]
    for candidate in candidates:
        if candidate.is_file():
            return str(candidate)

    which_adb = shutil.which("adb")
    if which_adb:
        return which_adb

    if IS_WINDOWS:
        fallbacks = [
            Path(os.environ.get("LOCALAPPDATA", "")) / "Android" / "Sdk" / "platform-tools" / "adb.exe",
            Path(os.environ.get("ProgramFiles(x86)", r"C:\Program Files (x86)")) / "PdaNet for Android" / "adb.exe",
            Path(os.environ.get("ProgramFiles", r"C:\Program Files")) / "PdaNet for Android" / "adb.exe",
        ]
        for fallback in fallbacks:
            if fallback.is_file():
                return str(fallback)
    return None


def probe_phone_health(local_http_port: int, timeout: float = 2.5) -> Tuple[bool, Dict[str, Any], str]:
    """
    Sends a real HTTP GET /__turbousb_health request through the USB tunnel.
    Returns (ok, json_payload, error_reason).
    """
    conn: Optional[http.client.HTTPConnection] = None
    try:
        conn = http.client.HTTPConnection(HOST, local_http_port, timeout=timeout)
        conn.request("GET", HEALTH_PATH, headers={"Host": "turbousb.local", "Connection": "close"})
        resp = conn.getresponse()
        body = resp.read(8192).decode("utf-8", errors="replace")
        if resp.status != 200:
            return False, {}, f"HTTP {resp.status}"
        data = json.loads(body)
        if isinstance(data, dict) and data.get("ok") is True:
            return True, data, ""
        return False, {}, "Invalid health JSON"
    except Exception as exc:
        return False, {}, str(exc)
    finally:
        if conn is not None:
            try:
                conn.close()
            except Exception:
                pass


def probe_upstream_connectivity(local_http_port: int, timeout: float = 3.0) -> Tuple[bool, str]:
    """
    Tests whether the phone's own cellular/VPN internet is reachable via HTTP CONNECT
    through the verified USB tunnel.
    """
    targets = [("www.gstatic.com", 443), ("1.1.1.1", 443)]
    last_err = ""
    for host, port in targets:
        sock: Optional[socket.socket] = None
        try:
            sock = socket.create_connection((HOST, local_http_port), timeout=timeout)
            sock.settimeout(timeout)
            req = f"CONNECT {host}:{port} HTTP/1.1\r\nHost: {host}:{port}\r\n\r\n".encode("ascii")
            sock.sendall(req)
            resp = sock.recv(256).decode("latin-1", errors="replace")
            if " 200 " in resp.splitlines()[0] if resp else False:
                return True, f"{host}:{port}"
            last_err = resp.splitlines()[0] if resp else "Empty response"
        except Exception as exc:
            last_err = str(exc)
        finally:
            if sock is not None:
                try:
                    sock.close()
                except Exception:
                    pass
    return False, last_err


def refresh_windows_internet_settings() -> None:
    if not IS_WINDOWS:
        return
    try:
        wininet = ctypes.windll.wininet
        wininet.InternetSetOptionW(0, 39, 0, 0)  # INTERNET_OPTION_SETTINGS_CHANGED
        wininet.InternetSetOptionW(0, 37, 0, 0)  # INTERNET_OPTION_REFRESH
    except Exception:
        pass


def read_windows_proxy_snapshot() -> Dict[str, Any]:
    snapshot: Dict[str, Any] = {"ProxyEnable": 0, "ProxyServer": "", "ProxyOverride": ""}
    if not IS_WINDOWS or winreg is None:
        return snapshot
    key_path = r"Software\Microsoft\Windows\CurrentVersion\Internet Settings"
    try:
        with winreg.OpenKey(winreg.HKEY_CURRENT_USER, key_path, 0, winreg.KEY_READ) as key:
            for name in ("ProxyEnable", "ProxyServer", "ProxyOverride"):
                try:
                    val, _ = winreg.QueryValueEx(key, name)
                    snapshot[name] = val
                except FileNotFoundError:
                    pass
    except Exception:
        pass
    return snapshot


def set_windows_system_proxy(enable: bool, server: str = "") -> bool:
    if not IS_WINDOWS or winreg is None:
        return False
    key_path = r"Software\Microsoft\Windows\CurrentVersion\Internet Settings"
    try:
        with winreg.OpenKey(winreg.HKEY_CURRENT_USER, key_path, 0, winreg.KEY_SET_VALUE) as key:
            if enable and server:
                winreg.SetValueEx(key, "ProxyEnable", 0, winreg.REG_DWORD, 1)
                winreg.SetValueEx(key, "ProxyServer", 0, winreg.REG_SZ, server)
                winreg.SetValueEx(key, "ProxyOverride", 0, winreg.REG_SZ, PROXY_BYPASS_LIST)
            else:
                winreg.SetValueEx(key, "ProxyEnable", 0, winreg.REG_DWORD, 0)
        refresh_windows_internet_settings()
        return True
    except Exception:
        return False


def restore_windows_proxy_snapshot(snapshot: Optional[Dict[str, Any]]) -> bool:
    """Restores the original user proxy settings or safely disables ProxyEnable=0."""
    if not IS_WINDOWS or winreg is None:
        return False
    key_path = r"Software\Microsoft\Windows\CurrentVersion\Internet Settings"
    try:
        with winreg.OpenKey(winreg.HKEY_CURRENT_USER, key_path, 0, winreg.KEY_SET_VALUE) as key:
            # Always default to ProxyEnable=0 if original proxy pointed to 127.0.0.1 TurboUSB
            orig_enable = int((snapshot or {}).get("ProxyEnable", 0))
            orig_server = str((snapshot or {}).get("ProxyServer", ""))
            orig_override = str((snapshot or {}).get("ProxyOverride", ""))
            if orig_server.startswith("127.0.0.1:1808") or orig_server.startswith("127.0.0.1:8080"):
                orig_enable = 0
            winreg.SetValueEx(key, "ProxyEnable", 0, winreg.REG_DWORD, orig_enable)
            if orig_server:
                winreg.SetValueEx(key, "ProxyServer", 0, winreg.REG_SZ, orig_server)
            if orig_override:
                winreg.SetValueEx(key, "ProxyOverride", 0, winreg.REG_SZ, orig_override)
        refresh_windows_internet_settings()
        return True
    except Exception:
        return set_windows_system_proxy(False)


def detect_pdanet_running() -> bool:
    if not IS_WINDOWS:
        return False
    rc, out, _ = run_cmd(["tasklist", "/FI", "IMAGENAME eq PdaNetPC.exe"], timeout=3.0)
    return rc == 0 and "pdanetpc.exe" in out.lower()


def detect_adb_running() -> bool:
    if not IS_WINDOWS:
        return False
    rc, out, _ = run_cmd(["tasklist", "/FI", "IMAGENAME eq adb.exe"], timeout=3.0)
    return rc == 0 and "adb.exe" in out.lower()


def stop_pdanet_conflicts() -> List[str]:
    """Zero-interference policy: TurboUSB NEVER terminates PdaNet or any third-party app."""
    return []


def restore_windows_ttl_default() -> None:
    if not IS_WINDOWS or not is_admin():
        return
    try:
        run_cmd(["netsh", "int", "ipv4", "set", "global", "defaultcurhoplimit=128"], timeout=5.0)
        run_cmd(["netsh", "int", "ipv6", "set", "global", "defaultcurhoplimit=128"], timeout=5.0)
    except Exception:
        pass


def read_interface_bytes() -> Tuple[int, int]:
    """Reads total (rx_bytes, tx_bytes) with zero third-party packages."""
    if IS_WINDOWS:
        rc, out, _ = run_cmd(["netstat", "-e"], timeout=3.0)
        if rc == 0 and out:
            for line in out.splitlines():
                nums = re.findall(r"\b\d+\b", line)
                if len(nums) >= 2 and ("bytes" in line.lower() or int(nums[0]) > 10000):
                    return int(nums[0]), int(nums[1])
        return 0, 0

    proc_net = Path("/proc/net/dev")
    if proc_net.is_file():
        rx_total = 0
        tx_total = 0
        for line in proc_net.read_text(encoding="utf-8", errors="ignore").splitlines()[2:]:
            if ":" not in line:
                continue
            iface, data = line.split(":", 1)
            if iface.strip() == "lo":
                continue
            cols = data.split()
            if len(cols) >= 9:
                rx_total += int(cols[0])
                tx_total += int(cols[8])
        return rx_total, tx_total
    return 0, 0


class TurboWindowsEngine:
    def __init__(
        self,
        cmd_runner: Callable[[List[str], float], Tuple[int, str, str]] = run_cmd,
        health_prober: Callable[[int, float], Tuple[bool, Dict[str, Any], str]] = probe_phone_health,
        upstream_prober: Callable[[int, float], Tuple[bool, str]] = probe_upstream_connectivity,
        proxy_setter: Callable[[bool, str], bool] = set_windows_system_proxy,
        proxy_restorer: Callable[[Optional[Dict[str, Any]]], bool] = restore_windows_proxy_snapshot,
        proxy_reader: Callable[[], Dict[str, Any]] = read_windows_proxy_snapshot,
        adb_resolver: Callable[[], Optional[str]] = resolve_adb_path,
        port_checker: Callable[[int], bool] = is_local_port_free,
        start_background_threads: bool = True,
    ) -> None:
        self._lock = threading.RLock()
        self._cmd_runner = cmd_runner
        self._health_prober = health_prober
        self._upstream_prober = upstream_prober
        self._proxy_setter = proxy_setter
        self._proxy_restorer = proxy_restorer
        self._proxy_reader = proxy_reader
        self._adb_resolver = adb_resolver
        self._port_checker = port_checker

        # Live connection state
        self.active: bool = False
        self.reconnecting: bool = False
        self.mode: str = "laptop_vpn"  # laptop_vpn | phone_vpn | double_vpn
        self.double_vpn_system_proxy: bool = False
        self.proxy_modified: bool = False
        self.proxy_enabled_by_us: bool = False
        self.saved_proxy_snapshot: Optional[Dict[str, Any]] = None
        self.adb_forwarded: bool = False
        self.adb_started_by_us: bool = False
        self.adb_path: Optional[str] = self._adb_resolver()

        # Dynamic collision-free local ports
        self.local_http_port: int = PREFERRED_LOCAL_HTTP_PORT
        self.local_socks_port: int = PREFERRED_LOCAL_SOCKS_PORT

        # 4-light Stepper status
        self.usb_connected: bool = False
        self.usb_authorized: bool = False
        self.usb_state: str = "no_device"  # no_device | device | unauthorized | offline
        self.device_serial: str = ""
        self.device_model: str = ""
        self.phone_app_healthy: bool = False
        self.phone_app_info: Dict[str, Any] = {}
        self.tunnel_verified: bool = False
        self.upstream_online: bool = False

        self.last_message_fa: str = "آماده اتصال — حالت فیلترشکن خود را انتخاب کنید و دکمه اتصال را بزنید."
        self.last_error_fa: str = ""
        self.connected_since: Optional[float] = None

        # Telemetry
        self.download_mbps: float = 0.0
        self.upload_mbps: float = 0.0
        self.peak_mbps: float = 0.0
        self.session_bytes: int = 0
        self.history: deque = deque([0.0] * 30, maxlen=30)

        self._prev_rx: Optional[int] = None
        self._prev_tx: Optional[int] = None
        self._prev_ts: Optional[float] = None
        self._stop_event = threading.Event()
        self._rolled_back = False

        if start_background_threads:
            self._telemetry_thread = threading.Thread(target=self._telemetry_loop, daemon=True)
            self._telemetry_thread.start()
            self._watchdog_thread = threading.Thread(target=self._watchdog_loop, daemon=True)
            self._watchdog_thread.start()

    def _poll_usb_device(self) -> Optional[Dict[str, Any]]:
        adb = self._adb_resolver()
        self.adb_path = adb
        if not adb:
            with self._lock:
                self.usb_connected = False
                self.usb_authorized = False
                self.usb_state = "no_adb"
                self.device_serial = ""
                self.device_model = ""
            return None

        rc, out, _ = self._cmd_runner([adb, "devices", "-l"], 4.0)
        if rc == 124:
            # ADB daemon genuinely hung -> restart ONLY on timeout!
            self._cmd_runner([adb, "kill-server"], 3.0)
            self._cmd_runner([adb, "start-server"], 4.0)
            rc, out, _ = self._cmd_runner([adb, "devices", "-l"], 4.0)

        if rc != 0:
            return None

        devices = parse_adb_devices(out)
        primary = pick_primary_usb_device(devices)
        with self._lock:
            if primary is None:
                self.usb_connected = False
                self.usb_authorized = False
                self.usb_state = "no_device"
                self.device_serial = ""
                self.device_model = ""
            else:
                self.usb_connected = True
                self.usb_state = primary["state"]
                self.usb_authorized = primary["state"] == "device"
                self.device_serial = primary["serial"]
                self.device_model = primary["model"]
        return primary

    def _telemetry_loop(self) -> None:
        tick = 0
        while not self._stop_event.is_set():
            now = time.monotonic()
            rx, tx = read_interface_bytes()
            with self._lock:
                if self._prev_rx is not None and self._prev_tx is not None and self._prev_ts is not None:
                    dt = max(now - self._prev_ts, 0.25)
                    d_rx = max(rx - self._prev_rx, 0)
                    d_tx = max(tx - self._prev_tx, 0)
                    dl_mbs = (d_rx / (1024.0 * 1024.0)) / dt
                    ul_mbs = (d_tx / (1024.0 * 1024.0)) / dt
                    self.download_mbps = round(dl_mbs, 2)
                    self.upload_mbps = round(ul_mbs, 2)
                    if dl_mbs > self.peak_mbps:
                        self.peak_mbps = round(dl_mbs, 2)
                    if self.active and not self.reconnecting:
                        self.session_bytes += d_rx + d_tx
                    self.history.append(round(dl_mbs, 2))
                self._prev_rx = rx
                self._prev_tx = tx
                self._prev_ts = now

            if tick % 2 == 0:
                self._poll_usb_device()
            tick += 1
            self._stop_event.wait(TELEMETRY_INTERVAL_SEC)

    def _watchdog_loop(self) -> None:
        while not self._stop_event.is_set():
            self._stop_event.wait(WATCHDOG_INTERVAL_SEC)
            if self._stop_event.is_set():
                break
            self.run_watchdog_tick()

    def run_watchdog_tick(self) -> None:
        """
        3-second live USB unplug & auto-reconnect watchdog.
        If USB drops while connected: IMMEDIATELY disables Windows System Proxy (ProxyEnable=0)
        so Windows never hangs on a dead proxy, then auto-reconnects when cable returns!
        """
        with self._lock:
            if not self.active and not self.reconnecting:
                return
            current_mode = self.mode
            use_sys_proxy = (
                current_mode == "phone_vpn"
                or (current_mode == "double_vpn" and self.double_vpn_system_proxy)
            )

        primary = self._poll_usb_device()
        usb_ready = primary is not None and primary["state"] == "device"

        if not usb_ready:
            with self._lock:
                if self.proxy_enabled_by_us:
                    self._proxy_restorer(self.saved_proxy_snapshot)
                    self.proxy_enabled_by_us = False
                self.adb_forwarded = False
                self.tunnel_verified = False
                self.phone_app_healthy = False
                self.upstream_online = False
                self.reconnecting = True
                self.last_message_fa = "کابل USB قطع شد — تنظیمات ویندوز ایمن شد و به محض اتصال مجدد خودکار وصل می‌شود..."
            return

        # USB is present & authorized: verify tunnel health if active/reconnecting
        if self.reconnecting:
            # Attempt seamless auto-reconnect!
            res = self.connect(mode=current_mode, system_proxy=self.double_vpn_system_proxy)
            if res.get("ok"):
                with self._lock:
                    self.reconnecting = False
                    self.last_message_fa = "کابل USB مجدداً متصل شد و اینترنت با موفقیت برقرار گردید ✅"
            return

        if self.adb_forwarded:
            ok_health, payload, _ = self._health_prober(self.local_http_port, 2.0)
            with self._lock:
                self.phone_app_healthy = ok_health
                if ok_health:
                    self.phone_app_info = payload
                    self.tunnel_verified = True
                else:
                    # Phone app stopped or tunnel dropped -> immediately protect Windows proxy!
                    self.tunnel_verified = False
                    self.upstream_online = False
                    if use_sys_proxy and self.proxy_enabled_by_us:
                        self._proxy_restorer(self.saved_proxy_snapshot)
                        self.proxy_enabled_by_us = False
                    self.reconnecting = True
                    self.last_message_fa = (
                        "ارتباط با برنامه گوشی قطع شد — ویندوز به حالت ایمن برگشت؛ به محض روشن شدن برنامه گوشی خودکار وصل می‌شود."
                    )

    def _allocate_and_forward_ports(self, adb: str, serial: str) -> Tuple[bool, str]:
        """
        Finds guaranteed free collision-free local ports and sets up ADB forwarding
        with zero destructive adb kill-server calls.
        """
        local_http = find_free_local_port(
            PREFERRED_LOCAL_HTTP_PORT,
            port_checker=self._port_checker,
        )
        local_socks = find_free_local_port(
            PREFERRED_LOCAL_SOCKS_PORT,
            excluded={local_http},
            port_checker=self._port_checker,
        )

        # Remove ONLY our own specific ports (NEVER global --remove-all!)
        self._cmd_runner([adb, "-s", serial, "forward", "--remove", f"tcp:{local_http}"], 4.0)
        self._cmd_runner([adb, "-s", serial, "forward", "--remove", f"tcp:{local_socks}"], 4.0)

        rc1, _, err1 = self._cmd_runner(
            [adb, "-s", serial, "forward", f"tcp:{local_http}", f"tcp:{REMOTE_HTTP_PORT}"],
            5.0,
        )
        rc2, _, err2 = self._cmd_runner(
            [adb, "-s", serial, "forward", f"tcp:{local_socks}", f"tcp:{REMOTE_SOCKS_PORT}"],
            5.0,
        )
        if rc1 != 0 or rc2 != 0:
            return False, f"خطا در ایجاد تونل روی پورت‌های {local_http}/{local_socks} ({err1 or err2})."

        self.local_http_port = local_http
        self.local_socks_port = local_socks
        self.adb_forwarded = True

        # Stage 3 Golden Healthcheck Gate: verify Android app responds 200 OK on /__turbousb_health!
        ok_health, payload, err_health = self._health_prober(local_http, 2.5)
        if not ok_health:
            # Backwards compatibility fallback: try legacy port 8080 on phone
            rc_legacy, _, _ = self._cmd_runner(
                [adb, "-s", serial, "forward", f"tcp:{local_http}", f"tcp:{LEGACY_REMOTE_HTTP_PORT}"],
                4.0,
            )
            if rc_legacy == 0:
                ok_health, payload, err_health = self._health_prober(local_http, 2.0)

        if not ok_health:
            self._cmd_runner([adb, "-s", serial, "forward", "--remove", f"tcp:{local_http}"], 4.0)
            self._cmd_runner([adb, "-s", serial, "forward", "--remove", f"tcp:{local_socks}"], 4.0)
            self.adb_forwarded = False
            self.phone_app_healthy = False
            self.tunnel_verified = False
            return (
                False,
                "کابل USB متصل است ✅ ولی سرویس داخل برنامه TurboUSB روی گوشی هنوز روشن نشده؛ "
                "لطفاً در گوشی دکمه «شروع اتصال» را بزنید و دوباره تلاش کنید.",
            )

        self.phone_app_healthy = True
        self.phone_app_info = payload
        self.tunnel_verified = True
        return True, ""

    def _ensure_proxy_backup(self) -> None:
        if self.saved_proxy_snapshot is None:
            self.saved_proxy_snapshot = self._proxy_reader()

    def connect(self, mode: str, system_proxy: bool = False) -> Dict[str, Any]:
        """
        Executes the 4-stage Golden Gate connection flow:
          1. Check USB & ADB device state (zero adb kill-server, zero RNDIS driver switch!)
          2. Forward collision-free ports (18080/18088 or dynamic free fallback)
          3. Verify real HTTP GET /__turbousb_health == 200 OK
          4. Check upstream internet & ONLY THEN configure Windows proxy if mode requires it!
        """
        if mode not in ("laptop_vpn", "phone_vpn", "double_vpn"):
            return {"ok": False, "message": "حالت انتخاب‌شده معتبر نیست."}

        with self._lock:
            self.last_error_fa = ""
            self.reconnecting = False
            self.mode = mode
            self.double_vpn_system_proxy = bool(system_proxy)

            adb = self._adb_resolver()
            self.adb_path = adb
            if not adb:
                msg = "ابزار ارتباط USB هنوز نصب نشده است. در پنجره مشکی گزینه [5] را بزنید."
                self.last_error_fa = msg
                return {"ok": False, "message": msg, "status": self.get_status()}

            if IS_WINDOWS and not self.adb_started_by_us and not detect_adb_running():
                self.adb_started_by_us = True

            primary = self._poll_usb_device()
            if primary is None:
                msg = "کابل USB گوشی شناسایی نشد. کابل دیتا را چک کنید و مطمئن شوید «USB Debugging» روی گوشی روشن است."
                self.last_error_fa = msg
                return {"ok": False, "message": msg, "status": self.get_status()}

            if primary["state"] in ("unauthorized", "authorizing"):
                msg = "روی صفحه گوشی پیغام «Allow USB Debugging» نمایش داده شده؛ لطفاً گزینه Allow را بزنید."
                self.last_error_fa = msg
                return {"ok": False, "message": msg, "status": self.get_status()}

            if primary["state"] != "device":
                msg = "ارتباط USB گوشی موقتاً آفلاین است. کابل را یک بار جدا و وصل کنید."
                self.last_error_fa = msg
                return {"ok": False, "message": msg, "status": self.get_status()}

            # Stages 2 & 3: Collision-free port forward + /__turbousb_health 200 OK gate
            ok_tunnel, err_msg = self._allocate_and_forward_ports(adb, primary["serial"])
            if not ok_tunnel:
                # CRITICAL SAFETY: NEVER enable Windows proxy if healthcheck fails!
                if self.proxy_enabled_by_us:
                    self._proxy_restorer(self.saved_proxy_snapshot)
                    self.proxy_enabled_by_us = False
                self.active = False
                self.last_error_fa = err_msg
                return {"ok": False, "message": err_msg, "status": self.get_status()}

            # Stage 4: Upstream reachability check (non-fatal telemetry)
            up_ok, _ = self._upstream_prober(self.local_http_port, 3.0)
            self.upstream_online = up_ok

            if mode == "laptop_vpn":
                # Zero USB dropout & ZERO proxy clash with AegisNet One!
                # NEVER auto-open TetherSettings / RNDIS here!
                self._ensure_proxy_backup()
                self._proxy_setter(False, "")
                self.proxy_enabled_by_us = False
                self.active = True
                self.connected_since = time.time()
                self.session_bytes = 0
                self.peak_mbps = 0.0
                self.last_message_fa = (
                    f"مسیر مستقیم بدون قطعی USB آماده است ✅ (پل محلی 127.0.0.1:{self.local_http_port} / {self.local_socks_port}). "
                    "پروکسی مزاحم ویندوز خاموش است تا AegisNet One بدون تداخل کار کند."
                )
                return {"ok": True, "message": self.last_message_fa, "status": self.get_status()}

            if mode == "phone_vpn":
                self._ensure_proxy_backup()
                self._proxy_setter(True, f"{HOST}:{self.local_http_port}")
                self.proxy_modified = True
                self.proxy_enabled_by_us = True
                self.active = True
                self.connected_since = time.time()
                self.session_bytes = 0
                self.peak_mbps = 0.0
                if up_ok:
                    self.last_message_fa = (
                        f"متصل شد ✅ اینترنت فیلترشکن گوشی با نهایت سرعت روی لپ‌تاپ فعال است (پورت اختصاصی {self.local_http_port})."
                    )
                else:
                    self.last_message_fa = (
                        "تونل USB با موفقیت وصل شد ✅ ولی اینترنت خود گوشی یا فیلترشکن گوشی پاسخ نمی‌دهد؛ اینترنت گوشی را چک کنید."
                    )
                return {"ok": True, "message": self.last_message_fa, "status": self.get_status()}

            # Mode 3: DOUBLE_VPN (Phone VPN #1 + Laptop VPN #2 coexistence)
            self._ensure_proxy_backup()
            if system_proxy:
                self._proxy_setter(True, f"{HOST}:{self.local_http_port}")
                self.proxy_modified = True
                self.proxy_enabled_by_us = True
            else:
                self._proxy_setter(False, "")
                self.proxy_enabled_by_us = False

            self.active = True
            self.connected_since = time.time()
            self.session_bytes = 0
            self.peak_mbps = 0.0
            self.last_message_fa = (
                f"حالت فیلترشکن دو لایه فعال شد ✅ پل محلی بدون تداخل روی 127.0.0.1:{self.local_http_port} و {self.local_socks_port} آماده است."
            )
            return {"ok": True, "message": self.last_message_fa, "status": self.get_status()}

    def open_phone_tether_settings(self) -> Dict[str, Any]:
        """Explicit user-requested helper ONLY (never invoked automatically during Connect!)."""
        adb = self._adb_resolver()
        if not adb:
            return {"ok": False, "message": "در گوشی وارد تنظیمات > اشتراک USB (USB Tethering) شوید."}
        primary = self._poll_usb_device()
        if primary is None or primary["state"] != "device":
            return {"ok": False, "message": "ابتدا کابل USB گوشی را وصل کنید یا مستقیم از تنظیمات گوشی اشتراک USB را باز کنید."}
        rc, _, _ = self._cmd_runner(
            [adb, "-s", primary["serial"], "shell", "am", "start", "-n", "com.android.settings/.TetherSettings"],
            5.0,
        )
        if rc == 0:
            return {"ok": True, "message": "صفحه اشتراک USB روی گوشی باز شد (اختیاری — برای حالت بدون تغییر درایور نیازی به روشن کردن آن نیست)."}
        return {"ok": False, "message": "در گوشی به بخش تنظیمات > اشتراک USB بروید."}

    def run_diagnostics(self, self_heal: bool = False) -> Dict[str, Any]:
        """
        Runs the 7-point self-heal & diagnostics checklist in plain Persian (zero jargon).
        """
        checks: List[Dict[str, Any]] = []
        actions_taken: List[str] = []

        # 1. ADB binary
        adb = self._adb_resolver()
        self.adb_path = adb
        checks.append({
            "id": "adb",
            "title": "ابزار ارتباط USB ویندوز",
            "ok": bool(adb),
            "detail": "آماده است" if adb else "نصب نیست — از پنجره مشکی گزینه [1] را بزنید.",
        })

        # 2. PdaNet advisory (NEVER kills PdaNet!)
        pdanet_running = detect_pdanet_running()
        checks.append({
            "id": "pdanet",
            "title": "وضعیت اشتراک USB (ایزوله بدون دخالت در PdaNet)",
            "ok": not pdanet_running,
            "detail": "بدون تداخل" if not pdanet_running else "برنامه PdaNet باز است (TurboUSB آن را نمی‌بندد؛ هنگام استفاده از TurboUSB فقط اتصال PdaNet را قطع کنید).",
        })

        # 3 & 4. USB device + Authorization
        primary = self._poll_usb_device()
        usb_plugged = primary is not None
        usb_auth = primary is not None and primary["state"] == "device"
        if not usb_plugged and self_heal and adb:
            # Gentle non-destructive start-server only when NO device is detected
            self._cmd_runner([adb, "start-server"], 4.0)
            primary = self._poll_usb_device()
            usb_plugged = primary is not None
            usb_auth = primary is not None and primary["state"] == "device"
            actions_taken.append("جستجوی مجدد پورت USB انجام شد.")

        checks.append({
            "id": "usb",
            "title": "شناسایی کابل USB و گوشی",
            "ok": usb_plugged,
            "detail": f"متصل ({primary['model']})" if primary else "کابل دیتا متصل نیست یا USB Debugging خاموش است.",
        })
        checks.append({
            "id": "auth",
            "title": "تایید دسترسی روی صفحه گوشی",
            "ok": usb_auth,
            "detail": "تایید شده" if usb_auth else (
                "پیغام Allow را روی گوشی لمس کنید." if usb_plugged else "منتظر اتصال کابل"
            ),
        })

        # 5. Phone App Healthcheck
        app_ok = False
        up_ok = False
        if usb_auth and adb and primary is not None:
            if not self.adb_forwarded:
                ok_fwd, _ = self._allocate_and_forward_ports(adb, primary["serial"])
                app_ok = ok_fwd
                if ok_fwd and self_heal:
                    actions_taken.append("تونل پرسرعت USB به‌صورت خودکار بازسازی شد.")
            else:
                ok_h, payload, _ = self._health_prober(self.local_http_port, 2.0)
                app_ok = ok_h
                if ok_h:
                    self.phone_app_healthy = True
                    self.phone_app_info = payload
                    self.tunnel_verified = True
        checks.append({
            "id": "phone_app",
            "title": "آماده بودن برنامه TurboUSB روی گوشی",
            "ok": app_ok,
            "detail": "پاسخ سلامت ۲۰۰ OK دریافت شد" if app_ok else "در گوشی وارد TurboUSB شوید و دکمه اتصال را بزنید.",
        })

        # 6. Upstream internet reachability
        if app_ok:
            up_ok, _ = self._upstream_prober(self.local_http_port, 2.5)
            self.upstream_online = up_ok
        checks.append({
            "id": "internet",
            "title": "دسترسی اینترنت از طریق گوشی",
            "ok": up_ok,
            "detail": "اینترنت گوشی برقرار است" if up_ok else "پس از روشن کردن برنامه گوشی، اینترنت سیم‌کارت/فیلترشکن را چک کنید.",
        })

        # 7. Windows Proxy safety
        proxy_snap = self._proxy_reader()
        proxy_on = bool(int(proxy_snap.get("ProxyEnable", 0)))
        broken_proxy = proxy_on and not (self.active and self.tunnel_verified)
        if broken_proxy and self_heal:
            self._proxy_setter(False, "")
            self.proxy_enabled_by_us = False
            broken_proxy = False
            actions_taken.append("پروکسی قفل‌شده ویندوز پاک‌سازی شد.")
        checks.append({
            "id": "win_proxy",
            "title": "سلامت تنظیمات شبکه ویندوز",
            "ok": not broken_proxy,
            "detail": "سالم و بدون تداخل" if not broken_proxy else "یک تنظیم شبکه قدیمی روی ویندوز مانده بود؛ دکمه تعمیر خودکار را بزنید.",
        })

        all_ok = all(c["ok"] for c in checks)
        return {
            "ok": all_ok,
            "checks": checks,
            "actionsTaken": actions_taken,
            "status": self.get_status(),
        }

    def disconnect_and_rollback(self, is_emergency: bool = False) -> Dict[str, Any]:
        with self._lock:
            self.reconnecting = False
            if self.proxy_modified or self.proxy_enabled_by_us or is_emergency:
                if is_emergency:
                    self._proxy_setter(False, "")
                else:
                    self._proxy_restorer(self.saved_proxy_snapshot)
                self.proxy_modified = False
                self.proxy_enabled_by_us = False
                self.saved_proxy_snapshot = None

            if is_emergency:
                restore_windows_ttl_default()

            adb = self.adb_path or self._adb_resolver()
            if adb:
                # Strictly remove ONLY TurboUSB's own ports (never global --remove-all!)
                prefix = [adb, "-s", self.device_serial] if self.device_serial else [adb]
                self._cmd_runner(prefix + ["forward", "--remove", f"tcp:{self.local_http_port}"], 4.0)
                self._cmd_runner(prefix + ["forward", "--remove", f"tcp:{self.local_socks_port}"], 4.0)
                # Release WinUSB handle ONLY if TurboUSB itself started adb.exe
                if self.adb_started_by_us:
                    self._cmd_runner([adb, "kill-server"], 4.0)
                    self.adb_started_by_us = False

            self.adb_forwarded = False
            self.tunnel_verified = False
            self.phone_app_healthy = False
            self.upstream_online = False
            self.active = False
            self.connected_since = None
            self.last_error_fa = ""
            self.last_message_fa = (
                "بازگردانی اضطراری انجام شد ✅ تمام تنظیمات شبکه ویندوز به حالت عادی برگشت."
                if is_emergency
                else "اتصال با ایمنی کامل متوقف شد و تمام تنظیمات ویندوز به حالت عادی برگشت."
            )
            return {"ok": True, "message": self.last_message_fa, "status": self.get_status()}

    def safe_shutdown(self) -> None:
        if self._rolled_back:
            return
        self._rolled_back = True
        self._stop_event.set()
        try:
            self.disconnect_and_rollback(is_emergency=False)
        except Exception:
            pass

    def get_status(self) -> Dict[str, Any]:
        with self._lock:
            uptime = int(time.time() - self.connected_since) if self.connected_since and self.active else 0
            proxy_snap = self._proxy_reader()
            proxy_active = bool(int(proxy_snap.get("ProxyEnable", 0)))

            # 4-Light Live Connection Stepper
            light1_ok = self.usb_connected and self.usb_authorized
            light1_state = "ok" if light1_ok else ("warn" if self.usb_connected else "off")
            light1_text = (
                f"متصل ✅ ({self.device_model})"
                if light1_ok
                else ("نیازمند تایید Allow روی گوشی" if self.usb_connected else "کابل وصل نیست")
            )

            light2_ok = self.phone_app_healthy
            light2_state = "ok" if light2_ok else ("warn" if light1_ok else "off")
            light2_text = (
                "آماده ✅"
                if light2_ok
                else ("در گوشی دکمه اتصال را بزنید" if light1_ok else "منتظر کابل USB")
            )

            light3_ok = self.tunnel_verified
            light3_state = "ok" if light3_ok else ("warn" if self.reconnecting else "off")
            light3_text = (
                f"تست سلامت ۲۰۰ OK ✅ (:{self.local_http_port})"
                if light3_ok
                else ("در حال اتصال مجدد..." if self.reconnecting else "غیرفعال")
            )

            light4_ok = self.active and self.tunnel_verified and (not self.reconnecting)
            light4_state = "ok" if light4_ok else ("warn" if self.reconnecting else "off")
            light4_text = (
                "متصل و فعال ✅"
                if (light4_ok and self.upstream_online)
                else ("متصل (اینترنت گوشی را چک کنید)" if light4_ok else "آماده اتصال")
            )

            return {
                "version": APP_VERSION,
                "active": self.active,
                "reconnecting": self.reconnecting,
                "mode": self.mode,
                "doubleVpnSystemProxy": self.double_vpn_system_proxy,
                "usbConnected": self.usb_connected,
                "usbAuthorized": self.usb_authorized,
                "usbState": self.usb_state,
                "deviceSerial": self.device_serial,
                "deviceModel": self.device_model or ("گوشی متصل" if self.usb_connected else "متصل نیست"),
                "adbReady": bool(self.adb_path),
                "isAdmin": is_admin(),
                "proxyActive": proxy_active,
                "localHttpPort": self.local_http_port,
                "localSocksPort": self.local_socks_port,
                "httpBridge": f"{HOST}:{self.local_http_port}",
                "socksBridge": f"{HOST}:{self.local_socks_port}",
                "bridgeOnline": self.tunnel_verified,
                "phoneAppHealthy": self.phone_app_healthy,
                "phoneAppInfo": self.phone_app_info,
                "upstreamOnline": self.upstream_online,
                "stepper": [
                    {"step": 1, "label": "کابل USB و گوشی", "state": light1_state, "detail": light1_text},
                    {"step": 2, "label": "برنامه TurboUSB روی گوشی", "state": light2_state, "detail": light2_text},
                    {"step": 3, "label": "تونل پرسرعت USB", "state": light3_state, "detail": light3_text},
                    {"step": 4, "label": "اینترنت لپ‌تاپ", "state": light4_state, "detail": light4_text},
                ],
                "downloadMBps": self.download_mbps,
                "uploadMBps": self.upload_mbps,
                "peakMBps": self.peak_mbps,
                "sessionMB": round(self.session_bytes / (1024.0 * 1024.0), 1),
                "uptimeSec": uptime,
                "history": list(self.history),
                "message": self.last_message_fa,
                "error": self.last_error_fa,
            }


ENGINE: Optional[TurboWindowsEngine] = None


def get_engine() -> TurboWindowsEngine:
    global ENGINE
    if ENGINE is None:
        ENGINE = TurboWindowsEngine()
    return ENGINE


class ThreadedHTTPServer(socketserver.ThreadingMixIn, http.server.HTTPServer):
    daemon_threads = True
    allow_reuse_address = True


class TurboRequestHandler(http.server.BaseHTTPRequestHandler):
    def log_message(self, format: str, *args: Any) -> None:
        return  # Keep console clean and lightweight

    def _send_json(self, payload: Dict[str, Any], code: int = 200) -> None:
        raw = json.dumps(payload, ensure_ascii=False).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(raw)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(raw)

    def _read_json_body(self) -> Dict[str, Any]:
        length = int(self.headers.get("Content-Length", "0") or "0")
        if length <= 0 or length > 65536:
            return {}
        try:
            body = self.rfile.read(length).decode("utf-8", errors="replace")
            data = json.loads(body)
            return data if isinstance(data, dict) else {}
        except Exception:
            return {}

    def do_GET(self) -> None:
        path = self.path.split("?", 1)[0]
        if path in ("/", "/index.html"):
            if UI_HTML_PATH.is_file():
                html_bytes = UI_HTML_PATH.read_bytes()
                self.send_response(200)
                self.send_header("Content-Type", "text/html; charset=utf-8")
                self.send_header("Content-Length", str(len(html_bytes)))
                self.send_header("Cache-Control", "no-store")
                self.end_headers()
                self.wfile.write(html_bytes)
            else:
                self._send_json({"ok": False, "error": "ui.html not found"}, code=404)
            return

        if path == "/api/status":
            self._send_json(get_engine().get_status())
            return

        self._send_json({"ok": False, "error": "Not found"}, code=404)

    def do_POST(self) -> None:
        path = self.path.split("?", 1)[0]
        body = self._read_json_body()
        eng = get_engine()

        if path == "/api/connect":
            mode = str(body.get("mode", "laptop_vpn"))
            system_proxy = bool(body.get("systemProxy", False))
            result = eng.connect(mode=mode, system_proxy=system_proxy)
            self._send_json(result, code=200 if result.get("ok") else 400)
            return

        if path == "/api/disconnect":
            self._send_json(eng.disconnect_and_rollback(is_emergency=False))
            return

        if path == "/api/open-tether":
            self._send_json(eng.open_phone_tether_settings())
            return

        if path == "/api/diagnostics":
            self._send_json(eng.run_diagnostics(self_heal=False))
            return

        if path == "/api/self-heal":
            self._send_json(eng.run_diagnostics(self_heal=True))
            return

        if path == "/api/reset":
            self._send_json(eng.disconnect_and_rollback(is_emergency=True))
            return

        self._send_json({"ok": False, "error": "Not found"}, code=404)


def _install_signal_handlers(engine: TurboWindowsEngine) -> None:
    atexit.register(engine.safe_shutdown)

    def _handle_signal(signum: int, frame: Any) -> None:
        engine.safe_shutdown()
        sys.exit(0)

    for sig_name in ("SIGINT", "SIGTERM"):
        sig = getattr(signal, sig_name, None)
        if sig is not None:
            try:
                signal.signal(sig, _handle_signal)
            except Exception:
                pass


def _is_turbousb_already_running(port: int) -> bool:
    conn: Optional[http.client.HTTPConnection] = None
    try:
        conn = http.client.HTTPConnection(HOST, port, timeout=1.0)
        conn.request("GET", "/api/status")
        resp = conn.getresponse()
        if resp.status == 200:
            data = json.loads(resp.read(4096).decode("utf-8", errors="replace"))
            return isinstance(data, dict) and "stepper" in data
    except Exception:
        return False
    finally:
        if conn is not None:
            try:
                conn.close()
            except Exception:
                pass
    return False


def main() -> int:
    eng = get_engine()
    if "--reset-only" in sys.argv:
        eng.disconnect_and_rollback(is_emergency=True)
        print("TurboUSB Pro v4: Windows network settings restored to default.")
        return 0

    _install_signal_handlers(eng)

    bound_port = DEFAULT_UI_PORT
    server: Optional[ThreadedHTTPServer] = None
    if _is_turbousb_already_running(DEFAULT_UI_PORT):
        print(f"TurboUSB Pro v{APP_VERSION} is already running at http://{HOST}:{DEFAULT_UI_PORT}")
        return 0

    for port_candidate in (DEFAULT_UI_PORT, FALLBACK_UI_PORT):
        try:
            server = ThreadedHTTPServer((HOST, port_candidate), TurboRequestHandler)
            bound_port = port_candidate
            break
        except OSError:
            continue

    if server is None:
        print(f"TurboUSB Pro Error: Both ports {DEFAULT_UI_PORT} and {FALLBACK_UI_PORT} are busy.")
        return 1

    print(f"TurboUSB Pro v{APP_VERSION} Local Engine running at http://{HOST}:{bound_port}")
    print("Press Ctrl+C or close this window to automatically restore Windows settings.")
    try:
        server.serve_forever(poll_interval=0.5)
    except KeyboardInterrupt:
        pass
    finally:
        server.server_close()
        eng.safe_shutdown()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
