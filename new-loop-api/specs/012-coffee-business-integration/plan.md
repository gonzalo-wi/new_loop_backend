# Plan 012 — Coffee business (Lavazza) in entry and exit controls

Status: approved

Spec: `specs/012-coffee-business-integration/spec.md` (Status: approved, no open questions; amended after approval on
2026-12-25: FR-9/FR-9b, FR-22, FR-26, NFR-1).
Café contract: the owner's document "API — Productos de CAFE" (`POST /api/cafe/products/in` and `/out`,
same `{ success, data | message, errors }` answers as Aguas).

Three repos, delivered in this order (each step deployable alone, water unaffected):
1. Backend `new-loop-api` (branch `feat/cafe-integration`).
2. Panel `new-loop-front` (worktree `loop-worktrees/front-analytics`).
3. App `react-nati` (new APK).
4. Only then the admin creates the coffee products and marks routes 500–503 as Coffee (see "Rollout").

---

## Part A — Backend

### Where it lives
Same layering as today (controller → service interface + impl → mapper → repository → entity), one package
per feature. The Café integration gets its own `integrations/cafe/` package that mirrors
`integrations/aguas/` (client, dto, mapper, service, scheduler). Pure rules go into `domain/` sub-packages,
as specs 010/011 did (`performance/domain`, `stockcontrols/domain`): no Spring, no JPA, no I/O, unit-tested
with plain JUnit. Time comes from the existing `Clock` bean (`common/config/ClockConfig`), and every calendar
computation uses the explicit zone `America/Argentina/Buenos_Aires`.

### Public API changes (need the owner's approval)
- `RouteResponse` and `ProductResponse`: new field `business` (`"WATER"` | `"COFFEE"`). FR-1, FR-3.
- `CreateRouteRequest`, `UpdateRouteRequest`, `CreateProductRequest`, `UpdateProductRequest`: new optional
  field `business`. Omitted on create → `WATER`; omitted on update → unchanged. Any other value → 400 (existing
  unreadable-body handler). FR-2, FR-3.
- `PATCH /routes/{id}` with a different `business` on a route that has non-cancelled stock controls →
  409 with a Spanish message ("Un reparto con controles no puede cambiar de negocio"). FR-5.
- `GET /products?business=WATER|COFFEE`: new optional filter; omitted → every product, as today (the panel's
  product list keeps working). FR-8.
- `StockControlResponse`: new read-only field `business`, the business of the control's route. FR-32.
- New errors on `POST /stock-controls`, `PATCH /stock-controls/{id}`, `POST /stock-controls/{id}/correct`
  (400, Spanish messages, NFR-4):
  - product of another business with a quantity: "El producto <code> no pertenece al negocio del reparto"
    (FR-9); zero lines of another business are dropped silently instead (FR-9b);
  - business without active products: "El negocio <Agua|Café> no tiene productos activos" (FR-10, create only);
  - coffee control with no useful line: "Un control de café necesita al menos un producto con cantidad" (FR-27).
- Remito not available reason (409, single and batch): "the control has not been confirmed with Aguas yet" →
  "the control has no remito number yet" (generic, FR-29). The panel translates it (Part B).
- `GET /integration-logs?integrationName=CAFE` and `/integration-logs/issues` may now return `CAFE` as
  integration name (new enum value, additive).

All additions are additive: an old panel/APK ignores the new fields (NFR-5).

### Schema changes (Flyway, need the owner's approval)
- `V44__add_business_to_routes_and_products.sql`
  ```sql
  ALTER TABLE routes   ADD COLUMN business VARCHAR(20) NOT NULL DEFAULT 'WATER';
  ALTER TABLE products ADD COLUMN business VARCHAR(20) NOT NULL DEFAULT 'WATER';
  ALTER TABLE routes   ADD CONSTRAINT ck_routes_business   CHECK (business IN ('WATER','COFFEE'));
  ALTER TABLE products ADD CONSTRAINT ck_products_business CHECK (business IN ('WATER','COFFEE'));
  CREATE INDEX idx_products_business_active ON products (business, active);
  ```
  Every existing row becomes Water (FR-2, NFR-3). Codes stay unique across businesses because the existing
  unique constraints are not touched (FR-4).
- `V45__create_integration_attempts.sql`
  ```sql
  CREATE TABLE integration_attempts (
      id                 UUID PRIMARY KEY DEFAULT gen_random_uuid(),
      integration_log_id UUID NOT NULL REFERENCES integration_logs(id) ON DELETE CASCADE,
      attempted_at       TIMESTAMP NOT NULL,
      http_status        INTEGER,          -- null = no answer (timeout, connection refused)
      message            TEXT
  );
  CREATE INDEX idx_integration_attempts_log ON integration_attempts (integration_log_id, attempted_at);
  ```
  One row per Café send attempt (FR-23d). The cascade keeps the existing 90-day purge of SENT/CANCELLED logs
  working without new code.
- No change to `stock_controls`, to the stored status values (`SENT_TO_AGUAS`, `AGUAS_ERROR`) or to
  `aguas_formulario` / `aguas_nro_remito`, which also hold Café's numbers (NFR-3).
- `integration_logs.integration_name` is a plain `VARCHAR(20)`: the new `CAFE` value needs no migration.

Never run them by hand on homologation: Flyway applies them on deploy.

