# Fotos zu Google Fotos

Das W995 schickt neue Kamerafotos über den eigenen Server zu Google Fotos, ins Album „Sony Ericsson W995“. Der Abgleich startet nur von Hand und läuft nur im WLAN.

## Einrichten

1. Im vorhandenen Google-Projekt die [Photos Library API](https://console.cloud.google.com/apis/library/photoslibrary.googleapis.com) aktivieren.
2. Unter [Datenzugriff](https://console.cloud.google.com/auth/scopes) zwei Bereiche eintragen: `https://www.googleapis.com/auth/photoslibrary.appendonly` zum Hochladen und ab 0.25.0 `https://www.googleapis.com/auth/photoslibrary.readonly.appcreateddata` zum Ansehen der selbst hochgeladenen Fotos.
3. Im Dashboard unter W995 & Konten „Google Fotos“ verbinden.
4. Oben auf derselben Seite bei „W995 · Gerätefreigabe“ die Fotos freigeben. Eine neue Kopplung ist nicht nötig.

### Umstieg auf 0.25.0

Server und JAR aktualisieren. Den zweiten Bereich wie oben eintragen, im Dashboard Google Fotos **trennen**, neu verbinden, dabei alle Häkchen setzen und das W995 wieder freigeben. Ohne diesen Schritt klappt das Hochladen weiter, Ansehen und Löschen nicht. Die Merkliste bleibt erhalten.

## Ansehen ab 0.25.0

„Fotos → Hochgeladene ansehen“ zeigt alle Fotos, die RetroHub zu Google geladen hat, neueste zuerst. Das geht auch über Mobilfunk, weil der Server jedes Bild auf Bildschirmgröße verkleinert.

- Übersicht: Pfeiltasten wählen, Mitteltaste öffnet, 0 lädt neu.
- Einzelbild: links und rechts blättern, Mitteltaste oder 5 vergrößert in zwei Stufen, dann verschieben die Pfeiltasten den Ausschnitt. 0 dreht das Bild, sodass Querformat den Bildschirm füllt.
- Die App lädt die nächste Seite oder das nächste Foto im Voraus. Eine Antwort ist höchstens etwa 26 KB groß. Zuletzt gezeigte Bilder bleiben nur im Arbeitsspeicher, bis die Ansicht geschlossen wird.

Fotos vom Smartphone oder aus anderen Quellen sieht RetroHub nicht. Google erlaubt Apps nur die eigenen Uploads.

## Hochladen

Am W995 „Fotos → Neue hochladen“ öffnen. Die App prüft das WLAN, sucht Fotos und zeigt, wie viele neu sind. „Hochladen“ startet die Übertragung. Die App dabei geöffnet lassen. Zurück bricht ab, bereits übertragene Fotos bleiben erhalten und der Rest folgt beim nächsten Mal.

Das Telefon fragt nach dem Zugriff auf Dateien, je nach Einstellung für jedes Foto. In den Berechtigungen der App das Lesen von Benutzerdaten möglichst dauerhaft oder einmal je Start erlauben.

Durchsucht werden DCIM auf Speicherkarte und Telefon sowie der ältere Kameraordner, nur JPEG bis 15 MB. Videos und andere Bilder bleiben außen vor.

### Danach vom Handy löschen

Nach dem Hochladen fragt der Server bei Google nach, welche der eben übertragenen Fotos dort wirklich vorhanden sind. Nur diese bietet die App zum Löschen an. **Löschen** entfernt sie endgültig vom Handy, **Behalten** ändert nichts. Vor jedem Löschen prüft die App, ob die Datei noch dieselbe ist. Das Telefon kann zusätzlich um Erlaubnis zum Schreiben fragen. Früher hochgeladene Fotos bietet die App nicht an.

Google Fotos ist danach der einzige Speicherort. Wer ein Foto dort löscht, verliert es ganz.

## WLAN-Prüfung

Java-Apps können die Verbindungsart nicht zuverlässig abfragen. RetroHub fragt deshalb zuerst die eigene Netzadresse ab. Beginnt sie mit 192.168, gilt das als WLAN, denn Mobilfunknetze vergeben üblicherweise andere Adressen. Sonst prüft die App, ob der Router im Heimnetz antwortet. Über Mobilfunk ist er nicht erreichbar. Ausprobiert werden die aus der eigenen Adresse abgeleiteten sowie 192.168.178.1, 192.168.2.1, 192.168.0.1 und 192.168.1.1. Bei anderer Adresse in den Optionen „Router-Adresse“ eintragen, ein leeres Feld stellt die Automatik wieder her. Während der Übertragung wiederholt die App die Prüfung etwa alle 200 KB.

## Schon hochgeladene Fotos

Google zeigt einer App nur Fotos, die sie selbst hochgeladen hat. RetroHub führt deshalb eine eigene Liste:

- Vor der Übertragung vergleicht der Server Ordner, Name, Größe und Uhrzeit.
- Danach vergleicht er den Inhalt. Umbenannte oder kopierte Fotos lädt er kein zweites Mal hoch.
- Fotos, die auf anderem Weg zu Google gelangt sind, erkennt RetroHub nicht. Nach [Googles Angaben](https://developers.google.com/photos/library/guides/upload-media) gelten identische Dateien als dasselbe Medium.
- Bei Google gelöschte Fotos lädt RetroHub nicht erneut hoch. „Merkliste löschen“ im Dashboard überträgt alles neu.

## Daten

Zum Server gehen Fotos mit dem Geräteschlüssel verschlüsselt. Er hält immer nur ein Foto im Arbeitsspeicher und schreibt keines auf die Festplatte. Beim Ansehen lädt er das verkleinerte Bild von Google und hält wenige davon im Arbeitsspeicher. Gespeichert werden Prüfsummen, Zeitpunkte und die Kennungen der Fotos bei Google. Die Fotos belegen bei Google Speicherplatz in Originalqualität.
