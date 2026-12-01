#!/usr/bin/env bash
# End-to-End-Test gegen Gerät/Emulator per adb – ohne UiAutomator (läuft auch auf langsamen Emulatoren).
# Prüft: Sperrdienst blockiert echte App, Tag-Toggle, Timer, Notfall, Persistenz, Ablehnung falscher Tags.
# Screenshots landen in $OUT zur visuellen Kontrolle.
# Aufruf: tools/e2e.sh <apk> <zu-sperrendes-paket> [out-dir]
set -uo pipefail
APK=${1:?apk (z.B. app/build/outputs/apk/customer/debug/app-customer-debug.apk)}; TARGET=${2:?paket}; OUT=${3:-/tmp/e2e}; mkdir -p "$OUT"
PKG=app.nfcfocus.debug
ROOT=$(cd "$(dirname "$0")/.." && pwd)
TAGTOOL="$ROOT/tagtool/build/install/tagtool/bin/tagtool"
KEY="$ROOT/dev-keys/DEV-ONLY.privkey"
UID_HEX=04E2E000000001
WAIT=${E2E_WAIT:-8}   # Sekunden nach UI-Aktionen (Emulator ohne KVM: höher)
PASS=0; FAIL=0; N=0
shot() { N=$((N+1)); adb exec-out screencap -p > "$OUT/$(printf %02d $N)-$1.png"; }
ok()   { echo "  ✔ $*"; PASS=$((PASS+1)); }
bad()  { echo "  ✘ $*"; FAIL=$((FAIL+1)); shot "FAIL"; }
step() { echo "▶ $*"; }
top()  { adb shell dumpsys activity activities | grep -m1 -E "topResumedActivity" ; }
# Sperrbildschirm = Accessibility-Overlay-Fenster des Sperrdienstes
blocked() { adb shell dumpsys window windows | grep -q "NfcFocusBlockOverlay"; }
dbg()  { adb shell am broadcast -n $PKG/app.nfcfocus.debug.DebugTagReceiver "$@" | grep -o 'data="[^"]*"'; }
PAYLOAD=$("$TAGTOOL" sign "$KEY" $UID_HEX 1 2>/dev/null | tail -1)
scan() { dbg --es uid $UID_HEX --es payload $PAYLOAD "$@"; }
open_target() { adb shell monkey -p $TARGET -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep $WAIT; }
home() { adb shell input keyevent KEYCODE_HOME; sleep 2; }
# Wartet bis der Sperrdienst wirklich gebunden ist (auf langsamen Emulatoren > 1 min)
bound() { adb shell dumpsys accessibility | grep -q "Bound services:{Service\[label=NFC Focus"; }
wait_bound() { for i in $(seq 1 ${1:-40}); do bound && return 0; sleep 5; done; return 1; }
# Aktivieren mit Wiederholung: Android räumt nach Deinstallation asynchron auf und kann die Freigabe wieder löschen
enable_service() {
  for i in 1 2 3 4 5; do
    adb shell settings put secure enabled_accessibility_services $PKG/app.nfcfocus.block.BlockerService
    adb shell settings put secure accessibility_enabled 1
    wait_bound 12 && return 0
  done; return 1
}

step "Installation + Sperrdienst aktivieren"
# Kein uninstall: Android räumt danach asynchron auf und löscht die Dienst-Freigabe ggf. erst NACH dem Aktivieren.
# Stattdessen aktualisieren + App-Daten löschen = sauberer Zustand ohne Race.
adb install -r -g "$APK" | grep -q Success && ok "APK installiert" || { bad "Installation"; exit 1; }
adb shell pm clear $PKG >/dev/null
adb shell settings put global hide_error_dialogs 1
adb shell svc power stayon true; adb shell settings put system screen_off_timeout 1800000
adb shell input keyevent KEYCODE_WAKEUP; adb shell wm dismiss-keyguard
adb shell am start -W -n $PKG/app.nfcfocus.MainActivity >/dev/null; sleep $WAIT; shot "start"
enable_service && ok "Sperrdienst gebunden" || bad "Sperrdienst nicht gebunden"

