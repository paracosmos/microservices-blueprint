# syntax=docker/dockerfile:1
#
# One Dockerfile for every service: a GraalVM native image on distroless.
#
#   docker build -f deploy/docker/Dockerfile --build-arg SERVICE=user -t matoo-user .
#
# SERVICE is the Gradle module: user or board. The edge proxy is Envoy and has
# its own image (deploy/envoy).
#
# Native compilation needs about 6 GB of memory and takes several minutes.
# The image is built for the builder's platform: fly's remote builder and
# most CI agents are linux/amd64. Building amd64 on Apple Silicon works
# (`--platform linux/amd64`) but runs under emulation and is much slower.
# `./gradlew :<service>:bootBuildImage` (Paketo) is the local alternative.

ARG GRAALVM_VERSION=25

# GraalVM CE runs native-image; Gradle provisions JDK 21 for the Kotlin
# compile and the AOT processing through the foojay toolchain resolver.
FROM ghcr.io/graalvm/native-image-community:${GRAALVM_VERSION} AS builder
ARG SERVICE
RUN microdnf install -y findutils && microdnf clean all
WORKDIR /src
COPY . .
RUN --mount=type=cache,target=/root/.gradle \
    ./gradlew --no-daemon ":${SERVICE}:nativeCompile" -x test \
 && cp "${SERVICE}/build/native/nativeCompile/${SERVICE}" /server

# distroless/cc: glibc, libgcc and CA certificates, no shell, non-root user.
FROM gcr.io/distroless/cc-debian13:nonroot
COPY --from=builder /server /usr/local/bin/server
# Numeric UID so Kubernetes runAsNonRoot can verify it (65532 = nonroot).
USER 65532:65532
# SPRING_PROFILES_ACTIVE has no default on purpose: the platform must set it.
ENTRYPOINT ["/usr/local/bin/server"]
