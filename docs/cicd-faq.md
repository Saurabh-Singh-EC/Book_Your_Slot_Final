# CI/CD questions and answers

Questions asked while setting up Kubernetes, the Helm chart, CI and the Jenkins pipelines, with short answers.
Deployment concepts and the roadmap: [deployment-notes.md](deployment-notes.md). Decisions about the app itself:
[design-decisions.md](design-decisions.md). How to run things: the README.

---

## The big picture

### How does everything come together when I run the pipeline?

| Who | What it is | Its job |
|---|---|---|
| You | — | write code, push to GitHub, click "Build" in Jenkins |
| GitHub | where the code lives | stores every version of the code |
| Jenkins | a program on your Mac (`localhost:8080`) | the conductor: runs the steps in order, stops at the first failure |
| Docker Desktop | runs containers | runs everything below |
| Build container | Linux + Java 21, temporary | compiles and tests the code |
| Trivy | scanner, temporary container | checks the image for known vulnerabilities |
| Local registry | container, `localhost:5001` | stores the images (the local "Artifactory") |
| kind cluster | one container that is a whole Kubernetes | runs the app |
| Throwaway e2e cluster | a second kind cluster, one per build | runs the end-to-end tests with its own MySQL and Mailpit, then is deleted |
| Helm | program on your Mac | turns the chart + values into Kubernetes objects and sends them to the cluster |
| kubectl | program on your Mac | talks to the cluster: checks, Secret, tunnel, restarts |
| MySQL | docker compose container, `localhost:3306` | the app's database, outside the cluster |

Pipeline `kinobula` (every release): check tools and environment → build and test in a Linux Java 21
container (unit and integration tests, jar) → check the Helm chart (lint, kubeconform) → build the image from the
tested jar, scan it with Trivy, push it to the registry tagged with the commit → end-to-end tests in a throwaway kind
cluster, deleted afterwards → `helm upgrade` (Kubernetes pulls the image, starts the new pod, waits until it is
ready, removes the old one) → smoke test (the read-only `SmokeE2E` against the running app). A failing stage stops
everything after it.

Pipeline `kinobula-environment` (rarely): `ACTION=up` creates the cluster, registry, namespace and Secret;
`ACTION=down` removes cluster and registry.

### Which file does what?

The app reads every setting from environment variables. The other files either build the app or start it
somewhere and hand it those variables.

| Job | Files |
|---|---|
| The app's settings | `application.yml` (placeholders like `${DB_URL}`, `${MAIL_PORT:587}` with a default); `application-test.yml` only for the integration tests, not in the jar |
| Building | `pom.xml`, `mvnw`, `.mvn/` (the `e2e` profile runs only `*E2E` classes); `Dockerfile` puts the tested jar into an image |
| Running without Kubernetes | `docker-compose.yaml` (the local MySQL `mysql_db`, an optional app container); `.env` (secrets, not in git) and its template `.env.example` |
| Clusters | `deploy/kind/cluster.yaml` (the local cluster, port 9081); `deploy/kind/e2e-cluster.yaml` (throwaway, no port) |
| Installing the app | the Helm chart: `templates/` (forms with blanks), `values.yaml` (defaults), `values-<env>.yaml` (what differs), `values.schema.json` (rules) |
| Only in the e2e cluster | `deploy/e2e/mysql.yaml`, `deploy/e2e/mailpit.yaml` |
| Scripts | `local-env-up.sh` / `local-env-down.sh` (the local environment), `e2e-env.sh` (throwaway clusters), `maven-in-container.sh` (Maven in Linux Java 21) |
| Jenkins | `Jenkinsfile` (job `kinobula`, every release); `deploy/jenkins/environment.Jenkinsfile` (job `kinobula-environment`, rarely) |

Jenkins does not use `.env` (it has its credentials), the compose `app` service, or `application-test.yml` outside
the build stage. `values-uat.yaml` and `values-prod.yaml` are only checked until there are cloud environments.

### How does a setting reach the app in Kubernetes?

