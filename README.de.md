<p align="center"><img src="docs/logo.svg" width="128" height="128" alt="AndroidCraft logo"></p>

<h1 align="center">AndroidCraft</h1>

<p align="center"><a href="https://www.buymeacoffee.com/Un1que0ff"><img src="https://cdn.buymeacoffee.com/buttons/v2/default-violet.png" alt="Buy me a coffee" height="50"></a></p>

<p align="center"><a href="README.md">English</a> · <a href="README.ru.md">Русский</a> · <b>Deutsch</b> · <a href="README.es.md">Español</a> · <a href="README.zh.md">中文</a></p>

**Ein kleiner, schneller, privater Webbrowser für Android-Telefone** – die Handy-Version von [BrowserCraft](https://github.com/Un1que0ff/BrowserCraft), mit einem starken eingebauten Werbeblocker, Tab-Gruppen, Lesezeichen, Lesemodus, PDF-Anzeige und einer frei anpassbaren Oberfläche in fünf Sprachen.

Geschrieben in Kotlin auf **Android System WebView**, der Chromium-Engine, die auch Chrome nutzt – Seiten sehen also genau aus wie in Chrome. Die Oberfläche ist dasselbe HTML/CSS/JS wie bei BrowserCraft für Windows und Linux, gemacht für Finger.

*Früher **Suppa for Android**: in Version 0.2 in AndroidCraft umbenannt. Ein Update behält alles – Einstellungen, Tabs, Lesezeichen und Passwörter bleiben (der Paketname `com.suppa.browser` hat sich nicht geändert).*

---

## Bildschirmfotos

| | | |
|---|---|---|
| ![](docs/screenshots/page.png) | ![](docs/screenshots/tabs.png) | ![](docs/screenshots/menu.png) |
| **Eine Seite – über den ganzen Bildschirm; die Adressleiste verschwindet beim Scrollen** | **Die Tab-Übersicht – jeder Tab als Kachel mit einem Bild seiner Seite** | **Das ≡-Menü – im Design des Browsers** |
| ![](docs/screenshots/reader.png) | ![](docs/screenshots/pdf.png) | ![](docs/screenshots/settings-privacy.png) |
| **Lesemodus – nur der Artikel, in Ihrem Design** | **PDF-Dateien öffnen sich im Tab (PDF.js)** | **Einstellungen → Datenschutz – Filterlisten, YouTube und Spotify** |

---

## Das Wichtigste

### Werbeblocker (Filtersyntax von uBlock Origin)
- **Blockieren von Anfragen** und **Ausblenden von Elementen** mit EasyList, EasyPrivacy, uBlock filters und Quick fixes sowie der Cookie-Banner-Liste – standardmäßig an.
- **Anti-Werbe-Scriptlets** – die `##+js(...)`-Regeln der Listen laufen in der Seite vor ihren eigenen Skripten: Sie entschärfen Werbeskripte und „Bitte schalten Sie Ihren Werbeblocker aus“-Sperren (`set-constant`, `abort-on-property-read`, `abort-current-script`, `json-prune`, `no-setTimeout-if`, `no-fetch-if`, `window.open-defuser` und mehr).
- **Prozedurales Ausblenden** – `:has-text()`, `:upward()`, `:remove()`, `:style()`, `:matches-css()`... für Seiten, die ihre Werbung geschickt verstecken.
- **Weitere Filterlisten** (Einstellungen → Datenschutz → Filterlisten): uBlock Privacy und Unbreak, AdGuard Base, **AdGuard Mobile Ads**, AdGuard Tracking Protection, Peter Lowes Liste; Störendes (Fanboy's Annoyance und Social, AdGuard Annoyances); Sicherheit (uBlock Badware und Resource abuse, Malicious URL Blocklist); regionale Listen (Deutsch, Russisch, Spanisch, Chinesisch).
- **YouTube** – Videowerbung, die durchkommt, wird stummgeschaltet, ans Ende gespult und **Überspringen** wird wie mit dem Finger angetippt; **YouTube Shorts ausblenden** (optional).
- **Spotify-Webplayer** – Werbeanfragen blockiert, Werbung, die doch läuft, stummgeschaltet und übersprungen, „Upgrade“-Kästen ausgeblendet.
- **≡ → Werbeblocker**: wie viele Anfragen auf dieser Seite blockiert wurden, Werbung auf einer Seite erlauben, Listen aktualisieren. Eigene Regeln: `.txt`-Dateien in `scripts/filters`.
- **Saubere Links** mit den Regeln von [ClearURLs](https://github.com/ClearURLs/Rules) – Tracking-Teile von Adressen werden entfernt, bevor eine Seite öffnet, und Tracking-Weiterleitungen (`google.com/url?q=...`, `l.facebook.com/l.php?u=...`) gehen direkt zum Ziel.
- **Cookie-Banner werden für Sie beantwortet** – standardmäßig **nur notwendige Cookies** („Alle ablehnen“) oder „Alle akzeptieren“.
- **Google: Nur Web** – ein Schalter auf Googles Ergebnisseiten: reine Webergebnisse ohne KI-Übersicht und Werbung für jede Suche, bis Sie ihn ausschalten.

### Das Telefon
- **Die Seite bekommt den ganzen Bildschirm** – bis zum unteren Rand; die **Adressleiste gleitet beim Scrollen nach unten weg** und kommt beim Scrollen nach oben zurück.
- **Zum Neuladen nach unten ziehen** – oben auf einer Seite ziehen, bis der Kreis voll ist, und loslassen. Stört keine Listen, Karten und Spiele, die das Wischen selbst nutzen.
- **Wischen auf der Adressleiste** – seitwärts zum vorherigen / nächsten Tab, nach unten zur Tab-Übersicht.
- **Tabs in einer eigenen Übersicht** – jeder Tab als **Kachel mit einem Bild seiner Seite**. Tippen = wechseln, × oder Wischen = schließen, lange drücken = Menü, auf eine andere Kachel ziehen und halten = **Tab-Gruppe**.
- **Links aus anderen Apps öffnen zuverlässig** – auch aus Apps mit „Custom Tabs“ (Mail, Chat, soziale Netzwerke). Zurück führt zur App, aus der der Link kam.
- **Vorschläge beim Tippen** – offene Tabs, Lesezeichen, Verlauf und der **kopierte Link**; alles wird auf dem Telefon gesucht.
- **Bild im Bild** für Vollbildvideos, **markierten Text suchen** aus jeder App, **Zum Startbildschirm hinzufügen**, **Seite offline speichern**, **In App öffnen**.

### Lesen und Dateien
- **Lesemodus** – der Artikel als sauberer Text in Ihrem Design, mit oder ohne Serifen, größer oder kleiner ([Readability](https://github.com/mozilla/readability) von Mozilla).
- **PDF-Anzeige** – PDF-Dateien öffnen im Tab mit Seitenzahl, Zoom, Breite anpassen und Speichern ([PDF.js](https://mozilla.github.io/pdf.js/) von Mozilla, Apache-2.0; enthalten, nichts wird heruntergeladen).
- **Flash-Inhalte** – alte `.swf`-Spiele und -Animationen laufen mit [Ruffle](https://ruffle.rs/), das nur auf Seiten mit Flash geladen wird.

### Datenschutz und Sicherheit
- **Zuerst sichere Verbindungen** – http://-Links versuchen zuerst https://; eine Seite ohne sichere Version öffnet erst nach einer Frage.
- **Website-Berechtigungen werden gemerkt** – Kamera, Mikrofon und Standort werden einmal pro Seite gefragt; Pop-ups, die eine Seite von selbst öffnet, werden blockiert.
- **Gespeicherte Passwörter** – verschlüsselt mit einem Schlüssel, der das Telefon nie verlässt; Anzeigen, Kopieren und Exportieren fragen nach Fingerabdruck, Gesicht oder Displaysperre. **Starke Passwörter** in Registrierungsformularen. **Synchronisierung mit BrowserCraft** auf dem PC über Dropbox oder Google Drive: Passwörter, Adressen, Karten und Lesezeichen in einer mit deiner Passphrase verschlüsselten Datei.
- **Adressen und Zahlungen** — Adressen, Karten und PayPal-Konten speichern (Einstellungen -> Adressen und Zahlungen, oder nach dem Absenden eines Formulars angeboten). Eine Schaltfläche **Ausfüllen** unter dem Feld füllt sie ein; die Website sieht die Liste nie, eine Karte braucht Fingerabdruck, Gesicht oder Displaysperre, und die Prüfnummer (CVV) wird nie gespeichert.
- **Inkognito-Tabs** mit eigenem Cookie-Speicher, ohne Bildschirmfotos. Kein Konto, keine Telemetrie, keine Analyse.

### Ihr Aussehen
- **Sprachen**: English, Русский, Deutsch, Español, 中文 (Einstellungen → Darstellung; *Automatisch* folgt dem Telefon).
- OLED (reines Schwarz) / dunkler / dunkel / hell / heller, ein Farbton über der ganzen Oberfläche, jede Akzentfarbe, jede Oberflächenfarbe, runde oder Squircle-Ecken, fünf Symbolstile, Oberflächengröße. **Das App-Symbol nimmt Ihre Akzentfarbe an.**
- Adressleiste oben oder unten.

Außerdem: Verlauf, Downloads, Lesezeichen mit Ordnern, Suche auf der Seite, Desktop-Website, Textgröße, dunkle Websites, Zoomen auf jeder Seite, Sicherung und Wiederherstellung, Passwort-Import und -Export, Standardbrowser, Updates von GitHub mit **Neuigkeiten**, eigene Benutzerskripte und Oberflächendateien (`Android/data/com.suppa.browser/files/scripts`).

Nicht verfügbar: Chrome-Erweiterungen (Androids WebView unterstützt keine Erweiterungen).

## Installation

**Voraussetzungen:** Android 10 oder neuer mit aktuellem Android System WebView.

Laden Sie `AndroidCraft-<Version>-android.apk` von der Seite [Releases](../../releases) und öffnen Sie es auf dem Telefon (Android fragt einmal, ob Apps aus Ihrem Browser oder Dateimanager installiert werden dürfen). Danach aktualisiert sich AndroidCraft selbst von GitHub.

## Selbst bauen

- **Unter Windows:** **`build.bat`** doppelklicken. Es installiert, was fehlt, nach `%LOCALAPPDATA%\SuppaAndroidTools` (Java 17, Android SDK, Gradle; ohne Administratorrechte), erstellt einmal Ihren Signaturschlüssel in `%LOCALAPPDATA%\SuppaBrowser-android` (aufbewahren: Android installiert ein Update über AndroidCraft nur mit demselben Schlüssel) und baut `dist\AndroidCraft-<Version>-android.apk`.
- **Auf GitHub:** Jeder Push baut die APK (Actions → *Release* → der Lauf → Artifacts). *Release* → **Run workflow** (oder ein Tag `v<Version>`) veröffentlicht sie als Release. Legen Sie vorher Ihren Signaturschlüssel in die Secrets des Repositorys (`ANDROID_KEYSTORE_BASE64`, `ANDROID_KEY_PASSWORD` – siehe Anfang von `.github/workflows/release.yml`). *Screenshots* macht die Bilder oben auf einem Android-Emulator.

Code-Aufbau und Danksagungen: siehe das [englische README](README.md).

## Lizenz

[MIT](LICENSE)
