# Google Kalender, Tasks und Kontakte

## Dashboard · empfohlen

Die eigene RetroHub-Instanz benötigt einen Google-OAuth-Client. Ein bereits mit einem anderen Dienst verbundenes Konto gibt RetroHub keinen Zugriff.

1. In der [Cloud Console](https://console.cloud.google.com/projectcreate) ein Projekt auswählen oder erstellen. [Calendar API](https://console.cloud.google.com/apis/library/calendar-json.googleapis.com) [Tasks API](https://console.cloud.google.com/apis/library/tasks.googleapis.com) und [People API](https://console.cloud.google.com/apis/library/people.googleapis.com) für die gewünschten Dienste aktivieren.
2. Unter [Google Auth Platform](https://console.cloud.google.com/auth/overview) die App konfigurieren und bei externer Zielgruppe im Testbetrieb das eigene Konto als Testnutzer hinzufügen. Unter Datenzugriff openid und die folgenden Bereiche mit dem Präfix https://www.googleapis.com/auth/ eintragen. Alle Dienste nutzen userinfo.email für die Kontoanzeige. Der Kalender benötigt calendar.calendarlist.readonly und calendar.events.readonly. Für das Abhaken benötigt Tasks den Bereich tasks, der bei Google auch weitere Änderungen erlaubt. Die Kontakte benötigen contacts.readonly, also nur Lesezugriff. Für Fotos gilt die [eigene Anleitung](Fotos.md).
3. Unter [Clients](https://console.cloud.google.com/auth/clients) eine **Webanwendung** erstellen. Unter „Autorisierte Weiterleitungs-URIs“ exakt `http://127.0.0.1:18767/google/callback` für den PC eintragen. Für den Server die echte HTTPS-Domain mit demselben Pfad verwenden. Für getrennte Test- und Produktivumgebungen eigene Clients verwenden.
4. Die heruntergeladene Web-Client-JSON auf dem PC als `%USERPROFILE%\.retrohub\google.json` außerhalb des Projekts speichern. Nur für den eigenen Benutzer zugänglich machen. Keine Schlüssel in den Chat kopieren.
5. Bei laufendem local_weather.py im Browser [W995 & Konten](http://127.0.0.1:18767/integrations) neu laden. Den gewünschten Dienst verbinden und bei Google bestätigen. Für weitere Dienste wiederholen. Über „Kalender öffnen“ oder „Listen öffnen“ die Quelle auswählen. Beim Abhaken die Liste und den Aufgabentitel prüfen. Google wird erst nach Bestätigung aktualisiert.

Ohne [dauerhafte Kopplung](Kopplung.md) speichert die Vorschau Verbindungen im Arbeitsspeicher der lokalen Anwendung, an die Browsersitzung gebunden. Nach 30 Minuten Inaktivität oder einem Neustart erneut anmelden. Die [lokale HTTP-Ausnahme von Google](https://developers.google.com/identity/protocols/oauth2/web-server) gilt nur für die Loopback-Entwicklung. Nur am vertrauenswürdigen PC einsetzen. Im Google-Testbetrieb können [Refresh-Tokens nach sieben Tagen ablaufen](https://developers.google.com/identity/protocols/oauth2).

**Deaktivieren** verhindert Abrufe. **Trennen** entfernt den gespeicherten Zugriff aus der Anwendung. Die Freigabe bei Google separat im [Google-Konto](https://myaccount.google.com/connections) widerrufen, wenn gewünscht. Das kann andere Dienste desselben Google-Projekts betreffen.

## Kontakte am W995

1. People API im Google-Projekt aktivieren und den Bereich contacts.readonly unter Datenzugriff eintragen.
2. Im Dashboard unter W995 & Konten „Google Kontakte“ verbinden. „Kontakte öffnen“ prüft den Zugriff.
3. Oben auf derselben Seite bei „W995 · Gerätefreigabe“ die Kontakte freigeben. Eine neue Kopplung ist nicht nötig.
4. Am W995 „Kontakte“ öffnen. Hoch und runter blättert, 2 bis 9 springt zu den Buchstaben der Taste, 1 zu Einträgen ohne Buchstaben am Anfang, 0 lädt neu. OK zeigt die Details.
5. „Im Telefon speichern“ in den Optionen der Liste oder der Details legt den Kontakt im Telefonbuch an. Das Telefon fragt dafür nach der Erlaubnis.

Übernommen werden Name, Nummern, E-Mail-Adressen, Firma, Position und Adresse, soweit das Telefonbuch Platz dafür hat. Die App nennt die Zahl der ausgelassenen Angaben. Ist ein Nummerntyp schon belegt, landet die Nummer unter einem freien Typ. Der Geburtstag wird nur angezeigt. Das ist eine einmalige Kopie ohne Abgleich. Die App liest das Telefonbuch nicht und erkennt deshalb vorhandene Einträge nicht. Nur ein zweites Speichern in derselben Sitzung verhindert sie.

Der Server hält die Kontakte höchstens 30 Minuten zur Benutzung im Arbeitsspeicher und schreibt sie nicht auf die Festplatte. Zum Handy gehen sie verschlüsselt. Wer das entsperrte W995 hat, kann nach der Freigabe alle Kontakte sehen.

## Selbst gehosteter Server

Nur für einen Betreiber hinter dem authentifizierten HTTPS-Dashboard gemäß [Betriebsanleitung](Betrieb.md). Auch /google/callback und /integrations hinter Caddy schützen. Keine URL- oder Header-Protokollierung für OAuth. Ein einzelner Worker verwaltet den kurzlebigen Anmeldestatus und die Bestätigungen.

Für das zusätzliche Compose-Profil RH_ORIGIN auf die vollständige HTTPS-Adresse ohne abschließenden Schrägstrich setzen. RH_GOOGLE_CLIENT_FILE und RH_GOOGLE_KEY_FILE sind absolute Pfade außerhalb des Repositorys zur Web-Client-JSON und zu einem separaten Fernet-Schlüssel. Schlüssel einmalig per `python -c "from cryptography.fernet import Fernet; open('google.key','xb').write(Fernet.generate_key())"` in einem privaten Verzeichnis mit restriktiven Rechten erzeugen. Beide Dateien nur für den Betreiber und die Container-UID 10001 lesbar bereitstellen. Optionales Setup mit `docker compose -f compose.yaml -f compose.google.yaml config --quiet` prüfen und dieselbe Dateikombination für den Betrieb verwenden.

Die SQLite-Tabelle google_links enthält verschlüsselte Refresh-Tokens, E-Mail-Adressen, Verknüpfungsdaten und Aktivitätsstatus. Schlüssel getrennt vom Datenbankbackup sichern. Frühere Backups können noch getrennte Freigaben enthalten. Bei Verlust oder Kompromittierung bei Google widerrufen. Kein Hintergrundabgleich, Google-Daten gehen nur verschlüsselt an das gekoppelte W995.

## Alternative · eigenständiger Desktop-Planer

Nur für RetroHub-Planer.cmd gelten die folgenden Schritte. Der Desktop-Client und der Webclient sind verschiedene OAuth-Clienttypen.

1. In der [Google Cloud Console](https://console.cloud.google.com/projectcreate) ein eigenes Projekt für RetroHub erstellen und auswählen.
2. Im selben Projekt [Google Calendar API](https://console.cloud.google.com/apis/library/calendar-json.googleapis.com) und [Google Tasks API](https://console.cloud.google.com/apis/library/tasks.googleapis.com) aktivieren.
3. [Google Auth Platform](https://console.cloud.google.com/auth/overview) konfigurieren. Als privaten Nutzer die externe Zielgruppe im Testbetrieb verwenden und das eigene Konto als Testnutzer hinzufügen. Bei verwalteten Konten gelten die Vorgaben der Organisation.
4. Unter Datenzugriff die drei Bereiche calendar.calendarlist.readonly, calendar.events.readonly und tasks mit dem Präfix https://www.googleapis.com/auth/ hinterlegen. Das Tasks-Recht erlaubt Google-seitig auch andere Änderungen. RetroHub verwendet als einzigen Schreibzugriff den Abschluss einer ausgewählten Aufgabe.
5. Unter [Clients](https://console.cloud.google.com/auth/clients) einen OAuth-Client vom Typ **Desktop-App** erstellen. JSON herunterladen und in einem privaten lokalen Ordner außerhalb von Projekt und Cloud-Synchronisation ablegen. Keine Schlüssel in den Chat kopieren.
6. Im Projektordner einmalig unter Windows mit Python 3.13 und Tk die Abhängigkeiten installieren. Bei bestehender Projektumgebung genügt der zweite Befehl.

```powershell
python -m venv .venv
.venv/Scripts/python -m pip install -r requirements-planner.txt
```

## Benutzung

RetroHub-Planer.cmd starten, **Google verbinden** wählen und die JSON-Datei öffnen. Im Systembrowser das Konto und die Rechte prüfen. Das Anmeldefenster wartet maximal drei Minuten. Bei Ablehnung oder Zeitüberschreitung erneut verbinden.

Oben links einen Kalender oder eine Aufgabenliste wählen. Kalender zeigen sieben Tage ab heute in Berliner Zeit inklusive wiederkehrender Termine und ganztägiger Einträge. Mit den Pfeiltasten im Fenster jeweils sieben Tage wechseln. Aufgaben erscheinen pro Liste mit Fälligkeitsdatum. Die Anzeige ist flach, Unteraufgaben werden nicht eingerückt. Für einen ersten Schreibtest eine eigens angelegte Testaufgabe wählen und **Abhaken** bestätigen. Dies ändert die Aufgabe bei Google. Bei unklarer Rückmeldung zuerst aktualisieren. **Neu laden** aktualisiert auch die verfügbaren Kalender und Listen.

## Grenzen

Der Planer verwendet die Google-Clientbibliothek mit PKCE und vorübergehendem OAuth-Rückruf auf 127.0.0.1. Google-Zugriff über HTTPS. Keine Token- oder Kalenderdatei, kein Hintergrundabgleich. **Trennen** beendet die lokale Sitzung. Die Freigabe lässt sich separat im [Google-Konto](https://myaccount.google.com/connections) widerrufen. Nach Ablauf erneut anmelden. Pro Quelle maximal 25 Seiten mit je 100 Einträgen, maximal 512 KiB pro Antwort. Der Planer meldet bei Überschreitung einen Fehler.

Für die lokale Übertragung mit dem Web-Dashboard gilt die [Anleitung zur Kopplung](Kopplung.md). Der separate Desktop-Planer teilt seine Anmeldung nicht mit dem Handy.

Referenzen für [Desktop-OAuth](https://developers.google.com/identity/protocols/oauth2/native-app), [Termine](https://developers.google.com/workspace/calendar/api/v3/reference/events/list), [Listen](https://developers.google.com/workspace/tasks/reference/rest/v1/tasklists/list), [Aufgaben](https://developers.google.com/workspace/tasks/reference/rest/v1/tasks/list) und [Statusänderungen](https://developers.google.com/workspace/tasks/reference/rest/v1/tasks/patch).