Helm merges `values.yaml` with the environment's values file (`values-local.yaml` or `values-e2e.yaml`; the
environment file wins) and renders the plain settings into the ConfigMap `kinobula`. The passwords are in the
Secret `kinobula`, made by a script, never by Helm. The Deployment loads both as environment variables, and
`application.yml` fills its placeholders from them. The full chain, with an example, is in
[deployment-notes.md](deployment-notes.md#4-example-local).

`MAIL_HOST` is Mailjet in `values.yaml`; `values-e2e.yaml` overrides it with `mailpit`. So the same jar, image and
chart send mail to Mailjet locally and to Mailpit in the e2e cluster. The Secret is filled from the Jenkins
credentials locally (`local-env-up.sh`), with random values in the e2e cluster (`e2e-env.sh`), and from `.env` for
docker compose.

### How do the local cluster and the e2e cluster differ?

| | Local (Deploy and Smoke test stages) | Throwaway e2e (End-to-end tests stage) |
|---|---|---|
| Cluster | `kinobula`, always there | `kinobula-e2e-<build>`, a few minutes |
| Created by | `local-env-up.sh` | `e2e-env.sh up` |
| Image | pulled from the registry `localhost:5001` | `kind load` straight into the node |
| Values | `values-local.yaml` | `values-e2e.yaml` |
| Database | `mysql_db` (compose), keeps its data | `deploy/e2e/mysql.yaml`, empty, deleted afterwards |
| Mail | Mailjet | Mailpit |
| Secrets | Jenkins credentials | random |
| Reached at | `localhost:9081` | `kinobula-e2e-<build>-control-plane:30081`, only on the `kind` network |
| Tests | `SmokeE2E` (read-only) | every `*E2E` class |

### Do all these steps happen inside Jenkins?

Jenkins **starts and watches** them; the tools do the work. Each `sh '…'` in a Jenkinsfile is an ordinary command
(`docker build`, `helm upgrade`, `./mvnw verify`). Jenkins adds the order, stopping on failure, the Build button,
parameters, history, logs, kept files and credentials.

### What is my routine?

- **Every change:** commit and push → Jenkins **`kinobula`** → Build Now → test at `http://localhost:9081`.
- **After a Mac or Docker restart:** `docker compose up -d mysql` → **`kinobula-environment`** (`ACTION=up`).
  The app comes back by itself with the cluster; run `kinobula` only to deploy something new.

### Do I need to run both pipelines every time?

No. The environment stays up between releases, so every release needs only **`kinobula`**.

| Situation | Run `kinobula-environment` (`up`) first? |
|---|---|
| A normal commit to deploy | no |
| The first time, or after `ACTION=down` | yes |
| After a Mac or Docker restart | yes (start MySQL before it) |
| After changing the secret values in Jenkins credentials | yes |
| The cluster or registry is gone | yes |

If unsure, just run `kinobula`: its first stage checks the environment and, if something is missing or
stopped, stops at once and says what to run.

### What do I do after a Mac or Docker restart?

No container restarts by itself (on purpose), so MySQL, the registry and the kind cluster stay stopped:

1. `docker compose up -d mysql` (from the project folder);
2. Jenkins `kinobula-environment` with `ACTION=up`: starts the registry and the cluster again (nothing is
   lost); the app inside the cluster starts with them and becomes ready.

Jenkins itself is a Homebrew service and does start at login.

---

## The Helm chart

### Why do we need an Ingress?

Inside Kubernetes the Service is only reachable inside the cluster. An Ingress connects a public hostname (and
HTTPS) to it. Local runs on your Mac need none (the fixed port `localhost:9081` instead); UAT and prod do.

### What is the PodDisruptionBudget, and what does "enough pods during maintenance" mean?

Clusters are groups of servers (nodes) that get maintained (security patches, Kubernetes upgrades, scale-down).
Before a node is taken down it is drained: its pods are stopped and started elsewhere. Without a rule, all copies
of the app could stop at once. The PodDisruptionBudget (`maxUnavailable: 1`) lets maintenance stop at most one
copy at a time, waiting for its replacement to be ready. It is standard for multi-replica production workloads; it
does not cover unplanned failures (that is what several replicas and probes are for).

### What are `_helpers.tpl` and `.helmignore`?

`_helpers.tpl` defines the shared names and labels once, so every object uses the same ones (the Service finds
the pods by their labels). `.helmignore` keeps junk files out of a packaged chart, like `.gitignore`.

### Why is there no URL in `templates/configmap.yaml`? Shouldn't each environment have its own ConfigMap?

The template is the form; the values files hold the answers. Each environment gets its own, filled-in ConfigMap in
its own namespace (`values-local.yaml` → local URL, `values-prod.yaml` → prod URL). See it on a running cluster:
`kubectl --context kind-kinobula -n kinobula-local get configmap kinobula -o yaml`.

### Why is the Secret name in the values file?

Only the **name** is there, not the passwords. The Deployment refers to the Secret by that name; the values live
only in the cluster. Each environment runs in its own namespace, so all use the same name, `kinobula`.

### Why `values-local.yaml` and not `values-dev.yaml`?

It describes your machine (kind, the fixed port `localhost:9081`, the compose MySQL via `host.docker.internal`). A shared dev
environment in the cloud would get its own `values-dev.yaml` with a registry image, a cloud database and an Ingress.

### Why do we check the Helm chart in the pipeline before deploying?

The chart is code and can break (indentation, a typo in a key, a missing value, a wrong type). Without a check, a
broken `values-prod.yaml` would only show at the prod deploy. The check renders all four environments in seconds,
needs no cluster, and catches it right after the change. All environments share one chart, so a template change
for the local cluster could break prod; the check shows that at once. The rules (`values.schema.json`, `required`
checks) live in the chart, so they also protect every real deploy.

### What does "rendering" (filling) the chart mean?

A template is a Kubernetes file with blanks in `{{ }}`. `templates/configmap.yaml` says "for every entry under
`config`, write `KEY: "value"`". Helm takes `values.yaml`, puts the environment's values file on top, and writes the
values into the blanks. The result is a plain, finished Kubernetes file, e.g. with `values-e2e.yaml`:
`MAIL_HOST: "mailpit"` (from `values-e2e.yaml`) and `DB_POOL_SIZE: "10"` (not set there, so from `values.yaml`).
`helm template` only prints the result; `helm upgrade` / `helm install` render it and send it to a cluster.

### What exactly does the "Check Helm chart" stage check?

For `local`, `e2e`, `uat` and `prod`, without installing anything:

1. `helm lint`: `values.schema.json` checks the values (`MAIL_SMTP_AUTH: "yes"`, a number that is not quoted, an
   unknown key outside `config` such as `replica:`, or a password in `config` instead of the Secret are refused;
   `config` accepts extra string keys, so a misspelt one is not caught); the `required` lines refuse an environment
   without `DB_URL` or `DB_USERNAME`; the template syntax is checked.
2. `helm template … > rendered/<env>.yaml`: renders each environment; a failure stops the stage.
3. kubeconform `-strict`: checks every rendered resource, plus `deploy/e2e/*.yaml`, against Kubernetes' own rules
   (field names, types, required fields). Helm only knows it produced YAML; this checks that Kubernetes would accept
   it. `-strict` also refuses unknown fields such as `replica:` instead of `replicas:`, which Kubernetes would
   silently ignore.

Only the End-to-end tests stage (`values-e2e.yaml`) and the Deploy stage (`values-local.yaml`) send a rendered chart
to a cluster.

---

## Kubernetes, kind, Helm and kubectl

### Why do we need a cluster and the scripts, when docker compose already runs MySQL?

Docker compose and Kubernetes are separate worlds: the cluster cannot read a compose file. Kubernetes is where the
app runs in UAT and prod, and only there do probes, ConfigMaps, Secrets, self-healing and zero-downtime updates
work. kind is a free practice cluster: if the chart works there, it works in the cloud with only the values changed.
Compose stays the quick local way to run the app and provides the database.

### Why is there no MySQL chart?

The database stays **outside** Kubernetes: the compose MySQL locally, a managed database in the cloud (as prod
will use anyway). Running databases inside Kubernetes properly is a specialist topic many teams avoid. The only
exception is the throwaway e2e cluster: its empty MySQL is a plain manifest (`deploy/e2e/mysql.yaml`) with no data
volume, deleted with the cluster, so none of that applies.

### What is kind, and how is the cluster created?

kind ("Kubernetes in Docker") makes a pretend server inside Docker and turns it into Kubernetes.
`kind create cluster --config deploy/kind/cluster.yaml` downloads a ready-made image with Kubernetes inside, starts
it as one container, starts the Kubernetes parts in it (memory, API server, scheduler, controller, kubelet), sets
up networking, and writes the address and key into `~/.kube/config` (context `kind-kinobula`). In our setup
`local-env-up.sh` runs that command when the cluster does not exist yet. `cluster.yaml` pins the name and the
Kubernetes version.

### What is `kinobula-control-plane`?

The local cluster's only node: one Docker container that is a whole Kubernetes (kind names it `<cluster>-control-
plane`). Inside it run Kubernetes itself (the API server that `kubectl` and `helm` talk to, its database etcd, the
scheduler and controllers), a container runtime that runs the pods, and the app's pod in `kinobula-local`. Port
9081 on the Mac leads into it. Next to it run two more containers: `kind-registry` (images) and `mysql_db` (the
database, outside the cluster). A throwaway e2e cluster is a second such container, `kinobula-e2e-<build>-control-plane`,
which is where its extra memory goes. Diagram: [deployment-notes.md](deployment-notes.md#what-kind-is).

### Are Helm, kubectl or the cluster in docker compose?

No. Helm, kubectl and kind are command-line programs on your Mac (Homebrew, Docker Desktop). The cluster is a
container that kind creates directly. Compose only runs MySQL (and the app in the quick compose mode).

### What is kubectl and why do we use it?

Kubernetes' official command-line tool: the remote control for a cluster. We use it to look (`get pods`, `logs`,
`describe`) and for small actions outside the chart: the namespace, the Secret, restarts.

### What is Helm, and how does `helm upgrade` get the app into the cluster?

Helm is a program on your Mac (not a server). `helm upgrade --install`: reads the chart, merges `values.yaml`,
`values-<env>.yaml` and `--set` values, checks them against the schema, fills the templates into plain Kubernetes
YAML, connects to the API server via `~/.kube/config`, creates or updates the objects, stores a new revision (for
history and `helm rollback`), and with `--wait` waits until the new pod is ready. Kubernetes then does the actual
work of starting the pod and switching traffic.

### How do Helm and kubectl talk to the cluster?

Over HTTPS to the cluster's API server, which kind publishes on your Mac at `127.0.0.1:<port>`. The address and the
certificates are in `~/.kube/config` under the context `kind-kinobula`. Jenkins runs as your user, so it uses
the same file.

### What happens if Helm or kubectl are not installed?

The commands fail ("command not found"). The scripts and pipelines check first and stop with a clear message.
Jenkins must also *find* them (the `PATH+EXTRA` setting). Steps that do not need the cluster can run the tools as
containers instead (we do that for kubeconform and Trivy).

### Do the registry, Jenkins, MySQL and the cluster have to be on one Docker network?

Only the **registry and the kind cluster**. Jenkins runs on your Mac and reaches everything through `localhost`
ports; the app reaches MySQL through `host.docker.internal:3306`. The cluster pulls images from inside its own
container, where `localhost` means the container itself, so the registry joins the `kind` network and the node is
told "`localhost:5001` really means `kind-registry:5000`".

### Are the passwords in the cluster? Does Helm put them into the Deployment?

The environment script stores them in the cluster as the Secret `kinobula`. Helm only writes the Secret's
**name** into the Deployment (`envFrom: secretRef: kinobula`). When the pod starts, Kubernetes fetches the Secret
and sets its values (`DB_PASSWORD`, `JWT_SECRET`, the `MAIL_` login and sender, `ADMIN_PASSWORD`) as environment
variables in the container; Spring fills `${DB_PASSWORD}`, `${JWT_SECRET}` and the others from them. The values never pass through Helm, its history or git, so the
Secret must exist before the deploy (the pipeline checks).

---

## The scripts

### Why do we need `.sh` files at all? Are there other ways?

They write the setup down once. Alternatives: commands in the README, a Makefile, ctlptl (a tool for kind + local
registry), Terraform (the industry standard for creating environments, and what the cloud would use), or a Jenkins
job. We chose simple scripts: `local-env-up.sh`/`local-env-down.sh` for the local environment, run by a Jenkins
job, and `e2e-env.sh` for the throwaway e2e cluster, run by the app pipeline.

### Why was `local-up.sh` split?

It mixed two jobs: preparing the environment (once) and building and deploying the app (every release, the
pipeline's job). Now `local-env-up.sh` / `local-env-down.sh` only manage the environment, and building and deploying
happen only in the `Jenkinsfile`, as separate stages.

### Who runs the environment script?

The Jenkins job `kinobula-environment`, so the secrets come from Jenkins' credential store instead of `.env`
(Jenkins works on its own copy of the repository, which has no `.env`). You can also run it by hand; it then reads
`.env`.

### What does `local-env-up.sh` do, line by line?

1. `set -euo pipefail`: stop at the first failed command, unset variable or failed pipe.
2. Go to the project root, define the names (cluster, context, namespace, registry, port, registry image).
3. Check `docker`, `kind`, `kubectl` are installed.
4. Get the secret values (`DB_PASSWORD`, `JWT_SECRET`, `MAIL_USERNAME`, `MAIL_PASSWORD`, `MAIL_FROM`,
   `ADMIN_PASSWORD`) from the environment (Jenkins), or else from `.env`; stop if any is empty.
5. Registry: if `kind-registry` is not running, start it, or create it (`registry:3.1.4`, `localhost:5001`).
6. Cluster: if `kinobula` does not exist, remember your kubectl default, `kind create cluster`, restore the
   default. Turn off kind's automatic restart of the node and start it if it is stopped, wait until it is ready, and
   check that the fixed app port (9081) exists.
7. Inside the node, write the note that `localhost:5001` means `kind-registry:5000`; attach the registry to the
   `kind` network; store the standard "local registry" ConfigMap.
8. Create the namespace and the Secret, or update them if they exist (`--dry-run=client -o yaml | kubectl apply`).
9. Print "Local environment ready".

Every step checks first and only creates what is missing; every kubectl call names the kind context.

### Will a real CI/CD pipeline run these scripts?

Not `local-env-up.sh`/`local-env-down.sh`: in the cloud, environments are created once (Terraform or a platform
team), images go to a real registry, secrets come from a vault and deploys have approvals. `e2e-env.sh` does carry
over: a CI runner with Docker creates the throwaway cluster the same way (see "Where will this run in the cloud?").
What local runs and pipelines share is the Maven build and tests, the Dockerfile, the Helm chart and the values
files.

---

## Jenkins

### Can Jenkins on my Mac do CI and CD? Will it start its own Ubuntu?

Yes, both. It runs steps directly on your Mac unless told otherwise, so build and test run inside a fresh Linux
Java 21 container (`deploy/jenkins/maven-in-container.sh`): Linux like the servers (a Linux-only bug was caught this
way), Java 21 (Jenkins only sees the Mac's default Java 17), clean on every run. Deploy steps run on the Mac because
they need the kind cluster.

### Does Jenkins have a registry to store images?

No; Jenkins runs steps and can keep files (the jar, test reports). Images go to the local registry container, which
behaves like Artifactory or ghcr.io (push, then pull by name and tag); switching later changes one address.

### Can the pipeline be started manually instead of on every commit?

Yes: the jobs have no build triggers, so they run only on "Build Now" / "Build with Parameters".

### What is `maven-in-container.sh` for?

It runs `./mvnw` in the Linux Java 21 container with the Maven cache and Testcontainers access to Docker. It is used
by the build, end-to-end and smoke-test stages, so those settings exist once. For the end-to-end tests it joins the
`kind` Docker network (`MAVEN_NETWORK`), to reach the throwaway cluster, and is capped at 1 GB (`MAVEN_MEMORY`).
(The Docker Pipeline plugin is the Jenkins-native alternative, but it needs a new plugin and does not fit the
smoke-test stage.)

**Question:** "Why does it need the `kind` network?" The throwaway cluster publishes no port on the Mac, so a
container on the same Docker network reaches it directly at `http://kinobula-e2e-<build>-control-plane:30081` (the app)
and `:30825` (Mailpit's API, for the verification emails).
Alternatives not taken: a second fixed port would mean recreating the local cluster and allow one run at a time;
`kubectl port-forward` is meant for debugging and can drop during a long run; running the tests as a pod in the
cluster needs a test image or Job to maintain. In the cloud this goes away: the CI runner reaches the cluster over
its own network.

### Why does Jenkins need a container to run Maven at all?

Jenkins only runs the commands in the Jenkinsfile; it brings no Java or Maven for the code. Something has to
provide them: Java installed on the Mac, a JDK registered in Jenkins' tool settings, or a container. A container
is the usual choice: the build always gets exactly Linux and Java 21, whatever the Mac has, like a cloud runner.
GitHub Actions (`image:`) and Jenkins' `agent { docker … }` start such a container without showing it;
`maven-in-container.sh` does the same with a visible `docker run`.

### Where does the build container run?

In Docker Desktop on your Mac. Jenkins itself runs directly on macOS; containers cannot, so Docker Desktop keeps a
hidden Linux virtual machine, and every container lives there: the build container, Testcontainers' MySQL and
Mailpit, `mysql_db`, the registry and both kind clusters. The script shares the Jenkins workspace with the
container, so `target/` (jar, test reports) stays behind for the next stages; the container itself is removed
(`--rm`). Each Maven stage gets its own new container.

### Which tests run in the build container?

| Tests | Test code | The app | Database and mail |
|---|---|---|---|
| Unit | build container | none (classes with mocks) | none |
| Integration | build container | the same Java process in the build container | MySQL and Mailpit containers from Testcontainers, next to it (through the Docker socket) |
| End-to-end | build container on the `kind` network | the throwaway cluster | its MySQL and Mailpit pods |
| Smoke | build container | the local cluster, `host.docker.internal:9081` | `mysql_db` and Mailjet |

### Which Java runs what?

Jenkins' own Java 21 (Homebrew) runs only Jenkins. The build container's JDK 21 compiles and tests the code and runs
the e2e tests. The app image's JRE 21 (from the Dockerfile) runs the app in the cluster.

### Why two pipelines, and why `environment.Jenkinsfile`?

Each Jenkins job reads one pipeline file. Two jobs with different purposes: `Jenkinsfile` releases the app often;
`deploy/jenkins/environment.Jenkinsfile` creates or removes the environment rarely, with the secrets from Jenkins
credentials. Keeping them apart means a release cannot change the infrastructure, like the infrastructure and
application pipelines in companies.

### Do the two pipelines need YAML files?

No. Jenkins pipelines are Jenkinsfiles (Jenkins' pipeline language, based on Groovy). GitHub Actions' `ci.yml` was
removed when Jenkins took over.

### Why was Jenkins upgraded?

*2026-12-22.* Jenkins 2.452.3 was about two and a half years old and no longer got security fixes (only the current
long-term-support line does), and its 92 plugins could no longer be updated. It runs code and holds the secrets, so
it was upgraded to the current LTS (2.580.3, with a Java 21 patch update), after a backup of `~/.jenkins` and the old
program; then the plugins were updated and both pipelines run once. Jobs, credentials, settings and the repository
did not change.

### Jenkins asks for a username and password.

That is your own Jenkins login (username `saurabhsingh`). Passwords are stored only as hashes. If forgotten,
Jenkins' documented recovery: stop Jenkins, back up `~/.jenkins/config.xml`, set `useSecurity` to `false`, start
Jenkins, set a new password and turn security back on in Manage Jenkins.

### How do I create a pipeline job?

New Item → name → Pipeline → OK. Under *Pipeline*: Definition *Pipeline script from SCM*, SCM *Git*, the repository
URL, branch `*/main`, Script Path (`Jenkinsfile` or `deploy/jenkins/environment.Jenkinsfile`). No build triggers.
The first "Build Now" reads the Jenkinsfile; afterwards the button is "Build with Parameters".

### Do I start MySQL myself?

Yes, from the project folder: `docker compose up -d mysql` (only the `mysql` service; the compose `app` service
stays off). No container restarts by itself, so run it again after a Mac or Docker restart. The app pod cannot
start without MySQL: it restarts in a loop (CrashLoopBackOff) until MySQL is back.

---

## The earlier GitHub Actions CI (replaced by Jenkins)

### How did GitHub know to start the pipeline?

GitHub Actions reads `.github/workflows/*.yml` on every push; the `on:` section (push to `main`, pull requests)
decides whether a run starts. Each job ran on a fresh GitHub machine, in the order the file defined.

### What were the long characters in `uses: docker/build-push-action@c3c9e26…`?

`uses:` runs a ready-made tool published as a GitHub repository (here Docker's image-building tool). The long string
is the exact commit of that tool's code, a fingerprint that cannot be moved (tags can, and that was exploited in
2025). The `# v7.4.0` comment is the human-readable version. Our own commit (the image tag) was read automatically
from `GITHUB_SHA`.

### What did `checkout` and `download-artifact` do, and where was the jar used?

`checkout` downloaded our code onto the fresh machine; `download-artifact` fetched the tested jar from the test job.
`build-push-action` built from `./Dockerfile` by default, whose `COPY target/*.jar app.jar` put the jar into the image.

### Did the pipeline use the Dockerfile or docker compose?

The Dockerfile (and `.dockerignore`). Testcontainers started its own MySQL for the tests; compose was not used.

### Why did the first CI run fail?

A real Linux-only bug: Linux clocks have nanoseconds, MySQL stores microseconds, so a time returned by the API
differed from the same time read back later. macOS clocks tick in microseconds, which hid it. Fix: the app's `Clock`
ticks in microseconds.

### What is Dependabot, and why is it not used?

GitHub's robot that opens pull requests when pinned versions (actions, Maven dependencies, the Docker base image)
have updates. Not added: the CI platform may change; Renovate works on GitHub, GitLab and Azure DevOps if needed later.

---

## End-to-end tests

### Why do we need end-to-end tests at all? Are they regression tests?

The unit and integration tests check the code inside a test program. Only the e2e tests start the real app (the
real jar and image, configuration from environment variables, Flyway, the network) and use it like a customer and an
admin, over HTTP. When the suite was created (2026-12-17) it found problems the other tests had missed: a confusing
error for a missing database setting, and Docker quietly running MySQL 26.10 instead of the tested 8.4. Yes, they
are regression tests, for the running app ("regression" says why a test runs, "end-to-end" how much it covers). They
live in git (`src/test/java/.../e2e`), so they cannot get lost like one-off scripts, and the pipeline runs them on
every build.

### What is a throwaway environment, and is it standard?

For each run: create a fresh environment (a kind cluster with an empty MySQL and Mailpit), put the new version in,
run the tests, and delete the whole thing with all its data, passed or failed. The next run starts empty again.
Like trying a recipe in a temporary test kitchen instead of the restaurant's open kitchen. It is standard: review
apps per pull request (GitLab, Heroku, Argo CD), kind inside CI (used by Kubernetes itself and Helm's chart
testing), or a namespace per run in a shared non-prod cluster. Its limits: outside services must be faked (Mailpit
for Mailjet), every run starts with an empty database, and shared environments are still needed for manual testing.
The real connections are checked by the smoke tests after each deploy.

### Should the e2e step be in the same pipeline as the deploy to dev?

Yes, but **before** dev, not on it: build → image → e2e on temporary infrastructure → deploy to dev → smoke. A broken
build then stops before dev, and dev only gets passing builds. One pipeline with stages fits now; in the cloud the
usual split is CI per pull request (build, tests, image, e2e, never deploys) and CD after a merge (promote the same
tested image through dev, UAT and prod with smoke tests after each).

### Why a throwaway cluster and not a namespace per run?

*2026-12-28.* A namespace per run next to the local app, in the existing cluster, was considered and first chosen:
lighter and faster on one Mac (no second Kubernetes), and what teams in the cloud often do. The trade-off: it shares
the node and cluster-wide settings with the local app, and a runaway run could take its CPU and memory. **Decision:**
the throwaway cluster, "I want to keep the e2e setup different than dev": full isolation, nothing shared with the
local cluster, at the cost of about 0.7 GB more memory and a minute to create the cluster.

### Why not stop the local cluster during a run to save memory?

Asked when Docker's memory was short. Deleting it means recreating cluster, registry and Secret on every run
(minutes, and more places to fail), leaves the local app down for the whole run (even when e2e fails, the opposite of
the gate's purpose), and would not carry over to the cloud. Pausing the container instead is a workaround kind does not
officially support. So Docker Desktop got more memory (6 GB, the most this Mac can give) and the e2e pods got small
limits.

### Why do the end-to-end tests run in a throwaway cluster and not against the local cluster?

Against the local cluster they tested a version that was already deployed, and every run left test users,
bookings and cancelled shows in its database. Now they run before the deploy, in a kind cluster made for the build
with its own empty MySQL and a Mailpit, and only a green run reaches the local cluster. The local database gets no
test data, and a broken build never gets deployed. It is the usual setup: tests run in an environment of their own,
and dev, UAT and prod only get a short smoke test after each deploy.

### What happens in the "End-to-end tests" stage?

`deploy/scripts/e2e-env.sh up kinobula-e2e-<build number> <image>`: a new kind cluster (same Kubernetes version as the
local one, no port on the Mac), the image loaded straight into its node, random secrets, MySQL and Mailpit
(`deploy/e2e/`), and the app from the same chart with `values-e2e.yaml`, which creates the tests' admin at startup.
Then the full suite runs from the build container on the `kind` network. Afterwards, also when the tests fail or
the build is aborted, Jenkins keeps the test report and `e2e-logs.txt` (the pods, the logs of the app, MySQL and
Mailpit, and for a container that restarted, why and its log before the restart) and deletes the cluster. A cluster left by a killed run is deleted at the start of the next one.

### Where does the tests' admin come from?

The app creates it at startup, before it reports itself ready: `ADMIN_EMAIL` (values file) names the account and
`ADMIN_PASSWORD` (Secret) is its first password. In the throwaway cluster that is the tests' known password; locally
it is the Jenkins credential `kinobula-admin-password`, which the Smoke test stage also passes to the tests.
`ADMIN_PASSWORD` is used only when the account does not exist yet, so a later password change or reset stays. Before,
the pipeline registered the account over HTTP and restarted the app to promote it, in three places.

### Why does the first stage check that `openssl` is installed?

`e2e-env.sh` makes the throwaway cluster's secrets with it: `openssl rand -hex 24` for the MySQL root and app
database passwords, `openssl rand -base64 96` for the JWT secret (HS512 needs a long key). The cluster is new every
run, so nobody has stored passwords for it, and nothing secret is kept in git. Checking at the start fails in a
second with a clear message, instead of minutes later with a half-created cluster. macOS ships `openssl`; the check
matters on a fresh agent or a slim Linux machine.

### What is the difference between the end-to-end tests and the smoke tests?

The end-to-end suite checks the image: every feature, including writes, in an environment where writing does not
matter. The smoke tests (`SmokeE2E`, `-Dgroups=smoke`) check a deployment: health, the admin's login, security and
the movie and seat-map reads in the environment that was just deployed, with its own settings, secrets and data.
They create nothing, so the same tests can later check UAT and prod.

**Question:** "Why smoke tests at all, when we have unit, integration and e2e tests? Is it standard?" The other tests
check the image in a test environment; only the smoke tests check the environment that was just deployed: its
secrets (login works), its admin, its database and network. Without them the pipeline could say "green" while dev is
broken. A short check after each deploy is standard (deployment verification), and essential in prod, where the full
suite cannot run because it writes data. It stays small: one class, five tests, a few seconds. Kept (decided).

### Why does the throwaway cluster use Mailpit and not Mailjet?

So tests never send real emails or use the Mailjet quota. Mailpit accepts every email and delivers none. It has no
login and no encryption, so `values-e2e.yaml` sets `MAIL_SMTP_AUTH` and `MAIL_SMTP_STARTTLS` to `false`; everywhere
else they stay `true`. (That is what "make the mail security configurable" meant: before, login and encryption were
always on in `application.yml`; now they are settings that default to on, and only the throwaway cluster turns them
off.)

### How do the end-to-end tests log in, when a new user must confirm their email first?

Like a real user: each test user registers, the tests read the verification email from the throwaway cluster's
Mailpit through its API (`-De2e.mailpitUrl`), send the key from its link to `POST /auth/email-verification/confirm`,
and then log in. So every run tests the real flow, including that the email is sent. For that, Mailpit's Service in
`deploy/e2e/mailpit.yaml` is a NodePort (30825), reachable like the app only from containers on the `kind` network,
and the Jenkinsfile passes its address. The smoke tests need none of this: they only log in as the admin, who is
verified at startup. The standard ways considered (2026-12-29): read a test mail server (chosen), or verify through
a real admin feature; never a test-only endpoint that hands out keys. The integration tests, which run inside the
build, mark their users verified in the database instead, and test the email flow in their own class.

### How much memory does it need?

A run peaked at about 3.8 GB with the local cluster running next to it: a second Kubernetes node (~0.7 GB), the app
(768 Mi limit), MySQL (512 Mi limit, a small buffer pool), Mailpit (64 Mi) and the build container (1 GB). Docker
Desktop needs 6 GB of memory. When the Mac itself is short of memory, every step gets slower, but the run still
passes.

### How do I run it by hand?

See "End-to-end tests" in the README: `e2e-env.sh up`, the tests with `MAVEN_NETWORK=kind`, `e2e-env.sh down`.
Names must start with `kinobula-e2e-`, so the script can never touch the local cluster, and kubectl and helm use a
kubeconfig of their own, so your current context does not change.

### Where will this run in the cloud?

The same scripts run on the CI runner's machine (e.g. a GitHub Actions or GitLab runner VM with Docker): it creates
the kind cluster, tests and deletes it, then the image is pushed to the cloud registry and promoted through dev, UAT
and prod, each followed by the smoke tests.

---

## The cloud

### What would moving to the cloud involve, and which provider?

Steps: an account with a budget alert; a cluster (dev and UAT as namespaces); managed MySQL (8.4); a registry;
an ingress or gateway with a domain and HTTPS; secrets in a vault; the real values in `values-*.yaml`; CD with
approvals before UAT and prod; logs, metrics, backups; ideally all of it as Terraform. Cheapest and simplest:
DigitalOcean (free control plane, flat prices). Closest to an enterprise setup with Azure DevOps: Azure (AKS Free
tier control plane, MySQL 8.4 generally available, Key Vault). AWS costs most for a small setup (control-plane fee).

### Can GitHub deploy to my local Docker?

GitHub's machines cannot reach a laptop. Options: a self-hosted runner on the Mac (risky with a public repository),
Argo CD inside the cluster (pull-based GitOps), or Jenkins on the Mac, which is what we use.

---

## Reaching the app (ports)

### Which ports does a request from Postman go through?

Four "doors", each passing the request on to the next:

| Door | Port | Where | Set by |
|---|---|---|---|
| 1. Your Mac | 9081 | on your Mac, only reachable from your Mac (`127.0.0.1`) | `deploy/kind/cluster.yaml` |
| 2. The cluster | 30081 | on the kind node container | `values-local.yaml` (NodePort) |
| 3. The Service | 80 | inside Kubernetes: the app's fixed address | the chart (`values.yaml`) |
| 4. The app | 8080 | in the app's container, where Spring Boot listens | the app / the Deployment |

```
Postman → localhost:9081 (Mac) → 30081 (cluster) → 80 (Service) → 8080 (pod, Spring Boot)
```

The answer travels back the same way. The Service always picks a pod that is ready, so during a deploy traffic
moves from the old pod to the new one and `localhost:9081` keeps working.

### How is the Mac's port mapped to the cluster?

The cluster is a Docker container. When kind creates it, `extraPortMappings` in `deploy/kind/cluster.yaml` publishes
the container's port 30081 on the Mac as `127.0.0.1:9081` (like `docker run -p 127.0.0.1:9081:30081`). This only
applies when the cluster is created, which is why an older cluster had to be recreated.

### How is the Service's port connected to the cluster's port?

In the Service itself. Locally the chart creates:

```yaml
kind: Service
spec:
  type: NodePort                                   # also open a port on the cluster's node
  selector:
    app.kubernetes.io/name: kinobula           # send traffic to the app's pods
  ports:
    - nodePort: 30081                              # port on the node (values-local.yaml)
      port: 80                                     # the Service's own port (values.yaml)
      targetPort: http                             # the pod's port named "http" = 8080 (Deployment)
```

Kubernetes keeps a live list of the ready pods matching the selector. On every node, kube-proxy turns the Service
into forwarding rules: anything arriving at the node on 30081, or at the Service on 80, goes to a ready pod on 8080.
So 30081 and 80 are two entrances to the same Service. `kubectl --context kind-kinobula -n kinobula-local
get service kinobula` shows `80:30081/TCP`. NodePorts must be in 30000-32767 (the schema checks it).

### Can other computers reach the app?

No. Port 9081 listens only on `127.0.0.1`, so only your own Mac (Postman, a browser, curl) can call it. That is on
purpose: a private local environment with test accounts and no HTTPS. Reaching the app from other machines or the
internet is what a cloud dev, UAT or prod environment (Ingress, real hostname, HTTPS) is for.

### Are we using an Ingress?

Not locally (`ingress.enabled: false`): the kind port mapping plus a NodePort Service is enough to reach one app from
your own Mac. UAT and prod use a ClusterIP Service behind an Ingress, which adds a real hostname and HTTPS and needs
an ingress or gateway controller installed in the cluster.

### What does Postman get while MySQL is down?

First **503** ("The service is temporarily unavailable. Please try again shortly."), after up to 5 seconds (the
connection timeout). After about 10 seconds the readiness check has failed twice and Kubernetes takes the pod out of
the Service: with no ready pod left, `localhost:9081` refuses the connection. Once MySQL is back, readiness passes
and the app answers again. With an Ingress (UAT, prod) the ingress controller answers 503 itself when no pod is
ready; with several pods, only the unready ones stop getting traffic.

### Why does the app stay reachable after the pipeline finishes?

The app keeps running in the cluster after every deploy; only a way in is needed. kind maps `127.0.0.1:9081` on
your Mac to port 30081 of the cluster node (`deploy/kind/cluster.yaml`, set when the cluster is created), and locally
the Service is a NodePort on 30081 (`values-local.yaml`). Earlier the smoke test used a `kubectl port-forward`
tunnel, which Jenkins closed at the end of the run, so the app was running but unreachable. UAT and prod keep a
ClusterIP Service behind their Ingress.

## API documentation

### Where is it, and why not in prod?

Swagger UI at `http://localhost:9081/swagger-ui.html` (the spec at `/v3/api-docs`), on the local cluster, in the e2e
cluster and in UAT: `API_DOCS_ENABLED: "true"` in their values files. Prod inherits `"false"` from `values.yaml`, so
the addresses answer 404 there: nobody outside needs it, and an environment that forgets the setting stays closed.

## CORS (calling the API from a website)

### What is CORS, and why is it switched on?

A browser lets a web page read answers only from the address the page came from, unless the other address allows
it. That stops a bad website in one tab from using your login on another site. The front end (e.g. Angular on
`http://localhost:4200`) and the API (`http://localhost:9081`) are two addresses to the browser, so the API says which
pages may use it: `CORS_ALLOWED_ORIGINS` (locally `http://localhost:4200,http://localhost:5173`; none by default).
Before a call, the browser asks with an `OPTIONS` request (no token needed); pages from other addresses get 403.

It is not access control for the API: Postman, curl and other servers are never affected, and the login still
protects every call. When the front end is served from the same address as the API (e.g. `kinobula.com` and
`kinobula.com/api`), browsers never ask and the setting stays empty.

## Emails

### Where do the app's emails go?

Through Mailjet's SMTP server (`MAIL_HOST`/`MAIL_PORT` in the ConfigMap), logged in with the API key and secret key
(`MAIL_USERNAME`/`MAIL_PASSWORD`), from the sender verified at Mailjet (`MAIL_FROM`). The three come from Jenkins
credentials into the `kinobula` Secret (`local-env-up.sh`; by hand, from `.env`), so the public repository has no
login and no personal address. The app sends three emails: the verification link after registration, the password
reset link, and the notice that an account was deleted. The automated tests never send real emails: the integration tests use a throwaway Mailpit container, and
the e2e tests the throwaway cluster's Mailpit. So registering on the local cluster sends a real verification email,
while a pipeline run sends none.

### How does a password reset email work?

`POST /api/v1/auth/password-reset` saves the link (only a hash of its key) and answers 202 at once. After the change
is committed, a background thread sends the email **to** the user's own address **from** `MAIL_FROM`. Sending in the
background keeps the answer equally fast for unknown addresses (no email), so accounts cannot be discovered by timing,
and a mail outage does not fail the request: it is logged as an error, without the link. Until there is a front end,
the link (`RESET_LINK_URL`) points to the API's check; set the new password with
`POST /api/v1/auth/password-reset/confirm`.

### Why do the emails land in spam?

The sender is a Gmail address sent through Mailjet's servers: that fails Gmail's sender checks (DMARC). Fine for local
testing; for real users send from your own domain (e.g. `no-reply@kinobula.com`) with the DNS records Mailjet gives
you. Only `MAIL_FROM` changes.

## Testing endpoints

### How do I test an endpoint from Postman?

After a deploy the app is always at `http://localhost:9081` (no tunnel needed), e.g. `GET /api/v1/movies`. Log in with `POST /api/v1/auth/login` (the e2e
admin: `e2e-admin@kinobula.local` / `E2e-admin-password1`, a test account for this local environment), copy
`access_token`, and use it as a *Bearer Token* in the Authorization tab. A Postman post-response script can save
it: `pm.environment.set("token", pm.response.json().access_token);`.
