# Spec 012 — Coffee business (Lavazza) in entry and exit controls

Status: approved

<!-- Keep the "Status:" line and the [NEEDS CLARIFICATION] markers literal: commands search for them. -->

## Context and goal
LOOP controls what delivery trucks take out (EXIT) and bring back (ENTRY) and sends every control to the
external water system ("Aguas"), which answers with the form and remito numbers printed on the remito.
Today LOOP knows a single business: every route is a water route and every control is created with the
whole active product catalog.

A second business, Lavazza coffee ("Café"), joins LOOP. Only four routes are coffee routes (500, 501, 502,
503), they carry their own products (coffee machines, orders, frothers, thermoses) and their controls must
go to Café's own external system, which has the same responses as Aguas but different request fields. The
goal is that a controller checking a coffee route sees and counts only coffee products, the driver accepts
the entry control exactly as today, and the control reaches Café instead of Aguas, with the same remito,
retries and corrections that water already has. Nothing changes for water routes.

## Users / actors
- **Admin** (panel): marks which business each route and each product belongs to.
- **Controller** (mobile app): creates entry and exit controls of coffee routes.
- **Driver** (mobile app): accepts or rejects entry controls of coffee routes.
- **Supervisor / admin / viewer** (panel): follows coffee controls, their send status and remitos;
  supervisors and admins correct sent entry controls.
- **Café system** (external): receives coffee entry and exit controls.

## User stories
- US-1. As an admin, I want to mark a route and a product as Water or Coffee so that LOOP knows which
  products to count and where to send each control.
- US-2. As a controller, I want a coffee route to show only coffee products so that I count only what that
  truck carries.
- US-3. As a driver of a coffee route, I want to accept or reject the entry control as I do today so that
  nothing reaches Café without my approval.
- US-4. As a supervisor, I want coffee controls sent to Café, retried when they fail and printed on the same
  remito so that the coffee operation works like the water one.

## Definitions
- **Business**: the company a route or product belongs to. Values: **Water** and **Coffee**.
- **Coffee route / water route**: a route whose business is Coffee / Water.
- **Business of a control**: the business of its route at the moment the control is created; it does not
  change afterwards.
- **Café**: the external system of the coffee business. **Aguas**: the external system of the water business.
- **Send / sent / send error**: the delivery of a control to the external system of its business. The
  stored statuses keep their current names (sent to Aguas, Aguas error) for every business; only the labels
  shown to users become generic.
- **Café environment**: the target database on Café's side (test or production), chosen by configuration.
- **Useful product line**: a product line of a control with at least one quantity greater than zero
  (ENTRY: total, full or exchange; EXIT: total).
- **Argentina time**: `America/Argentina/Buenos_Aires` (UTC-3).

## Functional requirements (EARS)

### Business of routes and products
- FR-1: THE SYSTEM SHALL keep a business (Water or Coffee) on every route and on every product.
- FR-2: THE SYSTEM SHALL treat every route and product that existed before this change, and every new route
  or product created without a business, as Water.
- FR-3: WHEN an admin creates or edits a route or a product in the panel, THE SYSTEM SHALL let them choose its
  business and SHALL show the current business in the route and product forms and lists.
- FR-4: THE SYSTEM SHALL keep route codes and product codes unique across both businesses; a duplicated code
  is rejected as it is today.
- FR-5: IF an admin tries to change the business of a route that already has stock controls, THEN THE SYSTEM
  SHALL reject the change with an error explaining that a route with controls cannot change business.
  Cancelled controls do not count; a route without controls, or with only cancelled ones, can still be changed.
- FR-6: WHEN an admin changes the business of a product, THE SYSTEM SHALL apply it only to product lines added
  afterwards; lines already on a control are kept (see FR-9a).

### Creating and editing controls
- FR-7: WHEN a control is created for a route, THE SYSTEM SHALL create its product lines with only the active
  products of the route's business, at zero, as it does today with the whole catalog.
- FR-8: WHEN the app or the panel shows the products to count for a route, THE SYSTEM SHALL show only the
  active products of that route's business.
- FR-9: IF a product line is added to a control, on creation, edit, resubmission after a driver rejection or
  correction, for a product whose business differs from the control's business and with a quantity greater than
  zero, THEN THE SYSTEM SHALL reject it with a validation error naming the product.
