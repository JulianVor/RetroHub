# Betrieb auf Ubuntu

## Vorbereitung

Vor dem Einsatz Domain, DNS, freie Ports, freien Speicher und RAM sowie die tatsächliche Caddy-Topologie mit dem Betreiber klären. Nur lesend docker compose ls, docker ps, docker network ls, ss -ltn und die Mounts und Netzwerke des Caddy-Containers prüfen. Keine Umgebungsvariablen oder Schlüssel veröffentlichen. Bei vorhandenen RetroHub-Ressourcen zuerst Eigentum und Version klären. Freigabe vor Serveränderungen einholen.

## Installation

1. Neuen Projektordner /opt/retrohub mit eingeschränkten Rechten anlegen. Nur versionierte Dateien übertragen. .env.example als .env mit Modus 600 kopieren. RH_PORT auf freien Loopback-Port setzen. RH_KEY als zufälligen lokalen Wert mit mindestens 32 Zeichen erzeugen, etwa über openssl rand -hex 32. Nur für App und bestehenden Caddy bereitstellen. Ohne Schlüssel bleibt das Dashboard gesperrt.
2. Im Ordner docker compose config --quiet, docker compose build und docker compose up -d ausführen. Mit curl -i http://127.0.0.1:18765/v1/ping prüfen, Port ggf. anpassen. GET / ohne internen Header muss 403 liefern. docker compose stats --no-stream und docker compose ps prüfen.
3. Bestehende Caddy-Konfiguration und zugehörige Umgebungsdateien mit Rechten und Zeitstempel sichern. Caddyfile.example gilt für Caddy mit Host-Netzzugriff. Bei Caddy im Bridge-Netz ist 127.0.0.1 der Proxy selbst. Erst nach Freigabe ein dediziertes gemeinsames Netz und einen eindeutigen Alias für die App konfigurieren, beide Upstreams auf diesen Alias mit Port 8000 ändern. Keine bestehenden Netzwerke entfernen.
4. Beispiel als zusätzlichen Site-Block mit echter Domain übernehmen. RH_BCRYPT mit caddy hash-password interaktiv erzeugen. Hash und RH_KEY in der Caddy-Prozessumgebung bereitstellen. Compose .env ist für den bestehenden Proxy nicht automatisch verfügbar. [Caddy basic_auth](https://caddyserver.com/docs/caddyfile/directives/basic_auth) ausschließlich über HTTPS einsetzen. Das Beispiel wurde isoliert mit 2.10.2 und Platzhaltern validiert.
5. Gesamtkonfiguration im echten Caddy-Kontext mit caddy validate --config /etc/caddy/Caddyfile prüfen, Pfad anpassen. Nur bei Erfolg und Freigabe caddy reload --config /etc/caddy/Caddyfile. HTTPS-Zertifikat, 401 ohne Anmeldung, Dashboard mit Anmeldung, öffentlichen Ping und bestehende Sites prüfen. Bei Fehler Sicherung wiederherstellen, validieren und erneut laden. Kein zweiter Proxy.

## Backup, Restore und Update

Beispiel für das eigene benannte Volume im Projektordner. Backup mit restriktiven Rechten außerhalb des Projekts aufbewahren. Bei Fehlern anhalten. Vor Restore die aktuelle Version separat sichern und ausdrückliche Freigabe einholen.

```sh
umask 077
backup="retrohub-$(date +%Y%m%d-%H%M%S).sqlite"
docker compose stop app
docker compose cp app:/data/retrohub.sqlite "$backup"
python3 -c 'import sqlite3,sys; assert sqlite3.connect(sys.argv[1]).execute("pragma integrity_check").fetchone()==("ok",)' "$backup"
docker compose start app
```

Nur nach sauberem Stopp sichern. Bei Journal- oder WAL-Dateien zuerst Konsistenz klären. Für Restore geprüfte Sicherung bei gestoppter App mit docker compose cp in /data/restore.sqlite kopieren und über einen einmaligen Compose-Job als root im eigenen Volume installieren.

```sh
docker compose stop app
docker compose cp "$backup" app:/data/restore.sqlite
docker compose run --rm --no-deps --user 0 app install -o 10001 -g 10001 -m 600 /data/restore.sqlite /data/retrohub.sqlite
docker compose start app
```

Für Updates vorab Commit, Image-ID, Konfiguration und Sicherung festhalten. Neue Version separat testen, dann nur dieses Projekt mit docker compose up -d --build app aktualisieren. Ping, Dashboard, RAM und Fehler prüfen. Bei Problemen vorherige Version und gegebenenfalls passende SQLite-Sicherung wiederherstellen. Kein automatischer Updater. Restore vor Produktiveinsatz an einer Kopie erproben.
