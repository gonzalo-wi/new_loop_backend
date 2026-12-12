# Plan 010 — Analytics exports

Status: approved (owner, 2026-12-11; delegated, see spec)

Spec: `specs/010-analytics-exports/spec.md`.

## Where it lives
The existing `performance/` package, same layering as spec 006: controller → service (interface + impl)
→ repository (`NamedParameterJdbcTemplate`), with ordering and pairing in pure domain classes. It reuses
`MetricsScope` (FR-11 to FR-13), `MetricsRange` (FR-14) and their exceptions, already mapped by
`GlobalExceptionHandler`.

## Contract (fixed with the panel — names must not change)
- `GET /performance/routes/arrivals?from&to&branchId` →
  `ApiResponse<{ from, to, arrivals: [{ date, routeCode, branchName, arrivedAt }] }>`;
  `date` is `yyyy-MM-dd`, `arrivedAt` is `HH:mm:ss`.
- `GET /performance/load-balance?from&to&branchId` →
  `ApiResponse<{ from, to, rows: [{ date, routeCode, branchName, productCode, productName, loaded, returnedFull }] }>`.

## Files
New (main):
- `performance/domain/RouteCodeOrder.java` — pure comparator for route codes: numbered codes first by
  `RouteNumber.of(code)`, then non-numbered; ties and non-numbered by code ignoring case, then by code;
  null last. FR-2, FR-9.
- `performance/domain/RouteArrivalsExport.java` — pure: `ArrivalRow` (branch name, route code, control
  date, created at) → sorted `RouteArrivalsResponse`; formats the time as `HH:mm:ss`. FR-1 to FR-3.
- `performance/domain/LoadBalanceCalculator.java` — pure: `ControlLine` rows → paired, filtered and sorted
  `LoadBalanceResponse`. FR-4 to FR-10.
- `performance/dto/RouteArrivalsResponse.java`, `performance/dto/LoadBalanceResponse.java` — records.
- `performance/repository/AnalyticsExportRepository.java` — two read-only queries. FR-1, FR-4, FR-12, FR-13.
- `performance/service/iService/AnalyticsExportService.java`, `performance/service/AnalyticsExportServiceImpl.java`
  — `@Transactional(readOnly = true)`; scope from `CurrentUserProvider`, range from the injected `Clock`.

Changed (main):
- `performance/controller/PerformanceController.java` — the two `GET` methods.

Tests:
- `performance/domain/RouteCodeOrderTest.java`, `RouteArrivalsExportTest.java`, `LoadBalanceCalculatorTest.java` (pure).
- `performance/service/AnalyticsExportServiceImplTest.java` (Mockito).
- `performance/repository/AnalyticsExportRepositoryTest.java` (`PostgresIntegrationTest`, skipped without
  `LOOP_TEST_DB_URL`).
- `common/security/SecurityConfigTest.java`, `ReadOnlyRoleAccessPolicyTest.java` — the new paths. FR-11, FR-15.

Docs: `docs/PERFORMANCE.md` (sections 5 and 6), `API.md` (two rows), `CHANGELOG.md` (Unreleased / Added).

## Queries
Both filter `sc.status <> CANCELLED`, `sc.control_date BETWEEN :from AND :to` and the scope
(`:allBranches OR sc.branch_id = CAST(:branchId AS uuid)`), like `RouteStatisticsRepository`. No `ORDER BY`:
the order is a domain rule.

- Arrivals: `stock_controls` (type ENTRY) joined to `routes` and `branches`: branch name, route code,
  control date, `created_at`. Leaner than the spec 006 arrivals query (no lateral exit lookup).
