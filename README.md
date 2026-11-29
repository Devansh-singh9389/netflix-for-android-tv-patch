# Netflix for Uncertified Android TV — D-Pad, Left Rail & TV UI Patch

[![License: MIT](https://img.shields.io/badge/License-MIT-red.svg)](LICENSE)
[![Platform](https://img.shields.io/badge/Platform-Android%20TV%20%7C%20Widevine%20L3-blue.svg)]()
[![Target](https://img.shields.io/badge/Target-com.netflix.mediaclient%209.94.0-E50914.svg)]()

A lightweight, root-free **D-Pad & Android TV UI patch** for the mobile Netflix APK (`com.netflix.mediaclient`) designed for **uncertified Android TV boxes, projectors, and Widevine L3 devices** where the official Netflix TV app refuses to run or lacks remote control support.

---

## Why This Exists

Most uncertified Android TV boxes and budget projectors cannot run the official Netflix for Android TV app, forcing users to sideload the mobile APK—which requires a mouse/air-mouse and locks to portrait mode. This project injects a native Java/Smali **Hybrid Virtual-Focus & TV Navigation Engine** directly into the mobile APK so it works smoothly with a standard TV remote.

---

## Screenshots

| Profile Picker | Left TV Navigation Rail |
| :---: | :---: |
| ![Profile Picker](docs/screenshots/profile.png) | ![Left TV Navigation Rail](docs/screenshots/nav.png) |

| Home Feed | Home Feed (Rows) |
| :---: | :---: |
| ![Home Feed](docs/screenshots/home.png) | ![Home Feed Rows](docs/screenshots/home1.png) |

| Home Feed (Scroll) | Hero / Details |
| :---: | :---: |
| ![Home Feed Scroll](docs/screenshots/home2.png) | ![Hero & Details](docs/screenshots/main.png) |

| Search | Clips |
| :---: | :---: |
| ![Search](docs/screenshots/search.png) | ![Clips](docs/screenshots/clip.png) |

| Downloads | App Settings |
| :---: | :---: |
| ![Downloads](docs/screenshots/downloads.png) | ![App Settings](docs/screenshots/app_setting.png) |

---

## Key Features

| Feature | Description |
| :--- | :--- |
| **Hybrid Virtual-Focus Engine** | Traverses both Jetpack Compose (`AndroidComposeView`) and native Android `View`/`RecyclerView` hierarchies without triggering outer container scroll jumps. |
| **Collapsible Left TV Navigation Rail** | Replaces the mobile bottom tab bar with a Netflix-style Left Rail (`Home`, `Clips`, `Search`, `Downloads`, `My Netflix`). |
| **TV Card Scaling (`1.5x` / `240dpi`)** | Scales `1280×720` `mdpi` TV displays to `240dpi` so Home rows render ~4 large, couch-readable cards per row instead of 18–25 tiny mobile cards. |
| **Continue Watching Controls** | **Short-press `OK`** plays immediately; **Long-press `OK` (`450ms`)** opens the `3-dot` options menu. |
| **Details Page Optimization** | Auto-focuses `Play / Resume` on open, skips non-actionable metadata/cast text, and scrolls up cleanly from Suggestions before reaching the Back button. |
| **Landscape & Leanback Support** | Unlocks portrait-locked activities to `sensorLandscape` and adds `LEANBACK_LAUNCHER` for Android TV home screens. |
| **Data-Safe In-Place Updates** | Installs via `pm install -r -d -p` so your logged-in Netflix account and profiles are preserved across updates. |

---

## Remote Control Guide

- **D-Pad Left / Right / Up / Down:** Navigate cards, rows, and top header chips (`Shows`, `Movies`, `New & Hot`, `Categories`, `Downloads`, `Notifications`).
- **D-Pad Left (at left edge) or `MENU` / `GUIDE`:** Open the Left TV Navigation Rail.
- **`BACK` or D-Pad Right (in Rail):** Close the Rail and restore focus to your previous card.
- **Continue Watching:**
  - **Short-press `OK` / `ENTER`:** Play title.
  - **Long-press `OK` / `ENTER` (`450ms`):** Open `3-dot` options menu.
- **Video Player:** `OK` / `DPAD_CENTER` toggles Play/Pause.

---

## Project Structure

- `tv_bridge/` — Java 11 TV navigation, focus overlay, and Left Rail sources (`TvDpadController.java`, `TvNavRailController.java`, `TvFocusOverlayView.java`).
- `scripts/` — Build, APK signing, and ADB deployment scripts.
- `native/` — Native helper library (`libtvpatch.so`).
- `docs/` — Documentation and screenshots.

---

## License

This project is licensed under the [MIT License](LICENSE).
