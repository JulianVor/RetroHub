# 0.34.1 · Pause beim Ausstöpseln

- Der Podcast pausiert, wenn der Kopfhörersensor des W995 „nicht mehr angeschlossen“ meldet.
- Der Gerätetest zeigt den Wert dieses Sensors und nennt die Sensorliste nur noch einmal.
- Vor und Zurück an der Seite meldet das W995 nicht an Java-Apps. Die Anleitung nennt dafür die Navigationstaste.
- Nur die JAR ändert sich. Der Server darf auf 0.32.0 bleiben.

# 0.34.0 · Podcasts mit Medientasten

- Die Taste Wiedergabe / Pause an der Seite steuert den Podcast. Vor und Zurück springen 10 Sekunden, nachdem sie einmal angelernt sind.
- Ein ausgewähltes Bluetooth-Headset wird während der Wiedergabe überwacht. Antwortet es nicht mehr, pausiert die Folge.
- „Optionen → Gerätetest“ zeigt, was das W995 über Tasten, Lichter und Zubehör verrät.
- Nur die JAR ändert sich. Der Server darf auf 0.32.0 bleiben.

# 0.33.2 · Kalender öffnet mit der Mitteltaste

- In der Kalenderauswahl zeigt die Mitteltaste „Öffnen“, in der Agenda „Details“. „Monat“ liegt links, in der Kalenderauswahl zusammen mit „Abrufen“ in den Optionen. Die Taste # öffnet weiterhin den Monat.
- Im Monatsblatt öffnet die Mitteltaste „Termine“, „Agenda“ liegt links.
- Fotos: Der Hinweis „Nicht aktualisiert“ geht nicht mehr verloren, wenn gleichzeitig ein neues Foto auftaucht.
- Nur die JAR ändert sich. Der Server darf auf 0.32.0 bleiben.

# 0.33.1 · Kürzere Tastenbeschriftungen

- Beschriftungen unten am Bildschirm sind so kurz, dass das W995 sie nicht mehr abschneidet: „Abrufen“ statt „Neu laden“, „Router“, „Speichern“, „Umkreis“, „Offene“, „Zur Karte“ und weitere.
- Podcasts: Die Mitteltaste zeigt in der Folgenliste „Details“, links steht „Abrufen“.
- Kontakte: Auch hier öffnet die Mitteltaste die Details, „Speichern“ liegt links in den Optionen.
- In den Kontaktdetails steht zwischen Bezeichnung und Nummer ein Doppelpunkt.
- Nur die JAR ändert sich. Der Server darf auf 0.32.0 bleiben.

# 0.33.0 · Läden auf der Karte einblenden

- „Optionen → Einblenden“ zeigt Restaurants, Imbisse, Supermärkte und elf weitere Gruppen direkt auf der Karte, auch mehrere zusammen und zusammen mit Haltestellen.
- Jede Gruppe hat ein Symbol, ein Punkt zeigt geöffnet, schließt bald oder geschlossen. 7 / 9 wechselt, die Mitteltaste öffnet die Details.
- „Läden nach Name suchen“ steht direkt in den Optionen. „Läden in der Nähe“ entfällt, die eingeblendeten Läden gibt es auch als Liste.
- Drehung, Online nachladen, Kartentyp und Hilfe stehen jetzt unter „Optionen → Einstellungen“.
- Haltestellen bleiben beim Wechsel des Kartentyps eingeblendet.
- Nur die JAR ändert sich. Der Server darf auf 0.32.0 bleiben.

# 0.32.0 · Richtung zeigt größere Haltestellen

- „Richtung“ nennt zuerst die größeren Haltestellen auf dem Weg, zum Beispiel „S Harburg Rathaus · 141, 146, 241“.
- Fahrten ohne größere Haltestelle stehen darunter, wie bisher nach der nächsten Haltestelle zusammengefasst.
- „Nach Hause“ steht nur noch unter Optionen.
- Server und JAR aktualisieren, zuerst den Server.

# 0.31.0 · Karte im Querformat

