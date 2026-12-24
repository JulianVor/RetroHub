# Google Kalender und Google Tasks

## Eigene Anmeldung einrichten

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

Der ungeprüfte WLAN-Transport des W995 bleibt getrennt. Das MIDlet benutzt ausschließlich erfundene Beispiele im Arbeitsspeicher. Erledigt-Markierungen verschwinden nach Beenden. Vor einer echten Geräteanbindung müssen Serverauthentifizierung, Vertraulichkeit, Gerätekopplung, Widerruf, Schutz vor Wiederholungen und Bestätigung von Schreibvorgängen auf dem W995 geprüft werden.

Referenzen für [Desktop-OAuth](https://developers.google.com/identity/protocols/oauth2/native-app), [Termine](https://developers.google.com/workspace/calendar/api/v3/reference/events/list), [Listen](https://developers.google.com/workspace/tasks/reference/rest/v1/tasklists/list), [Aufgaben](https://developers.google.com/workspace/tasks/reference/rest/v1/tasks/list) und [Statusänderungen](https://developers.google.com/workspace/tasks/reference/rest/v1/tasks/patch).
