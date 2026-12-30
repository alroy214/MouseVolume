"""Require all uploaded versioned APKs (plus optional legacy combined bridge) to match local sizes and hashes."""
import hashlib
import json
from pathlib import Path
import re
import sys

VARIANTS = (
    "combined",
    "up",
    "down",
    "playpause",
    "mute",
    "next",
    "previous",
    "fastforward",
    "rewind",
    "stop",
    "play",
    "pause",
)

assets = json.loads(Path(sys.argv[1]).read_text())["assets"]
directory = Path(sys.argv[2])
mode = sys.argv[3] if len(sys.argv) > 3 else "release"
assert mode in ("debug", "release"), mode
include_legacy_combined = "--with-legacy-combined" in sys.argv[4:]

config = Path("app/build.gradle.kts").read_text()
version_name = re.search(r'versionName = "([0-9.]+)"', config).group(1)

expected = {f"MouseVolume-{variant}-v{version_name}.apk" for variant in VARIANTS}
if include_legacy_combined:
    expected.add("app-combined-release.apk")

actual_names = {asset["name"] for asset in assets}
assert len(assets) == len(expected) and actual_names == expected, (actual_names, expected)
for asset in assets:
    apk = directory / asset["name"]
    assert asset["size"] == apk.stat().st_size > 0, asset
    digest = "sha256:" + hashlib.sha256(apk.read_bytes()).hexdigest()
    assert asset["digest"] == digest, asset
    print(f"VERIFIED release asset: {asset['name']} ({digest})")
