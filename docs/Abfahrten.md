# Abfahrten

Busse, Trams, U-Bahnen, S-Bahnen und Fähren an ausgewählten Haltestellen, mit Echtzeitdaten, soweit der Verkehrsbetrieb sie liefert. Google ist nicht erforderlich, das W995 muss gekoppelt sein.

## Nach Hause ab 0.24.0

Server und JAR gemeinsam aktualisieren, zuerst den Server.

1. Im Dashboard unter **Abfahrten → Nach Hause** Straße, Hausnummer und Ort suchen und den richtigen Treffer übernehmen.
2. Am W995 eine Haltestelle öffnen, egal ob Favorit, **In der Nähe** oder von der **Karte**. In den Optionen oder unter **5 → Richtung** den Punkt **Nach Hause** wählen.

Start ist die geöffnete Haltestelle. Die Übersicht zeigt bis zu sechs Verbindungen mit Abfahrt, Ankunft, Linien und Dauer. Ist der Weg zu Fuß in höchstens 30 Minuten zu schaffen, steht er oben. Die Mitteltaste öffnet Umstiege, Steige und Fußwege, links und rechts wechseln die Verbindung, **0** sucht neu. Gesucht werden Verbindungen mit allen Linien des Nahverkehrs, auch wenn der Favorit nur einzelne Linien enthält. Verbindungen mit gemeldetem Ausfall fehlen.

Bei hvv-Haltestellen sucht der hvv die Verbindung, sonst Transitous. Die Adresse liegt mit `RH_KEY` verschlüsselt auf dem Server. Der Fahrplandienst erhält sie bei der Adresssuche und danach bei jeder Abfrage ihre Koordinaten zusammen mit der Haltestelle. Nach einem Wechsel von `RH_KEY` die Adresse neu eingeben.

### Kurzinfo im Hauptmenü ab 0.28.0

Ist eine Heimatadresse eingetragen, zeigt die Kurzinfo bei „Abfahrten“ die nächste Fahrt der gespeicherten Haltestelle, die in Luftlinie am nächsten an der Adresse liegt, mit den dort gewählten Linien und Richtungen. Welche das ist, steht im Dashboard unter **Nach Hause**. Ohne Adresse gilt die früheste Abfahrt aller gespeicherten Haltestellen. Haltestellen aus **In der Nähe** und gefilterte Richtungen ändern die Kurzinfo nicht.

Die Lage jeder gespeicherten Haltestelle fragt der Server einmal beim Fahrplandienst ab. Die Entfernung rechnet er selbst aus, die Heimatadresse geht dafür nicht hinaus.

## Richtung wählen ab 0.22.0

Auf einer Abfahrtstafel **5** drücken oder **Richtung** öffnen und die Richtung mit der Mitteltaste bestätigen. Die grüne Leiste zeigt den aktiven Filter. **0** aktualisiert die gefilterte Ansicht. Mit **5 → Alle** kehrt die vollständige Tafel zurück.

Ab Server 0.24.1 steht jede Richtung nur einmal in der Liste. Zusammen gehören alle Fahrten mit derselben nächsten Haltestelle, zum Beispiel **über Krankenhaus Mariahilf · 141, 146, 241**, auch Kurzfahrten und Linien mit verschiedenen Zielen. Fährt in eine Richtung nur ein Ziel, steht dort dessen Name. Einzelne Ziele innerhalb einer Richtung stehen nicht mehr extra. An großen Bahnhöfen bleiben mehrere Richtungen, weil Linien an verschiedenen Haltestellen weiterfahren.

Die nächste Haltestelle liefert der Fahrplandienst. Beim hvv fragt der Server sie je Linie und Ziel einmal ab, höchstens 15 auf einmal, und merkt sie sich zwölf Stunden. Das erste Öffnen kann deshalb etwas länger dauern. Fehlt die Angabe oder fahren alle Fahrten zur selben nächsten Haltestelle, stehen die Ziele einzeln.

Die Auswahl ist vorübergehend. Bei Favoriten bleiben die gespeicherten Einschränkungen auch unter **Alle** gültig. Auf der Karte und bei **In der Nähe** stehen alle gemeldeten Linien zur Wahl.

## Favoriten am W995 ab 0.21.0

