"""Publish the signed release APK on the download site.

Run from the repository root after `./gradlew assembleRelease`:
    python web/tools/prepare_release.py
then deploy the web/ folder (see web/README.md). It copies the APK to web/downloads/univia-<version>.apk,
points /download at it (web/vercel.json) and writes web/release.json (version, size, SHA-256) for the page.
"""
import hashlib
import json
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

data = target.read_bytes()
release = {
    "version": version,
    "versionCode": element["versionCode"],
    "file": f"/downloads/{name}",
    "bytes": len(data),
    "size": f"{len(data) / 1_000_000:.1f} MB",
    "sha256": hashlib.sha256(data).hexdigest(),
}
(web / "release.json").write_text(json.dumps(release, indent=2) + "\n", encoding="utf-8")

config_path = web / "vercel.json"
config = json.loads(config_path.read_text(encoding="utf-8"))
for rule in config["redirects"]:
    if rule["source"] == "/download":
        rule["destination"] = release["file"]
config_path.write_text(json.dumps(config, indent=2) + "\n", encoding="utf-8")

print(f"Univia {version} ready: {release['file']} ({release['size']}), sha256 {release['sha256']}")
