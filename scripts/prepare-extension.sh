#!/usr/bin/env bash
set -euo pipefail

version=2026.1204.2038
digest=3045e59a066218fcfa4357ca30e357665facb8608522321196c6b4558103876c
asset="uBOLite_${version}.firefox.signed.xpi"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
curl --fail --silent --show-error --location --proto '=https' --retry 3 \
  --output "$tmp/extension.xpi" "https://github.com/uBlockOrigin/uBOL-home/releases/download/$version/$asset"
echo "$digest  $tmp/extension.xpi" | sha256sum --check
export UBOL_DEST="$1/ubol"
python3 - "$tmp/extension.xpi" <<'PY'
import json
import os
from pathlib import Path
import shutil
import sys
import zipfile

destination = Path(os.environ["UBOL_DEST"])
with zipfile.ZipFile(sys.argv[1]) as archive:
    manifest = json.loads(archive.read("manifest.json"))
    spec = manifest["browser_specific_settings"]["gecko"]
    if spec["id"] != "uBOLiteRedux@raymondhill.net" or manifest["manifest_version"] != 3:
        raise SystemExit(f"Unexpected uBlock Origin Lite manifest: {spec.get('id')!r}")
    print(f"Bundling uBlock Origin Lite manifest {manifest['version']}")
    if destination.exists():
        shutil.rmtree(destination)
    destination.mkdir(parents=True)
    archive.extractall(destination)
PY
