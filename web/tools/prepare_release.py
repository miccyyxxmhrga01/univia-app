"""Publish the signed release APK via GitHub Releases + the download site.

Run from the repository root after `./gradlew assembleRelease`:
    python web/tools/prepare_release.py
Then upload web/downloads/univia-<version>.apk to GitHub Release tag `v<version>`
and deploy the web/ folder (see web/README.md).
"""
import hashlib
import json
import os
import pathlib
import shutil

root = pathlib.Path(__file__).resolve().parents[2]
built = root / "app/build/outputs/apk/release"
web = root / "web"

meta = json.loads((built / "output-metadata.json").read_text(encoding="utf-8"))
element = meta["elements"][0]
version = element["versionName"]
apk = built / element["outputFile"]

downloads = web / "downloads"
downloads.mkdir(exist_ok=True)
for old in downloads.glob("*.apk"):
    old.unlink()
name = f"univia-{version}.apk"
target = downloads / name
shutil.copyfile(apk, target)

repo = os.environ.get("UNIVIA_RELEASE_REPO", "miccyyxxmhrga01/univia-app").strip("/")
asset_url = f"https://github.com/{repo}/releases/download/v{version}/{name}"

data = target.read_bytes()
release = {
    "version": version,
    "versionCode": element["versionCode"],
    "file": asset_url,
    "bytes": len(data),
    "size": f"{len(data) / 1_000_000:.1f} MB",
    "sha256": hashlib.sha256(data).hexdigest(),
}
(web / "release.json").write_text(json.dumps(release, indent=2) + "\n", encoding="utf-8")

config_path = web / "vercel.json"
config = json.loads(config_path.read_text(encoding="utf-8"))
for rule in config["redirects"]:
    if rule["source"] == "/download":
        rule["destination"] = asset_url
config_path.write_text(json.dumps(config, indent=2) + "\n", encoding="utf-8")

print(f"Univia {version} staged at {target} ({release['size']}), sha256 {release['sha256']}")
print(f"Upload {name} to: https://github.com/{repo}/releases/new?tag=v{version}")
print(f"/download now points to: {asset_url}")
