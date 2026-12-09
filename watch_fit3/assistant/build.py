"""Build the plan bridge into the existing personal Watch Assistant 1.0.4 source tree."""
import argparse
import os
from pathlib import Path
import shutil
import subprocess
from tempfile import TemporaryDirectory
import xml.etree.ElementTree as ET
from zipfile import ZipFile, ZIP_DEFLATED

here = Path(__file__).resolve().parent
repo = here.parent.parent
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("source", type=Path, help="directory containing assistant-personal/AndroidManifest.xml (or its parent)")
parser.add_argument("output", type=Path)
args = parser.parse_args()
source = args.source.resolve()
if (source / "assistant-personal").is_dir():
    source = source / "assistant-personal"
output = args.output.resolve()
android = "http://schemas.android.com/apk/res/android"
ET.register_namespace("android", android)
def attr(name):
    return "{" + android + "}" + name
bt = Path(os.environ["BT"]).resolve()
platform = Path(os.environ["PLAT"]).resolve()
ecj = Path(os.environ["ECJ"]).resolve()

def replace_once(text, old, new):
    if text.count(old) != 1:
        raise ValueError("Unexpected Assistant source near " + old[:65])
    return text.replace(old, new)

def run(*cmd):
    subprocess.run(list(map(str, cmd)), check=True)

with TemporaryDirectory() as tmp:
    work = Path(tmp)
    for folder in ("src", "res", "assets"):
        shutil.copytree(source / folder, work / folder)
    if (work / "assets/wl_key.pem").exists() or not (work / "src/com/wlaz/DeviceSigningKey.java").is_file():
        raise ValueError("This bridge updates the personal-key edition only.")
    root = ET.parse(source / "AndroidManifest.xml")
    manifest = root.getroot()
    if manifest.get("package") != "com.wlaz.fit3local" or manifest.get(attr("versionCode")) != "104":
        raise ValueError("Use the existing personal version 1.0.4 sources.")
    manifest.set(attr("versionCode"), "105")
    manifest.set(attr("versionName"), "1.0.5")
    queries = ET.SubElement(manifest, "queries")
    ET.SubElement(queries, "package", {attr("name"): "ru.uspevator.app"})
    ET.SubElement(manifest.find("application"), "service", {
        attr("name"): "com.watch.assistant.bridge.PlanBridgeService", attr("exported"): "true"})
    root.write(work / "AndroidManifest.xml", encoding="utf-8", xml_declaration=True)
    shutil.copytree(here / "src", work / "src", dirs_exist_ok=True)
    shared = work / "src/ru/uspevator/fit3"
    shared.mkdir(parents=True)
    shutil.copy(repo / "android_uspevator/app/src/ru/uspevator/fit3/BridgeContract.java", shared)

    backend = work / "src/com/watch/assistant/bridge/NativeHuaweiWatchBackend.java"
    java = backend.read_text()
    head = "private void handleParsedHuaweiPacket(String str, HuaweiGattSession huaweiGattSession, HuaweiProtocol.Packet packet) {"
    java = replace_once(java, head, head + "\n        boolean decrypted = false;")
    cipher = "packet = new HuaweiProtocol.Packet(packet.serviceId, packet.commandId, HuaweiProtocol.Tlv.parse(decryptTransaction)"
    java = replace_once(java, cipher, "decrypted = true;\n                    " + cipher)
    marker = "            huaweiGattSession.lastPacket = packet;"
    java = replace_once(java, marker, """            if (packet.serviceId == PlanWire.SERVICE && packet.commandId == PlanWire.COMMAND) {
                if (decrypted && huaweiGattSession.authenticated && sessionsByAddress.get(str) == huaweiGattSession)
                    PlanBridgeService.fromWatch(this, str, packet.tlv);
                return;
            }
""" + marker)
    marker = "    private boolean writeHuaweiPacket(String str, byte b, byte b2, HuaweiProtocol.Tlv tlv) {"
    java = replace_once(java, marker, """    int planConnectionState(String address) {
        HuaweiGattSession session = sessionsByAddress.get(address);
        if (session == null || session.closed) return 0;
        return session.authenticated && session.secretKey != null ? 2 : 1;
    }

    boolean sendPlanFrame(String address, HuaweiProtocol.Tlv tlv) {
        return planConnectionState(address) == 2 && writeHuaweiPacket(address, PlanWire.SERVICE, PlanWire.COMMAND, tlv, true);
    }

""" + marker)
    backend.write_text(java)
    bridge = work / "src/com/wlaz/Bridge.java"
    java = bridge.read_text()
    marker = "    public static boolean install(String address, android.net.Uri uri, Context ctx)"
    before, after = java.split(marker)
    call = "            bridge.startInstall(d, uri, null, ctx);"
    after = replace_once(after, call, call + "\n            com.watch.assistant.bridge.PlanBridgeService.installed(ctx, address, uri);")
    bridge.write_text(before + marker + after)

    gen, classes, dex = (work / n for n in ("gen", "classes", "dex"))
    for d in (gen, classes, dex):
        d.mkdir()
    raw = work / "plain.apk"
    run(bt / "aapt", "package", "-f", "--custom-package", "com.wlaz", "-M", work/"AndroidManifest.xml",
        "-S", work/"res", "-A", work/"assets", "-I", platform, "-J", gen, "-F", raw)
    sources = [*sorted((work/"src").rglob("*.java")), *sorted(gen.rglob("*.java"))]
    run("java", "-jar", ecj, "-1.8", "-nowarn", "-proc:none", "-encoding", "UTF-8",
        "-classpath", platform, "-d", classes, *sources)
    jar = work / "classes.jar"
    with ZipFile(jar, "w", ZIP_DEFLATED) as z:
        for cls in sorted(classes.rglob("*.class")):
            z.write(cls, cls.relative_to(classes))
    run(bt / "d8", "--min-api", "24", "--lib", platform, "--output", dex, jar)
    with ZipFile(raw, "a", ZIP_DEFLATED) as z:
        for f in sorted(dex.glob("*.dex")):
            z.write(f, f.name)
    aligned = work / "aligned.apk"
    run(bt / "zipalign", "-f", "4", raw, aligned)
    output.parent.mkdir(parents=True, exist_ok=True)
    run(bt / "apksigner", "sign", "--ks", os.environ["KEYSTORE"], "--ks-pass", "file:"+os.environ["KEYSTORE_PASS_FILE"],
        "--ks-key-alias", os.environ["KEY_ALIAS"], "--v4-signing-enabled", "false", "--out", output, aligned)
    run(bt / "apksigner", "verify", "--verbose", output)
