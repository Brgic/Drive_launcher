# Lumen Drive

Schlanker Startbildschirm für Android-Head-Units (gebaut für ein BT4 mit Android 11 und 10.1"-Display).
Funktionen und Aufbau lehnen sich an [openlauncher](https://github.com/dw2lam/openlauncher) an. Der Look liegt
zwischen Werks-Cockpit und Lumen TV: feste Kacheln auf dunklem Grund, eine Akzentfarbe.

## Funktionen

- **Live-Karte**: Landeskarte von swisstopo (ausserhalb der Schweiz OpenStreetMap), folgt der Position, dreht sich in Fahrtrichtung und zoomt je nach
  Tempo. Gebiete oder die ganze Schweiz lassen sich in den Einstellungen offline speichern. Ein Tipp öffnet
  CoMaps (oder eine andere gewählte Navi-App).
- **Musik**: Titel, Interpret, Cover, Fortschritt und Steuerung der gerade laufenden App (auch Bluetooth
  und die Radio-App des Herstellers). Dazu Knöpfe für Radio und CarPlay/Android Auto.
- **Tempo**: GPS-Tacho mit Korrektur in Prozent, Kompass (Fahrtrichtung) und Höhe ü. M.
- **Trip**: Strecke, Fahrzeit und ein 0–100-Timer, der ab Stillstand automatisch misst (mit Bestzeit).
  Lange drücken setzt alles zurück.
- **Wetter** (Open-Meteo, ohne Konto). Die 7-Tage-Vorhersage wird gespeichert und ohne Internet weiter angezeigt, mit Glätte-Hinweis ab 3 °C.
- **Systemwerte**: CPU, RAM und Temperatur der Head Unit.
- **Bluetooth und Telefon** oben in der Leiste. Die zugehörige App wird in den Einstellungen gewählt (oder lange drücken).
- **Seitenleiste** mit bis zu 7 Favoriten (links, rechts oder unten), Symbole einfarbig, in Akzentfarbe oder original. Lange drücken zum Ändern oder Verschieben.
- **App-Liste** mit allen Apps, auf Wunsch auch versteckte Systemapps (z. B. CarPlay-Empfänger).
- **Tag/Nacht**: automatisch nach Sonnenuntergang am Standort (offline berechnet), nach System, oder fest.
- Akzentfarbe und Grösse sind wählbar.

## Installieren

Die neueste APK: **https://github.com/Brgic/Drive_launcher/releases/latest/download/LumenDrive.apk**

Nach dem ersten Start fragt die App nach dem Standort und dem Benachrichtigungszugriff (nur für die
Musikanzeige). Falls die Head Unit diese Einstellung versteckt:

```
adb shell cmd notification allow_listener ch.lumen.drive/ch.lumen.drive.MediaListener
```

Als Startbildschirm festlegen: Einstellungen (Zahnrad) → „Als Startbildschirm festlegen“.

## Bauen

Jeder Push auf `main` baut die APK per GitHub Actions und veröffentlicht sie als Release.
Reines Android-Framework, keine Abhängigkeiten.

Karten © swisstopo (Landeskarte, frei nutzbar mit Quellenangabe) und © OpenStreetMap-Mitwirkende.