- Die Karte dreht sich mit, wenn das Handy auf die Seite gedreht wird, und nutzt dann den ganzen Bildschirm.
- „Optionen → Drehung“ stellt Querformat oder Hochformat fest ein.
- Nur die JAR ändert sich. Der Server darf auf 0.30.0 bleiben.

# 0.30.0 · Standort über die Mobilfunkzelle

- „In der Nähe“ und die Mitteltaste der Karte nutzen die Mobilfunkzelle statt GPS. Das klappt auch in Gebäuden, ist aber ungenauer.
- Ist die Ortung ungenauer als der eingestellte Umkreis, sucht „In der Nähe“ entsprechend weiter, höchstens 1000 m.
- GPS bleibt auf der Karte unter Optionen wählbar.
- Optional ein zweites Zellverzeichnis über RH_OPENCELLID_KEY.
- Server und JAR aktualisieren, zuerst den Server.

# 0.29.0 · Fotoübersicht öffnet sofort

- Die App speichert die letzte Übersicht und zeigt sie beim Öffnen direkt an.
- Den Server fragt sie nur noch nach Änderungen auf dem Handy, nach dem Hochladen, einmal am Tag oder über „Neu laden“, und zwar im Hintergrund.
- Neue Fotos erscheinen sofort oben, auch ohne Verbindung.
- Server und JAR aktualisieren, zuerst den Server.

# 0.28.0 · Kurzinfo zeigt die Haltestelle bei dir zuhause

- Die Kurzinfo bei „Abfahrten“ im Hauptmenü zeigt die nächste Fahrt der gespeicherten Haltestelle, die der Heimatadresse am nächsten liegt.
- Haltestellen aus „In der Nähe“ und gefilterte Richtungen überschreiben die Kurzinfo nicht mehr.
- Server und JAR aktualisieren, zuerst den Server.

# 0.27.2 · Fotosuche nur noch für neue Fotos

- „Neue hochladen“ und „Speicher freigeben“ öffneten jedes Mal alle Fotos auf dem Handy. Jetzt lesen sie wie die Übersicht nur noch neue ein.
- Wird das erste Einlesen unterbrochen, macht die App beim nächsten Mal weiter.
- JAR aktualisieren.

# 0.27.1 · Hochladen und Löschen widersprechen sich nicht mehr

- Fotos ohne Nachweis bei Google galten beim Löschen als nicht hochgeladen, beim Hochladen aber als erledigt. Jetzt gelten sie als neu und lassen sich übertragen, danach auch löschen.
- Nur den Server aktualisieren. Die App bleibt 0.27.0.

# 0.27.0 · Speicher freigeben

- „Fotos → Optionen → Speicher freigeben“ löscht nach Rückfrage alle Kamerafotos vom Handy, die nachweislich bei Google liegen. Alle anderen bleiben.
- Server und JAR aktualisieren, zuerst den Server.

# 0.26.0 · Eine Übersicht für alle Fotos

- „Fotos“ öffnet direkt die Übersicht. Sie zeigt Handy- und Cloud-Fotos zusammen, jedes nur einmal.
- Fotos, die nur auf dem Handy liegen, tragen einen orangefarbenen Punkt mit Pfeil.
- „Neue hochladen“ liegt auf der linken Taste unter Optionen.
- Ohne Verbindung bleiben die Handyfotos sichtbar.
- Server und JAR aktualisieren, zuerst den Server.

# 0.25.0 · Fotos ansehen und vom Handy löschen

- **Fotos → Hochgeladene ansehen**: Übersicht, Vollbild, Zoom und Drehen für alle von RetroHub hochgeladenen Fotos, auch über Mobilfunk.
- Nach dem Hochladen bietet die App an, die Fotos vom Handy zu löschen. Vorher prüft der Server bei Google, dass jedes davon wirklich dort liegt.
- Einmalig nötig: neuer Berechtigungsbereich bei Google und Google Fotos im Dashboard neu verbinden, siehe [Fotos](docs/Fotos.md).
- Server und JAR aktualisieren.