### Configuration (`application.properties`)
```properties
# Café (Lavazza) integration - stock controls
integrations.cafe.base-url=${CAFE_BASE_URL:http://192.168.0.58}
# PRUEBA | TEST | PROD; anything else stops the app at startup
integrations.cafe.environment=${CAFE_ENVIRONMENT:PRUEBA}
# Café EXIT answered 409 (routes not generated yet...): retried at this pace until its control date ends
integrations.cafe.conflict-retry-interval=${CAFE_CONFLICT_RETRY_INTERVAL:PT15M}
# How often the Café retry pass looks for due attempts; the policy decides which ones are due
integrations.cafe.retry-tick-ms=${CAFE_RETRY_TICK_MS:60000}
logging.level.com.loop.new_loop_api.integrations.cafe.client.CafeClient=DEBUG
```
Normal retries reuse `integrations.aguas.max-retries` (5) and `integrations.aguas.retry-interval-ms`
(5 minutes): "same mechanism and limits" (FR-23). Café has no credentials today; if it ever needs them they go
to the `.env` as `CAFE_*` variables, never logged (FR-25).

### Files

New — shared:
- `common/entity/Business.java` — enum `WATER`, `COFFEE`; `defaultIfNull(Business)` → `WATER`. FR-1, FR-2.

New — `stockcontrols/domain/` (pure):
- `ControlLinesPlanner.java` (+ nested `enum Mode { CREATE, EDIT, RESUBMIT, CORRECT }`) — decides the product lines of a control on create, edit, resubmission and
  correction (pseudocode below). Throws the domain exceptions below. FR-7, FR-9, FR-9a, FR-9b, FR-10, FR-11, FR-27.
- `UsefulLine.java` — `isUseful(ControlType, total, full, exchange)`: ENTRY any > 0, EXIT total > 0. Shared by
  the planner (FR-27) and the Café mapper (FR-17 to FR-19).

New — `stockcontrols/exception/`:
- `ProductBusinessMismatchException` (FR-9), `BusinessWithoutProductsException` (FR-10),
  `EmptyCoffeeControlException` (FR-27). Common base `InvalidControlLinesException`, mapped to 400 by one
  handler in `GlobalExceptionHandler`.

New — `routes/exception/RouteBusinessChangeNotAllowedException.java` — extends `ConflictException` (409). FR-5.

New — `integrations/common/`:
- `service/iService/StockControlSender.java` — the port: `Business business()`, `send(UUID controlId)`,
  `resend(UUID controlId)`. FR-16.
- `service/StockControlSenders.java` — registry built from every `StockControlSender` bean; fails at startup
  if a business has zero or two senders; `forBusiness(Business)`. FR-16.
- `listener/StockControlSendListener.java` — replaces `AguasControlListener` (same `@Async` +
  `@TransactionalEventListener(AFTER_COMMIT)`): `onReady` → `senders.forBusiness(event.business()).send(id)`,
  `onCorrected` → `.resend(id)`. FR-13, FR-15, FR-16, FR-30.
- `entity/IntegrationAttempt.java` + `repository/IntegrationAttemptRepository.java`
  (`findByIntegrationLogIdInOrderByAttemptedAtAsc`). FR-23d.

New — `integrations/cafe/`:
- `client/CafeClient.java` — Feign, `url = ${integrations.cafe.base-url}`, `POST /api/cafe/products/in` and
  `/out`, `Content-Type` and `Accept: application/json`, returns `feign.Response` like `AguasClient`.
  `client/CafeFeignConfig.java` — same full logging as Aguas (no secrets in the requests). FR-17, FR-18.
- `config/CafeProperties.java` — binds `integrations.cafe.*`; builds `CafeEnvironment` and `CafeRetryPolicy`
  beans at startup. FR-25, FR-26.
- `domain/CafeEnvironment.java` — enum `PRUEBA`, `TEST`, `PROD`; `parse(String)` trims and compares ignoring
  case (`prod` → `PROD`, as Café does) and otherwise throws `IllegalStateException("Invalid integrations.cafe.environment: '<value>'
  (expected PRUEBA, TEST or PROD)")`, which stops the context. FR-26.
- `domain/CafeRouteNumber.java` — `Optional<Integer> of(String routeCode)`: trimmed integer, as the Aguas
  mapper parses today; anything else → empty. FR-24.
