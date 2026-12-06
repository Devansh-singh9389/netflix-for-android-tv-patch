import subprocess, shutil, os, time, zipfile, re

SCRATCH = r'C:\Users\Nitro\.gemini\antigravity\brain\071a731e-8a1f-4fb1-a580-2a17bda67fa1\scratch'
TV_BRIDGE = os.path.abspath(os.path.join(os.path.dirname(__file__), '..', 'tv_bridge'))
ANDROID_JAR = r'C:\Users\Nitro\AppData\Local\Android\Sdk\platforms\android-36\android.jar'
D8 = r'C:\Users\Nitro\AppData\Local\Android\Sdk\build-tools\36.0.0\d8.bat'
APKTOOL = os.path.join(SCRATCH, 'apktool_3.0.3.jar')
ZIPALIGN = r'C:\Users\Nitro\AppData\Local\Android\Sdk\build-tools\36.0.0\zipalign.exe'
APKSIGNER = r'C:\Users\Nitro\AppData\Local\Android\Sdk\build-tools\36.0.0\apksigner.bat'
KEYSTORE = r'C:\Code\netflix_patch\tvpatch_release.jks'
ADB_DIR = os.path.join(SCRATCH, 'adb_splits')
LIBTVPATCH = os.path.join(SCRATCH, 'libtvpatch.so')
dev = '10.174.191.205:5555'

# 1. Compile tv_bridge smali (always — tv_bridge source is small, fast)
import sys
cls_dir = os.path.join(TV_BRIDGE, 'build_classes')
shutil.rmtree(cls_dir, ignore_errors=True)
os.makedirs(cls_dir)
java_files = []
for sub in ('stubs', 'src'):
    for root, _, files in os.walk(os.path.join(TV_BRIDGE, sub)):
        for f in files:
            if f.endswith('.java'):
                java_files.append(os.path.join(root, f))
subprocess.check_call(['javac', '--release', '11', '-encoding', 'UTF-8', '-cp', ANDROID_JAR, '-d', cls_dir] + java_files)
dex_dir = os.path.join(TV_BRIDGE, 'build_dex')
shutil.rmtree(dex_dir, ignore_errors=True)
os.makedirs(dex_dir)
tv_classes = [os.path.join(cls_dir, 'com', 'netflix', 'tvpatch', f)
              for f in os.listdir(os.path.join(cls_dir, 'com', 'netflix', 'tvpatch'))
              if f.endswith('.class')]
subprocess.check_call([D8, '--min-api', '28', '--output', dex_dir] + tv_classes)
tv_apk = os.path.join(dex_dir, 'tvpatch.apk')
with zipfile.ZipFile(tv_apk, 'w') as zf:
    zf.write(os.path.join(dex_dir, 'classes.dex'), 'classes.dex')
bak_dir = os.path.join(TV_BRIDGE, 'baksmali_out')
shutil.rmtree(bak_dir, ignore_errors=True)
subprocess.check_call(['java', '-jar', APKTOOL, 'd', '-f', '-r', '-o', bak_dir, tv_apk])
dst = os.path.join(os.getcwd(), 'smali_classes7', 'com', 'netflix', 'tvpatch')
shutil.rmtree(dst, ignore_errors=True)
shutil.copytree(os.path.join(bak_dir, 'smali', 'com', 'netflix', 'tvpatch'), dst)

# 2. Pack libtvpatch.so into split_config.armeabi_v7a.apk (ZIP_STORED)
orig_split = os.path.join(os.path.abspath('..'), 'split_config.armeabi_v7a.apk')
tmp_split = os.path.join(SCRATCH, 'apkm_stage', 'split_arm_patched.apk')
aligned_split = os.path.join(SCRATCH, 'apkm_stage', 'split_arm_aligned.apk')
dst_split = os.path.join(ADB_DIR, 'split_config.armeabi_v7a.apk')
SIG_RX = re.compile(r'^META-INF/(?:MANIFEST\.MF|[^/]+\.(?:SF|RSA|DSA|EC)|STAMP[^/]*)$', re.I)