# 0.24.1 · Kurze Richtungsliste

- Unter **5 → Richtung** ersetzen die zusammengefassten Richtungen jetzt die Einzelziele, statt nur darüber zu stehen.
- Fehlt bei einer Fahrt die nächste Haltestelle, gilt die der gleichen Linie und Richtung.
- Nur den Server aktualisieren. Das JAR 0.24.0 bleibt.

# 0.24.0 · Nach Hause

- Heimatadresse im Dashboard unter **Abfahrten → Nach Hause** festlegen. Sie liegt verschlüsselt auf dem Server.
- Am W995 zeigt **Nach Hause** auf jeder Abfahrtstafel die nächsten Verbindungen von dieser Haltestelle, mit Umstiegen, Steigen, Fußwegen und Verspätungen.
- Funktioniert bei Favoriten, In der Nähe und auf der Karte, mit Transitous und hvv.
- Server und JAR aktualisieren.

# 0.23.0 · Richtungen zusammengefasst

- Unter **5 → Richtung** stehen oben ganze Fahrtrichtungen: alle Linien und Ziele mit derselben nächsten Haltestelle, zum Beispiel „über Krankenhaus Mariahilf“. Einzelne Ziele bleiben wählbar.
- Gilt für Favoriten, In der Nähe und die Karte, mit Transitous und hvv.
- Nur den Server aktualisieren. Das JAR 0.22.0 bleibt.

# 0.22.0 · Fahrtrichtung auf der Abfahrtstafel

- Mit **5** ein Fahrtziel samt passenden Linien auswählen. **Alle** setzt den Filter zurück.
- Die Auswahl gilt vor der Seitenaufteilung und bleibt beim Neuladen erhalten. Favoriten werden nicht verändert.
- Server und JAR gemeinsam aktualisieren.

# 0.21.0 · Haltestellenfavoriten am W995

- Auf der Abfahrtstafel aus Karte oder Umkreissuche über **Favorit** Linien und Fahrtrichtungen auswählen und speichern.
- Unter **Abfahrten → Favorit** die Auswahl ändern oder die Haltestelle nach Bestätigung entfernen. Dashboard und W995 teilen dieselben Favoriten.
- Server und JAR gemeinsam aktualisieren. Die Kopplung bleibt erhalten.

# 0.20.0 · Haltestellen beim Bewegen der Karte

- Nach einmaligem Einschalten lädt die sichtbare Karte Haltestellen beim Verschieben, Zoomen und Folgen des GPS-Standorts nach.
- Das W995 merkt sich bis zu sechs Bereiche während der Anzeige. Die gerundete Kartenmitte geht über RetroHub an den Fahrplananbieter. Ausblenden beendet den automatischen Abruf.
- Server und JAR gemeinsam aktualisieren. Vorhandene Kartenpakete bleiben verwendbar.

# 0.19.0 · Download-Center

- Unter Optionen Fortschritt und Ergebnisse für Podcasts und Karten ansehen, einzelne Aufträge abbrechen oder die App minimieren.
- Eine Warteschlange verarbeitet Aufträge nacheinander. Beim Beenden warnt RetroHub vor offenen Downloads. Ob Hintergrundbetrieb und die Abschlussmeldung außerhalb der App funktionieren, entscheidet das Telefon.
- Mobilfunk ist für Podcast- und Kartendownloads freigegeben. Die Foto-Sicherung behält ihre WLAN-Prüfung.
- Für Server ab 0.18.0 genügt das JAR-Update.

# 0.18.0 · Haltestellen auf der Karte

- Haltestellen im aktuellen Ausschnitt auf Wunsch laden, mit 7 und 9 auswählen und mit der Mitte alle gelieferten Abfahrten ohne Favoritenfilter öffnen.
- Links und rechts blättern durch die Fahrten. Zurück führt zur Karte. GPS bleibt über 5 erreichbar.
- Server und JAR gemeinsam aktualisieren. Die Kartenpakete bleiben gültig. [Details](docs/Karten.md)

