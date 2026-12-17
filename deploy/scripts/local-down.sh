#!/usr/bin/env bash
# Removes the app from the local kind cluster. With --cluster, deletes the whole cluster too.
# The docker compose MySQL and its data are not touched.
set -euo pipefail

CLUSTER=bookyourslot
CONTEXT=kind-$CLUSTER
NAMESPACE=bookyourslot-local

if ! kind get clusters | grep -qx "$CLUSTER"; then
  echo "No kind cluster named $CLUSTER."
  exit 0
fi

if [ "${1:-}" = "--cluster" ]; then
  kind delete cluster --name "$CLUSTER"
else
  helm uninstall bookyourslot --kube-context "$CONTEXT" -n "$NAMESPACE" --ignore-not-found
  kubectl --context "$CONTEXT" delete namespace "$NAMESPACE" --ignore-not-found
fi
