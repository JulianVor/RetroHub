# Betrieb auf Ubuntu

## Vorbereitung

Vor dem Einsatz Domain, DNS, freie Ports, freien Speicher und RAM sowie die tatsächliche Caddy-Topologie mit dem Betreiber klären. Nur lesend docker compose ls, docker ps, docker network ls, ss -ltn und die Mounts und Netzwerke des Caddy-Containers prüfen. Keine Umgebungsvariablen oder Schlüssel veröffentlichen. Bei vorhandenen RetroHub-Ressourcen zuerst Eigentum und Version klären. Freigabe vor Serveränderungen einholen.

## Installation für retrohub.fotosvorju.de

Die Serverkonfiguration verwendet das vorhandene externe Docker-Netz fotosvorju-proxy und den Alias retrohub-web auf Port 8000. Kein Host-Port wird veröffentlicht. Die Datei deploy/Caddyfile.global enthält ausschließlich die Ergänzung für Canasta. Die bestehende Datei niemals damit überschreiben. Caddyfile.example gilt nur für die separate lokale Variante mit compose.local.yaml und Host-Proxy.

1. In /opt/RetroHub die .env mit Modus 600 schützen. RH_KEY einmal mit openssl rand -hex 32 erzeugen und als 64 Hexzeichen ohne Anführungszeichen eintragen. Den Schlüssel privat halten. DNS für retrohub.fotosvorju.de prüfen.
2. Mit docker compose config --quiet prüfen und mit docker compose up -d --build app starten. Aus dem Proxy mit docker exec fotosvorju-caddy-1 wget -qO- http://retrohub-web:8000/v1/ping testen.
3. Einmal bash deploy/prepare.sh ausführen. Das Skript fragt nach dem Passwort für admin, speichert Hash und internen Header im persistenten Caddy-Volume unter /data/retrohub, prüft die Kombination aus eingebundener Caddyfile und neuer Site, sichert /root/fotosvorju/config/Caddyfile.global und ergänzt den Block. Keine automatische Aktivierung. Bei einem Abbruch nach der Passwortvergabe die Dateien login und header prüfen. Das Skript überschreibt sie bei Wiederholung nicht. Die beiden Dateien müssen bei einer Wiederherstellung vor dem Start von Caddy vorhanden sein. Das Volume und Caddys wirksame Konfiguration vertraulich behandeln.
4. Über Canasta die Caddyfile neu generieren und aktivieren. Vor einem Neustart Ausfallzeit aller Sites berücksichtigen und Freigabe einholen. Ein einfaches Neuladen der alten /etc/caddy/Caddyfile enthält die Änderungen noch nicht. HTTPS prüfen. Erwartet werden 401 ohne Anmeldung, Dashboard nach Anmeldung und 200 für /v1/ping. Bestehende Sites prüfen. Bei Problemen die ausgegebene Sicherung wiederherstellen und Canasta erneut generieren lassen.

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
