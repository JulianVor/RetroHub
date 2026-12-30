# Offline-Karten auf dem W995

Server und JAR gemeinsam auf 0.33.0 aktualisieren. Kopplung, Caddy und Google-Freigaben bleiben unverändert. Es wird kein Schlüssel und kein Konto benötigt. Der Container darf jetzt 512 MB statt 256 MB Arbeitsspeicher nutzen, weil er die Karten selbst zeichnet.

## Einrichten

1. Im Dashboard **Karten** öffnen, Postleitzahl oder Ort suchen, Kartentyp, Umkreis und Detailstufe wählen, **Karte erstellen**. Für Ziele außerhalb Deutschlands Koordinaten eingeben, zum Beispiel `48.8584, 2.2945`.
2. Der Server lädt das Gebiet und zeichnet es. Das dauert je nach Größe einige Minuten. Die Seite aktualisiert sich dabei selbst und kann geschlossen werden.
3. Am W995 **Karten** öffnen (Taste **9**). Ist noch keine Karte auf dem Handy, fragt die App den Server von allein. Sonst **Aktualisieren** wählen. Neue Karten mit der Mitteltaste laden, Speicherzugriff erlauben.
4. Zum Aktualisieren im Dashboard **Kartendaten erneuern**, danach am Handy **Aktualisieren** und **Diese laden** oder **Alle laden**. Übertragen werden nur Kartenteile, die sich geändert haben.

Ein abgebrochener Download geht beim nächsten Laden dort weiter, wo er aufgehört hat.

## Bedienung

- **Pfeile** oder **2 4 6 8** verschieben, **1** oder **\*** weiter weg, **3** oder **#** näher heran, **0** ganze Karte.
- **Querformat ab 0.31.0:** Handy auf die Seite drehen, links oder rechts herum. Die Karte dreht nach etwa einer halben Sekunde mit und füllt den ganzen Bildschirm. Pfeile und Zifferntasten zum Verschieben folgen der Drehung, die Tasten unter dem Bildschirm behalten ihre Aufgabe, nur ihre Beschriftung fehlt. Listen und Menüs bleiben im Hochformat. Flach auf dem Tisch bleibt die letzte Ansicht. **Optionen → Einstellungen → Drehung** wechselt zwischen Automatisch, Querformat und Hochformat und gilt, bis die Karten geschlossen werden. Fragt das Handy nach dem Zugriff auf den Sensor, bitte erlauben.
- **Mitteltaste** oder **5**: ungefähren Standort über die Mobilfunkzelle zeigen und ihm folgen. Der blaue Kreis zeigt die Ungenauigkeit. Das braucht Kopplung und Netz, gefragt wird nur bei einer neuen Zelle. Wer die Karte verschiebt, schaut frei, ein weiterer Druck springt zurück.
- **Optionen → GPS einschalten** gibt es weiterhin für den genauen Standort, etwa beim Wandern. Ohne Kopplung startet die Mitteltaste GPS. Ist der ungefähre Standort an, ihn dort zuerst ausschalten. Beides endet beim Verlassen der Karte.
- **Optionen → Straße oder Ort suchen** findet Straßen, Orte, Bahnhöfe und wichtige Ziele der Karte ohne Netz. Die Zahl dahinter ist die Luftlinie ab Standort oder Kartenmitte. Hausnummern findet die Suche nicht.
- Die zuletzt gezeigte Stelle bleibt je Karte gespeichert.

## Haltestellen und Abfahrten ab 0.20.0

