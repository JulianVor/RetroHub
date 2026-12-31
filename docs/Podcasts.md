# Podcasts auf dem W995

Server und JAR gemeinsam auf 0.11.0 aktualisieren. Die vorhandene Kopplung, Caddy und die Google-Freigaben bleiben unverändert. Es werden keine neuen Umgebungsvariablen oder API-Schlüssel benötigt.

## Einrichten

1. Im HTTPS-Dashboard **Podcasts** öffnen. **Brainpain** oder **Gemischtes Hack** mit einem Klick abonnieren. Für andere Sendungen den Namen eingeben, **Suchen** und beim gewünschten Treffer **Abonnieren** wählen. Nur öffentliche RSS-Feeds mit HTTPS und MP3 werden unterstützt.
2. Auf dem W995 die JAR als Update installieren und vorhandene Daten behalten. Unter **Podcasts → Abos** die Sendung öffnen und eine Folge wählen. **Laden** stellt die Folge ins Download-Center. **Zurück** lässt sie weiterladen. Netzwerk- und Dateizugriff erlauben. Abbrechen verwirft den unvollständigen Download.
3. **Downloads** enthält die gespeicherten Folgen. **Weiterhören** zeigt angefangene Folgen mit ihrer Position in Minuten und Sekunden. Die Wiedergabe in RetroHub funktioniert offline. Mit **Weiter** zur gespeicherten Position springen oder über **Von vorne** neu beginnen. Wenn der Player die Position nicht ansteuern kann, bleibt die Marke erhalten.
4. Beim Pausieren, Verlassen und während der Wiedergabe etwa alle 15 Sekunden wird die Position lokal gespeichert. Das Wiedergabeende markiert die Folge als gehört. Die aktuelle Position wird beim nächsten Aufruf der Abos oder beim Neuladen einer Liste übertragen. Ausstehende lokale Änderungen haben Vorrang. Den Stand einer im Dashboard geänderten Folge übernimmt das W995 beim Öffnen der entsprechenden Aboliste.
5. Die MP3 liegt bevorzugt unter E:/Music/RetroHub, sonst im Unterordner RetroHub des gemeldeten Musikordners. Der Walkman kann sie nach der Medienaktualisierung abspielen. Nur der Player in RetroHub meldet die Position an die App. Nach externem Hören im Dashboard oder in der App selbst **Gehört** markieren.
6. **MP3 löschen** entfernt nach Bestätigung nur die Datei. **Abo beenden** entfernt die Sendung vom Server und lässt Downloads und Hörstände erhalten. Die Liste enthält alle verfügbaren HTTPS-MP3-Folgen aus dem aktuellen Feed. Beim Öffnen nach einer Stunde wird der Feed aktualisiert, über **Abrufen** (linke Taste) auch früher. Ältere Downloads bleiben lokal abspielbar.

## Folgen finden

Beim ersten Öffnen einer bestehenden Sendung unter **Abos** ergänzt der Server das Archiv. Alternativ im Dashboard pro Sendung **Aktualisieren** wählen. Über **Alle Folgen ansehen** lassen sich auch alte Folgen markieren.

Mit **Bis hierhin gehört** markierst du die gewählte Folge und alle darunter stehenden Folgen desselben Abos, auch auf weiteren Seiten. Maßgeblich ist die Reihenfolge im Archiv. Die Bestätigung zeigt, wie viele Folgen sich ändern und ob Hörpositionen verloren gehen. Wer ab einer Folge noch weiterhören möchte, wählt deshalb die Folge direkt darunter. Die Sammelaktion benötigt JavaScript.

