#!/usr/bin/env python3
"""Automated verification suite for TurboUSB Pro v4.0 Windows Engine."""

import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import turbo_windows_engine as eng  # noqa: E402


class TestTurboWindowsEngineV4(unittest.TestCase):
    def test_adb_devices_parser_handles_all_states_and_multi_device(self) -> None:
        sample = (
            "List of devices attached\r\n"
            "* daemon started successfully\r\n"
            "emulator-5554          device product:sdk_gphone model:Android_SDK\r\n"
            "R58N123ABC             device usb:1-2 product:a52q model:SM_A525F transport_id:4\r\n"
            "DEAD999                unauthorized transport_id:5\r\n"
            "OFF111                 offline\r\n"
        )
        parsed = eng.parse_adb_devices(sample)
        self.assertEqual(len(parsed), 4)
        primary = eng.pick_primary_usb_device(parsed)
        self.assertIsNotNone(primary)
        # Must prefer authorized physical USB device over emulator
        self.assertEqual(primary["serial"], "R58N123ABC")
        self.assertEqual(primary["state"], "device")
        self.assertEqual(primary["model"], "SM A525F")

        # Empty / no device
        self.assertEqual(eng.parse_adb_devices("List of devices attached\n\n"), [])
        self.assertIsNone(eng.pick_primary_usb_device([]))

        # Unauthorized only
        unauth = eng.parse_adb_devices("List of devices attached\nABC123 unauthorized\n")
        self.assertEqual(eng.pick_primary_usb_device(unauth)["state"], "unauthorized")

    def test_dynamic_collision_free_port_allocator_avoids_occupied_and_reserved_ports(self) -> None:
        # Simulate 10808, 8080, 18080, and 18081 all occupied
        occupied = {8080, 10808, 18080, 18081}
        free_http = eng.find_free_local_port(
            preferred=18080,
            port_checker=lambda p: p not in occupied,
        )
        self.assertEqual(free_http, 18082)
        self.assertNotIn(free_http, eng.RESERVED_CONFLICT_PORTS)

        # Explicitly asking for reserved 10808 must skip 10808 and 10809
        free_from_10808 = eng.find_free_local_port(
            preferred=10808,
            port_checker=lambda p: True,
        )
        self.assertNotIn(free_from_10808, {10808, 10809})
        self.assertEqual(free_from_10808, 10810)

    def test_healthcheck_gate_blocks_windows_proxy_when_phone_app_not_running(self) -> None:
        proxy_calls = []
        cmds = []

        def fake_cmd(args, timeout=8.0):
            cmds.append(args)
            if "devices" in args:
                return 0, "List of devices attached\nSER123 device model:Pixel_8\n", ""
            return 0, "", ""

        engine = eng.TurboWindowsEngine(
            cmd_runner=fake_cmd,
            health_prober=lambda port, timeout=2.5: (False, {}, "Connection refused"),
            upstream_prober=lambda port, timeout=3.0: (False, "no"),
            proxy_setter=lambda enable, server="": proxy_calls.append((enable, server)) or True,
            proxy_restorer=lambda snap: True,
            proxy_reader=lambda: {"ProxyEnable": 0, "ProxyServer": "", "ProxyOverride": ""},
            adb_resolver=lambda: "/fake/adb",
            port_checker=lambda p: True,
            start_background_threads=False,
        )

        res = engine.connect(mode="phone_vpn")
        self.assertFalse(res["ok"])
        self.assertFalse(engine.active)
        # Golden Rule: Windows proxy MUST NEVER be enabled if /__turbousb_health fails!
        self.assertEqual(proxy_calls, [])
        # Zero destructive adb kill-server calls & zero TetherSettings calls!
        self.assertFalse(any("kill-server" in c for c in cmds))
        self.assertFalse(any("TetherSettings" in " ".join(c) for c in cmds))

    def test_modes_1_2_3_and_usb_unplug_watchdog_rollback_and_autoreconnect(self) -> None:
        usb_plugged = {"ready": True}
        proxy_state = {"enabled": False, "server": ""}
        cmds = []

        def fake_cmd(args, timeout=8.0):
            cmds.append(args)
            if "devices" in args:
                if usb_plugged["ready"]:
                    return 0, "List of devices attached\nSER999 device model:Galaxy_S24\n", ""
                return 0, "List of devices attached\n", ""
            return 0, "", ""

        def fake_proxy_set(enable, server=""):
            proxy_state["enabled"] = enable
            proxy_state["server"] = server
            return True

        def fake_proxy_restore(snap):
            proxy_state["enabled"] = False
            proxy_state["server"] = ""
            return True

        engine = eng.TurboWindowsEngine(
            cmd_runner=fake_cmd,
            health_prober=lambda port, timeout=2.5: (True, {"ok": True, "version": "4.0.0"}, ""),
            upstream_prober=lambda port, timeout=3.0: (True, "www.gstatic.com:443"),
            proxy_setter=fake_proxy_set,
            proxy_restorer=fake_proxy_restore,
            proxy_reader=lambda: {"ProxyEnable": int(proxy_state["enabled"]), "ProxyServer": proxy_state["server"], "ProxyOverride": ""},
            adb_resolver=lambda: "/fake/adb",
            port_checker=lambda p: True,
            start_background_threads=False,
        )

        # Mode 1 (Laptop VPN / AegisNet One): proxy stays OFF, zero TetherSettings forced!
        r1 = engine.connect(mode="laptop_vpn")
        self.assertTrue(r1["ok"])
        self.assertFalse(proxy_state["enabled"])
        self.assertFalse(any("TetherSettings" in " ".join(c) for c in cmds))

        # Mode 3 (Double VPN): proxy OFF by default, collision-free 18080/18088 exposed
        r3 = engine.connect(mode="double_vpn", system_proxy=False)
        self.assertTrue(r3["ok"])
        self.assertFalse(proxy_state["enabled"])
        self.assertEqual(engine.local_http_port, 18080)
        self.assertEqual(engine.local_socks_port, 18088)

        # Mode 2 (Phone VPN): enables Windows proxy on 127.0.0.1:18080 after healthcheck 200 OK
        r2 = engine.connect(mode="phone_vpn")
        self.assertTrue(r2["ok"])
        self.assertTrue(proxy_state["enabled"])
        self.assertEqual(proxy_state["server"], "127.0.0.1:18080")

        # Simulate physical USB cable unplug -> watchdog MUST immediately disable Windows proxy!
        usb_plugged["ready"] = False
        engine.run_watchdog_tick()
        self.assertFalse(proxy_state["enabled"])
        self.assertTrue(engine.reconnecting)

        # Simulate plugging USB cable back in -> watchdog MUST seamlessly auto-reconnect!
        usb_plugged["ready"] = True
        engine.run_watchdog_tick()
        self.assertFalse(engine.reconnecting)
        self.assertTrue(engine.active)
        self.assertTrue(proxy_state["enabled"])

        # Explicit Disconnect -> full rollback
        engine.disconnect_and_rollback()
        self.assertFalse(proxy_state["enabled"])
        self.assertFalse(engine.active)
        self.assertFalse(any("kill-server" in c for c in cmds))
        self.assertFalse(any("--remove-all" in c for c in cmds))

    def test_zero_interference_isolation_never_kills_pdanet_and_releases_owned_adb(self) -> None:
        cmds = []
        restored_snapshots = []

        def fake_cmd(args, timeout=8.0):
            cmds.append(args)
            if "devices" in args:
                return 0, "List of devices attached\nSER777 device model:Pixel_9\n", ""
            return 0, "", ""

        orig_snap = {"ProxyEnable": 1, "ProxyServer": "127.0.0.1:9999", "ProxyOverride": "localhost"}
        engine = eng.TurboWindowsEngine(
            cmd_runner=fake_cmd,
            health_prober=lambda port, timeout=2.5: (True, {"ok": True, "version": "4.3.0"}, ""),
            upstream_prober=lambda port, timeout=3.0: (True, "www.gstatic.com:443"),
            proxy_setter=lambda enable, server="": True,
            proxy_restorer=lambda snap: restored_snapshots.append(snap) or True,
            proxy_reader=lambda: dict(orig_snap),
            adb_resolver=lambda: "/fake/adb",
            port_checker=lambda p: True,
            start_background_threads=False,
        )
        # Simulate TurboUSB owning the adb server it started
        engine.adb_started_by_us = True
        self.assertEqual(eng.stop_pdanet_conflicts(), [])

        res = engine.connect(mode="phone_vpn")
        self.assertTrue(res["ok"])
        engine.disconnect_and_rollback()

        # 1. Exact original proxy snapshot restored
        self.assertEqual(restored_snapshots, [orig_snap])
        # 2. Never uses global --remove-all; uses port-scoped --remove
        self.assertFalse(any("--remove-all" in c for c in cmds))
        self.assertTrue(any("--remove" in c and "tcp:18080" in c for c in cmds))
        # 3. Releases ADB USB lock because TurboUSB started adb.exe
        self.assertTrue(any("kill-server" in c for c in cmds))
        self.assertFalse(engine.adb_started_by_us)

    def test_v57_version_alignment(self) -> None:
        self.assertEqual(eng.APP_VERSION, "5.7.0")


if __name__ == "__main__":
    unittest.main()
