# 0.2.4 · W995 dauerhaft koppeln

- Lokaler QR-Code und manuelle Eingabe, Freigabe per Prüfzahl
- Optionaler automatischer Zugriff mit privatem RMS und Windows-DPAPI
- Test des QR-Decoders und des Neustarts mit Testdaten. Kameratest am W995 steht aus.

# 0.2.3 · Verschlüsselte W995-Sitzung

- Einmalschlüssel, Prüfzahl, Widerruf und manuelle Synchronisation von Kalender und Tasks im lokalen WLAN
- Emulator und Server mit simuliertem Google-Konto geprüft, echter Gerätetest ausstehend

# Dashboard · Google-Verbindungen

- Google Kalender und Google Tasks direkt im Dashboard verknüpfen, deaktivieren und lokal trennen
- Kalender, Aufgabenlisten, Bestätigung vor dem Abhaken und verschlüsselte Speicherung im optionalen Serverbetrieb
- Browsergebundene lokale Vorschau. Die echte Google-Anmeldung und die sichere W995-Anbindung sind offen.

# 0.2.2 · Planer-Vorschau

- Separates PC-Programm mit Google-OAuth, Sieben-Tage-Ansicht und Auswahl zwischen Kalendern und Aufgabenlisten.
- Google Tasks erst nach Bestätigung als erledigt markieren. Tests mit simulierten Antworten, echter Kontotest ausstehend.
- W995 mit lokalen Beispielen, keine Übertragung privater Daten.

# 0.2.1 · Wetteransicht

- Eigene Java-ME-Zeichenfläche mit farbigen Tiefst- und Höchstwerten, Symbolen und Balken für die Niederschlagswahrscheinlichkeit
- Tagesauswahl per Steuerkreuz und kürzere Softkey-Beschriftung „Neu laden“
- Unverändertes W1-Format und RMS-Speicher. Vorschau mit python tests/preview.py nach dem Build. Schriftarten im Emulator sind Näherungen.

# 0.2.0 · Wetter-Testversion

- Lokale deutsche PLZ-Suche mit Ortsauswahl und dauerhaftem Wechsel im Dashboard
- Aktuelle Wetterdaten und fünf Tage mit manueller Aktualisierung, lokaler Speicherung und 15 Minuten Servercache
- Live-Test im Emulator mit 159 Byte Nutzdaten für Berlin. W995-Test der neuen Version offen.

# 0.1.0 · Testversion

- FastAPI, SQLite-Summenzähler, geschütztes Dashboard und isoliertes Compose-Projekt
- RH1-Verbindungstest, Java-ME-Menü, RMS-Serveradresse und lokale Gerätestatistik
- Emulator-, Protokoll- und Zugriffstests, lokale WLAN-Testhilfe
- 24.12.2026 · RetroHub auf dem W995 installiert. Drei WLAN-Abrufe erfolgreich, Serveradresse nach App-Neustart erhalten.

## Roadmap

- 0.1 hinter vorhandenem Caddy prüfen, echte Datenkosten erfassen.
- 0.2 RSS und Datensparmodus. Sichere Kopplung und Sicherheitsprüfung vor Texttransfer und Notizen.
- 0.3 Podcast-Feeds und Radio mit begrenztem Speicher.
- 0.4 Aufgaben, KI, Kalender und Prüfung offizieller Messenger-Schnittstellen.
- 1.0 Verwaltung, Updates, Wiederherstellungstests, Sicherheitsprüfung sowie weitere Geräte.
