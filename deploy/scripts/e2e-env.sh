#!/usr/bin/env bash
# Throwaway environment for one end-to-end test run, separate from the local cluster:
#   e2e-env.sh up <name> <image>   creates kind cluster <name> with its own MySQL, Mailpit and the app (<image>,
#                                  built on this machine), checks the tests' admin and prints the app's URL
#   e2e-env.sh logs <name>         prints the pods, why a container restarted, and the logs of the app, MySQL and
#                                  Mailpit (for a failed run)
#   e2e-env.sh down <name>         deletes the cluster and everything in it
# <name> must start with bys-e2e-, so this script can never touch the local cluster. The app is reached at
# http://<name>-control-plane:30081 and Mailpit's API at http://<name>-control-plane:30825 from containers on the
# "kind" Docker network (maven-in-container.sh with MAVEN_NETWORK=kind). Secrets are random and live only in the
# cluster; kubectl and helm use a kubeconfig of their own, so the user's kubeconfig and current context are never
# changed.
set -euo pipefail

cd "$(dirname "$0")/../.."
CHART=deploy/helm/bookyourslot
NAMESPACE=bookyourslot-e2e
ADMIN_EMAIL=e2e-admin@bookyourslot.local
ADMIN_PASSWORD=E2e-admin-password1

fail() { echo "$1" >&2; exit 1; }
usage() { fail "Usage: $0 up <name> <image> | logs <name> | down <name>   (<name> starts with bys-e2e-)"; }

ACTION=${1:-}
NAME=${2:-}
[[ "$NAME" =~ ^bys-e2e-[a-z0-9]([-a-z0-9]*[a-z0-9])?$ ]] || usage
TEMP_DIR=${TMPDIR:-/tmp}
export KUBECONFIG="${TEMP_DIR%/}/$NAME.kubeconfig"
NODE=$NAME-control-plane

for tool in docker kind kubectl helm openssl; do
  command -v "$tool" >/dev/null || fail "Missing $tool: install it first."
done

# Calls the app from inside the cluster's node: this machine has no port to it.
app() { docker exec "$NODE" curl -s "$@"; }

wait_ready() {
  local i=0
  until app -f -o /dev/null http://localhost:30081/actuator/health/readiness; do
    i=$((i + 1)); [ "$i" -lt 90 ] || fail "The app in $NAME did not become ready."; sleep 2
  done
}

up() {
  local image=$1
  docker image inspect "$image" >/dev/null 2>&1 || fail "No image $image on this machine: build it first."
  kind get clusters | grep -qx "$NAME" && fail "Cluster $NAME already exists: run '$0 down $NAME' first."

  kind create cluster --name "$NAME" --config deploy/kind/e2e-cluster.yaml --wait 2m
  docker update --restart=no "$NODE" >/dev/null
  kind load docker-image "$image" --name "$NAME"

  kubectl create namespace "$NAMESPACE"
  kubectl config set-context --current --namespace "$NAMESPACE" >/dev/null
  kubectl create secret generic mysql --from-literal=MYSQL_ROOT_PASSWORD="$(openssl rand -hex 24)"
  # The mail login is required by the app but unused: Mailpit accepts mail without one.
  kubectl create secret generic bookyourslot \
    --from-literal=DB_PASSWORD="$(openssl rand -hex 24)" \
    --from-literal=JWT_SECRET="$(openssl rand -base64 96 | tr -d '\n')" \
    --from-literal=MAIL_USERNAME=e2e --from-literal=MAIL_PASSWORD=e2e \
    --from-literal=MAIL_FROM="BookYourSlot E2E <no-reply@bookyourslot.test>" \
    --from-literal=ADMIN_PASSWORD="$ADMIN_PASSWORD"

  kubectl apply -f deploy/e2e/
  kubectl rollout status deployment/mysql --timeout=5m
  kubectl rollout status deployment/mailpit --timeout=2m

  helm install bookyourslot "$CHART" -f "$CHART/values-e2e.yaml" \
    --set image.repository="${image%:*}" --set image.tag="${image##*:}" --wait --timeout 4m
  wait_ready

  # The app creates the tests' admin at startup (ADMIN_EMAIL in values-e2e.yaml, ADMIN_PASSWORD in the Secret).
  app -X POST http://localhost:30081/api/v1/auth/login -H 'Content-Type: application/json' \
    -d "{\"email\":\"$ADMIN_EMAIL\",\"password\":\"$ADMIN_PASSWORD\"}" | grep -q '"roleName":"ADMIN"' ||
    fail "The tests' admin $ADMIN_EMAIL cannot log in as admin."

  echo "E2E environment $NAME ready: app http://$NODE:30081, Mailpit http://$NODE:30825 (on the kind Docker network)."
}

logs() {
  kind get clusters | grep -qx "$NAME" || fail "No cluster $NAME."
  kubectl -n "$NAMESPACE" get pods -o wide || true
  # A restarted container's reason (e.g. OOMKilled, a failed liveness probe) is only in its Last State and events.
  echo "===== pod details ====="
  kubectl -n "$NAMESPACE" describe pods || true
  for deployment in bookyourslot mysql mailpit; do
    echo "===== $deployment ====="
    kubectl -n "$NAMESPACE" logs "deployment/$deployment" --all-containers --tail=-1 || true
    local previous
    if previous=$(kubectl -n "$NAMESPACE" logs "deployment/$deployment" --all-containers --previous --tail=-1 \
        2>/dev/null); then
      echo "===== $deployment, the container before the restart ====="
      printf '%s\n' "$previous"
    fi
  done
}

down() {
  # Also cleans up after an 'up' that failed half-way.
  if kind get clusters | grep -qx "$NAME"; then
    kind delete cluster --name "$NAME"
  fi
  rm -f "$KUBECONFIG"
}

case "$ACTION" in
  up) [ $# -eq 3 ] || usage; up "$3" ;;
  logs) [ $# -eq 2 ] || usage; logs ;;
  down) [ $# -eq 2 ] || usage; down ;;
  *) usage ;;
esac
