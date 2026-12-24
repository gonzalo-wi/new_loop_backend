# Plan 011 — Route order in pending arrivals and control lists

Status: approved

Spec: `specs/011-route-order-and-pending-arrivals/spec.md`.

## Where it lives
The existing `stockcontrols/` package, same layering as today: controller → service (interface + impl) →
mapper → repository / specification. The pure order goes to a new `stockcontrols/domain/` package, the same
way spec 010 put its rules in `performance/domain/` (no Spring, no queries, unit-testable). Route order
reuses `performance.domain.RouteCodeOrder` (spec 010) as is; other packages already depend on
`performance.domain.RouteNumber`, so this adds no new kind of dependency.

## Contract (the panel is built against it)
- `GET /stock-controls/pending-arrivals?date&branchId` — same request, response shape and matching. Only
  `pendingRoutes` changes: ordered by `branchName` (ignoring case) then by route code number ("Rto 2" before
  "Rto 10", codes without a number last, alphabetically).
- `GET /stock-controls` — new optional query param `order`:
  - `CREATED` (default, also when omitted): today's behavior; the Pageable `sort` is honored, default
    `createdAt,desc`.
  - `ROUTE`: route code ascending as a number for same-format codes (`length(route.code)` asc, then
    `route.code` asc), then `createdAt` desc, then `id` asc. The `sort` param is ignored; `page` and `size`
    are honored; filters, `totalElements` and `totalPages` are the same as with `CREATED`.
  - Any other value (including lowercase `route`) → 400 `"Invalid value for parameter 'order'"` (existing
    `MethodArgumentTypeMismatchException` handler).
  - Panel usage: `GET /stock-controls?type=EXIT&createdFrom=D&createdTo=D&order=ROUTE&page=0&size=100`.

## Files
New (main):
- `stockcontrols/domain/PendingArrivalOrder.java` — pure comparator of EXIT controls: branch name ignoring
  case (nulls last), then `RouteCodeOrder.COMPARATOR` on the route code. FR-1.
- `stockcontrols/entity/StockControlListOrder.java` — enum `CREATED`, `ROUTE` (request option, bound by
  Spring from the query string). FR-3, FR-6.

Changed (main):
- `stockcontrols/service/StockControlServiceImpl.java`
  - `getPendingArrivals`: sort the pending EXITs with `PendingArrivalOrder` before mapping. FR-1, FR-2.
  - `getAllControls(..., StockControlListOrder order, Pageable pageable)`: for `ROUTE`, build
    `PageRequest.of(page, size)` without sort (or `Pageable.unpaged()` when unpaged) and add
    `StockControlSpecification.orderedByRoute()` to the filters. FR-3 to FR-5.
- `stockcontrols/service/iService/StockControlService.java` — new parameter on `getAllControls`.
- `stockcontrols/repository/StockControlSpecification.java` — `orderedByRoute()`: sets
  `query.orderBy(asc(length(route.code)), asc(route.code), desc(createdAt), asc(id))` and returns a
  conjunction; it skips the `orderBy` when the query result type is `Long` (count query). FR-4.
- `stockcontrols/controller/StockControlController.java` — `@RequestParam(defaultValue = "CREATED")
  StockControlListOrder order` passed to the service. FR-3, FR-6.

Tests:
- `stockcontrols/domain/PendingArrivalOrderTest.java` (pure) — FR-1.
- `stockcontrols/service/StockControlServiceImplTest.java` — sorted `pendingRoutes` and unchanged counters
  (FR-1, FR-2); Pageable handling per `order` (FR-3 to FR-5).
- `stockcontrols/repository/StockControlSpecificationTest.java` — `orderedByRoute()` sets the four orders in
  sequence and leaves a count query unordered. FR-4.
- `stockcontrols/controller/StockControlControllerTest.java` (standalone MockMvc) — default `CREATED`,
  `ROUTE` bound, invalid value → 400. FR-3, FR-6.
- `stockcontrols/repository/StockControlRouteOrderRepositoryTest.java` (`PostgresIntegrationTest`, skipped
  without `LOOP_TEST_DB_URL`) — real SQL order and paging. FR-4, FR-5.

Docs: `API.md`, `docs/PENDING_ARRIVALS.md`, `CHANGELOG.md` `[Unreleased]`.

## Decisions
- **Pending order in Java with `RouteCodeOrder`.** Same order as the spec 010 exports, exact for every code
  format. Discarded: `ORDER BY` in the JPQL, which cannot sort by the number inside "Rto 10".
- **List order in SQL by `length(code), code`.** The list is paginated, so ordering must happen in the
  database. Exact for numeric codes and for codes sharing a prefix (the real data: "Rto N"). Discarded:
  `regexp_replace` on the code (Postgres-only function calls in the Criteria query, for a case that does not
  occur) and loading all rows to sort in Java (breaks paging).
- **`order` enum param instead of a `sort` property.** A `Pageable` sort can only name entity properties,
  not `length(...)`. `ROUTE` ignores `sort` so the client cannot produce an order that breaks paging.
- **Name `CREATED` for the default, not `ARRIVAL`.** The same list serves exits, where "arrival" is wrong;
  the panel can label it "Orden de llegada".
- **List route order without branch first.** The user asked for "reparto 1, 2, 3"; branch route ranges do not
  overlap. Pending arrivals keep branch first because that list is shown grouped by branch.

## FR coverage
| FR | Part |
|---|---|
| FR-1 | `PendingArrivalOrder`, `getPendingArrivals` |
| FR-2 | `getPendingArrivals` (matching and shape unchanged) |
| FR-3 | controller default + service `CREATED` path |
| FR-4 | `StockControlSpecification.orderedByRoute`, service `ROUTE` path |
| FR-5 | service `ROUTE` path (same spec, page, size) |
| FR-6 | enum binding + existing type-mismatch handler |

## Rollout
Backend first; it is backward compatible (old panel and APKs keep working, they just get the new pending
order). The panel's order selector ships after this backend is deployed.
