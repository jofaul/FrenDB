# syntax=docker/dockerfile:1
#
# The FrenDB sync server. The build context is the repository root, because the server shares
# the :syncProtocol module with the app:
#
#   docker build -f server/Dockerfile -t frendb-server .
#
# server/docker-compose.yml does this for you.

FROM eclipse-temurin:21-jdk AS build
WORKDIR /src
COPY . .
# -Pfrendb.serverOnly builds just the server and the wire format: no Android SDK, Node.js or
# Kotlin/Native. gradle/gradle-daemon-jvm.properties is left out by .dockerignore, so Gradle runs
# on this image's JDK instead of downloading another one.
RUN --mount=type=cache,target=/root/.gradle \
    sh ./gradlew --no-daemon -Dorg.gradle.jvmargs=-Xmx1g -Pfrendb.serverOnly=true :server:installDist

FROM eclipse-temurin:21-jre
RUN useradd --system --no-create-home --uid 10001 frendb
COPY --from=build /src/server/build/install/frendb-server /opt/frendb-server
ENV PATH="/opt/frendb-server/bin:${PATH}"
USER frendb
EXPOSE 8080
ENTRYPOINT ["frendb-server"]
CMD ["serve"]
