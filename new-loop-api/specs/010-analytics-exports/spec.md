# Spec 010 — Analytics exports: monthly arrivals and load vs unload

Status: approved (owner, 2026-12-11; delegated: "proceed without stopping for approvals", the defaults
taken are listed under "Assumptions / open questions")

<!-- Keep the "Status:" line and the [NEEDS CLARIFICATION] markers literal: commands search for them. -->

## Context and goal
The plant uses the "Repartos" statistics page (spec 006). Two requests came from the plant (Trello card
"Loop analíticas"):

1. **Carga vs Descarga (load vs unload).** They want to know whether a route is carrying too much and how
   much extra: what the truck was loaded with against what came back full (unsold).
2. **Monthly arrivals by hour range.** Today the routes behind each arrival hour are only available one
   day at a time. The plant needs the whole month, one line per arrival, ordered by day and then by route
   (01/12: RTO 1, RTO 2, …; 02/12: …), to see who arrived after 19:00 and raise non-conformities. It does
   not need to be shown on screen, only exported.

The web panel builds the export files itself. This spec only covers the data the system exposes for them.

## Users / actors
- **Plant manager** (panel, admin or supervisor role): exports the data.
- **Controller** (mobile app): makes the exit and entry controls the data comes from.

## User stories
- US-1. As a plant manager, I want every arrival of a month with its day, route and time, ordered by day
  and route, so that I can list who arrived after 19:00 and raise non-conformities.
- US-2. As a plant manager, I want, per route and day, what was loaded and what came back full of each
  product, so that I can see which routes carry too much and how much extra.

## Definitions
- **Argentina time**: every date and time below is in `America/Argentina/Buenos_Aires` (UTC-3).
- **Arrival**: a non-cancelled ENTRY stock control (same definition as specs 004 and 006). Its **day** is
  its control date; its **arrival time** is the time of day it was created.
- **Trip**: a route on a control date. The EXIT control and the ENTRY control of the same trip share the
  control date.
- **Complete trip**: a trip with at least one non-cancelled EXIT control and at least one non-cancelled
  ENTRY control.
- **Loaded**: units of a product in the trip's EXIT control (its total quantity).
- **Returned full**: full units of a product in the trip's ENTRY control (its full quantity).
- **Equipment product**: a product marked "full equals total" (pallets, racks, carts, crates). It is not
  load.
- **Route order**: routes ordered by the number in their code, ascending (2 before 10); routes whose code
  has no number come after, alphabetically.
- **Range**: same rules as spec 006: missing ends default to the current week (Monday to Sunday); at most
  92 days. Both exports filter by control date.

## Functional requirements (EARS)

### Arrivals export
- FR-1: WHEN the arrivals of a range are requested, THE SYSTEM SHALL return one row per arrival in the
  range with: day, route code, branch name and arrival time (hours, minutes and seconds).
- FR-2: THE SYSTEM SHALL order the arrival rows by day, then by route order, then by arrival time.
- FR-3: THE SYSTEM SHALL return the resolved range (first and last day) with the rows, and an empty list
  when there are no arrivals.

### Load vs unload
- FR-4: WHEN the load balance of a range is requested, THE SYSTEM SHALL return one row per complete trip
  in the range and product, with: day, route code, branch name, product code, product name, loaded and
  returned full.
- FR-5: IF a trip in the range is not complete (it lacks a non-cancelled EXIT or a non-cancelled ENTRY),
  THEN THE SYSTEM SHALL leave it out.
- FR-6: THE SYSTEM SHALL leave equipment products out of the load balance.
- FR-7: IF a product of a complete trip has loaded = 0 and returned full = 0, THEN THE SYSTEM SHALL leave
  that row out.
- FR-8: WHEN a product appears in only one of the two controls of a complete trip, THE SYSTEM SHALL
  return it with zero on the missing side.
- FR-9: THE SYSTEM SHALL order the load balance rows by day, then by route order, then by the product's
  display order and then its name.
