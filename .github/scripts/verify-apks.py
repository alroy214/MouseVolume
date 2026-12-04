"""Check the actual debug APKs without claiming device compatibility."""
import os
from pathlib import Path
import subprocess

tools = Path(os.environ["ANDROID_HOME"]) / "build-tools" / "35.0.0"
expected = {
    "combined": ("dev.mousevolume", 2, ["VolumeUpActivity", "VolumeDownActivity"]),
    "up": ("dev.mousevolume.up", 1, ["VolumeUpActivity"]),
    "down": ("dev.mousevolume.down", 1, ["VolumeDownActivity"]),
}
for variant, (package, launchers, activities) in expected.items():
    apk = Path(f"app/build/outputs/apk/{variant}/debug/app-{variant}-debug.apk")
    assert apk.is_file() and apk.stat().st_size > 0, apk
    subprocess.run([str(tools / "apksigner"), "verify", "--verbose", str(apk)], check=True)
    def aapt(*args):
        return subprocess.check_output([str(tools / "aapt"), *args, str(apk)], text=True)
    badging = aapt("dump", "badging")
    assert f"package: name='{package}'" in badging, badging
    assert "sdkVersion:'26'" in badging and "targetSdkVersion:'35'" in badging, badging
    permissions = aapt("dump", "permissions")
    assert "android.permission.MODIFY_AUDIO_SETTINGS" in permissions, permissions
    assert permissions.count("uses-permission:") == 1, permissions
    manifest = subprocess.check_output(
        [str(tools / "aapt"), "dump", "xmltree", str(apk), "AndroidManifest.xml"], text=True
    )
    assert sum("android.intent.category.LAUNCHER" in line for line in manifest.splitlines()) == launchers, manifest
    assert manifest.count("E: activity ") == len(activities), manifest
    for activity in activities:
        assert f"dev.mousevolume.{activity}" in manifest, manifest
    for component in ("service", "receiver", "provider", "activity-alias"):
        assert f"E: {component} " not in manifest, manifest
    print(f"VERIFIED {variant}: {package}, {launchers} launcher(s), signature valid, only MODIFY_AUDIO_SETTINGS")
print("All three debug APKs verified. Samsung One UI 9 Multi Control behavior remains untested.")
