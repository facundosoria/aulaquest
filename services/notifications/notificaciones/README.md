# notificaciones

Notificaciones y chat notifications service. Chat runs in this same application, under `/api/notifications/chat`: the gateway derives the route from the
service id and does not rewrite paths, so everything this service exposes has to live under its own
segment. The prefix is `app.chat.api-path` and is never written as a literal in a controller.

Delivery modules:

1. Discord (`notifications.discord`)
2. Email (`notifications.email`) — registration OTP plus product-email scaffolding
3. Telegram (`notifications.telegram`)

Discord and Telegram post to the course group when a destination is configured. Email goes out over SMTP.

## Start

Everything runs with Docker Compose from this folder. Kafka lives in `../event-bus` and is started
separately: it creates the `tpi-event-bus` network this compose joins.

1. `docker compose -f ../event-bus/docker-compose.yml up -d`
2. `docker compose up -d --build` — builds the image (Maven runs inside the build, no local `mvn package`
   needed) and starts `postgres`, `redis`, `mailpit` and `notificaciones`.
3. `docker compose ps` — every service ends up `healthy` (the app takes about a minute on first start).

| What | URL |
|------|-----|
| Readiness (DB + Redis), used by the Docker healthcheck | http://localhost:8080/actuator/health/readiness |
| Full health (includes mail) | http://localhost:8080/actuator/health |
| Swagger UI | http://localhost:8080/swagger-ui.html |
| Mailpit inbox | http://localhost:8025 |

Mailpit catches every email the app sends over SMTP (`mailpit:1025`): nothing leaves your machine and the
inbox is wiped when the container is recreated. A Mailpit outage does not mark the app unhealthy; mail
delivery has its own retry topics.

To run the app from the IDE instead: `docker compose up -d postgres redis mailpit`, then start it with
`SPRING_PROFILES_ACTIVE=kafka` and `KAFKA_BOOTSTRAP_SERVERS=localhost:9094` (mail defaults to `localhost:1025`).

## Kafka

- Consumes `challenges.events`, `courses.events`, `notifications.events`, `llm.events`, `market.events`, `chat.events`, `users.events` and `identity.audit.events` as `social-notifications-group`
- Consumes `notifications.events` (`EMAIL_*`) as `social-notifications-service-mail`
- Publishes via transactional outbox to `notifications.events`
- Failures go to `{topic}.DLT` after 3 retries of 2 seconds

Recipients depend on the event type. `payload.studentId` and `payload.docenteId` are UUIDs;
admins come from `NOTIFICATIONS_ADMIN_USER_IDS` (comma-separated UUIDs).

| Event type | Topic | Recipients |
|---|---|---|
| `CHALLENGE_PUBLISHED` | `challenges.events` | every id in `payload.studentUserIds` |
| `TRADE_ITEM_PUBLISHED` | `market.events` | active enrolled ids in `payload.studentUserIds` except `payload.publisherId` |
| `AUCTION_STARTED` | `market.events` | active enrolled ids in `payload.studentUserIds` except `payload.publisherId` |
| `AUCTION_CLOSED` / `AUCTION_CANCELLED` | `market.events` | archives active auction alerts for `payload.tradeItemId` |
| `RANKING_PERCENTILE_REACHED` (`payload.percentile`: `P90` or `P10`) | `challenges.events` | student and docente |
| `AI_GOVERNANCE_ALERT` | `llm.events` | docente and admins |
| `DATA_RETENTION_EXPIRING` | `notifications.events` | admins |
| `PASSWORD_CHANGED` | `users.events`, `identity.audit.events` | student |
| any other allowed type | its topic | student |

### Chat outbox relay

Chat events reach `chat.events` through the transactional outbox (`chat_outbox_event`), not directly.
Delivery is **at-least-once**: the relay publishes each claimed row and only then marks it, so a crash
between the send and the mark can republish. Duplicates across replicas are avoided by a lease, not by
exactly-once semantics.

- The relay claims a bounded batch with `FOR UPDATE SKIP LOCKED` and leases the rows for `lease-ms`, so
  a second replica skips what another holds and a crashed relay's rows come back when the lease expires.
- Each Kafka send is bounded by `send-timeout-ms`; a timeout, execution error or runtime exception is
  isolated per row, so one bad event never aborts the batch.
- A row that exhausts `max-attempts` becomes `FAILED`; retries back off exponentially from
  `backoff-base-ms`.
- `ChatOutboxRetentionJob` deletes old rows in bounded id-page chunks: `PUBLISHED` rows aged by
  `published_at`, `FAILED` rows aged by `next_attempt_at`, never `PENDING`. It is **not** gated by the
  `kafka` profile, so it also runs when the relay is absent, and it exposes the pending backlog as the
  Micrometer gauge `chat.outbox.pending`.

All keys live in `application-kafka.properties` and are env-overridable:

