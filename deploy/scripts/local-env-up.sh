#!/usr/bin/env bash
# Creates the local environment the app pipeline deploys into: a kind cluster, a local image registry
# (localhost:5001) the cluster can pull from, the namespace and the bookyourslot Secret.
# It does not build or deploy the app. Safe to run again: it only creates or starts what is missing or stopped.
# Nothing restarts by itself: after a Docker or Mac restart, run this again.
#
# Secret values: DB_PASSWORD, JWT_SECRET, MAIL_USERNAME, MAIL_PASSWORD, MAIL_FROM and ADMIN_PASSWORD from the
# environment (Jenkins credentials); when any is not set, from .env (DB_PASSWORD = MYSQL_PASSWORD), for running it by
# hand.
set -euo pipefail

cd "$(dirname "$0")/../.."
CLUSTER=bookyourslot
CONTEXT=kind-$CLUSTER
NAMESPACE=bookyourslot-local
REGISTRY=kind-registry
REGISTRY_PORT=5001
REGISTRY_IMAGE=registry:3.1.4

fail() { echo "$1" >&2; exit 1; }

for tool in docker kind kubectl; do
  command -v "$tool" >/dev/null || fail "Missing $tool: install it first."
done

SECRETS="DB_PASSWORD JWT_SECRET MAIL_USERNAME MAIL_PASSWORD MAIL_FROM ADMIN_PASSWORD"
missing() { for name in $SECRETS; do [ -n "${!name:-}" ] || return 0; done; return 1; }
if missing; then
  [ -f .env ] || fail "Set $SECRETS, or create .env from .env.example."
  set -a; source .env; set +a
  DB_PASSWORD=${DB_PASSWORD:-${MYSQL_PASSWORD:-}}
fi
for name in $SECRETS; do [ -n "${!name:-}" ] || fail "$name must not be empty."; done

# 1. The registry: pushed to at localhost:5001 from this machine.
if [ "$(docker inspect -f '{{.State.Running}}' "$REGISTRY" 2>/dev/null || true)" != true ]; then
  if docker inspect "$REGISTRY" >/dev/null 2>&1; then
    docker start "$REGISTRY" >/dev/null
  else
    docker run -d -p "127.0.0.1:$REGISTRY_PORT:5000" --network bridge --name "$REGISTRY" \
      "$REGISTRY_IMAGE" >/dev/null
  fi
fi

# 2. The cluster.
if ! kind get clusters | grep -qx "$CLUSTER"; then
  # kind makes the new cluster kubectl's default; keep the user's own default instead.
  previous=$(kubectl config current-context 2>/dev/null || true)
  kind create cluster --config deploy/kind/cluster.yaml
  if [ -n "$previous" ]; then kubectl config use-context "$previous" >/dev/null; fi
fi
# kind lets its node restart by itself; turn that off, and start a node that is stopped (e.g. after a restart).
for node in $(kind get nodes --name "$CLUSTER"); do
  docker update --restart=no "$node" >/dev/null
  [ "$(docker inspect -f '{{.State.Running}}' "$node")" = true ] || docker start "$node" >/dev/null
done
i=0
until kubectl --context "$CONTEXT" get --raw /readyz >/dev/null 2>&1; do
  i=$((i + 1)); [ "$i" -lt 60 ] || fail "The cluster did not become ready."; sleep 2
done
# The app's fixed port (deploy/kind/cluster.yaml) can only be added when the cluster is created.
docker port "$CLUSTER-control-plane" 30081/tcp >/dev/null 2>&1 ||
  fail "This cluster has no fixed app port (localhost:9081). Recreate it: run this pipeline with ACTION=down, then ACTION=up."

# 3. Inside the node, localhost:5001 is the node itself: pull those images from the registry container instead.
#    (kind's documented local-registry setup: https://kind.sigs.k8s.io/docs/user/local-registry/)
for node in $(kind get nodes --name "$CLUSTER"); do
  docker exec "$node" mkdir -p "/etc/containerd/certs.d/localhost:$REGISTRY_PORT"
  printf '[host."http://%s:5000"]\n' "$REGISTRY" |
    docker exec -i "$node" cp /dev/stdin "/etc/containerd/certs.d/localhost:$REGISTRY_PORT/hosts.toml"
done
if [ "$(docker inspect -f '{{json .NetworkSettings.Networks.kind}}' "$REGISTRY")" = null ]; then
  docker network connect kind "$REGISTRY"
fi
kubectl --context "$CONTEXT" apply -f - >/dev/null <<EOF
apiVersion: v1
kind: ConfigMap
metadata:
  name: local-registry-hosting
  namespace: kube-public
data:
  localRegistryHosting.v1: |
    host: "localhost:$REGISTRY_PORT"
    help: "https://kind.sigs.k8s.io/docs/user/local-registry/"
EOF

# 4. The namespace and the Secret the chart expects.
kubectl --context "$CONTEXT" create namespace "$NAMESPACE" --dry-run=client -o yaml |
  kubectl --context "$CONTEXT" apply -f - >/dev/null
kubectl --context "$CONTEXT" -n "$NAMESPACE" create secret generic bookyourslot \
  --from-literal=DB_PASSWORD="$DB_PASSWORD" --from-literal=JWT_SECRET="$JWT_SECRET" \
  --from-literal=MAIL_USERNAME="$MAIL_USERNAME" --from-literal=MAIL_PASSWORD="$MAIL_PASSWORD" \
  --from-literal=MAIL_FROM="$MAIL_FROM" --from-literal=ADMIN_PASSWORD="$ADMIN_PASSWORD" \
  --dry-run=client -o yaml | kubectl --context "$CONTEXT" apply -f - >/dev/null

echo "Local environment ready: cluster $CLUSTER, registry localhost:$REGISTRY_PORT, namespace $NAMESPACE."
