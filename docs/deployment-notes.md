# Deployment notes: config per environment, images, Helm and Kubernetes

Notes on how BookYourSlot is configured and deployed to several environments (local, UAT, prod; a cloud dev later):
the concepts, the deployment decisions and the roadmap. The Helm chart, the local kind cluster, the throwaway e2e
cluster and the two Jenkins pipelines exist (`deploy/`, `Jenkinsfile`); UAT and prod are written but not deployed
yet.

Questions and answers about the pipeline and the tools: [cicd-faq.md](cicd-faq.md). Decisions about the app itself:
[design-decisions.md](design-decisions.md).

---

## 1. Build once, configure per environment

The same image must run in dev, UAT and prod. So the image contains:

- **what is the same everywhere**: ports, JSON settings, how the app behaves;
- **placeholders** for what differs: `${DB_URL}`, `${LOG_LEVEL}`, …

The **values** of those placeholders live outside the code, one file per environment, and are injected at
deploy time (the "config" rule of the twelve-factor app).

**Why not `application-uat.yml` and `application-prod.yml`?**

- Real hostnames end up inside the image, so changing one means rebuilding and re-releasing.
- Secrets get committed to git.
- Every new environment needs a code change.
- The settings are split between the code and the deployment, so it is unclear which one wins.

### Two layers

**Layer 1, inside the app (`src/main/resources`)**: *what* can be configured, with safe defaults.

- `application.yml`: one file, the same for every environment, using placeholders.
- `application-local.yml`: laptop-only behaviour (SQL logging, debug logs).
- `application-test.yml` (in `src/test/resources`): automated tests.

Spring profiles are used only for different **behaviour**, never for different environment **values**.

**Layer 2, outside the app (the Helm chart)**: the actual values per environment.

### Where each setting lives

| Setting | Where | Differs per environment? |
|---|---|---|
| DB URL, log level, CORS origins, admin email | Helm `values-<env>.yaml` → ConfigMap | yes |
| DB password, JWT secret, mail login and sender, first admin password | Kubernetes Secret (never in git) | yes |
| Replicas, CPU/memory, hostname, TLS | Helm values only (Deployment, Ingress) | yes |
| Schema handling (`validate` + Flyway) | `application.yml` | no |
| SQL logging, debug logs | `application-local.yml` | laptop only |
| Business rules (10 seats, 12 hours) | code | no |

**A simple test:**

- Spring reads it, it is the same everywhere, and it is harmless if seen: `application.yml`.
- Spring reads it, it differs per environment, and it is harmless if seen: **ConfigMap** (via values file).
- Spring reads it and it would be dangerous if seen: **Secret**.
- Only Kubernetes reads it: **values file** (feeds the Deployment and Ingress).

---

## 2. Project structure

```
src/main/resources/
├── application.yml              one app config, placeholders for what differs per environment
├── application-local.yml        laptop-only extras (SQL logging, debug)
└── db/migration/                Flyway SQL migrations (V1__create_schema.sql, V2__seed_roles.sql, ...)
Dockerfile                       packages the Maven-built jar, non-root user
docker-compose.yaml + .env       the database for the local cluster, and the app without Kubernetes
Jenkinsfile                      the app pipeline (job bookyourslot)
deploy/
├── helm/bookyourslot/           the app chart
│   ├── Chart.yaml
│   ├── values.yaml              shared defaults
│   ├── values-local.yaml        kind on your machine (a future cloud dev gets values-dev.yaml)
│   ├── values-e2e.yaml          the throwaway e2e cluster
│   ├── values-uat.yaml          only what differs in UAT
│   ├── values-prod.yaml         only what differs in prod
│   ├── values.schema.json       checks every values file before deploying
│   └── templates/               deployment, service, configmap, ingress, poddisruptionbudget, _helpers
├── e2e/                         MySQL and Mailpit for the throwaway e2e cluster
├── jenkins/
│   ├── environment.Jenkinsfile  the environment pipeline (job bookyourslot-environment)
│   └── maven-in-container.sh    runs Maven in a Linux Java 21 container
├── kind/
│   ├── cluster.yaml             the local cluster
│   └── e2e-cluster.yaml         a throwaway e2e cluster
└── scripts/
    ├── local-env-up.sh          create the local environment: cluster, registry, namespace, Secret
    ├── local-env-down.sh        remove it
    └── e2e-env.sh               create, inspect or delete a throwaway e2e cluster
```

