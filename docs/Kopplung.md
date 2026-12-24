# W995 · Gerätefreigabe 0.2.8

## Bedienung im vertrauenswürdigen Heimnetz

1. local_weather.py mit den privaten Adressen des PCs und des Handys starten, wie in der README beschrieben. Nur die angegebene Handy-IP darf den WLAN-Endpunkt ansprechen. Die IP ist kein Identitätsnachweis.
2. JAR 0.2.8 über einen vertrauenswürdigen Weg als Update installieren. Einstellungen behalten. Unter „Server einstellen“ muss die PC-Adresse mit Port 18766 stehen. Prüfe bei Bedarf zuerst den anonymen Verbindungstest.
3. Am PC [Konten und Dienste](http://127.0.0.1:18767/integrations) öffnen. Gewünschte Google-Dienste verbinden. Mit „Kalender öffnen“ und „Listen öffnen“ den Kontozugriff prüfen. Bei der Kopplung werden die dann aktiven Dienste freigegeben. Später verbundene Dienste im selben Browser unter „W995 · Gerätefreigabe“ einzeln für das Handy freigeben. Die bestehende Kopplung bleibt erhalten.
4. Am PC „W995 koppeln“ wählen. Am Handy „W995 koppeln“ → „QR scannen“, Kamerazugriff erlauben. Das ganze Quadrat mit weißem Rand mittig ins Bild nehmen und „Scannen“ drücken. Bei Fehlern „Ziffern eingeben“ wählen und am PC die 40 Ziffern aufklappen. Acht Blöcke mit je fünf Ziffern einschließlich führender Nullen eingeben. Fünf Minuten Zeit. QR-Code und Ziffern sind der geheime Geräteschlüssel. Keine Screenshots speichern oder teilen.
5. Die sechsstellige Prüfzahl am PC eingeben. Für automatische Verbindung „Dauerhaft verbinden“ markieren und „Freigeben“ drücken. Am Handy unbedingt „Prüfen“ drücken und die Speicherbestätigung abwarten. Ohne Haken bleibt die Sitzung auf 30 Minuten begrenzt.
6. Am W995 zurück ins Hauptmenü. Der Hauptkalender zeigt sieben Tage ab heute in Berliner Zeit. Bei mehreren Aufgabenlisten einmal eine auswählen. Die Auswahl bleibt bis zum Serverneustart erhalten. Hoch und runter blättern automatisch, rechts oder Mitte öffnet Details, links zeigt die Auswahl, 0 lädt neu. Aufgaben zeigen nur vorhandene Fälligkeiten. Einträge nach spätestens drei Minuten erneut öffnen. Lange Titel und Quellennamen werden auf 150 Zeichen begrenzt. Bei unklarer Zuordnung keine Aufgabe abhaken.
7. Zum Schreibtest eine eigens angelegte Testaufgabe öffnen, angezeigte Liste und Titel prüfen und „Abhaken“ bestätigen. Das ändert die Aufgabe bei Google. Bei einer unbestätigten Antwort die Liste erneut öffnen und erst nach Kontrolle entscheiden. Die Synchronisation erfolgt auf Abruf. Keine offline vorgemerkten Schreibzugriffe.
8. Bei dauerhafter Kopplung die App beenden und neu starten. „Aufgaben“ sollte direkt die Listen laden. „Trennen“ löscht die lokale Kopplung und versucht den Widerruf am PC. Bei Fehlern oder Geräteverlust am PC im ursprünglichen Browser „Sitzung widerrufen“ wählen. Nach einem Widerruf am PC auch den alten Eintrag am W995 über „W995 koppeln“ → „Trennen“ entfernen.

## Monatsblatt

In der Kalenderagenda # oder „Monat“ drücken. Die Pfeile bewegen die Auswahl tage- und wochenweise. * und # wechseln den Monat, 0 lädt den aktuellen Monat und markiert heute. Die blaue Fläche markiert heute, die weiße die Auswahl. Pro Tag erscheinen bis zu vier Punkte in den Farben der in Google ausgewählten Kalender. Unten steht die Tagesvorschau. Die Mitte öffnet bei belegten Tagen die ganze Liste. „Zurück“ führt vom Termin zur Tagesliste und zum Monatsblatt. „Agenda“ wechselt zur bisherigen Wochenliste. Für den Abruf gilt die Berliner Zeitzone. Nach drei Minuten bei Bedarf mit 0 neu laden.

## Scan prüfen

Bei K1 Kamerastart und Berechtigungen prüfen. Bei K2 die Kamera erneut über „QR im Fotomodus“ öffnen. Falls das Gerät diesen Modus ablehnt, den genauen Text von K2 Video notieren. K3 betrifft das Bildformat. Bei K4 mit unlesbarem QR das Browserfenster auf 175 bis 200 Prozent zoomen, weißen Rand vollständig sichtbar lassen, Handy parallel halten und ruhig auslösen. K5 betrifft den Schlüssel oder den Gerätespeicher. Zur Diagnose nur den Meldungstext weitergeben. Bei abgelaufener Kopplung am PC einen neuen Code erzeugen.

## Automatischer Zugriff

Wer das entsperrte W995 hat, kann Termine lesen und Aufgaben abhaken. Das private RMS der App enthält Serveradresse und Geräteschlüssel ohne Hardware-Schutz. Google-Zugangsdaten bleiben am PC. RetroHub speichert bei dauerhafter Kopplung genau eine Freigabe samt zugehörigen Google-Verbindungen, Browserkennung und Zähler unter %USERPROFILE%\.retrohub\w995.dpapi mit Windows-DPAPI. Nur auf einem vertrauenswürdigen Windows-Konto mit vertrauenswürdigen lokalen Anwendungen einsetzen. Browserkennung als HttpOnly-Cookie für bis zu ein Jahr, auch für andere Dienste auf 127.0.0.1. Der lokale Server muss laufen, die konfigurierten IP-Adressen müssen stimmen.

Bei verlorenem Browserprofil den lokalen Server beenden, w995.dpapi entfernen und neu starten. Keine alte Sicherung dieser Datei einspielen, da sie widerrufene Schlüssel und alte Zähler wiederherstellen kann. Deaktivieren oder Trennen eines Dienstes widerruft die Kopplung. Bei abgelaufener Google-Freigabe Dienst neu verbinden und erneut koppeln. Ein Widerruf löscht keine bereits angezeigten Daten.

## Protokoll und Prüfung

Nur die lokale WLAN-Anwendung bietet POST /v1/sync an. Der Docker-Server stellt keine öffentliche Gerätesynchronisation bereit. Der HTTP-Transport enthält verschlüsselte Binärnachrichten. Das Dashboard bleibt auf Loopback. Keine Weiterleitung ins Internet.

Der PC generiert mit cryptography einen 128-Bit-Schlüssel. Acht vorzeichenlose 16-Bit-Werte in Netzwerkreihenfolge ergeben die Anzeige. Nach erfolgreicher authentifizierter Testnachricht erzeugt der PC eine Zufallsprüfzahl, die nur in der verschlüsselten Antwort ans Handy geht. Die Freigabe am PC verlangt die Prüfzahl. Drei Fehlversuche verwerfen die Kopplung. Ohne Freigabe kein Zugriff auf Google. Bei temporärer Freigabe bleibt der Schlüssel im Arbeitsspeicher. RMS reserviert vor jedem Verbindungsstart einen neuen Zählerbereich. Der PC verwirft abgelaufene Sitzungen beim nächsten Zugriff.

Nachrichten verwenden [AES-128-GCM-SIV nach RFC 8452](https://www.rfc-editor.org/rfc/rfc8452) mit 16 Byte Tag. Die ersten zwölf Bytes sind die Nonce. ASCII RHQ1 für Anfragen und RHA1 für Antworten, gefolgt von demselben 64-Bit-Wert in Netzwerkreihenfolge. Die oberen 48 Bit bezeichnen die vorab reservierte Sitzung, die unteren 16 den Aufruf. AAD ist die UTF-8-Folge „RetroHub W995 /v1/sync 1“. Nur authentifizierte, streng aufsteigende Anfragen werden verarbeitet. Der Client akzeptiert nur die Antwort zum aktuellen Aufruf. Maximal 128 Byte Anfrage und 5000 Byte Antwort. Weder Schlüssel noch Google-Token werden im WLAN-Nutztext übertragen. Größen, Richtung, IP-Adressen und Zeitpunkte sind sichtbar. Kein Schutz gegen Störung, kompromittierte Endgeräte oder nachträgliche Offenlegung des Sitzungsschlüssels.

Befehle pair, status, calendar, tasks, open, sources, month, day, list, page, window, done, close. Kurzlebige zufällige Verweise gelten nur im angezeigten Kontext. Abschluss nur für die geladene Liste und Aufgabe, mit ETag und einmalig verbrauchtem Verweis. Keine automatische Wiederholung. Serverseitig Google-Zugriff über HTTPS wie im Dashboard.

mobile/bc.py extrahiert beim Build per SHA-256 fixierte Bouncy-Castle-Quellteile. GCM-SIV und Hilfsklassen stammen aus 1.83, die eigenständige AES-Engine aus 1.70. Der Build passt den Konstruktoraufruf an und nimmt nur CLDC-kompatible Array-Methoden auf. Lizenz in der JAR. Der Mix ist eine lokale Portierung, kein zertifiziertes Kryptomodul.

Tests nach dem Build mit python -m pytest -q und python -m tests.sync_smoke aus der Projektumgebung. Die Tests verwenden simulierte Google-Antworten und prüfen unter anderem manipulierte Anfragen und Antworten, Wiederholung, Seitenauswahl, fehlende Freigabe, Ablauf und Widerruf. Die echte Hardware, die Google-Freigabe und das Endergebnis einer echten Schreiboperation müssen am Gerät geprüft werden. Keine unabhängige Sicherheitsprüfung. Die bisherige Wetter- und Ping-Statistik umfasst die privaten Nachrichten nicht.