| Property | Env var | Default |
|---|---|---|
| `app.chat.outbox.poll-interval-ms` | `CHAT_OUTBOX_POLL_INTERVAL_MS` | `3000` |
| `app.chat.outbox.max-attempts` | `CHAT_OUTBOX_MAX_ATTEMPTS` | `10` |
| `app.chat.outbox.backoff-base-ms` | `CHAT_OUTBOX_BACKOFF_BASE_MS` | `3000` |
| `app.chat.outbox.send-timeout-ms` | `CHAT_OUTBOX_SEND_TIMEOUT_MS` | `5000` |
| `app.chat.outbox.batch-size` | `CHAT_OUTBOX_BATCH_SIZE` | `50` |
| `app.chat.outbox.lease-ms` | `CHAT_OUTBOX_LEASE_MS` | `30000` |
| `app.chat.outbox.retention-published-days` | `CHAT_OUTBOX_RETENTION_PUBLISHED_DAYS` | `7` |
| `app.chat.outbox.retention-failed-days` | `CHAT_OUTBOX_RETENTION_FAILED_DAYS` | `30` |
| `app.chat.outbox.retention-interval-ms` | `CHAT_OUTBOX_RETENTION_INTERVAL_MS` | `3600000` |
| `app.chat.outbox.retention-batch-size` | `CHAT_OUTBOX_RETENTION_BATCH_SIZE` | `500` |
| `app.chat.outbox.backlog-warn-threshold` | `CHAT_OUTBOX_BACKLOG_WARN_THRESHOLD` | `1000` |

## Templates (HU2/1)

In-app notification templates live in `notifications.templates`:

- `model/` — `NotificationTemplate` (immutable, validated on build), `TemplateStatus`, `VariableType`.
- `repository/` — `NotificationTemplateRepository` is the port the rest of the module uses;
  `JpaNotificationTemplateRepository` implements it over `notification_templates`.

Table rules: one row per `(template_id, version)`, rows are never overwritten (only `status` changes),
and a partial unique index keeps a single `APROBADA` version per `event_type`.

### Template syntax (T03)

`TemplateSyntaxValidator` checks a template before it is saved (call it from the admin
service, not from the domain constructor):

- placeholders are `{{nombre_variable}}`, snake_case, no nesting, delimiters balanced;
- every variable used in the title or body must be declared in `requiredVariables` or
  `fallbackValues` — otherwise `UNDECLARED_VARIABLE`;
- a declared variable that is never used is a warning, not an error.

Errors carry the field (`title`/`body`), the character position and a stable code
(`UNCLOSED_PLACEHOLDER`, `UNEXPECTED_CLOSE`, `NESTED_PLACEHOLDER`, `EMPTY_VARIABLE`,
`INVALID_VARIABLE_NAME`, `UNDECLARED_VARIABLE`). `TemplateValidationException` wraps the
result for the HTTP layer. `extractVariables(text)` is the shared parser for the renderer.

### Variable types (T06)

Every declared variable has a `VariableType` (`STRING` by default, so templates without types
keep rendering unchanged). `VariableTypeCoercer.coerce(value, type)` validates and formats a
payload value before substitution and **never throws**: a mismatch yields `Optional.empty()`
and the renderer applies the fallback, exactly as for a missing variable.

| Type     | Accepted input                                                                 | Output               |
|----------|--------------------------------------------------------------------------------|----------------------|
| `STRING` | any non-null value                                                             | `String.valueOf`     |
| `NUMBER` | `Number`, or text like `12`, `-3`, `12.5`, `12,5`                              | `12,35` (es-AR, ≤2 decimals, half-up, no grouping) |
| `DATE`   | `Instant`, `OffsetDateTime`, `ZonedDateTime`, `LocalDate(Time)`, `java.util.Date`, or ISO-8601 text | `dd/MM/yyyy` in `America/Argentina/Cordoba` |

### Chat templates (T07)

`V30__chat_notification_templates.sql` seeds two approved chat templates and active catalog triggers:

- `CHAT_MESSAGE_SENT` → `TPL_CHAT_MESSAGE_SENT`: no variables; `body` is deliberately not declared because it carries the message text.
- `CHAT_UNREAD_MESSAGES` → `TPL_CHAT_UNREAD_MESSAGES`: `unread_count` (`NUMBER`) and `window_started_at` (`DATE`).

### Admin API (T07)

`NotificationTemplateAdminController` manages the template lifecycle under
`/api/admin/notification-templates`:

| Method | Path | Effect |
|--------|------|--------|
| `POST` | `/` | Creates a template in `BORRADOR` (version 1). Validates syntax before saving (BR-01). |
| `PUT` | `/{templateId}` | Edits the latest version: an `APROBADA` one becomes a new `BORRADOR` version (BR-06). |
| `GET` | `/` | Lists the latest version of each template; optional `eventType` and `status` filters. |
| `GET` | `/{templateId}` | Returns the template with its full version history. |
| `POST` | `/{templateId}/approve` | Approves the latest draft, deprecating the approved version in use for that event type (BR-03). |
| `POST` | `/{templateId}/deprecate` | Deprecates the approved version in use. |

