# syntax=docker/dockerfile:1
#
# One Dockerfile for every service: a GraalVM native image on distroless.
#
#   docker build -f deploy/docker/Dockerfile --build-arg SERVICE=user -t matoo-user .
#
# SERVICE is the Gradle module: user or board. The edge proxy is Envoy and has
# its own image (deploy/envoy).
#
# Native compilation needs more than 8 GB of memory for the builder (12 GB
# recommended) and takes several minutes.
# A native image is a binary for one OS and CPU: build with --platform for
# the target (linux/amd64 for fly.io; emulated and slower on Apple Silicon),
# test that image, then deploy it as built (scripts/ci/build-images.sh).
# `./gradlew :<service>:bootBuildImage` (Paketo) is the local alternative.

ARG GRAALVM_VERSION=25

# GraalVM CE runs native-image. Gradle itself runs on JDK 21 (the wrapper's
# Gradle does not run on Java 25), which is also the Kotlin toolchain; the
# native build tools find native-image through GRAALVM_HOME.
FROM ghcr.io/graalvm/native-image-community:${GRAALVM_VERSION} AS builder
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
FROM gcr.io/distroless/cc-debian13:nonroot
COPY --from=builder /server /usr/local/bin/server
# Numeric UID so Kubernetes runAsNonRoot can verify it (65532 = nonroot).
USER 65532:65532
# SPRING_PROFILES_ACTIVE has no default on purpose: the platform must set it.
ENTRYPOINT ["/usr/local/bin/server"]
