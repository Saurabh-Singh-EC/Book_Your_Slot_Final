# Kinobula

A REST API for booking movie tickets at a cinema. Customers browse what's showing, pick their seats and book
them; admins manage movies, screens and shows, and can cancel a show, which cancels its bookings and notifies
the customers.

Built with Spring Boot 4.2, Java 21, Spring Security (JWT), JPA/Hibernate and MySQL.

Why it is built the way it is: [docs/design-decisions.md](docs/design-decisions.md) (the app) and
[docs/cicd-faq.md](docs/cicd-faq.md) and [docs/deployment-notes.md](docs/deployment-notes.md) (deployment and CI/CD).

## Contents

- [Features](#features)
- [Getting started](#getting-started)
- [First steps: create an admin and a show](#first-steps-create-an-admin-and-a-show)
- [API](#api)
- [Business rules](#business-rules)
- [Tests](#tests)
- [Code style](#code-style)
- [Configuration](#configuration)
- [Health checks and shutdown](#health-checks-and-shutdown)
- [Database migrations](#database-migrations)
- [CI/CD with Jenkins](#cicd-with-jenkins)
- [Deployment](#deployment)
- [Project structure](#project-structure)
- [Known limitations](#known-limitations)
- [License](#license)

## Features

- **Accounts**: register, log in (JWT access and refresh tokens), profile, change password, forgotten-password
  reset link. Changing a password signs out every existing session.
- **Browsing** (no login needed): movies now showing, a movie's upcoming shows, a show's seat map.
- **Booking**: choose up to 10 seats per booking, all or nothing; cancel up to 12 hours before the show.
  Concurrent bookings are safe: two people can never get the same seat, and booking different seats of the same
  show never makes anyone wait.
- **Admin**: create movies, screens (with their seat layout) and shows; list upcoming shows with booked-seat
  counts; cancel a show.
- **Notifications**: when the cinema cancels a show, each affected customer gets an in-app notification.

## Getting started

### Prerequisites

- Java 21 (JDK), for building and testing. Maven uses the Java your terminal points to; check with `java -version`.
  On macOS, with several JDKs installed: `export JAVA_HOME=$(/usr/libexec/java_home -v 21)` (add it to `~/.zshrc`
  to keep it). The Docker image brings its own Java 21 runtime.
- Docker (for MySQL, for running the whole app in containers, and for the tests)

The Maven wrapper (`./mvnw`) is included, so Maven does not need to be installed.

### 1. Configure secrets

Copy the example file and fill it in. `.env` is git-ignored: never commit it.

```bash
cp .env.example .env
```

| Variable | Required | What it is |
|---|---|---|
| `JWT_SECRET` | yes | Key that signs login tokens, at least 64 bytes. Generate: `openssl rand -base64 64` |
| `MYSQL_PASSWORD` | yes | Password of the app's database user. Generate: `openssl rand -hex 24` |
| `MYSQL_ROOT_PASSWORD` | yes | MySQL root password. Generate: `openssl rand -hex 24` |
| `ADMIN_EMAIL` | no | The account to make admin at startup (see [First steps](#first-steps-create-an-admin-and-a-show)) |
| `ADMIN_PASSWORD` | no | With `ADMIN_EMAIL`: creates that account at startup when it does not exist yet (12–72 characters) |
| `MAIL_USERNAME`, `MAIL_PASSWORD` | yes | Mailjet SMTP login: the API key and the secret key from your Mailjet account |
| `MAIL_FROM` | yes | Sender of the app's emails, verified at Mailjet, in quotes: `"Kinobula <you@example.com>"`; an invalid address stops the app at startup |

### 2a. Run everything in Docker

```bash
./mvnw package -DskipTests      # builds the jar; the image packages it
docker compose up -d --build
```

The API is at **http://localhost:9080** and MySQL at `localhost:3306`. Data is kept in the `mysql_data` volume
across restarts. No container restarts by itself: after a Docker or Mac restart, run the command again. Stop with
`docker compose down` (add `-v` to also delete the data).

MySQL is pinned to 8.4 and the app's database user is `kinobula`. A `mysql_data` volume created by an earlier
version of this project does not match (it may come from a newer MySQL, which 8.4 cannot open, and MySQL creates
its user only when a volume is new); recreate it once with `docker compose down -v`.

The image only packages the jar that Maven built (in a pipeline: after the tests passed, so the image holds exactly
the tested jar). It holds only a Java runtime and the app, and runs as a non-root user.

### 2b. Or run the app with Maven, MySQL in Docker

```bash
docker compose up -d mysql
set -a; source .env; set +a
SPRING_PROFILES_ACTIVE=local DB_USERNAME=kinobula DB_PASSWORD=$MYSQL_PASSWORD ./mvnw spring-boot:run
```

The API is at **http://localhost:8080**. If that port is taken, add `SERVER_PORT=8081` (or any free port) in front
of `./mvnw`.

Both ways use the `local` profile (SQL and security debug logging). At startup Flyway creates or updates the
database tables (see [Database migrations](#database-migrations)).

> A database created by a version before migrations were added does not match; recreate it once with
> `docker compose down -v`.

### 2c. Or run it on a local Kubernetes cluster

See [Deployment](#deployment): the same Helm chart as UAT and prod, on a kind cluster on your machine.

## API documentation (Swagger UI)

Every endpoint, with what to send and what comes back, generated from the code, so it is always current:

| Running with | Swagger UI | OpenAPI spec (JSON) |
|---|---|---|
| docker compose | http://localhost:9080/swagger-ui.html | http://localhost:9080/v3/api-docs |
| Maven | http://localhost:8080/swagger-ui.html | http://localhost:8080/v3/api-docs |
| local cluster | http://localhost:9081/swagger-ui.html | http://localhost:9081/v3/api-docs |

**Try it out** calls the endpoint for real. For an endpoint with a lock, log in first (`POST /api/v1/auth/login`),
copy `access_token`, click **Authorize** and paste it. The spec is what the front end (a separate project) is built
against; its client generator can read it from the URL. It is on locally, in the e2e cluster and in UAT, and off in
prod (`API_DOCS_ENABLED`, see [Configuration](#configuration)), where these addresses answer 404.

## First steps: create an admin and a show

The app starts with an empty catalogue: movies, screens and shows are created by an admin. The examples use the
Docker port 9080; use 8080 if you run with Maven.

**1. Set the admin's email and first password** in `.env`, then start the app (`docker compose up -d` recreates
the app container with the new settings):

```bash
ADMIN_EMAIL=admin@example.com
ADMIN_PASSWORD=Choose-a-password1
```

At startup the app creates that account as an admin; the log shows `Created the admin account admin@example.com`.
`ADMIN_PASSWORD` is only the first password: change it later like any user (`POST /api/v1/users/me/password`, or a
password reset); the app never changes an existing account's password. An account that already registered becomes
admin with `ADMIN_EMAIL` alone.

**2. Log in** and copy `access_token` from the response:

```bash
curl -X POST http://localhost:9080/api/v1/auth/login -H 'Content-Type: application/json' \
  -d '{"email":"admin@example.com","password":"Choose-a-password1"}'
```

**3. Create a movie, a screen and a show**, using the ids from each response:

```bash
TOKEN=<access_token>

curl -X POST http://localhost:9080/api/v1/admin/movies -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"title":"Orbit of Echoes","durationMinutes":148,"language":"English","certificate":"UA"}'

curl -X POST http://localhost:9080/api/v1/admin/screens -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"name":"Screen 1","rows":5,"seatsPerRow":8}'

curl -X POST http://localhost:9080/api/v1/admin/showtimes -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"movieId":1,"screenId":1,"startTime":"2030-01-15T18:00:00","price":"250.00"}'
```

The show is bookable straight away: `GET /api/v1/movies` lists the movie, and `GET /api/v1/showtimes/{id}/seats`
shows its seat map with the seat ids a customer books with.

**4. A customer account** can log in only after confirming its email address. Register, then open the email
"Confirm your email address for Kinobula" (sent through Mailjet, valid 24 hours) and send the key from its link
(`…/verify-email?key=<key>`). The link points to the front end's page, which does this; until it exists, send it by
hand:

```bash
curl -X POST http://localhost:9080/api/v1/auth/register -H 'Content-Type: application/json' \
  -d '{"firstName":"Ada","lastName":"Lovelace","email":"ada@example.com","password":"Choose-a-password1","address":"1 Main Street"}'
curl -X POST http://localhost:9080/api/v1/auth/email-verification/confirm -H 'Content-Type: application/json' \
  -d '{"key":"<key>"}'
```

Logging in before that answers 403. A lost or expired link: `POST /api/v1/auth/email-verification/resend` with
`{"email":"ada@example.com"}` sends a new one (at most every 2 minutes). An account still not verified 7 days after
its last verification email is removed (daily at 3:00), and the address can register again. The admin from
`ADMIN_EMAIL` and accounts from before email verification are already verified.

## API

A success returns the data itself, and the HTTP status says what happened: `200` (here it is), `201` (created; the
new item), `202` (accepted, e.g. a reset link is on its way) or `204` (done, nothing to return). A single item is an
object, a list comes in pages (see below), and a few responses combine things (login, a movie with its shows,
notifications with the unread count):

```json
POST /api/v1/bookings  →  201
{ "id": 5, "movieTitle": "Orbit of Echoes", "status": "CONFIRMED", "seats": ["A1", "A2"], … }

GET /api/v1/movies?page=0&size=20  →  200
{ "content": [ { "id": 1, "title": "Orbit of Echoes", … } ],
  "page": { "size": 20, "number": 0, "totalElements": 57, "totalPages": 3 } }

POST /api/v1/auth/login  →  200
{ "access_token": "…", "refresh_token": "…", "user": { "email": "…", "roleName": "USER", … } }
```

An error is a standard RFC 9457 problem (`Content-Type: application/problem+json`); `detail` is a message meant for
the user:

```json
{
  "title": "Conflict",
  "status": 409,
  "detail": "Seat A2 is already booked. Please choose other seats."
}
```

A validation error also lists each field, so a form can show the message next to it:
`"errors": [{"field": "email", "message": "Invalid email. Please enter a valid email address"}]`.
Errors never contain stack traces or database details. When the database cannot be reached the answer is 503
("temporarily unavailable, try again shortly"), not 500: the request can succeed later.

**Authentication**: send `Authorization: Bearer <access_token>`. An access token is valid for 30 minutes; get a new
one with the refresh token from login (valid 5 days). After a password change, all earlier tokens are refused
with 401.

### Registration, email verification, login and password reset: `/api/v1/auth` (no login)

| Method | Path | Description |
|---|---|---|
| POST | `/register` | Create an account (201). Passwords: 12 to 72 characters, English letters, digits and special characters only (no spaces or accented letters), no other rules; the other fields at most 255. The account gets an email with a verification link (sent in the background); not verified within 7 days of the last one, it is removed |
| POST | `/email-verification/confirm` | Verify the email address: body `{"key": "..."}` from the link (valid 24 hours, single use), 204. Only a hash of the key is stored |
| POST | `/email-verification/resend` | A new verification link: body `{"email": "..."}`. 202 whether or not the email exists or is verified; at most one email every 2 minutes, and a new link replaces the old one |
| POST | `/login` | Returns `access_token`, `refresh_token` and the user |
| POST | `/refresh-token` | Body `{"refresh_token": "..."}`; returns a new `access_token` |
| POST | `/password-reset` | Forgotten password: body `{"email": "..."}`. 202 whether or not the email exists; an account gets an email with the link (sent in the background, never logged) |
| GET | `/password-reset/{key}` | Check a reset link (valid 30 minutes, single use): 204 if it can be used. Only a hash of the key is stored |
| POST | `/password-reset/confirm` | Set the new password: `key`, `newPassword`, `confirmNewPassword`. It also verifies the email address, as the link proved the inbox is the user's |

### My account: `/api/v1/users/me` (logged in)

| Method | Path | Description |
|---|---|---|
| GET | *(base path)* | The current user |
| PUT | *(base path)* | Change my name and address: `firstName`, `lastName`, `address` (all required). The email cannot be changed yet |
| POST | `/password` | Change password: `oldPassword`, `newPassword`, `confirmNewPassword` |
| DELETE | *(base path)* | Delete my account: `password`. Erases name, email and address at once, signs out everywhere and emails the old address "Your Kinobula account was deleted"; future bookings are cancelled, except within 12 hours of the show; past bookings stay, anonymous. Admins cannot delete their account (409) |

**Paged lists:** `?page=0&size=20` (page numbers start at 0; size 20 by default, at most 100). Each list has a fixed
order; there is no `sort` parameter. The answer carries the items in `content` and the totals in `page`.

### Browsing (no login)

| Method | Path | Description |
|---|---|---|
| GET | `/api/v1/movies` | Movies with at least one upcoming show, by title (paged) |
| GET | `/api/v1/movies/upcoming` | Movies not shown yet, with `opensOn`, the day of the first show; soonest first (paged) |
| GET | `/api/v1/movies/{movieId}` | A movie and its upcoming shows |
| GET | `/api/v1/showtimes?date=2026-12-31` | A day's programme: that day's movies, each with its shows not started yet |
| GET | `/api/v1/showtimes/{showtimeId}/seats` | Seat map: every seat, row by row, with `AVAILABLE` or `BOOKED` |

### Bookings: `/api/v1/bookings` (logged in)

| Method | Path | Description |
|---|---|---|
| POST | *(base path)* | Book seats: body `{"showtimeId": 3, "seatIds": [17, 18]}` (201) |
| GET | *(base path)* | My bookings, newest first (paged) |
| POST | `/{bookingId}/cancel` | Cancel one of my bookings (admins: any booking) |

### Notifications: `/api/v1/notifications` (logged in)

| Method | Path | Description |
|---|---|---|
| GET | *(base path)* | My notifications, newest first (paged, in `notifications`), with `unreadCount` of all of them |
| POST | `/{notificationId}/read` | Mark one as read |

### Admin: `/api/v1/admin` (admins only)

| Method | Path | Description |
|---|---|---|
| POST | `/movies` | `title`, `durationMinutes`, optional `description`, `language`, `certificate`, `posterUrl`, `bannerUrl` (201) |
| POST | `/screens` | `name`, `rows` (1–26), `seatsPerRow` (1–50); seats A1, A2, … are created (201) |
| GET | `/screens` | Screens with their layout |
| POST | `/showtimes` | `movieId`, `screenId`, `startTime`, `price` (201) |
| GET | `/showtimes` | Upcoming shows, scheduled or cancelled, with booked-seat counts, by start time (paged) |
| POST | `/showtimes/{showtimeId}/cancel` | Body `{"reason": "Projector failure"}` |

## Business rules

- A booking has 1 to 10 seats of one show, and is all or nothing: if any seat is taken, nothing is booked.
- Booking closes when the show starts. Customers can cancel until 12 hours before the start.
- A show cannot be edited: it either runs as scheduled or the cinema cancels it.
- Cancelling a show (any time before it starts) cancels all its bookings (`cancelledBy: CINEMA`, with the reason),
  frees the seats, notifies each customer, hides the show from browsing and frees its time slot on the screen.
- Two shows on the same screen cannot overlap; a show ends after the movie's duration.
- Times are the cinema's local times. Every rule compares them with the clock in the cinema's time zone
  (`CINEMA_TIME_ZONE`, default `Europe/Zurich`), whatever zone the server runs in.

## Tests

```bash
./mvnw test
```

Runs about 290 unit and integration tests. Docker must be running: the integration tests start a real MySQL 8.4
in a container (Testcontainers) and call the API through the full security and web stack. They include
concurrency tests that fire many bookings and cancellations at the same moment and check that the data stays
consistent.

### End-to-end tests

The end-to-end suite (`src/test/java/.../e2e`, classes named `*E2E`) calls a **running deployment** over HTTP,
exactly like a client. It checks what the tests above cannot: the real jar and Docker image, configuration from
environment variables, startup with Flyway, and the network. It is not part of `./mvnw test`.

```bash
./mvnw verify -Pe2e -De2e.baseUrl=https://dev.example.com -De2e.mailpitUrl=http://… \
                    -De2e.adminEmail=… -De2e.adminPassword=…   # default base URL: docker compose (http://localhost:9080)
```

A new user cannot log in before confirming their email address, so the tests that create users read the
verification email from the **Mailpit** that catches that deployment's emails (`e2e.mailpitUrl`) and follow its link.
Only the throwaway cluster below has one: docker compose and the local cluster send real emails through Mailjet, so
run only the smoke tests against them.

It needs an admin account on that deployment (default `e2e-admin@kinobula.local` /
`E2e-admin-password1`). The app creates it at startup when `ADMIN_EMAIL` and `ADMIN_PASSWORD` are set to those
values (for docker compose: in `.env`, then `docker compose up -d`).

Every run creates its own users, movies and screens with unique names and cancels the shows it scheduled, so it
can run repeatedly against an environment that already has data. Do not run it against production.

`SmokeE2E` is a read-only subset, a quick check after a deploy: health, the admin's login, and movies with their
shows and seat maps. It creates nothing, and needs the admin account to exist already.

```bash
./mvnw verify -Pe2e -Dgroups=smoke -De2e.baseUrl=http://localhost:9081   # smoke tests only
```

The pipeline runs the full suite in a **throwaway kind cluster** with its own empty MySQL and a Mailpit that catches
the emails, created for the run and deleted afterwards (`deploy/scripts/e2e-env.sh`, `values-e2e.yaml`). The same
by hand, with an image built on this machine (Docker needs about 6 GB of memory next to the local cluster):

```bash
./mvnw package -DskipTests && docker build -t localhost:5001/kinobula:test .
./deploy/scripts/e2e-env.sh up kinobula-e2e-mine localhost:5001/kinobula:test   # ~2 minutes
MAVEN_NETWORK=kind MAVEN_MEMORY=1g ./deploy/jenkins/maven-in-container.sh verify -Pe2e \
  -De2e.baseUrl=http://kinobula-e2e-mine-control-plane:30081 -De2e.mailpitUrl=http://kinobula-e2e-mine-control-plane:30825
./deploy/scripts/e2e-env.sh logs kinobula-e2e-mine   # pods and logs, when something failed
./deploy/scripts/e2e-env.sh down kinobula-e2e-mine
```

The cluster has no port on this machine: the tests reach the app (port 30081) and Mailpit's API (port 30825) from a
container on the `kind` Docker network. Names
must start with `kinobula-e2e-`, so the script cannot touch the local cluster.

## Code style

Java follows [palantir-java-format](https://github.com/palantir/palantir-java-format) (4-space indent, lines up to 120
characters), applied in the editor when a file is saved; the build does not check formatting. Existing files get
formatted as they are edited. Set up IntelliJ once:

1. Settings → Plugins: install **palantir-java-format**, then Settings → palantir-java-format: **Enable**.
2. Settings → Tools → Actions on Save: tick **Reformat code** and **Optimize imports**.

`.editorconfig` gives every editor the basics (indentation, final newline, no trailing spaces).

## Configuration

The same jar and image run in every environment. Everything that differs between environments is set with
environment variables, read by `src/main/resources/application.yml`:

| Variable | Required | Default | Meaning |
|---|---|---|---|
| `DB_URL` | yes | (none) | JDBC URL of the MySQL database |
| `DB_USERNAME`, `DB_PASSWORD` | yes | (none) | Database account |
| `JWT_SECRET` | yes | (none) | Signing key for tokens, at least 64 bytes |
| `ADMIN_EMAIL` | no | (none) | Account to make admin at startup |
| `ADMIN_PASSWORD` | no | (none) | A secret: creates the `ADMIN_EMAIL` account at startup when it does not exist yet; never changes an existing account's password |
| `MAIL_HOST`, `MAIL_PORT` | yes, no | (none), 587 | SMTP server for the app's emails (Mailjet: `in-v3.mailjet.com`); encrypted (STARTTLS) and with a login |
| `MAIL_SMTP_AUTH`, `MAIL_SMTP_STARTTLS` | no | true, true | SMTP login and encryption; only the throwaway e2e environment sets them to `false`, for its Mailpit |
| `MAIL_USERNAME`, `MAIL_PASSWORD`, `MAIL_FROM` | yes | (none) | SMTP login (Secret) and the sender address |
| `RESET_LINK_URL` | yes | (none) | Link in the reset email, with `{key}`: the front end's page, or the API's `/api/v1/auth/password-reset/{key}` until there is one |
| `VERIFICATION_LINK_URL` | yes | (none) | Link in the verification email, with `{key}`: the front end's page, which sends the key to `/api/v1/auth/email-verification/confirm`. Locally the future Angular page (`http://localhost:4200/verify-email?key={key}`); until it exists, confirm the key with Postman |
| `CORS_ALLOWED_ORIGINS` | no | (none) | Front-end addresses a browser may call the API from, comma-separated (e.g. `http://localhost:4200`); not needed when the front end is served from the same address |
| `API_DOCS_ENABLED` | no | false (true with the `local` profile) | `true` publishes the API documentation (`/swagger-ui.html`, `/v3/api-docs`): locally, in the e2e cluster and in UAT; never in prod |
| `CINEMA_TIME_ZONE` | no | Europe/Zurich | The cinema's time zone: show times are its local times, and booking and cancellation rules use its clock |
| `DB_POOL_SIZE` | no | 10 | Maximum database connections |
| `DB_CONNECTION_TIMEOUT` | no | 5000 | Milliseconds a request waits for a free database connection before failing |
| `DB_SOCKET_TIMEOUT` | no | 15000 | Milliseconds to wait for the database's answer before giving up (a frozen database) |
| `SERVER_PORT` | no | 8080 | HTTP port |
| `LOG_LEVEL`, `APP_LOG_LEVEL` | no | INFO | Log level of everything / of this app's own code |

Profiles only switch extra behaviour on; they never hold environment values:

| Profile | When | Adds |
|---|---|---|
| (none) | servers and clusters | nothing |
| `local` | laptop (`SPRING_PROFILES_ACTIVE=local`; docker compose sets it) | SQL and security debug logging; `DB_URL` defaults to `localhost:3306` |
| `test` | integration tests | Testcontainers database (a fresh one per run, built by the migrations), test JWT secret |

The app refuses to start if a required variable is missing; Spring Boot's startup error names it. How the settings are supplied per environment
(Kubernetes ConfigMaps and Secrets via Helm) is described in [docs/deployment-notes.md](docs/deployment-notes.md).

## Health checks and shutdown

| Endpoint | Answers | Used for |
|---|---|---|
| `GET /actuator/health/liveness` | `UP` while the app is running | Kubernetes restarts the app when this fails |
| `GET /actuator/health/readiness` | `UP` while the app can serve requests, including reaching the database | Kubernetes sends traffic only while this is `UP` |
| `GET /actuator/health` | overall status | quick manual check |

They need no token and return only the status (`{"status":"UP"}`, or `DOWN` with HTTP 503), never details about
the database or server. No other Actuator endpoint is exposed. A database outage makes readiness `DOWN` but not
liveness, so the app is taken out of traffic instead of being restarted, and comes back by itself.

On stop (for example `docker stop`, or Kubernetes replacing a pod), the app stops accepting new requests and gives
the ones already running up to 20 seconds to finish (`server.shutdown: graceful`).

## Database migrations

The schema is owned by [Flyway](https://documentation.red-gate.com/flyway). Every change is a numbered SQL file in
`src/main/resources/db/migration`:

| File | Contents |
|---|---|
| `V1__create_schema.sql` | all tables, keys and indexes |
| `V2__seed_roles.sql` | the `ADMIN` and `USER` roles (replaced by V4) |
| `V3__hash_password_reset_keys.sql` | reset links keep only a SHA-256 hash of their key |
| `V4__role_column_on_user.sql` | each user's role becomes a column of the user; the permissions of each role are defined in code (`Role`) |
| `V5__long_user_ids_and_required_user_fields.sql` | user ids become BIGINT like every other id; a user's names, email, password and address are required |
| `V6__email_verification.sql` | when each account's email was verified (accounts that existed before count as verified), and the verification links (only a hash of their key) |
| `V7__one_email_verification_link_per_user.sql` | at most one verification link per user (a unique key; older duplicates removed) |
| `V8__index_reset_password_email.sql` | an index on the reset links' email, so replacing or deleting one email's links does not read the whole table |
| `V9__account_deletion.sql` | when an account was deleted (its personal data is overwritten then) |
| `V10__user_version.sql` | a version number on each user, so a save from an outdated copy fails (409) instead of overwriting newer changes, such as a deletion |

At startup Flyway applies, in order, the files the database has not had yet, and records them in the
`flyway_schema_history` table. Hibernate then only checks that the entities match the tables
(`ddl-auto: validate`) and stops the app if they do not; it never changes the schema itself. The tests build
their database with the same files.

To change the schema, add the next file, e.g. `V3__add_ticket_price.sql`, and change the entity to match.

- Never edit a migration that has already run anywhere: Flyway refuses to start when an applied file's checksum
  changes. Fix mistakes with a new migration.
- Keep one logical change per file: MySQL cannot roll back schema statements, so a failure part-way leaves the
  earlier statements applied.
- Keep changes backward compatible with the running version (add, migrate data, and drop only in a later
  release), so a rolling update never breaks the old pods.

## CI/CD with Jenkins

Two Jenkins pipelines, both started by hand (no automatic triggers), run everything on your machine:

| Jenkins job | Pipeline file | What it does |
|---|---|---|
| `kinobula-environment` | `deploy/jenkins/environment.Jenkinsfile` | `ACTION=up`: kind cluster, local registry `localhost:5001`, namespace and Secret (`local-env-up.sh`); `ACTION=down`: removes them |
| `kinobula` | `Jenkinsfile` | checks the environment → build and test (`./mvnw clean verify` in a Linux Java 21 container) → Helm chart check (lint, kubeconform) → image (build from the tested jar, Trivy scan, push to the local registry, tagged with the commit) → end-to-end tests in a throwaway kind cluster (`e2e-env.sh`) → `helm upgrade` into kind → smoke tests against the deployed app |

Each run shows its stages, logs, test results and the kept jar. A failing stage stops the rest: failing tests
publish no image, a failing scan deploys nothing, and failing end-to-end tests leave the local cluster on its
previous version. The app pipeline needs MySQL running
(`docker compose up -d mysql`) and the environment from the first job.

### One-time setup in Jenkins

1. **Tools on Jenkins' PATH:** Manage Jenkins → System → Global properties → Environment variables: add
   `PATH+EXTRA` = `/opt/homebrew/bin:/usr/local/bin` (where Homebrew's kind, helm and kubectl and Docker Desktop's
   docker are).
2. **Credentials:** Manage Jenkins → Credentials → (global) → Add credentials, kind *Secret text*, six times:
   ID `kinobula-db-password` (the value of `MYSQL_PASSWORD` in `.env`), `kinobula-jwt-secret` (`JWT_SECRET`),
   `kinobula-mail-username` and `kinobula-mail-password` (Mailjet's API key and secret key),
   `kinobula-mail-from` (the sender, e.g. `Kinobula <you@example.com>`, without quotes) and
   `kinobula-admin-password` (the first password of the admin `e2e-admin@kinobula.local`; the smoke tests log
   in with it, so update it if you change that admin's password).
3. **The two jobs:** New Item → *Pipeline*, then under *Pipeline*: Definition *Pipeline script from SCM*, SCM *Git*,
   repository URL of this repository, branch `*/main`, Script Path `Jenkinsfile` (job `kinobula`) or
   `deploy/jenkins/environment.Jenkinsfile` (job `kinobula-environment`). Leave all build triggers off.

Then: run `kinobula-environment` with `ACTION=up` once, and `kinobula` whenever you want to release.
No container restarts by itself: after a Docker or Mac restart, run `docker compose up -d mysql` and
`kinobula-environment` with `ACTION=up` again (it starts the stopped cluster and registry; nothing is lost).

Questions and answers about how all of this works: [docs/cicd-faq.md](docs/cicd-faq.md).

## Deployment

The app is deployed with the Helm chart in `deploy/helm/kinobula`: `values.yaml` holds the shared defaults and
each `values-<environment>.yaml` only what differs. Settings reach the app through a ConfigMap; `DB_PASSWORD` and
`JWT_SECRET` come from a Secret named `kinobula`, created in the environment's namespace outside the chart.
The database always runs outside Kubernetes. Background and decisions: [docs/deployment-notes.md](docs/deployment-notes.md).

| Environment | Values file | Status |
|---|---|---|
| local (kind on your machine) | `values-local.yaml` | runs with the scripts below |
| UAT, prod | `values-uat.yaml`, `values-prod.yaml` | written; `example.com` placeholders until the registry, databases and hostnames exist |

### Run on local Kubernetes

Needs Docker, [kind](https://kind.sigs.k8s.io/), [helm](https://helm.sh/) and kubectl (`brew install kind helm`;
kubectl comes with Docker Desktop), Java 21 and a filled-in `.env`.

The environment and the app are set up separately:

```bash
docker compose up -d mysql               # the database stays outside the cluster
./deploy/scripts/local-env-up.sh         # once: kind cluster, registry localhost:5001, namespace, Secret (from .env)
```

Deploying the app (what the CI/CD pipeline does), with the image tagged by commit:

```bash
TAG=$(git rev-parse --short HEAD)
./mvnw package -DskipTests
docker build -t localhost:5001/kinobula:$TAG . && docker push localhost:5001/kinobula:$TAG
helm upgrade --install kinobula deploy/helm/kinobula --kube-context kind-kinobula \
  -n kinobula-local -f deploy/helm/kinobula/values-local.yaml --set image.tag=$TAG --wait
```

After a deploy the API stays available at **http://localhost:9081** (only from this machine): kind maps that port to
the Service's fixed NodePort, so no tunnel is needed. The cluster pulls the image from the local registry; inside the
cluster the app reaches the compose MySQL at `host.docker.internal:3306`.

```bash
kubectl --context kind-kinobula -n kinobula-local get pods
kubectl --context kind-kinobula -n kinobula-local logs deploy/kinobula
kubectl --context kind-kinobula -n kinobula-local get configmap kinobula -o yaml
./mvnw verify -Pe2e -Dgroups=smoke -De2e.baseUrl=http://localhost:9081   # smoke tests against the cluster
./deploy/scripts/local-env-down.sh         # remove the cluster and the registry (MySQL data stays)
```

`values-local.yaml` sets `ADMIN_EMAIL` to the smoke tests' admin and the Secret has its `ADMIN_PASSWORD`, so the app
creates that account on a new database; the Smoke test stage passes the same credential to the tests. The full
end-to-end suite runs in the throwaway cluster, not here: it would leave test users and bookings in this database.

## Project structure

```
src/main/java/com/srb/kinobula
├── bootstrap/     startup tasks (creating the ADMIN_EMAIL admin account)
├── config/        general beans (the clock in the cinema's time zone)
├── controller/    REST endpoints
├── dto/           request and response records by area (user/, catalog/, booking/, notification/)
├── exception/     error types and the central error handler
├── mail/          emails about an account (the reset and verification links, the deletion notice)
├── model/         JPA entities and their enums (statuses, roles)
├── repository/    Spring Data repositories
├── security/      security rules, JWT filter and tokens, login, password encoder
└── service/       business logic
```

Tests mirror this layout; `integration/` holds the tests that run against MySQL and `e2e/` those that call a
running deployment. Deployment files live in `deploy/` (Helm chart, kind clusters, the e2e cluster's MySQL and
Mailpit, scripts, the environment pipeline); the app pipeline is the `Jenkinsfile`.

## Known limitations

- No payments: a booking is confirmed straight away.
- One cinema only.
- Logout happens only in the client: the server keeps accepting a token until it expires (a server-side logout is
  planned).
- An account cannot change its email yet, and no admin can verify an email by hand.

Why these are postponed, and what is planned: [docs/design-decisions.md](docs/design-decisions.md#deferred-decisions).

## License

Copyright (c) 2024-2026 Saurabh Singh. All rights reserved. The code is public for viewing only; copying, changing,
deploying or reusing any of it needs written permission. See [LICENSE](LICENSE).
