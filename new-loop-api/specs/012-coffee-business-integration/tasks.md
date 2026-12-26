# Tasks 012 — Coffee business (Lavazza) in entry and exit controls

Status: approved

Spec: `spec.md` (approved). Plan: `plan.md` (approved).

Every task: failing test first, then the code, then the repo checks green.
- Backend (`new-loop-api`, branch `feat/cafe-integration`): `./mvnw test` (Git Bash; `./mvnw clean test` if JUnit
  reports "ClassSelector ... resolution failed"). Postgres-backed tests need `LOOP_TEST_DB_URL=...` (password from
  the owner, never written to a file); without it they are skipped and the task notes it.
- Panel (`loop-worktrees/front-analytics`): `npx tsc --noEmit`, `npx vitest run`, `npm run build`.
- App (`react-nati`): `npx jest`, `npx tsc --noEmit`.

More than 10 tasks on purpose: the spec spans three repos, so it is split into delivery milestones that are
implemented, reviewed and merged one repo at a time. Each milestone ends with its repo green.

---

## M1 — Backend (deployable alone, water unchanged)

- [x] **T1. Business enum and V44 migration on routes and products.** FR-1, FR-2, FR-4, NFR-3
  - `common/entity/Business`, `business` on `Route` and `Product` (default `WATER`), `V44__add_business_to_routes_and_products.sql`.
  - Done when: `BusinessTest` (`defaultIfNull`) passes; V44 applies on `loop_test` and existing rows read as
    `WATER` (Postgres test, or noted as skipped); `./mvnw test` green.

- [x] **T2. `business` in route and product APIs, product filter, route business lock.** FR-3, FR-5, FR-6, FR-8
  - DTOs and mappers, `GET /products?business=`, `RouteBusinessChangeNotAllowedException` (409, Spanish) via
    `StockControlRepository.existsByRouteIdAndStatusNot`.
  - Done when: `RouteServiceImplTest` (change rejected with controls, allowed with none or only cancelled),
    `ProductServiceImplTest`/`ProductControllerTest` (filter, omitted = all, create default `WATER`, update
    omitted = unchanged) and mapper tests pass; `./mvnw test` green.

- [x] **T3. Pure `UsefulLine` and `ControlLinesPlanner` with `Mode`.** FR-7, FR-9, FR-9a, FR-9b, FR-10, FR-11, FR-27, NFR-2
  - New exceptions (`InvalidControlLinesException` base, Spanish messages) and their 400 handler.
  - Done when: `UsefulLineTest` and `ControlLinesPlannerTest` (every case listed in plan "Test strategy",
    FR-10 only in `CREATE`) pass without Spring; `./mvnw test` green.

- [x] **T4. `StockControlServiceImpl` uses the planner; business on responses; generic remito reason.** FR-7, FR-9, FR-9a, FR-9b, FR-10, FR-27, FR-29, FR-32, NFR-1
  - `createControl` (`CREATE`), `updateControl` (`EDIT`/`RESUBMIT`), `correctControl` (`CORRECT`);
    `StockControlResponse.business`; "the control has no remito number yet".
  - Done when: new `StockControlServiceImplTest` cases (water only gets water zero lines, coffee rejects
    all-zero, other-business zero line dropped) and `StockControlMapperTest` pass; old assertions changed only
    for the Aguas wording and the inactive-line rejection; `./mvnw test` green.

