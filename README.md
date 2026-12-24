# RetroHub 0.1.0

Selbst gehosteter Verbindungstest für Java ME. Das W995 fordert per Tastendruck eine kleine öffentliche Testantwort an. 21 °C ist ein fester Prüfwert. Das Dashboard zählt erzeugte Antworten einschließlich abgebrochener Übertragungen. Keine Benutzerkonten, Telemetrie oder externen Dienste.

## Erster Test am W995

1. PC und Handy in dasselbe vertrauenswürdige WLAN bringen. Private IPv4-Adressen im Router prüfen. Geräte müssen sich gegenseitig erreichen können.
2. Im Projektordner unter Windows mit Python 3.13 ausführen. Die zwei Beispieladressen durch PC und Handy in dieser Reihenfolge ersetzen. Bei bereits eingerichteter Umgebung genügt die letzte Zeile.

```powershell
python -m venv .venv
.venv/Scripts/python -m pip install -r requirements-dev.txt
.venv/Scripts/python lan_test.py 192.168.1.10 192.168.1.23
```

3. [RetroHub.jar](dist/RetroHub.jar) und [RetroHub.jad](dist/RetroHub.jad) unverändert zusammen per USB oder Bluetooth übertragen. JAD öffnen, alternativ JAR direkt installieren. Testversion ist unsigniert. Falls das Telefon die Installation ablehnt, genaue Meldung festhalten.
4. Unter **Server einstellen** die vom PC ausgegebene Adresse mit Port 18766 speichern. Der voreingestellte Beispielhost ist ein Platzhalter. **Verbindung testen** wählen, WLAN auswählen und Netzzugriff für diesen Test erlauben. Erwartet werden 21 °C, 22 B und Laufzeit. Bei Timeout WLAN-Isolation und Firewall prüfen. Keine öffentliche Portweiterleitung einrichten.
5. Unter Geräteinfo Plattform, Profile, freien Heap und nutzbare Fläche notieren. App neu starten und prüfen, ob die Adresse erhalten bleibt. Test mit ausgeschaltetem WLAN ohne Mobilfunk wiederholen. Fehlermeldung und Wartezeit protokollieren. Mit Strg+C den PC-Test beenden.

Der WLAN-Test verwendet eine eigene lokale retrohub.sqlite und bietet kein Dashboard. Die IP-Filterung ist keine Authentifizierung. HTTP ausschließlich für diesen anonymen Test verwenden.

## Build und Regression

JDK 21 mit java und javac im PATH, Python 3.13. Die erste Ausführung lädt die in mobile/tools.lock festgelegten Werkzeuge von Maven Central und prüft SHA-256. Die Hashes stammen vom Erstdownload. Die MicroEmulator-API-JARs bilden das SDK für CLDC 1.1 und MIDP 2.0. ECJ 4.6.1 kompiliert gegen diesen Bootclasspath auf 45.3, ProGuard 6.2.2 erzeugt CLDC-StackMaps. Kein Hersteller-SDK. Die geradlinige anonyme Callback-Klasse benötigt keine Sprungziele. Build-Ausgaben in dist sind lokal und nicht versioniert.

```powershell
python mobile/build.py
.venv/Scripts/python -m pytest -q
docker compose -p retrohub-test02 up -d --build
python tests/smoke.py
docker compose -p retrohub-test02 stop
```

Der Smoke-Test startet einen Test-MIDlet als Unterklasse aus dem Klassenpfad mit der gebauten JAR, öffnet das Menü und ruft die echte Netzwerkfunktion auf. Er benötigt freie Loopback-Ports 18765 (Container) und 18766 (Messproxy). Der Test beendet die Emulator-JVM nach vier Sekunden. Installation, Tastendrücke, Java-Sicherheitsdialoge und Hersteller-TLS sind damit noch offen.

[Betrieb, Sicherungen und Updates](docs/Betrieb.md) · [Protokoll, Messungen und Sicherheitsgrenzen](docs/Technik.md) · [Änderungen und Roadmap](CHANGELOG.md)