- **Hoch und runter** wechseln die Folge, **links und rechts** springen um eine Bildschirmhöhe. Das W995 lädt jeweils zehn Einträge. **1** springt zur neuesten und **9** zur ältesten Folge. Die Mitteltaste öffnet die Details.
- Ein heller Kreis steht für **Offen**, ein gelbes Dreieck mit Zeitangabe für **Weiter** und ein grüner Haken für **Gehört**.
- Die Bilder laden im Hintergrund. Fehlt ein Folgenbild, versucht RetroHub das Bild der Sendung. Ohne Bild erscheint auf dem W995 eine Schallwelle. Mehrere Folgen können dasselbe Motiv haben.
- Der Server ruft öffentliche HTTPS-Bildquellen ab und speichert bis zu 512 Vorschaubilder. Das Handy erhält 44 × 44 Pixel und kann die Vorschau bei der MP3 für den Offlinebetrieb speichern.

## Grenzen und Datenschutz

- Ab 0.19.0 ist auch Mobilfunk für Downloads freigegeben. Um Datenkosten zu vermeiden, mobile Daten am Telefon deaktivieren. Der Download benötigt eine aktive Kopplung. Je nach Netz, Handyleistung und Dateigröße kann er mehrere Minuten dauern. Bei Abbruch erneut starten.
- Pro Installation bis zu zwölf Abos und ein aktiver Download, maximal 200 MiB je MP3. Vor dem Download freien Speicher auf Server und Telefon prüfen. Die App behält die Dateien bis zum manuellen Löschen. Android- oder iOS-Apps sind nicht erforderlich.
- Suchbegriffe gehen an Apple. Der Server ruft öffentliche HTTPS-Feeds und die gewählte Audioquelle einschließlich Weiterleitungen auf. Anbieter sehen die Server-IP. Kein öffentlicher Audio-Proxy. Der Server hält die MP3 in einer temporären Datei und gibt sie nach Inaktivität frei. Die Übertragung zum Handy erfolgt in verschlüsselten Blöcken über /v1/sync.
- Abos, Episodenmetadaten und Hörstände stehen in der SQLite-Datenbank. Heruntergeladene MP3s liegen für den Musikplayer lesbar auf dem Gerät. Widerrufen der Kopplung löscht keine lokalen Kopien.
- Test am Gerät mit einer längeren Folge: Bei etwa 13 Minuten pausieren, App beenden, offline neu starten und **Weiterhören** prüfen. Bis zum Ende hören und anschließend unter **Abos** den Hörstand synchronisieren. Das genaue Sprungverhalten hängt vom MP3-Decoder des W995 ab.

## Medientasten und Headset ab 0.34.0

- **Wiedergabe / Pause** an der Seite des W995 hält die Folge an und setzt sie fort, auch in den Folgendetails.
- **Vor** und **Zurück** an der Seite meldet das W995 nicht an Java-Apps. Für 10 Sekunden zurück oder vor dient die Navigationstaste links und rechts. Meldet das Handy eine andere unbekannte Taste, fragt die App einmal, was sie tun soll. **Optionen → Medientasten neu anlernen** setzt das zurück.
- **Kopfhörer abziehen** pausiert ab 0.34.1. Dafür dient der Sensor `handsfree_presence` des W995. Seine Werte sind nicht dokumentiert, 0 gilt als „nicht angeschlossen“.
- **Optionen → Headset** zeigt die gekoppelten Bluetooth-Geräte. Ist dort das eigene Headset gewählt, fragt die App es während der Wiedergabe alle drei Sekunden an und pausiert, sobald es nicht mehr antwortet. Das kann einige Sekunden dauern. War es schon beim Start aus, läuft die Folge normal über den Lautsprecher.
- Die Tasten wirken nur, solange RetroHub im Vordergrund ist.
- Ob das W995 die Beleuchtung der Medientasten für Java freigibt, ist nicht dokumentiert. **Optionen → Gerätetest** zeigt Tastencodes, Player-Ereignisse und Sensoren und probiert mit **1** bis **9** die Lichter durch. **#** merkt sich das zuletzt gewählte Licht für die Wiedergabe, **\*** schaltet alle aus.
