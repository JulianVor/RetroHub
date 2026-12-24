# W995 · Private Sitzung 0.2.3

## Bedienung im vertrauenswürdigen Heimnetz

1. local_weather.py mit den privaten Adressen des PCs und des Handys starten, wie in der README beschrieben. Nur die angegebene Handy-IP darf den WLAN-Endpunkt ansprechen. Die IP ist kein Identitätsnachweis.
2. JAR 0.2.3 über einen vertrauenswürdigen Weg als Update installieren. Einstellungen behalten. Unter „Server einstellen“ muss die PC-Adresse mit Port 18766 stehen. Prüfe bei Bedarf zuerst den anonymen Verbindungstest.
3. Am PC [Konten und Dienste](http://127.0.0.1:18767/integrations) öffnen. Gewünschte Google-Dienste verbinden. Mit „Kalender öffnen“ und „Listen öffnen“ den Kontozugriff prüfen. Nur die beim Start der Kopplung aktiven Dienste werden freigegeben.
4. Auf dem PC „W995 koppeln“ wählen. Den Einmalschlüssel innerhalb von fünf Minuten am W995 unter „W995 koppeln“ in acht Blöcken zu je fünf Ziffern eingeben, einschließlich führender Nullen. Siebenmal „Weiter“, dann „Koppeln“. Den Schlüssel niemals teilen, fotografieren oder wiederverwenden.
5. Die sechsstellige Prüfzahl vom Handy am PC eintragen und „Freigeben“ drücken. Bei Eingabefehlern wenn nötig widerrufen und neu beginnen. Ohne Google-Verbindung ist die Kopplung nur ein Test. Nach dem Verbinden dann eine neue Kopplung starten.
6. Am W995 zurück ins Hauptmenü. Kalender oder Aufgaben öffnen, Quelle wählen. Termine für sieben Tage ab heute in Berliner Zeit, offene Aufgaben mit Fälligkeitsdatum. Sechs Einträge je Seite. Einträge nach spätestens drei Minuten erneut öffnen. Lange Titel und Quellennamen werden auf 150 Zeichen begrenzt. Bei unklarer Zuordnung keine Aufgabe abhaken.
7. Zum Schreibtest eine eigens angelegte Testaufgabe öffnen, angezeigte Liste und Titel prüfen und „Abhaken“ bestätigen. Das ändert die Aufgabe bei Google. Bei einer unbestätigten Antwort die Liste erneut öffnen und erst nach Kontrolle entscheiden. Die Synchronisation erfolgt auf Abruf. Keine offline vorgemerkten Schreibzugriffe.
8. Nach dem Test „Sitzung widerrufen“ am PC oder „Trennen“ auf dem Handy, dann die App beenden. Nach Neustart oder Ablauf neu koppeln. Bereits dargestellte Daten können auf dem Bildschirm sichtbar bleiben. Dienst deaktivieren oder trennen beendet die zugehörige Gerätesitzung. Nach Serverneustart ist auch die lokale Google-Anmeldung zu erneuern.

## Protokoll und Prüfung

Nur die lokale WLAN-Anwendung bietet POST /v1/sync an. Der Docker-Server stellt keine öffentliche Gerätesynchronisation bereit. Der HTTP-Transport enthält verschlüsselte Binärnachrichten. Das Dashboard bleibt auf Loopback. Keine Weiterleitung ins Internet.

Der PC generiert mit cryptography einen 128-Bit-Schlüssel. Acht vorzeichenlose 16-Bit-Werte in Netzwerkreihenfolge ergeben die Anzeige. Nach erfolgreicher authentifizierter Testnachricht erzeugt der PC eine Zufallsprüfzahl, die nur in der verschlüsselten Antwort ans Handy geht. Die Freigabe am PC verlangt die Prüfzahl. Drei Fehlversuche verwerfen die Kopplung. Ohne Freigabe kein Zugriff auf Google. Der Schlüssel bleibt im Arbeitsspeicher. In RMS steht neben den bisherigen öffentlichen Einstellungen nur ein monotoner Sitzungszähler. Der PC verwirft abgelaufene Sitzungen beim nächsten Zugriff.

Nachrichten verwenden [AES-128-GCM-SIV nach RFC 8452](https://www.rfc-editor.org/rfc/rfc8452) mit 16 Byte Tag. Die ersten zwölf Bytes sind die Nonce. ASCII RHQ1 für Anfragen und RHA1 für Antworten, gefolgt von demselben 64-Bit-Wert in Netzwerkreihenfolge. Die oberen 48 Bit bezeichnen die vorab reservierte Sitzung, die unteren 16 den Aufruf. AAD ist die UTF-8-Folge „RetroHub W995 /v1/sync 1“. Nur authentifizierte, streng aufsteigende Anfragen werden verarbeitet. Der Client akzeptiert nur die Antwort zum aktuellen Aufruf. Maximal 128 Byte Anfrage und 5000 Byte Antwort. Weder Schlüssel noch Google-Token werden im WLAN-Nutztext übertragen. Größen, Richtung, IP-Adressen und Zeitpunkte sind sichtbar. Kein Schutz gegen Störung, kompromittierte Endgeräte oder nachträgliche Offenlegung des Sitzungsschlüssels.

Befehle pair, calendar, tasks, list, page, done, close. Kurzlebige zufällige Verweise gelten nur im angezeigten Kontext. Abschluss nur für die geladene Liste und Aufgabe, mit ETag und einmalig verbrauchtem Verweis. Keine automatische Wiederholung. Serverseitig Google-Zugriff über HTTPS wie im Dashboard.

mobile/bc.py extrahiert beim Build per SHA-256 fixierte Bouncy-Castle-Quellteile. GCM-SIV und Hilfsklassen stammen aus 1.83, die eigenständige AES-Engine aus 1.70. Der Build passt den Konstruktoraufruf an und nimmt nur CLDC-kompatible Array-Methoden auf. Lizenz in der JAR. Der Mix ist eine lokale Portierung, kein zertifiziertes Kryptomodul.

Tests nach dem Build mit python -m pytest -q und python -m tests.sync_smoke aus der Projektumgebung. Die Tests verwenden simulierte Google-Antworten und prüfen unter anderem manipulierte Anfragen und Antworten, Wiederholung, Seitenauswahl, fehlende Freigabe, Ablauf und Widerruf. Die echte Hardware, die Google-Freigabe und das Endergebnis einer echten Schreiboperation müssen am Gerät geprüft werden. Keine unabhängige Sicherheitsprüfung. Die bisherige Wetter- und Ping-Statistik umfasst die privaten Nachrichten nicht.