Server und JAR gemeinsam aktualisieren. Das gekoppelte Handy und das Dashboard bearbeiten dieselbe Liste. Wer das entsperrte W995 nutzt, kann die Favoriten ändern.

1. Auf der **Karte** eine Haltestelle mit der Mitteltaste öffnen oder unter **Abfahrten → In der Nähe** auswählen.
2. Auf der Abfahrtstafel **Favorit** wählen. Mit der Mitteltaste einzelne Linien und Richtungen ankreuzen und **Speichern** wählen. Die Suche und die Karte zeigen weiterhin alle Abfahrten.
3. Unter **Abfahrten** mit links oder rechts den Favoriten aufrufen. **Favorit** öffnet die vorausgewählten Richtungen. Häkchen ändern und speichern oder **Entfernen → Ja, entfernen** wählen. Zurück bricht die Bestätigung ab.

Bis zu sechs Haltestellen mit je 1 bis 40 Richtungen sind möglich. Das Handy bietet maximal 256 Richtungen zur Auswahl an, gespeicherte haben Vorrang. Bei Ausfall der Fahrplanauskunft bleiben gespeicherte Richtungen bearbeitbar. Die Auswahl läuft nach zehn Minuten ab.

## Einrichten

1. In der .env `RH_CONTACT` mit einer E-Mail-Adresse oder Webseite des Betreibers setzen, ohne Leerzeichen. Der Fahrplandienst Transitous verlangt diese Angabe. Sie wird bei jeder Fahrplanabfrage übertragen, zusammen mit Suchtext oder Haltestelle. Ohne Angabe sendet RetroHub keine Abfragen. Im PC-Betrieb vor dem Start `$env:RH_CONTACT="..."` setzen.
2. App mit `docker compose up -d --build app` neu starten.
3. Im Dashboard **Abfahrten** öffnen, Haltestelle mit Ort suchen, Linien und Richtungen ankreuzen und speichern. Bis zu sechs Haltestellen, die Reihenfolge gilt auch am Handy.

Die Linienauswahl entsteht aus den aktuellen Fahrten und dem nächsten Werktag ab 7 und 16 Uhr. Fehlt eine Linie, etwa ein Schulbus in den Ferien, später über **Linien ändern** ergänzen. Gespeicherte Richtungen bleiben erhalten. Eine Richtung umfasst alle Fahrtziele der Linie in dieser Richtung, auch verkürzte Fahrten. Findet eine Haltestelle nach einem Fahrplanwechsel nichts mehr, neu suchen und auswählen.

## In der Nähe

Am W995 „Abfahrten“ öffnen und in den Optionen „In der Nähe“ wählen. Die App bestimmt per GPS den Standort und listet die Haltestellen im Umkreis. OK zeigt alle Linien und Richtungen einer Haltestelle, Zurück führt zur Liste und von dort zu den gespeicherten Haltestellen. Taste 0 sucht neu.

- Den Umkreis legt das Dashboard unter Abfahrten fest: 50 bis 1000 m, anfangs 100 m. Entfernungen sind Luftlinie.
- Das Telefon fragt nach der Erlaubnis für den Standort. Während der Ortung stehen Zustand, Sekunden und, falls das Telefon sie meldet, die sichtbaren Satelliten auf dem Bildschirm. Nach drei Minuten bricht die Suche ab. In Gebäuden klappt sie oft nicht. Ein höchstens zwei Minuten alter Standort gilt sofort.
- Ist GPS ungenauer als der Umkreis, fehlen eventuell Haltestellen. Die App zeigt die Genauigkeit an.
- Der Standort geht verschlüsselt an den Server und wird dort nicht gespeichert. Transitous oder hvv erhalten ihn auf etwa 100 m gerundet. Die gefundenen Haltestellen bleiben nur im Arbeitsspeicher.

## Hamburg mit hvv-Daten

Transitous kann einzelne Linien auslassen. Seit dem 13.12.2026 fehlte dort zum Beispiel die Linie 141. Für das hvv-Gebiet lässt sich die offizielle Geofox-API ergänzen.