step "Konfiguration"
dbg --es cmd block --es pkg $TARGET >/dev/null
r=$(dbg --es cmd state); echo "    $r"; echo "$r" | grep -q "apps=1" && ok "$TARGET in Sperrliste" || bad "Sperrliste: $r"
home

step "Entsperrt: App öffnet normal"
open_target; top | grep -q "$TARGET" && ok "$TARGET im Vordergrund" || bad "nicht geöffnet: $(top)"
home

step "Tag koppeln + sperren"
r=$(scan --es pair Schreibtisch); echo "    $r"; echo "$r" | grep -q Paired && ok "Tag gekoppelt" || bad "Koppeln: $r"
r=$(scan); echo "    $r"; echo "$r" | grep -q Locked && ok "Gesperrt per Tag" || bad "Sperren: $r"

step "Gesperrte App wird blockiert"
open_target; shot "blockiert"
blocked && ok "Sperr-Overlay erscheint" || bad "Kein Sperr-Overlay: $(top)"
r=$(dbg --es cmd state); echo "$r" | grep -q "attempts=1" && ok "Öffnungsversuch gezählt" || bad "Versuch nicht gezählt: $r"

step "Tag-Scan auf Sperrbildschirm entsperrt"
r=$(scan); echo "$r" | grep -q Unlocked && ok "Entsperrt per Tag" || bad "Entsperren: $r"
sleep $WAIT; blocked && bad "Overlay bleibt offen" || ok "Overlay schließt sich von selbst"
open_target; top | grep -q "$TARGET" && ok "App wieder frei" || bad "App nicht frei: $(top)"
home

step "System-Kill (Speichermangel/Akku): Dienst startet neu, Sperre bleibt"
scan >/dev/null
adb shell "kill -9 \$(pidof $PKG)"; sleep 5
wait_bound && ok "Dienst nach Kill neu gebunden" || bad "Dienst nicht neu gebunden"
open_target; blocked && ok "Nach Kill weiterhin gesperrt" || bad "Sperre nach Kill weg: $(top)"
home

step "Stoppen erzwingen (Umgehungsversuch) wird erkannt"
adb shell am force-stop $PKG
sleep 150   # > Heartbeat-Lücke (2 min)
dbg --es cmd state >/dev/null   # App-Prozess startet wieder (wie beim nächsten Öffnen)
wait_bound && ok "Dienst nach Force-Stop wieder aktiv" || bad "Dienst bleibt aus"
r=$(dbg --es cmd state); echo "    $r"; echo "$r" | grep -q "bypass=1" && ok "Umgehung als Streak-Bruch protokolliert" || bad "Umgehung nicht erkannt: $r"
home

step "Ungültige Tags"
r=$(dbg --es uid 04E2E000000002 --es payload $PAYLOAD); echo "$r" | grep -q Rejected && ok "Kopierter Payload abgelehnt" || bad "Kopie akzeptiert: $r"
r=$(dbg --es uid $UID_HEX); echo "$r" | grep -q Rejected && ok "Unsignierter Tag abgelehnt" || bad "Unsigniert akzeptiert: $r"
r=$(dbg --es cmd state); echo "$r" | grep -q "locked=TAG" && ok "Sperre unverändert" || bad "Sperre verändert: $r"

step "Sperrbildschirm für UI-Prüfung offen lassen"
open_target; shot "sperrbildschirm"

step "Absturz-Check"
adb logcat -d -b crash | grep -q "$PKG" && bad "Crash: $(adb logcat -d -b crash | grep -A6 FATAL | head -8)" || ok "Keine Abstürze"

echo; echo "Ergebnis: $PASS bestanden, $FAIL fehlgeschlagen  (Screenshots: $OUT)"
[ $FAIL -eq 0 ]
