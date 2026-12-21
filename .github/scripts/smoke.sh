#!/usr/bin/env bash
# Full functional check on the emulator. Writes screenshots + summary.txt (PASS/FAIL per check).
set -u
OUT=smoke
mkdir -p "$OUT"
APK=$(ls out/*.apk | head -1)
OLD=$(ls old/*.apk 2>/dev/null | head -1)
PKG=net.kravos.adblock
SUM="$OUT/summary.txt"
: > "$SUM"

adb root >/dev/null 2>&1; sleep 3

shot() { adb exec-out screencap -p > "$OUT/$1.png"; echo "shot $1" >> "$OUT/steps.txt"; }
dump() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml "$OUT/ui.xml" >/dev/null 2>&1; }
ok()   { echo "PASS  $*" >> "$SUM"; }
bad()  { echo "FAIL  $*" >> "$SUM"; }
note() { echo "INFO  $*" >> "$SUM"; }

# find a node by exact text/desc (or substring with ~prefix) and tap it
close_dialog() { dump; grep -q 'DNS provajder\|text="Protokol"' "$OUT/ui.xml" && adb shell input keyevent 4 && sleep 1; }
tap_text() {
  dump
  python3 - "$1" "${2:-0}" "$OUT/ui.xml" <<'PY' > "$OUT/tap.txt"
import re, sys, xml.etree.ElementTree as ET
want, idx, path = sys.argv[1], int(sys.argv[2]), sys.argv[3]
sub = want.startswith('~')
if sub: want = want[1:]
try:
    root = ET.parse(path).getroot()
except Exception:
    sys.exit(0)
hits = []
for n in root.iter('node'):
    t, d = n.get('text') or '', n.get('content-desc') or ''
    if (sub and (want in t or want in d)) or (not sub and (t == want or d == want)):
        x1, y1, x2, y2 = map(int, re.findall(r'\d+', n.get('bounds')))
        hits.append(((x1 + x2) // 2, (y1 + y2) // 2))
if len(hits) > idx:
    print(*hits[idx])
PY
  if [ -s "$OUT/tap.txt" ]; then adb shell input tap $(cat "$OUT/tap.txt"); echo "tapped $1" >> "$OUT/steps.txt"; sleep 3; return 0
  else echo "not found: $1" >> "$OUT/steps.txt"; sleep 1; return 1; fi
}
has_text() { dump; grep -q -- "$1" "$OUT/ui.xml"; }
hide_kb() { if adb shell dumpsys input_method | grep -q "mInputShown=true"; then adb shell input keyevent 4; sleep 1; fi; }

SIZE=$(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1)
W=${SIZE%x*}; H=${SIZE#*x}
scroll() { adb shell input swipe $((W / 2)) $((H * 3 / 4)) $((W / 2)) $((H / 4)) 400; sleep 2; }

# resolve a name through the device resolver; prints the address or "none"
resolve() {
  local r; r=$(adb shell "ping -c 1 -W 5 $1" 2>&1 | head -1 | tr -d '\r')
  echo "$1 -> $r" >> "$OUT/dns.txt"
  if echo "$r" | grep -q "unknown host"; then echo none; else echo "$r" | grep -oE '\(([0-9.]+)\)' | tr -d '()' | head -1; fi
}
expect_blocked() { local a; a=$(resolve "$1"); case "$a" in none|0.0.0.0|127.0.0.1) ok "$2: $1 blokiran ($a)";; *) bad "$2: $1 NIJE blokiran ($a)";; esac; }
expect_allowed() { local a; a=$(resolve "$1"); case "$a" in none|0.0.0.0|127.0.0.1|"") bad "$2: $1 se ne razrešava ($a)";; *) ok "$2: $1 radi ($a)";; esac; }
vpn_up() { adb shell dumpsys connectivity 2>/dev/null | grep -q "ni{VPN CONNECTED"; }
version() { adb shell dumpsys package $PKG | grep -oE 'versionCode=[0-9]+' | head -1; }

go_tab() { hide_kb; tap_text "$1" || tap_text "~$1"; sleep 2; }

#################### 1. self-update: install previous release, update from inside the app
adb logcat -c
if [ -n "$OLD" ]; then
  adb install -r "$OLD" > "$OUT/install-old.txt" 2>&1
  V0=$(version); note "instalirana stara verzija $V0"
else
  adb install -r "$APK" > "$OUT/install.txt" 2>&1
  note "nema stare verzije za test samoažuriranja"
fi
adb shell appops set $PKG REQUEST_INSTALL_PACKAGES allow
adb shell am start -W -n $PKG/.ui.MainActivity > "$OUT/start.txt" 2>&1
sleep 10
shot 01-home-off
tap_text "Allow"
tap_text "Uključi/isključi"
sleep 3
shot 02-vpn-dialog
tap_text "OK"
sleep 8
shot 03-home-on
if vpn_up; then ok "VPN se uključuje"; else bad "VPN nije aktivan posle uključivanja"; fi

#################### 2. basic blocking
expect_blocked doubleclick.net "osnovno"
expect_blocked pagead2.googlesyndication.com "osnovno"
expect_allowed example.com "osnovno"
expect_allowed github.com "osnovno"

if [ -n "$OLD" ]; then
  go_tab "Podešavanja"; scroll; scroll; scroll
  for t in 1 2 3; do tap_text "Proveri"; sleep 8; has_text "Preuzmi i instaliraj" && break; sleep 20; done
  shot 06-update-check
  if tap_text "Preuzmi i instaliraj"; then
    sleep 25; shot 07-installer
    tap_text "Update" || tap_text "UPDATE" || tap_text "Install" || tap_text "INSTALL" || tap_text "Ažuriraj"
    sleep 25
    V1=$(version)
    if [ "$V1" != "$V0" ]; then ok "samoažuriranje: $V0 -> $V1"; else bad "samoažuriranje: verzija ostala $V1"; fi
    sleep 10
    if vpn_up; then ok "zaštita se sama vratila posle ažuriranja"; else bad "zaštita nije aktivna posle ažuriranja"; fi
    expect_blocked securepubads.g.doubleclick.net "posle ažuriranja"
  else
    bad "samoažuriranje: nema dugmeta 'Preuzmi i instaliraj'"
  fi
  # make sure the build under test is installed
  adb install -r "$APK" > "$OUT/install.txt" 2>&1
  adb shell am start -W -n $PKG/.ui.MainActivity >/dev/null 2>&1; sleep 8
  vpn_up || { tap_text "Uključi/isključi"; sleep 3; tap_text "OK"; sleep 6; }
fi
note "testirana verzija $(version)"
shot 04-home-after-dns
scroll; shot 05-home-scroll

#################### 3. screens
go_tab "Dnevnik"; shot 10-log
go_tab "Filteri"; shot 20-filters
tap_text "Ažuriraj"; sleep 45; shot 21-filters-updated
scroll; shot 22-filters-scroll
expect_blocked adnxs.com "posle preuzimanja listi"
go_tab "Aplikacije"; sleep 3; shot 30-apps
go_tab "Podešavanja"; shot 50-settings
scroll; shot 51-settings-scroll

#################### 4. pause / resume
go_tab "Zaštita"
if tap_text "Pauza 15 min"; then
  sleep 4; shot 60-paused
  expect_allowed googleadservices.com "pauza (reklame prolaze)"
  tap_text "Nastavi zaštitu"; sleep 4
  expect_blocked adservice.google.com "nastavak posle pauze"
else bad "pauza: dugme nije nađeno"; fi

#################### 5. upstream providers and protocols
go_tab "Podešavanja"
if tap_text "Provajder"; then
  tap_text "Quad9 (malver filter)"; sleep 2
  tap_text "Protokol" && tap_text "DNS over TLS"; sleep 4
  expect_allowed wikipedia.org "Quad9 DoT"
  expect_blocked ad.doubleclick.net "Quad9 DoT"
  tap_text "Protokol" && tap_text "~Obični UDP"; sleep 4
  expect_allowed mozilla.org "Quad9 UDP"
  tap_text "Protokol" && tap_text "~DNS over HTTPS"; sleep 4
  expect_allowed debian.org "Quad9 DoH"
  close_dialog
  tap_text "Provajder" && tap_text "Mullvad"; sleep 4
  expect_allowed kernel.org "Mullvad DoH"
  close_dialog
  tap_text "Provajder" && tap_text "Cloudflare 1.1.1.1"; sleep 4
  expect_allowed python.org "Cloudflare DoH"
  shot 52-settings-dns
else bad "provajder: red nije nađen"; fi

#################### 6. per-app firewall (Chrome)
CHROME=$(adb shell pm list packages com.android.chrome | tr -d '\r')
if [ -n "$CHROME" ]; then
  adb shell am set-debug-app --persistent com.android.chrome >/dev/null 2>&1
  adb shell "echo 'chrome --disable-fre --no-default-browser-check --no-first-run' > /data/local/tmp/chrome-command-line"
  go_tab "Aplikacije"; sleep 3
  tap_text "Pretraga" && adb shell input text "Chrome"; sleep 3
  hide_kb
  if tap_text "Chrome" 1; then
    tap_text "Blokiraj mrežu"; tap_text "Zatvori"
    shot 31-apps-chrome-blocked
    adb shell am start -a android.intent.action.VIEW -d https://www.wikipedia.org com.android.chrome >/dev/null 2>&1
    sleep 15; shot 32-chrome
    adb shell am start -n $PKG/.ui.MainActivity >/dev/null 2>&1; sleep 4
    go_tab "Dnevnik"; tap_text "Blokirano"; sleep 2; shot 33-log-blocked
    if has_text "Chrome · "; then ok "firewall: Chrome upiti blokirani"; else bad "firewall: nema blokiranih Chrome upita u dnevniku"; fi
    # undo
    go_tab "Aplikacije"; sleep 2; tap_text "Chrome" 1 && tap_text "Filtriraj" && tap_text "Zatvori"
  else bad "firewall: Chrome nije u listi"; fi
else note "firewall: Chrome nije instaliran na emulatoru"; fi

#################### 7. own rules (block + allow)
go_tab "Filteri"; tap_text "Moja pravila"
if tap_text "||reklame.example^"; then
  adb shell "input text '||example.org^'"; adb shell input keyevent 66
  adb shell "input text '@@||doubleclick.net^'"
  hide_kb
  hide_kb
  tap_text "Sačuvaj"; sleep 3; shot 23-rules
  expect_blocked example.org "moje pravilo (blokiraj)"
  expect_allowed googleads.g.doubleclick.net "moje pravilo (dozvoli)"
else bad "moja pravila: polje nije nađeno"; fi

#################### 8. YouTube: list, search, play, SponsorBlock
go_tab "YouTube"; sleep 8; shot 40-youtube
if has_text "Greška"; then bad "YouTube lista: greška"; else ok "YouTube lista se učitava"; fi
tap_text "Pretraži" && adb shell input text "linus%stech%stips"; adb shell input keyevent 66; sleep 12; hide_kb
shot 41-yt-search
adb logcat -c
adb shell input tap $((W / 2)) $((H * 2 / 5)); echo "tapped first video" >> "$OUT/steps.txt"
sleep 20; shot 42-yt-playing
sleep 40; shot 43-yt-playing-later
adb logcat -d -s StitYT:V > "$OUT/yt-log.txt" 2>&1
if grep -q "extracted" "$OUT/yt-log.txt"; then ok "YouTube: video izvučen"; else bad "YouTube: izvlačenje nije uspelo"; fi
if grep -qE "playing=true" "$OUT/yt-log.txt"; then ok "YouTube: reprodukcija ide"; else bad "YouTube: reprodukcija ne ide"; fi
POS=$(grep -oE "pos=[0-9]+" "$OUT/yt-log.txt" | tail -1 | cut -d= -f2)
[ -n "$POS" ] && note "YouTube: pozicija posle ~60 s = $((POS / 1000)) s"
grep -oE "size=[0-9]+x[0-9]+" "$OUT/yt-log.txt" | tail -1 | sed 's/^/INFO  YouTube: rezolucija /' >> "$SUM"
grep -q "sponsorblock segments" "$OUT/yt-log.txt" && note "$(grep -oE 'sponsorblock segments=[0-9]+' "$OUT/yt-log.txt" | tail -1)"
grep -q "skip " "$OUT/yt-log.txt" && ok "SponsorBlock: preskočio segment" || note "SponsorBlock: nije bilo preskakanja u prvih 60 s"
grep -E "player error|extract failed" "$OUT/yt-log.txt" | head -3 | sed 's/^/INFO  /' >> "$SUM"
adb shell input keyevent 4; sleep 3

#################### 9. resource use with the shield on, screen off, idle
PID=$(adb shell pidof $PKG | tr -d '\r')
adb shell input keyevent 26; sleep 5
T0=$(adb shell cat /proc/$PID/stat | awk '{print $14+$15}')
sleep 120
T1=$(adb shell cat /proc/$PID/stat | awk '{print $14+$15}')
adb shell input keyevent 224; sleep 2; adb shell input keyevent 82
note "CPU u mirovanju: $(( (T1 - T0) )) tikova za 120 s (100 tikova = 1 s procesora)"
note "memorija: $(adb shell dumpsys meminfo $PKG | grep -E 'TOTAL PSS|TOTAL:' | head -1 | tr -s ' ')"

#################### 10. reboot: shield must come back on its own
adb shell cat /data/data/$PKG/shared_prefs/adblock.xml > "$OUT/prefs-before-reboot.xml" 2>&1
adb logcat -d | grep -E "Stit|kravos|Vpn" | tail -200 > "$OUT/log-before-reboot.txt"
adb shell appops get $PKG ACTIVATE_VPN > "$OUT/appops-before.txt" 2>&1
adb shell appops write-settings
sleep 2
adb shell svc power reboot || adb reboot
sleep 20
adb wait-for-device
for i in $(seq 1 60); do [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = "1" ] && break; sleep 3; done
sleep 45
adb root >/dev/null 2>&1; sleep 3
if vpn_up; then ok "posle restarta zaštita je uključena"; else bad "posle restarta zaštita NIJE uključena"; fi
expect_blocked tpc.googlesyndication.com "posle restarta"
adb exec-out screencap -p > "$OUT/90-after-reboot.png"
adb shell cat /data/data/$PKG/shared_prefs/adblock.xml > "$OUT/prefs-after-reboot.xml" 2>&1
adb shell appops get $PKG ACTIVATE_VPN > "$OUT/appops-after.txt" 2>&1
adb logcat -d | grep -E "Stit|kravos|Vpn|BootReceiver" | tail -200 > "$OUT/log-after-reboot.txt"

#################### wrap up
PID=$(adb shell pidof $PKG | tr -d '\r')
echo "pid=$PID" > "$OUT/status.txt"
adb logcat -d -b crash > "$OUT/crash-buffer.txt" 2>&1
adb logcat -d > "$OUT/logcat.txt"
grep -n -A 40 "FATAL EXCEPTION" "$OUT/logcat.txt" > "$OUT/crash.txt" || true
grep -A 30 "$PKG" "$OUT/crash-buffer.txt" >> "$OUT/crash.txt" || true
grep -n -E "Stit|AndroidRuntime|net.kravos.adblock|VpnService" "$OUT/logcat.txt" | tail -300 > "$OUT/app-log.txt" || true
if [ -s "$OUT/crash.txt" ]; then echo "CRASH" >> "$OUT/status.txt"; bad "rušenje aplikacije (vidi crash.txt)"; else ok "bez rušenja"; fi
rm -f "$OUT/logcat.txt" "$OUT/ui.xml"
cat "$SUM"
exit 0