1. Zugang formlos per E-Mail an api@hochbahn.de beantragen, mit Ansprechpartner und kurzer Beschreibung des Vorhabens. Es gibt keinen Anspruch auf einen Zugang. Vorher die [Nutzungsbedingungen](https://www.hvv.de/de/fahrplaene/abruf-fahrplaninfos/datenabruf) lesen.
2. In der .env `RH_HVV_USER` und `RH_HVV_PASSWORD` setzen, das Passwort in einfachen Anführungszeichen. Beide bleiben auf dem Server. App mit `docker compose up -d --build app` neu starten.
3. Haltestelle neu suchen und den Treffer mit „hvv“ wählen. Bestehende Haltestellen behalten ihre bisherige Quelle, bei Bedarf danach entfernen.

Ist nur der hvv eingerichtet, ist `RH_CONTACT` nicht erforderlich. Der hvv sperrt Zugänge mit durchschnittlich mehr als einem Aufruf pro Sekunde. RetroHub fragt nur beim Einrichten und beim Laden am Handy ab.

## Linienfarben

Transitous liefert für viele Städte die Farben der Verkehrsbetriebe. Für Hamburg fragt der Server den öffentlichen Symboldienst des hvv ab (cloud.geofox.de), dafür ist kein Zugang nötig. Übertragen wird nur die Liniennummer. Farbe und Form bleiben 30 Tage gespeichert, bei einem Ausfall gilt der letzte Stand. Ohne Angabe bleibt das Schild gelb.

Farben am Handy brauchen App und Server ab 0.3.2. Zuerst den Server aktualisieren, dann die App. Ältere Apps laufen mit dem neuen Server ohne Farben weiter.

## Am W995

**Abfahrten** zeigt pro Haltestelle bis zu acht Fahrten der nächsten 24 Stunden. Links und rechts wechseln die Haltestelle, hoch und runter blättern, 0 lädt neu. Die Minuten laufen ohne Netzverkehr weiter, abgefahrene Fahrten verschwinden. Nach drei Minuten erinnert die Fußzeile ans Neuladen. „Plan“ bedeutet keine Echtzeitdaten.

## Technik und Datenquelle

Der Befehl „bus 3“ ergänzt den Kopf der farbigen Tafel um eine Referenz zur gespeicherten Liste. Die verschlüsselten Anfragen mit „fav“ beziehen sich auf Treffer der Karte, der Umkreissuche oder dieser Liste. Der Server prüft die Auswahl vor jeder Handyänderung gegen den gespeicherten Stand.

server/transit.py ruft /api/v1/geocode und /api/v6/stoptimes von [Transitous](https://transitous.org/) ab. Abfahrten bleiben 30 Sekunden im Arbeitsspeicher, die Auswahl liegt in der SQLite-Tabelle transit. Das Handy sendet den Befehl bus über den verschlüsselten Endpunkt POST /v1/sync. Antwort ist höchstens 4500 Byte groß: `B`, Uhrzeit, dann je Haltestelle `H`, Name, ok oder error, Datenquelle und Zeilen mit Linie, erwarteter Zeit, Minuten, Status (`P` Plan, `L` mit Verspätung in Minuten, `X` Ausfall) und Ziel.

`bus 2` ergänzt jede Zeile um Hintergrund, Schriftfarbe und Form (h Sechseck, r Rechteck, p Pille, f Fähre, o neutral), leer ohne Angabe. server/linestyle.py bestimmt die Werte.

`near Breite Länge Genauigkeit` (Grad mal 100000, Meter) liefert die Haltestellen als Liste, `stop Nummer` die Abfahrten eines Eintrags im Format von `bus 2`. mobile/jsr179 enthält nur Signaturen der Standort-API zum Übersetzen.

server/hvv.py ruft checkName und departureList der [Geofox-API](https://gti.geofox.de/) auf, signiert mit HMAC-SHA1 nach Vorgabe des Anbieters.

Transitous ist ein ehrenamtlicher Dienst ohne Verfügbarkeitszusage. Die [Nutzungsregeln](https://transitous.org/api/) erlauben nur nichtkommerzielle Open-Source-Projekte mit veröffentlichtem Code. RetroHub steht dafür unter der [MIT-Lizenz](../LICENSE). [Quellen](https://transitous.org/sources/), Kartendaten © [OpenStreetMap-Mitwirkende](https://www.openstreetmap.org/copyright).
