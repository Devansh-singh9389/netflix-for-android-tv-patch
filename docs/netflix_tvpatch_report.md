# Netflix TV Patch — Complete Technical Report & Build Guide

> [!NOTE]
> **Status:** Verified working standalone on Android TV (`10.174.191.205:5555`, Android 8.1 / SDK 28, `armeabi-v7a`).
> Netflix stays alive (`PID 9275`) with **no PC, no ADB, and no `frida-server` running in the background**.

---

## 1. Do You Need Anything Running in the Background?

**No.** Everything is self-contained inside the installed Netflix APKs on your TV:
- `frida-server` was killed (`killall frida-server`) and removed from `/data/local/tmp/frida-server` before/after testing.
- `libtvpatch.so` is packaged directly inside `split_config.armeabi_v7a.apk` (`lib/armeabi-v7a/libtvpatch.so`) and loaded automatically by the app at startup (`TvDpadController.initNative()`).
- You can disconnect your PC, reboot the TV, and open Netflix normally from the TV launcher.

---

## 2. Root Cause Analysis (What Was Happening)

1. **DexGuard Anti-Tamper Self-Kill:**
   - Re-signing the Netflix APK triggers DexGuard's integrity check.
   - At runtime, `o.dWc.<clinit>` decrypts 5 hidden DEX payloads (`.fmKa`, `.SbSoFm`, `.xbTEf`, `.ryCfuj`, `.AABZh`) using the native method `o.kET$a.e(int, int)` inside `libedfc.so`.
   - A scheduled task (`o.hnJ.run()`) inside the runtime-decrypted DEX calls `o.hnD.a()` -> `android.os.Process.killProcess(myPid())` -> `android.os.Process.sendSignal(pid, 9)` (`SIGKILL`), silently terminating the app seconds after launch.
2. **Why Static Smali-Only Patching Wasn't Enough:**
   - Because `o.hnJ` and `o.hnD` live inside runtime-decrypted DEX files, they do not exist in `smali*/` on disk.
   - Patching `libedfc.so` (`JNI_OnLoad`) or stubbing `o.egu` breaks `o.kET$a.e(int, int)` and causes an `UnsatisfiedLinkError` crash during app startup.
3. **Why `libtvpatch.so` Needed Specific ELF Headers:**
   - The TV's Android linker rejected minimal hand-crafted ELF shared libraries until we included:
     - `e_shentsize = 40`
     - Valid `.shstrtab` (`e_shstrndx < e_shnum`)
     - `SHT_DYNAMIC` section header with `sh_link` pointing to a `SHT_STRTAB` (`.dynstr`) section header.

---

## 3. Summary of Applied Patches

