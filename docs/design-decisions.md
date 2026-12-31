# Design decisions

Why the app works the way it does: the questions asked while building it, the options considered, what was chosen
and why. Kept so a decision can be traced back later. Each entry gives the date and, where there is one, the commit.

CI/CD and infrastructure questions: [cicd-faq.md](cicd-faq.md). Deployment concepts and the roadmap:
[deployment-notes.md](deployment-notes.md). How to run and use the app: the README.

---

## Domain and booking

### A movie seat-booking app instead of laundry slots

*2026-12-15, `80c443a`*

**Question:** the app started as a laundry slot booking app. Can it become a simple movie booking app, where a user
books seats for a show and can cancel, and how much work is that?

**Decision:** rewrite the booking part around movies, screens, seats and showtimes; keep the login and account part
as it was. The laundry code was removed, not kept on a branch, and the work was committed straight to `main`
("I don't want to keep the laundry booking app anymore"). Left out on purpose, to keep it simple, and addable later
without a redesign: payments, search and filters, reviews and several cinemas. (Emails came later.)

### Customers choose their seats

*2026-12-15*

**Options:** choose seats, or only a number of tickets.

**Decision:** choose seats, as in real ticket booking apps. A seat can be taken only once per show, so the database
can refuse a double booking. "3 tickets" without seats would be simpler, but it needs a lock on the whole show to
count the capacity.

At first the movies and shows came from sample data loaded at startup, with admin endpoints planned for later. The
admin endpoints came the next day, and the sample data was removed.

### The data model in plain words

- 1 screen has many seats (A1 … E8); each seat belongs to 1 screen.
- 1 movie can have many showtimes; 1 screen runs many showtimes, never two at the same time.
- 1 showtime is exactly 1 movie on 1 screen at 1 time.
- 1 user can have many bookings; 1 booking belongs to 1 user and is for 1 showtime.
- 1 booking holds 1 to 10 seats of that showtime.
- 1 `show_seat` row is "seat A1 for the 18:00 show": AVAILABLE or BOOKED (by which booking). Every show gets one
  row per seat of its screen when it is scheduled.
- A notification belongs to 1 user, and to the booking it is about.