- FR-10: THE SYSTEM SHALL return the resolved range with the rows, and an empty list when there are none.

### Scope and access (same as spec 006)
- FR-11: IF a user without the admin or supervisor role requests either export, THEN THE SYSTEM SHALL
  deny access (403); IF nobody is authenticated, THEN THE SYSTEM SHALL answer 401.
- FR-12: WHILE the requester is an admin, THE SYSTEM SHALL return data for every branch, or for the
  branch they pick.
- FR-13: WHILE the requester is a supervisor, THE SYSTEM SHALL return data only for their own branch,
  whatever branch they ask for; IF the supervisor has no branch, THEN THE SYSTEM SHALL deny access.
- FR-14: IF the range ends before it starts or is longer than 92 days, THEN THE SYSTEM SHALL reject the
  request with a clear message (400).
- FR-15: THE SYSTEM SHALL keep both exports closed to the read-only roles (VISUALIZADOR, CLARKISTA).

## Non-functional requirements
- NFR-1: Both exports SHALL be read-only: no new stored data, no schema change, no new dependency.
- NFR-2: Dates and times SHALL be read as stored (Argentina time); no conversion through the JVM or
  database default zone.
- NFR-3: A 31-day range for all branches SHALL answer in under 5 seconds on the production data
  (measured after deploy).

## Edge cases
- An ENTRY whose items are all zero ("Vino sin carga": the catalog is stored zero-filled; an ENTRY with no
  items at all behaves the same): the trip is still complete; products of its EXIT show returned full = 0.
- A trip with only equipment products, or with every quantity at zero: complete, but it yields no rows.
- A cancelled EXIT redone: only the non-cancelled one counts.
- Two routes with the same number in different branches ("Rto 5" and "RTO 5"): ordered by code, then by
  branch name.
- A route code with no digits ("Especial"): after every numbered route.
- An ENTRY created on a later calendar day than its control date: it is listed under its control date
  with its time of day.
- An arrival created today: it is listed as soon as the ENTRY exists.

## Out of scope
- Building CSV or Excel files (the panel does it) and any panel screen.
- Deciding the threshold for "too much load" or computing percentages: the export gives the two
  quantities; the panel or the plant derives the rest.
- Flagging arrivals after 19:00: the export gives the time; the plant filters.
- GPS gate times (the arrival time is the ENTRY control's time, as in spec 006).
- Changing `GET /performance/routes`.

## Assumptions / open questions
Confirmed by the owner (2026-12-12): A-1 (surplus = returned full over loaded; the panel's 15 % / 30 %
thresholds are right) and the arrival time (the ENTRY control time is the time the route arrived at the
plant, good enough for the after-19:00 non-conformities).
None blocks the plan. These defaults were taken without asking (owner's instruction) and can be revisited:
- A-1. "Too much load" is read from **returned full** (unsold full units) against **loaded**. Exchanges
  and empties are not part of this export.
- A-2. The load balance is per product, in the units the controls store (no conversion to bulks, litres or
  kilos, and no per-trip total).
- A-3. Trips are matched on the same control date for EXIT and ENTRY (how the controls are recorded
  today). A trip whose ENTRY was recorded under another date is treated as not complete.
- A-4. The business allows one live EXIT and one live ENTRY per trip. If the data ever holds more than
  one, their quantities are added for the load balance, and each ENTRY is its own arrival row.
- A-5. The number of a route is every digit in its code read as one number, the rule the rest of the
  metrics already use ("Rto 179" → 179).
- A-6. The route code and the branch name are the current ones (a renamed route shows its new code for
  past days), as in the arrivals of spec 006.
- A-7. The arrival time is cut to the second and carries no date; the day column is the control date.
- A-8. The same 92-day limit and current-week default as spec 006 apply; a calendar month always fits.
- A-9. No pagination: a month of all branches is returned in one answer (the panel needs every row to
  build the file).
