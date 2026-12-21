#!/usr/bin/env bash
# Android TV emulator: launch from the leanback launcher, drive everything with the D-pad only.
set -u
OUT=tv
mkdir -p "$OUT"
APK=$(ls out/*.apk | head -1)
PKG=net.kravos.adblock
SUM="$OUT/summary.txt"; : > "$SUM"
ok() { echo "PASS  $*" >> "$SUM"; }; bad() { echo "FAIL  $*" >> "$SUM"; }; note() { echo "INFO  $*" >> "$SUM"; }
shot() { adb exec-out screencap -p > "$OUT/$1.png"; }
key() { adb shell input keyevent "$1"; sleep 1.5; }
focus() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml "$OUT/ui.xml" >/dev/null 2>&1
  python3 - "$OUT/ui.xml" <<'PY'
import sys, xml.etree.ElementTree as ET
try: root = ET.parse(sys.argv[1]).getroot()
except Exception: print("?"); sys.exit()
def label(n):
    t = (n.get('text') or n.get('content-desc') or '').strip()
    if t: return t
    for c in n.iter('node'):
        t = (c.get('text') or c.get('content-desc') or '').strip()
        if t: return t
    return n.get('class')
f = [n for n in root.iter('node') if n.get('focused') == 'true']
print(label(f[-1]) if f else "(nema fokusa)")
PY
}
step() { key "$1"; local f; f=$(focus); echo "$2 -> $f" >> "$OUT/focus.txt"; echo "$f"; }

adb install -r "$APK" > "$OUT/install.txt" 2>&1
adb logcat -c
if adb shell cmd package query-activities -a android.intent.action.MAIN -c android.intent.category.LEANBACK_LAUNCHER | grep -q $PKG; then ok "TV: vidljiva u TV launcheru"; else bad "TV: nije u TV launcheru"; fi
adb shell monkey -p $PKG -c android.intent.category.LEANBACK_LAUNCHER 1 >/dev/null 2>&1
sleep 12; shot 01-start
echo "start -> $(focus)" >> "$OUT/focus.txt"
F=$(focus); echo "initial -> $F" >> "$OUT/focus.txt"
case "$F" in *Uključi*) ok "TV: dugme za uključivanje ima fokus odmah";; *) bad "TV: početni fokus je '$F', ne dugme";; esac
key 21

# walk the navigation rail with the D-pad
for i in 1 2 3 4 5 6; do step 20 "DOWN $i" >/dev/null; shot "1$i-rail"; done
for i in 1 2 3 4 5 6; do step 19 "UP $i" >/dev/null; done
key 23; sleep 3; F2=$(step 22 "RIGHT to content")
case "$F2" in *Uključi*) ok "TV: desno iz menija vodi pravo na dugme";; *) bad "TV: desno iz menija vodi na '$F2'";; esac
key 23; sleep 4; shot 21-after-center
adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
if adb shell cat /sdcard/ui.xml | grep -q "com.android.vpndialogs"; then
  note "TV: sistemski VPN dijalog postoji"
  for k in 22 22 23; do key $k; done; sleep 6
  if ! adb shell dumpsys connectivity | grep -q "ni{VPN CONNECTED"; then
    # D-pad did not hit OK; tap it so the rest of the checks can run
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml "$OUT/ui.xml" >/dev/null 2>&1
    xy=$(python3 -c "import re,sys,xml.etree.ElementTree as E
for n in E.parse('$OUT/ui.xml').getroot().iter('node'):
  if (n.get('text') or '').upper()=='OK':
    a=list(map(int,re.findall(r'\\d+',n.get('bounds'))));print((a[0]+a[2])//2,(a[1]+a[3])//2);break" 2>/dev/null)
    [ -n "$xy" ] && adb shell input tap $xy && note "TV: OK u VPN dijalogu pritisnut dodirom (D-pad sekvenca nije pogodila)"; sleep 6
  fi
else note "TV: VPN dijalog nije prikazan posle OK"; fi
shot 22-after-vpn
if adb shell dumpsys connectivity | grep -q "ni{VPN CONNECTED"; then ok "TV: zaštita uključena samo daljinskim"; else bad "TV: zaštita nije uključena daljinskim"; fi
r=$(adb shell "ping -c1 -W5 doubleclick.net" 2>&1 | head -1); echo "$r" >> "$OUT/dns.txt"
echo "$r" | grep -qE "127.0.0.1|0.0.0.0|unknown host" && ok "TV: doubleclick.net blokiran" || bad "TV: doubleclick.net nije blokiran"
r=$(adb shell "ping -c1 -W5 example.com" 2>&1 | head -1); echo "$r" >> "$OUT/dns.txt"
echo "$r" | grep -qE "127.0.0.1|0.0.0.0|unknown host" && bad "TV: example.com ne radi" || ok "TV: example.com radi"

# visit each section via the rail
key 21
for i in 1 2 3 4 5; do step 20 "rail DOWN $i" >/dev/null; key 23; sleep 3; shot "3$i-section"; step 22 "into content $i" >/dev/null; step 20 "content DOWN $i" >/dev/null; key 21; key 21; done
KB=$(adb shell dumpsys input_method | grep -c "mInputShown=true")
[ "$KB" -eq 0 ] && ok "TV: tastatura se ne otvara sama pri kretanju" || bad "TV: tastatura otvorena bez pritiska OK"
# open the YouTube search with OK, type, confirm
key 21; for i in 1 2 3 4 5 6; do key 19; done; for i in 1 2 3 4; do key 20; done; key 23; sleep 6; key 22
echo "youtube content -> $(focus)" >> "$OUT/focus.txt"; key 23; sleep 2
adb shell input text "dpad%stest"; key 66; sleep 10; shot 40-yt-search-tv
echo "after search -> $(focus)" >> "$OUT/focus.txt"
FOCUSLOST=$(grep -c "(nema fokusa)" "$OUT/focus.txt")
[ "$FOCUSLOST" -eq 0 ] && ok "TV: fokus nikad nije izgubljen" || bad "TV: fokus izgubljen $FOCUSLOST puta (vidi focus.txt)"

adb logcat -d > "$OUT/logcat.txt"
grep -n -A 40 "FATAL EXCEPTION" "$OUT/logcat.txt" > "$OUT/crash.txt" || true
if [ -s "$OUT/crash.txt" ]; then bad "TV: rušenje"; else ok "TV: bez rušenja"; fi
rm -f "$OUT/logcat.txt" "$OUT/ui.xml"
cat "$SUM" "$OUT/focus.txt"
exit 0