- `domain/CafeAnswer.java` — pure interpretation of an HTTP answer: `from(int status, String body)` and
  `noAnswer(Exception)`. `success` only when 2xx **and** body `success == true`; carries `httpStatus`,
  `message` (Café's `message`, plus `errors` flattened when present, else the raw body), `formulario`,
  `nroRemito`, and `isConflict()` (status 409). FR-20, FR-21, FR-22.
- `domain/CafeRetryPolicy.java` + `domain/RetryDecision.java` — pure retry policy (pseudocode below).
  FR-23, FR-23a, FR-23b, FR-23c.
- `dto/CafeEntryRequest.java`, `CafeEntryProduct.java`, `CafeExitRequest.java`, `CafeExitProduct.java` —
  records, `@JsonInclude(NON_NULL)`, exact Café names: `idReparto`, `products`, `idProducto`, `vta_total`,
  `vta_lleno`, `recambio`, `total`, `supervisor`, `comments`, `date`, `ambiente`. FR-17, FR-18.
- `mapper/CafeRequestMapper.java` — pure (`@Component` with no dependencies): builds the entry/exit request from
  a control, the route number, the supervisor username and the environment. Useful lines only, one per product
  code, supervisor cut to 20 and comments cut to 255 characters, blank → omitted, exit `date` =
  `controlDate` as `yyyy-MM-dd`. FR-17, FR-18, FR-19.
- `service/iService/CafeIntegrationService.java` (extends `StockControlSender`, adds `retry(UUID logId)` for
  manual retries and `retryIfDue(UUID logId)` for the scheduler) and `service/CafeIntegrationServiceImpl.java`
  — same shape as `AguasIntegrationServiceImpl` (send / resend / retry → attempt → markSent / markError),
  plus: the control is loaded with `stockControlRepository.findByIdForUpdate` (row lock held until the
  transaction ends, across the HTTP call, see D12) and re-checked under the lock; route-number check before
  calling; `CafeAnswer`; one `IntegrationAttempt` per attempt; `LocalDateTime.now(clock)`; and the "no more
  retries scheduled" log. Audit actions `SEND_TO_CAFE` / `CAFE_ERROR`; `IntegrationCallMetrics` and
  `OperationEventRecorder.integrationError` with `IntegrationName.CAFE`. FR-16 to FR-24, FR-30.
- `scheduler/CafeRetryScheduler.java` — `@Scheduled(fixedDelay = retry-tick-ms, initialDelay =
  integrations.aguas.retry-initial-delay-ms)` + `@SchedulerLock(name = "cafeRetryScheduler.retryFailed",
  lockAtMostFor = "PT30M", lockAtLeastFor = "PT30S")`, the same lock settings as `AguasRetryScheduler`;
  loads the candidates with `IntegrationLogRepository.findCafeRetryCandidates` (below), asks the policy which
  are due and calls `CafeIntegrationService.retryIfDue`. FR-23 to FR-23c.
- `integrations/common/repository/IntegrationLogRepository.java` — new native query
  `findCafeRetryCandidates(LocalDate exitFrom, LocalDateTime entryCreatedFrom)`:
  ```sql
  SELECT DISTINCT ON (l.entity_id) l.*
  FROM integration_logs l
  JOIN stock_controls sc ON sc.id = l.entity_id AND l.entity_name = 'StockControl'
  WHERE l.integration_name = 'CAFE' AND l.status = 'ERROR'
    AND sc.status = 'AGUAS_ERROR'
    AND ((sc.type = 'EXIT'  AND sc.control_date >= :exitFrom)            -- today - 1
      OR (sc.type = 'ENTRY' AND sc.created_at   >= :entryCreatedFrom))   -- now - 2 days
  ORDER BY l.entity_id, l.created_at DESC
  ```
  Only the latest Café log per control (an older log superseded by a correction's resend is never retried),
  only controls still in send error. Bounds, computed from the injected `Clock` in Argentina time:
  - EXIT `control_date >= today - 1`: a 409 EXIT stops at the end of its control date (FR-23c) and a non-409
    one uses its 5 retries in about 30 minutes, so older exits can never be due; "- 1" keeps yesterday's
    exits for the first minutes after midnight, until the policy answers WINDOW_ENDED/EXHAUSTED for them.
  - ENTRY `created_at >= now - 2 days`: an entry only follows the normal policy (about 30 minutes of retries),
    so 2 days is plenty of margin for a backend that was down or redeployed over a night, and the pass does
    not scan the whole history every minute. Older failed entries stay visible in Integraciones and can be
    retried by hand.

Changed:
- `routes/entity/Route.java`, `products/entity/Product.java` — `@Enumerated(STRING) business`, default
  `WATER`. FR-1, FR-2.
- `routes/dto/*`, `routes/mapper/RouteMapper.java`, `products/dto/*`, `products/mapper/ProductMapper.java` —
  `business` in requests and responses. FR-3.
- `routes/service/RouteServiceImpl.java` — `updateRoute`: if the requested business differs and
  `stockControlRepository.existsByRouteIdAndStatusNot(id, CANCELLED)` → `RouteBusinessChangeNotAllowedException`.
  FR-5.
- `products/service/ProductServiceImpl.java`, `ProductController` (`@RequestParam(required=false) Business
  business`), `ProductRepository` (`findByBusiness(Business, Pageable)`, `findByActiveTrueAndBusiness`). A
  product's business change needs no extra rule (FR-6: existing lines are kept by the planner).
- `stockcontrols/repository/StockControlRepository.java` — `existsByRouteIdAndStatusNot`. FR-5.
- `stockcontrols/event/StockControlReadyForAguasEvent.java` → renamed `StockControlReadyToSendEvent(UUID
  controlId, Business business)`; `StockControlCorrectedEvent(UUID controlId, Business business)`. FR-16.
- `stockcontrols/service/StockControlServiceImpl.java`
  - `createControl`: `business = route.getBusiness()`; lines from `ControlLinesPlanner` in `Mode.CREATE` with
    `productRepository.findByActiveTrueAndBusiness(business)` (replaces `buildItems`). FR-7, FR-9, FR-10, FR-27.
  - `replaceItems(control, items, mode)`: remembers the products already on the control before clearing,
    then uses the planner; `updateControl` passes `RESUBMIT` when the control was `REJECTED_BY_DRIVER`,
    otherwise `EDIT`; `correctControl` passes `CORRECT`. FR-9, FR-9a, FR-27.
  - Events carry the route's business. The default control date depends on the route's business
    (`ControlDates.defaultDate`, change 2026-12-26); approval, rejection and correction rules unchanged. FR-12 to
    FR-15, FR-27b, FR-30.
  - `remitoUnavailableReason`: generic wording. FR-29.
- `stockcontrols/dto/StockControlResponse.java`, `StockControlMapper` — `business` from the route. FR-32.
- `integrations/aguas/service/iService/AguasIntegrationService.java` — extends `StockControlSender`;
  `AguasIntegrationServiceImpl.business()` returns `WATER`. Nothing else changes in the Aguas flow (NFR-1).
- `integrations/aguas/listener/AguasControlListener.java` — removed (replaced by `StockControlSendListener`).
- `integrations/aguas/scheduler/AguasRetryScheduler.java` + `IntegrationLogRepository` — query
  `findByIntegrationNameNotAndStatusAndRetryCountLessThan(CAFE, ERROR, maxRetries)`: Aguas and Odoo logs
  exactly as today, Café logs left to `CafeRetryScheduler`. NFR-1, FR-23.
- `integrations/common/entity/IntegrationName.java` — `CAFE`.
- `integrations/common/service/IntegrationRetryDispatcher.java` — `CAFE` → `cafeIntegrationService.retry`.
  Manual retries from the panel ("Integraciones") go through it, so they are recorded as attempts too.
- `integrations/common/repository/IntegrationIssueRepository.java` — `NEVER_SENT_SQL` for stock controls
  counts a Café log as an attempt (`integration_name IN (:aguas, :cafe)`) and labels the row `CAFE` when the
  route is Coffee (otherwise every coffee control would show as "never sent").
- `integrations/common/service/IntegrationIssueServiceImpl.java` — takes the `Clock` (replaces
  `LocalDateTime.now()`). Café rows are classified with `CafeRetryPolicy`: the attempts of every Café log in the
  result are loaded in one batch (`findByIntegrationLogIdInOrderByAttemptedAtAsc`), and the control type and
  date come from `entity_kind` / `entity_date`, which `LOG_ISSUES_SQL` already returns. EXHAUSTED or
  WINDOW_ENDED → `RETRIES_EXHAUSTED`, else `RETRYING`; `retryCount` shown = counted retries. Café's last
  message stays visible in the panel's Integraciones tab. FR-22, FR-23c.
- `common/exception/GlobalExceptionHandler.java` — handler for `InvalidControlLinesException` (400).
- `application.properties` — Café block above.
- `docker-compose.yml` — passes `CAFE_BASE_URL`, `CAFE_ENVIRONMENT`, `CAFE_CONFLICT_RETRY_INTERVAL` and
  `CAFE_RETRY_TICK_MS` to the `app` service (same defaults as `application.properties`); without it the values in the server `.env` never reach the container.
- Docs: `API.md` (fields, filter, errors, Café flow), `docs/STOCK_CONTROLS.md` (business, Café, retries),
  `CHANGELOG.md` `[Unreleased]`.

### Algorithms

`ControlLinesPlanner.plan(mode, business, type, requested, existingProducts, activeOfBusiness)`
```
mode             : Mode.CREATE | EDIT | RESUBMIT | CORRECT  (set by each StockControlServiceImpl entry point)
requested        : list of (Product product, total, full, exchange, observations)
existingProducts : products already on the control (empty on CREATE)
activeOfBusiness : active products of the control's business

if mode == CREATE and activeOfBusiness is empty    -> BusinessWithoutProductsException(business)   # FR-10
lines = []; covered = {}
for r in requested:
    onControl = existingProducts contains r.product
    if not onControl and r.product.business != business:
        if not isUseful(type, r): continue                                                      # FR-9b: dropped
        -> ProductBusinessMismatchException(code)                                               # FR-9
    if not onControl and not r.product.active      -> InactiveProductException(code)            # today
    lines += line(r); covered += r.product
for p in activeOfBusiness not in covered:           lines += zero(p)                            # FR-7
for p in existingProducts not in covered:           lines += zero(p)                            # FR-9a
if business == COFFEE and no line isUseful(type)    -> EmptyCoffeeControlException              # FR-27
return lines
```
Water keeps the zero-filled catalog of its own business, so the Aguas requests are unchanged (NFR-1). The
planner runs for both businesses, so FR-9a also lets water edits keep lines of products that became inactive
(the exception listed in NFR-1). "Zero" for FR-9b uses the same `UsefulLine` rule as FR-27 (ENTRY: total,
full and exchange all zero; EXIT: total zero), so old clients that send every listed product with zeros keep
working on water routes.

`CafeRetryPolicy.decide(type, controlDate, attempts, now)` — `attempts` ordered by time, at least one
(the first send); `now` and every timestamp in Argentina local time.
```
conflict(a)  = type == EXIT and a.httpStatus == 409
last         = attempts.last
if conflict(last):                                                   # FR-23a / FR-23b
    next      = last.at + conflictInterval                           # 15 min
    windowEnd = controlDate.atTime(LocalTime.MAX)                    # 23:59:59.999999999
    if next > windowEnd or now > windowEnd: return WINDOW_ENDED      # FR-23c
    return next <= now ? DUE : WAIT(next)
counted = count(a in attempts[1..] where not conflict(a))           # FR-23: 409s not counted
if counted >= maxRetries: return EXHAUSTED
next = last.at + normalInterval                                      # 5 min
return next <= now ? DUE : WAIT(next)
```
The decision depends only on the latest answer, so a 409 that turns into a 500 (and back) switches policy on
the next attempt (FR-23b). ENTRY answers 409 follow the normal policy (FR-23 says "409 on an EXIT").
`now > windowEnd` covers a tick that runs after midnight for a 409 whose next slot was still inside the
window (409 at 23:44:30 → next 23:59:30 → the tick at 00:00:20 must not send a past-dated exit).

Entry points of `CafeIntegrationServiceImpl` (each `@Transactional`; the lock and the HTTP call share the
transaction):
```
send(controlId):                       # listener, after create (EXIT) or driver approval (ENTRY)
    control = stockControlRepository.findByIdForUpdate(controlId)  or return (log.warn: gone)
    if control.status == SENT_TO_AGUAS: return (log.warn: already sent)
    log = integrationLogRepository.saveAndFlush(newLog(control, PENDING))   # parent row first
    attempt(control, log)

resend(controlId):                     # listener, after a correction (FR-30)
    control = findByIdForUpdate(controlId) or return
    log = saveAndFlush(newLog(control, PENDING)); attempt(control, log)

retry(logId):                          # manual retry from the panel (dispatcher)
    log = findById(logId); if log.status == SENT: return
    control = findByIdForUpdate(log.entityId) or return
    if control.status == SENT_TO_AGUAS: return
    log.retryCount += 1; attempt(control, log)

retryIfDue(logId):                     # CafeRetryScheduler
    log = findById(logId); if log.status == SENT: return
    control = findByIdForUpdate(log.entityId) or return
    if control.status != AGUAS_ERROR: return                     # sent or cancelled meanwhile
    attempts = attemptRepository.findByIntegrationLogIdInOrderByAttemptedAtAsc([logId])
    if policy.decide(control.type, control.controlDate, attempts, now(clock)) != DUE: return   # re-check
    log.retryCount += 1; attempt(control, log)
```
Two parallel calls on the same control (two scheduler instances, scheduler + manual retry, listener +
retry) queue on the row lock; the second one sees `SENT_TO_AGUAS` or a policy that is no longer DUE, and
returns without calling Café.

`CafeIntegrationServiceImpl.attempt(control, log)` — `log` is already persisted
```
now = LocalDateTime.now(clock)
number = CafeRouteNumber.of(route.code)
if empty: answer = failure(no status, "El reparto <code> no tiene número")   # FR-24, Café not called
else:
    request = ENTRY ? mapper.entry(control, number, supervisor(controllerId), env)
                    : mapper.exit(control, number, env)
    log.requestPayload = json(request)
    answer = call Café -> CafeAnswer.from(status, body) | CafeAnswer.noAnswer(e)
if answer.success: markSent (log SENT, control SENT_TO_AGUAS, formulario/nroremito when present)  # FR-20, FR-21
else:              markError (log ERROR, control AGUAS_ERROR, log.errorMessage = "HTTP <s> - <message>",
                              log.error with cause)                                          # FR-22
integrationLogRepository.save(log); stockControlRepository.save(control)
integrationAttemptRepository.save(IntegrationAttempt(log.id, now, answer.httpStatus, answer.message))  # FR-23d
if not answer.success and conflict(answer) and policy.decide(type, date, attempts + this, now) == WINDOW_ENDED:
    log.warn("Café: no more automatic retries scheduled for control {} (route {}, date {}): the next 409 retry "
             + "would fall after the control date. Last answer: {}")                         # FR-23c
```
Persist order, all in the same transaction: the `IntegrationLog` row exists before the attempt that
references it (saved PENDING by `send`/`resend`, or already there on `retry`), then the attempt.
The "no more retries scheduled" line is written once, right after the last 409 whose next 15-minute slot falls
after the control date (or after a manual retry made once the window is over). It is the operator's signal for
FR-23c: from then on the scheduler skips the control, which stays in send error with Café's last message in
Integraciones; documented in `docs/STOCK_CONTROLS.md`.
M1 review fixes: `retry` and `retryIfDue` lock the control first and only then read the log, and do nothing
unless the control is `AGUAS_ERROR` and the log is still its newest `CAFE` log. When the date ends between the
last 409 and the next pass, the scheduler writes the "no more retries" line through `announceWindowEnd`, once
per process (a restart may repeat it).
`retry`/`retryIfDue` bump `retryCount` before attempting, as the Aguas handler does, so the panel's manual
retry check (`IntegrationLogServiceImpl.retryManually`) keeps working; the policy never reads `retryCount`.

`CafeRetryScheduler.retryFailed()`
```
now       = LocalDateTime.now(clock)   (Argentina)
logs      = integrationLogRepository.findCafeRetryCandidates(now.toLocalDate() - 1, now - 2 days)
attempts  = integrationAttemptRepository.findByIntegrationLogIdInOrderByAttemptedAtAsc(ids of logs)  # one batch
controls  = stockControlRepository.findAllById(entity ids)                                         # type, date
for each log: if policy.decide(control.type, control.controlDate, attempts[log], now) == DUE:
                 try cafeIntegrationService.retryIfDue(log.id)       # re-checks under the row lock
                 catch -> log.error("Unexpected error retrying Café log {}", id, e)
```
The pre-check without the lock only avoids opening a transaction per candidate; the decision that counts is
the one taken under the lock.
Ticking every minute keeps the 5- and 15-minute paces within a minute of the schedule (verifiable on
`integration_attempts`).

### Decisions
- **D1. Port + one adapter per business** (`StockControlSender`, chosen by the business carried in the event).
  Discarded: `if business == COFFEE` inside `StockControlServiceImpl`, the listener and the dispatcher —
  the decision would be scattered in three places and every new business would touch them all. The registry
  fails at startup when a business has no sender, instead of failing at send time.
- **D2. The event carries the business** (read from the route at publish time). Discarded: the listener
  loading the control to find it — an extra query on another thread for something already known.
- **D3. A control's business is derived from its route, not stored on the control.** FR-5 forbids changing
  the business of a route with non-cancelled controls, so it cannot drift, and NFR-3 lists no new column on
  controls. Discarded: a `business` column on `stock_controls` (an extra stored-data change and a backfill).
  Consequence, accepted by the owner (2026-12-25): cancelled controls of a route that later changes business
  show the route's new business.
- **D4. Per-attempt record in a new `integration_attempts` table.** Discarded: one `integration_logs` row per
  attempt — the logs are the unit of retry, manual retry, the issues view ("latest per record") and the purge,
  and a retry updates the same row, so splitting them would change the Aguas and Odoo flows. Discarded:
  `audit_logs` — free-form JSON deleted after a year, not meant to be queried.
- **D5. Retry policy as a pure function over the attempts, run by its own scheduler.** Discarded: new
  `next_retry_at` / counter columns on `integration_logs` driven by the existing scheduler — it needs a
  terminal marker for FR-23c, two counters to keep manual retries detectable, and it changes the query every
  Aguas/Odoo retry depends on. Here the Aguas scheduler only excludes `CAFE`.
- **D6. Café's numbers reuse `aguas_formulario` / `aguas_nro_remito`** and the statuses keep their stored
  names (spec Definitions, NFR-3). Discarded: renaming columns or enum values (breaks old clients and data).
- **D7. 2xx with `success != true` or an unreadable body is a send error** (FR-22 as amended). A control is
  never marked sent without Café's confirmation (an EXIT needs the remito numbers anyway). Discarded: Aguas'
  rule "any 2xx is success".
- **D8. `CafeEnvironment` parsed by hand at startup, ignoring case** (FR-26 as amended). Discarded: binding the
  property directly to an enum — the startup error would name the property path, not the expected values.
- **D11. Zero lines of another business are dropped, not rejected** (FR-9b), so old APKs and panels that send
  every listed product keep working; only such lines with a quantity are rejected (FR-9). Discarded: rejecting
  every other-business line (breaks old clients as soon as coffee products exist). The rollout order stays as
  an extra safeguard.
- **D9. Product filter by business (`GET /products?business=`)** rather than by route id: the app and the
  panel already have the route (with its business) when they load products, and the panel's product list
  keeps calling the endpoint without the filter. Discarded: `GET /routes/{id}/products` (a new endpoint for
  the same list).
- **D12. Café sends serialized by a row lock on the control** (`findByIdForUpdate`, `PESSIMISTIC_WRITE`,
  already used by edit/approve/reject), held through the HTTP call inside the send transaction, with the
  "not sent" and "still DUE" checks repeated under the lock. Café has no idempotency, so two parallel sends
  of one EXIT (two instances, scheduler + manual retry, listener + retry) would create two remitos.
  Trade-off: while Café answers, that control's row and one DB connection stay busy (up to the Feign read
  timeout), and an edit, approval, correction or cancel of the same control waits. Acceptable: only 4 coffee
  routes, sends run async off the request thread, and the lock is per control. Discarded: an optimistic
  "claim" column on `integration_logs` (a schema change and a stale-claim recovery rule); relying only on
  ShedLock (does not cover manual retries or the listener). The Aguas flow is not changed.
- **D10. Feign defaults for Café timeouts**, the same as the Aguas stock-control client (sends run async, off
  the request thread). Discarded: inventing new timeout values without a requirement.

### Test strategy (backend)
Commands: `./mvnw test` (Git Bash); repository tests with
`LOOP_TEST_DB_URL=jdbc:postgresql://localhost:5432/loop_test LOOP_TEST_DB_USERNAME=postgres
LOOP_TEST_DB_PASSWORD=... ./mvnw test` (password from the owner, never written to a file). If JUnit reports
"ClassSelector ... resolution failed": `./mvnw clean test`.

Pure unit tests (no Spring, no DB, no network — NFR-2):
- `ControlLinesPlannerTest` — only the business's active products are zero-filled (FR-7); other-business
  product with a quantity rejected with its code (FR-9); other-business zero line dropped, not stored (FR-9b);
  existing inactive/other-business lines kept and accepted in the request, for water and coffee (FR-9a); no
  active products → error in `CREATE` only, not in `EDIT`/`RESUBMIT`/`CORRECT` (FR-10); coffee all-zero ENTRY
  and EXIT rejected in every mode, water all-zero accepted (FR-27); full/exchange kept for coffee ENTRY (FR-11).
- `CafeRequestMapperTest` — field names via a real `ObjectMapper` (`idReparto`, `vta_total`, ...), useful lines
  only, no duplicate codes, supervisor 20 / comments 255 cuts, null supervisor omitted, `date` format,
  `ambiente` (FR-17 to FR-19).
- `CafeAnswerTest` — 200 success true with/without `formulario`/`nroremito`, 200 success false, 409/422/500 with
  `message` and `errors`, empty/unparseable body, no answer (FR-20 to FR-22).
- `CafeRetryPolicyTest` — fixed `LocalDateTime`s: normal 5-min pace and 5-retry limit; 409 EXIT every 15 min
  and not counted; 409 at 23:40 → due at 23:55, 409 at 23:50 → WINDOW_ENDED; 409 at 23:44:30 → WAIT until
  23:59:30, then the tick at 00:00:20 of the next day → WINDOW_ENDED (not DUE); 409 → 500 → 409 switches
  (FR-23b); 409 on ENTRY uses the normal policy; past control date → WINDOW_ENDED (FR-23 to FR-23c).
- `CafeEnvironmentTest` (`prod`/` PROD ` accepted, `PRODUCCION` rejected naming the value), `CafeRouteNumberTest`
  (FR-24, FR-26), `StockControlSendersTest` (missing/duplicate
  sender fails).

Service tests (Mockito on repositories and clients, fixed `Clock`):
- `CafeIntegrationServiceImplTest` — ENTRY/EXIT success stores status and numbers; error stores message and
  attempt; the log is saved before its attempt (`InOrder`); route without number never calls the client;
  resend after correction (FR-30); `send`/`retry` skip a control already sent and `retryIfDue` skips one whose
  policy is no longer DUE, without calling the client; "no more automatic retries scheduled" logged once after
  the last 409 of the window.
- `CafeRetrySchedulerTest` — query bounds computed from the fixed clock (today - 1, now - 2 days); only due
  logs passed to `retryIfDue`; one failing retry does not stop the pass.
- `AguasRetrySchedulerTest` — Café logs excluded; `AguasIntegrationServiceImplTest` unchanged and green (NFR-1).
- `StockControlServiceImplTest` — events carry the business (FR-13 to FR-16); create/edit/correct use the
  planner; generic remito reason (FR-29). Existing assertions on the old Aguas wording are updated (NFR-1).
- `RouteServiceImplTest` — business change rejected with controls, allowed with none or only cancelled (FR-5).
- `ProductServiceImplTest` / `ProductControllerTest` — `business` filter and default (FR-2, FR-8).
- `IntegrationRetryDispatcherTest` — `CAFE` routing. `IntegrationIssueServiceImplTest` — fixed `Clock`; Café
  rows classified from one batch of attempts and the row's `entity_kind` / `entity_date` (409 EXIT still in its
  window → RETRYING, window over → RETRIES_EXHAUSTED); Aguas/Odoo rows unchanged.
