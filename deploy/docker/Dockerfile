# syntax=docker/dockerfile:1
#
# One Dockerfile for every service, with two final targets:
#
#   jvm     (default, the last stage)  Spring Boot jar on a JRE. Local use:
#           compose, minikube, Jenkins. Builds in about a minute with ~2 GB.
#   native  GraalVM native image on distroless. Only for fly.io, where it
#           fits a 256 MB machine; needs ~10.5 GB and 10-20 minutes to build.
#
#   docker build -f deploy/docker/Dockerfile --build-arg SERVICE=user -t matoo-user .
#   docker build -f deploy/docker/Dockerfile --build-arg SERVICE=user --target native -t matoo-user .
#
# SERVICE is the Gradle module: user or board. The edge proxy is Envoy and has
# its own image (deploy/envoy). scripts/ci/build-images.sh picks the target
# with IMAGE_MODE.
#
# A native image is a binary for one OS and CPU: build with --platform for
# the target (linux/amd64 for fly.io), test that image, then deploy it as
# built.

ARG GRAALVM_VERSION=25

# GraalVM CE runs native-image. Gradle itself runs on JDK 21 (the wrapper's
# Gradle does not run on Java 25), which is also the Kotlin toolchain; the
# native build tools find native-image through GRAALVM_HOME.
FROM ghcr.io/graalvm/native-image-community:${GRAALVM_VERSION} AS native-builder
ARG SERVICE
RUN microdnf install -y findutils && microdnf clean all
COPY --from=eclipse-temurin:21-jdk /opt/java/openjdk /opt/jdk21
WORKDIR /src
COPY . .
# Two steps so the memory goes to native-image: the first compiles and runs
# Spring AOT, then its Gradle exits; the second finds those tasks up to date,
# so only a small Gradle runs next to native-image.
ENV GRAALVM_HOME=/usr/lib64/graalvm/graalvm-community-java25 JAVA_HOME=/opt/jdk21
RUN --mount=type=cache,target=/root/.gradle \
    ./gradlew --no-daemon -Dorg.gradle.jvmargs=-Xmx2g \
      -Pkotlin.compiler.execution.strategy=in-process \
      ":${SERVICE}:jar" ":${SERVICE}:aotClasses" ":${SERVICE}:generateResourcesConfigFile"
# native-image takes 75% of memory for its heap by default; leave room for
# its own native memory and Gradle.
ARG NATIVE_IMAGE_XMX=8g
# Extra native-image flags, e.g. -Os for a smaller binary.
ARG NATIVE_IMAGE_EXTRA=
RUN --mount=type=cache,target=/root/.gradle \
    NATIVE_IMAGE_OPTIONS="-J-Xmx${NATIVE_IMAGE_XMX} ${NATIVE_IMAGE_EXTRA}" \
    ./gradlew --no-daemon -Pkotlin.compiler.execution.strategy=in-process \
      ":${SERVICE}:nativeCompile" -x test \
 && cp "${SERVICE}/build/native/nativeCompile/${SERVICE}" /server

# distroless/cc: glibc, libgcc and CA certificates, no shell, non-root user.
FROM gcr.io/distroless/cc-debian13:nonroot AS native
COPY --from=native-builder /server /usr/local/bin/server
# Numeric UID so Kubernetes runAsNonRoot can verify it (65532 = nonroot).
USER 65532:65532
# APP_PROFILE has no default on purpose: the platform must set it.
# A 64 MB heap: in a 256 MB fly machine the rest of the memory keeps the
# binary's code pages resident, which is what makes startup slow there.
ENTRYPOINT ["/usr/local/bin/server", "-Xmx64m"]

FROM eclipse-temurin:21-jdk AS jvm-builder
ARG SERVICE
WORKDIR /src
COPY . .
RUN --mount=type=cache,target=/root/.gradle \
    ./gradlew --no-daemon -Dorg.gradle.jvmargs=-Xmx1g \
      -Pkotlin.compiler.execution.strategy=in-process ":${SERVICE}:bootJar" -x test \
 && find "${SERVICE}/build/libs" -name '*.jar' ! -name '*-plain.jar' -exec cp {} /app.jar \;

# distroless/java21: a JRE, CA certificates, no shell, non-root user.
FROM gcr.io/distroless/java21-debian12:nonroot AS jvm
COPY --from=jvm-builder /app.jar /app/app.jar
USER 65532:65532
# The heap takes 70% of the container limit; the rest is metaspace, code
# cache, threads and direct buffers. SerialGC: one or two CPUs per pod.
# Flags in the entrypoint, not JAVA_TOOL_OPTIONS: fly multi-container
# Machines cut an image ENV value at its first "=".
ENTRYPOINT ["/usr/bin/java", "-XX:MaxRAMPercentage=70", "-XX:+UseSerialGC", \
  "-XX:+ExitOnOutOfMemoryError", "-jar", "/app/app.jar"]
