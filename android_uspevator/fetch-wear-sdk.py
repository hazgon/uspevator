"""Fetch the two pinned Huawei Android SDK artifacts required by the legacy build."""
import hashlib
import io
import os
from pathlib import Path
import tempfile
import urllib.request
import zipfile

out = Path(__file__).resolve().parent / "tooling" / "wear"
out.mkdir(parents=True, exist_ok=True)
base = "https://developer.huawei.com/repo/com/huawei/"
artifacts = [
    ("wearengine.aar", "hms/wearengine/5.0.3.304/wearengine-5.0.3.304.aar", "2121eb20de77d60aebabaf323479fc5135375fc2f6e1c4a09315fc288e53bca3"),
    ("tasks.jar", "hmf/tasks/1.5.2.206/tasks-1.5.2.206.jar", "53c34f931aaed824217adbaa3d2a52bd27ac1afccce8c99ce152501fa4a1b0d7")
]
def install(dest, data):
    with tempfile.NamedTemporaryFile(dir=out, delete=False) as tmp:
        tmp.write(data)
    os.replace(tmp.name, dest)
for name, path, digest in artifacts:
    target = out / name
    data = target.read_bytes() if target.exists() else b""
    if hashlib.sha256(data).hexdigest() != digest:
        with urllib.request.urlopen(base + path, timeout=60) as response:
            data = response.read()
        if hashlib.sha256(data).hexdigest() != digest:
            raise ValueError(f"{name}: unexpected SHA-256")
        install(target, data)
    if name.endswith(".aar"):
        with zipfile.ZipFile(io.BytesIO(data)) as archive:
            install(out / "wearengine.jar", archive.read("classes.jar"))
