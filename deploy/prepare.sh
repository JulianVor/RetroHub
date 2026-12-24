#!/usr/bin/env bash
# One-time setup. Never print the internal key or restart Canasta.
set -euo pipefail
umask 077
cd /opt/RetroHub
proxy=fotosvorju-caddy-1
global=/root/fotosvorju/config/Caddyfile.global
test -f "$global" && test -w "$global" || exit 1
if grep -Fq retrohub.fotosvorju.de "$global"; then
    echo "RetroHub bereits eingetragen. Abbruch."; exit 1
fi
docker network inspect fotosvorju-proxy >/dev/null
docker compose config --quiet
docker exec "$proxy" sh -ec 'test ! -e /data/retrohub/login && test ! -e /data/retrohub/header' || {
    echo "Caddy-Zugangsdaten prüfen. Vorhandene Dateien bleiben erhalten."; exit 1
}
key=$(sed -n 's/^RH_KEY=//p' .env)
if [[ ! $key =~ ^[a-fA-F0-9]{64}$ || $(grep -c '^RH_KEY=' .env) != 1 ]]; then
    echo "Eine Zeile RH_KEY= mit 64 Hexzeichen in .env erforderlich."; exit 1
fi
if [[ -n ${RH_KEY:-} && $RH_KEY != "$key" ]]; then
    echo "Abweichendes RH_KEY in der Shell."; exit 1
fi
chmod 600 .env
echo "Neues Dashboard-Passwort für admin eingeben."
read -rs -p "Passwort: " password
echo
read -rs -p "Wiederholen: " confirm
echo
[[ -n "$password" && "$password" == "$confirm" ]] || exit 1
printf '%s\n' "$password" | docker exec -i "$proxy" sh -ec '
    umask 077
    mkdir -p /data/retrohub
    hash=$(caddy hash-password)
    case "$hash" in \$2*) ;; *) exit 1 ;; esac
    printf "admin %s\n" "$hash" > /data/retrohub/login
'
unset password confirm
printf 'header_up X-RetroHub-Key %s\n' "$key" |
    docker exec -i "$proxy" sh -ec 'umask 077; cat > /data/retrohub/header'
unset key
# Validate the live base plus the new site before touching the global file.
docker exec -i "$proxy" sh -ec '
    cd /etc/caddy
    { cat Caddyfile; echo; cat; } | caddy validate --config - --adapter caddyfile
' < <(cat deploy/Caddyfile.global; echo; cat deploy/Caddyfile.phone)
backup="$global.bak.$(date +%Y%m%d-%H%M%S)"
cp -p "$global" "$backup"
{ echo; cat deploy/Caddyfile.global; echo; cat deploy/Caddyfile.phone; } >> "$global"
echo "Ergänzt. Sicherung: $backup"
echo "Canasta wurde nicht neu gestartet."