1. Einen Ausschnitt auf der Standard-, Wander- oder Online-Karte wählen, unter **Optionen → Einblenden** die **Haltestellen** ankreuzen und **Anzeigen** drücken. Das Folgen des Standorts bleibt dabei aktiv, sofern es eingeschaltet ist. Die Haltestellen erscheinen mit gelb-grünem H, die ausgewählte Haltestelle in Blau und Weiß mit Namen.
2. **7 / 9** wechselt zwischen sichtbaren Treffern. Beim Verschieben und Zoomen wird die nächste geladene Haltestelle zur Kartenmitte ausgewählt. Bei sichtbarer Karte lädt RetroHub nach einer kurzen Pause automatisch nach, sobald der bisherige Bereich beim Verschieben, Herauszoomen oder durch Bewegung verlassen wird. **Optionen → Eingeblendetes neu laden** erzwingt eine Aktualisierung, etwa nach einem Netzausfall.
3. **Mitte** öffnet die Abfahrten ohne die Filter der Favoriten. Unter **Favorit** lassen sich [Linien und Richtungen speichern oder entfernen](Abfahrten.md). **5** öffnet auf der Abfahrtstafel die Zielliste mit den Linien. **Alle** hebt die Auswahl auf. **Hoch / runter** scrollt, **links / rechts** wechselt bei mehr als 16 passenden Fahrten die Seite. **0** lädt die erste Seite erneut. **Zurück** kehrt zur Karte zurück.
4. Auf der Karte selbst bleibt **5** für den Standort verfügbar. Das Häkchen unter **Optionen → Einblenden** zu entfernen stoppt das Nachladen und leert den Zwischenspeicher auf dem Handy. Ist nichts mehr eingeblendet, zeigt die Mitteltaste wieder den Standort.

Das W995 merkt sich die letzten sechs abgerufenen Bereiche mit einem Rand um den Bildschirm, solange die Karte offen und die Anzeige aktiv bleibt. Bereits geladene Marker sind auch ohne Netz nutzbar. Neue Bereiche und Abfahrten erfordern eine Kopplung und Netz, auch bei Offline-Karten. Es können Mobilfunkkosten entstehen. Vorhandene Kartenpakete bleiben verwendbar. RetroHub überträgt den Ausschnitt verschlüsselt zum Server. Dieser fragt mit der auf drei Nachkommastellen gerundeten Kartenmitte beim konfigurierten Anbieter (hvv, alternativ Transitous) an. Die Suche liefert bis zu 50 Treffer im Ausschnitt nahe der Mitte (rund 1,1 km Suchradius, unabhängig vom eingestellten Umkreis). Bei großen Ausschnitten die gewünschte Stelle in die Mitte schieben und näher heranzoomen. Die Treffer bleiben nur vorübergehend im Speicher.

Die Tafel zeigt die vom Anbieter gelieferten kommenden Abfahrten innerhalb der nächsten 24 Stunden. Der tatsächliche Zeitraum hängt von der Haltestelle und den Antwortgrenzen des Anbieters ab. Ergebnisse können bis zu 30 Sekunden zwischengespeichert sein.

## Läden und Öffnungszeiten

Karten aus 0.13.0 enthalten noch keine Läden. Im Dashboard einmal **Kartendaten erneuern**, danach am Handy **Aktualisieren** und **Diese laden**.

**Auf der Karte ab 0.33.0**

1. **Optionen → Einblenden** öffnen, mit der Mitteltaste eine oder mehrere Gruppen ankreuzen, zum Beispiel Restaurant und Imbiss, auch zusammen mit Haltestellen. Die linke Taste **Anzeigen** übernimmt die Auswahl. **Nur geöffnete Läden** blendet geschlossene und ungewisse aus.
2. Jede Gruppe hat ein eigenes Symbol. Der Punkt daran ist grün bei geöffnet, gelb bei höchstens 30 Minuten bis Ladenschluss und rot bei geschlossen. Ohne Punkt sind die Zeiten ungewiss.
3. **7 / 9** wechselt zwischen den sichtbaren Treffern, oben oder unten stehen Name und Öffnungszeit. Die **Mitteltaste** öffnet die Details, bei Haltestellen die Abfahrten.
4. Beim Verschieben lädt die Karte nach. Gezeigt werden je Gruppe die nächsten bis zu 50 Läden um die Kartenmitte, bei mehr als drei Gruppen weniger je Gruppe, mindestens 15. In dichten Gegenden näher heranzoomen.
5. **Optionen → Eingeblendete Läden als Liste** zeigt dieselben Läden nach Entfernung sortiert.

Innerhalb einer Offline-Karte mit Läden kommt alles von der Speicherkarte. Sonst lädt das Handy übers Netz, bis zu 24 KB je Gruppe und Abruf. Über Mobilfunk deshalb nur wenige Gruppen ankreuzen.

**Nach Name suchen**

1. **Optionen → Läden nach Name suchen** findet Namen und Küchen wie Edeka oder Pizza.
2. Die Liste zeigt die 50 nächsten Treffer ab dem Standort, ohne Standort ab der Kartenmitte. Grün ist geöffnet, gelb schließt in höchstens 30 Minuten, rot ist geschlossen, grau ist ungewiss.
3. Linke Taste: **Nur offene**. Ungewisse Läden fehlen dann. Mitteltaste: Details mit Adresse, allen Zeiten, **Auf der Karte** und **Anrufen**, falls eine Nummer eingetragen ist.
4. **Optionen → Letzte Treffer** führt von der Karte zurück zur Liste.