# 0.17.0 · Apps sortieren und ausblenden

- W995 & Konten → Hauptmenü anpassen im Dashboard. Alle neun Apps inklusive Karten mit der Maus oder über Pfeile verschieben, per Häkchen einblenden und speichern.
- Alle fünf Ansichten und die Direktwahl folgen der neuen Reihenfolge. Die Optionstaste bleibt verfügbar.
- Das W995 lädt das Menü beim Startabruf oder über Optionen → App-Menü laden und speichert es für den Offlinebetrieb.
- Server und JAR aktualisieren. Keine neue Kopplung erforderlich.

# 0.16.0 · Wanderkarten

- Neuer Kartentyp **Wandern** im Dashboard: markierte Wanderrouten in Farbe mit Nummer oder Wegzeichen, Gipfel mit Höhe, Hütten, Aussichtspunkte, Trinkwasser, Parkplätze und Wegweiser. Straßen treten zurück.
- Vorhandene Karten lassen sich mit einem Klick umstellen, dasselbe Gebiet ist auch in beiden Typen möglich.
- Die Suche am Handy findet in Wanderkarten auch Routen und Gipfel.
- Online nachladen folgt dem Typ der Karte. Die Online-Karte hat dafür **Optionen → Kartentyp**.
- Server und JAR gemeinsam aktualisieren. [Details](docs/Karten.md)

# 0.15.1 · Kartendownload repariert, näher heranzoomen

- Behoben: Nach „Vom Handy löschen“ oder nach dem Leeren der Speicherkarte fehlte der Kartenordner, und der nächste Download brach mit „Anlegen von 0-0-0.rhm nicht möglich“ ab.
- Kartenteile werden direkt an ihren Platz geschrieben. Das Umbenennen als mögliche Fehlerquelle entfällt.
- Am Ende der Zoomstufen einer Offline-Karte bietet die App an, online näher heranzugehen. Bis die genauen Teile da sind, erscheint der Ausschnitt vergrößert.
- Online gibt es eine zusätzliche Stufe mit Hausnummern und mehr Läden.
- Server und JAR gemeinsam aktualisieren.

# 0.15.0 · Karten online nachladen

- Neuer Eintrag **Online-Karte** in der Kartenliste: jede Gegend ansehen, ohne vorher eine Karte zu laden.
- In Offline-Karten **Optionen → Online nachladen**: fehlende Kartenteile und Läden außerhalb des Gebiets kommen übers Netz. Zunächst aus.
- Angesehene Teile bleiben auf der Speicherkarte und sind später ohne Netz da.
- Kleinere Kacheln und gebündelte Anfragen für langsame Verbindungen.
- Server und JAR gemeinsam aktualisieren. [Details](docs/Karten.md)

# 0.14.1 · Kartendownload robuster

- Eine kurz unterbrochene Verbindung oder ein einzelner Schreibfehler beendet den Kartendownload nicht mehr. Die App versucht es bis zu siebenmal.
- Bleibt ein Fehler, nennt die Meldung, ob Verbindung oder Speicherkarte betroffen ist.
- Nur die JAR auf dem W995 aktualisieren.

# 0.14.0 · Läden und Öffnungszeiten

- In der Karte unter **Optionen → Läden in der Nähe**: Supermärkte, Restaurants, Kioske und elf weitere Gruppen, nach Entfernung und offline. Mit „offen bis“, Feiertagen, Filter „Nur offene“, Details und Anrufen.
- Suche nach Namen und Küche, zum Beispiel Edeka oder Pizza.
- „Kartendaten erneuern“ frischt Läden auf, ohne die Karte neu zu zeichnen.
- Server und JAR gemeinsam aktualisieren, dann vorhandene Karten einmal erneuern. [Details](docs/Karten.md)

# 0.13.0 · Offline-Karten