- `StockControlMapperTest` — `business` in the response (FR-32). `RemitoPdfGeneratorTest` — a coffee exit
  prints only its lines with the branch header and Café's numbers (FR-28).

Postgres-backed (skipped without `LOOP_TEST_DB_URL`, like `StockControlDuplicateConcurrencyTest`): V44/V45
apply on `loop_test`, `IntegrationAttemptRepository` query and cascade, `existsByRouteIdAndStatusNot`,
`NEVER_SENT_SQL` with a coffee control sent to Café, `findCafeRetryCandidates` (latest log per control,
status and date bounds), and `CafeConcurrentRetryTest`: two threads call `retryIfDue` / `retry` on the same
failed coffee EXIT at once, with a mocked `CafeClient` that blocks on a latch and then answers success →
exactly one call to the client, one new attempt row, control `SENT_TO_AGUAS` once; same with a 409 answer →
the second thread finds the policy not DUE and does not call.

---

## Part B — Panel (`new-loop-front`)

Same feature folders; logic in pure modules under `lib/` (vitest), components render.

Files:
- `src/shared/business.ts` (new) — `Business` type, `BUSINESS_LABELS` (`WATER: 'Agua'`, `COFFEE: 'Café'`),
  `BUSINESS_OPTIONS`. FR-3, FR-32.
