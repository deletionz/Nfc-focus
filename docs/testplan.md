# Testplan – Gerätetests (Samsung S24, Android 17)

Version: **0.5.7** · Rückmeldung an Claude z. B. „A ok“ oder „C: Benachrichtigung kam trotzdem“ + Screenshot.

## 1. Sofort (~10 min)

### A – Grundfunktion nach dem Update (neue Bibliotheken, Android-16-Ziel)
- [ ] App öffnet normal, Tabs Start / Apps / Zeitpläne / Einstellungen sehen aus wie vorher
- [ ] Timer-Sperre starten → Instagram öffnen → Sperrbildschirm erscheint
- [ ] Auf dem Sperrbildschirm: Home, Zurück, Übersicht funktionieren
- [ ] Nichts oben/unten abgeschnitten, nichts überlappt die Statusleiste

### B – Achtsamkeits-Pause (Fix 0.3.1)
- [ ] App mit Pause öffnen → „Trotzdem öffnen“ → >5 min nutzen → **keine** Pause mitten in der App
- [ ] Zum Startbildschirm → nach >5 min wieder öffnen → Pause kommt

## 2. Diese Woche

### C – Benachrichtigungs-Stille
- [x] Einstellungen → Benachrichtigungs-Stille an → „Zugriff erteilen“ klappt
- [x] Timer 15 min → Benachrichtigung einer gesperrten App (z. B. Insta-DM) kommt **nicht** während der Sperre
- [x] … und erscheint kurz nach Sperr-Ende
- [ ] Gegenprobe: Anruf / WhatsApp (nicht gesperrt) kommt normal durch
- [ ] Pro App (0.5.2): gesperrte App → Regler-Symbol → „zurückhalten“ aus → Glocke erscheint → Benachrichtigung kommt trotz Sperre

### D – Tageslimit
- [ ] Einstellungen → Tageslimits an
- [ ] Apps-Tab → Regler-Symbol bei einer App → 5 min
- [ ] App gut 5 min nutzen → Sperrbildschirm „Tageslimit erreicht“

### E – Alltagstest (1–2 Tage)
- [ ] Sperrdienst bleibt aktiv (kein roter Hinweis auf der Startseite), auch nach Nacht/Neustart
- [ ] Nichts wird gesperrt, was nicht gesperrt sein soll
- [ ] Kein auffälliger Akkuverbrauch

### H – Design 0.5.x
- [ ] Schnellwahl 25 min / 1 h / 2 h startet Sperre direkt
- [ ] „Andere Dauer …“ öffnet Auswahl vollständig, „Fokus starten“ sichtbar
- [x] 6 h / 8 h und „Bis …“ (Uhrzeit wählen) auswählbar (0.5.3)
- [ ] … und starten korrekt, Endzeit stimmt
- [ ] Restzeit-Ring in der Fokus-Karte läuft runter
- [ ] Wochenstatistik zeigt Balken (nach einigen Tagen Nutzung)
- [ ] Nach Admin-Update 0.5.1: nur noch 2 Icons (NFC Focus + Tag-Writer)

### I – Zeitplan mit eigener App-Auswahl (0.5.4)
- [x] Zeitplan → „Eigene Auswahl“ → Apps wählen → Karte zeigt „Apps: …“
- [ ] Während des Zeitplans: ausgewählte Apps gesperrt, andere Apps der Sperrliste frei
- [ ] Timer/Tag-Sperre sperrt weiterhin die normale Sperrliste

### J – Notfall-Entsperrungen wöchentlich (0.5.6)
- [ ] Einstellungen → Notfall-Entsperrungen: „pro Woche“ ist ausgewählt, Anzahl wie vorher
- [ ] Startseite unten: „Notfall-Entsperrungen diese Woche: X übrig“
- [ ] Nach Notfall-Entsperrung zählt es runter; am Montag wieder voll

