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

Bookings and cancellations use READ COMMITTED, so the checks see what committed while they waited, and wait at most
5 seconds for a lock (`innodb_lock_wait_timeout`); a timeout or deadlock becomes 409 "try again".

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

### Open points

- **Two admins scheduling overlapping shows on one screen at the same moment** could both pass: the overlap check
  is "check, then insert". The planned fix is to lock the screen row while scheduling; it is not built yet.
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
Only `GET` and `POST`, `Authorization` and `Content-Type`, no cookies.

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
allow-list per list, one-based page numbers (one setting), keyset paging for very deep pages, an index on
`showtime(start_time)` for the admin list once there are many thousands of shows, and `Slice` instead of `Page` to
skip the count for a huge "load more" list.

### Open points

- **API documentation (OpenAPI with Swagger UI)** was planned before the front end: generated from the controllers,
  on locally and in UAT, off in prod, so a front end can generate a typed client. It is not built yet.
- **CORS allows only `GET` and `POST`**, but editing the profile (`PUT /api/v1/users/me`, added on 2026-12-27) uses
  `PUT`, so a browser front end on another address would be refused there. `PUT` needs to be added to the allowed
  methods.
- Possible later, when a front end needs them: a `Location` header on 201 responses, `expires_in` in the login
  response.