A showtime stores its `end_time` (start plus the movie's duration), so "is the screen free?" is one simple indexed
query.

### Booking rules

*2026-12-15*

- 1 to 10 seats per booking, all or nothing: if one seat is taken, nothing is booked.
- Booking closes when the show starts.
- A customer can cancel until 12 hours before the show (decided: "cancelling is allowed at least 12 hours before").
- A cancelled booking stays in "my bookings" as history (status CANCELLED, with its seats and price); its seats
  become free again.

### Keeping concurrent bookings safe

*2026-12-15*

**Question:** "I am worried about the concurrency. How do we make sure concurrent transactions do not interleave
and cause race conditions? Are we using any locking mechanism?"

**The options considered:**

| Approach | How it works | Verdict |
|---|---|---|
| Database constraints (unique keys) | the database refuses invalid data, whatever the timing | keep as the last line of defence |
| Pessimistic lock (`SELECT … FOR UPDATE`) | writers wait their turn on the locked rows, so check and write cannot interleave | **chosen** |
| Optimistic locking (`@Version`) | no waiting; a save fails if the row changed since it was read, then retry | not for a popular show: retries pile up |
| SERIALIZABLE isolation | MySQL adds shared locks to every read | more deadlocks, not fewer |
| Seat holds with expiry (10 minutes while paying) | a product feature | later, with payments; needs the same locks underneath |
| Distributed lock or queue (Redis, Kafka) | coordination outside the database | overkill for one database |
| Java `synchronized` | an in-memory lock | wrong: works only inside one app instance, not across transactions |

The first plan locked the whole showtime row. Then the question: **"Are we blocking seats or the entire show? If a
user books one seat, why lock the whole show? Others should still be able to book other seats."** Right: that led to
per-seat locking (next entry).

**Question:** "If T1 holds the lock, can no other transaction even read?" Plain reads (seat map, movie list, my
bookings) never wait: MySQL gives them the last committed version of the row. Only locking reads and writes wait.
So browsing is never slowed down; a seat being booked may look free for a moment, and booking it then waits, sees it
taken and gets 409.

### Per-seat locking with a `show_seat` table

*2026-12-15, `f8d012a`*

**Decision:** lock only the chosen seats, the standard design for ticketing.

1. A **shared** lock on the show (`FOR SHARE`): any number of bookings hold it together, so they do not block each
   other; a change to the show itself (cancelling it) needs an **exclusive** lock and waits for them, and they for it.
2. An **exclusive** lock on only the chosen `show_seat` rows, always in seat-id order, so two bookings of
   overlapping seats queue instead of deadlocking.
3. Check they are AVAILABLE, write the booking, mark them BOOKED, commit.

Every transaction uses READ COMMITTED ([since 2026-12-29 for the whole app](#read-committed-for-the-whole-app)), so the
checks see what committed while they waited, and wait at most 5 seconds for a lock (`innodb_lock_wait_timeout`); a timeout or deadlock becomes 409 "try again".

| Situation | What happens |
|---|---|
| Alice books A1, Bob books C7, same show | both run in parallel |
| Both want A1 | Bob waits a few milliseconds, sees BOOKED, gets 409 |
| Alice wants A1+A2, Bob wants A2+A3 | seats locked in id order: no deadlock; one wins A2, the other gets 409 |
| The cinema cancels the show during bookings | the cancel waits for bookings in progress; new bookings wait, then see it cancelled |
| Seat map | plain reads, never waits |

**Question:** "Why a new model `ShowSeat`? Why not use the existing ones?"

| Existing table | Why it cannot be the lock |
|---|---|
| `seat` | a physical chair shared by every show: locking A1 for 10:00 would block A1 at 18:00, and it cannot say "booked for which show" |
| `showtime` | locking it locks the whole show, the coarse approach rejected above |
| `booking` | one purchase of several seats, and it does not exist until someone books |
| `booked_seat` (old) | its row appeared only after booking, so a free seat had no row to lock; two people booking a free seat relied on the unique key colliding, which caused the deadlocks seen in the tests |

`show_seat` is `booked_seat` reshaped: the same columns plus a status, with a row for every seat created when the
show is scheduled, so a free seat already has a row to lock. `booked_seat` was deleted. The local database, which
held only sample data, was reset without a backup (decided), so no upgrade code was needed.

### Pessimistic locking only, no `version` column

*2026-12-15*

**Question:** "Why do we have a version column if we use pessimistic locking?" It would only act if some future
code wrote a seat without taking the lock. **"If we use version, we use both optimistic and pessimistic locking,
which I don't think is correct."**

**Decision:** removed. One clear mechanism is easier to reason about, and the lock does the work. Correctness relies
on every write to `show_seat` going through the locked reads; the concurrency tests guard that. Checked by removing
the lock on purpose: the tests then caught real double sales (several winners for one seat, 9 winners instead of 2
across two shows).

*2026-12-29:* the user row (`user_info`) now has a version column, and still only that mechanism: no table uses both.
Seats, shows and screens keep their locks only, as decided here. Why the user row is different:
[Optimistic locking for the user row](#optimistic-locking-for-the-user-row).

### Shows are never edited: they run or the cinema cancels them

*2026-12-16, `efaa719`*

**Question:** "When the admin cancels a show, all bookings should be cancelled and the users notified. The admin
should not change the time: either the show takes place or it is cancelled. Is that practical, and is it the
industry standard?"

**Answer:** yes. Editing the time in place silently changes what people bought; cinemas cancel and offer a new show
instead. A booking then always points to a show that never changes. Allowing edits while a show has no bookings (to
fix a typo) was considered and left out, to keep the rule absolute.

**How cancelling a show works:**

1. The show gets status CANCELLED, with the time and a reason (e.g. "Projector failure"); it is not deleted.
2. One transaction takes the show's **exclusive** lock: it waits for bookings in progress, and new bookings wait for
   it and then see "This show has been cancelled".
3. Every confirmed booking is cancelled with `cancelledBy: CINEMA` and the reason (the 12-hour rule does not apply
   to the cinema), its seats are freed, and each customer gets a notification.
4. The show disappears from browsing and its time slot on the screen becomes free.

If a customer cancels their own booking at the same moment, one of the two happens first, never a mix. Other shows
are not affected.

**Notifications:** in the app for now (`GET /api/v1/notifications`), written in the same transaction as the cancel,
so a message is never lost or sent for a cancel that did not happen. Email was chosen as a later step.

### The admin creates the shows; one cinema

*2026-12-16*

**Question:** "Is it the standard approach in booking systems that the admin creates the show and then it is
available to users?"

**Answer:** yes, at its core. Real systems add layers, which can be added later without redoing it:

| Real-world feature | Here |
|---|---|
| Staff create the shows | now: the admin |
| Draft, then open for sale at a set time | later (a `salesOpenAt` field) |
| Bulk weekly scheduling | later, built on the single-show endpoint |
| Price rules and seat types | later, with payments |
| A separate scheduling role | later; ADMIN covers it |

(Booking platforms usually read the schedule from the cinema's own system; this app is like the cinema's own
website, where staff enter the shows.)

**Decision:** one cinema for now; several cinemas later (a `cinema` table above `screen`). The first admin comes
from the `ADMIN_EMAIL` setting (option A, rather than a documented SQL command).

### The cinema's time zone: Europe/Zurich

*2026-12-23, `b680717`*

**Question:** "I did not understand the change. Why is it a problem, what does it fix, and is it only one time zone
for now?"

**The problem:** show times are the cinema's local times, but the rules compared them with the server's clock, and
containers run in UTC. With a cinema in a different zone, every rule is off by the difference: customers could book
a show that already started, cancel too late, see movies after their last show, and see booking times hours off.
It went unnoticed locally because test shows are days ahead.

**Decision:** the app's single `Clock` uses the cinema's zone, `CINEMA_TIME_ZONE`, default `Europe/Zurich` ("I am
building this app in Switzerland"). Every rule already asks that clock, so one setting fixes them all; daylight
saving is handled by Java, and an invalid zone stops the app at startup. The default covers every environment, so the
setting is not repeated in the chart or compose.

**Why not store every time in UTC instead:** that is the better model for several cinemas in different zones, but it
needs a migration and conversions everywhere. For one cinema, local times plus the cinema's zone is the standard,
simpler model. With several cinemas in different zones, the zone moves onto each cinema.

### Browsing for the front end: a day's programme and upcoming movies

*2026-12-30*

**Why:** the front end's home page has a slider of upcoming movies and, below it, what is showing today, with
tomorrow and a page to pick any date. Until now only `GET /movies` (movies with any future show, by title) and
`GET /movies/{id}` (one movie's shows) existed: showing one day would have taken a request per movie, and "coming
soon" was not possible at all.

**Decision, a day's programme:** `GET /api/v1/showtimes?date=2026-12-31`, public. It answers that day's movies, each
with that day's shows (the same shape as `GET /movies/{id}`): movies in title order, shows earliest first. Only active
movies and scheduled shows that have not started; the day is the cinema's day (its clock, Europe/Zurich). A day
without shows is an empty list, a past day too; a missing or malformed date is a 400. Not paged: one day's movies are
few, and the page shows them all.

**Decision, upcoming movies:** `GET /api/v1/movies/upcoming`, public and paged, ordered by the first show. A movie is
upcoming when its first scheduled show, of all time, is on a later day than today; each comes with that day as
`opensOn`. Confirmed by the user: a movie that already had a show, or has its first show later today, is showing, not
upcoming. Cancelled shows do not count, so a movie whose first show was cancelled opens on its next one.

**An index on `showtime(start_time)`** (V11): the programme reads one day by start time, and both existing indexes
start with the screen or the movie, so without it the query reads every show ever scheduled. The admin's list of
future shows uses it too.

**Left out for now:** a release date for movies announced before any show is scheduled (only movies with a show are
public), and genres.

**A banner picture** (2026-12-31, V12): the slider fills the full width with the movie's picture, and the upright
poster would be cropped badly. So a movie has an optional `bannerUrl`, handled exactly like `posterUrl`: given when the
admin creates the movie, at most 500 characters, returned wherever a movie is. Without one the front end shows the
poster. The backend stores only the address, never the picture, and has no upload: the pictures live in the front
end's `public/banners/` for now (so a path like `/banners/film.jpg` is accepted, as for the poster); object storage
with a CDN is the proposal for production. There is no endpoint to change a movie yet, so a banner can only be given
at creation; an admin "edit movie" is a separate step.

### Scheduling locks the screen

*2026-12-29*

**Question:** "What will change, and why is it suddenly a problem?" It was not new: scheduling checks "is the screen
free?" and then saves the show, so two requests at the same moment could both pass the check and both be saved. Then
two shows run on one screen, and each sells seat A1, so two people hold a ticket for the same chair. It needs no two
admins: a double-click or a retried request is enough, and in prod the requests can land on different copies of the
app. Locking the screen while scheduling was planned on 2026-12-15 for when admin endpoints came, and was not built;
the docs review found it. A database constraint cannot express "time ranges must not overlap", so a lock is needed.

**Decision:** scheduling takes an exclusive lock on the screen row before the overlap check (READ COMMITTED, the same
5-second limit), so schedulings on one screen run one at a time and the second sees the first's show: 409. Other
screens are not affected, and bookings never lock a screen. A test fires 10 overlapping requests at once: exactly
one show is saved (without the lock, 8 to 10 were), and a triple submit creates the show once (without the lock,
three times). Not used: SERIALIZABLE (more deadlocks), a `version` column (optimistic locking, see above), Java
`synchronized` (does not work across copies of the app).

### READ COMMITTED for the whole app

*2026-12-29, found in the review of email verification*

**What was wrong:** only bookings, cancellations and scheduling ran at READ COMMITTED; everything else used MySQL's
default, REPEATABLE READ. There, a delete that finds nothing still locks the gap in the index where the row would
be. Registering (since email verification) and asking for a password reset both "delete the old link, insert the
new one", so people doing it at the same moment locked each other's inserts out: a deadlock. Of 10 people
registering at once, only 1 to 4 got their account, the others 409 "The booking is being processed by another user."
(that message is generic now: "Someone else is changing the same data right now. Please try again.")
Of 10 reset requests at once, up to 8 got 409 and no email. (Found by a test sending them at the same moment; under
READ COMMITTED, 50 of 50 registrations worked.)

**Question:** "Will READ COMMITTED not impact anything else?" What changes, checked against every transaction:
- Locks: only the rows read or changed are locked, no gaps. Nothing relied on gap locks: every lock already ran at
  READ COMMITTED, and duplicates (e.g. an email) are stopped by unique keys, which work the same.
- Reads: each query sees the latest committed data instead of one snapshot for the whole transaction. Only read-only
  requests with two queries notice it (a page and its total, notifications and the unread count): if someone commits
  between them, one answer can be off by one. Nothing is written based on them, and the next request is right.
- Overwriting each other's changes (two profile edits at once): the same at both levels in MySQL, the last one wins.
- MySQL must keep `binlog_format=ROW` (its default since 8.0, and on managed databases): with statement-based
  logging it refuses writes at READ COMMITTED ([deployment notes](deployment-notes.md#7-local-vs-cloud)).

It is also the default of PostgreSQL, Oracle and SQL Server; MySQL is the exception.

**Decision:** one setting for every transaction (`spring.datasource.hikari.transaction-isolation` in
`application.yml`); the four methods that set it themselves no longer do. Not chosen: setting it on each affected
method, fewer files changed but every new method would have to remember it. Tests: 10 different people registering at
once all get 201, 10 reset requests at once all get 202 and an email (both failed before). "Yes start the read
committed fix."

Found with it: `reset_password.email` had no index, so each reset request's delete read the whole table, which only
grows. V8 adds it (a test checks that MySQL's plan for that delete uses the index; without it, none).

### Open points

- **Seat holds while paying** (a HELD status with an expiry) come with payments, on top of the same seat locks.

---

## API conventions

### Errors with the right status first

*2026-12-15, `57cbeb1`*

Before the movie booking work, every error answered 500 "Something went wrong". That was fixed first (400, 404,
409 with the real message), because every new booking rule ("Seat C7 is already booked") would otherwise have been
hidden behind a 500.

### URLs that match what they do; one controller per URL family

*2026-12-22, `1660cba`*

**Question:** "Why do we have separate controllers for notifications and showtimes, and where are they called from?"

**Answer:** one URL family per class (`/showtimes/...` in `ShowtimeController`), so a URL tells you which file to
open; different callers and security (the seat map is public, notifications are private, admin actions need ADMIN);
each can grow on its own; small classes are easier to test. The seat map belongs to one show time, not to a film, so
it is `/showtimes/{id}/seats`. Browsing (movies, show times, seat maps) needs no login.

The answer also found a leftover from the laundry app: login, registration and password reset lived under
`/api/v1/booking/...`. **Decision:** `/api/v1/auth/...` for login and reset, `/api/v1/users/me` for the account,
and (asked: "include the booking URLs too") `/api/v1/bookings` in plural with the id in the URL
(`POST /bookings/{id}/cancel`) instead of verbs like `/booking/book`. Changed once, before a front end exists. The
old URLs were removed, with a test that they answer 404; it stayed `v1`, because nothing outside the project used
them.

### 503 while the database is unavailable

*2026-12-22, `2ceceaa`*

**Question:** "What do you mean by 503?"

**Answer:** 500 means "something is broken in the server", usually a bug; 503 means "I am fine, but cannot serve you
right now, try again shortly". With 503 a front end can say "temporarily unavailable" and retry, load balancers treat
it as temporary, and monitoring keeps "500 = a bug" meaningful.

**Decision:** "database unreachable" answers 503 from all three places that write errors (the controllers' handler,
the security filter, registration). The health checks did not change: readiness already checks the database, and
liveness deliberately does not (restarting the app does not fix the database). A `Retry-After` header was left out.

### Errors in the RFC 9457 "Problem Details" format

*2026-12-22, `bf5b071`*

**Question:** "What do you mean by a standard error format?" Errors had the app's own shape (`timeStamp`,
`statusCode`, `reason`). RFC 9457 is the internet standard for error responses (`type`, `title`, `status`,
`detail`, `instance`, content type `application/problem+json`), recognised by tools and developers without reading
our documentation, and supported by Spring out of the box.

**Decision:** switch the errors now, before a front end depends on the old shape, with a field-error list for
validation; errors never show internals (no stack traces or database messages). The success responses were a
separate decision (option B: errors now, success responses as their own step afterwards, so each change stays
reviewable).

### One fixed message for every invalid token

*2026-12-22, `52a5d85`*

**Question:** "What is with the malformed token?" A bad token got the JWT library's own text as the 401 message
("The token was expected to have 3 parts…", one even named the signing algorithm): technical, inconsistent,
revealing internals, and changing with library upgrades.

**Decision:** every invalid or expired token gets one fixed message ("Your session has expired or is not valid.
Please log in again."); the library's reason goes only to the log. Our own meaningful messages stay, such as "Your
password was changed. Please log in again."

### Plain success responses, the status in the status line

*2026-12-23, `fc38fab`*

**Decision:** successful responses return the data itself (an object, or a page of a list), not a wrapper with
`statusCode`, `message` and `data`. Message-only answers became status codes: 204 for a password change or reset,
202 for "reset link requested" (which still says nothing about whether the email exists).

**Question:** "Is this standard, and how would the front end know what message to show when a booking is fetched or
cancelled?"

| Message | Who words it | Why |
|---|---|---|
| Success ("Booking cancelled") | the front end | it knows the action, and controls the wording, design and language |
| Loading data ("Bookings retrieved") | nobody | users see the list, not a message |
| Errors ("Seat A2 is already booked") | the server, in `detail` | only the server knows why it failed |
| Facts about the result ("2 bookings cancelled") | the server, as fields | the front end builds its own sentence |

Status codes the front end uses: 200 data, 201 created, 202 accepted, 204 done with nothing to return, 4xx/5xx
failed (show `detail`). Front-end HTTP libraries already treat 2xx as success.

**Question:** "What about `ResponseEntity`? Is returning the DTO standard?" Yes: return the DTO when the success
status is always the same (`@ResponseStatus` declares 201/202/204), and use `ResponseEntity` only when the status or
headers depend on the situation at runtime (a `Location` header, 200-or-404, caching). Nothing needs that yet, so
`ResponseEntity.ok(x)` everywhere would only add noise; a single method can switch later.

### No permissions in the user response

*2026-12-26, `5625377`*

**Decision:** the user object in register, login and `/users/me` has only `id`, `firstName`, `lastName`, `email`,
`address` and `roleName`. The permissions are an internal detail: they stay in the access token and are checked by
the security configuration. A test pins the exact fields, so new ones cannot leak by accident.

### CORS for the front end's development servers

*2026-12-26, `5033284`*

**Questions:** "Why do we need to enable CORS? So we add these localhost addresses so traffic from them is allowed?
I did not understand CORS yet."

**Answer:** CORS is a rule that **browsers** enforce to protect their users: a page from one website may not read
the answers of another website's API unless that API says so. The "origin" is the address the page was loaded from
(`http://localhost:4200`), not the visitor. Postman, curl, the tests and other servers are not browsers and are never
blocked. So CORS is **not access control**: the login and permissions protect the API. It is needed only when the
website and the API are at different addresses; served from one address, browsers never ask. (Try it: from the
console of any website, `fetch("http://localhost:9081/api/v1/movies")` is blocked by CORS policy, while Postman
gets the answer.)

**Decision:** first the plan was to serve website and API from one address and skip CORS; then CORS was switched on
for the front end's development servers: `CORS_ALLOWED_ORIGINS`, locally Angular's `localhost:4200` and Vite's
`localhost:5173` (keep the one in use), empty by default and in UAT and prod until the front end's address exists.
Only the methods the API uses (`GET`, `POST`, `PUT`), `Authorization` and `Content-Type`, no cookies.

*2026-12-29:* `PUT` was missing. Editing the profile (`PUT /api/v1/users/me`) was added a day after CORS, so a
browser front end would have been refused there, while Postman and the tests worked. `PUT` was added, and a test
now checks that every method an endpoint uses is allowed, so a new endpoint cannot be forgotten again.

**Question:** "Why is the CORS customizer `withDefaults()`, and why does `application-test.yml` define a URL?"
`withDefaults()` means "use our `CorsConfigurationSource` bean"; without that bean nothing is allowed, Spring does not
invent permissive rules. The tests set one fake origin (`http://frontend.example`), so they can prove both sides: an
allowed page gets the CORS headers, any other (`evil.example`) is refused. They run without the Helm chart, so the
local values are not used there.

### Lists come in pages

*2026-12-26, `d50eb14`*

**Decision:** movies, my bookings, notifications and the admin's show times are paged with `?page=&size=`: 20 by
default, at most 100 (chosen), with Spring Boot's standard settings and Spring Data's stable JSON
(`{"content": [...], "page": {...}}`). The admin's screen list stays a plain list (chosen: it is short). `sort` is
ignored: each list has its own fixed order.

**Question:** "What do you mean by the final id tie-breaker?" Paging needs a total, repeatable order. Sorting only by
title lets the database order equal titles differently on each query, so an item can be skipped or shown twice across
pages. Every list ends its order with the id (`title, id`; `createdAt desc, id desc`), and a test reads 25 items in
pages of 10 and checks each appears exactly once, in order.

**Question:** "How does `Pageable` work? Does the front end send a Pageable object?" No: it sends only `page` and
`size` in the URL. Spring builds the `Pageable` (applying the default and the cap), Spring Data turns it into
`LIMIT`/`OFFSET` plus a count query, and the answer carries the items and the totals for page buttons or "load more".

**Question:** "Why a separate `countQuery` in the booking repository?" Spring Data derives the count from the list
query, but that fails with `join fetch` and is wrong with `group by` or a DTO projection. So my bookings and the
admin's show times have an explicit, cheaper count. Rule of thumb: write a `countQuery` when the list query uses
`join fetch`, `group by` or `select new`.

**Question:** "Is the paging code standard, accurate and extensible?" Yes. Possible later: sorting with an
allow-list per list, one-based page numbers (one setting), keyset paging for very deep pages, and `Slice` instead of
`Page` to skip the count for a huge "load more" list. (The index on `showtime(start_time)` listed here before was
added on 2026-12-30, for a day's programme.)

### API documentation: generated, in the backend, off in prod

*2026-12-30*

**Question:** "Do we need API documentation here or in the different project which I want to create for front end?
I don't want front end changes to be done in this backend project. I want to keep them separate and interact." The
documentation describes the backend's endpoints, so it is generated from the backend's code and served by the backend;
the front-end project only reads it. The OpenAPI spec (`/v3/api-docs`) is the contract between the two projects: the
front end can generate its TypeScript types and services from it, so a backend change that breaks the contract fails
the front end's build instead of a user's click.

**Question:** "So we just need to add the dependency and then we can open the swagger in the browser, right? Also do
you add the dependency for swagger?" One dependency, `springdoc-openapi-starter-webmvc-ui`, which includes Swagger UI
(springdoc writes the spec from the code, Swagger UI is the page that shows it). In this app two more things are
needed: the pages must be in `PublicRoutes`, or they answer 401 like every other address, and the on/off setting.

**Decisions:**
- **Automatic descriptions only** ("automatic only"): paths, request and response shapes and the validation rules come
  from the controllers and DTOs; no `@Operation` annotations. A one-line summary is added later only where behaviour
  is not obvious from the shape (e.g. a reset request always answers 202). Not chosen: a summary on every endpoint
  now (about 30 annotations, many repeating the method name).
- **Off in prod** ("off in prod"): `API_DOCS_ENABLED`, default `false`, so an environment that forgets the setting
  does not publish it; `true` locally (the `local` profile and `values-local.yaml`), in the e2e cluster and in UAT,
  where the front end is developed and tested. Where it is off, the addresses answer 404.
- **Which endpoints need a token** comes from `PublicRoutes`, the list the security filter uses, through springdoc's
  `OpenApiCustomizer`, so the documentation cannot disagree with the real rules and no method needs an annotation. A
  test calls every documented endpoint without a token and checks that exactly the ones marked with a lock answer 401.
  The **Authorize** button takes the access token from the login.
- **Lists show `page` and `size` only**: springdoc's own paging description includes `sort`, which the app ignores
  (each list has a fixed order), so it is turned off and replaced by a two-field description
  (`replaceParameterObjectWithClass`), and parameter objects are listed one by one (`default-flat-param-object`).
- Only `/api/**` is documented: not `/error` or the health endpoints.

Library: springdoc 3.3.1, built against Spring Boot 4.2. Possible later: summaries where needed, the error responses
(RFC 9457) per endpoint, the spec saved by each Jenkins build so the front end can generate its client without a
running backend.

### Open points

- Possible later, when a front end needs them: a `Location` header on 201 responses, `expires_in` in the login
  response.

---

## Accounts, security and email

### First fixes to the inherited login code

*2026-12-15/16, `57cbeb1`, `fd4f4b4`*

The first review of the app found, among others: the JWT secret was a fixed string anyone could read in the code
(a typo, `&{jwt.secret}` instead of `${jwt.secret}`), anyone could cancel anyone's booking, expired reset links still
worked, the public reset route did not match, and every error was a 500. Fixed one by one, each reviewed. The JWT
secret now comes from the environment; locally from `.env`.

**Question:** "Why do we need `.env.example`?" `.env` holds real secrets and is not in git, so a fresh clone would
not know what to create. `.env.example` lists the names with empty values and how to generate each, so it is safe to
commit, and a new setting shows up in the history.

A password change signs out every existing session: tokens carry a version that the password change increases.

### A refresh-token endpoint

*2026-12-16, `941a2ab`*

The login returned a refresh token that nothing accepted. `POST /api/v1/auth/refresh-token` now gives a new access
token for a valid refresh token (marked `token_use: refresh`, refused after a password change). Real renewal
(rotation) and a real logout need refresh tokens stored on the server: that is the deferred logout work below.

### Let Spring Security wire the login itself

*2026-12-17, `0e7ba75`*

**Question:** "Why did we remove the DAO provider and user details from the security config?" With exactly one user
lookup bean and one password encoder, Spring Security builds the same `DaoAuthenticationProvider` by itself; ours was
an identical hand-made copy, Spring warned about it, and the way it was built is removed in Spring Security 7. The
user lookup and the BCrypt encoder are still used; only the wiring went away.

**Question:** "JWT handling can be done as we do now; is the industry standard always Spring Security's?" Our own
JWT filter works and is common. Spring's OAuth2 resource-server module pays off with a central login system
(Keycloak, Azure AD). Skipped for now.

### The role is a column of the user, its permissions in code

*2026-12-27, `2fbdbf8`, `8c19958`*

The role used to live in separate tables with the permissions as data. It became one column of the user, with each
role's permissions defined in code, and the `Role` enum stays free of Spring Security. Changing it was a destructive
migration, which led to the expand/contract rule (see "Code and process").

### Password rules

*2026-12-25, `b83bc05`; 2026-12-27, `5389430`, `8a9bb7f`, `c4c41e0`*

- **12 to 72 characters** (chosen over 8). Length is what makes a password hard to guess, so there are no rules about
  symbols or digits (NIST SP 800-63B, OWASP); 72 is BCrypt's limit.
- **No spaces** ("only numbers, characters and special characters, not spaces") and **only English letters**, no
  accents ("plain English letters only"): printable ASCII without the space.
- The rules apply to new passwords only (register, change, reset), so older passwords still log in.
- Registration refuses fields longer than their columns, blank names and addresses, and a taken email (also when
  two registrations race: the unique key decides).
- Passwords never reach the logs: validation logs only which field failed, and records holding a password or token
  override `toString()`.

### Password reset: hashed keys, then a real email

*2026-12-25, `b83bc05`; 2026-12-26, `de0083b`, `9d0493c`*

- Only a **hash** of the reset key is stored, like a password; checking a link reveals nothing about the account.
- The link is **emailed** instead of logged. `RESET_LINK_URL` points to the API's check for now and to the front
  end's page once it exists.

**Question:** "Why do we need an async job, and why a mail host and port?" The email is sent in the background,
after the database change commits: the answer is equally fast for registered and unknown addresses (otherwise the
timing reveals which emails have accounts), a slow mail server does not hold the request, and an email never points
to a link that was rolled back. Host and port tell the app where the mail server is, like `DB_URL` for the database;
they differ per environment, so switching providers needs no code change.

**Question:** "Is the recipient hard-coded? From and To are the same address." No: To is the account's stored
address, From is the `MAIL_FROM` setting. They matched only because the test account used the same Gmail. The review
also kept the recipient and the link out of error logs, and the email event's `toString()` free of the link.
(Checking `MAIL_FROM` at startup and limiting reset emails per account were found too, and left for later.)

*2026-12-29:* **`MAIL_FROM` is checked at startup.** Asked: "what will change, and why is it needed now?" A wrong
sender (a typo, a missing `@` or `>`) let the app start normally and pass readiness, and then every reset email
failed in the background with only an ERROR line in the log: users simply never got their email. Now the mail
library's own strict parser checks it when the app starts, and a wrong value stops it with a clear message, like an
invalid time zone. In Kubernetes the new version then never becomes ready, the old one keeps serving and the
pipeline goes red. Not urgent, but cheap, and the sender is set in several places (Jenkins, `.env`, the e2e script,
the tests, later UAT and prod), and email verification will depend on it. (`@Email` validation was not used: it
refuses the `Kinobula <no-reply@…>` form.)

### Real email with Mailjet locally, Mailpit only in tests

*2026-12-25/26*

**Question:** "Can we not integrate a real mail service instead of Mailpit?" **Decision:** "for automated tests I want
the throwaway Mailpit, but for the local cluster the real server, Mailjet." The local environment stays as close to
dev, UAT and prod as possible ("when we say locally, I want to keep it as similar to the dev environment"), so it
sends real email; fakes are only inside automated tests (and, since 2026-12-28, in the throwaway e2e cluster). Mailjet
was chosen as the provider: free tier, SMTP, a verified single sender address to start; a domain of your own with
its DNS records later, so mail does not land in spam (the first emails did).

**Questions:** "How are the key and secret made available to Kubernetes? Why in `.env`? Why entries in docker
compose?" The Mailjet login is a Jenkins credential that `local-env-up.sh` puts into the cluster's Secret, like the
database password; `.env` holds the same values for running things by hand. Compose has them so the app can run
without Kubernetes; kept on purpose ("maybe in future I want to run the app locally without Kubernetes"). Secrets are
never in git, logs or chat. In the cloud they come from a vault (Azure Key Vault, AWS Secrets Manager), and the app
does not change.

### The first admin

*2026-12-16, `923fef5`; 2026-12-28, `1740af8`*

First: `ADMIN_EMAIL` made an already registered account an admin at startup (chosen over a documented SQL command).
That needed "register, then restart" everywhere, in three places, and left a gap: whoever registered that address
first became admin. **Since 2026-12-28 the app creates the account itself** from `ADMIN_EMAIL` and `ADMIN_PASSWORD`
(a Secret), before it reports itself ready.

**Question:** "But the password can be changed normally, when logged in or forgotten?" Yes, like any user.
`ADMIN_PASSWORD` is only the first password: it is used only when the account does not exist, so a restart never
undoes a change or reset. An invalid value stops the app at startup. (Pattern: Keycloak, Grafana, Jenkins.)

### Email verification: no login until the email is confirmed

*2026-12-29*

**Questions:** "What needs to be done for email verification?" and "So this happens only during registration?" Once
per address: the link is emailed right after registration; the user can ask for a new one (lost, in spam, expired);
and the planned email change verifies the new address. Never again at login, and it
does not expire.

**Decisions:**
- **No login at all until the email is verified** ("I don't want to let the user login at all until the email is
  verified"), instead of the recommended "log in and browse, no booking". Login with the right password but an
  unverified email answers 403 with a hint; only someone who knows the password learns that. A wrong password
  answers 400 "Incorrect email or password." as for any account. Built the standard Spring way: the account is
  "disabled" (`UserDetails.isEnabled()`) until verified.
- Asked: "Why did you change the security configuration?" Spring's login checker (which Spring used to build
  unseen from the `UserDetailsService` and `PasswordEncoder`) loads the account, checks its status, and only then
  the password. With only `isEnabled()` changed, any wrong password for an unverified email would answer 403
  instead of 400, telling a stranger the email has an account. So `SecurityConfiguration` now defines that checker
  itself, identical except that the status check runs after the password (`setPreAuthenticationChecks` empty,
  `setPostAuthenticationChecks(new AccountStatusUserDetailsChecker())`, Spring's own setters for this).
  Alternative considered: leave both alone and check `isEmailVerified()` in `AuthController.login` after a
  successful login, with the same behaviour and one file fewer. Not chosen: "disabled until verified" is what
  `isEnabled()` is for, and it covers every Spring Security login path, not one endpoint. "Commit it as it is."
  First the checker was its own bean, which made Spring warn at every startup ("Global AuthenticationManager
  configured with an AuthenticationProvider bean…"); it is now created inside the `authenticationManager` bean
  (`new ProviderManager(provider)`), the pattern Spring Security documents for this (found after build #7).
- The link is valid 24 hours and works once; a new one replaces the old; only a hash of its key is stored.
  `resend` answers 202 for any email and sends at most one email every 2 minutes per account.
- Asked: "Why do we need to implement the resend logic on the server side? Should it not be on the front end?"
  Both, with different jobs. The API is public: a script calls `resend` without ever opening the front end, so a limit
  only there is a disabled button an attacker never sees. The server's limit protects someone else's inbox (anyone
  can type your address) and the Mailjet account (quota, and a sender marked as spam gets blocked, then reset emails
  stop too), for every client. The front end disables the button for 2 minutes with a countdown, so a normal user
  never meets the limit. Front-end checks are for convenience, server checks for protection. Per-IP limits at the
  edge (deferred rate limiting) cannot replace it: an attacker changes IPs and still targets one address.
- The limit must also hold for requests arriving together: the first version checked "last link older than 2
  minutes?" and then wrote, so 5 simultaneous resends sent 5 emails (found in the review). Asked: "Is it correct to
  lock the row? I don't think so, is there any other way?" Options: lock the user's row (works, but locks the whole
  account for a rule about the link); optimistic locking (a new `version` column and exception handling);
  an external rate limiter such as Redis (one more system for one rule); accepting the race (100 requests would send
  100 emails). **Chosen: an atomic conditional update**, one statement "replace this user's link only if it was
  created 2 minutes ago or earlier", and the number of changed rows says whether to send. Simultaneous requests wait
  only for that row, and MySQL checks the condition again on what the first one wrote, so exactly one email goes out.
  V7 adds a unique key per user, so the database enforces one link per user, and registration only inserts. An
  unverified account with no link (registered on the old version during an update) gets one inserted; if two such
  requests arrive at the same moment, the unique key lets one in and the other answers 409 (no second email).
  Test: 5 simultaneous resends, 5 × 202, one email (5 before).
- The link points to the front end's page (`VERIFICATION_LINK_URL`), which sends the key to
  `POST /auth/email-verification/confirm`. Not a GET that verifies: email scanners and link previews open links by
  themselves, and a GET must not change data.
- Accounts that existed before count as verified (the migration sets them; with the database's time, UTC, while the
  app writes the cinema's time: only whether it is set is used, and a migration that ran is never edited, so it stays); the admin the app creates from
  `ADMIN_EMAIL` is verified without an email (the operator chose the address); a completed password reset also
  verifies, as the reset link proved the inbox.
- An admin endpoint "verify this user" (for someone whose email never arrives) was recommended and is **postponed**:
  "I don't need the admin endpoint for now". Until then such a user asks for a new link, or an operator marks the
  email verified in the database. Accounts never verified are removed 7 days after
  their last verification email ([Delete my account](#delete-my-account-erase-the-person-keep-the-anonymous-history),
  step 3).
- e2e: the tests read the link from the throwaway cluster's Mailpit, so the real flow is tested on every run and
  nothing goes to Mailjet. (Asked earlier: "if we do this, the e2e tests fail; what is the standard way?" Accounts
  verified through a real admin feature, one or two tests that read a test mail server, never a test-only endpoint
  that hands out keys, an anti-pattern.)

**Status:** done 2026-12-29, in three steps: `974aa13` sends and confirms the links; `04a14f5` refuses login until
verified (the integration tests mark their users verified in the database, the e2e users confirm through the
throwaway cluster's Mailpit, see the [CI/CD FAQ](cicd-faq.md#how-do-the-end-to-end-tests-log-in-when-a-new-user-must-confirm-their-email-first));
then the docs (README "First steps", FAQ). Jenkins build #7 green (323 tests, e2e 60 with 1 skipped, smoke 5 with 1
skipped) and deployed to the local cluster, where V6 marked both existing accounts verified. (Build #6 failed in the
e2e stage: the app container restarted during the tests for a reason the logs did not record, so `e2e-env.sh logs`
now also saves why a container restarted and its log before the restart.) The review afterwards ("make sure the
email verification change is all correct and maintainable") found and fixed: simultaneous registrations deadlocking
([READ COMMITTED](#read-committed-for-the-whole-app), `cd5d951`), simultaneous resends sending one email each (the
conditional update above, `64d9050`), and a missing unit test for the time rules (`EmailVerificationServiceTest`, a
fixed clock far from UTC; the expired-link integration test now uses the app's clock, it passed before only because
the database's clock was an hour behind). Still open: the admin endpoint (postponed) and the front end's
`/verify-email` page. (Deleting never-verified accounts, also open then, was built as step 3 of
[Delete my account](#delete-my-account-erase-the-person-keep-the-anonymous-history), `4dee62f`.)

### Delete my account: erase the person, keep the anonymous history

*2026-12-29*

**Question:** "How do you want to do the delete my account step? What is your approach?" Required by the Swiss data
protection law (nDSG, like the GDPR's right to erasure) before real users. Bookings, notifications and verification
links point to the user; reset links hold the email.

| Approach | What happens | Verdict |
|---|---|---|
| Hard delete | the user row and everything attached disappear | no: past bookings vanish from the cinema's history, future ones leave seats in a broken state |
| Soft delete (a flag) | hidden, but name, email and address stay | no: that is not deletion |
| **Anonymize** | the row stays as an empty shell, every personal detail overwritten | **chosen**: the person is gone, bookings keep a valid owner, seat counts stay right |

**What deleting does**, in one transaction (`DELETE /api/v1/users/me` with the password, 204): asks the password
again (a session left open must not be enough for something final); cancels the future bookings that can still be
cancelled, through the normal cancellation (same locks, seats sold again); deletes notifications, verification and
reset links; overwrites email (`deleted-<id>@invalid`, so the address can register again), name and address, and the
password with a hash of a random key nobody knows; raises the token version, so every token stops working at once;
records `deleted_at` (V9, only adds a column). Logs keep only the user id, as before.

**Asked:** "What is this anonymous row?" The user's own `user_info` row: same id, every personal field overwritten
(e.g. Alice, id 42, becomes "Deleted user", `deleted-42@invalid`, no address). It stays because every booking must
point to an existing user (`booking.fk_user_id`); deleting the row would mean deleting her bookings and the cinema's
seat history with it. Registering again with her address creates a new row with no link to the old one.

**Asked:** "Why not keep all the data in its real form? Is it not the standard approach?" That is a soft delete. As a
permanent state it is not allowed for an account the user asked to delete: the nDSG (and the GDPR) allow personal
data only as long as its purpose lasts, and users can demand its erasure; a hidden flag is not erasure. The only
exception is a legal duty to keep records (accounting: 10 years), which would apply to payment records once there
are payments, and only to those. Keeping it also exposes people who left in any data breach, and the nDSG can fine
the responsible person. Big products soft delete only for a grace period (e.g. 30 days to undo), then anonymize or
delete; here immediately, as decided. Copies made before a deletion (database backups, the mail provider's records)
are not touched by it: to mention in the privacy notice.

**Asked:** "Why do we have some logic in the user model?" `User.anonymize` holds only what "deleted" means for the
user's own fields, which must always change together (no wiping the email but forgetting the address), next to the
fields a future change would add. The service does the process: password, admins, bookings, other tables, the
transaction. The same split as `Booking.cancelByCustomer` and `ShowSeat.release` (a rich domain model; the
alternative keeps all rules in services, also common). "Yes keep it."

**Decisions** (2026-12-29, "I liked the deletion of the accounts proposed idea"):
- Future bookings within the 12-hour cutoff: kept, anonymous ("keep them, anonymous"), like any booking that can no
  longer be cancelled. Not chosen: cancel them anyway, or refuse the deletion until the show is over.
- Admin accounts: refused, 409 ("I'd refuse self-deletion"), so the cinema cannot lose its admins; the ADMIN_EMAIL
  account would be created again at the next restart anyway.
- Immediately, no grace period ("immediately: it's simpler"): nothing to undo, no job that finishes deletions
  later. (The one scheduled job, for accounts never verified, is a separate thing: below.)
- Endpoint: `DELETE` on the user's own resource, so CORS now allows DELETE.

**Steps:** 1. the deletion itself (`918f494`); 2. a confirmation email to the old address ("Your account was deleted",
which also warns the real owner if someone else did it; sent after the deletion commits, so a failed one sends
nothing; `63941d1`); 3. a daily job that removes accounts never verified (below, `4dee62f`); 4. a read-through of
the docs so they all agree.

**Status:** done 2026-12-29. Jenkins build #9 green (348 tests, e2e 61 with 1 skipped, smoke 5 with 1 skipped) and
deployed to the local cluster, where V8 and V9 were applied.

**Accounts never verified** (step 3, "yes start step 3 with 7 days"): they cannot log in, but hold personal data for
no purpose (nDSG), keep the address taken (a mistyped or someone else's address answers 409 to its real owner), and
pile up (bots, abandoned sign-ups). A daily job (`@Scheduled`, 3:00 cinema time) removes those still unverified
**7 days after their last verification email** (not 30: a mistyped address would stay blocked for a month). Counted
from the last email, since the app has no registration date and a "send again" fairly gives 7 more days; an account
with no link at all (registered on the version before verification) goes too. Deleted, not anonymized: they never
logged in, so nothing must be kept. Never an admin or an account with bookings or notifications (possible in theory:
unverified accounts could log in for a short time before login was refused for them). The delete checks again that
each account is still unverified and has no newer link, so one that verifies or asks for a new link at that moment
stays. No email to them: the address was never confirmed and may be a stranger's. Every copy of the app runs the job;
deleting what another copy already deleted changes nothing, so no extra locking (ShedLock) is needed.

**Review afterwards** ("make sure the changes for the delete account are correct and dev ready and perfect"): found
that a profile edit, password change or reset in progress could write the old row back over a deletion, undoing it
(proven with a test before fixing); fixed with a version on the user row:
[Optimistic locking for the user row](#optimistic-locking-for-the-user-row). Accepted and left as they are:
- A booking made at the same moment as the deletion stays as an anonymous future booking, its seat sold, like one
  within the 12-hour cutoff; no personal data remains. Preventing it would lock the user on every booking.
- A resend arriving at the very second the 3:00 job removes that account answers 409; the account had been untouched
  for 7 days.
- The job removes all qualifying accounts in one go; to split into batches only if very many (bots) ever pile up.

Also found: a password reset request for a deleted account's `deleted-<id>@invalid` address created a link and tried
to email it (Mailjet refuses `.invalid`, using quota and logging an error). Fixed ("yes start the password reset fix
for deleted accounts"): looking an account up by email skips deleted ones, so the request answers 202 like for an
unknown address, with no link and no email. Done in the lookup, not only in the reset endpoint, so every flow that
starts from an email (reset, resend, login, a later email change) treats a deleted account as absent. Registering
the placeholder address still answers 409, from the unique key on email.

### Optimistic locking for the user row

*2026-12-29*

**The bug:** Hibernate saves the whole row it read. A profile edit that read the account just before a deletion
committed saved afterwards and wrote the old email, names, address, password and token version back, and cleared
`deleted_at`: the deletion was undone, old tokens worked again, yet the "account deleted" email had gone out. Two
deletions at once both succeeded and sent two emails. A test reproduced it (the row came back with the original
email). Rare (two requests of the same person within a fraction of a second, e.g. two tabs), but erasure must stick.

**Fix:** `@Version` on `User` (V10 adds `version BIGINT NOT NULL DEFAULT 0`; only adds a column, an older app version
ignores it): every save checks that the row still has the version it read and raises it, so a save from an outdated
copy changes nothing and fails with 409 "Someone else is changing the same data right now. Please try again." (the
existing handler for concurrency failures). Trying again then gets 401 "Please log in again", as the deletion signed
everyone out. Either order ends deleted: if the edit commits first, the deletion gets 409 and succeeds when tried again.

**Asked:** "I did not understand the bug, why do we suddenly need a version?" The weakness was old (a password change
and a profile edit at the same moment could already overwrite each other, losing a name change); deletion is the
first change that must never be undone. Not enough: saving only the changed columns (`@DynamicUpdate`) still writes
the edited names over "Deleted user"; checking "is it deleted?" before saving has the same race.

**Asked:** "We use pessimistic locking everywhere, why optimistic now?" Chosen per table by how often writes collide.
Seats, shows and screens: many people at once, so they wait for a lock and get a clear answer, and scheduling guards
rows that do not exist yet, which only a lock can. The user row: only its owner writes it, a collision is nearly
never; a lock there would mean every writer (profile, password, reset, verification, deletion, later email change)
loading it with a locked read and checking "deleted?" afterwards, and one forgotten writer brings the bug back. The
version check covers every save, future ones too, with no code in the services. The same compare-and-set idea as the
resend limit's conditional update ("is it correct to lock the row? I don't think so").

**Asked:** "How do other apps handle a delete in one tab and an edit in another? Should the delete succeed and the
update fail with try again or log in again?" Yes: the deletion ends every session, the other tab's next request gets
"log in again". A request already past the login check is caught by a version check on save. A 409 "try again" rather
than "log in again" for that rare case: trying again leads to the 401 anyway, and telling the two causes apart would
need code in every writer.

**Asked:** "Is it the correct approach, will it not break other places, is it standard?" Standard: in JPA since 1.0
(2006), documented by Hibernate as the way to do optimistic locking. Every writer of `user_info` checked: registration,
profile, password change and reset, verification and deletion work unchanged; the 3:00 job's bulk delete skips the
check but re-checks its own conditions; reads, bookings and notifications pointing to the user do not save it; tests
that change the row with SQL do not touch the column. One place broke and was fixed: AdminBootstrap verified and
promoted with two saves of the same object outside a transaction, so the second save had an outdated version and the
app would not start (shown by a test). It now does both in one transaction, and if the account changed in between,
such as another copy of the app starting at the same moment and promoting it (UAT 2, prod 3 replicas), it reads it
again and tries once more.

**Asked:** "Research which websites use this approach." Companies do not publish their user tables, but they document
the same mechanism for the same problem (two writers, one record):
- GitLab: a Rails `lock_version` column on issues and merge requests, added, reverted (migration over an hour), added
  again with default 0 ([MR 5146](https://gitlab.com/gitlab-org/gitlab-foss/-/merge_requests/5146),
  [issue 16621](https://gitlab.com/gitlab-org/gitlab/-/issues/16621)). MySQL 8 adds this column instantly.
- Kubernetes: every object's `resourceVersion`, a stale update gets 409 and clients re-read and retry
  ([Gardener docs](https://github.com/gardener/gardener/blob/v1.48.0/docs/development/kubernetes-clients.md)).
- Google: `etag` on resources, a stale update or delete gets ABORTED (409) ([AIP-154](https://google.aip.dev/154)).
- AWS DynamoDB: a version attribute, recommended as a best practice
  ([AWS docs](https://docs.aws.amazon.com/amazondynamodb/latest/developerguide/BestPractices_OptimisticLocking.html)).
- Microsoft (Dataverse, Cosmos DB, Azure Search): `ETag` with `If-Match`, 412 on a stale update, named "lost update"
  ([Dataverse](https://learn.microsoft.com/en-us/dynamics365/developer/webapi/perform-conditional-operations-using-web-api),
  [Cosmos DB](https://learn.microsoft.com/en-us/training/modules/perform-cross-document-transactional-operations-azure-cosmos-db-sql-api/5-implement-optimistic-concurrency-control)).
- Atlassian Confluence: a page update must send the version it read plus one, else 409
  ([community](https://community.atlassian.com/t5/Confluence-questions/HTTP-error-409-with-REST-API/qaq-p/797717)).
- Wikipedia (MediaWiki): the "edit conflict", an edit names the revision it started from.
- Hibernate: [Locking](https://docs.hibernate.org/orm/5.2/userguide/html_single/chapters/locking/Locking.html).

The same sources draw the line used here: optimistic where collisions are rare, locks where they are common (a common
rule of thumb, not a vendor figure: above roughly 10 to 15% collisions, locks do better).

**Tests:** the edit-during-deletion timeline (the edit fails, the account stays deleted); two deletions at once (one
204, the other 409 or 401, one email); AdminBootstrap promoting a registered unverified account, and two instances
starting together. Each was checked to fail without its fix.

### Edit profile now; email change later

*2026-12-27, `4d97857`*

`PUT /api/v1/users/me` changes first name, last name and address. Changing the email waits for email verification,
so a new address is confirmed before it is used.

---

## Code and process

### The name: Kinobula

*2026-12-29*

**Request:** "I want to change the package name to com.srb.kinobula. I want to keep the website name kinobula.com;
also change the project name to kinobula." The old name came from the laundry-slot app this started as; Kinobula
fits a cinema.

**Decisions** (asked before starting):
- **Two steps** ("Two steps"). Step 1: what the code and users see. The base package `com.srb.kinobula`, the Maven
  project `com.srb:kinobula`, the main class `KinobulaApplication`, the app name and log prefix, the email subjects
  and texts, the startup banner, the JWT issuer and audience (`kinobula`, `kinobula-api`), the test mail domain and
  the docs. Step 2, separately: the infrastructure names. Not chosen: everything in one change (larger and riskier),
  or never renaming the infrastructure (users never see it, but two names confuse).
- **The `concurrency/` package**, the user's own uncommitted work inside the old package: moved along with only its
  `package` and `import` lines changed ("I move it, 2 lines only"), still uncommitted. Not chosen: leaving it to the
  user (local builds fail until fixed) or taking it out first.
- **The domain**: kinobula.com is not registered yet ("Not yet: placeholders"), so UAT and prod keep `example.com`
  placeholders (`kinobula.example.com`, `uat.kinobula.example.com`), to become `kinobula.com` and `uat.kinobula.com`
  once it is; nothing points to a domain not owned.

**Effects of step 1:** the new JWT issuer and audience make tokens issued before the deploy fail the check, so
everyone logs in once more (during a rolling update, a token from an old pod is refused by a new one). The jar is now
`kinobula-<version>.jar`; the Dockerfile and Jenkins take `target/*.jar`, so they need no change. Done by the user
afterwards (2026-12-30): the GitHub repository is now `Saurabh-Singh-EC/kinobula` (the local remote and both Jenkins
jobs use the new URL), and the local folder moved out of iCloud to `~/Developer/kinobula`.

**Step 2** (2026-12-30): "go ahead with step 2 of the rename and I don't want any reference to old name, I don't care
if the data in mysql is lost, it's still not in dev." So no data was moved: the local database starts empty. Every
infrastructure name is now `kinobula`: the MySQL database and user (lowercase `kinobula`, like UAT and prod, since
MySQL on Linux treats database names as case-sensitive), the Compose project (and with it the volume
`kinobula_mysql_data`) and app container `kinobula-app`, the kind cluster and context `kind-kinobula`, the namespaces
`kinobula-local` and `kinobula-e2e`, the Helm chart `deploy/helm/kinobula` and release, the image, the Secret, the
Jenkins jobs `kinobula` and `kinobula-environment` and credential IDs `kinobula-*`, the Maven and Trivy cache volumes,
the e2e admin `e2e-admin@kinobula.local`, and the throwaway e2e clusters, now `kinobula-e2e-<build>` (the script still
refuses any other name, so it cannot touch the local cluster `kinobula`). The old name is gone from the repository;
only the git history still has it. `docker-compose.yaml` keeps a fixed `name: kinobula`: it equals the folder name
today, but without it a renamed folder would silently start on an empty database (the volume is named after the
project).

### Ownership: all rights reserved

*2026-12-29*

**Question:** "My backend app is public on GitHub, so anybody can take it and call it theirs. How do I have it on my
name, is there a license?" Copyright belongs to the author automatically from the moment the code is written (Berne
Convention, which Switzerland follows); nothing to register. A public repository without a license already means all
rights reserved: others may view it and fork it on GitHub (GitHub's terms), nothing more. A license does not make it
yours; it says what others may do. The git history, dated commits under the author's account, shows who wrote it
first. No license can stop copying in practice; it gives the legal ground to act, e.g. a takedown request to GitHub.

| Option | Others may | Fits |
|---|---|---|
| **All rights reserved** (chosen) | only look | a portfolio, keeping the option to sell or build a product |
| MIT / Apache-2.0 | use, change, sell, if they keep the author's name and notice | wanting the work used, with credit |
| GPL / AGPL | use, if what they build on it is open too | wanting it to stay open |
| Private repository | nothing, not even look | keeping it secret |

**Asked:** "What is the difference between all rights reserved and MIT?" Both keep the author's name on it and make
"calling it theirs" infringement. With MIT anyone may copy, run, change and sell it as long as the notice stays, and
cannot hold the author liable; with all rights reserved every use beyond viewing needs permission. Switching from all
rights reserved to MIT later is possible at any time; the other way round does not take back copies made under MIT.

**Decision:** "go with all rights reserved": a `LICENSE` file saying so (viewing only, use needs written permission,
no warranty) and a README section. Noted: the commits are AI-assisted (`Co-Authored-By: Claude`); Anthropic's terms
give the output to the user, but in some countries purely AI-generated material is not protected by copyright, while
the human design, choices and review are; for a commercial use, ask a lawyer. General information, not legal advice.

### One change at a time, reviewed

*From 2026-12-15*

"Let's fix the issues one by one: you make the change, I review and approve. Make sure you don't introduce any
regression." Every change is explained, tested, shown, and committed only after approval; then pushed when asked.
Commits go straight to `main` (asked "what do you mean by committing to a new branch?": a branch allows review
before merging, but for a project developed alone `main` was chosen).

### Tests with every step, on a real MySQL

*2026-12-15*

Tests are added with each step, not at the end, and `./mvnw test` is the regression check. Unit tests (JUnit,
Mockito) for the rules; integration tests start the whole app against a **real MySQL in Docker (Testcontainers)**,
not H2, because H2 behaves differently on exactly what the app relies on: unique-key errors, locking and times.

**Question:** "Why do we need spring-security-test?" Not needed: the integration tests log in for real and use real
tokens. Each test creates its own data with unique names, so tests do not interfere.

### Standard approaches, no workarounds

*2026-12-17*

**Question:** "Why do we need a required-settings check? A production-grade app doesn't have this." Right: the custom
`RequiredSettingsCheck` was removed. Missing settings are caught by standard means: Spring Boot's own startup report
(`${DB_URL:}`), Helm's `required` and `values.schema.json` before anything is deployed, and the readiness probe,
which stops a broken version from receiving traffic. **Rule:** "I want to follow the standard industry approach, so I
don't want workarounds." The code was audited for other hand-made workarounds, and the rule applies to every change.

### Comments only where the why is not obvious

*2026-12-17*

"I don't want a comment for every single line." Comments explain a non-obvious reason or a decision we discussed;
no comments that repeat the code, and no unnecessary files or code.

### Package by layer, base package `com.srb.kinobula`

*2026-12-16, `6edaec2`; 2026-12-27*

**Question:** "Does the package structure follow industry standards?" Package-by-feature was offered; **decision:
keep package-by-layer** (`controller`, `service`, `repository`, `model`, `dto`, `security`, …), fix only misplaced
classes, and rename the base package to `com.tdd` ("I want to make it com.tdd"). Confirmed again on 2026-12-27: no
grouping by feature; a round of renames and moves only. *2026-12-29:* the base package became `com.srb.kinobula` with
the app's new name: [The name: Kinobula](#the-name-kinobula).

**Question:** "Why are there many DTO packages?" **Option A:** DTOs grouped by business area (`dto/user`,
`dto/catalog`, `dto/booking`, `dto/notification`), so a request sits next to its response; not one flat package, not
split into request/response.

**Question:** "Is the use of records correct?" Yes: every DTO is an immutable record with a clear name. Records print
all fields in `toString()`, so the ones holding passwords or tokens override it.

### Formatting on save, no build check

*2026-12-27, `04b7b40`, `b6cb0db`*

**Questions:** "What is Spotless with palantir-java-format? Do we run a Maven command every time? Why does the build
need to check?" **Decision:** "I don't want the build to check and fail because the format is a bit wrong, I only want
formatting done on saving." The editor formats on save (palantir-java-format in IntelliJ, `.editorconfig`, 120
columns); no Spotless, no build check, no one-time reformat: existing files get formatted as they are edited. (Asked
again later how to format the old code at once: a one-time run with a `.git-blame-ignore-revs` entry is possible;
not done.)

### Destructive database changes go in steps (expand/contract)

*2026-12-27*

**Question:** "What do you mean by destructive migrations?" A migration that removes or changes something the running
code still uses. With real traffic it is split into add the new, switch to the new, remove the old, so old and new
versions both work during a deploy. Additive changes go in one step. The rule is in
[deployment-notes.md](deployment-notes.md) (Flyway section), and every migration is checked against it.

---

## Deferred decisions

Discussed, understood and postponed on purpose. Each has its reasoning above or here.

**Real logout with server-side sessions (option B)**, *2026-12-27.* Today logout only means the browser forgets the
token. Asked: "Normally, after logout the user needs the password again. Is that standard? Do these systems store
session data? Then our app is not stateless." Yes, they store something, and that is the only way to log someone out
for real. The app stays stateless where it matters: sessions live in MySQL, not in an app's memory, so any copy can
answer any request. Plan: a `user_session` table; the access token stays a JWT with a session id, checked on each
request; the refresh token becomes a random string (only its hash stored), rotated on each use, with reuse ending the
session; `POST /auth/logout` (refresh token in the body, always 204) and `POST /users/me/logout-all`; a password
change ends all sessions. Asked: "So will we not have JWT then?" We keep JWTs for the access token (signature,
identity, standard header); only the refresh token stops being one, since the server looks it up anyway. Recommended
choices: fixed 5-day session, 30-minute access token, no device list yet. In two steps (sessions and logout, then
rotation). "I don't want to do this change now. I want to understand it first."

**Admin endpoint "verify this user's email"**, *2026-12-29.* Recommended for users whose verification email never
arrives; "I don't need the admin endpoint for now". See
[Email verification](#email-verification-no-login-until-the-email-is-confirmed).

**Rate limiting**, *found 2026-12-29.* Nothing limits how often a request can be repeated: reset emails can be
requested again and again for someone else's address (flooding their inbox and using up the Mailjet quota), and
passwords can be guessed at the login without limit. For reset emails: at most one per account every few minutes
(e.g. 2), still answering 202. Planned before the app faces the internet.

The plan (explained 2026-12-29): two layers, as usual. **Per IP address at the edge** (Ingress, API gateway or cloud
firewall in UAT and prod), not in the app, which only sees the proxy. **Per account in the app**, because only the
app knows which account a request is about: a 2-minute cool-down for reset emails (the reset table already records
when the last link was made), and after 5 wrong passwords in a row for one email, 15 minutes of 429 Too Many
Requests with `Retry-After`. Counted per email also for emails without an account, so "locked" reveals nothing, and
stored in MySQL (a new table), because counters in memory would count separately in each copy of the app and reset
on restart. The trade-off: someone can lock a victim's login for 15 minutes on purpose, so the lock is short and the
reset email still works. Not used: in-memory limiters, Redis (a new server for two rules), per-IP limits in the app,
permanent lockout. "I don't want to do this at the moment" (2026-12-29); the verification email's resend already has
its own 2-minute limit.

**Search and filter for films** (by language, genre, text), for the front end's browsing page. Left out of the first
version on purpose. By date is done: [a day's programme](#browsing-for-the-front-end-a-days-programme-and-upcoming-movies)
(2026-12-30).

**Edit a movie** (admin), *2026-12-31.* A movie cannot be changed after it is created, so a banner, poster or
description can only be given at creation. Needed once real movies are entered.

**Email change**, with verification of the new address. (Delete my account, also on this list before, was built
on 2026-12-29: [Delete my account](#delete-my-account-erase-the-person-keep-the-anonymous-history).)

**Front end: Angular** (leaning), *2026-12-26/27.* Compared with React: Angular is a complete framework with one
standard way, dependency injection and services, familiar coming from Spring; React has the biggest community and
more freedom. Angular builds into static files served by an nginx container in the same cluster, built and deployed by
Jenkins like the backend. Open: one address through an Ingress (recommended, matches UAT and prod) or two addresses
with CORS. **A separate project** (2026-12-30): "I don't want front end changes to be done in this backend project. I
want to keep them separate and interact." The two meet only through the API and its OpenAPI spec (see
[API documentation](#api-documentation-generated-in-the-backend-off-in-prod)); each has its own build, image and
Jenkins job. Needed before it, both done: the API documentation (2026-12-30) and `PUT` in CORS (see "API
conventions").

**Also later:** several cinemas, payments and seat holds,
Spring's OAuth2 resource server with a central login system.
