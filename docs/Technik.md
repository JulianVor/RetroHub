# Technik und Grenzen

## Wetter W1

GET /v1/weather liefert höchstens 512 Byte UTF-8. Mit dem Header X-RetroHub-Weather und Wert 2 erhält der Client bei verfügbarer Stundenprognose W2 mit zehn LF-terminierten Zeilen. Die fünf Tageszeilen beginnen morgen. Die letzte Zeile enthält 24 stündliche Werte ab der nächsten vollen Stunde in Berliner Zeit, jeweils HH:Grad, durch Leerzeichen getrennt. Ohne Header bleibt W1 mit neun Zeilen ab heute verfügbar. Auf W1 und ein Leerzeichen folgen Ortsname, lokale Modellzeit für Deutschland, Temperatur und Zustand, Wind und Niederschlag sowie fünf Tageszeilen. Die Tageszeilen enthalten Wochentag, Minimum/Maximum in °C, Wetterlage und maximale Regen- bzw. Schneewahrscheinlichkeit. Der Client übernimmt nur vollständige Antworten in seinen einzelnen RMS-Eintrag. 404 bedeutet fehlende Ortswahl und 503 eine Störung der Datenquelle. Bei Abruffehlern kann der alte Ort im gekennzeichneten Offline-Stand sichtbar bleiben.

