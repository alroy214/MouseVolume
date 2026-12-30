"""Require all 12 individual uploaded APKs to match local sizes and hashes."""
import hashlib
import json
from pathlib import Path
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
mode = sys.argv[3] if len(sys.argv) > 3 else "debug"
assert mode in ("debug", "release"), mode
expected = {f"app-{variant}-{mode}.apk" for variant in VARIANTS}
assert len(assets) == len(VARIANTS) and {asset["name"] for asset in assets} == expected, assets
for asset in assets:
    apk = directory / asset["name"]
    assert asset["size"] == apk.stat().st_size > 0, asset
    digest = "sha256:" + hashlib.sha256(apk.read_bytes()).hexdigest()
    assert asset["digest"] == digest, asset
    print(f"VERIFIED release asset: {asset['name']} ({digest})")