- `features/deliveries/types.ts`, `services/deliveries.service.ts` — `business` in `Delivery`,
  `DeliveryFormData` and the DTO mapping (missing → `WATER`). FR-1, FR-3.
- `features/deliveries/components/DeliveryFormModal.tsx` — business selector (default Agua); shows the
  backend's 409 message for FR-5. `pages/DeliveriesPage.tsx` — business badge/column. FR-3, FR-5.
- `features/products/types.ts`, `services/products.service.ts` — `business` in `Product`/form/DTO;
  `fetchProducts(business?)` adds `&business=`. FR-3, FR-8.
- `features/products/components/ProductFormModal.tsx`, `pages/ProductsPage.tsx` — selector and column. FR-3, FR-6.
- `features/stock/lib/controlProducts.ts` (new, pure) — `productsForControl(products, business, existingItems)`:
  active products of the business plus the products already on the control (FR-8, FR-9a);
  `hasUsefulLine(type, items)` (FR-27). Tests in `lib/__tests__/controlProducts.test.ts`.
- `features/stock/components/StockControlFormModal.tsx` — products from `productsForControl` with the selected
  route's business; changing the route rebuilds the item list; submit disabled for a coffee control with no
  useful line, with the reason shown (FR-8, FR-27). The panel has no empty-load option today, so FR-27a needs
  nothing here. Correction banner text without "Aguas" (FR-31).