- Die Angaben pflegen Freiwillige bei OpenStreetMap. Sie können fehlen oder veraltet sein. Bewertungen, Fotos und Auslastung gibt es nicht.
- Gesetzliche Feiertage des Bundeslands sind für das laufende und die zwei folgenden Jahre enthalten. Steht beim Laden keine Feiertagsregel, zeigt die App „Zeiten unsicher“. Heiligabend und Silvester erscheinen mit einem Hinweis, dass vieles früher schließt.
- Saisonale oder frei formulierte Zeiten stehen als Text in den Details.
- Es zählen Uhrzeit und Datum des Handys.
- **Kartendaten erneuern** holt die Läden immer neu, auch wenn sich die Karte nicht geändert hat. Das dauert meist unter einer Minute, bei großen Gebieten länger. Ist der Dienst überlastet, bleiben die bisherigen Läden erhalten.

## Wanderkarten

- Im Dashboard beim Anlegen **Wandern** wählen oder eine vorhandene Karte mit **Zu Wandern wechseln** umstellen. Danach am Handy **Aktualisieren** und **Diese laden**. Bis die neue fertig ist, bleibt die bisherige verfügbar.
- Farbige Linien sind markierte Wanderrouten: **rot** Fernwege, **orange** regionale, **violett** örtliche. Laufen mehrere auf demselben Weg, zählt die wichtigste Farbe, Schilder nennen auch die anderen. Hat eine Route keine Nummer, zeigt das Schild ihr gemaltes Wegzeichen, falls es einfach genug ist.
- Gestrichelt sind Pfade und Feldwege. Dreieck: Gipfel, meist mit Höhe. Haus: Hütte, Schutzhütte oder Campingplatz. Stern: Aussicht. Tropfen: Trinkwasser. Blaues Viereck: Parkplatz. Pfeil: Wegweiser. Die Erklärung steht am Handy auch unter **Hilfe und Quelle**.
- **Straße oder Ort suchen** findet dort auch Gipfel und Routen nach Namen und springt zur Stelle nahe der Kartenmitte. Läden und Öffnungszeiten sind ebenfalls enthalten.
- Höhenlinien, Schwierigkeitsgrade und Routenplanung gibt es nicht. Wege und Routen pflegen Freiwillige bei OpenStreetMap, sie können fehlen, gesperrt oder verlegt sein. Im Gelände nicht allein auf die Karte verlassen.
- Die Routen kommen vom selben Dienst wie die Läden. Ist er überlastet, versucht der Server es einige Minuten lang. Klappt es nicht, meldet das Dashboard einen Fehler und eine frühere Karte bleibt nutzbar.
- Online gilt: In der weiten Ansicht erscheint nur eine Auswahl der Routen. Antwortet der Routendienst nicht, zeigt das Handy vorläufige Teile, merkt sie sich nicht und fragt später neu.

## Online nachladen

- **Online-Karte** in der Kartenliste zeigt jede Gegend übers Netz. Sie beginnt am ersten Wetterort des Dashboards. **Ort suchen** kennt Orte und Postleitzahlen in Deutschland, Straßen nur in Offline-Karten.
- In einer Offline-Karte ergänzt **Optionen → Einstellungen → Online nachladen** alles, was ihr fehlt: Gebiete jenseits des Rands, nähere Stufen und Läden. Der Schalter ist zunächst aus und gilt für alle Karten. Offline-Teile haben immer Vorrang.
- Reicht die Detailstufe einer Offline-Karte nicht, einfach weiter heranzoomen. Die App fragt einmal, ob sie online nachladen darf. Bis die genauen Teile da sind, zeigt sie den Ausschnitt vergrößert. Online gibt es eine Stufe mehr als bei „sehr nah“, mit Hausnummern, soweit sie bei OpenStreetMap eingetragen sind.
- Ein Bildschirm braucht je nach Gegend etwa 30 bis 70 KB. Das geht auch über Mobilfunk und kann dort Geld kosten. Bei EDGE sind grob drei bis zehn Sekunden je neuem Ausschnitt zu erwarten (geschätzt). **Hilfe und Quelle** zeigt die geladene Menge seit dem Öffnen.
- Angesehene Teile bleiben bis zu einer Gesamtgröße von 60 MB auf der Speicherkarte und werden mit Netz nach 60 Tagen erneuert. Auf dem Eintrag Online-Karte leert **Vom Handy löschen** den Speicher.
- Läden kommen online aus einem Umkreis von etwa 4 km. Die erste Suche in einer Gegend dauert einige Sekunden, bei überlastetem Dienst bis zu einer Minute.
- Ohne Verbindung versucht es die Karte nach 5 Sekunden erneut, danach in wachsenden Abständen bis zu einer Minute.

