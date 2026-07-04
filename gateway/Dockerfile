# Runtime image: JRE 21 on Ubuntu/jammy (glibc) — avoids musl surprises for
# Netty/Lettuce/AWS-SDK native deps. See _workspace plan decision 2.
FROM eclipse-temurin:21-jre-jammy

# curl is required by the compose healthcheck, which runs inside the container.
# Install and clean apt lists in the same layer to keep the image small.
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/*

# Non-root runtime user (uid/gid 1000).
RUN groupadd --gid 1000 appuser \
    && useradd --uid 1000 --gid 1000 --create-home --shell /usr/sbin/nologin appuser

WORKDIR /app

# Pre-built bootJar copied from the module build context (build/libs/).
# Build it first with: ./gradlew :gateway:bootJar
# Each module emits exactly one *.jar (tasks.jar disabled), so the glob is unambiguous.
COPY build/libs/*.jar app.jar
RUN chown -R appuser:appuser /app

USER appuser

# Public data port.
EXPOSE 8080
# Actuator/management port (served separately from the data port).
EXPOSE 8090

# HEALTHCHECK is intentionally omitted here; it is centralised in docker-compose.yml.
ENTRYPOINT ["java","-jar","app.jar"]
