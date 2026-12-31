# RetroHub 0.34.1

## Hauptmenü auf dem W995

Unter **Optionen → Hauptmenü** stehen Icon-Raster, Dashboard, Kacheln, Walkman-Karussell und klassische Liste zur Wahl. Beim ersten Start ist das Raster aktiv. Die Ansicht bleibt beim Neustart erhalten. Mit dem Steuerkreuz auswählen und mit der Mitte öffnen. Die linke Auswahltaste zeigt „Optionen“. Die Zifferntasten 1 bis 9 öffnen in den vier neuen Ansichten die sichtbaren Apps in der festgelegten Reihenfolge.

Unter **W995 & Konten → Hauptmenü anpassen** im Dashboard Apps am Griff ziehen oder per Pfeil verschieben. Haken entfernen, um eine App auszublenden. Mindestens eine App muss sichtbar bleiben. Auch nach **Standard wiederherstellen** erst **Speichern** wählen. Das Menü gilt für alle Geräte dieses Servers. Ausblenden lässt Berechtigungen, Hintergrundabrufe und Daten unverändert.

Mit gespeicherter Kopplung und aktivem Startabruf wird das Menü beim App-Start verschlüsselt übernommen. Alternativ **Optionen → App-Menü laden** wählen. Das W995 merkt sich die letzte erfolgreiche Konfiguration für den eingestellten Server auch offline.

**Optionen → Menüvorschau** steuert die persönlichen Hinweise. Standardmäßig sind Termintitel direkt auf dem Hauptbildschirm sichtbar. „Ohne Termintitel“ zeigt die Anzahl der heutigen Termine. „Aus“ lässt Wetter und App-Beschriftungen stehen. Ein Wechsel der Vorschau löscht die bisherigen Hinweise. Die neue Auswahl greift beim nächsten Start oder Aufruf eines Dienstes.

Bei dauerhafter Kopplung und aktivem Startabruf werden für die Vorschau Kalender, Aufgaben und gespeicherte Abfahrten nacheinander verschlüsselt abgerufen. Das kann zusätzliche Daten und Zeit kosten. Öffnest du frühzeitig einen Dienst, haben deine Eingaben Vorrang vor den noch ausstehenden Abrufen. Das Menü zeigt Momentaufnahmen. Die Monatsübersicht liefert höchstens zwei Termintitel pro Tag. Ohne gewählte Aufgabenliste erscheint die Zahl der Listen. Die Abfahrtsvorschau zeigt die nächste Fahrt der gespeicherten Haltestelle, die am nächsten an der Heimatadresse liegt, ohne Adresse die früheste aller Haltestellen. Ausfälle überspringt sie. Der Fotostatus erscheint erst nach der manuellen Prüfung. Für Podcasts nutzt die App lokal gespeicherte Hörpositionen.

## Download-Center

Auf dem W995 **Optionen → Download-Center** öffnen. Bei einer Podcastfolge **Laden** oder in der Kartenliste **Diese laden** bzw. **Alle laden** wählen. Das Download-Center zeigt die Warteschlange und die letzten zwölf Ergebnisse der laufenden Sitzung.

- **Zurück** lässt die Übertragungen weiterlaufen. Die App bleibt benutzbar. **Details → Abbrechen** stoppt einen Auftrag.
- **Minimieren** (als Taste **Mini**) bittet das Telefon um Hintergrundbetrieb. Falls das Gerät die App anhält oder nach einer Berechtigung fragt, kann der Download warten oder abbrechen. **Beenden** beendet auch die Warteschlange.
- Nach dem letzten Auftrag bittet RetroHub bei minimierter App um eine Java-Meldung. Das Telefon kann diese erst bei der Rückkehr anzeigen. Im Vordergrund fordert die App eine kurze Vibration an.
- Kartenpakete und Podcastfolgen nutzen auch Mobilfunk. Es können Datenkosten entstehen. Die Foto-Sicherung prüft weiterhin auf WLAN.

Das Download-Center funktioniert mit Servern ab 0.18.0.

## Karten