### K – Instagram scheint hinter Navigationsleiste durch (Fix 0.5.7)
- [ ] Startseite → Einrichtung → „Sperre deckt ganzen Bildschirm ab“ → Öffnen → erlauben
- [ ] Instagram während Sperre öffnen: unten hinter den Tasten nichts mehr von Instagram sichtbar
- [ ] Home / Zurück / Übersicht weiterhin bedienbar

## 3. Sobald die NTAG215-Tags da sind

### F – Tag-Writer & Tag-Funktion
- [ ] Admin-APK installieren → „Tag-Writer“ → `dev-keys/DEV-ONLY.privkey` importieren → „✓ Passt zur Debug-App“
- [ ] Tag beschreiben (Öffnet: Debug-App, Schreibschutz an) → „✓ verifiziert“
- [ ] Normale App → „Tag koppeln“ → Tag scannen → gekoppelt
- [ ] Tag scannen → gesperrt · nochmal → entsperrt
- [ ] Tag-Scan direkt auf dem Sperrbildschirm → entsperrt sofort
- [ ] Tag-Scan bei geschlossener App (Handy entsperrt) → funktioniert
- [ ] Scan-Moment: „Fokus aktiv“ bzw. „Willkommen zurück – … fokussiert“ erscheint
- [ ] Fremder / leerer NFC-Tag → wird abgelehnt
- [ ] Tag im 3D-Druck eingebettet → Reichweite ok? (Wandstärke: ___ mm, Material: ___)

### G – PC-Tool (optional, wenn USB-Leser da)
- [ ] `tagtool.exe readers` zeigt den Leser
- [ ] `tagtool.exe write DEV-ONLY.privkey --aar app.nfcfocus.debug --lock` → `[OK] … verifiziert`
- [ ] So beschriebener Tag funktioniert in der App
- [ ] `tagtool.exe info --pubkey <hex>` → „GÜLTIG“

## Bereits erledigt ✔

| Funktion | Version |
|---|---|
| Sperrdienst einrichten (Eingeschränkte Einstellungen) | 0.1.2 |
| Sperrbildschirm als Overlay | 0.1.4 |
| Timer-Sperre | 0.1.3 |
| Notfall-Entsperrung | 0.1.4 |
| Navigationsleiste bedienbar | 0.1.7 |
| Achtsamkeits-Pause (vor Fix) | 0.2.x |
| Zeitpläne | 0.2.2 |
| Zeitplan beginnt während App offen ist → sofort gesperrt | 0.5.0 |
| Neues App-Icon im Launcher | 0.5.0 |
| Timer 6 h / 8 h / „Bis …“ auswählbar | 0.5.3 |
| Zeitplan: eigene App-Auswahl einstellbar | 0.5.4 |
| Benachrichtigungs-Stille: zurückgehalten während Sperre, kommen danach wieder | 0.5.x |

## Nicht nötig

- Mehrere Profile (Zusatz-Feature, kann ausgeschaltet bleiben)

## Gefundene Fehler (Historie)

| Version | Fehler | Fix |
|---|---|---|
| 0.1.0 | Update-Installation scheitert (wechselnde Debug-Signatur) | 0.1.2 fester Debug-Schlüssel |
| 0.1.3 | Nur Homescreen statt Sperrbildschirm | 0.1.4 Overlay statt Activity |
| 0.1.4 | Navigationsleiste verdeckt | 0.1.6 expliziter Rahmen |
| 0.1.6 | Navigationsleiste sichtbar, aber nicht bedienbar | 0.1.7 FLAG_NOT_TOUCH_MODAL |
| 0.3.0 | Achtsamkeits-Pause mitten in der App | 0.3.1 nur beim Öffnen |
| 0.5.0 | Admin-APK erzeugt 2 zusätzliche Icons | 0.5.1 Admin nur Tag-Writer |
| 0.5.6 | Instagram hinter durchsichtiger Navigationsleiste sichtbar | 0.5.7 Hintergrund-Fenster (optional „Über anderen Apps“) |