with zipfile.ZipFile(orig_split, 'r') as zin, zipfile.ZipFile(tmp_split, 'w') as zout:
    for info in zin.infolist():
        if SIG_RX.match(info.filename) or info.filename == 'lib/armeabi-v7a/libtvpatch.so':
            continue
        data = zin.read(info.filename)
        zi = zipfile.ZipInfo(info.filename, date_time=info.date_time)
        zi.compress_type = info.compress_type
        zi.external_attr = info.external_attr
        zi.create_system = info.create_system
        zout.writestr(zi, data)
    zi = zipfile.ZipInfo('lib/armeabi-v7a/libtvpatch.so')
    zi.compress_type = zipfile.ZIP_STORED
    zi.external_attr = 0o100755 << 16
    with open(LIBTVPATCH, 'rb') as fh:
        zout.writestr(zi, fh.read())

subprocess.check_call([ZIPALIGN, '-P', '16', '-f', '4', tmp_split, aligned_split])
shutil.copyfile(aligned_split, dst_split)
subprocess.check_call([APKSIGNER, 'sign', '--ks', KEYSTORE, '--ks-key-alias', 'tvpatch', '--ks-pass', 'pass:netflixtv123', '--key-pass', 'pass:netflixtv123', dst_split])

# 3. Rebuild & sign base.apk
unsigned_apk = os.path.join(SCRATCH, 'apkm_stage', 'base_unsigned.apk')
aligned_apk = os.path.join(SCRATCH, 'apkm_stage', 'base_aligned.apk')
base_apk = os.path.join(ADB_DIR, 'base.apk')
subprocess.check_call(['java', '-jar', APKTOOL, 'b', '-o', unsigned_apk, '.'])
subprocess.check_call([ZIPALIGN, '-P', '16', '-f', '4', unsigned_apk, aligned_apk])
shutil.copyfile(aligned_apk, base_apk)
subprocess.check_call([APKSIGNER, 'sign', '--ks', KEYSTORE, '--ks-key-alias', 'tvpatch', '--ks-pass', 'pass:netflixtv123', '--key-pass', 'pass:netflixtv123', base_apk])

if '--build-only' in sys.argv:
    print('BUILD-ONLY COMPLETE:', base_apk, dst_split)
    sys.exit(0)

# 4. Connect ADB, kill frida-server & update in-place (preserving user data unless --clean)
subprocess.check_call(['adb', 'connect', '10.174.191.205'])
subprocess.run(['adb', '-s', dev, 'shell', 'su 0 killall frida-server'])
if '--clean' in sys.argv:
    subprocess.run(['adb', '-s', dev, 'uninstall', 'com.netflix.mediaclient'])
apks = [os.path.join(ADB_DIR, f) for f in sorted(os.listdir(ADB_DIR)) if f.endswith('.apk')]
subprocess.check_call(['adb', '-s', dev, 'install-multiple', '-r', '-d'] + apks)

# 5. Launch standalone (NO Frida!) & check
subprocess.run(['adb', '-s', dev, 'logcat', '-c'])
subprocess.check_call(['adb', '-s', dev, 'shell', 'am', 'start', '-n', 'com.netflix.mediaclient/.ui.launch.UIWebViewActivity'])
for t in (8, 8, 8):
    time.sleep(t)
    p = subprocess.run(['adb', '-s', dev, 'shell', 'pidof', 'com.netflix.mediaclient'], capture_output=True, text=True)
    print(f'pidof (+{t}s):', p.stdout.strip() or 'DEAD')

w = subprocess.run(['adb', '-s', dev, 'shell', 'dumpsys window windows'], capture_output=True, text=True)
for line in w.stdout.splitlines():
    if 'mCurrentFocus' in line or 'mFocusedApp' in line:
        print('WINDOW:', line.strip())
r = subprocess.run(['adb', '-s', dev, 'logcat', '-d', '-v', 'time', '-s', 'TvPatch:*', 'AndroidRuntime:E', 'Process:I'], capture_output=True, text=True)
print('LOGCAT:\n', r.stdout[-2500:])