What each file does in the pipeline: [cicd-faq.md](cicd-faq.md#which-file-does-what).

The database always runs **outside** Kubernetes: the docker compose MySQL locally, a managed database in the cloud.
So there is no MySQL chart. (The throwaway e2e cluster's empty MySQL is a plain manifest, deleted with the cluster.)

Adding an environment means adding one values file, with no code change.

---

## 3. Why separate values files?

The **templates** describe *how* to deploy and are identical for every environment. A **values file holds what
is different about one environment**:

| Setting | local | UAT | prod |
|---|---|---|---|
| Replicas | 1 | 2 | 3 |
| CPU / memory | small | default | larger |
| Hostname | none (`localhost:9081`, NodePort) | uat.… | … |
| Database | compose MySQL on the host | managed UAT DB | managed prod DB |
| App log level | DEBUG | INFO | INFO (root WARN) |
| Secret `bookyourslot` | from Jenkins credentials (or `.env` by hand) | from a vault | from a vault |

Benefits:

1. **Readable:** `values-prod.yaml` tells you exactly what prod is; nothing is hidden in pipeline scripts.
2. **Reviewed and versioned in git:** every change has history and can be rolled back.
3. **Layered:** `values.yaml` holds shared defaults; `values-uat.yaml` holds only the lines that differ.
   Helm merges them and the later file wins:
   `helm upgrade --install bookyourslot ./chart -f values.yaml -f values-uat.yaml`
4. **One new file per new environment.**

Alternatives are worse: many `--set` flags hide config in CI scripts; if/else per environment inside templates
becomes unreadable.

### Values file vs ConfigMap

A values file is the **input to Helm**. A ConfigMap is one of Helm's **outputs**, covering only the
app-settings part of the values. Each environment still gets its **own** ConfigMap, in its own namespace:

```
namespace bookyourslot-local   ConfigMap bookyourslot  → DB_URL=…host.docker.internal…, APP_LOG_LEVEL=DEBUG
namespace bookyourslot-uat     ConfigMap bookyourslot  → DB_URL=…uat database…,         APP_LOG_LEVEL=INFO
namespace bookyourslot-prod    ConfigMap bookyourslot  → DB_URL=…prod database…,        LOG_LEVEL=WARN
```

**Why generate the ConfigMap from the values file instead of hand-writing one per environment:**

| | Values file → ConfigMap (chosen) | Hand-written ConfigMap |
|---|---|---|
| Where an environment's settings live | one file | ConfigMap file + values file |
| Config change restarts pods | yes (checksum annotation on the pods) | no, pods keep old values until restarted by hand |
| Deploy and config go out together | yes, one `helm upgrade` | two steps, one can be forgotten |
| `helm rollback` | reverts app **and** config | reverts only the app |
| Shared defaults | written once in `values.yaml` | copied into every file |

Hand-written ConfigMaps make sense when a separate platform team owns environment settings, or with Kustomize
(base + per-environment overlays) instead of Helm.

---

## 4. Example: local

The pieces, all in the repository:

- `src/main/resources/application.yml`: in the image, the same for every environment. Placeholders such as
  `${DB_URL}` and `${JWT_SECRET}` mark what each environment supplies.
- `deploy/helm/bookyourslot/values.yaml`: shared defaults (replicas, resources, probes, settings such as
  `DB_POOL_SIZE: "10"`, `LOG_LEVEL: INFO`, the Secret name `bookyourslot`).
- `deploy/helm/bookyourslot/values-local.yaml`: only what differs locally:

```yaml
config:
  DB_URL: jdbc:mysql://host.docker.internal:3306/BookYourSlot
  DB_USERNAME: bookyourslot
  APP_LOG_LEVEL: DEBUG
  ADMIN_EMAIL: e2e-admin@bookyourslot.local
resources:
  requests:
    cpu: 100m
    memory: 384Mi
  limits:
    memory: 768Mi
```

### What Helm generates for local (shortened)

```yaml
kind: ConfigMap
metadata: { name: bookyourslot }
data:
  ADMIN_EMAIL: "e2e-admin@bookyourslot.local"
  APP_LOG_LEVEL: "DEBUG"                  # from values-local.yaml
  DB_CONNECTION_TIMEOUT: "5000"           # from values.yaml
  DB_POOL_SIZE: "10"
  DB_SOCKET_TIMEOUT: "15000"
  DB_URL: "jdbc:mysql://host.docker.internal:3306/BookYourSlot"
  DB_USERNAME: "bookyourslot"
  JAVA_TOOL_OPTIONS: "-XX:MaxRAMPercentage=75"
  LOG_LEVEL: "INFO"
---
kind: Deployment
spec:
  replicas: 1
  template:
    spec:
      containers:
        - image: "bookyourslot:<commit>"
          envFrom:
            - configMapRef: { name: bookyourslot }
            - secretRef:    { name: bookyourslot }
```

The Secret `bookyourslot` (`DB_PASSWORD`, `JWT_SECRET`, the `MAIL_` login and sender, `ADMIN_PASSWORD`) is created in
the namespace outside the chart: locally by `local-env-up.sh` (from Jenkins credentials or `.env`), in the cloud from
a vault. Each environment has its own, in its own namespace, so a UAT token never works in prod.

See the real ones on a running cluster:

```bash
kubectl --context kind-bookyourslot -n bookyourslot-local get configmap bookyourslot -o yaml
helm get manifest bookyourslot --kube-context kind-bookyourslot -n bookyourslot-local
```

### How one value travels

```
values.yaml          APP_LOG_LEVEL: INFO
values-local.yaml    APP_LOG_LEVEL: DEBUG      ← later file wins
        │ helm
ConfigMap            APP_LOG_LEVEL=DEBUG
        │ envFrom (resolved by the kubelet when the container starts)
Container env var    APP_LOG_LEVEL=DEBUG
        │ Spring
application.yml      com.tdd.bookyourslot: ${APP_LOG_LEVEL:INFO}  →  DEBUG
```

---

## 5. Environment variables: the chain in one picture

```
values-<env>.yaml ──Helm──► ConfigMap "bookyourslot"  (DB_URL=…, LOG_LEVEL=…)
                  ──Helm──► Deployment:
                              envFrom:
                                - configMapRef: bookyourslot   ← a reference, not the values
                                - secretRef:    bookyourslot   ← a reference
(created separately) ─────► Secret "bookyourslot" (JWT_SECRET, DB_PASSWORD, MAIL_…, ADMIN_PASSWORD)

Pod starts ──► kubelet reads ConfigMap + Secret ──► real env variables in the container
           ──► Spring reads env ──► fills ${DB_URL}, ${JWT_SECRET} … in application.yml
```

- `application.yml` declares the slots (`${DB_URL}`).
- Container environment variables fill those slots.
- The Deployment says *where* the env variables come from; it does not contain the values.
- The ConfigMap (generated by Helm) and the Secret (created separately) hold the values.
- Values are read **once, at container start**. The chart puts a checksum of the settings on the pods, so a
  settings change rolls out new pods automatically.
- Spring also maps env names directly (`SPRING_DATASOURCE_URL` → `spring.datasource.url`), but explicit
  placeholders document every expected setting in one place with short names.

---

## 6. How everything comes together

```
 Java code ──(1) Maven──► app.jar ──(2) docker build──► image ──(3) store──► image store / registry
                                                                                  │
 values-<env>.yaml ┐                                                              │ (6) node pulls image
                  ├─(4) Helm renders──► Kubernetes YAML ──(5) sent to cluster──► Kubernetes
 chart templates ─┘                                                               │
                                                                     (7) runs container in a pod
                                                                     (8) health checks, then traffic
```

### 1. Build the app (Maven)

`./mvnw package` compiles, runs tests, and packs classes plus all libraries into one jar. It runs anywhere
Java 21 is installed, but the server needs the right Java and OS setup. Containers solve that.

### 2. Containerize (Dockerfile → image)

An **image** is a sealed, read-only package with everything needed to run: minimal Linux, Java 21, the jar.

```dockerfile
FROM eclipse-temurin:21-jre-noble       # Linux + Java 21
COPY target/*.jar app.jar               # our jar
USER 10001:10001                        # not root
ENTRYPOINT ["java","-jar","/app/app.jar"]   # what runs on start
```

- **Layers:** Linux → Java → jar. Cached and shared; a code change only rebuilds the small jar layer.
- **Tag:** `name:tag`, e.g. `bookyourslot:02e3837`. CI tags with the git commit.
- **Image vs container:** the image is the program file; a container is a running instance. One image can run
  as many containers (replicas).
- The image contains **no configuration and no secrets**; they arrive at container start.

### 3. Store the image

| Where | How | When |
|---|---|---|
| Local Docker image store | `docker build` puts it there; `docker images` lists it | always |
| Local registry | `docker push localhost:5001/bookyourslot:<commit>` | the local cluster pulls it from there |
| Registry (ghcr.io) | `docker push ghcr.io/<owner>/bookyourslot:<commit>` | with CI |

A registry is "GitHub for images": versioned, shared storage that any cluster can pull from.

### 4. Describe the deployment (Helm)

Kubernetes takes **YAML describing the desired state**: Deployment (image, copies, resources, health checks),
ConfigMap (settings), Service (stable internal address), Secret references.

Helm is a **template engine plus installer** for that YAML:

```yaml
# template (written once)                 # values-local.yaml        # produced for local
replicas: {{ .Values.replicaCount }}  +   replicaCount: 1       ──►   replicas: 1
```

- **Chart:** folder of templates + default values.
- **Release:** one installation, e.g. `bookyourslot` in namespace `bookyourslot-local`. Helm records every
  release version; `helm rollback bookyourslot 3` restores a previous state.
- `helm template …` shows the generated YAML without installing anything.

### 5. Send it to the cluster

`helm upgrade --install bookyourslot deploy/helm/bookyourslot -n bookyourslot-local -f deploy/helm/bookyourslot/values-local.yaml --set image.tag=<commit>`

1. Renders templates with the dev values into plain YAML.
2. Sends it to the cluster's **API server** (address in `~/.kube/config`; kind sets it up).
3. Kubernetes stores the desired state. Helm's job ends here.

### 6–7. Kubernetes makes it real

Kubernetes constantly compares **desired** with **actual** state and fixes the difference:

```
Deployment says 1 pod   →  none exists      →  create a pod
Scheduler               →  picks a node
kubelet (node agent)    →  pulls the image from the registry (locally: localhost:5001)
                        →  starts the container with env from ConfigMap + Secret
Spring Boot starts      →  reads env → connects to MySQL → Flyway migrates the schema
```

**Self-healing:** if a pod crashes or is deleted, Kubernetes starts a new one.

### 8. Health checks and traffic

- **Readiness probe** (`/actuator/health/readiness`): only ready pods receive traffic.
- **Liveness probe**: a stuck pod is restarted.
- **Rolling update:** a new pod starts and becomes ready before the old one stops, so there is no downtime.
- **Service:** a stable name (`bookyourslot`) routing to healthy pods. (In the throwaway e2e cluster, `DB_URL`
  points at its `mysql` Service; locally it points at the compose MySQL on the host.)
- From the Mac: `http://localhost:9081` (kind maps it to the Service's NodePort); in the cloud, an **Ingress** gives a
  real hostname.

Who does what in the pipeline (Jenkins, the build container, Trivy, the registry, kind, Helm, kubectl, MySQL):
[cicd-faq.md](cicd-faq.md#how-does-everything-come-together-when-i-run-the-pipeline).

---

## 7. Local vs cloud

| Piece | Local (free) | Cloud |
|---|---|---|
| Registry | a local registry container (`localhost:5001`) | ghcr.io (free), Docker Hub, ECR, Artifact Registry |
| Kubernetes | kind, Docker Desktop Kubernetes, k3d, minikube | EKS, GKE, AKS, DigitalOcean (paid) |
| MySQL | outside the cluster: the docker compose MySQL | managed DB per environment: RDS, Cloud SQL, Azure (backups, failover) |

- The managed MySQL must keep **`binlog_format=ROW`** (MySQL's default since 8.0, also on RDS, Cloud SQL and Azure):
  the app runs every transaction at READ COMMITTED, and with statement-based logging MySQL refuses writes at that
  level ([why READ COMMITTED](design-decisions.md#read-committed-for-the-whole-app)).
- Environments do not need separate clusters: one cluster with three **namespaces** is enough to start.
  Companies usually give prod its own cluster.
- **GitHub cannot reach a laptop cluster**, so locally CI/CD runs on **Jenkins on the same machine** (two
  pipelines, see the README). In the cloud: a hosted CI/CD (Jenkins on a server, Azure DevOps, GitLab) or
  **pull-based GitOps** (Argo CD inside the cluster watches git).
- Moving to the cloud later: create a managed cluster and managed databases, point each environment's `DB_URL` at
  its database. App, image and chart stay the same.

### What kind is

**kind = Kubernetes in Docker.** Each Kubernetes node is a Docker container:

```
Mac
├── MySQL (docker compose)  ◄────────────────── host.docker.internal:3306
└── Docker Desktop
    └── container "bookyourslot-control-plane"   ← the Kubernetes node
        ├── Kubernetes (API server, scheduler, …)
        └── namespace bookyourslot-local: the app pod, its Service, ConfigMap and Secret
```

- Real, standard Kubernetes; the same charts work in the cloud.
- Free, disposable (`kind delete cluster`), defined in a file (`deploy/kind/cluster.yaml`).
- A local registry container (`localhost:5001`) on kind's Docker network lets the cluster pull local images.
- Used by the Kubernetes project itself and in CI.

Alternatives: Docker Desktop Kubernetes (UI checkbox, one fixed cluster), minikube (heavier),
k3d (runs k3s, a lighter non-standard edition).

---

## 8. Running locally on Kubernetes

One-time setup: `brew install kind helm` (kubectl comes with Docker Desktop). Then:

The **environment** and the **app** are separate, as in the cloud:

- `./deploy/scripts/local-env-up.sh` (rarely) creates what the app is deployed into: the kind cluster (keeping your
  default kubectl context), a local registry container on `localhost:5001` connected to the cluster (kind's documented
  setup), the namespace and the Secret `bookyourslot` (`DB_PASSWORD`, `JWT_SECRET`, the `MAIL_` values and
  `ADMIN_PASSWORD` from the environment, e.g. Jenkins credentials, or else from `.env`). It only creates what is
  missing. `local-env-down.sh` removes the cluster and the registry; the compose MySQL is not touched.
- Deploying the app (every release, the job of the CI/CD pipeline): build the jar, `docker build` and
  `docker push localhost:5001/bookyourslot:<commit>`, then
  `helm upgrade --install … -f values-local.yaml --set image.tag=<commit> --wait`; the cluster pulls the image from
  the registry. The README lists the commands.

Every command names the kind context, so no other cluster is touched.

Inside the cluster the app reaches the MySQL on the host at `host.docker.internal:3306`.

Ports: 8080 is taken by another local service, 9080 is docker compose, 9081 is the local cluster.

**Verified on the cluster (2026-12-17):**

| Test | Result |
|---|---|
| Deploy from scratch | ready in 78s |
| E2E suite through port-forward | 54/54 |
| Delete the pod (self-healing) | replacement ready in 13s |
| Stop MySQL | not ready after 6s, removed from the Service, no restart; ready again 7s after MySQL returned |
| Rolling update while an in-cluster client sends requests | 595/595 requests succeeded |

### With Jenkins (now, locally)

Two pipelines: `bookyourslot-environment` creates the environment once, `bookyourslot` releases (build and test,
chart check, image, e2e in a throwaway cluster, deploy, smoke). Stage by stage:
[cicd-faq.md](cicd-faq.md#how-does-everything-come-together-when-i-run-the-pipeline).

In the cloud the same pipeline shape deploys to dev, then UAT and prod after approval, with a real registry
(e.g. Artifactory) and secrets from a vault.

---

## 9. Moving to a real CI/CD pipeline and cloud servers

Everything is built tool-independent, so moving to e.g. Azure DevOps or GitLab, Artifactory and a cloud cluster
means **adding a pipeline file and changing configuration**, not rewriting the app or the chart.

| Piece | Built now | Changes in the cloud |
|---|---|---|
| App code, `application.yml` | yes | nothing |
| Flyway migrations | yes | nothing; they run against the cloud DB on startup |
| Dockerfile / image | yes | nothing |
| Helm chart templates | yes | nothing |
| `values-<env>.yaml` | yes | image repository → Artifactory; `DB_URL` → cloud DB; cloud hostnames |
| Build and deploy steps | stages in the `Jenkinsfile` (Maven, Docker, Helm) | the same steps in the new pipeline file; `e2e-env.sh` is reused |
| Pipeline file | the `Jenkinsfile` (Jenkins on the Mac) | `azure-pipelines.yml`, `.gitlab-ci.yml` or Jenkins on a server |
| Secrets | Jenkins credentials → `local-env-up.sh` → Kubernetes Secret | a vault (Azure Key Vault, HashiCorp Vault) feeds Kubernetes Secrets |
| Cluster | kind on a laptop | AKS, EKS or GKE |
| MySQL | a container | managed server, e.g. Azure Database for MySQL |

### The future pipeline (any tool)

```
 git push / merge to main
 CI (every change)
   1. Test    mvn verify (unit + Testcontainers integration; runs every Flyway migration)
   2. Build   docker build -t <artifactory>/bookyourslot:<commit>
   3. Scan    image vulnerability scan (Trivy / Xray)
   4. Push    docker push → Artifactory
   5. Lint    helm lint + helm template
   6. E2E     full e2e suite in a throwaway cluster with its own database (deleted afterwards)
 CD (the same image moves forward; it is never rebuilt)
   Deploy dev    helm upgrade -f values-dev.yaml  --set image.tag=<commit>   automatic
   Smoke test    read-only SmokeE2E (health, login, a few reads); also after UAT and prod
   Deploy UAT    helm upgrade -f values-uat.yaml  …                          manual approval
   Deploy prod   helm upgrade -f values-prod.yaml …                          approval + change window
```

GitLab example (sketch): each step calls Maven, Docker or Helm directly; the chart and values do the real work.

```yaml
stages: [test, build, deploy-dev, deploy-uat, deploy-prod]
variables: { IMAGE: $REGISTRY/bookyourslot:$CI_COMMIT_SHORT_SHA, CHART: deploy/helm/bookyourslot }
test:        { stage: test,  script: ./mvnw verify }
build:       { stage: build, script: ./mvnw package -DskipTests && docker build -t $IMAGE . && docker push $IMAGE }
deploy-dev:  { stage: deploy-dev,  environment: dev,  script: helm upgrade --install bookyourslot $CHART -n bookyourslot-dev  -f $CHART/values-dev.yaml  --set image.tag=$CI_COMMIT_SHORT_SHA --wait }
deploy-uat:  { stage: deploy-uat,  environment: uat,  when: manual, script: helm upgrade --install bookyourslot $CHART -n bookyourslot-uat  -f $CHART/values-uat.yaml  --set image.tag=$CI_COMMIT_SHORT_SHA --wait }
deploy-prod: { stage: deploy-prod, environment: prod, when: manual, script: helm upgrade --install bookyourslot $CHART -n bookyourslot-prod -f $CHART/values-prod.yaml --set image.tag=$CI_COMMIT_SHORT_SHA --wait }
```

Two standard ways to deploy, both reusing the same chart and values:

- **Push:** the pipeline runs `helm upgrade` against the cluster (needs cluster credentials in the pipeline).
- **Pull (GitOps):** the pipeline only updates `image.tag` in git; Argo CD or Flux in the cluster deploys it.

### From a MySQL container to a cloud database

| | Local | Cloud |
|---|---|---|
| Where | MySQL container | managed server (Azure Database for MySQL, AWS RDS) |
| `DB_URL` | `jdbc:mysql://mysql:3306/…` | `jdbc:mysql://bys-uat.mysql.database.azure.com:3306/…?sslMode=REQUIRED` |
| Password | Secret from Jenkins credentials | Key Vault → Kubernetes Secret |
| Schema | Flyway on startup | Flyway on startup (same migrations) |
| Backups, failover, patching | none | handled by the provider |
| Network | inside Docker | private network between cluster and DB |

For the app this is only a values and secret change. Dev and UAT often stay cheap (small managed DB or MySQL in
the cluster); prod always uses a managed DB with backups and high availability.

---

## 10. Why `.sh` scripts?

`local-env-up.sh` and `local-env-down.sh` only **create and remove the local environment** (cluster, registry,
namespace, Secret): the laptop equivalent of what Terraform or a platform team does in the cloud. They do not build
or deploy the app; that is the pipeline's job, and a cloud pipeline does not run them. `e2e-env.sh` creates and
deletes the throwaway e2e cluster, and a CI runner in the cloud can run it the same way. The questions about the
scripts (why scripts, alternatives, line by line): [cicd-faq.md](cicd-faq.md#the-scripts).

---

## 11. Why Flyway migrations?

Before migrations, Hibernate changed the schema itself (`ddl-auto: update`). That breaks down for real environments:

- It only **adds**: it never renames, drops or changes a column type. (Example from this project: the MySQL
  enum `booking.status` could not get a new value, so a separate `cancelled_by` column was added instead; the old
  `booked_seat` table is never removed.)
- It cannot migrate **data** (fill a new column for existing rows).
- Its changes are **silent and unreviewed**, with **no history**, so environments can drift apart.
- Several pods starting together would each try to change the schema.

With Flyway, schema changes are **numbered SQL files in git**:

```
src/main/resources/db/migration/
├── V1__create_schema.sql                          all tables, keys, indexes
├── V2__seed_roles.sql                             ADMIN and USER roles
├── V3__hash_password_reset_keys.sql               reset links keep only a hash of their key
├── V4__role_column_on_user.sql                    the role becomes a column of the user
└── V5__long_user_ids_and_required_user_fields.sql BIGINT user ids, required user fields
```

Hibernate switches to `validate`: it only checks that the entities match the schema and fails startup if not.

Benefits: every schema change is reviewed like code; dev, UAT and prod are guaranteed to match; tests run against
the real schema; renames, enum changes and data migrations are possible. An existing database that was created
some other way can be adopted with an explicit one-off **baseline** ("already at V1"). This project had no such
database to keep, so every database is built from V1.

### Where Flyway fits in the pipeline and how it runs

Flyway is not a separate pipeline stage: **it runs inside the app when the new version starts.**

```
 CI   mvn verify   Testcontainers starts an empty MySQL → Flyway runs ALL migrations → Hibernate validates
                   → tests run; a broken migration fails here, before any environment
      docker build the migration files are packed into the jar inside the image
 CD   helm upgrade new pod starts → Spring Boot starts
                     1. Flyway connects to that environment's DB (DB_URL)
                     2. applies pending migrations
                     3. Hibernate validates entities against the schema
                     4. app ready → readiness probe passes → gets traffic
                   if 2 or 3 fails → pod never becomes ready → old pod keeps serving → deploy fails
```

**How it knows what to apply:** it compares the migration files in the image with its history table
`flyway_schema_history` in that database:

```
files in image:   V1  V2  V3
rows in this DB:  V1  V2
pending:                  V3   → run V3, record it
```

- Empty database: runs everything. Up to date: does nothing. Each database has its own history, so promoting an
  image to UAT applies exactly the versions UAT is missing.
- **Checksum:** an applied file that was edited afterwards stops startup. Never change an applied migration; add
  a new one.
- **Lock:** with several pods, one migrates while the others wait.
- **Failed migration:** recorded; the app refuses to start until it is fixed.
- **MySQL caution:** schema statements commit immediately and cannot be rolled back, so keep one logical change
  per migration file.

**Zero-downtime rule (expand, then contract):** during a rolling update the old pod keeps serving for a few
seconds after the new pod has migrated the schema, and a rollback runs the old code against the new schema. So every
migration must work with **both** the code before and after it.

- **Additive** migrations (add a table, a column with a default or nullable, an index) are always safe: one release.
- **Destructive** migrations remove or change something the running code still uses: drop or rename a table or
  column, change a type the old code cannot handle, make a column required that the old code leaves empty. Split
  them so no release breaks the one before:

```
Replace table role/user_role by column user_info.role:
  release 1 (expand):   add user_info.role and fill it; code writes both, still reads the old way
  release 2 (switch):   code reads user_info.role only (the old tables still exist: rollback to 1 works)
  release 3 (contract): drop role and user_role (no running code uses them)
```

Checklist for a migration: does it drop, rename or tighten anything? Would the previous release still work against
the new schema? If not, split it. Large tables: plain ALTER TABLE can lock the table for minutes; use MySQL online
DDL (`ALGORITHM=INPLACE, LOCK=NONE` where possible) or a tool such as gh-ost.

So far `V3` (dropped `reset_url`, renamed `date`) and `V4` (dropped `role` and `user_role`) were applied in one
release: acceptable only because no environment has real traffic yet. From UAT on, destructive changes follow
expand/contract.

Alternative used by larger setups: run migrations before the app starts (a Helm pre-upgrade hook Job, an init
container or a pipeline stage), e.g. to use a more privileged DB user for schema changes. Same migration files.

---

## 12. Why liveness and readiness probes (in plain words)

Kubernetes runs the app and keeps it healthy by itself, with nobody watching. But it cannot see inside the app:
from the outside it only knows "the process is running". A running process can still be useless: frozen, still
starting up, or unable to reach its database. So Kubernetes regularly asks the app two simple questions. Those are
the two probes.

### Liveness: "Are you still alive?" (`/actuator/health/liveness`)

- If the app answers yes, nothing happens.
- If it stops answering, Kubernetes assumes it is stuck and **restarts it**.

Without it, a frozen app would stay frozen forever: the process is "running", so Kubernetes would leave it alone,
and every customer request would fail until someone noticed and restarted it by hand.

### Readiness: "Can you handle customers right now?" (`/actuator/health/readiness`)

- If yes, Kubernetes sends it requests.
- If no, Kubernetes **stops sending it requests**, but does not restart it. When it says yes again, traffic comes
  back automatically.

Without it, two things go wrong:

1. **At startup:** the app needs a few seconds to start and run the database migrations. Without readiness,
   Kubernetes would send customers to it immediately and they would get errors.
2. **When the database is down:** the app is alive but cannot do anything useful. Readiness says "not ready", so
   traffic stops instead of hanging. When the database is back, everything recovers by itself.

### Why two questions, not one

They lead to different actions, and mixing them up causes damage:

| Situation | Right action | Which probe does it |
|---|---|---|
| App is frozen | Restart it | Liveness |
| App is starting up | Wait, do not send traffic yet | Readiness |
| Database is down | Stop traffic, but do **not** restart (it would not fix the database) | Readiness only |

That is why liveness deliberately does **not** check the database: otherwise a database outage would make
Kubernetes restart every copy of the app again and again, fixing nothing and slowing the recovery.

Tested on 2026-12-17 by stopping MySQL: liveness stayed UP (200), readiness went DOWN (503); after MySQL came back,
readiness returned to UP by itself, with no container restart.

### Where they matter most: updates without downtime

When a new version is deployed, Kubernetes starts the new copy, **waits until its readiness probe says ready**, and
only then moves customers to it and stops the old copy. If the new version is broken and never becomes ready,
customers simply stay on the old version.

### Graceful shutdown

The partner of the probes. When Kubernetes stops the old copy, a customer in the middle of a request (say, booking
seats) gets to finish instead of being cut off (`server.shutdown: graceful`, up to 20 seconds). Tested: with the old
behaviour a booking in progress got no answer at all; with graceful shutdown it got its proper response.

**In short:** liveness restarts the app when it is stuck, readiness keeps customers away while it cannot serve them,
and graceful shutdown lets it stop politely. Together they let Kubernetes keep the app running and update it without
anyone noticing.

---

## 13. The Docker image and MySQL version (step 4, in plain words)

Step 4 changed how the app is packed into a Docker container, and fixed which database version is used. Four
changes, each fixing a real problem.

### 1. The app no longer runs as "root"

Inside the container, the app used to run as the all-powerful administrator account (root). It now runs as a normal,
limited user (`app`, UID 10001). That is what the Dockerfile's `RUN groupadd … && useradd …` line does: it creates
that group and user, with no home folder and no login shell, and `USER 10001:10001` makes the app run as it.

Why: it is like giving a shop assistant the master key to the whole building when they only need the key to the
till. If someone ever tricked the app through a security hole, as root they could do anything in the container; as a
normal user they are very limited. Many company Kubernetes clusters refuse to run containers as root at all.

### 2. Docker only packages the jar the build produced

Maven builds and tests the jar (`./mvnw package`, in the pipeline after the tests); the Dockerfile only packages that
jar into the image. It does not compile anything itself.

Why this way (decided 2026-12-17): the strongest rule in CI/CD is **"build once, test it, ship exactly that"**. The
jar that passed the tests is literally the jar in the image, and the code is compiled only once. The other standard
way (a multi-stage Dockerfile that compiles the app again inside Docker) was tried first; it is convenient for people
who have only Docker, but it compiles twice and the image would not hold the exact tested file.

The cost is local only: run `./mvnw package -DskipTests` before `docker compose up --build`. In a pipeline that step
always happens anyway. (Alternatives some Java teams use: Jib or `mvn spring-boot:build-image`, which build the image
from Maven without a Dockerfile.)

Not done for now (decided 2026-12-17): **layering**. A Docker image is a stack of layers, and only changed layers are
uploaded and downloaded. Unpacking the jar into Spring Boot's layers (libraries, about 58 MB, separate from our code,
about 0.3 MB) would make each release move 0.3 MB instead of 58 MB. It is Spring Boot's recommendation and tools
like Jib do it automatically, but it makes the Dockerfile more complex and the saving is modest for a small app with
few deploys. Simple first; revisit with the pipeline (for example by switching to Jib) when deploys become frequent.

### 3. A `.dockerignore` file

A list of what Docker may receive while building; everything else stays out, above all the `.env` file with
passwords and the git history.

Why: before, Docker received the whole project folder, including `.env`. The secrets did not end up in the image,
but one careless line in the Dockerfile could have put passwords into an image uploaded to a registry. Now that is
impossible. Docker receives only the built jar: no `.env`, no `.git`, no source code.

### 4. MySQL is pinned to 8.4

docker compose used to say "use the **latest** MySQL", which was a brand-new version (26.10) while all tests run on
8.4. It now says 8.4, the long-term-support version, which still receives security fixes.

Why: "latest" changes by itself whenever a new MySQL is released, so the app could break one day without anyone
changing the code. Pinning means we run exactly what we tested. The same rule applies in Kubernetes: never "latest",
always a known version. (A data volume created by a newer MySQL cannot be opened by 8.4; recreate it once with
`docker compose down -v`.)

### What stayed the same

The app behaves exactly as before: same features, same API, and the same local commands:
`./mvnw package -DskipTests`, then `docker compose up -d --build`.

---

## 14. Roadmap

**Phase 0, app ready to deploy:**

1. Config reshape: one `application.yml` + `application-local.yml`, profile chosen at runtime. (done)
2. Flyway migrations, `ddl-auto: validate`. (done)
3. Actuator health probes and graceful shutdown. (done)
4. Non-root image that packages the pipeline-built jar, pinned MySQL version (was `mysql:latest`, MySQL 26.10,
   while tests use 8.4). (done)
5. Remove the old name from the JWT issuer and DB user; verify the token audience. (done)
6. Upgrade Spring Boot 3.2 (no longer receiving free security updates) to 4.2 (free support until Dec 2027), via
   3.5, and Java 17 to 21 (LTS). Flyway 12 removed the "MySQL 8.4 is newer than this version of Flyway" warning.
   Jackson 3 would have changed the API's JSON; `spring.jackson.use-jackson2-defaults` keeps it identical, checked
   by running old and new side by side. (done)

Done alongside: an end-to-end test suite (REST Assured, `./mvnw verify -Pe2e -De2e.baseUrl=…`) that runs against
any deployment. It now runs in a throwaway kind cluster before each deploy; its read-only part (`SmokeE2E`) is the
smoke test after each deploy. Also: requests fail after 5s
instead of 30s when no database connection is available (`DB_CONNECTION_TIMEOUT`). Later: answer 503 while the
database is unavailable, and a socket timeout (`DB_SOCKET_TIMEOUT`, 15s) so a frozen database (no answer, no
refusal) cannot hang requests. Closing the encrypted (TLS) connection waits once more for the database, so a frozen
request fails after about twice the limit: 30s, before the usual 60s limit of proxies such as an Ingress (first set
to 30s, which gave 60s when tested by pausing MySQL).

**Phase 1, Kubernetes (done):**

1. Helm chart for the app with values for local, UAT and prod; the database stays outside Kubernetes.
2. Local kind cluster (now created by `local-env-up.sh`, with a local registry), verified with the e2e suite, self-healing, a database
   outage and a zero-downtime update.

**CI/CD with Jenkins (local):** two manual Jenkins pipelines (environment and app): tests in a Linux container, Helm
chart checks, an image built from the tested jar, scanned with Trivy and pushed to the local registry, the e2e suite
in a throwaway kind cluster as the gate (2026-12-28; before, it ran against the local cluster and left test data in
its database), a Helm deploy to kind and read-only smoke tests. The admin account is created by the app at startup
from `ADMIN_EMAIL` and `ADMIN_PASSWORD` (2026-12-28; before, the pipeline registered it and restarted the app). (A
GitHub Actions CI existed before: it caught the Linux-only clock-precision bug and published images to ghcr.io; it was
replaced by Jenkins.)

**Then:**

- CD: a cloud cluster with dev, UAT and prod, managed databases, secrets from a vault, the smoke tests after each
  deploy (the e2e suite stays in a throwaway environment in CI).
- Remaining audit item: Spring Security's OAuth2 resource-server JWT support, worthwhile with a central login
  system. (503 when the database is unavailable and RFC 9457 error responses: done.)
- The socket timeout (30 s) was committed with "keep this in mind, we will revisit this".
- App work that was postponed (real logout, API documentation, the front end; email verification and delete account,
  postponed at first, were done on 2026-12-29): [design-decisions.md](design-decisions.md#deferred-decisions).
