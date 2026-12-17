#!/usr/bin/env bash
# Removes the local environment: the kind cluster (with everything deployed in it) and the local registry
# (with the images pushed to it). The docker compose MySQL and its data are not touched.
set -euo pipefail

CLUSTER=bookyourslot
REGISTRY=kind-registry

if kind get clusters | grep -qx "$CLUSTER"; then
  kind delete cluster --name "$CLUSTER"
fi
if docker inspect "$REGISTRY" >/dev/null 2>&1; then
  docker rm -f "$REGISTRY" >/dev/null
  echo "Removed registry $REGISTRY."
fi