- FR-9b: WHEN a request brings a new line for a product whose business differs from the control's business and
  every quantity of that line is zero (as older app and panel versions send), THE SYSTEM SHALL drop that line
  silently: it is neither stored nor sent.
- FR-9a: WHEN a control is edited, resubmitted after a driver rejection or corrected, THE SYSTEM SHALL keep the
  product lines it already has, even if their product has since changed business or become inactive, and SHALL
  send them if they have a quantity greater than zero.
- FR-10: IF a control is created for a route whose business has no active products, THEN THE SYSTEM SHALL
  reject it with an error stating that the business has no active products.
- FR-11: THE SYSTEM SHALL capture the same quantities for coffee products as for water products: total, full
  and exchange on ENTRY, total on EXIT.
- FR-12: THE SYSTEM SHALL default the control date of a coffee control to today (Argentina) for both ENTRY and
  EXIT, because coffee trucks are loaded and leave the same day; water keeps its rules (ENTRY: today; EXIT: next
  delivery day, Sunday skipped). The operator can still choose another date, and THE SYSTEM SHALL not block a
  date outside what Café accepts; such a send fails with 422 and shows as send error (FR-22).

### Driver acceptance
- FR-13: WHEN an ENTRY control of a coffee route is submitted, THE SYSTEM SHALL put it in pending driver
  approval and SHALL send it to Café only after the driver approves it, exactly as for water.
- FR-14: WHEN the driver rejects an ENTRY control of a coffee route, THE SYSTEM SHALL return it to the
  controller as it does for water, without sending anything to Café.
- FR-15: WHEN an EXIT control of a coffee route is created, THE SYSTEM SHALL send it to Café right away, as
  EXIT controls of water routes are sent to Aguas.

### Sending to the right system
- FR-16: WHEN a control has to be sent, THE SYSTEM SHALL send it to Café if the control's business is Coffee
  and to Aguas if it is Water; a control is never sent to both.
- FR-17: WHEN a coffee ENTRY control is sent, THE SYSTEM SHALL send to Café's entry operation: the route number
  (the route code as an integer, as today), and for each useful product line the product code, total, full and
  exchange quantities; the controller's username as supervisor, cut to 20 characters, or no supervisor field
  when the controller has no username (Café then uses its own default); the control's observations as
  comments, cut to 255 characters; and the configured Café environment.
- FR-18: WHEN a coffee EXIT control is sent, THE SYSTEM SHALL send to Café's exit operation: the route number
  (as in FR-17), for each product line with total greater than zero the product code and total, the control
  date as the date (year-month-day, Argentina time), and the configured Café environment.
- FR-19: THE SYSTEM SHALL never send to Café a product line whose quantities are all zero, nor the same
  product twice in one send.
- FR-20: WHEN Café answers success to an EXIT send, THE SYSTEM SHALL store the form and remito numbers it
  returns on the control and mark it as sent, as with Aguas.
- FR-21: WHEN Café answers success to an ENTRY send, THE SYSTEM SHALL mark the control as sent; as with Aguas
  today, nothing else from the entry answer is stored (form and remito numbers are stored only if present).
- FR-22: IF Café gives any non-2xx answer, a 2xx answer without `success: true` (success false, missing, or a
  body that cannot be read), or no answer, THEN THE SYSTEM SHALL
  mark the control as send error, record Café's message and status code with the control, and log the failure
  with its cause.
- FR-23: WHILE a coffee control is in send error and Café's latest answer is not a 409 on an EXIT, THE SYSTEM
  SHALL retry it with the same mechanism and limits as water controls (today 5 retries, every 5 minutes),
  counting only the attempts whose answer was not such a 409.
- FR-23a: WHILE a coffee EXIT control is in send error and Café's latest answer is a 409, whatever its message
  (routes not generated yet, lock timeout, missing receipt type configuration...), THE SYSTEM SHALL retry it only
  every 15 minutes until the end of its control date (23:59:59 Argentina time), not in the 5-minute retries,
  and SHALL not count these attempts toward the limit of FR-23. Café's message stays visible so a configuration
  error is noticed.
- FR-23b: WHEN the latest answer of a coffee EXIT changes between 409 and any other error, THE SYSTEM SHALL
  switch to the policy of that answer (FR-23 or FR-23a) from the next attempt on.
- FR-23c: WHEN the control date of a coffee EXIT retried under FR-23a ends without a successful send, THE SYSTEM
  SHALL stop retrying it, leave it in send error with Café's last message visible in the panel, and log that
  automatic retries ended. Café rejects past dates, so it cannot be re-sent: the operator must cancel and
  recreate it, or load it in Café directly.
