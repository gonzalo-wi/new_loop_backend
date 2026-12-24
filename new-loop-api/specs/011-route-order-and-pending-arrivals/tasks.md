# Tasks 011 — Route order in pending arrivals and control lists

Status: approved

- [x] **T1. Pending arrivals order (pure).** FR-1
  - Done when: `PendingArrivalOrder` exists in `stockcontrols/domain/`; `PendingArrivalOrderTest` covers
    branch then route order ("Rto 2" before "Rto 10", codes without number last, "2" vs "Rto 2"); green.
- [x] **T2. Pending arrivals service returns that order.** FR-1, FR-2
  - Done when: `getPendingArrivals` sorts with `PendingArrivalOrder`, matching unchanged;
    `StockControlServiceImplTest` covers the sorted `pendingRoutes` and the counters; green.
- [x] **T3. List order option and route order specification.** FR-4
  - Done when: enum `StockControlListOrder` (`CREATED`, `ROUTE`) exists; `StockControlSpecification.orderedByRoute()`
    orders by `length(route.code)`, `route.code`, `createdAt` desc, `id` and leaves count queries unordered;
    `StockControlSpecificationTest` covers both; green.
- [x] **T4. Service and controller accept `order`.** FR-3, FR-4, FR-5, FR-6
  - Done when: `GET /stock-controls` takes `order` (default `CREATED`); `ROUTE` drops the client sort and keeps
    page and size (unpaged stays unpaged); `CREATED` passes the Pageable untouched; tests cover the three
    cases and an invalid value → 400; green.
- [x] **T5. Postgres check of the route order (skipped without DB).** FR-4, FR-5
  - Done when: `StockControlRouteOrderRepositoryTest` (`PostgresIntegrationTest`) checks "2" < "10" and that
    two pages neither overlap nor skip; skipped without `LOOP_TEST_DB_URL`.
  - Note: written and compiled; not yet run against PostgreSQL (no `LOOP_TEST_DB_URL`).
- [x] **T6. Docs.** —
  - Done when: `API.md` documents `order` (values, default, `sort` ignored with `ROUTE`, 400 on other values);
    `docs/PENDING_ARRIVALS.md` describes the list order; `CHANGELOG.md` `[Unreleased]` has the entries.
- [x] **T7. Full suite.** All
  - Done when: `./mvnw test` is green in `new-loop-api` (Git Bash).
