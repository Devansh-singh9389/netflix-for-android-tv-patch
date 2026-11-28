# Netflix Sideloader for Android TV (`sideloader-netflix-for-android-tv`)

A custom **Android TV-ready** Netflix sideloading toolkit (`com.netflix.mediaclient` `9.94.0`, `armeabi-v7a`, Android 8.1+ / SDK 28+) that transforms the standard mobile/tablet Netflix APK into a **D-pad-first, standalone TV experience**—with **no PC, no mouse, and no background server** required.

---

## Why This Is Much Better Than Standard Netflix Sideloading

Standard sideloading of the mobile Netflix APK on Android TV boxes/TVs suffers from major usability and stability issues. Here is how this project solves every one of them:

| Feature | Standard Mobile Sideload | This Project (`tvpatch`) |
| :--- | :--- | :--- |
| **TV Remote (D-Pad) Navigation** | Broken or unusable; requires a USB mouse / air-mouse to click cards, carousels, and menus. | **Full in-process D-pad engine** (`TvDpadController`) traversing both Android Views and Jetpack Compose `SemanticsNode` trees—no Accessibility service needed. |
| **Navigation Bar** | Phone bottom bar (`Home`, `Search`, `New & Hot`, `My Netflix`) is cramped at the bottom and unreachable by remote. | **Netflix TV Left Navigation Rail** (`TvNavRailController`) with custom vector icons, Netflix `"N"` header, `64dp` collapsed / `216dp` expanded drawer, backdrop scrim, and direct **Downloads** shortcut. |
| **Top Bar & Downloads** | Top-right `Downloads`, `Notifications`, and category chips (`Shows`, `Movies`, `Categories`) are unreachable or clipped. | **Unified focus graph** (`0x7f0b07b7` + `0x7f0b0040`) with `64dp` left clearance so `DPAD_UP` and `DPAD_LEFT`/`RIGHT` reach every top-bar button cleanly. |
| **Focus Visibility** | No focus highlight on Compose poster cards—you can't tell what is selected. | **Animated Netflix TV Focus Ring & HUD** (`TvFocusOverlayView`) with white + `#E50914` glow and a floating bottom Focus Title pill. |
| **Details / Info Screens** | Forced into a narrow `550dp` centered phone column with huge black sidebars. | **Widescreen TV layout** (`1080dp` via `res/values-sw600dp/dimens.xml`) for trailers, `Play`/`Download` buttons, and synopses. |
| **Re-Signed APK Self-Kill** | Modifying & re-signing the APK triggers DexGuard anti-tamper `SIGKILL` (`Process.killProcess`), crashing seconds after launch. | **Standalone native hook** (`libtvpatch.so`, 8 KB ARM32 ELF32) intercepts `android.os.Process.sendSignal(pid, 9)` via JNI `RegisterNatives`—runs **100% standalone** on the TV. |
| **Apktool Resource Crashes** | Rebuilt APKs crash after login with `XmlPullParserException` on `@null` drawables. | **Automated drawable repair** (`fix_drawables.py`) fixes all 61 `@null` XML artifacts. |
| **Preserving Login Data** | Reinstalling often requires uninstalling first, wiping your account and profiles. | **Zero-data-loss updates** via `adb install-multiple -r -d -p` signed with a consistent keystore. |

---

## Project Structure

- `tv_bridge/` — Java 11 TV UI & D-pad bridge (`TvDpadController.java`, `TvNavRailController.java`, `TvFocusOverlayView.java`) plus compile-time Compose/Netflix stubs (`stubs/`).
- `native/build_libtvpatch.py` — Pure-Python ARM32 ELF32 shared library builder generating `libtvpatch.so` (hooks `android.os.Process.sendSignal` via `JNI_OnLoad` + `RegisterNatives`).
- `scripts/fix_drawables.py` — Repairs `@null` drawable XMLs in `res/drawable*` after `apktool d`.
- `scripts/test_run.py` — Compiles `tv_bridge` (`javac` -> `d8` -> `apktool d`), packs `libtvpatch.so` into `split_config.armeabi_v7a.apk`, rebuilds `base.apk`, aligns (`zipalign -P 16 -f 4`), and signs (`apksigner`). Supports `--build-only`.
- `scripts/update_tv.py` — Installs `base.apk` in-place over ADB (`install-multiple -r -d -p com.netflix.mediaclient`) **without clearing app data**, then launches and checks `pidof` / `logcat`.
- `docs/netflix_tvpatch_report.md` — Full technical report, smali hook locations, and reverse-engineering notes.
- `docs/blueprint_home_nav.png` & `docs/blueprint_details_widescreen.png` — Visual UI & navigation blueprints.

---

## Quick Build & Update

### Prerequisites
- Python 3, Java JDK 11+, Android SDK Build Tools (`d8`, `zipalign`, `apksigner`), `apktool_3.0.3.jar`
- Decompiled `base.apk-decompiled` + split APKs from Netflix `9.94.0` (`armeabi-v7a`)

### Build & Install In-Place (Preserves Login Data)
```powershell
cd <path-to>\base.apk-decompiled
adb connect <TV_IP>
python scripts\test_run.py --build-only
python scripts\update_tv.py
```

---

## Disclaimer
For educational and personal accessibility/compatibility research on devices you own.
