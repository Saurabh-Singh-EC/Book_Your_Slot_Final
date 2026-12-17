#!/usr/bin/env bash
# Runs ./mvnw with the given arguments in a fresh Linux Java 21 container (like the servers the app runs on), using
# the current directory. Testcontainers inside it starts MySQL through the host's Docker.
set -euo pipefail

exec docker run --rm \
  -v "$PWD:/work" -w /work \
  -v bookyourslot-maven-cache:/root/.m2 \
  -v /var/run/docker.sock:/var/run/docker.sock \
  -e TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal \
  eclipse-temurin:21-jdk-noble \
  ./mvnw --batch-mode --no-transfer-progress "$@"
