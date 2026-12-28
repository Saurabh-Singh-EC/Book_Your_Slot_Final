#!/usr/bin/env bash
# Runs ./mvnw with the given arguments in a fresh Linux Java 21 container (like the servers the app runs on), using
# the current directory. Testcontainers inside it starts MySQL through the host's Docker.
# Optional: MAVEN_NETWORK joins a Docker network (kind: to reach a throwaway e2e cluster, deploy/scripts/e2e-env.sh);
# MAVEN_MEMORY caps the container's memory (e.g. 1g), so Java does not size itself to all of Docker's memory.
set -euo pipefail

extra=()
if [ -n "${MAVEN_NETWORK:-}" ]; then extra+=(--network "$MAVEN_NETWORK"); fi
if [ -n "${MAVEN_MEMORY:-}" ]; then extra+=(--memory "$MAVEN_MEMORY"); fi

exec docker run --rm \
  -v "$PWD:/work" -w /work \
  -v bookyourslot-maven-cache:/root/.m2 \
  -v /var/run/docker.sock:/var/run/docker.sock \
  -e TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal \
  ${extra[@]+"${extra[@]}"} \
  eclipse-temurin:21-jdk-noble \
  ./mvnw --batch-mode --no-transfer-progress "$@"
