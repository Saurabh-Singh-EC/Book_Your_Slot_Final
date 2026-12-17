#!/usr/bin/env bash
# Builds the app and deploys it to a local kind cluster with the Helm chart (values-local.yaml).
# Needs: Docker, kind, helm, kubectl, Java 21, a filled-in .env, and the docker compose MySQL running
# (docker compose up -d mysql). Run from anywhere: ./deploy/scripts/local-up.sh
set -euo pipefail

cd "$(dirname "$0")/../.."
CLUSTER=bookyourslot
CONTEXT=kind-$CLUSTER
NAMESPACE=bookyourslot-local
CHART=deploy/helm/bookyourslot

for tool in docker kind helm kubectl; do
  command -v "$tool" >/dev/null || { echo "Missing $tool: install it first." >&2; exit 1; }
done
[ -f .env ] || { echo "Missing .env: copy .env.example and fill it in." >&2; exit 1; }
set -a; source .env; set +a
nc -z localhost 3306 2>/dev/null || { echo "MySQL is not reachable on localhost:3306: run 'docker compose up -d mysql'." >&2; exit 1; }

if ! kind get clusters | grep -qx "$CLUSTER"; then
  # kind makes the new cluster kubectl's default; keep the user's own default instead.
  previous=$(kubectl config current-context 2>/dev/null || true)
  kind create cluster --config deploy/kind/cluster.yaml
  if [ -n "$previous" ]; then kubectl config use-context "$previous" >/dev/null; fi
fi

# Image tag = the commit, marked -dirty when there are uncommitted changes.
TAG=$(git rev-parse --short HEAD)$(git diff --quiet HEAD -- src pom.xml Dockerfile || echo -dirty)
./mvnw -q package -DskipTests
docker build -q -t "bookyourslot:$TAG" . >/dev/null
kind load docker-image "bookyourslot:$TAG" --name "$CLUSTER"

kubectl --context "$CONTEXT" create namespace "$NAMESPACE" --dry-run=client -o yaml | kubectl --context "$CONTEXT" apply -f - >/dev/null
kubectl --context "$CONTEXT" -n "$NAMESPACE" create secret generic bookyourslot \
  --from-literal=DB_PASSWORD="$MYSQL_PASSWORD" --from-literal=JWT_SECRET="$JWT_SECRET" \
  --dry-run=client -o yaml | kubectl --context "$CONTEXT" apply -f - >/dev/null

helm upgrade --install bookyourslot "$CHART" --kube-context "$CONTEXT" -n "$NAMESPACE" \
  -f "$CHART/values-local.yaml" --set image.tag="$TAG" --wait --timeout 3m

echo
echo "Deployed bookyourslot:$TAG to $NAMESPACE. Open it with:"
echo "  kubectl --context $CONTEXT -n $NAMESPACE port-forward svc/bookyourslot 9081:80"
echo "  curl http://localhost:9081/api/v1/movies"
