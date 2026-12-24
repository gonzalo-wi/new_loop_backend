# Spec 011 — Route order in pending arrivals and control lists

Status: approved

<!-- Keep the "Status:" line and the [NEEDS CLARIFICATION] markers literal: commands search for them. -->

## Context and goal
Two requests from the plant, agreed with the owner (2026-12-24):

1. **Pending arrivals in route order.** The "pending arrivals" list (routes still on the street) comes in
   no particular order. Controllers check it route by route, so they want it by branch and then by route
   number ascending (Rto 1, Rto 2, ... Rto 10). The panel, its dashboard and the mobile app all show this
   list, so fixing the order where the list is produced fixes all of them, with no new app release.
2. **Control lists by route on request.** The panel lists entry and exit controls newest first. The plant
   wants to switch that list to route order (1, 2, 3, ...) across all its pages, keeping newest first as
   the default.

## Users / actors
- **Controller** (mobile app): checks which routes are still missing during entry controls.
- **Supervisor / admin / viewer** (panel): follows pending arrivals and browses entry and exit controls.

## User stories
- US-1. As a controller, I want pending routes listed by branch and route number so that I can check them
  in the same order the plant uses.
- US-2. As a panel user, I want to list entry or exit controls by route number so that I can find a route
  quickly, and still have newest first by default.

## Definitions
- **Argentina time**: every date and time is in `America/Argentina/Buenos_Aires` (UTC-3).
- **Route order (pending arrivals)**: the order already used by the statistics exports (spec 010): by the
  number in the route code ascending ("Rto 2" before "Rto 10"); codes without a number after,
  alphabetically ignoring case.
- **Route order (control list)**: route codes ascending as numbers when they share the same format (all
  digits, or the same prefix followed by digits: "2" before "10", "Rto 2" before "Rto 10"). See edge cases
  for mixed formats.
- **Arrival order**: today's list order, newest created first (or whatever sort the client asks for).

## Functional requirements (EARS)

### Pending arrivals order
- FR-1: WHEN the pending arrivals of a date are requested, THE SYSTEM SHALL return the pending routes
  ordered by branch name (ignoring case), then by route order (pending arrivals).
- FR-2: THE SYSTEM SHALL keep everything else of the pending arrivals unchanged: which routes are pending
  (matched by route and control date, cancelled controls excluded), fields, counters, date and branch
  filters.

### Control list order
- FR-3: WHEN the control list is requested without an order option, or with the arrival order option,
  THE SYSTEM SHALL keep today's behavior: the client's sort if given, otherwise newest created first.
- FR-4: WHEN the control list is requested with the route order option, THE SYSTEM SHALL order the
  controls by route order (control list) ascending, then by creation newest first, then by a stable unique
  key, ignoring any sort the client sends, so that pages do not overlap or skip controls.
- FR-5: WHILE the route order option is used, THE SYSTEM SHALL apply the same filters, page number, page
  size and totals as with the arrival order.
- FR-6: IF the order option has a value other than the two defined, THEN THE SYSTEM SHALL answer 400 with
  the usual invalid parameter error.

## Non-functional requirements
- NFR-1: No new app release is needed for FR-1 and FR-2; the panel needs a change only to offer FR-4.
- NFR-2: The pending arrivals order is testable without a database.
- NFR-3: No schema change and no change to stored data.
- NFR-4: Existing clients that do not send the order option see exactly today's control list.

## Edge cases
- No EXITs for the date: `totalExpected` 0, empty list (as today).
- Two pending routes of the same branch with the same number in different formats ("2" and "Rto 2"): ordered
  by code text, ignoring case.
- Control list, mixed formats (some codes "2", others "Rto 10"): shorter codes come first, so "2" < "10" <
  "Rto 2". Only same-format codes are guaranteed numeric order. Codes with leading zeros ("REP-001") order
  correctly when they have the same length.
- Control list in route order with no filter: the same route on several dates appears grouped, newest first.
- Route order with an unpaged request: same order, no paging.

## Out of scope
- Changing which routes count as pending. A report that a same-day exit is hidden from pending arrivals is
  being investigated with real data first: according to the current code, an EXIT loaded on the morning of
  D with control date D already shows as pending until an ENTRY dated D exists.
- The panel and app screens (the panel's order selector is a separate change in `new-loop-front`).
- The 21:00 Aguas date issue reported together with these requests (separate analysis).
- Changing how control dates are assigned.

## Completion criteria
Every FR covered by a green unit test; `./mvnw test` green; API docs updated; after deploy, the pending
arrivals list on homologation shows routes in branch and route order.
