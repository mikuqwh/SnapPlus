"""Static compatibility checks. Run with Python 3; optionally pass a CloverKey source root."""
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

SNAP = "app.mikun.snapplus"
KEY = "dev.flowplus.onekey"
BRIDGE = "com.zeshan.securesnap.CloverActionActivity"
PREFIX = SNAP + ".clover."
MODES = {"SNAP_TILE": "DEFAULT", "SNAP_SHOT": "SHOT", "SNAP_LONG": "LONG", "SNAP_VIDEO": "VIDEO",
         "SNAP_PIN_LATEST": "PIN_LATEST", "SNAP_PIN_PICKER": "PIN_PICKER"}
ANDROID = "{http://schemas.android.com/apk/res/android}"
errors = []


def check(ok, message):
    if not ok:
        errors.append(message)


def read(p):
    return p.read_text(encoding="utf-8-sig")


def manifest(root, package, peer):
    app = root / "app"
    build = app / ("build.gradle.kts" if package == SNAP else "build.gradle")
    check(re.search(r"""applicationId\s*=?\s*["']""" + re.escape(package) + """["']""", read(build)),
          "applicationId changed: " + package)
    xml = ET.parse(app / "src/main/AndroidManifest.xml")
    check(any(q.get(ANDROID + "name") == peer for q in xml.findall("./queries/package")),
          "missing package query: " + peer)
    return xml


root = Path(__file__).resolve().parents[1]
xml = manifest(root, SNAP, KEY)
entry = next((e for e in xml.findall("./application/activity")
              if e.get(ANDROID + "name") in (BRIDGE, ".CloverActionActivity")), None)
check(entry is not None and entry.get(ANDROID + "exported") == "true", "bridge missing or not exported")
code = read(root / "app/src/main/java/com/zeshan/securesnap/CloverActionActivity.kt")
for word in (KEY, "launchedFromPackage", "launchedFromUid", "hasSigningCertificate", "isKeyguardLocked",
             '"receipt"', "send(1, null)"):
    check(word in code, "review SnapPlus caller/receipt contract: " + word)
check(any(e.get(ANDROID + "name") == PREFIX + "PIN_API" and e.get(ANDROID + "value") == "1"
          for e in entry.findall("meta-data")), "pin bridge capability missing")
for mode in MODES.values():
    check('"' + PREFIX + mode + '"' in code, "missing action: " + mode)

if len(sys.argv) > 1:
    peer = Path(sys.argv[1])
    manifest(peer, KEY, SNAP)
    src = peer / "app/src/main/java/dev/flowplus/onekey"
    link = read(src / "SnapLink.kt")
    rules = read(src / "Rules.kt")
    for word in (BRIDGE, PREFIX, "setShareIdentityEnabled(true)", "ResultReceiver.CREATOR.createFromParcel",
                 '"receipt"', "hasSigningCertificate"):
        check(word in link, "review CloverKey intent contract: " + word)
    for op, mode in MODES.items():
        check(re.search(r"Op\." + op + r'\s*->\s*"' + mode + '"', rules), "mapping changed: " + op)
    print("Checked both source trees")
else:
    print("Checked SnapPlus only")
if errors:
    sys.exit("\n".join(errors))
print("PASS static contract check. Verify signatures and capture behavior on a real device.")
