#!/usr/bin/env bash
# Installe l'appli web MyTubeDesk sur la VM debian-java (à lancer en tant que pierre).
# Usage : curl -fsSL https://raw.githubusercontent.com/pnicolas57/mytubedesk/main/deploy/vm/installer.sh | bash
set -euo pipefail
RAW=https://raw.githubusercontent.com/pnicolas57/mytubedesk/main/deploy/vm

echo "== 1/3 Conteneur mytubedesk-web"
mkdir -p ~/mytubedesk-web
curl -fsSL "$RAW/compose.yaml" -o ~/mytubedesk-web/compose.yaml
[ -f ~/mytubedesk-web/.env ] || echo "IMAGE_TAG=main" > ~/mytubedesk-web/.env
cd ~/mytubedesk-web
docker compose pull
docker compose up -d

echo "== 2/3 Caddy"
cd ~/caddy
if grep -q mytubedesk Caddyfile; then
  echo "Caddyfile contient déjà mytubedesk : inchangé."
else
  cp Caddyfile "Caddyfile.avant-mytubedesk-$(date +%F-%H%M)"
  curl -fsSL "$RAW/Caddyfile" -o Caddyfile.nouveau
  docker compose cp Caddyfile.nouveau caddy:/tmp/Caddyfile.test
  if docker compose exec -T caddy caddy validate --adapter caddyfile --config /tmp/Caddyfile.test; then
    cat Caddyfile.nouveau > Caddyfile && rm Caddyfile.nouveau
    docker compose restart caddy
  else
    rm -f Caddyfile.nouveau
    echo "Caddyfile invalide : l'ancien est conservé, rien n'a été redémarré." >&2
    exit 1
  fi
fi

echo "== 3/3 Vérification"
sleep 3
docker ps --filter name=mytubedesk-web --format '{{.Names}}  {{.Status}}'
curl -s -o /dev/null -w "https://pierrenicolas57.freeboxos.fr/mytubedesk/ -> HTTP %{http_code}\n" https://pierrenicolas57.freeboxos.fr/mytubedesk/ || true
echo "Terminé. Pense à ajouter https://pierrenicolas57.freeboxos.fr aux origines du client OAuth Web."
