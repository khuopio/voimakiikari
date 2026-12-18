# Build from the repository root, because the server uses shared/registry:
#   docker build -f server/Dockerfile -t voimakiikari-server .
# Build JDK must match jvmToolchain(21) in server/ and shared/registry; the runtime JRE can be newer.
FROM eclipse-temurin:21-jdk AS build
WORKDIR /src
COPY shared/registry shared/registry
COPY server server
WORKDIR /src/server
RUN ./gradlew --no-daemon -q installDist

FROM eclipse-temurin:25-jre
RUN useradd --system --uid 10001 --home /app voimakiikari && mkdir -p /data && chown voimakiikari /data
COPY --from=build /src/server/build/install/voimakiikari-server /app
USER voimakiikari
ENV PORT=8080 DB_PATH=/data/voimakiikari.db
# Set by deploy.sh: Gradle version + last commit that changed the server. Only changes with the server code,
# so a deploy that changes only the web app does not restart the server.
ARG VOIMAKIIKARI_VERSION=dev
ENV VOIMAKIIKARI_VERSION=$VOIMAKIIKARI_VERSION
# Heap follows the container's memory limit; an out-of-memory error exits so Docker restarts the container.
ENV JAVA_OPTS="-XX:MaxRAMPercentage=70 -XX:+ExitOnOutOfMemoryError"
VOLUME /data
EXPOSE 8080
HEALTHCHECK --interval=60s --timeout=5s CMD ["bash", "-c", "exec 3<>/dev/tcp/127.0.0.1/8080 && printf 'GET /health HTTP/1.0\\r\\n\\r\\n' >&3 && grep -q '200 OK' <&3"]
# FINGRID_API_KEY and ENTSOE_API_KEY come from the environment at run time, never from the image.
ENTRYPOINT ["/app/bin/voimakiikari-server"]
