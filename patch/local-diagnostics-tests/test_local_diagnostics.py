"""Host-side checks for the local diagnostic addition (not Android instrumentation tests)."""
from pathlib import Path
import os
import subprocess
import tempfile
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "root-frontend/src/main/assets/local-diagnostics"
HOOK = ROOT / "chatgpt-lsposed"
ANDROID_NS = "{http://schemas.android.com/apk/res/android}"


class LocalDiagnosticsTests(unittest.TestCase):
    def mock_bin(self, base, name, content):
        path = base / "bin" / name
        path.parent.mkdir(exist_ok=True)
        path.write_text("#!/bin/sh\n" + content + "\n")
        path.chmod(0o755)

    def run_fixture(self, name, base, pidof="exit 1"):
        self.mock_bin(base, "pidof", pidof)
        self.mock_bin(base, "id", "printf '0\\n'")
        self.mock_bin(base, "getprop", "printf '17\\n'")
        self.mock_bin(base, "uname", "printf '6.12-test\\n'")
        code = (ASSETS / name).read_text()
        code = code.replace("/sys/devices/system/cpu", str(base / "sys/cpu"))
        code = code.replace("/proc/", str(base / "proc") + "/")
        env = dict(os.environ, PATH=f"{base / 'bin'}:{os.environ['PATH']}")
        return subprocess.run(["sh", "-c", code], text=True, capture_output=True, env=env, check=True, timeout=5).stdout

    def test_shell_syntax(self):
        for script in sorted(ASSETS.glob("*.sh")):
            subprocess.run(["sh", "-n", str(script)], check=True)

    def test_cpu_fixture(self):
        with tempfile.TemporaryDirectory() as tmp:
            base = Path(tmp)
            policy = base / "sys/cpu/cpufreq/policy0"
            policy.mkdir(parents=True)
            (base / "sys/cpu/online").write_text("0-7\n")
            (base / "sys/cpu/possible").write_text("0-7\n")
            (policy / "scaling_governor").write_text("schedutil\n")
            (policy / "scaling_cur_freq").write_text("1700000\n")
            (base / "proc").mkdir()
            (base / "proc/loadavg").write_text("1.00 0.50 0.20 1/4 10\n")
            out = self.run_fixture("cpu.sh", base)
            for expected in ("uid=0", "android=17", "online CPUs: 0-7", "[policy0]", "scaling_governor: schedutil", "1700000", "1.00"):
                self.assertIn(expected, out)

    def test_game_not_running(self):
        with tempfile.TemporaryDirectory() as tmp:
            out = self.run_fixture("game_threads.sh", Path(tmp))
            self.assertIn("Game process not running (com.tencent.tmgp.sgame).", out)

    def test_game_fixture_thread_details_and_invalid_pid(self):
        with tempfile.TemporaryDirectory() as tmp:
            base = Path(tmp)
            task = base / "proc/42/task/100"
            task.mkdir(parents=True)
            (task / "comm").write_text("Render Thread\n")
            (task / "status").write_text("State:\tS (sleeping)\nCpus_allowed_list:\t4-7\nUid:\t12345\n")
            (task / "sched").write_text("policy : 0\nprio : 120\nnr_switches : 100\n")
            fields = ["S"] + ["0"] * 38
            fields[36:39] = ["6", "0", "0"]
            (task / "stat").write_text("100 (Render ) Thread) " + " ".join(fields) + "\n")
            out = self.run_fixture("game_threads.sh", base, "printf '42 bad 123x\\n'")
            for expected in ("PID 42", "TID 100 name=Render Thread", "Cpus_allowed_list:", "last_cpu: 6", "rt_priority: 0", "sched_policy: 0", "Threads shown: 1"):
                self.assertIn(expected, out)
            self.assertNotIn("Uid:", out)
            self.assertNotIn("PID bad", out)

    def test_game_limit(self):
        with tempfile.TemporaryDirectory() as tmp:
            base = Path(tmp)
            for tid in range(100, 222):
                task = base / f"proc/42/task/{tid}"
                task.mkdir(parents=True)
                (task / "comm").write_text("worker\n")
            out = self.run_fixture("game_threads.sh", base, "printf '42\\n'")
            self.assertEqual(out.count("\nTID "), 120)
            self.assertIn("Snapshot stopped at 120 threads", out)

    def test_exact_scope_and_no_permissions(self):
        root = ET.parse(HOOK / "src/main/AndroidManifest.xml").getroot()
        self.assertEqual(root.findall("uses-permission"), [])
        scope = ET.parse(HOOK / "src/main/res/values/arrays.xml").getroot()
        self.assertEqual([item.text for item in scope.findall(".//item")], ["com.openai.chatgpt"])
        self.assertEqual((HOOK / "src/main/assets/xposed_init").read_text().strip(),
                         "com.huakun.localdiagnostics.ChatGptEntry")

    def test_exported_entry_without_data(self):
        root = ET.parse(ROOT / "root-frontend/src/main/AndroidManifest.xml").getroot()
        activity = next(a for a in root.findall(".//activity")
                        if a.attrib[ANDROID_NS + "name"] == ".LocalDiagnosticsActivity")
        self.assertEqual(activity.attrib[ANDROID_NS + "exported"], "true")
        self.assertEqual(activity.findall("intent-filter"), [])
        hook = (HOOK / "src/main/java/com/huakun/localdiagnostics/ChatGptEntry.java").read_text()
        self.assertIn("!TARGET.equals(params.processName)", hook)
        for forbidden in (".putExtra(", "startActivityForResult(", "Runtime.getRuntime(", "ProcessBuilder(", "HttpURLConnection", "Socket("):
            self.assertNotIn(forbidden, hook)
        ui = (ROOT / "root-frontend/src/main/java/com/droidbridge/root/LocalDiagnosticsActivity.kt").read_text()
        for forbidden in ("getIntent()", "intent.extras", "getStringExtra(", "setResult(", "Runtime.getRuntime(", "ProcessBuilder(", "HttpURLConnection", "Socket("):
            self.assertNotIn(forbidden, ui)
        self.assertIn('setPositiveButton("同意并读取")', ui)
        self.assertIn('put("run_as", "root")', ui)


if __name__ == "__main__":
    unittest.main(verbosity=2)
