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
