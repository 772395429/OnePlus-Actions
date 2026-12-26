from pathlib import Path
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
NS = "{http://schemas.android.com/apk/res/android}"

class ScopeTests(unittest.TestCase):
    def test_scope_and_no_permissions(self):
        manifest = ET.parse(ROOT/"src/main/AndroidManifest.xml").getroot()
        self.assertEqual(manifest.findall("uses-permission"), [])
        for tag in ("activity","service","receiver","provider"):
            self.assertEqual(manifest.findall(".//"+tag), [])
        scope = ET.parse(ROOT/"src/main/res/values/arrays.xml").getroot()
        self.assertEqual([s.text for s in scope.findall(".//item")], ["com.openai.chatgpt"])
        self.assertIn("com.huakun.chatgpt.rootterminal.ChatGptEntry",
                      (ROOT/"src/main/assets/xposed_init").read_text())

    def test_local_hook_only(self):
        java = (ROOT/"src/main/java/com/huakun/chatgpt/rootterminal/ChatGptEntry.java").read_text()
        self.assertIn("!TARGET.equals(p.processName)", java)
        self.assertIn("setOnClickListener(v -> RootTerminalPanel.open(activity))", java)
        self.assertNotIn("ProcessBuilder", java)
        self.assertNotIn("LocalDiagnostics", java)

    def test_manual_confirmation_and_bounded_output(self):
        java = (ROOT/"src/main/java/com/huakun/chatgpt/rootterminal/RootTerminalPanel.java").read_text()
        self.assertIn('setPositiveButton("执行", (d, which) -> run(command, false, "手动命令"))', java)
        self.assertIn("MAX_OUTPUT_BYTES = 65536", java)
        self.assertIn("TIMEOUT_SECONDS = 45", java)
        self.assertIn("new ProcessBuilder(\"/system/bin/su\", \"-c\", command)", java)
        for forbidden in ("getIntent(", "getPrimaryClip(", "HttpURLConnection", "ServerSocket", "Socket(", "WebView", "addJavascriptInterface", "registerReceiver(", "getTextFromChat"):
            self.assertNotIn(forbidden, java)

    def test_local_auto_gate(self):
        java = (ROOT/"src/main/java/com/huakun/chatgpt/rootterminal/RootTerminalPanel.java").read_text()
        self.assertIn("!autoEnabled.isChecked()", java)
        self.assertIn("autoEnabled.setChecked(false)", java)
        self.assertIn('case QQ: launch("com.tencent.mobileqq", "QQ")', java)
        self.assertIn("case SYSTEM: runPreset(Preset.SYSTEM)", java)
        self.assertIn("LocalAction.validFile(filename)", java)
        self.assertIn("OsConstants.O_NOFOLLOW", java)
        self.assertNotIn("run(localInput", java)

if __name__ == "__main__":
    unittest.main(verbosity=2)
