# Fotos zu Google Fotos

Das W995 schickt neue Kamerafotos über den eigenen Server zu Google Fotos, ins Album „Sony Ericsson W995“. Der Abgleich startet nur von Hand und läuft nur im WLAN.

## Einrichten

1. Im vorhandenen Google-Projekt die [Photos Library API](https://console.cloud.google.com/apis/library/photoslibrary.googleapis.com) aktivieren.
2. Unter [Datenzugriff](https://console.cloud.google.com/auth/scopes) zwei Bereiche eintragen: `https://www.googleapis.com/auth/photoslibrary.appendonly` zum Hochladen und ab 0.25.0 `https://www.googleapis.com/auth/photoslibrary.readonly.appcreateddata` zum Ansehen der selbst hochgeladenen Fotos.
3. Im Dashboard unter W995 & Konten „Google Fotos“ verbinden.
4. Oben auf derselben Seite bei „W995 · Gerätefreigabe“ die Fotos freigeben. Eine neue Kopplung ist nicht nötig.

### Umstieg auf 0.25.0

Server und JAR aktualisieren. Den zweiten Bereich wie oben eintragen, im Dashboard Google Fotos **trennen**, neu verbinden, dabei alle Häkchen setzen und das W995 wieder freigeben. Ohne diesen Schritt klappt das Hochladen weiter, Ansehen und Löschen nicht. Die Merkliste bleibt erhalten.

## Übersicht ab 0.26.0

„Fotos“ öffnet direkt die Übersicht mit allen Fotos, neueste zuerst: Kamerafotos vom Handy und alles, was RetroHub zu Google geladen hat. Jedes Foto erscheint nur einmal. Ein **orangefarbener Punkt mit Pfeil** heißt: liegt nur auf dem Handy.

- Übersicht: Pfeiltasten wählen, Mitteltaste öffnet, 0 lädt neu und durchsucht das Handy gründlich.
- Einzelbild: links und rechts blättern, Mitteltaste oder 5 vergrößert in zwei Stufen, dann verschieben die Pfeiltasten den Ausschnitt. 0 dreht das Bild, sodass Querformat den Bildschirm füllt.
- Linke Taste „Optionen“: neue Fotos hochladen, Speicher freigeben, neu laden, drehen.

Vorschaubilder von Handyfotos liest die App direkt von der Speicherkarte. Cloud-Fotos verkleinert der Server auf Bildschirmgröße, eine Antwort ist höchstens etwa 26 KB groß. Große Handyfotos erscheinen erst grob und werden dann scharf. Beim ersten Öffnen liest die App alle Fotos einmal ein, danach nur noch neue. Ab 0.27.2 gilt das auch für „Neue hochladen“ und „Speicher freigeben“, und eine abgebrochene Suche macht beim nächsten Mal weiter. Nachträglich veränderte Fotos bemerkt die App nach „Neu laden“.

### Wann die Übersicht aktualisiert wird, ab 0.29.0

Die App speichert die letzte Übersicht (Dateinamen, Datum und Zuordnung, keine Bilder) und zeigt sie sofort. Im Hintergrund vergleicht sie die Dateinamen auf dem Handy. Den Server fragt sie nur:

- wenn Fotos auf dem Handy dazugekommen oder verschwunden sind, neue erscheinen dabei sofort oben,
- nach dem Hochladen und nach „Speicher freigeben“,
- wenn die letzte Abfrage älter als 24 Stunden ist,
- wenn der Server neu gestartet wurde,
- bei **Neu laden** oder **0**.

Ein direkt bei Google gelöschtes Foto kann deshalb bis zu einem Tag stehen bleiben und lässt sich dann nicht öffnen. Vor dem Löschen vom Handy fragt die App weiterhin jedes Mal bei Google nach. **Trennen** löscht die gespeicherte Übersicht.

Ohne gespeicherte Übersicht und ohne Verbindung oder Freigabe zeigt die App nur die Handyfotos, dann ohne Markierung. Fotos vom Smartphone oder aus anderen Quellen sieht RetroHub nicht, denn Google erlaubt Apps nur die eigenen Uploads.

So erkennt der Server, was zusammengehört: Seit 0.25.0 merkt er sich zu jedem Upload die Kennung bei Google. Bei älteren Uploads vergleicht er Dateiname und Aufnahmezeit. Wurde die Datei auf dem Handy umbenannt oder verändert, kann ein solches Foto doppelt erscheinen. Ein bei Google gelöschtes Foto gilt wieder als nur auf dem Handy.

## Hochladen

Am W995 „Fotos → Optionen → Neue hochladen“ wählen. Die App prüft das WLAN, sucht Fotos und zeigt, wie viele neu sind. „Hochladen“ startet die Übertragung. Die App dabei geöffnet lassen. Zurück bricht ab, bereits übertragene Fotos bleiben erhalten und der Rest folgt beim nächsten Mal.

Das Telefon fragt nach dem Zugriff auf Dateien, je nach Einstellung für jedes Foto. In den Berechtigungen der App das Lesen von Benutzerdaten möglichst dauerhaft oder einmal je Start erlauben.

Durchsucht werden DCIM auf Speicherkarte und Telefon sowie der ältere Kameraordner, nur JPEG bis 15 MB. Videos und andere Bilder bleiben außen vor.

### Danach vom Handy löschen

Nach dem Hochladen fragt der Server bei Google nach, welche der eben übertragenen Fotos dort wirklich vorhanden sind. Nur diese bietet die App zum Löschen an. **Löschen** entfernt sie endgültig vom Handy, **Behalten** ändert nichts. Vor jedem Löschen prüft die App, ob die Datei noch dieselbe ist. Das Telefon kann zusätzlich um Erlaubnis zum Schreiben fragen. Früher hochgeladene Fotos löscht „Speicher freigeben“.

### Speicher freigeben ab 0.27.0

„Fotos → Optionen → Speicher freigeben“ prüft alle Kamerafotos auf dem Handy und nennt Anzahl und Größe derer, die nachweislich bei Google liegen. Erst nach **Löschen** entfernt die App diese endgültig vom Handy. Alle anderen bleiben. In der Übersicht erscheinen die gelöschten Fotos weiter aus der Cloud. WLAN ist dafür nicht nötig.

Bei Uploads aus Versionen vor 0.25.0 ermittelt der Server die Kennung bei Google nachträglich beim Öffnen der Übersicht. Das gelingt nur, wenn das Foto in der Merkliste steht und Name und Aufnahmezeit eindeutig passen. Sonst bleibt es auf dem Handy, bis du es über „Neue hochladen“ noch einmal überträgst. Doppelt erscheint es dadurch nicht, denn Google ordnet identische Dateien demselben Foto zu.

Google Fotos ist danach der einzige Speicherort. Wer ein Foto dort löscht, verliert es ganz.

## WLAN-Prüfung

Java-Apps können die Verbindungsart nicht zuverlässig abfragen. RetroHub fragt deshalb zuerst die eigene Netzadresse ab. Beginnt sie mit 192.168, gilt das als WLAN, denn Mobilfunknetze vergeben üblicherweise andere Adressen. Sonst prüft die App, ob der Router im Heimnetz antwortet. Über Mobilfunk ist er nicht erreichbar. Ausprobiert werden die aus der eigenen Adresse abgeleiteten sowie 192.168.178.1, 192.168.2.1, 192.168.0.1 und 192.168.1.1. Bei anderer Adresse in den Optionen „Router-Adresse“ eintragen, ein leeres Feld stellt die Automatik wieder her. Während der Übertragung wiederholt die App die Prüfung etwa alle 200 KB.

## Schon hochgeladene Fotos

Google zeigt einer App nur Fotos, die sie selbst hochgeladen hat. RetroHub führt deshalb eine eigene Liste:

- Vor der Übertragung vergleicht der Server Ordner, Name, Größe und Uhrzeit.
- Danach vergleicht er den Inhalt. Umbenannte oder kopierte Fotos lädt er kein zweites Mal hoch.
- Fotos, die auf anderem Weg zu Google gelangt sind, erkennt RetroHub nicht. Nach [Googles Angaben](https://developers.google.com/photos/library/guides/upload-media) gelten identische Dateien als dasselbe Medium.
- Ab 0.27.1 fragt der Server zusätzlich bei Google nach. Fotos, die dort fehlen oder nicht nachweisbar sind, gelten als neu und lassen sich wieder hochladen. Das betrifft auch Fotos, die du bei Google gelöscht hast und die noch auf dem Handy liegen.
- „Merkliste löschen“ im Dashboard überträgt alles neu.

## Daten

Für die Übersicht erhält der Server Ordner, Name, Größe und Uhrzeit der Handyfotos und hält sie im Arbeitsspeicher. Zum Server gehen Fotos mit dem Geräteschlüssel verschlüsselt. Er hält immer nur ein Foto im Arbeitsspeicher und schreibt keines auf die Festplatte. Beim Ansehen lädt er das verkleinerte Bild von Google und hält wenige davon im Arbeitsspeicher. Gespeichert werden Prüfsummen, Zeitpunkte und die Kennungen der Fotos bei Google. Die Fotos belegen bei Google Speicherplatz in Originalqualität.
