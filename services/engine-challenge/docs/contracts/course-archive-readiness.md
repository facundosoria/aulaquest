# Course archive readiness

Requested by el equipo del módulo Cursos in [engine issue #222](https://github.com/2026-P4-BE/tpi-engine-challenge/issues/222).
This contract describes the engine's contribution to the cohort archive check.
It does not determine whether a student has completed the cohort's curriculum.

## Request and authentication

`GET /api/engine-challenge/courses/{courseId}/archive-readiness?organization_id={organizationId}`

`courseId` is the UUID that Cursos calls `courseCohortId`, not a course template ID.
The engine stores it as `attempt.course_id`. `organization_id` is required; all counters
are filtered to that organization in the database query. Without it, the route answers
the generic `404 route-not-found` used when Engine has no organization context.

Cursos calls this route through the API Gateway with a service token:

- Service identity: `course-service`.
- Audience: `engine-challenge-service`.
- Required scope: `attempts.archive.read`.

The Gateway validates the JWT, its audience and the service identity, removes
client-supplied identity headers and forwards the authenticated identity.
The engine requires `ROLE_MS`, principal name `course-service` and authority
`attempts.archive.read`. Other service identities and user tokens are forbidden,
including administrators. The engine does not parse or independently validate JWTs.

Before platform integration, Identity must register `attempts.archive.read` for
audience `engine-challenge-service` and grant it to `course-service`. In the
current users-service configuration, the `USERS_SCOPE_CATALOG` entry is
`attempts.archive.read:engine-challenge-service`. Gateway routing and scope
policy must allow this call. This repository change does not register platform
credentials or change another service's scope catalog.
The engine must remain reachable only through the trusted Gateway/internal network.
Sending arbitrary `X-*` headers directly is not an authenticated platform test.

## Response

HTTP 200, `application/json`:

```json
{
  "course_id": "33333333-3333-3333-3333-333333333333",
  "ready": false,
  "open_count": 3,
  "missing_score_count": 1,
  "completed_result_count": 15
}
```

All counters are non-negative 64-bit integers. The response always echoes
`course_id`. An unknown cohort or a cohort with no active attempt rows returns
HTTP 200 with all counters zero and `ready: true`. No remote Cursos lookup occurs.

| Field | Meaning |
|---|---|
| `open_count` | Non-deleted attempts in `PROVISIONING`, `STARTED`, `SUBMITTED`, `EVALUATING` or `PENDING_MANUAL`. |
| `missing_score_count` | Non-deleted `COMPLETED` attempts without a definitive academic result. |
| `completed_result_count` | Non-deleted `COMPLETED` attempts with a definitive academic result. |
| `ready` | True exactly when `open_count == 0` and `missing_score_count == 0`. The engine defines no additional blockers for this query. |

`PARTIAL_PENDING` is a Desafíos prácticos correction response, not an engine attempt state.
An attempt waiting for that correction remains `SUBMITTED` and counts as open.
Manual grading is represented by `PENDING_MANUAL` and also blocks archival.
`COMPLETED` and `FAILED` are not open states.

## Required academic results

For this endpoint, a required result means **one result for each non-deleted
attempt in lifecycle state `COMPLETED` for the requested cohort**. The query
counts attempts, not students, challenges, latest attempts or best grades.

A definitive result is the non-deleted `attempt_result` row with a non-null
`score` and academic verdict `PASSED` or `FAILED`. A missing result row, a
logically deleted result, a null score or a `PENDING` verdict counts as one
missing score. A `PENDING` row is not definitive even if it contains a score.
The schema permits only one result row per attempt.

- Mandatory and optional challenges follow the same rule. Once an attempt
  completes with a verdict, its grade must be definitive.
- Lifecycle `FAILED` means exceptional closure without an academic verdict,
  such as expiration, cancellation or abandonment. It requires no score and
  contributes to neither result counter. Academic verdict `FAILED` on a
  scored `COMPLETED` attempt is a definitive grade and contributes to
  `completed_result_count`.
- `RECOVERY`, `LLM` and `NORMAL` all follow the same lifecycle and score rules.
  Recovery or LLM attempts still block while open and require a score when
  `COMPLETED`; reward differences do not exempt their correction.
- Not-started challenges have no attempt row and do not contribute to any
  counter. The engine has no cohort roster or authoritative list of assigned
  challenges. Cursos must check required curriculum completion separately.
- Attempts with `deleted_at` are excluded from every counter, including their
  results. A deleted result on an otherwise active `COMPLETED` attempt is
  missing, rather than proof of a definitive grade.
- Open attempts do not also contribute to `missing_score_count`. Their
  pending work is already represented by `open_count`.

## Errors

Errors use the engine's existing `application/problem+json` format.

| HTTP status | Condition |
|---|---|
| 400 | `courseId` is not a UUID. |
| 401 | Missing or invalid authenticated identity. The Gateway also rejects invalid or expired tokens. |
| 403 | Missing archive scope, wrong service identity or user identity. The Gateway rejects an incorrect token audience. |
| 404 | Missing `organization_id`; Engine has no organization context. |
| 503 | Persistence cannot provide the aggregate. No readiness response or zero-counter fallback is returned. |

A persistence failure returns problem type
`https://tpi.utn.frc/errors/service-unavailable`, a sanitized detail and
`Retry-After: 5`. Cursos must treat 503 as unavailable, not as archive approval.

## Consistency and indexes

The three counters come from one aggregate database statement, filtered by
`organization_id` and `course_id`, with a left join on `attempt_result.attempt_id`. The engine
does not load attempts or query each student. A single statement avoids mixing
counts from different snapshots during concurrent corrections.

The organization-scoped index from migration V82 covers
`attempt(organization_id, course_id, status)`. The unique constraint
`uq_attempt_result_attempt_id` from migration V10 indexes
`attempt_result(attempt_id)`; V40 dropped the plain `idx_attempt_result_attempt_id`
from V2 because it duplicated that index. Result rows are looked up by that key
before testing score, verdict and deletion, so this query needs no additional
index or migration.

This is a read-only observation, not an archive lock or an atomic handshake
with Cursos. New attempts can open after a successful check. Cursos must prevent
new cohort activity during its archive transition if it needs that guarantee.
