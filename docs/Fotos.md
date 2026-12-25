# Fotos zu Google Fotos

Das W995 schickt neue Kamerafotos über den eigenen Server zu Google Fotos, ins Album „Sony Ericsson W995“. Der Abgleich startet nur von Hand und läuft nur im WLAN.

## Einrichten

1. Im vorhandenen Google-Projekt die [Photos Library API](https://console.cloud.google.com/apis/library/photoslibrary.googleapis.com) aktivieren.
2. Unter [Datenzugriff](https://console.cloud.google.com/auth/scopes) den Bereich `https://www.googleapis.com/auth/photoslibrary.appendonly` eintragen. Er erlaubt nur das Hochladen.
3. Im Dashboard unter W995 & Konten „Google Fotos“ verbinden.
4. Oben auf derselben Seite bei „W995 · Gerätefreigabe“ die Fotos freigeben. Eine neue Kopplung ist nicht nötig.

## Benutzen

Am W995 „Fotos“ öffnen. Die App prüft das WLAN, sucht Fotos und zeigt, wie viele neu sind. „Hochladen“ startet die Übertragung. Die App dabei geöffnet lassen. Zurück bricht ab, bereits übertragene Fotos bleiben erhalten und der Rest folgt beim nächsten Mal.

Das Telefon fragt nach dem Zugriff auf Dateien, je nach Einstellung für jedes Foto. In den Berechtigungen der App das Lesen von Benutzerdaten möglichst dauerhaft oder einmal je Start erlauben.

Durchsucht werden DCIM auf Speicherkarte und Telefon sowie der ältere Kameraordner, nur JPEG bis 15 MB. Videos und andere Bilder bleiben außen vor.

## WLAN-Prüfung

Java-Apps können die Verbindungsart nicht zuverlässig abfragen. RetroHub fragt deshalb zuerst die eigene Netzadresse ab. Beginnt sie mit 192.168, gilt das als WLAN, denn Mobilfunknetze vergeben üblicherweise andere Adressen. Sonst prüft die App, ob der Router im Heimnetz antwortet. Über Mobilfunk ist er nicht erreichbar. Ausprobiert werden die aus der eigenen Adresse abgeleiteten sowie 192.168.178.1, 192.168.2.1, 192.168.0.1 und 192.168.1.1. Bei anderer Adresse in den Optionen „Router-Adresse“ eintragen, ein leeres Feld stellt die Automatik wieder her. Während der Übertragung wiederholt die App die Prüfung etwa alle 200 KB.

## Schon hochgeladene Fotos

Google zeigt einer App nur Fotos, die sie selbst hochgeladen hat. RetroHub führt deshalb eine eigene Liste:

- Vor der Übertragung vergleicht der Server Ordner, Name, Größe und Uhrzeit.
- Danach vergleicht er den Inhalt. Umbenannte oder kopierte Fotos lädt er kein zweites Mal hoch.
- Fotos, die auf anderem Weg zu Google gelangt sind, erkennt RetroHub nicht. Nach [Googles Angaben](https://developers.google.com/photos/library/guides/upload-media) gelten identische Dateien als dasselbe Medium.
- Bei Google gelöschte Fotos lädt RetroHub nicht erneut hoch. „Merkliste löschen“ im Dashboard überträgt alles neu.

## Daten

Zum Server gehen Fotos mit dem Geräteschlüssel verschlüsselt. Er hält immer nur ein Foto im Arbeitsspeicher und schreibt keines auf die Festplatte. Gespeichert werden Prüfsummen und Zeitpunkte. Die Fotos belegen bei Google Speicherplatz in Originalqualität.