### A. Native Hook (`libtvpatch.so`)
- **Builder:** [`build_libtvpatch.py`](file:///C:/Users/Nitro/.gemini/antigravity/brain/71206295-71c6-48a8-ba07-4c9c5c403877/scratch/build_libtvpatch.py)
- **Output:** [`libtvpatch.so`](file:///C:/Users/Nitro/.gemini/antigravity/brain/71206295-71c6-48a8-ba07-4c9c5c403877/scratch/libtvpatch.so) (8,192 bytes, ARM32 ELF32)
- **Behavior:** `JNI_OnLoad` calls `RegisterNatives` on `android/os/Process` to replace `sendSignal(II)V`. When `sig == 9` (`SIGKILL`), the native hook returns immediately (`BXEQ LR`), swallowing the self-kill signal while forwarding all other signals to `libc.so`'s `kill`.

### B. Java/Smali Bridge (`tv_bridge` -> `smali_classes7`)
- **Source:** [`TvDpadController.java`](file:///C:/Users/Nitro/.gemini/antigravity/brain/71206295-71c6-48a8-ba07-4c9c5c403877/scratch/tv_bridge/src/com/netflix/tvpatch/TvDpadController.java)
- Added `initNative()` (calls `System.loadLibrary("tvpatch")` and logs `I/TvPatch: libtvpatch.so loaded OK`), `logKillBlocked()`, and `logBgStatus(Object)`.

### C. Decompiled APK Smali & Resource Patches (`base.apk-decompiled`)
- `smali/o/hnN.smali`: Calls `TvDpadController.initNative()` in `onCreate()` right after `super.onCreate()`.
- `smali/o/kdW.smali`: Replaced `Process.killProcess(I)` with `TvDpadController.logKillBlocked()`.
- `smali_classes6/o/dXn.1.smali`, `o/dXJ$1.smali`, `o/dXO$4.smali`: Stubbed DexGuard integrity checker `run()` methods with `return-void`.
- `smali/o/egu.smali` & `libedfc.so`: Kept **unmodified** so DexGuard's runtime DEX decryption continues to work without `UnsatisfiedLinkError`.
- `res/drawable/APKTOOL_RENAMED_0x7f08579a.xml` & 61 `@null` drawables (including `APKTOOL_RENAMED_0x7f085247.xml`): Fixed `android:drawable="@null"` / `android:src="@null"` artifacts via [`fix_drawables.py`](file:///C:/Users/Nitro/.gemini/antigravity/brain/71206295-71c6-48a8-ba07-4c9c5c403877/scratch/fix_drawables.py) to prevent `XmlPullParserException` / `InflateException` crashes after login.

---

## 4. How to Rebuild & Install in the Future

### Prerequisites
- **Java JDK 11+** (`javac`, `java`)
- **Python 3**
- **Android SDK Build Tools 36.0.0** (`d8.bat`, `zipalign.exe`, `apksigner.bat`) & `android-36\android.jar`
- **Apktool 3.0.3** (`scratch\apktool_3.0.3.jar`)
- **Keystore:** `C:\Code\netflix_patch\tvpatch_release.jks` (alias: `tvpatch`, pass: `netflixtv123`)

### Step 1: Rebuild `libtvpatch.so` (only needed if changing native hook)
```powershell
python "C:\Users\Nitro\.gemini\antigravity\brain\71206295-71c6-48a8-ba07-4c9c5c403877\scratch\build_libtvpatch.py"
```

### Step 2: Build, Pack, Sign, Install & Verify
Run [`test_run.py`](file:///C:/Users/Nitro/.gemini/antigravity/brain/71206295-71c6-48a8-ba07-4c9c5c403877/scratch/test_run.py) from the `base.apk-decompiled` directory:
```powershell
cd "c:\Code\test1\com.netflix.mediaclient_9.94.0_build_2_74898-74898_4arch_7dpi_25lang_17feat_fdb1ca2240b92b9e24d24b775832862c_apkmirror.com\base.apk-decompiled"
adb connect 10.174.191.205
python "C:\Users\Nitro\.gemini\antigravity\brain\71206295-71c6-48a8-ba07-4c9c5c403877\scratch\test_run.py"
```

What [`test_run.py`](file:///C:/Users/Nitro/.gemini/antigravity/brain/71206295-71c6-48a8-ba07-4c9c5c403877/scratch/test_run.py) does:
1. Compiles `tv_bridge` Java files (`javac` -> `d8` -> `apktool d`) into `smali_classes7\com\netflix\tvpatch`.
2. Injects `libtvpatch.so` into `split_config.armeabi_v7a.apk` (`ZIP_STORED`), runs `zipalign -P 16 -f 4`, and signs with `apksigner`.
3. Rebuilds `base.apk` via `apktool b`, runs `zipalign -P 16 -f 4`, and signs with `apksigner`.
4. Uninstalls any existing `com.netflix.mediaclient` and runs `adb install-multiple` on all 8 APKs in `scratch\adb_splits\`.
5. Launches `com.netflix.mediaclient/.ui.launch.UIWebViewActivity` and checks `pidof` at +8s, +16s, +24s plus `logcat`.

> [!TIP]
> **Pre-built signed APKs** are already saved in `C:\Users\Nitro\.gemini\antigravity\brain\71206295-71c6-48a8-ba07-4c9c5c403877\scratch\adb_splits\`. If you only want to reinstall on a TV without rebuilding:
> ```powershell
> adb connect 10.174.191.205
> adb -s 10.174.191.205:5555 uninstall com.netflix.mediaclient
> adb -s 10.174.191.205:5555 install-multiple (Get-ChildItem "C:\Users\Nitro\.gemini\antigravity\brain\71206295-71c6-48a8-ba07-4c9c5c403877\scratch\adb_splits\*.apk").FullName
> ```

---

## 5. Key Reverse-Engineering Takeaways (`/reverse-engineer-anything`)

1. **Runtime-Decrypted Code Cannot Be Patched Statically:**
   - When DexGuard/packers decrypt DEX payloads in memory via JNI (`libedfc.so`), static smali searches won't find the killer classes (`o.hnJ`, `o.hnD`). Runtime instrumentation (like Frida stack tracing on `Process.killProcess`) is essential to pinpoint the exact caller, and hooking the shared runtime sink (`android.os.Process.sendSignal` via JNI `RegisterNatives`) bypasses all obfuscated/encrypted callers at once.
2. **Don't Break the Packer's Decryption Native Library:**
   - Stubbing `libedfc.so` stops the app from decrypting its own classes, causing `UnsatisfiedLinkError`. Let the packer decrypt normally, and neutralize only the kill mechanism.
3. **Android Linker Strictness on Custom `.so` Files:**
   - Even if `PT_DYNAMIC` is valid, Android's dynamic linker requires valid ELF section headers (`e_shstrndx < e_shnum`, `e_shentsize == 40`, `SHT_DYNAMIC` with `sh_link` -> `SHT_STRTAB`). Testing a minimal `.so` quickly via `LD_PRELOAD=/data/local/tmp/lib.so ls` over ADB catches linker errors in <1 second without rebuilding the full APK.
4. **ADB Over TCP Quirks:**
   - If the local `adb` daemon restarts or the TV reboots (10s+ power cycle), TCP connections are dropped. Always run `adb connect <TV_IP>` right before `adb -s <TV_IP>:5555 ...`, and always `adb uninstall` before `adb install-multiple` for split APKs.