- `features/stock/types.ts`, `services/stock-controls.service.ts` — `business` on `StockControl`; remito
  messages reworded ("todavía no tiene número de remito"), and the new backend reason mapped (FR-29, FR-31).
- `features/stock/constants.ts` — labels `SENT_TO_AGUAS: 'Enviado'`, `AGUAS_ERROR: 'Error de envío'` (FR-31).
- `features/stock/components/StockControlsPage.tsx`, `StockControlDetail.tsx` — business badge (Agua / Café)
  in rows and detail; "Corregir y reenviar" without "a Aguas" (FR-31, FR-32). `lib/remitoSelection.ts`,
  `permissions.ts` — comments only.
- `features/audits/integration-issues.ts` (`CAFE: 'Café'`), `constants.ts` (`SEND_TO_CAFE`, `CAFE_ERROR`,
  generic `IntegrationLog` label), `components/IntegrationIssuesTab.tsx` (empty title without naming
  systems) — Café errors and their last message visible (FR-22, FR-23c).
- Contract: the panel's `api.md` lives only in the main checkout
  (`C:\Users\gwinazki.ELJUMILLANO\Desktop\new-loop-front\api.md`) and is git-ignored (`.gitignore` line 27),
  so it does not exist in the `front-analytics` worktree. The source of truth is the backend's tracked
  `API.md` (Part A); the local `new-loop-front\api.md` is refreshed from it by hand, not committed.
