# Caddy with the web app's static files. Build from the repository root, because the map
# outline comes from android/app/src/main/assets:
#   docker build -f web/Dockerfile -t voimakiikari-caddy .
FROM node:22-slim AS build
WORKDIR /src/web
COPY web/package.json web/package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY android/app/src/main/assets/map_base.txt /src/android/app/src/main/assets/map_base.txt
COPY web ./
# Set by server/deploy.sh: package version + last commit that changed the web app.
ARG VOIMAKIIKARI_VERSION=dev
RUN VOIMAKIIKARI_VERSION="$VOIMAKIIKARI_VERSION" npm run build

FROM caddy:2
COPY --from=build /src/web/dist /srv/web
