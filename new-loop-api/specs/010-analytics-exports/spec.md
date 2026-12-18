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
  load; since the 2026-12-18 change it is returned flagged `alwaysReturns`, not dropped (FR-6 amended).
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

### Change 2026-12-18 — load balance per product like the app
Request from the client (IVESS, Trello "Analiticas Loop"): the load balance export must show quantities per
product as the Loop app shows them, who controlled, whether the truck was ordered, the disposable products,
and must not count the products that always come back (3 Cajón de soda, C Canasta de soda, N1 Cajón de soda
0.6L, N Cajón de agua 0.5L, ZC Carro, ZR Rack, PM Pallet de madera: they leave and come back, so their
balance is always 100 %). Additive, with one exception: FR-4 to FR-10 keep their meaning except FR-6 (equipment rows are now returned,
flagged `alwaysReturns`); the existing fields keep their names, order and scope; the arrivals export is untouched.

- FR-16: THE SYSTEM SHALL add to each load balance row `productOrder`, the product's display order, so the
  client can sort products as the app does.
- FR-17: THE SYSTEM SHALL add to each load balance row `productType` (`RETORNABLE` or `DESCARTABLE`).
- FR-18: THE SYSTEM SHALL add to each load balance row `alwaysReturns` = true WHEN the product code is in the
  configured list of always-returning products (property `loop.analytics.load-balance.always-return-codes`,
  default `3,C,N1,N,ZC,ZR,PM`; entries trimmed, matched ignoring case; empty or blank entries ignored), false
  otherwise. THE SYSTEM SHALL still return those rows (the client filters them); it never hides them.
- FR-19: THE SYSTEM SHALL add to each row `exitControllerName` and `entryControllerName`: the name of the user
  who made the trip's EXIT / ENTRY control, or null WHEN that control has no controller recorded or does not
  exist.
- FR-20: THE SYSTEM SHALL add to each row `exitTruckOrdered` and `entryTruckOrdered`: the `truckOrdered` flag of
  the trip's EXIT / ENTRY control, or null WHEN that control does not exist.
- FR-21: THE SYSTEM SHALL repeat the trip-level fields of FR-19 and FR-20 on every product row of the same trip.
- FR-22: THE SYSTEM SHALL return DESCARTABLE products like any other product (loaded and returned full, same
  rules FR-6 and FR-7); the type does not filter anything.
- FR-6 (amended 2026-12-18): THE SYSTEM SHALL NO LONGER leave equipment products out; THE SYSTEM SHALL return
  them like any other product (same FR-7 rule) with `alwaysReturns` = true. Why: the client wants every product
  with its quantities in the per-trip export; the panel already ignores `alwaysReturns` rows in its counts, so
  the figures do not change for the new panel (the old panel sums every row, see Rollout), and the filter would have hidden quantities the client asked to see.
- FR-18 (amended 2026-12-18): `alwaysReturns` is true WHEN the code is in the configured list OR the product is
  equipment (`fullEqualsTotal`), false otherwise.
- FR-23: THE SYSTEM SHALL keep the rule that a product appears only when loaded > 0 or returned full > 0;
  always-returning products follow it too (they appear with `alwaysReturns = true`).

Notes: only complete trips are returned (FR-5), so both controls exist and `exitTruckOrdered` /
`entryTruckOrdered` are never null in practice; they are typed nullable to keep the contract stable if FR-5
ever changes. If a trip holds duplicated live controls (A-4) the trip-level fields come from the first one read.
The always-returning list is a property and not a product column on purpose: a column needs a Flyway
migration, and no schema change is made without the owner's approval. Equipment products (`fullEqualsTotal`,
today 3, ZC, ZR, PM) used to be dropped by FR-6; they are now returned and flagged by the `fullEqualsTotal`
rule, and the list also covers C, N1 and N, which are not equipment for the app. The flag therefore stays right
even if the property is emptied.

## Non-functional requirements
- NFR-1: Both exports SHALL be read-only: no new stored data, no schema change, no new dependency (the 2026-12-18
  change included: no migration).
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

### Added by the 2026-12-18 change
Defaults decided by Claude, pending owner confirmation:
- A-10. The always-returning products are the seven codes the client named (`3,C,N1,N,ZC,ZR,PM`), kept in a
  property with that default. Changing the list needs a restart, not a release. Not a column (see above).
- A-11. They are flagged (`alwaysReturns`), not removed: the client decides what to do with the flag, and
  nobody loses data. If the owner prefers them dropped server-side, it is a one-line filter.
- A-12. "Who controlled" is the `name` of the user in the control's `controller_id` (the display name used for
  users elsewhere); null when the control has no controller or the user no longer exists.
- A-13. `productOrder` is the product's `displayOrder` as stored (the app's order); the response order stays
  FR-9.
- A-14. DESCARTABLE products need no special handling: nothing filtered them out, and FR-22 pins it.
- A-15. Equipment is returned with `alwaysReturns = true` even if its code is not in the list (FR-6 amended).

### Rollout (2026-12-18 change)
The production panel sums every row of the load balance. This backend alone would add the equipment rows
(3, ZC, ZR, PM) to its figures and inflate them. Deploy the new panel first (it works with the old backend, which
sends no `alwaysReturns`) or both together; never the backend alone.