- `CHANGELOG.md`.

Tests: `npx tsc --noEmit`, `npx vitest run` (pure modules: `controlProducts`, business mapping in services),
`npm run build`. Manual check in the browser against the deployed backend: route and product forms, a coffee
control from the panel, labels, Integraciones tab.

---

## Part C — App (`react-nati`)

Logic in `features/stock-controls/lib/` (jest), screens render.

Files:
- `features/stock-controls/types.ts` — `Business`; `business` on `Route`, `Product` and `StockControl`. FR-1.
- `features/stock-controls/services/productsApi.ts` — `getProducts(business)` sends `business` (still filters
  `active`); new `getAllProducts()` (no business, no active filter) for the pack sizes of the approval screen.
  FR-8, FR-9a.
- `features/stock-controls/lib/editControlLogic.ts` — `isEmptyLoadAllowed(controlType, business)` → false for
  `COFFEE` (FR-27a); `productsForControl(products, existingItems)` so edit/resubmit/correct show the lines
  already on the control (FR-9a); existing "at least one product" check reused for coffee (FR-27).
  Tests in `lib/__tests__/`.
- `features/stock-controls/lib/controlStatus.ts` — `Enviado` / `Error de envío` (FR-31).
- `app/new-control.tsx` — products loaded after a route is picked, with its business (reloaded when the route
  changes, draft restored only for the same route); `EmptyLoadToggle` hidden for coffee routes. FR-8, FR-27a.
