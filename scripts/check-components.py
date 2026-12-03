import sys
import xml.etree.ElementTree as ET

android = "{http://schemas.android.com/apk/res/android}"
package = sys.argv[1]
manifest = ET.parse(sys.stdin).getroot()
app = manifest.find("application")
assert app is not None and app.get(android + "allowBackup") == "false"
expected = {
    ("activity", "MainActivity"): ("", ""),
    ("service", "FridayTileService"): ("android.permission.BIND_QUICK_SETTINGS_TILE", ""),
    ("service", "FridayAssistantService"): ("android.permission.BIND_VOICE_INTERACTION", ":assistant"),
    ("service", "FridayAssistantSessionService"): ("android.permission.BIND_VOICE_INTERACTION", ":assistant"),
    ("service", "FridaySystemRecognitionService"): ("android.permission.BIND_SPEECH_RECOGNITION_SERVICE", ":assistant"),
}
actual = {}
for node in app:
    if node.tag not in {"activity", "activity-alias", "provider", "receiver", "service"}:
        continue
    name = node.attrib[android + "name"].removeprefix(package + ".").removeprefix(".")
    assert node.attrib[android + "exported"] == "true", name
    actual[node.tag, name] = (node.get(android + "permission", ""), node.get(android + "process", ""))
assert actual == expected, actual