Errors are RFC-7807 `ProblemDetail`: `400` for syntax/domain violations (with an `errors`
array carrying `field`, `position`, `code` and `message`), `404` for unknown templates and
`409` for lifecycle conflicts.

### Authorization (T09)

Every admin endpoint requires the `ADMIN` role (`@PreAuthorize("hasRole('ADMIN')")`). The
gateway authenticates the caller and forwards the identity headers; `GatewayIdentityFilter`
maps the comma-separated `X-User-Roles` to `ROLE_*` authorities, so a user with
`X-User-Roles: ADMIN` gets `ROLE_ADMIN`. Anonymous requests get `401`, authenticated callers
without the role (including service tokens) get `403`. The acting admin recorded in
`updatedByAdminId` is the `X-User-Id` of the caller.

Template registration also rejects variable names that contain `password`, `token`, `secret`
or `api_key`, returning `400` with the `PROHIBITED_VARIABLE_NAME` error code (el equipo del módulo-T09, BR-02).

### Cache of approved templates (T10)

The render engine resolves the approved template through `ApprovedTemplateResolver`
(`findApproved(eventType)`), whose only implementation is `CachedApprovedTemplateResolver`: a
cache-aside over Redis (`notifications:templates:approved:{eventType}`) that falls back to the
repository and repopulates on a miss. An unavailable Redis is fail-open, exactly like the unread
counter cache. Every approved template is preloaded on startup (`ApprovedTemplateWarmUp`),
`approve`/`deprecate` evict the event type, entries carry a TTL (`app.notifications.templates.cache.ttl`,
default 24h) and `notifications.templates.cache` counters expose hit/miss ratios.

## Trigger catalog (HU2/3)

An admin-managed catalog of notification triggers maps `eventType → templateId → channel` and
decides, at runtime, whether an incoming event produces an in-app notification. Code lives in
`notifications.triggercatalog`; tables `notification_trigger_catalog` and `trigger_catalog_audit`
come from `V6__notification_trigger_catalog.sql`, and the mandatory-trigger flag from
`V8__add_system_required_to_trigger_catalog.sql`.

### Admin API

`TriggerCatalogController` manages the catalog under `/api/admin/notification-triggers`
(`ADMIN` role): `POST` (create, 201/409/422), `GET` (cache-first list), `PATCH /{triggerId}`
(reassign template and/or flip status, 200/400/404/409/422). Every write records an append-only
audit row in the same transaction, and the in-memory cache is refreshed **after commit**.

### Runtime pipeline (T12–T14)

`NotificationService` resolves each event through `TriggerResolver`, which reads the in-memory
`TriggerCatalogCache` (never the database per event):

- **active** trigger → the pipeline continues with the trigger's template and channel;
- **unknown** or **inactive** trigger → the event is **silently discarded** (no template, no
  notification, no Kafka retry/DLQ) and one structured `notification_event_skipped` WARN log is
  emitted with `reason` (`TRIGGER_NOT_FOUND` / `TRIGGER_INACTIVE`), `eventId`, `eventType` and
  `producer` — never the payload;
- a **technical failure** propagates as an exception so retry/DLQ stay distinct from skips.

The trigger is resolved **once per event** into an immutable routing decision, and the cache swaps
snapshots atomically, so a live template reassignment is coherent: events already resolved may
finish with the previous template while later events use the new one.

The cache is preloaded on startup (`TriggerCatalogWarmUp`). `V12__seed_system_triggers.sql` loads
the mandatory triggers (`system_required = true`) for every event type this service consumes, and
`V13__seed_system_templates.sql` loads the matching `APROBADA` template for each one. Extra triggers
are created through the API. An event type without an `ACTIVO` trigger is discarded like an unknown
trigger.

### Mandatory triggers (T15)

A trigger with `systemRequired = true` cannot be administratively disabled: a `PATCH` to
`INACTIVO` is rejected with `409 SYSTEM_TRIGGER_CANNOT_BE_DISABLED` and leaves the database, the
cache and the audit trail unchanged. Template reassignment is still allowed, and the flag itself is
not exposed on the admin DTOs. The flag originates from trusted system configuration (migration or
privileged process), not from ordinary admin input.

## Database migrations

- Flyway scripts go in `src/main/resources/db/migration/V<n>__<name>.sql`.
- **Before merging, your migration takes the number after the highest one already in `develop`.**
  Two files with the same `V<n>` make the app fail at startup, and git will not flag it as a conflict.
- If your local Postgres already ran a different script with that number, reset it:
  `docker compose -f docker-compose.yml down -v`.
- Flyway Community has no down migrations; manual rollbacks live in `db/rollback/` and are never
  picked up by Flyway.

## Integration tests

Tests that need a real PostgreSQL extend `PostgresIntegrationTest` (`src/test/java/.../support`):
it starts a Testcontainers `postgres:16-alpine`, runs the Flyway migrations and validates the JPA
schema against them (`integration` profile). Docker Desktop must be running; without it those
tests are skipped, not failed. Everything else keeps running on H2.