- FR-23d: THE SYSTEM SHALL record every send attempt of a coffee control (time, Café status code and message),
  so the retry schedule of FR-23 and FR-23a can be verified.
- FR-24: IF the route code of a coffee control is not an integer, THEN THE SYSTEM SHALL not call Café and SHALL
  mark the control as send error with a message stating the route has no number.
- FR-25: THE SYSTEM SHALL take the Café base address and the Café environment from configuration; when not set,
  the base address defaults to the same host as the Aguas default today (192.168.0.58) and the environment to
  PRUEBA; Café credentials, if any, stay out of the code and the logs.
- FR-26: IF the configured Café environment is not one of PRUEBA, TEST or PROD, compared ignoring case (`prod` =
  `PROD`, as Café does), THEN THE SYSTEM SHALL refuse to start with an error naming the invalid value.
- FR-27: IF a coffee ENTRY or EXIT control has every quantity at zero on creation, edit, resubmission after a
  driver rejection or correction, THEN THE SYSTEM SHALL reject it with a validation error stating that a coffee
  control needs at least one product with quantity; water controls keep today's behavior.
- FR-27a: WHILE the route being controlled is a coffee route, THE SYSTEM SHALL not offer the empty load options
  ("Sale sin carga" / "Vino sin carga") in the app or the panel.
- FR-27b: WHEN an operator chooses a coffee EXIT control date more than one day ahead, THE SYSTEM SHALL send it
  right away with its control date, as water does (see Risks).

### Remito
- FR-28: WHEN the remito of a coffee EXIT control is printed, THE SYSTEM SHALL use the same layout and header
  as water remitos (the branch's data), with Café's form and remito numbers and only the coffee product lines.
- FR-29: WHILE a coffee EXIT control has no form and remito numbers from Café, THE SYSTEM SHALL block its remito
  as it does for water today, with a reason that does not name Aguas (generic wording, valid for both
  businesses).

### Corrections
- FR-30: WHEN a supervisor or admin corrects an ENTRY control of a coffee route in sent or send error status,
  THE SYSTEM SHALL apply the same rules as for water (ENTRY only, reason required) and re-send it to Café, not to
  Aguas.

### Labels in the panel and the app
- FR-31: THE SYSTEM SHALL label the sent and send error statuses as "Enviado" and "Error de envío" in the panel
  and the app, for both businesses, and SHALL word every user-facing send or remito message without naming
  Aguas.
- FR-32: WHEN a panel user looks at a control or a control list, THE SYSTEM SHALL show the control's business
  (Agua / Café) so coffee controls can be told apart.

## Non-functional requirements
- NFR-1: Water routes behave exactly as today: same products, same requests to Aguas, same statuses, same
  remito. The only visible changes for water are the generic wording of FR-29 and FR-31 and FR-9a, which also
  applies to water: an edit, resubmission or correction keeps lines whose product became inactive (today such
  edits fail). Existing tests of the water flow stay green, except assertions on the old Aguas wording and on
  that rejection.
- NFR-2: The choice of products by business, the building of the Café requests (useful lines, cuts to 20
  and 255 characters, date format) and the choice of retry policy are testable without a database or network.
- NFR-3: Stored status values do not change. Stored-data changes: the business on routes and products (Water for
  existing rows), and the record of every coffee send attempt (FR-23d).
- NFR-4: User-facing text is in Spanish; specs and code in English.
- NFR-5: Deploying the backend alone does not break the current panel or app: they keep working with water
  routes; showing only coffee products in the app depends on the backend list of products by route (FR-8).

## Edge cases
- A coffee route with an EXIT made on the same day: the date sent is today, which Café accepts.
- Coffee EXIT sent before Café's ERP generated the routes of its date (early in the morning for today's default
  date, or a date picked by hand for tomorrow): Café answers 409; the control stays in send error and is retried
  every 15 minutes until its control date ends (FR-23a).
- A 409 EXIT that later gets a different error (e.g. 500): from then on the normal policy applies, counting only
  non-409 attempts; if that error later turns into a 409 again, FR-23a takes over (FR-23b).
- A 409 caused by a Café configuration problem (e.g. missing receipt type): retried every 15 minutes all day; its
  message is visible in the panel so someone can fix it on Café's side.
