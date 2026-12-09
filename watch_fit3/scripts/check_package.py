#!/usr/bin/env python3
"""Check the unsigned APP and extract its sanitized, unsigned inner HAP."""
import hashlib
import io
import json
import struct
import sys
import zipfile
from pathlib import Path


def fail(message):
    raise SystemExit("FAIL: " + message)


app_path = Path(sys.argv[1])
hap_path = Path(sys.argv[2])
with zipfile.ZipFile(app_path) as outer:
    if outer.testzip() is not None:
        fail("bad APP ZIP CRC")
    hap_names = [name for name in outer.namelist() if name.endswith(".hap")]
    if len(hap_names) != 1:
        fail("expected exactly one inner HAP")
    hap_data = outer.read(hap_names[0])
    with zipfile.ZipFile(io.BytesIO(hap_data)) as hap:
        if hap.testzip() is not None:
            fail("bad HAP ZIP CRC")
        names = hap.namelist()
        if "signed.bin" in names or any(n.startswith("META-INF/") for n in names):
            fail("expected unsigned HAP")
        raw_config = hap.read("config.json")
        config = json.loads(raw_config.decode("utf-8"))
        a = config["app"]
        m = config["module"]
        ability = m["abilities"][0]
        vibration = next((p for p in m.get("reqPermissions", []) if p.get("name") == "ohos.permission.VIBRATE"), {})
        js_prefix = "assets/js/" + ability["srcPath"] + "/"
        manifest = json.loads(hap.read(js_prefix + "manifest.json"))
        pack_info = json.loads(outer.read("pack.info"))
        checks = {
            "bundle name": a["bundleName"] == "su.abashkin.uspevator" == m["package"],
            "Lite Wearable": m["deviceType"] == ["liteWearable"],
            "compatible API": a["apiVersion"]["compatible"] == 8,
            "target API": a["apiVersion"]["target"] == 8,
            "version": a["version"] == {"code": 0, "name": "0.2.4"},
            "empty deviceConfig": config["deviceConfig"] == {},
            "Lite installer vibration permission": vibration.get("reason") == "$string:vibration_reason"
                and vibration.get("reasonId", 0) > 0
                and vibration.get("usedScene") == {"ability": [ability["name"]], "when": "inuse"},
            "Android signing identity": m["metaData"]["customizeData"][0]["value"] == "ru.uspevator.app:F914F8E195A980FF7E97C33EE195860F7482C9F03F4BCEC81F8BA90381AC8E02",
            "three signal recordings": all(any(path.endswith("/"+tone+".mp3") for path in names) for tone in ("pulse","warning","continuous")),
            "launch, settings and plan pages": m["js"][0]["pages"] ==
                ["pages/index/index", "pages/settings/settings", "pages/plan/plan"],
            "visible entry ability": len(m["abilities"]) == 1
                and ability["visible"] is True
                and m["mainAbility"] == ability["name"] == m["js"][0]["name"] == "default",
            "manifest matches bundle, API, version and entry page":
                manifest["appID"] == a["bundleName"] and manifest["minPlatformVersion"] == 8
                and manifest["versionName"] == a["version"]["name"]
                and manifest["versionCode"] == a["version"]["code"]
                and manifest["pages"] == m["js"][0]["pages"] and js_prefix + "app.js" in names,
            "APP metadata matches HAP": pack_info["summary"]["app"]["bundleName"] == a["bundleName"]
                and pack_info["summary"]["app"]["version"] == a["version"],
            "no unwanted app environment": "appEnvironments" not in a,
            "no compiler-only API fields": not ({"compileSdkVersion", "compileSdkType"} & set(a["apiVersion"])),
        }
        entry = hap.read(js_prefix + "pages/index/index.js").decode("utf-8")
        code = hap.read(js_prefix + "pages/plan/plan.js").decode("utf-8")
        checks["lightweight entry"] = "Настройки" in entry and all(
            name not in entry for name in ("system.wearengine", "system.storage", "system.audio", "system.vibrator")
        )
        checks["compiled plan controls"] = all(
            field in code for field in ("Готово", "Пропустить", "Вибрация", "fit3.alerts.v1", "system.wearengine")
        )
        checks["both package summaries agree"] = json.loads(hap.read("pack.info"))["summary"]["app"]["version"] == a["version"]
        for path in [js_prefix + "app.bc"] + [js_prefix + page + ".bc" for page in manifest["pages"]]:
            bytecode = hap.read(path)
            checks[path + " JerryScript snapshot"] = (
                len(bytecode) > 24 and bytecode[:8] == b"JRRY\x31\x00\x00\x00"
            )
        for name, limit in (("icon.png", 48), ("icon_small.png", 32)):
            png = hap.read("assets/entry/resources/base/media/" + name)
            width, height = struct.unpack(">II", png[16:24])
            checks[name + " dimensions"] = png[:8] == b"\x89PNG\r\n\x1a\n" and width <= limit and height <= limit
        for label, ok in checks.items():
            print(("PASS " if ok else "FAIL ") + label)
        if not all(checks.values()):
            fail("one or more checks failed")
hap_path.parent.mkdir(parents=True, exist_ok=True)
hap_path.write_bytes(hap_data)
for path in (app_path, hap_path):
    print("SHA-256", hashlib.sha256(path.read_bytes()).hexdigest(), path)