- Neue App **Karten** (Taste 9): Offline-Karten von der Speicherkarte mit Zoom, GPS-Standort und Suche nach Straßen und Orten.
- Neue Dashboard-Seite **Karten**: Ort, Umkreis und Detailstufe wählen, Vorschau ansehen, Kartendaten erneuern oder entfernen.
- Aktualisieren überträgt nur geänderte Kartenteile. Abgebrochene Downloads werden fortgesetzt.
- Server und JAR gemeinsam aktualisieren. Der Container nutzt jetzt bis zu 512 MB Arbeitsspeicher. [Details](docs/Karten.md)

# 0.12.1 · Tasten im Hauptmenü

- In den neuen Menüansichten öffnet die mittlere Taste, „Optionen“ liegt links. Die klassische Liste war bereits so belegt.
- Nur die JAR auf dem W995 aktualisieren.

# 0.12.0 · Hauptmenü auf dem W995

- Vier neue Ansichten und die klassische Liste unter Optionen → Hauptmenü. Die Auswahl wird lokal gespeichert.
- Persönliche Vorschau mit optionalen Termintiteln, Aufgaben, Abfahrten und Podcastposition. Die Vorschau lässt sich unter Optionen → Menüvorschau abschalten.
- Die Zifferntasten 1 bis 8 öffnen Apps direkt. Die bisherige Optionstaste bleibt erhalten.
- Nur die JAR als Update installieren und vorhandene Daten behalten.

# 0.11.3 · Zehn-Sekunden-Sprünge im Podcast-Player

- Links springt zehn Sekunden zurück, rechts zehn Sekunden vor. Auch in der Pause wird die neue Position direkt gespeichert.
- Nur die JAR auf dem W995 aktualisieren.

# 0.11.2 · Sendungscover auf dem W995

- Abos zeigen das jeweilige RSS-Sendungsbild. Beim Laden und bei fehlendem Bild erscheint ein Podcastsymbol.
- Das W995 lädt sichtbare Cover im Hintergrund und speichert die 44 × 44 Pixel großen Vorschaubilder für spätere Aufrufe.
- Zuerst den Server aktualisieren und anschließend die JAR als Update installieren. Das Dashboard bleibt unverändert.

# 0.11.1 · Podcasts auf dem W995

- Eigene Ansichten für Bibliothek, Abos, Folgen, Details, Download und Wiedergabe. Lange Folgentitel lassen sich in der Detailansicht mit hoch und runter lesen.
- Die farbige Skala im Player zeigt den zeitlichen Fortschritt. Der Download zeigt Prozent und Datenmenge.
- Nur die JAR als Update installieren und vorhandene Daten behalten. Server und Dashboard bleiben auf 0.11.0.

# 0.11.0 · Podcast-Archiv

- Archiv aller verfügbaren HTTPS-MP3-Folgen im RSS-Feed. Das W995 lädt zehn Folgen pro Abruf, das Dashboard zeigt 15 je Seite.
- Neue Folgenansicht mit Cover, Hörstatus und Position. Die Tasten 1 und 9 springen an die Enden des Archivs.
- Server zuerst aktualisieren, anschließend die JAR als Update installieren. Abos, Hörstände und Kopplung bleiben erhalten.

# 0.10.0 · Podcasts

- Schnellwahl für Brainpain und Gemischtes Hack sowie Namenssuche im Dashboard
- MP3-Downloads über die bestehende Kopplung, lokale Wiedergabe und Weiterhören auf dem W995
- Hörstand pro Folge mit Abgleich beim Aufruf der Abos und manueller Markierung für den Walkman

# 0.9.0 · Mehrere Wetterorte

- Bis zu sechs Orte im Dashboard hinzufügen, sortieren und entfernen, der bisherige Ort bleibt erhalten
- Am W995 im Wetter mit links und rechts wechseln, ohne Wartezeit und auch offline
- Alle Orte kommen mit einer gemeinsamen Abfrage

# 0.8.0 · Neues Dashboard

