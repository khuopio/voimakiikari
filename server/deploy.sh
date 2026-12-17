#!/usr/bin/env bash
# Updates the server on the host with as short a break as possible:
#   ~/voimakiikari/server/deploy.sh
# 1. Pulls the latest code.
# 2. Builds the new images while the old containers keep serving (this is the slow part).
# 3. Restarts only the containers whose image or settings changed. A server restart takes
#    a few seconds, and Caddy holds API requests meanwhile, so apps rarely notice.
# 4. If the Caddyfile changed, restarts Caddy so it reads the new file (about a second).
#
# Everything is inside main, so bash has read the whole file before git pull can change it.
set -euo pipefail

main() {
  cd "$(dirname "$(readlink -f "$0")")"

  local before after
  before=$(sha256sum Caddyfile)
  git -C .. pull --ff-only
  after=$(sha256sum Caddyfile)

  echo "Building images (the site and API keep running)..."
  docker compose build

  echo "Restarting changed containers..."
  docker compose up -d --remove-orphans

  # Compose does not notice an edited Caddyfile, and git replaces the file, which the
  # running container's mount does not follow.
  if [[ "$before" != "$after" ]]; then
    echo "Caddyfile changed: restarting Caddy..."
    docker compose up -d --force-recreate --no-deps caddy
  fi

  docker image prune -f >/dev/null
  echo "Waiting for the server..."
  for _ in $(seq 1 30); do
    if docker compose exec -T caddy wget -qO- http://server:8080/health >/dev/null 2>&1; then
      docker compose ps
      echo "Done. Check: curl -sS https://api.voimakiikari.net/health"
      return 0
    fi
    sleep 2
  done
  echo "The server did not answer /health within a minute. Look at: docker compose logs --tail 50 server" >&2
  return 1
}

main "$@"
exit
