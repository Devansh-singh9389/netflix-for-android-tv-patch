import json
import os
import sys
import urllib.error
import urllib.request
import zipfile

REPO = "Devansh-singh9389/sideloader-netflix-for-android-tv"
TAG = "v9.94.0-tv1"
TITLE = "Netflix Android TV Sideloader v9.94.0 (armeabi-v7a)"
NOTES = (
    "## Netflix Android TV Sideloader (armeabi-v7a)\n\n"
    "Standalone Android TV-ready Netflix `9.94.0` (`armeabi-v7a`, Android 8.1+ / SDK 28+).\n\n"
    "### Highlights\n"
    "- **Full D-Pad & Compose Navigation:** In-process `TvDpadController` + `TvNavRailController` + `TvFocusOverlayView`.\n"
    "- **Standalone Anti-Tamper Bypass:** Includes `libtvpatch.so` inside `split_config.armeabi_v7a.apk` (no PC or Frida required).\n"
    "- **Widescreen Details & Fixed Drawables:** 1080dp Details layout + 61 `@null` drawable fixes.\n\n"
    "### Install\n"
    "Install `netflix-tvpatch-v9.94.0-armv7a.apkm` using **SAI (Split APKs Installer)** or **APKMirror Installer**, or via ADB:\n"
    "```powershell\n"
    "adb install-multiple -r -d *.apk\n"
    "```\n"
)

ADB_DIR = r"C:\Users\Nitro\.gemini\antigravity\brain\71206295-71c6-48a8-ba07-4c9c5c403877\scratch\adb_splits"
OLD_APKM = r"C:\Code\netflix_patch\com.netflix.mediaclient_9.94.0_tv_dpad_signed.apkm"
OUT_APKM = r"C:\Code\netflix_patch\netflix-tvpatch-v9.94.0-armv7a.apkm"


def package_apkm():
    apks = [f for f in sorted(os.listdir(ADB_DIR)) if f.endswith(".apk")]
    if not apks:
        raise RuntimeError(f"No .apk files found in {ADB_DIR}")

    with zipfile.ZipFile(OUT_APKM, "w", compression=zipfile.ZIP_STORED) as zout:
        for f in apks:
            zout.write(os.path.join(ADB_DIR, f), f)
        if os.path.exists(OLD_APKM):
            with zipfile.ZipFile(OLD_APKM, "r") as zold:
                for meta in ("info.json", "icon.png", "APKM_installer.url"):
                    if meta in zold.namelist():
                        zout.writestr(meta, zold.read(meta))
    print(f"Packaged {OUT_APKM} ({os.path.getsize(OUT_APKM):,} bytes, {len(apks)} APKs)")


def create_github_release(token: str):
    headers = {
        "Authorization": f"Bearer {token}",
        "Accept": "application/vnd.github+json",
        "User-Agent": "tvpatch-release-script",
    }
    payload = json.dumps({
        "tag_name": TAG,
        "target_commitish": "main",
        "name": TITLE,
        "body": NOTES,
        "draft": False,
        "prerelease": False,
    }).encode("utf-8")

    req = urllib.request.Request(
        f"https://api.github.com/repos/{REPO}/releases",
        data=payload,
        headers={**headers, "Content-Type": "application/json"},
        method="POST",
    )
    try:
        with urllib.request.urlopen(req) as resp:
            rel = json.loads(resp.read().decode("utf-8"))
    except urllib.error.HTTPError as e:
        print("Release API error:", e.code, e.read().decode("utf-8", errors="replace"))
        sys.exit(1)

    upload_url = rel["upload_url"].split("{")[0] + f"?name={os.path.basename(OUT_APKM)}"
    with open(OUT_APKM, "rb") as fh:
        data = fh.read()

    up_req = urllib.request.Request(
        upload_url,
        data=data,
        headers={**headers, "Content-Type": "application/octet-stream"},
        method="POST",
    )
    with urllib.request.urlopen(up_req) as resp:
        asset = json.loads(resp.read().decode("utf-8"))
    print("Release published:", rel["html_url"])
    print("Asset uploaded:", asset["browser_download_url"])


if __name__ == "__main__":
    package_apkm()
    if "--pack-only" in sys.argv:
        sys.exit(0)
    token = os.environ.get("GITHUB_TOKEN", "").strip()
    if not token:
        print("Set GITHUB_TOKEN env var to publish the GitHub release.")
        sys.exit(2)
    create_github_release(token)