- `app/edit-control.tsx` — `getProducts(control.business)` + existing lines; toggle hidden for coffee;
  "Datos de Aguas" → "Datos del remito" and the correction/pending texts without "Aguas". FR-9a, FR-27a, FR-31.
- `app/approval-detail.tsx` — line names keep coming from `item.productName` returned by the API (already the
  case), so lines kept by FR-9a (inactive or other-business products) always display. The products request is
  only used for pack sizes (`packByProduct`) and becomes a new unfiltered call in `productsApi.ts`
  (`getAllProducts()`: no business, no active filter) so those lines also keep their bundle format; a product missing
  from it shows plain units. No business filtering on this screen. FR-9a, FR-13, FR-14.
- `app/(tabs)/index.tsx` — no logic change (statuses unchanged); labels come from `controlStatus.ts`.
- `RouteSearchModal.tsx` — no change needed (the selected `Route` now carries `business`).
- `app.json` version bump, `CHANGELOG.md`, release per `docs/RELEASE.md`.

Tests: `npx jest`, `npx tsc --noEmit`. Manual check on a device against homologation (Café PRUEBA): coffee EXIT
with remito, coffee ENTRY accepted by the driver.

---

## Rollout
1. Backend: migrations turn everything into Water; no coffee route or product exists yet, so water is
   unchanged and old clients keep working (NFR-1, NFR-5). Set `CAFE_ENVIRONMENT` (PRUEBA on homologation for
   the first run; `CAFE_BASE_URL` only if Café is not at the default address) in the server `.env`, which
   `docker-compose.yml` passes to the container, then `docker compose up -d --build app`.
2. Panel, then the APK (auto-update).
3. Only after both: the admin checks that K, P, 5220, 5221 are free as product codes, creates them as Coffee,
   and marks routes 500–503 as Coffee. Extra safeguard: FR-9b already drops the zero lines old clients send,
   but old APKs/panels would still list coffee products on water routes, and a quantity typed on one would be
   rejected (FR-9).
4. Manual run on homologation against Café PRUEBA (completion criteria).

## FR coverage
| FR | Where |
|---|---|
| FR-1, FR-2 | V44, `Business`, `Route`, `Product`, DTOs/mappers; panel/app types |
| FR-3 | route/product DTOs; panel `DeliveryFormModal`, `ProductFormModal`, lists |
| FR-4 | existing unique constraints (untouched) |
| FR-5 | `RouteServiceImpl`, `existsByRouteIdAndStatusNot`, `RouteBusinessChangeNotAllowedException` |
| FR-6, FR-9a | `ControlLinesPlanner` (existing lines kept); panel/app `productsForControl` |
| FR-7, FR-10, FR-11 | `ControlLinesPlanner`, `StockControlServiceImpl.createControl` |
| FR-8 | `GET /products?business=`; panel `StockControlFormModal`; app `productsApi`, screens |
| FR-9, FR-9b | `ControlLinesPlanner`, `UsefulLine`, `ProductBusinessMismatchException` |
| FR-12, FR-27b | `ControlDates.defaultDate(type, business, today)` (pure, coffee EXIT = today); Café 422 shows as send error via `CafeAnswer` |
| FR-13, FR-14, FR-15 | unchanged approve/reject/create flow; events → `StockControlSendListener` |
| FR-16 | `StockControlSender`, `StockControlSenders`, events with business |
| FR-17, FR-18, FR-19 | `CafeRequestMapper`, `UsefulLine`, `CafeRouteNumber`, Café DTOs, `CafeClient` |
| FR-20, FR-21, FR-22 | `CafeAnswer`, `CafeIntegrationServiceImpl.markSent/markError` |
| FR-23, FR-23a–c | `CafeRetryPolicy`, `CafeRetryScheduler` + `findCafeRetryCandidates`, `retryIfDue` re-check under the row lock (D12), `AguasRetryScheduler` exclusion, issues classification |
| FR-23d | V45, `IntegrationAttempt`, `CafeIntegrationServiceImpl` |
| FR-24 | `CafeRouteNumber`, `CafeIntegrationServiceImpl.attempt` |
| FR-25, FR-26 | `application.properties`, `CafeProperties`, `CafeEnvironment` |
| FR-27 | `ControlLinesPlanner`; panel submit guard; app existing guard |
| FR-27a | app `isEmptyLoadAllowed`; panel has no empty-load option |
| FR-28 | `RemitoPdfGenerator` unchanged (useful lines of the control, branch header, stored numbers) |
| FR-29 | `remitoUnavailableReason`; panel remito messages |
| FR-30 | `correctControl` → `StockControlCorrectedEvent(business)` → `CafeIntegrationService.resend` |
| FR-31 | panel `constants.ts`, stock texts, audits labels; app `controlStatus.ts`, edit texts |
| FR-32 | `StockControlResponse.business`; panel list and detail badges |
| NFR-1 | Aguas service/mapper untouched; Aguas scheduler only excludes CAFE; existing tests green except the old Aguas wording and the inactive-line edit rejection (FR-9a exception) |
| NFR-2 | `domain/` classes with pure unit tests |
| NFR-3 | V44, V45 only; statuses and remito columns untouched |
| NFR-4 | Spanish user-facing messages; English code/docs |
| NFR-5 | additive API; rollout step 3 |