- Load balance lines: `stock_controls` (type EXIT or ENTRY) joined to `routes` and `branches`, **left**
  joined to `stock_control_items` (only EXIT lines with `total_quantity > 0` and ENTRY lines with
  `full_quantity > 0`) and then to `products`: type, branch name, route id and code, control date,
  product (id, code, name, display order, full-equals-total), total and full quantity. The left join keeps
  a control without such lines as one line with no product, so an ENTRY whose items are all zero ("Vino sin
  carga") still makes its trip complete.

`created_at` is a `TIMESTAMP` written in Argentina time (the JVM zone set in `main`): read as stored. NFR-2.

## Algorithms
```
RouteCodeOrder.compare(a, b):
  na, nb = RouteNumber.of(a), RouteNumber.of(b)
  numbered before non-numbered; both numbered: by number
  then by code ignoring case, then by code; null code last

RouteArrivalsExport.build(from, to, rows):
  sort rows by (controlDate, RouteCodeOrder(routeCode), arrivedAt, branchName)
  map → { date, routeCode, branchName, arrivedAt formatted HH:mm:ss }

LoadBalanceCalculator.calculate(from, to, lines):
  trips = group lines by (routeId, controlDate)
  for each trip:
    hasExit / hasEntry = any line of that type (with or without product)
    per product id: loaded += totalQuantity of EXIT lines; returnedFull += fullQuantity of ENTRY lines
  keep trips with hasExit and hasEntry
  rows = their products where not fullEqualsTotal and not (loaded == 0 and returnedFull == 0)
  sort rows by (date, RouteCodeOrder(routeCode), branchName, displayOrder, productName ignoring case, productCode)
```

## Security
`/performance/**` has no matcher of its own in `SecurityConfig`: it falls to
`anyRequest().access(ReadOnlyRoleAuthorizationManager)`, so it needs a valid token (401 otherwise), and the
read-only roles are denied because `ReadOnlyRoleAccessPolicy` is an allowlist that does not list
`/performance`. The new paths get the same treatment with no config change; tests pin it (FR-11, FR-15).
ADMIN / SUPERVISOR / other roles are decided by `MetricsScope` in the service, as for `/performance/routes`.

## Decisions
- **Pairing in Java, not SQL.** The "both controls", "equipment out", "zero rows out" and ordering rules
  are unit-tested without Postgres. Discarded: a `GROUP BY … HAVING` query with `SUM … FILTER`, shorter
  but only testable against a database.
- **New repository and service, not more methods on the route statistics ones.** The exports have their own
  DTOs and no shared computation with the statistics. Discarded: reusing `findArrivals`, which runs a
  lateral exit lookup the export does not need.
- **`arrivedAt` is a formatted string in the DTO.** The contract fixes `HH:mm:ss`; formatting in the domain
  makes it independent of the JSON library's defaults for `LocalTime` (fractions of a second).
- **Numeric-aware order reuses `RouteNumber`.** One rule for "the number of a route" across the metrics.
- **No `ORDER BY`, no pagination, no new index.** A month of all branches is roughly 6k arrivals and, at
  about 20 products per control, the unfiltered join would read in the order of 250k item lines, because every
  control stores the whole catalog zero-filled. The item join therefore keeps only the lines the balance uses
  (EXIT `total_quantity > 0`, ENTRY `full_quantity > 0`), so only real lines come back; the control row itself
  stays (LEFT JOIN), so an ENTRY whose items are all zero still completes its trip. If NFR-3 still fails on
  production data, the next step is to pre-filter complete trips in SQL (`EXISTS`), keeping the domain rule.

## Tests
- `RouteCodeOrderTest`: 2 before 10, numbered before non-numbered, non-numbered alphabetical ignoring case,
  same number tie by code, null last.
- `RouteArrivalsExportTest`: order by day → route → time, time format (seconds, fractions cut), empty.
- `LoadBalanceCalculatorTest`: pairing (only EXIT / only ENTRY dropped), empty ENTRY keeps the trip,
  equipment out, zero rows out, one-sided product, duplicates added, ordering, empty.
- `AnalyticsExportServiceImplTest`: admin all/one branch, supervisor own branch, supervisor without
  branch, other roles, range too wide, default week — for both methods.
- `AnalyticsExportRepositoryTest`: cancelled controls out, range and scope filters, control without items
  kept as a product-less line, product fields.
- `SecurityConfigTest`: 401 without token, 403 for VISUALIZADOR and CLARKISTA, 200 for ADMIN on both paths.
- Command: `./mvnw test` in `new-loop-api` (`./mvnw clean test` on "ClassSelector … resolution failed").

## FR coverage
FR-1 to FR-3: arrivals query + `RouteArrivalsExport` + `RouteCodeOrder`. FR-4 to FR-10: lines query +
`LoadBalanceCalculator` + `RouteCodeOrder`. FR-11 to FR-14: `AnalyticsExportServiceImpl` (`MetricsScope`,
`MetricsRange`) + security chain. FR-15: `ReadOnlyRoleAccessPolicy` allowlist (unchanged) + tests. NFR-1: no
migration, no `pom.xml` change. NFR-2: timestamps read as stored. NFR-3: measured after deploy.
