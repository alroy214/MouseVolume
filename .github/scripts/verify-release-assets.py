"""Require the three individual uploaded APKs to match local sizes and hashes."""
import hashlib
import json
from pathlib import Path
import sys

assets = json.loads(Path(sys.argv[1]).read_text())["assets"]
directory = Path(sys.argv[2])
expected = {f"app-{variant}-debug.apk" for variant in ("combined", "up", "down")}
assert len(assets) == 3 and {asset["name"] for asset in assets} == expected, assets
for asset in assets:
    apk = directory / asset["name"]
    assert asset["size"] == apk.stat().st_size > 0, asset
    digest = "sha256:" + hashlib.sha256(apk.read_bytes()).hexdigest()
    assert asset["digest"] == digest, asset
    print(f"VERIFIED release asset: {asset['name']} ({digest})")
