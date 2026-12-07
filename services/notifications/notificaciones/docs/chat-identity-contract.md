# Chat identity contract (decision D2)

How the chat module learns who is calling. It never validates a JWT: the API Gateway does, and
rewrites a small set of headers. This is the agreement with el equipo del módulo (Identidad y Usuario), decision **D2**
of HU3/5.

## The headers

The Gateway injects, for an authenticated person:

| Header | Value |
|---|---|
| `X-Principal-Type` | `user` |
| `X-User-Id` | the user's UUID |
| `X-User-Roles` | `ADMIN,GESTOR,PROFESSOR,STUDENT`, comma-separated, no spaces, no duplicates, no trailing comma |

For a service-to-service call it injects `X-Service-Id` and `X-Service-Scopes` instead.

The role values travel **without** the `ROLE_` prefix. This service adds it when it builds the Spring
Security authorities, which is why the annotations read `hasRole('ADMIN')` and not
`hasRole('ROLE_ADMIN')` (`common/security/GatewayIdentityFilter`).

## Why they are trustworthy

- The role comes from the `roles` claim of the **JWT**, which the Gateway validates (a session that
  passed **2FA**).
- The Gateway **erases** the five reserved headers (`X-Principal-Type`, `X-User-Id`, `X-User-Roles`,
  `X-Service-Id`, `X-Service-Scopes`) on **every** inbound request, public routes included, and only
  then injects the real set derived from the validated token. A forged `X-User-Roles: ADMIN` is
  replaced, never honoured.
- This holds **only while the service does not publish its port**. Publishing it would let a forged
  header in without credentials, so the deployment uses `expose:`, never `ports:`.
- The person's token travels in the `fu_at` cookie, not in an `Authorization` header; the service
  reads identity only from the `X-*` headers and never parses a token.

## What the module does with them

- `GatewayIdentityFilter` builds the `Authentication`: `X-User-Roles` values become `ROLE_*`
  authorities; `X-Service-Scopes` maps `MS` to `ROLE_MS` and the rest to bare authorities. A missing
  or blank `X-User-Roles` authenticates the person with **no** authorities, so role checks fail closed.
- Method security is on (`@EnableMethodSecurity`), so an admin surface is guarded with
  `@PreAuthorize("hasRole('ADMIN')")`; a non-admin authenticated caller gets 403 and an anonymous one
  gets 401, both as `application/problem+json`.

## Permission-based write actions

`@RequirePermission` keeps legacy roles authoritative in `AUTHZ_MODE=off` and `shadow`; `shadow` also
records permission differences. In `AUTHZ_MODE=on`, the organization-scoped permission is required.

| Operation | Permission in `on` mode | Legacy role in `off`/`shadow` | Additional rule |
|---|---|---|---|
| `PATCH /api/notifications/chat/incidents/{incidentId}/resolve` | `notifications.incident.write` | `PROFESSOR`, `ADMIN` | Non-admin callers must still be teachers of the incident's course. |
| `POST /api/chat/retention/batches/{batchId}/extend` | `notifications.retention.write` | `ADMIN` | The decision remains scoped to the batch's organization. |
| `POST /api/chat/retention/batches/{batchId}/anonymize` | `notifications.retention.write` | `ADMIN` | The decision remains scoped to the batch's organization. |
| `GET /api/notifications/moderation-incidents` | `notifications.moderation.read` | `PROFESSOR`, `DOCENTE`, `ADMIN` | Read-only; incident write permission is not used for this endpoint. |
