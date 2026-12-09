"""Generate the distribution's public Wear Engine settings; no credentials are stored on the watch."""
import base64
import os
from pathlib import Path
import re
import sys
import xml.etree.ElementTree as ET

# Retain compatibility with build scripts for the earlier watch project.
if sys.argv[1] == "--watch":
    Path(sys.argv[2]).write_text("export const phoneLink = true;\n")
    sys.exit(0)

app_id = os.environ.get("HUAWEI_WEAR_APP_ID", "")
peer = os.environ.get("HUAWEI_WEAR_PUBLIC_KEY", "")
if bool(app_id) != bool(peer):
    sys.exit("The optional Huawei Health transport requires both its registered App ID and the watch signer's public EC point.")
if app_id:
    if not re.fullmatch(r"[0-9]{1,20}", app_id):
        sys.exit("Invalid Huawei App ID")
    try:
        point = base64.b64decode(peer, validate=True)
    except ValueError:
        sys.exit("Invalid Base64 for the watch public key")
    prime = 0xffffffff00000001000000000000000000000000ffffffffffffffffffffffff
    b = 0x5ac635d8aa3a93e7b3ebbd55769886bc651d06b0cc53b0f63bce3c3e27d2604b
    x, y = int.from_bytes(point[1:33], "big"), int.from_bytes(point[33:], "big")
    if len(point) != 65 or point[0] != 4 or max(x, y) >= prime or (y*y - x*x*x + 3*x - b) % prime:
        sys.exit("Watch public key must be an uncompressed point on P-256")
    peer = base64.b64encode(point).decode("ascii")

source = Path(__file__).resolve().parent
out = Path(sys.argv[1])
android = "http://schemas.android.com/apk/res/android"
ET.register_namespace("android", android)
manifest = ET.parse(source / "app/AndroidManifest.xml")
if app_id:
    ET.SubElement(manifest.getroot().find("application"), "meta-data", {
        "{%s}name" % android: "com.huawei.hms.client.appid", "{%s}value" % android: app_id})
manifest.write(out / "AndroidManifest.xml", encoding="utf-8", xml_declaration=True)
generated = out / "gen/ru/uspevator/app/WearBuild.java"
generated.parent.mkdir(parents=True, exist_ok=True)
generated.write_text('package ru.uspevator.app;\nfinal class WearBuild {\n'
                     f'    static final String PEER_KEY = "{peer}";\n'
                     '    private WearBuild() {}\n}\n', encoding="utf-8")
