"""Check APKs without claiming device compatibility."""
import os
from pathlib import Path
import subprocess
import re
import zipfile
import sys

mode = sys.argv[1] if len(sys.argv) > 1 else 'debug'
assert mode in ('debug', 'release')
certificates = set()

config = Path("app/build.gradle.kts").read_text()
version_name = re.search(r'versionName = "([0-9.]+)"', config).group(1)
version_code = re.search(r'versionCode = (\d+)', config).group(1)

tools = Path(os.environ["ANDROID_HOME"]) / "build-tools" / "35.0.0"
expected = {
    "combined": ("dev.mousevolume", 2, ["VolumeUpActivity", "VolumeDownActivity"]),
    "up": ("dev.mousevolume.up", 1, ["VolumeUpActivity"]),
    "down": ("dev.mousevolume.down", 1, ["VolumeDownActivity"]),
}
for variant, (package, launchers, activities) in expected.items():
    apk = Path(f"app/build/outputs/apk/{variant}/{mode}/app-{variant}-{mode}.apk")
    assert apk.is_file() and apk.stat().st_size > 0, apk
    signature = subprocess.check_output([str(tools / "apksigner"), "verify", "--verbose", "--print-certs", str(apk)], text=True)
    digests = re.findall(r"Signer #\d+ certificate SHA-256 digest: ([0-9a-fA-F]+)", signature)
    assert len(digests) == 1, signature
    certificates.add(digests[0].lower())
    if mode == "release":
        assert "CN=Android Debug" not in signature, signature
    def aapt(*args):
        return subprocess.check_output([str(tools / "aapt"), *args, str(apk)], text=True)
    badging = aapt("dump", "badging")
    if mode == "release":
        assert "application-debuggable" not in badging, badging
    assert f"package: name='{package}'" in badging, badging
    assert f"versionCode='{version_code}'" in badging, badging
    assert f"versionName='{version_name}'" in badging, badging
    with zipfile.ZipFile(apk) as archive:
        resources = archive.namelist()
        assert "resources.arsc" in resources, resources
        assert any(name.startswith("res/") and name.endswith(".png") for name in resources), resources
        # Release packaging can shorten ZIP entry names. Verify resource identities
        # through Android's resource table, which preserves their logical names.
        resource_table = aapt("dump", "resources")
        for direction in ("up", "down"):
            assert f"mipmap/ic_volume_{direction}:" in resource_table, resource_table
            assert f"drawable/ic_volume_{direction}_foreground:" in resource_table, resource_table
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
assert len(certificates) == 1, certificates
print(f"All three {mode} APKs verified at {version_name} ({version_code}). New APK device behavior is not tested by CI.")
