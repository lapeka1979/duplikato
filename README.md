# Duplikato

Android-App, die den **gesamten Speicher des Handys** (interner Speicher und SD-Karte) nach
**doppelten Bildern und Videos** durchsucht, sie **zu 100 % auf Gleichheit prüft** und anzeigt,
in welchen Ordnern die Kopien liegen. Du entscheidest selbst, welche Kopien gelöscht werden.

## Funktionen

- Durchsucht alle Ordner auf allen eingehängten Speichern (DCIM, WhatsApp, Downloads, Telegram, SD-Karte …)
- Bilder (JPG, PNG, HEIC, WebP, GIF, RAW …) und Videos (MP4, MOV, MKV, 3GP, WebM …)
- Exakter Vergleich in vier Stufen (siehe unten), keine „ähnlichen“ Treffer
- Ergebnis als Gruppen mit Vorschaubild, Dateiname, vollständigem Ordnerpfad, Datum und Größe
- Antippen des Vorschaubilds öffnet die Datei in der Galerie bzw. im Videoplayer
- Automatische Auswahl: älteste behalten, neueste behalten, Kamera-Ordner (DCIM) bevorzugen, kürzesten Pfad behalten
- Stecknadel-Symbol: genau diese Kopie behalten, alle anderen der Gruppe markieren
- Filter nach Bildern oder Videos
- Sicherheit: Pro Gruppe bleibt immer mindestens eine Kopie erhalten. Vor dem Löschen wird nachgefragt,
  und es wird geprüft, ob die behaltene Kopie noch unverändert vorhanden ist.
- Fortschrittsanzeige mit Abbrechen; der Bildschirm bleibt während der Suche an

## So wird 100 % sicher verglichen

1. **Dateigröße**: Nur Dateien mit exakt gleicher Größe können identisch sein. Das sortiert sofort fast alles aus.
2. **Schnelltest**: SHA-256 über Anfang, Mitte und Ende (je 64 KiB). Spart bei großen Videos viel Zeit.
3. **Prüfsumme**: SHA-256 über die komplette Datei.
4. **Byte-für-Byte-Vergleich**: Jede Kopie wird zum Schluss Byte für Byte mit dem Original verglichen.

Erst wenn alle vier Stufen übereinstimmen, gilt eine Datei als Duplikat. Dieselbe physische Datei,
die über zwei Pfade erreichbar ist (z. B. per Symlink), wird erkannt und **nicht** als Duplikat gewertet.

Hinweis: Ein Bild, das verkleinert, neu komprimiert oder bearbeitet wurde (z. B. von WhatsApp), ist
technisch nicht mehr identisch und wird deshalb bewusst nicht als Duplikat angezeigt.

## APK herunterladen (ohne selbst zu bauen)

Jeder Push baut das APK automatisch mit GitHub Actions:

1. Im Repo auf **Actions** → Workflow **„APK bauen“** → den neuesten erfolgreichen Lauf öffnen.
2. Unten bei **Artifacts** auf **Duplikato-APK** klicken. Es wird eine ZIP-Datei geladen.
3. ZIP entpacken. Darin liegt `Duplikato.apk`.

Wird ein Tag wie `v1.0` gepusht, erscheint das APK zusätzlich unter **Releases**.

## Selbst bauen

Voraussetzungen: JDK 17 und das Android SDK (am einfachsten über [Android Studio](https://developer.android.com/studio)).

```bash
git clone https://github.com/lapeka1979/duplikato.git
cd duplikato
./gradlew assembleRelease
```

Das fertige APK liegt danach unter `app/build/outputs/apk/release/app-release.apk`.

Alternativ in Android Studio: Projekt öffnen, oben **Run ▶** drücken, und die App wird direkt auf das
per USB verbundene Handy installiert.

Tests der Vergleichs-Logik: `./gradlew :core:test`

## Auf dem Handy installieren

1. APK aufs Handy bringen (Download direkt am Handy, per USB oder Cloud).
2. APK in der Dateien-App antippen.
3. Android fragt beim ersten Mal, ob die App (z. B. „Dateien“ oder „Chrome“) **unbekannte Apps installieren** darf → erlauben.
4. **Installieren** tippen.
5. Duplikato öffnen → **Zugriff erlauben** → in den Einstellungen den Schalter **„Zugriff auf alle Dateien“** für Duplikato aktivieren → zurück.
6. **Suche starten**.

Alternativ per USB mit [adb](https://developer.android.com/tools/adb): `adb install Duplikato.apk`

Das APK ist mit einem festen Schlüssel signiert (`app/debug.keystore`), damit neue Versionen sich über
alte installieren lassen. Für eine Veröffentlichung im Play Store wäre ein eigener Schlüssel nötig;
außerdem erlaubt Google „Zugriff auf alle Dateien“ dort nur mit Begründung.

## Systemvoraussetzungen

Android 8.0 (API 26) oder neuer.

| Android-Version | Berechtigung |
|---|---|
| 11 und neuer | „Zugriff auf alle Dateien“ (`MANAGE_EXTERNAL_STORAGE`) |
| 8 bis 10 | Speicherzugriff (`READ`/`WRITE_EXTERNAL_STORAGE`) |

Gelöschte Dateien werden endgültig gelöscht (nicht in den Papierkorb verschoben) und der Mediathek
gemeldet, damit sie auch aus der Galerie verschwinden.

## Projektaufbau

```
core/   Reines Kotlin: Dateisuche, Vergleich in vier Stufen, Auto-Auswahl, Unit-Tests
app/    Android-App mit Jetpack Compose (Material 3)
```

Übersprungen werden `Android/data`, `Android/obb` (für Apps gesperrt) sowie `.thumbnails`- und
`.trash`-Ordner. Versteckte Ordner (Name beginnt mit Punkt) lassen sich in den Optionen einschalten.
