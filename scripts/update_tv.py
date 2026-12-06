import subprocess, os, time, sys

ADB_DIR = r'C:\Users\Nitro\.gemini\antigravity\brain\071a731e-8a1f-4fb1-a580-2a17bda67fa1\scratch\adb_splits'
dev = '10.174.191.205:5555'

def run(cmd, check=True):
    print('RUN:', ' '.join(cmd), flush=True)
    return subprocess.run(cmd, check=check)

run(['adb', 'connect', '10.174.191.205'])
run(['adb', '-s', dev, 'shell', 'am', 'force-stop', 'com.netflix.mediaclient'], check=False)

base_apk = os.path.join(ADB_DIR, 'base.apk')
print('Trying partial in-place update (-p com.netflix.mediaclient base.apk) to preserve all data...', flush=True)
r = subprocess.run(['adb', '-s', dev, 'install-multiple', '-r', '-d', '-p', 'com.netflix.mediaclient', base_apk],
                   capture_output=True, text=True)
print('Partial result:', r.returncode, r.stdout.strip(), r.stderr.strip(), flush=True)
if r.returncode != 0:
    apks = [os.path.join(ADB_DIR, f) for f in sorted(os.listdir(ADB_DIR)) if f.endswith('.apk')]
    print('Falling back to full in-place install-multiple -r -d (NO uninstall)...', flush=True)
    run(['adb', '-s', dev, 'install-multiple', '-r', '-d'] + apks)

run(['adb', '-s', dev, 'logcat', '-c'], check=False)
run(['adb', '-s', dev, 'shell', 'am', 'start', '-n', 'com.netflix.mediaclient/.ui.launch.UIWebViewActivity'])

for i, t in enumerate((8, 8, 8), 1):
    time.sleep(t)
    p = subprocess.run(['adb', '-s', dev, 'shell', 'pidof', 'com.netflix.mediaclient'], capture_output=True, text=True)
    print(f'pidof (+{i*8}s):', p.stdout.strip() or 'DEAD', flush=True)

w = subprocess.run(['adb', '-s', dev, 'shell', 'dumpsys', 'window', 'windows'], capture_output=True, text=True)
for line in w.stdout.splitlines():
    if 'mCurrentFocus' in line or 'mFocusedApp' in line:
        print('WINDOW:', line.strip(), flush=True)

lg = subprocess.run(['adb', '-s', dev, 'logcat', '-d', '-v', 'time', '-s', 'TvPatch:*', 'AndroidRuntime:E', 'Process:I'],
                    capture_output=True, text=True)
print('LOGCAT:\n', lg.stdout[-3000:], flush=True)
