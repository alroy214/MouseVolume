"""Check APKs without claiming device compatibility."""
import os
from pathlib import Path
import re
import subprocess
import sys
import zipfile

mode = sys.argv[1] if len(sys.argv) > 1 else "debug"
assert mode in ("debug", "release")
certificates = set()

config = Path("app/build.gradle.kts").read_text()
version_name = re.search(r'versionName = "([0-9.]+)"', config).group(1)
version_code = re.search(r"versionCode = (\d+)", config).group(1)

tools = Path(os.environ["ANDROID_HOME"]) / "build-tools" / "35.0.0"

CORE_ICONS = ("ic_volume_up", "ic_volume_down", "ic_play_pause")
COMBINED_EXTRA_ICONS = (
    "ic_app",
    "ic_mute",
    "ic_next",
    "ic_previous",
    "ic_fast_forward",
    "ic_rewind",
    "ic_stop",
    "ic_play",
    "ic_pause",
)

COMBINED_ACTIVITIES = [
    "MainActivity",
    "VolumeUpActivity",
    "VolumeDownActivity",
    "PlayPauseActivity",
    "MuteActivity",
    "NextTrackActivity",
    "PreviousTrackActivity",
    "FastForwardActivity",
    "RewindActivity",
    "StopActivity",
    "PlayActivity",
    "PauseActivity",
]

expected = {
    "combined": {
        "package": "dev.mousevolume",
        "activities": COMBINED_ACTIVITIES,
        "permissions": {
            "android.permission.MODIFY_AUDIO_SETTINGS",
            "android.permission.INTERNET",
            "android.permission.REQUEST_INSTALL_PACKAGES",
        },
        "providers": ["dev.mousevolume.UpdateApkProvider"],
        "icons": CORE_ICONS + COMBINED_EXTRA_ICONS,
    },
    "up": {
        "package": "dev.mousevolume.up",
        "activities": ["VolumeUpActivity"],
        "permissions": {"android.permission.MODIFY_AUDIO_SETTINGS"},
        "providers": [],
        "icons": CORE_ICONS,
    },
    "down": {
        "package": "dev.mousevolume.down",
        "activities": ["VolumeDownActivity"],
        "permissions": {"android.permission.MODIFY_AUDIO_SETTINGS"},
        "providers": [],
        "icons": CORE_ICONS,
    },
    "playpause": {
        "package": "dev.mousevolume.playpause",
        "activities": ["PlayPauseActivity"],
        "permissions": {"android.permission.MODIFY_AUDIO_SETTINGS"},
        "providers": [],
        "icons": CORE_ICONS,
    },
}

for variant, spec in expected.items():
    apk = Path(f"app/build/outputs/apk/{variant}/{mode}/app-{variant}-{mode}.apk")
    assert apk.is_file() and apk.stat().st_size > 0, apk
    signature = subprocess.check_output(
        [str(tools / "apksigner"), "verify", "--verbose", "--print-certs", str(apk)],
        text=True,
    )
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
    assert f"package: name='{spec['package']}'" in badging, badging
    assert f"versionCode='{version_code}'" in badging, badging
    assert f"versionName='{version_name}'" in badging, badging

    with zipfile.ZipFile(apk) as archive:
        resources = archive.namelist()
        assert "resources.arsc" in resources, resources
        assert any(name.startswith("res/") and name.endswith(".png") for name in resources), resources
        # Release packaging can shorten ZIP entry names. Verify resource identities
        # through Android's resource table, which preserves their logical names.
        resource_table = aapt("dump", "resources")
        for icon in spec["icons"]:
            assert f"mipmap/{icon}:" in resource_table, f"Missing mipmap/{icon} in {variant}"
            assert f"drawable/{icon}_foreground:" in resource_table, f"Missing drawable/{icon}_foreground in {variant}"

    assert "sdkVersion:'26'" in badging and "targetSdkVersion:'35'" in badging, badging

    permissions_output = aapt("dump", "permissions")
    declared_permissions = set(re.findall(r"uses-permission: name='([^']+)'", permissions_output))
    assert declared_permissions == spec["permissions"], (variant, declared_permissions, spec["permissions"])

    manifest = subprocess.check_output(
        [str(tools / "aapt"), "dump", "xmltree", str(apk), "AndroidManifest.xml"],
        text=True,
    )
    activities = spec["activities"]
    assert sum("android.intent.category.LAUNCHER" in line for line in manifest.splitlines()) == len(activities), manifest
    assert manifest.count("E: activity ") == len(activities), manifest
    for activity in activities:
        assert f"dev.mousevolume.{activity}" in manifest, manifest

    for component in ("service", "receiver", "activity-alias"):
        assert f"E: {component} " not in manifest, manifest

    providers = spec["providers"]
    assert manifest.count("E: provider ") == len(providers), manifest
    for provider in providers:
        assert provider in manifest, manifest

    print(
        f"VERIFIED {variant}: {spec['package']}, {len(activities)} launcher(s), "
        f"signature valid, permissions={sorted(declared_permissions)}"
    )

assert len(certificates) == 1, certificates
print(
    f"All four {mode} APKs verified at {version_name} ({version_code}). "
    "New APK device behavior is not tested by CI."
)
