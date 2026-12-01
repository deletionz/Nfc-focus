#!/usr/bin/env bash
# End-to-End-Test gegen ein laufendes Gerät/Emulator (adb). Nutzt echte UI + Debug-Tag-Receiver.
# Aufruf: tools/e2e.sh <apk> <zu-sperrendes-paket>
set -uo pipefail
APK=${1:?apk}; TARGET=${2:?paket}
PKG=app.nfcfocus.debug
ROOT=$(cd "$(dirname "$0")/.." && pwd)
TAGTOOL="$ROOT/tagtool/build/install/tagtool/bin/tagtool"
KEY="$ROOT/dev-keys/DEV-ONLY.privkey"
UID_HEX=04E2E000000001
PASS=0; FAIL=0
ok()   { echo "  ✔ $*"; PASS=$((PASS+1)); }
bad()  { echo "  ✘ $*"; FAIL=$((FAIL+1)); adb exec-out screencap -p > "/tmp/e2e-fail-$FAIL.png" 2>/dev/null; }
step() { echo "▶ $*"; }

dump()  { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb shell cat /sdcard/ui.xml; }
# Mittelpunkt des ersten Knotens mit passendem Text/Beschreibung
center() {
  dump | python3 -c '
import sys,re
xml=sys.stdin.read(); t=sys.argv[1]
for m in re.finditer(r"<node [^>]*>", xml):
    n=m.group(0)
    tx=re.search(r" text=\"([^\"]*)\"",n); cd=re.search(r"content-desc=\"([^\"]*)\"",n)
    if (tx and tx.group(1)==t) or (cd and cd.group(1)==t):
        b=re.search(r"bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"",n)
        x1,y1,x2,y2=map(int,b.groups()); print((x1+x2)//2,(y1+y2)//2); break
' "$1"
}
tap()  { local c; for i in 1 2 3 4 5 6; do c=$(center "$1"); [ -n "$c" ] && { adb shell input tap $c; sleep 2; return 0; }; sleep 3; done; return 1; }
has()  { dump | grep -q "text=\"$1\"" ; }
waitfor() { for i in $(seq 1 ${2:-20}); do has "$1" && return 0; sleep 3; done; return 1; }
fg()   { adb shell dumpsys activity activities | grep -m1 -E "topResumedActivity|mResumedActivity" ; }
scan() { # $1 = optionaler Pair-Name
  local payload; payload=$("$TAGTOOL" sign "$KEY" $UID_HEX 1 | tail -1)
  local extra=""; [ -n "${1:-}" ] && extra="--es pair $1"
  adb shell am broadcast -n $PKG/app.nfcfocus.debug.DebugTagReceiver --es uid $UID_HEX --es payload $payload $extra | grep -o 'data="[^"]*"'
}

step "Installation"
adb uninstall $PKG >/dev/null 2>&1
adb install -r -g "$APK" | grep -q Success && ok "APK installiert" || { bad "Installation"; exit 1; }
adb shell settings put secure enabled_accessibility_services $PKG/app.nfcfocus.block.BlockerService
adb shell settings put secure accessibility_enabled 1
adb shell dumpsys deviceidle whitelist +$PKG >/dev/null

step "App starten, Einrichtung prüfen"
adb shell am start -W -n $PKG/app.nfcfocus.MainActivity >/dev/null
waitfor "NFC Focus" 40 && ok "Startbildschirm sichtbar" || bad "Startbildschirm fehlt"
has "Einrichtung" && ok "Einrichtungs-Karte angezeigt (Apps/Tag fehlen noch)" || bad "Einrichtungs-Karte fehlt"

step "App zum Sperren auswählen (echte UI)"
tap "Apps" || bad "Apps-Tab nicht gefunden"
waitfor "Apps sperren" 20 || bad "Apps-Screen"
LABEL=$(adb shell cmd package resolve-activity --brief -c android.intent.category.LAUNCHER $TARGET | tail -1)
APPNAME=$(adb shell dumpsys package $TARGET | grep -m1 -o 'nonLocalizedLabel=[^ ]*' | cut -d= -f2)
# Suche nach Paketname (Suchfeld matcht auch Paket)
tap "Suchen" && adb shell input text "$TARGET" && sleep 3
c=$(dump | python3 -c '
import sys,re
xml=sys.stdin.read()
cbs=[m for m in re.finditer(r"<node [^>]*class=\"android.widget.CheckBox\"[^>]*>",xml)] or [m for m in re.finditer(r"<node [^>]*checkable=\"true\"[^>]*>",xml)]
if cbs:
    b=re.search(r"bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"",cbs[0].group(0)); x1,y1,x2,y2=map(int,b.groups()); print((x1+x2)//2,(y1+y2)//2)
')
[ -n "$c" ] && adb shell input tap $c && sleep 3
dump | grep -q 'checked="true"' && ok "$TARGET angehakt" || bad "Checkbox nicht gesetzt"
adb shell input keyevent KEYCODE_BACK; sleep 1

step "Entsperrt: App öffnet normal"
adb shell monkey -p $TARGET -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 8
fg | grep -q "$TARGET" && ok "$TARGET im Vordergrund" || bad "$TARGET nicht geöffnet: $(fg)"
adb shell input keyevent KEYCODE_HOME; sleep 2

step "Tag koppeln + Sperren per Scan"
r=$(scan Schreibtisch); echo "    $r"; echo "$r" | grep -q Paired && ok "Tag gekoppelt" || bad "Koppeln: $r"
r=$(scan); echo "    $r"; echo "$r" | grep -q Locked && ok "Gesperrt per Tag" || bad "Sperren: $r"

step "Gesperrte App wird blockiert"
adb shell monkey -p $TARGET -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 10
fg | grep -q "BlockActivity" && ok "Sperrbildschirm erscheint" || bad "Kein Sperrbildschirm: $(fg)"
waitfor "Halte deinen Tag ans Handy, um zu entsperren." 10 && ok "Sperrtext sichtbar" || bad "Sperrtext fehlt"

step "Umgehung: Blockliste während Sperre ändern"
adb shell am start -W -n $PKG/app.nfcfocus.MainActivity >/dev/null; sleep 3
tap "Apps"; waitfor "Profil ist gesperrt – Apps können nur hinzugefügt werden." 15 && ok "Hinweis auf Sperre" || bad "Kein Sperrhinweis"
c=$(dump | python3 -c '
import sys,re
xml=sys.stdin.read()
m=re.search(r"<node [^>]*checked=\"true\"[^>]*>",xml)
if m:
    b=re.search(r"bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"",m.group(0)); x1,y1,x2,y2=map(int,b.groups()); print((x1+x2)//2,(y1+y2)//2)
')
[ -n "$c" ] && adb shell input tap $c && sleep 3
waitfor "Während einer Sperre kann der Schutz nicht gelockert werden" 10 && ok "Entfernen verweigert" || bad "Entfernen nicht verweigert"
tap "OK"
adb shell input keyevent KEYCODE_HOME; sleep 2

step "Notfall-Entsperrung"
adb shell monkey -p $TARGET -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 10
tap "Notfall-Entsperrung (3 übrig)" && tap "Entsperren"
sleep 4
adb shell monkey -p $TARGET -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 8
fg | grep -q "$TARGET" && ok "Nach Notfall-Entsperrung frei" || bad "Notfall-Entsperrung wirkt nicht: $(fg)"
adb shell input keyevent KEYCODE_HOME; sleep 2

step "Timer-Sperre per UI"
adb shell am start -W -n $PKG/app.nfcfocus.MainActivity >/dev/null; sleep 3
tap "Start"; tap "Timer-Sperre starten" && tap "15 min" && tap "Starten"
waitfor "Gesperrt bis" 10 && ok "Timer aktiv" || bad "Timer nicht gestartet"
adb shell monkey -p $TARGET -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 10
fg | grep -q "BlockActivity" && ok "Timer blockiert App" || bad "Timer blockiert nicht: $(fg)"
r=$(scan); echo "    $r"; echo "$r" | grep -q Unlocked && ok "Tag beendet Timer früher" || bad "Tag-Entsperren: $r"
sleep 4; fg | grep -q "BlockActivity" && bad "Sperrbildschirm bleibt nach Entsperren" || ok "Sperrbildschirm schließt sich"

step "Persistenz über App-Kill"
scan >/dev/null
adb shell am force-stop $PKG; sleep 2
adb shell settings put secure enabled_accessibility_services $PKG/app.nfcfocus.block.BlockerService; sleep 6
adb shell monkey -p $TARGET -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 10
fg | grep -q "BlockActivity" && ok "Sperre überlebt Prozess-Kill" || bad "Sperre nach Kill weg: $(fg)"
scan >/dev/null

step "Ungültige Tags"
r=$(adb shell am broadcast -n $PKG/app.nfcfocus.debug.DebugTagReceiver --es uid 04E2E000000002 --es payload $("$TAGTOOL" sign "$KEY" $UID_HEX 1 | tail -1) | grep -o 'data="[^"]*"')
echo "$r" | grep -q Rejected && ok "Kopierter Payload abgelehnt" || bad "Kopie akzeptiert: $r"
r=$(adb shell am broadcast -n $PKG/app.nfcfocus.debug.DebugTagReceiver --es uid $UID_HEX | grep -o 'data="[^"]*"')
echo "$r" | grep -q Rejected && ok "Unsignierter Tag abgelehnt" || bad "Unsigniert akzeptiert: $r"

step "Absturz-Check"
adb logcat -d -b crash | grep -q "$PKG" && bad "Crash im Log: $(adb logcat -d -b crash | grep -A5 FATAL | head -8)" || ok "Keine Abstürze"

echo; echo "Ergebnis: $PASS bestanden, $FAIL fehlgeschlagen"
[ $FAIL -eq 0 ]