- Startseite als Übersicht: aktuelles Wetter mit fünf Tagen, W995, Abfahrten, ChatGPT und Google auf einen Blick, mit Hinweis auf fehlende Freigaben
- Gleiches Menü auf allen Seiten, W995-Freigabe steht jetzt oben
- Dunkle Darstellung nach Einstellung des Geräts, bessere Bedienung am Smartphone
- Rückfrage vor dem Entfernen einer Haltestelle, dem Aufheben der Kopplung und dem Abmelden
- Nur der Server ändert sich, die App 0.7.2 bleibt

# 0.7.3 · Google-Fehler bei Fotos

- Lehnt Google ein Foto ab, stehen der genaue Grund am W995 und im Protokoll des Servers
- Ein nicht mehr verfügbares Album wird auch bei der Antwort 403 ersetzt
- Nur der Server ändert sich, die App 0.7.2 bleibt

# 0.7.2 · Fotoübertragung

- Der Server nimmt Foto-Pakete auch ohne Längenangabe an
- Kleinere Pakete, die sich bei Problemen von selbst weiter verkleinern. Fehlermeldungen nennen die Ursache

# 0.7.1 · WLAN-Erkennung

- Die App erkennt das WLAN zuerst an der eigenen Netzadresse, dann am Router, und wartet länger auf Antwort
- Ohne WLAN zeigt sie, was die Prüfung ergeben hat

# 0.7.0 · Fotos zu Google Fotos