## Größe

| Gebiet | Umkreis | Detail | Größe |
| --- | --- | --- | --- |
| Hamburg | 5 km | sehr nah | etwa 13 MB |
| Brocken, Wanderkarte | 5 km | sehr nah | etwa 3 MB |
| Hamburg | 20 km (nur gemessen, nicht wählbar) | normal | etwa 41 MB |

Auf dem Land sind Karten deutlich kleiner. Höchstens acht Karten, bis 15 km Umkreis, die Stufe „sehr nah“ bis 10 km.

## Grenzen und Datenschutz

- Keine Routenplanung, keine Abbiegehinweise und kein Verkehr.
- Ab 0.19.0 laufen Kartenpakete im Download-Center auch über Mobilfunk. Die ausgewählte Karte wird bis zum Abschluss für andere Zugriffe gesperrt.
- Die Dateien liegen auf der Speicherkarte unter Music/RetroHub/maps, damit nur ein Ordner freigegeben werden muss. **Vom Handy löschen** entfernt sie wieder.
- Ohne Online-Karte, Online-Nachladen und Haltestellenabfrage bleibt der Standort in der Kartenansicht auf dem Handy. Online erfährt der eigene Server den sichtbaren Ausschnitt und bei der Ladensuche die Position. OpenFreeMap und private.coffee sehen nur die Server-IP und das ungefähre Gebiet. RetroHub speichert Positionen nicht dauerhaft, der Server hält Kartenteile und Ladenlisten nur im Arbeitsspeicher.
- Der Server ruft Kacheln bei OpenFreeMap ab. Der Anbieter sieht die Server-IP und das gewählte Gebiet. RetroHub hält dessen Regeln für Offline-Karten ein: höchstens 3.000 Kacheln und 50 MB je Karte, höchstens vier Abrufe gleichzeitig (RetroHub nutzt drei), nur nach einem Klick.
- Die fertigen Karten liegen im Datenvolume unter maps und sind nicht in einer reinen SQLite-Sicherung enthalten. Nach einem Restore **Kartendaten erneuern** wählen.

Kartendaten: [OpenFreeMap](https://openfreemap.org/) [© OpenMapTiles](https://www.openmaptiles.org/) Data from [OpenStreetMap](https://www.openstreetmap.org/copyright). Schrift: DejaVu, Lizenz in server/fonts.

## Technik

server/map_places.py fragt Läden bei der Overpass-Instanz von private.coffee ab, die laut OpenStreetMap-Wiki für beliebige Projekte offen ist. Dieser Anbieter sieht die Server-IP und das Gebiet. Die Läden bilden einen eigenen Block der Karte, die Öffnungszeiten sind für das Handy in Minuten je Wochentag umgerechnet.

server/map_build.py läuft je Karte als eigener Prozess, liest Vektorkacheln der Stufen 10 bis 14 und zeichnet daraus mit Pillow PNG-Kacheln bis Stufe 15 oder 16. Je 4 × 4 Kacheln bilden einen Block mit Prüfsumme. Das Handy holt mit `map list` die Blockliste und mit `map next` die fehlenden Blöcke in verschlüsselten Teilen von höchstens 32 KB über /v1/sync.

server/map_trails.py holt die Wanderrouten bei Overpass, weil die Vektorkacheln nur Wege mit Namen kennen. Die Routen der genauesten Stufe gelten für alle Zoomstufen.

server/map_live.py zeichnet einzelne Kacheln mit einer festen, kleinen Palette auf Abruf. `map live` liefert bis zu vier sichtbare Kacheln in einer Antwort, `map shops` die nächsten Läden. Während der Server arbeitet, antwortet er mit WAIT.
