# Tasks 010 — Analytics exports

Status: approved (owner, 2026-12-11; delegated, see spec)

- [x] **T1. Route code order.** FR-2, FR-9
  - Done when: `RouteCodeOrderTest` covers 2 before 10, numbered before non-numbered, alphabetical
    non-numbered, same-number ties and null; green.
- [x] **T2. Arrivals export (pure).** FR-1, FR-2, FR-3
  - Done when: `RouteArrivalsExportTest` covers the day → route → time order, the `HH:mm:ss` format and the
    empty case; green.
- [x] **T3. Load balance calculator (pure).** FR-4, FR-5, FR-6, FR-7, FR-8, FR-9, FR-10
  - Done when: `LoadBalanceCalculatorTest` covers pairing, empty ENTRY, equipment, zero rows, one-sided
    products, duplicates, ordering and the empty case; green.
- [x] **T4. Repository queries.** FR-1, FR-4, FR-12, FR-13
  - Done when: `AnalyticsExportRepository` has both queries and `AnalyticsExportRepositoryTest` covers
    cancelled controls, range, scope and a control without items; it is skipped without `LOOP_TEST_DB_URL`.
- [x] **T5. Service, DTOs and endpoints.** FR-11, FR-12, FR-13, FR-14
  - Done when: `GET /performance/routes/arrivals` and `GET /performance/load-balance` exist;
    `AnalyticsExportServiceImplTest` covers scope and range rules for both; green.
- [x] **T6. Security pinned for the new paths.** FR-11, FR-15
  - Done when: `SecurityConfigTest` (401 / 403 read-only roles / 200 admin) and
    `ReadOnlyRoleAccessPolicyTest` cover both paths; green.
- [x] **T7. Docs.** —
  - Done when: `docs/PERFORMANCE.md`, `API.md` and `CHANGELOG.md` describe both endpoints.
- [x] **T8. Full suite.** All
  - Done when: `./mvnw test` is green in `new-loop-api`.
- [x] **T9. Review fixes.** FR-4, FR-5
  - Done when: the lines query joins only useful items (EXIT total > 0, ENTRY full > 0) and still keeps the
    control row; repository, calculator and service tests cover it; wording ("Vino sin carga" = all-zero ENTRY)
    fixed in spec, `docs/PERFORMANCE.md` and `MEMORY.md`; `./mvnw test` is green.

## Change 2026-12-18 — load balance per product like the app

- [x] **T10. Always-return codes.** FR-18
  - Done when: `AlwaysReturnCodesTest` (trim, case, blanks, default) and `LoadBalanceConfigTest` (default and
    property override) are green.
- [x] **T11. Calculator and DTO with the new fields.** FR-16, FR-17, FR-19 to FR-23
  - Done when: `LoadBalanceCalculatorTest` covers the new fields, nulls, trip-level repetition, the flag and
    descartables; green.
- [x] **T12. Query, service and JSON.** FR-16 to FR-21
  - Done when: the lines query selects the controller name, truckOrdered and product type;
    `AnalyticsExportServiceImplTest`, `SecurityConfigTest` (JSON names) and `AnalyticsExportRepositoryTest`
    (Postgres only, skipped without `LOOP_TEST_DB_URL`) cover them.
- [x] **T13. Docs and full suite.** NFR-1
  - Done when: `docs/PERFORMANCE.md`, `API.md`, `CHANGELOG.md`, `MEMORY.md` are updated and `./mvnw test` is green.
