#!/usr/bin/env bash
# Updates the server on the host with as short a break as possible:
#   ~/voimakiikari/server/deploy.sh
# 1. Pulls the latest code.
# 2. Builds the new images while the old containers keep serving (this is the slow part).
# 3. Restarts only the containers whose image or settings changed. A server restart takes
#    a few seconds, and Caddy holds API requests meanwhile, so apps rarely notice.
# 4. If the Caddyfile changed, restarts Caddy so it reads the new file (about a second).
#    If .env changed since the last deploy, restarts the server and Caddy so they read it.
#
# Everything is inside main, so bash has read the whole file before git pull can change it.
# If the pull brings a new deploy.sh, the script starts again as the new version (without
# pulling twice), so a change to the deploy steps takes effect on the same run.
set -euo pipefail

# "0.1.0+a1b2c3d (2026-12-18)": a version and the last commit touching the given paths.
version_of() {
  local version=$1
  shift
  echo "${version:-0}+$(git -C .. log -1 --format='%h (%cs)' -- "$@")"
}

main() {
  cd "$(dirname "$(readlink -f "$0")")"

  local before after
  if [[ "${1:-}" == "--pulled" ]]; then
    # Started again by the old version after its pull; it passed the old Caddyfile hash.
    before=$2
  else
    local script_before
    script_before=$(sha256sum deploy.sh)
    before=$(sha256sum Caddyfile)
    git -C .. pull --ff-only
    if [[ "$(sha256sum deploy.sh)" != "$script_before" ]]; then
      echo "deploy.sh changed: running the new version..."
      exec ./deploy.sh --pulled "$before"
    fi
  fi
  after=$(sha256sum Caddyfile)

  # Compose does not always notice an edited .env (the server reads it as env_file), so
  # remember its hash from the last deploy and restart both containers when it differs.
  local env_now env_last=""
  env_now=$(sha256sum .env | cut -d' ' -f1)
  [[ -f .env.deployed ]] && env_last=$(cat .env.deployed)

  # The server adds a missing leading slash to STATS_PATH, but Caddy matches it as written.
  if grep -Eq '^STATS_PATH=[^/"]' .env; then
    echo "Warning: STATS_PATH in .env should start with /, for example STATS_PATH=/my-secret-path" >&2
  fi

  # Versions shown on the site: each part's own version plus the last commit that changed
  # it, so an image (and its container) only changes when its own code does.
  export SERVER_VERSION WEB_VERSION
  SERVER_VERSION=$(version_of "$(sed -n 's/^version = "\(.*\)"/\1/p' build.gradle.kts)" \
    server/src server/Dockerfile server/gradle server/gradle.properties 'server/*.kts' shared)
  WEB_VERSION=$(version_of "$(sed -n 's/^  "version": "\(.*\)",/\1/p' ../web/package.json)" web android/app/src/main/assets/map_base.txt)
  echo "Server $SERVER_VERSION, web $WEB_VERSION"

  echo "Building images (the site and API keep running)..."
  # --pull fetches the newest base images (Caddy, Java runtime) each time, so their security
  # fixes reach the server. Without it Docker keeps reusing the copy it pulled first.
  docker compose build --pull

  echo "Restarting changed containers..."
  docker compose up -d --remove-orphans

  # Compose does not notice an edited Caddyfile, and git replaces the file, which the
  # running container's mount does not follow.
  if [[ "$before" != "$after" ]]; then
    echo "Caddyfile changed: restarting Caddy..."
    docker compose up -d --force-recreate --no-deps caddy
  fi
  if [[ "$env_now" != "$env_last" ]]; then
    echo ".env changed since the last deploy (or no record yet): restarting the server and Caddy so they read it..."
    docker compose up -d --force-recreate server caddy
  fi
  echo "$env_now" > .env.deployed

  docker image prune -f >/dev/null
  # Asks Caddy on this host for /health over HTTPS (curl gives up after 5 s), so the whole
  # path is checked. While the server is still starting Caddy answers 503, and curl -f
  # retries. No docker exec here: under `timeout` it could stop on the terminal and hang.
  local domain
  domain=$(sed -n 's/^DOMAIN=//p' .env | tr -d '"' | tail -n 1)
  domain=${domain:-api.voimakiikari.net}
  # Behind Cloudflare Tunnel Caddy serves plain HTTP on port 80 (SITE_SCHEME=http:// in .env).
  local scheme=https port=443
  if grep -Eq '^SITE_SCHEME="?http://' .env; then scheme=http port=80; fi
  echo -n "Waiting for the server"
  for _ in $(seq 1 30); do
    if curl -fsS -m 5 --resolve "$domain:$port:127.0.0.1" "$scheme://$domain/health" -o /dev/null </dev/null 2>/dev/null; then
      echo
      docker compose ps </dev/null
      echo "Done. Check: curl -sS https://$domain/health"
      return 0
    fi
    echo -n "."
    sleep 2
  done
  echo
  docker compose ps </dev/null
  docker compose logs --tail 30 server caddy </dev/null
  echo "The server did not answer /health within about a minute; see the logs above." >&2
  return 1
}

main "$@"
exit