- Neue Kamerafotos vom W995 zu Google Fotos hochladen, von Hand gestartet und nur im WLAN
- Bereits hochgeladene Fotos werden an Name, Größe, Zeit und Inhalt erkannt
- Größere Pakete nur für Fotos, Limit für Handyanfragen 120 je 10 Sekunden
- Google-Symbol [Fotos](https://www.gstatic.com/images/branding/product/1x/photos_24dp.png)

# 0.6.1 · ChatGPT mit Websuche

- ChatGPT sucht bei aktuellen Fragen im Internet. Erlaubt OpenAI das für Modell oder Konto nicht, antwortet es ohne Suche
- Nur der Server ändert sich, die App 0.6.0 bleibt

# 0.6.0 · ChatGPT

- ChatGPT am W995 über den eigenen ChatGPT-Tarif, ohne API-Schlüssel. Anmeldung, Modellwahl und Testfrage im Dashboard
- Die Antwort wächst auf dem Bildschirm, Nachfragen und Blättern in früheren Fragen sind möglich
- Symbol aus dem [ChatGPT-Favicon](https://cdn.oaistatic.com/assets/favicon-l4nq08hd.svg)

# 0.5.2 · Kontakte-Symbol

- Google-Symbol für Kontakte im Menü und in der Ansicht. Quelle [Kontakte](https://www.gstatic.com/images/branding/product/1x/contacts_2022_24dp.png)

# 0.5.1 · In der Nähe überarbeitet

- „In der Nähe“ steht jetzt bei den Abfahrten in den Optionen statt im Hauptmenü
- Die Ortung zeigt laufend an, was das GPS gerade macht, und nennt bei Fehlern die Ursache
- Ein höchstens zwei Minuten alter Standort wird sofort verwendet

# 0.5.0 · Google Kontakte

- Google-Kontakte am W995 durchblättern, per Zifferntaste zum Buchstaben springen und Details ansehen
- Einzelne Kontakte über die Optionen im Telefonbuch des W995 anlegen
- Nur lesender Zugriff bei Google, eigene Freigabe im Dashboard

# 0.4.0 · In der Nähe

- Neuer Menüpunkt „In der Nähe“: Haltestellen im Umkreis per GPS finden und alle Abfahrten ansehen
- Umkreis im Dashboard einstellbar, 50 bis 1000 m, anfangs 100 m
- Standort und gefundene Haltestellen werden nicht gespeichert

# 0.3.2 · Linienfarben

- Offizielle Linienfarben im Dashboard und am W995
- Hamburger Schilder zusätzlich in hvv-Form: Sechseck, Rechteck, Pille und Fähre

# 0.3.1 · hvv

- Offizielle hvv-Schnittstelle als optionale zweite Quelle für Hamburg, mit RH_HVV_USER und RH_HVV_PASSWORD
- Die Abfahrtstafel am W995 nennt die Datenquelle

# 0.3.0 · Abfahrten

- Haltestellen, Linien und Fahrtrichtungen im Dashboard auswählen, Abfahrten mit Verspätung und Ausfällen am W995 ansehen
- Neue Einstellung RH_CONTACT für den Fahrplandienst Transitous

# 0.2.17 · Serverzugriff

- W995 direkt mit dem selbst gehosteten Server koppeln. Wetter, Kalender und Aufgaben laufen verschlüsselt über POST /v1/sync, auch ohne TLS 1.2 am Handy.
- Dauerhafte Kopplung auf dem Server verschlüsselt in SQLite, ohne Windows
- Gekoppelte Geräte laden das Wetter über die verschlüsselte Verbindung
- Eigenes Anfragelimit für Handy-Endpunkte. Neue Caddy-Site deploy/Caddyfile.phone erforderlich.

# 0.2.16 · Agenda

- Links „Monat“, mittig „Details“, rechts „Zurück“. Die Taste 0 lädt die Agenda neu.

# 0.2.15 · Kalendersteuerung

- Im Monatsblatt links „Agenda“, mittig „Termine“, rechts „Zurück“.

# 0.2.14 · Aufgabensteuerung

- Links „Neu laden“, mittig „Öffnen“ oder „Details“, rechts „Zurück“. Die Listenübersicht bleibt beim Neuladen geöffnet.

# 0.2.13 · Temperaturverlauf

- 24 Stunden als gelbe Kurve mit Uhrzeiten und Temperaturen
- Drei sichtbare Tage ab morgen, zwei weitere per Steuerkreuz. W1 bleibt für ältere Clients verfügbar.

# 0.2.12 · Startabruf

- Optionaler einmaliger Wetterabruf und parallele Vorbereitung der freigegebenen Google-Ansichten bei dauerhafter Kopplung
- Manuelles Neuladen umgeht vorbereitete Google-Daten

# 0.2.11 · Optionstaste

- „Optionen“ ist über die Auswahltaste erreichbar. Im Hauptmenü stehen nur Wetter, Kalender und Aufgaben.

# 0.2.10 · Hauptmenü

- Wetter, Kalender, Aufgaben und Optionen. Kopplung, Verbindungstest, Serveradresse, Geräteinfo und Statistik stehen unter Optionen.

# 0.2.9 · Kalenderstart

- „Kalender“ öffnet den aktuellen Monat und markiert heute. Die Wochenliste bleibt über „Agenda“ erreichbar.

# 0.2.8 · Monatsblatt

- Kalenderfarben, Tagesvorschau und Tagesliste für die in Google ausgewählten Kalender
- Wechsel zwischen Agenda und Monat mit der Raute bzw. dem Menü

# 0.2.7 · Kalender und Aufgaben

- Direkt zur Agenda und zur zuletzt verwendeten Liste, automatisches Nachladen und Rückkehr nach dem Abhaken
- Google-Symbole im Handy-Menü und in den Ansichten. Quellen [Kalender](https://www.gstatic.com/images/branding/product/1x/calendar_2020q4_24dp.png) und [Tasks](https://www.gstatic.com/images/branding/product/1x/tasks_24dp.png)
- Der Server unterstützt auch die bisherige JAR.

# 0.2.6 · Kameraaufnahme

- Standardaufnahme und gemeldete MMAPI-Formate, zusätzlicher Fotomodus
- Prüfung der Bildabmessungen vor dem Dekodieren und reduzierte Graustufenauflösung bei VGA
- K2 zeigt Kamerameldung und angebotene Formate

# 0.2.5 · QR-Scanner

- Alternative Aufnahmeformate, Kontrastauswertung und gespiegelte Bilder
- Fehlercodes K1 bis K5 und Emulatorprüfung mit synthetischen JPEG-Bildern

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
