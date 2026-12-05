# rdf2docs' container image: Java 25 and the jar, run as `rdf2docs`, and Chromium's headless shell for la-gram's
# renderer, which draws the views (`--renderer la-gram`, the default).
#
# Built by the release workflow (.github/workflows/release.yml) from the jar it builds and attaches to the
# release, so the image runs exactly that jar. By hand:
#
#   ./gradlew clean shadowJar
#   docker build --tag rdf2docs .
#   docker run --rm -v "$PWD:/work" -w /work rdf2docs rdf2docs generate -i model.ttl -o site --base https://example.org/
#
# Debian, for its Chromium, packaged for amd64 and arm64 alike; Ubuntu's, the Java image's system, is a snap, which a
# container cannot run. The Java runtime is the Java image's, copied with its entrypoint, which installs extra CA
# certificates and then runs the command: no entrypoint of rdf2docs' own, as a CI job runs its script in the image's
# shell, which one would replace. Run the tool by name.
ARG JAVA_IMAGE=eclipse-temurin:25-jre
ARG BASE_IMAGE=debian:trixie-slim
FROM ${JAVA_IMAGE} AS java

FROM ${BASE_IMAGE}

ARG VERSION=0.0.0
LABEL org.opencontainers.image.title="rdf2docs" \
      org.opencontainers.image.description="Documentation sites and AI context from Linked.Archi architecture models in RDF" \
      org.opencontainers.image.source="https://github.com/linked-archi/rdf2docs" \
      org.opencontainers.image.documentation="https://github.com/linked-archi/rdf2docs#readme" \
      org.opencontainers.image.licenses="Apache-2.0" \
      org.opencontainers.image.version="${VERSION}"

# Chromium's headless shell for la-gram's renderer: the browser without its windows, which draws alike; fonts that
# measure text as the notation's fonts do (Liberation Sans has Arial's metrics, so a name wraps where it does in
# la-gram); CA certificates, with OpenSSL, for the entrypoint.
RUN apt-get update \
 && apt-get install --yes --no-install-recommends chromium-headless-shell fonts-liberation fonts-dejavu-core ca-certificates \
 && rm -rf /var/lib/apt/lists/*

ENV JAVA_HOME=/opt/java/openjdk \
    PATH=/opt/java/openjdk/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin \
    LANG=C.UTF-8 \
    CHROME_PATH=/usr/bin/chromium-headless-shell
COPY --from=java /opt/java/openjdk /opt/java/openjdk
COPY --from=java /__cacert_entrypoint.sh /__cacert_entrypoint.sh

COPY build/libs/rdf2docs-*-all.jar /opt/rdf2docs/rdf2docs.jar
COPY LICENSE NOTICE /opt/rdf2docs/
COPY --chmod=755 docker/rdf2docs /usr/local/bin/rdf2docs

WORKDIR /work
ENTRYPOINT ["/__cacert_entrypoint.sh"]
CMD ["rdf2docs", "--help"]
