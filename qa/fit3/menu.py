"""Verify the Android menu from the installed APK's WebView asset."""
import json
import os
from pathlib import Path
import sys
import tempfile
from zipfile import ZipFile
from playwright.sync_api import sync_playwright, expect

apk = Path(sys.argv[1])
with tempfile.TemporaryDirectory() as folder, ZipFile(apk) as archive, sync_playwright() as pw:
    target = Path(folder) / "index.html"
    target.write_bytes(archive.read("assets/index.html"))
    browser = pw.chromium.launch(executable_path=os.environ.get("USPEVATOR_CHROME"),
                                 args=["--no-sandbox", "--disable-dev-shm-usage", "--no-zygote", "--disable-gpu"])
    for available in (False, True):
        page = browser.new_page(viewport={"width": 360, "height": 780}, locale="ru-RU")
        faults = []
        page.on("pageerror", lambda e: faults.append(str(e)))
        page.add_init_script("""
          window.launches = 0;
          window.UspevatorAndroid = {
            systemLanguage: () => 'ru', theme: () => 'system', systemDark: () => false,
            readPlan: () => '', writePlan: () => 'ok', canUndoFinish: () => false,
            keepScreen: () => true, shadeTimer: () => false, shadePermissionPending: () => false,
            signalVolume: () => 35, testSignal: () => true,
            watchSettings: () => window.launches++, watchAvailable: () => AVAILABLE
          };
        """.replace("AVAILABLE", json.dumps(available)))
        page.goto(target.as_uri())
        menu = page.locator("#app-menu")
        menu.locator("summary").click()
        item = page.locator("#android-watch")
        if available:
            expect(item).to_be_visible()
            item.click()
            assert page.evaluate("window.launches") == 1
        else:
            expect(item).to_be_hidden()
            assert page.evaluate("window.launches") == 0
            expect(page.locator("#android-keep-screen")).to_be_visible()
        assert not faults, faults
        page.close()
    browser.close()
    print("PASS Android menu from APK with and without watch support")