Im [Dashboard](https://retrohub.fotosvorju.de/maps) Ort und Umkreis wählen. Der Server zeichnet die Karte, das W995 lädt sie über WLAN oder Mobilfunk auf die Speicherkarte und zeigt sie offline mit Straßensuche und Läden samt Öffnungszeiten. Den Kartentyp **Wandern** gibt es mit Routen, Gipfeln und Hütten. Ab 0.20.0 **Server und JAR gemeinsam aktualisieren**. **Optionen → Einblenden** zeigt Haltestellen und Läden und lädt automatisch nach beim Verschieben und beim Folgen des Standorts, auch über Mobilfunk. Die letzten sechs Bereiche bleiben während der Anzeige im Speicher. Die Mitte öffnet Abfahrten ohne Favoritenfilter. Auf Wunsch lädt es fehlende Kartenteile übers Netz nach. [Einrichtung, Bedienung und Grenzen](docs/Karten.md)

## Podcasts

Im [Dashboard](https://retrohub.fotosvorju.de/podcasts) Brainpain oder Gemischtes Hack abonnieren oder per Namen suchen. Auf dem W995 unter **Podcasts → Abos** mit **1** zur neuesten und mit **9** zur ältesten Folge springen, Folgen herunterladen und offline unter **Weiterhören** fortsetzen. [Einrichtung, Speicher und Hörstand](docs/Podcasts.md)

Das W995 lässt sich im heimischen WLAN mit dem PC oder direkt mit dem eigenen Server nutzen. Für den Server gilt [W995 mit dem Server verbinden](docs/Betrieb.md#w995-mit-dem-server-verbinden), auch unterwegs und ohne PC.

## Abfahrten

Haltestellen, Linien und Richtungen im Dashboard oder direkt am gekoppelten W995 auswählen. Auf der Abfahrtstafel **Favorit** öffnen, um die Auswahl zu speichern, zu ändern oder zu entfernen. Mit **5 → Richtung** eine Fahrtrichtung wählen, zum Beispiel „über Krankenhaus Mariahilf“, oder mit **Alle** wieder alle passenden Abfahrten sehen. Zusammengefasste Richtungen brauchen den Server 0.23.0 und das JAR ab 0.22.0. **Nach Hause** zeigt die nächsten Verbindungen von der geöffneten Haltestelle zur Heimatadresse aus dem Dashboard (Server und JAR ab 0.24.0). Einrichtung und Datenquelle unter [Abfahrten](docs/Abfahrten.md).

Fragen an ChatGPT über den eigenen Tarif, ohne API-Schlüssel: [ChatGPT](docs/ChatGPT.md).

Kamerafotos im WLAN zu Google Fotos hochladen, danach auf Wunsch vom Handy löschen. Eine Übersicht zeigt Handy- und Cloud-Fotos zusammen, auch über EDGE: [Fotos](docs/Fotos.md).

## Kalender, Google Tasks und Kontakte

Unter [W995 & Konten](http://127.0.0.1:18767/integrations) Kalender, Tasks und Kontakte einzeln verbinden, pausieren oder trennen. Dafür einmalig einen [Google-Webclient einrichten](docs/Google.md). Anschließend [W995 koppeln und synchronisieren](docs/Kopplung.md). Optional bleibt das W995 nach dem Neustart gekoppelt. Die automatische Freigabe erfordert Windows und einen vertrauenswürdigen PC.

## Wetter im heimischen WLAN

Nach der Python-Einrichtung unten statt lan_test.py den folgenden Befehl ausführen. Die Beispieladressen durch die privaten IPv4-Adressen von PC und W995 ersetzen.

```powershell
.venv/Scripts/python local_weather.py 192.168.1.10 192.168.1.23
```

1. Am PC [lokales Dashboard](http://127.0.0.1:18767/) öffnen. Deutsche PLZ eingeben, **Ort suchen** wählen und den gewünschten Treffer mit **Übernehmen** speichern. Spätere Änderungen funktionieren genauso.
2. Die neue JAR als Update installieren und vorhandene Anwendungsdaten behalten. Serveradresse wie beim WLAN-Test prüfen.
3. **Wetter → Neu laden** abrufen. Die Ansicht zeigt zuerst die letzte gespeicherte Vorhersage, auch offline. Bei mehreren Orten mit links und rechts wechseln. Nach Änderungen im Dashboard erneut aktualisieren. Die fünf Tage beginnen mit dem Datum der Vorhersage. Mit Hoch/Runter einen Tag markieren, um die Wetterlage unten zu lesen. Die Mitte hebt die Auswahl auf. Die Prozentzahl ist die maximale Niederschlagswahrscheinlichkeit des Tages.

Die lokale Vorschau nutzt HTTP ausschließlich auf Loopback für das Dashboard. Alle lokalen Benutzer dieses PCs können den Ort ändern. Nur auf einem vertrauenswürdigen PC einsetzen. Im WLAN gilt der IP-Filter für beide Handy-Endpunkte, der Ortsname ist im Klartext sichtbar. Keine Portweiterleitung. Der Testserver endet mit Strg+C im Terminal.

Im Docker-Betrieb bleibt das Dashboard hinter HTTPS und Basic Auth. Der Wetterpfad ist dort ebenfalls geschützt. Ein gekoppeltes W995 erhält das Wetter stattdessen über die verschlüsselte Geräteverbindung. Der konfigurierte Ort wird nicht öffentlich abrufbar.

## Verbindungstest für Java ME

Das W995 fordert per Tastendruck eine kleine öffentliche Testantwort an. 21 °C ist ein fester Prüfwert. Das Dashboard zählt erzeugte Antworten einschließlich abgebrochener Übertragungen. Der Verbindungstest benötigt keine externen Dienste.

## Erster Test am W995

1. PC und Handy in dasselbe vertrauenswürdige WLAN bringen. Private IPv4-Adressen im Router prüfen. Geräte müssen sich gegenseitig erreichen können.
2. Im Projektordner unter Windows mit Python 3.13 ausführen. Die zwei Beispieladressen durch PC und Handy in dieser Reihenfolge ersetzen. Bei bereits eingerichteter Umgebung genügt die letzte Zeile.

```powershell
python -m venv .venv
.venv/Scripts/python -m pip install -r requirements-dev.txt
.venv/Scripts/python lan_test.py 192.168.1.10 192.168.1.23
```

3. [RetroHub.jar](dist/RetroHub.jar) und [RetroHub.jad](dist/RetroHub.jad) unverändert zusammen per USB oder Bluetooth übertragen. JAD öffnen, alternativ JAR direkt installieren. Testversion ist unsigniert. Falls das Telefon die Installation ablehnt, genaue Meldung festhalten.
4. Im Hauptmenü über die Auswahltaste **Optionen → Server einstellen** die vom PC ausgegebene Adresse mit Port 18766 speichern. Der voreingestellte Beispielhost ist ein Platzhalter. **Verbindung testen** wählen, WLAN auswählen und Netzzugriff für diesen Test erlauben. Erwartet werden 21 °C, 22 B und Laufzeit. Bei Timeout WLAN-Isolation und Firewall prüfen. Keine öffentliche Portweiterleitung einrichten.
5. Unter Geräteinfo Plattform, Profile, freien Heap und nutzbare Fläche notieren. App neu starten und prüfen, ob die Adresse erhalten bleibt. Test mit ausgeschaltetem WLAN ohne Mobilfunk wiederholen. Fehlermeldung und Wartezeit protokollieren. Mit Strg+C den PC-Test beenden.

Beide Startvarianten verwenden retrohub.sqlite. Nur local_weather.py bietet das PC-Dashboard. Die IP-Filterung ist keine Authentifizierung. HTTP ausschließlich für diesen anonymen Test verwenden.

## Build und Regression

JDK 21 mit java und javac im PATH, Python 3.13. Die erste Ausführung lädt die in mobile/tools.lock festgelegten Werkzeuge von Maven Central und prüft SHA-256. Die Hashes stammen vom Erstdownload. Die MicroEmulator-API-JARs bilden das SDK für CLDC 1.1 und MIDP 2.0. ECJ 4.6.1 kompiliert gegen diesen Bootclasspath auf 45.3, ProGuard 6.2.2 erzeugt CLDC-StackMaps. Kein Hersteller-SDK. Die geradlinige anonyme Callback-Klasse benötigt keine Sprungziele. Build-Ausgaben in dist sind lokal und nicht versioniert.

```powershell
python mobile/build.py
.venv/Scripts/python -m pytest -q
docker compose -f compose.yaml -f compose.local.yaml -p retrohub-test02 up -d --build
python tests/smoke.py
docker compose -f compose.yaml -f compose.local.yaml -p retrohub-test02 stop
```

Der Smoke-Test startet einen Test-MIDlet als Unterklasse aus dem Klassenpfad mit der gebauten JAR, öffnet das Menü und ruft die echte Netzwerkfunktion auf. Er benötigt freie Loopback-Ports 18765 (Container) und 18766 (Messproxy). Der Test beendet die Emulator-JVM nach vier Sekunden. Installation, Tastendrücke, Java-Sicherheitsdialoge und Hersteller-TLS sind damit noch offen.

[Betrieb, Sicherungen und Updates](docs/Betrieb.md) · [Protokoll, Messungen und Sicherheitsgrenzen](docs/Technik.md) · [Änderungen und Roadmap](CHANGELOG.md)

## Lizenz

Der eigene Code steht unter der [MIT-Lizenz](LICENSE). Davon ausgenommen sind Bestandteile Dritter: das Ortsverzeichnis server/DE.zip von [GeoNames](https://www.geonames.org/) unter CC BY 4.0 sowie Bouncy Castle und ZXing in der JAR, deren Lizenztexte dort beiliegen.
