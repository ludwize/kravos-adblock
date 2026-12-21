#!/usr/bin/env bash
# Installs the APK on the emulator, turns the shield on, checks DNS blocking and walks the main screens.
set -u
OUT=smoke
mkdir -p "$OUT"
APK=$(ls out/*.apk | head -1)
PKG=net.kravos.adblock

adb install -r "$APK" > "$OUT/install.txt" 2>&1
adb logcat -c
adb shell am start -W -n $PKG/.ui.MainActivity > "$OUT/start.txt" 2>&1
sleep 12

shot() { adb exec-out screencap -p > "$OUT/$1.png"; echo "shot $1" >> "$OUT/steps.txt"; }
dump() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml "$OUT/ui.xml" >/dev/null 2>&1; }

tap_text() {
  dump
  python3 - "$1" "${2:-0}" "$OUT/ui.xml" <<'PY' > "$OUT/tap.txt"
import re, sys, xml.etree.ElementTree as ET
want, idx, path = sys.argv[1], int(sys.argv[2]), sys.argv[3]
try:
    root = ET.parse(path).getroot()
except Exception:
    sys.exit(0)
hits = []
for n in root.iter('node'):
    if n.get('text') == want or n.get('content-desc') == want:
        x1, y1, x2, y2 = map(int, re.findall(r'\d+', n.get('bounds')))
        hits.append(((x1 + x2) // 2, (y1 + y2) // 2))
if len(hits) > idx:
    print(*hits[idx])
PY
  if [ -s "$OUT/tap.txt" ]; then adb shell input tap $(cat "$OUT/tap.txt"); echo "tapped $1" >> "$OUT/steps.txt"; else echo "not found: $1" >> "$OUT/steps.txt"; fi
  sleep 3
}

SIZE=$(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1)
W=${SIZE%x*}; H=${SIZE#*x}
scroll() { adb shell input swipe $((W / 2)) $((H * 3 / 4)) $((W / 2)) $((H / 4)) 400; sleep 2; }

shot 01-home-off
tap_text "Allow"                      # notification permission (API 33+)
tap_text "Uključi/isključi"           # power button
sleep 3
shot 02-vpn-dialog
tap_text "OK"                         # system VPN consent
sleep 8
shot 03-home-on

# DNS checks through the VPN
adb shell "ping -c 1 -W 4 doubleclick.net" > "$OUT/ping-blocked.txt" 2>&1
adb shell "ping -c 1 -W 4 pagead2.googlesyndication.com" >> "$OUT/ping-blocked.txt" 2>&1
adb shell "ping -c 1 -W 6 example.com" > "$OUT/ping-allowed.txt" 2>&1
adb shell "ping -c 1 -W 6 github.com" >> "$OUT/ping-allowed.txt" 2>&1
sleep 3
adb shell dumpsys connectivity 2>/dev/null | grep -iE "VPN|Dns" | head -20 > "$OUT/connectivity.txt"
shot 04-home-after-dns
scroll; shot 05-home-scroll

tap_text "Dnevnik"; sleep 3; shot 10-log
tap_text "Filteri"; sleep 4; shot 20-filters
tap_text "Ažuriraj"; sleep 45; shot 21-filters-updated
scroll; shot 22-filters-scroll
tap_text "Moja pravila"; sleep 2; shot 23-rules
tap_text "Aplikacije"; sleep 5; shot 30-apps
tap_text "YouTube"; sleep 6; shot 40-youtube
tap_text "Zaštita"; sleep 2
tap_text "Podešavanja"; sleep 3; shot 50-settings
scroll; shot 51-settings-scroll

# blocking after lists were downloaded
adb shell "ping -c 1 -W 4 ads.google.com" > "$OUT/ping-blocked2.txt" 2>&1
adb shell "ping -c 1 -W 4 telemetry.samsung.com" >> "$OUT/ping-blocked2.txt" 2>&1

PID=$(adb shell pidof $PKG | tr -d '\r')
echo "pid=$PID" > "$OUT/status.txt"
adb logcat -d > "$OUT/logcat.txt"
grep -n -A 40 "FATAL EXCEPTION" "$OUT/logcat.txt" > "$OUT/crash.txt" || true
grep -n -E "Stit|AndroidRuntime|net.kravos.adblock|VpnService" "$OUT/logcat.txt" | tail -300 > "$OUT/app-log.txt" || true
if [ -s "$OUT/crash.txt" ]; then echo "CRASH" >> "$OUT/status.txt"; fi
rm -f "$OUT/logcat.txt" "$OUT/ui.xml"
cat "$OUT/status.txt" "$OUT/steps.txt"
exit 0