Die PLZ wird als Zeichenkette mit fünf Ziffern behandelt. Das Dashboard sendet Suche und Bestätigung getrennt per POST / mit CSRF-Token. Bis zu sechs Orte stehen in der SQLite-Tabelle spots, der bisherige einzelne Ort wird einmalig übernommen. Fällige Orte werden mit einer gemeinsamen Anfrage abgerufen. Erst der nächste Abruf sendet auf zwei Dezimalstellen gerundete Ortskoordinaten per HTTPS an [Open-Meteo](https://open-meteo.com/en/docs). 15 Minuten Cache, 30 Sekunden Pause nach Fehlern. Die freie Schnittstelle ist für nichtkommerzielle Nutzung vorgesehen, siehe [Bedingungen](https://open-meteo.com/en/terms).

Ortsverzeichnis server/DE.zip unverändert von [GeoNames](https://download.geonames.org/export/zip/DE.zip), Stand des Downloads 24.12.2026. Wetterdaten von Open-Meteo gerundet, gekürzt und ins Deutsche übertragen. Beide unter [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). Optionaler Live-Test nach dem Build mit python -m tests.weather_live und separater temporärer Datenbank.

Mit dem Wert 3 folgen alle Orte in ihrer Reihenfolge direkt aufeinander, höchstens 4096 Byte. Jeder beginnt mit W1 oder W2, ein Ort ohne Daten besteht nur aus der Zeile W0 mit seinem Namen. Ohne Wert 3 kommt nur der erste Ort.

Gekoppelte Geräte senden stattdessen den Befehl weather all, Apps vor 0.9.0 weather, über POST /v1/sync und erhalten W2 oder W1 als verschlüsselte Antwort. NOPLACE bedeutet fehlende Ortswahl.

## RH1

GET /v1/ping ohne Parameter, Body, Cookies oder Schlüssel. Erfolg HTTP 200, text/plain, exakt 22 ASCII-Bytes einschließlich eines LF. Beispiel mit abschließendem Zeilenumbruch

```
RH1 OK 1700000000 21C
```

Zehn Dezimalstellen Unixzeit in Sekunden. Nur die feste Zeichenfolge 21C ist in v1 gültig. Der Client prüft Länge, Version, Status, Ziffern und Abschluss. Fehler einschließlich 429 und Teilantworten ergeben keinen gültigen Messwert. Manuelle Wiederholung, nur ein laufender Versuch. Connector fordert Timeout-Ausnahmen an, die Wartezeit bestimmt die Laufzeitumgebung. Zurück bricht blockierende Netzwerkaufrufe nicht ab. Keine Hintergrundabfragen. Serverstatistik zählt erzeugte Antworten, Clientstatistik gültige Antworten pro Sitzung.

## Messprotokoll

Am 24.12.2026 bestand RetroHub 0.1.0 den ersten WLAN-Test auf einem Sony Ericsson W995. Der lokale Testserver registrierte um 11:09:21 UTC eine Antwort mit 22 Byte. Das Gerät zeigte den festen Prüfwert 21 °C und 22 B in 2431 ms. Die Zeit umfasst den gesamten Aufruf im Client. Die Folgeabrufe dauerten 506 und 538 ms (Mittelwert 522 ms). Der Server zählte drei Antworten mit insgesamt 66 Byte Nutzdaten. Die Ursache der längeren ersten Laufzeit bleibt offen.

Das Gerät meldete SonyEricssonW995/R1FA035, CLDC-1.1 und MIDP-2.1. Die Menüliste hatte 240 × 226 Pixel nutzbare Fläche. Zum Messzeitpunkt waren 663 KiB im Java-Heap frei. Die in RMS gespeicherte Serveradresse blieb nach dem Neustart der App erhalten.

### Formatvergleich und Labormessungen

- Beispiel oben mit Python 3.13 gemessen. Text 22 B, gzip 36 B, binär mit struct.pack('>3sBIb', b'RH1', 0, 1700000000, 21) 9 B. 13 B Ersparnis rechtfertigen hier kein weiteres Format.
- MicroEmulator 2.0.4 über lokalen TCP-Relay an Docker Desktop. 400 ms zusätzliche Latenz, Antwort in 40-Byte-Blöcken alle 10 ms. Erst 113 B Anfrage und 310 B Antwort, nach Kürzung der Header 113 + 164 = 277 B inklusive Nutzdaten. Zweiter Versuch um sechs Bytes gekürzt, korrekt verworfen. Ein falsches Versionspräfix wird abgelehnt.
- Docker stats nach dem Test 35,38 MiB / 256 MiB, 0,19 % CPU als Momentaufnahme. JAR 5060 B. Kein Lasttest. Maximale Heap-Größe, Akkulaufzeit und echter Funkverkehr offen. Für die nächste Messung auf einem isolierten Testnetz am Gateway nur den Testfluss erfassen, beide Richtungen inklusive DNS, Verbindungsaufbau, Wiederholungen und Abschluss getrennt von HTTP zählen. TLS und Funkprotokolle sind im lokalen Ergebnis nicht enthalten.

## Sicherheitsgrenzen

RMS speichert die Basisadresse, die letzte Wetteransicht und den Sitzungszähler. Für private Daten gilt [das gesonderte Protokoll](Kopplung.md). Keine Zugangsdaten eingeben. Die überprüften API-JARs bieten java.util.Random, keine geprüfte SecureRandom- oder Schlüsselspeicher-API für diese Anwendung. Optionale Herstellererweiterungen und Zertifikatsspeicher sind am Gerät zu prüfen. HTTP kann mitgelesen, verändert und wiederholt werden. Der Zeitstempel bietet keinen Replay-Schutz. HTTPS hängt von der Geräteimplementierung ab. Bei Fehlern keine Zertifikatsprüfung umgehen. Keine privaten Daten, Kopplung, Kalender, Nachrichten oder TOTP vor separater Sicherheitsprüfung. Keine eigene Kryptografie.

SQLite speichert Wetterort, Vorhersage und einen Summensatz ohne IP oder Geräte-ID. Löschen der Statistik bei gestoppter Anwendung durch kontrolliertes Entfernen der eigenen Datenbank nach Sicherung und Freigabe. Feste Anbieter für Wetter und Google, keine URL-Proxys. Uvicorn-Accesslog aus, auch am Proxy keine sensiblen Header oder URLs protokollieren. Je 60 Anfragen pro festem 10-Sekunden-Fenster für Dashboard und Handy-Endpunkte bei einem Worker, keine Garantie gegen DoS. Dashboard-POST bis 512 Byte, Gerätesynchronisation bis 128 Byte, sonst keine Bodies. Transfer-Encoding wird abgewiesen. Vor öffentlichem Betrieb Proxy-Limits und Zugriffsschutz prüfen.

## Neue Dienste

Für einen weiteren Dienst unter server/ einen eigenen FastAPI-APIRouter mit versioniertem Pfad erstellen, in server/app.py per app.include_router registrieren und mit TestClient testen. Modul-ID, Name, Icon, Einstellungen, Rechte, Cache-Limit, Offline-Regel, Mindestversion und Bytebudget im Modul dokumentieren. Solange keine Autorisierung existiert, nur öffentliche Testdaten ausliefern. Für RH1 ist der Vertrag fest im Client implementiert. Für 0.2 sind generische Textlisten mit Cursor geplant, komplexe Bedienung erfordert eine neue JAR.

Referenzen für [HTTP-Verbindungen](https://docs.oracle.com/javame/config/cldc/ref-impl/midp2.0/jsr118/javax/microedition/io/HttpConnection.html), [Timeout-Anforderung](https://docs.oracle.com/javame/config/cldc/ref-impl/midp2.0/jsr118/javax/microedition/io/Connector.html) und [Java-ME-Preverification](https://www.guardsquare.com/manual/configuration/usage).