- [x] **T5. Send port, registry, events with business, generic listener.** FR-13, FR-14, FR-15, FR-16, FR-30
  - `StockControlSender`, `StockControlSenders`, `StockControlReadyToSendEvent` / `StockControlCorrectedEvent`
    with `Business`, `StockControlSendListener` replacing `AguasControlListener`; Aguas service implements the
    port (`WATER`). Until T10 the registry is satisfied by a Café stub bean only in tests.
  - Done when: `StockControlSendersTest` (missing/duplicate sender fails), listener test (routes by business)
    and `StockControlServiceImplTest` (events carry the route's business) pass; `AguasIntegrationServiceImplTest`
    unchanged and green; `./mvnw test` green.

- [x] **T6. Café configuration and pure value types.** FR-24, FR-25, FR-26, NFR-2
  - `CafeProperties`, `CafeEnvironment.parse` (ignoring case), `CafeRouteNumber`, Café block in
    `application.properties`.
  - Done when: `CafeEnvironmentTest` (`prod`, ` PROD ` accepted; `PRODUCCION` rejected naming the value) and
    `CafeRouteNumberTest` pass, and a context test with an invalid value fails to start; `./mvnw test` green.

- [x] **T7. Café request DTOs, `CafeRequestMapper` and `CafeClient`.** FR-17, FR-18, FR-19, NFR-2
  - Done when: `CafeRequestMapperTest` serializes with a real `ObjectMapper` to Café's exact field names, only
    useful lines, no duplicate code, 20/255 cuts, null supervisor omitted, `date` `yyyy-MM-dd`, `ambiente`;
    `./mvnw test` green.

- [x] **T8. `CafeAnswer` interpretation.** FR-20, FR-21, FR-22, NFR-2
  - Done when: `CafeAnswerTest` covers 200 success true (with/without numbers), 200 success false, 2xx with
    missing or unreadable body, 409/422/500 with `message`/`errors`, and no answer; `./mvnw test` green.

- [x] **T9. `CafeRetryPolicy` and `RetryDecision`.** FR-23, FR-23a, FR-23b, FR-23c, NFR-2
  - Done when: `CafeRetryPolicyTest` passes every case in the plan (5-min pace and limit, 409 not counted,
    23:40 → due 23:55, 23:50 → WINDOW_ENDED, 23:44:30 then tick 00:00:20 → WINDOW_ENDED, 409 ↔ 500 switch,
    409 on ENTRY normal); `./mvnw test` green.

- [x] **T10. V45 `integration_attempts` and `CafeIntegrationServiceImpl` (send / resend / retry / retryIfDue).** FR-16 to FR-24, FR-23d, FR-30
  - `IntegrationName.CAFE`, `IntegrationAttempt` + repository, row lock with `findByIdForUpdate`, log saved
    before its attempt, "no more automatic retries scheduled" log, `CAFE` route in `IntegrationRetryDispatcher`.
  - Done when: `CafeIntegrationServiceImplTest` (cases in plan, `InOrder` save order, skips without calling the
    client) and `IntegrationRetryDispatcherTest` pass; V45 applies on `loop_test` with cascade on log delete
    (Postgres, or noted as skipped); `./mvnw test` green.

- [x] **T11. `CafeRetryScheduler`, candidates query, Aguas scheduler excludes Café.** FR-23, FR-23a, FR-23c, NFR-1
  - `findCafeRetryCandidates` (latest log per control, AGUAS_ERROR, EXIT date ≥ today − 1, ENTRY created ≥ now − 2
    days), ShedLock `PT30M`/`PT30S`, `findByIntegrationNameNotAndStatusAndRetryCountLessThan`.
  - Done when: `CafeRetrySchedulerTest` and `AguasRetrySchedulerTest` (Café excluded, Aguas/Odoo as before) pass;
    `findCafeRetryCandidates` and `CafeConcurrentRetryTest` (two parallel retries → one client call) pass on
    Postgres (or noted as skipped); `./mvnw test` green.

- [x] **T12. Integration issues aware of Café.** FR-22, FR-23c
  - `NEVER_SENT_SQL` counts Café logs and labels coffee rows `CAFE`; `IntegrationIssueServiceImpl` with `Clock`,
    one batch of attempts, policy-based classification.
  - Done when: `IntegrationIssueServiceImplTest` (409 EXIT in window → RETRYING, window over →
    RETRIES_EXHAUSTED, Aguas/Odoo unchanged) passes; `NEVER_SENT_SQL` Postgres test with a coffee control sent to
    Café passes (or noted as skipped); `./mvnw test` green.

- [x] **T13. Remito of a coffee exit and M1 closing check.** FR-28, FR-29, NFR-1, NFR-5
  - Done when: `RemitoPdfGeneratorTest` has a coffee EXIT case (only its lines, branch header, Café's numbers);
    the full `./mvnw test` is green (and with `LOOP_TEST_DB_URL` if the owner provides it); `API.md` and
    `docs/STOCK_CONTROLS.md` describe the new fields, filter, errors, Café flow, retries and the "no more
    automatic retries scheduled" log; backend `CHANGELOG.md` `[Unreleased]` entry added.

---

## M2 — Panel (`front-analytics`)

- [x] **T14. Business types, labels and mapping.** FR-1, FR-3, FR-31, FR-32
  - `src/shared/business.ts`; `business` in deliveries, products and stock types/services (missing → `WATER`);
    status labels "Enviado" / "Error de envío"; remito messages without "Aguas".
  - Done when: vitest tests for the DTO mappings and labels pass; `npx tsc --noEmit` clean.

- [ ] **T15. Route and product forms and lists with business.** FR-3, FR-5, FR-6 (automated gates done; browser check pending)
  - `DeliveryFormModal`, `DeliveriesPage`, `ProductFormModal`, `ProductsPage`; backend 409 message shown.
  - Done when: `npx tsc --noEmit` and `npm run build` pass; checked in the browser against a backend with T2
    (create/edit route and product with business, 409 message on a route with controls).

- [ ] **T16. Control form: products by route business, existing lines, coffee all-zero guard.** FR-8, FR-9a, FR-27, FR-31 (automated gates done; browser check pending)
  - Pure `stock/lib/controlProducts.ts` (`productsForControl`, `hasUsefulLine`) + `StockControlFormModal`.
  - Done when: `controlProducts.test.ts` passes (business filter, existing lines kept, useful-line rule);
    `npx tsc --noEmit`, `npx vitest run` clean; browser check: a coffee route shows only coffee products and
    cannot be saved with everything at zero.

- [ ] **T17. Business badge in lists/detail, Integraciones labels, M2 closing check.** FR-22, FR-23c, FR-31, FR-32 (automated gates done; browser check pending)
  - `StockControlsPage`, `StockControlDetail`, audits `integration-issues.ts` (`CAFE: 'Café'`), `constants.ts`
    (`SEND_TO_CAFE`, `CAFE_ERROR`), generic empty title.
  - Done when: `npx tsc --noEmit`, `npx vitest run` and `npm run build` pass; browser check of the badge and a
    Café issue row; panel `CHANGELOG.md` entry added; local `new-loop-front\api.md` refreshed from `API.md`.
  - Note (M2): the browser checks of T15-T17 are still pending (manual, needs a backend with M1). The panel
    repo has no `CHANGELOG.md`, so no entry was added.

---

## M3 — App (`react-nati`)

- [x] **T18. Types, status labels and products API.** FR-1, FR-8, FR-31
  - `business` on `Route`/`Product`/`StockControl`; `getProducts(business)`, `getAllProducts()`;
    `controlStatus.ts` "Enviado" / "Error de envío".
  - Done when: jest tests for `controlStatus` and the products API params pass; `npx tsc --noEmit` clean.

- [x] **T19. Pure control logic for coffee.** FR-9a, FR-27, FR-27a
  - `isEmptyLoadAllowed(controlType, business)`, `productsForControl(products, existingItems)`.
  - Done when: `editControlLogic` jest tests (coffee → no empty load, existing lines kept) pass; `npx jest` green.

- [ ] **T20. New control screen by route business.** FR-8, FR-27, FR-27a (automated gates done; device check pending)
  - `app/new-control.tsx`: products loaded after picking the route, reloaded on route change, draft restored
    only for the same route, toggle hidden for coffee.
  - Done when: `npx jest` and `npx tsc --noEmit` pass; emulator check: water route unchanged, coffee route shows
    only coffee products and no "Vino sin carga".

- [ ] **T21. Edit and approval screens.** FR-9a, FR-13, FR-14, FR-27a, FR-31 (automated gates done; device check pending)
  - `edit-control.tsx` (`getProducts(control.business)` + existing lines, toggle hidden, "Datos del remito",
    texts without "Aguas"); `approval-detail.tsx` (names from `item.productName`, pack sizes from
    `getAllProducts()`).
  - Done when: `npx jest` and `npx tsc --noEmit` pass; emulator check of edit and driver approval of a coffee
    entry; app `CHANGELOG.md` entry added.

---

## M4 — Rollout and closing

- [ ] **T22. Deploy and release in order.** NFR-1, NFR-5
  - Backend to homologation with `CAFE_ENVIRONMENT=PRUEBA` in the server `.env` (`docker compose up -d --build
    app`), then the panel, then the APK (`app.json` bump, `docs/RELEASE.md`).
  - Done when: `docker logs loop-api-app` shows Flyway V44/V45 applied and a clean start; a water EXIT and
    ENTRY still reach Aguas as before; the new APK is served by `/app/version`.

- [ ] **T23. Coffee data and manual run against Café PRUEBA.** FR-15, FR-13, FR-20, FR-21, FR-28, completion criteria
  - Admin checks K, P, 5220, 5221 are free, creates them as Coffee, marks routes 500–503 as Coffee.
  - Done when: one coffee EXIT gets Café's form/remito numbers and its remito prints; one coffee ENTRY accepted by
    the driver is marked sent; `integration_attempts` shows the attempts.

- [ ] **T24. Spec closing and MEMORY.md.** All FRs
  - Done when: FR-by-FR validation (`VERDICT: APPROVED`) is recorded, spec/plan/tasks set to `Status:
    implemented`, and the backend `MEMORY.md` has the spec 012 entry (state, decisions D1–D12, rollout order,
    what was not verified on Postgres).

## Change 2026-12-26: same-day coffee exits

- [x] **T25. Backend default date by business.** FR-12, FR-27b
  - Pure `ControlDates.defaultDate(type, business, today)` used by `createControl`; coffee EXIT = today, water
    unchanged.
  - Done when: `ControlDatesTest` covers coffee EXIT on a weekday and a Saturday, coffee ENTRY, water EXIT
    (Saturday -> Monday) and water ENTRY; `./mvnw test` green.

- [ ] **T26. App default date by business.** FR-12
  - The app's default EXIT date for a coffee route is today; water unchanged.
  - Done when: jest covers coffee and water defaults; `npx jest` and `npx tsc --noEmit` green; APK 1.2.24.

Count: M1 13 tasks, M2 4, M3 4, M4 3 (24 total), change 2026-12-26: 2.