- A coffee EXIT still failing when its control date ends: stays in send error with Café's last message; it cannot
  be re-sent (Café rejects past dates), so the operator cancels and recreates it, or loads it in Café directly
  (FR-23c).
- Café has no idempotency: if Café committed an exit but LOOP got no answer, a retry may create a second remito in
  Café. LOOP logs every attempt with its answer (FR-23d) and shows the remito numbers it stored; duplicates are
  resolved in Café by hand.
- Coffee EXIT whose operator picks a date after tomorrow: sent right away (FR-27b); with Café's current setting it
  answers 422 and the control stays in send error (see Risks). The default date (today, FR-12) is always accepted.
- A coffee control whose quantities are all zero, on creation, edit, resubmission after a driver rejection or
  correction: rejected (FR-27).
- A product that became inactive or changed business after the control was created: its line stays on the control
  through edit, resubmission and correction, and is sent if it has a quantity greater than zero (FR-9a).
- A route that already has non-cancelled controls cannot change business (FR-5), so a trip is never split between
  Aguas and Café.
- Two lines of the same product in one control cannot happen (one line per product); FR-19 guards the send.
- Supervisor username longer than 20 characters or observations longer than 255: cut, never rejected. Controller
  without a username: supervisor not sent.
- Café test database is restored nightly from production: what was sent to PRUEBA disappears the next day.
- A product code used by both businesses cannot exist (FR-4); if the Lavazza codes K, P, 5220, 5221 already
  exist as water products, the admin must resolve it before loading them.
- Café rejects any product other than K, P, 5220 and 5221 with 422; a new coffee product added in LOOP but not in
  Café ends in send error with Café's message.

## Out of scope
- Analytics, load balance exports, load forecast, dispensers, driver settlement, Odoo and receipt photos for
  coffee routes (they keep their current behavior and may include or ignore coffee data as they do today).
- Branch data in the Café exit (Café's exit has no branch fields).
- Pending arrivals, route order and other lists: unchanged, coffee routes appear in them like any route.
- Choosing PROD as Café environment on homologation: it is a configuration value, decided at deploy time.
- Separate retry policies per business, other than the coffee 409 case (FR-23a).
- Moving a route that already has controls to the other business (FR-5 forbids it).
- Detecting or undoing duplicate remitos in Café.

## Risks
- The R060 remito numbering issue reported for Café is on Lavazza's side; LOOP prints what Café returns.
- Café accepts exits only for today or tomorrow (their server setting `CAFE_PRODUCTS_SALIDA_DIAS_ADELANTE=1`).
  Coffee exits default to today (FR-12), so only a date picked by hand after tomorrow ends in a validation error
  (422, automatic retries do not help), visible as send error.
- Café has no idempotency: a retry after a lost answer may create a duplicate remito in Café, resolved there by
  hand.
- Café's entry uses its own "today" (Argentina): an ENTRY approved after midnight is recorded by Café on the
  next day, while LOOP keeps the control date.

## Completion criteria
Every FR covered by a green automated test, the backend, panel and app checks of each repo passing, API docs
updated, and a manual run on homologation against Café PRUEBA: one coffee EXIT with remito printed and one coffee
ENTRY accepted by the driver and sent.

## Open questions
None. Answered by the owner (2026-12-25):
- All-zero coffee controls are not allowed (FR-27, FR-27a).
- Coffee exits answered 409 keep retrying every 15 minutes until the control date ends (FR-23a to FR-23c).
- Coffee exits dated more than one day ahead are sent like water, right away (FR-27b).
- A route with controls cannot change business (FR-5).

## Changes after approval (2026-12-25)
Decided by the owner while planning:
- FR-9a applies to both businesses; NFR-1 lists it as an explicit exception for water.
- FR-9 reworded and FR-9b added: zero-quantity lines of another business (sent by older clients) are dropped
  silently; only lines of another business with a quantity greater than zero are rejected.
- FR-22: a 2xx answer without `success: true` or with an unreadable body is a send error.
- FR-26: the environment value is compared ignoring case.
- Cancelled controls of a route that later changes business show the route's new business (no new column).

## Changes after approval (2026-12-26)
Decided by the owner after the first deploy:
- FR-12: coffee EXIT controls default to today, not to the next delivery day: coffee trucks are loaded and leave
  the same day. FR-27b, the matching edge case and the Café date risk were reworded; Lavazza no longer needs to
  accept exits two days ahead.
