# Course projection (HU3/12)

The chat module resolves every per-message permission against a **local, read-only copy** of the
courses, their memberships and their roles, instead of asking the courses microservice on the hot
path. This document is the contract that copy is built on.

Owner: Notificaciones y chat (Fran). Story: HU3/12 — Proyección local de cursos, membresías y roles.

## Decision D4 — `course_id` is the cohort

The unit of the courses domain is the **cohort** (`course_cohort_id`), not the base course: a cohort
has its own dates, its own roster and its own professor, and it is the instance the students
actually attend. The chat keys every channel and membership on the cohort, so `course_id` in the
projection tables is the cohort identifier. This matches the events the courses domain already
publishes (`COURSE_COHORT_ACTIVATED`, `PROFESSOR_ASSIGNED`) and the note in
`V18__course_triggers_match_real_events.sql`.

## Event contract (T01, provisional)

- **Topic:** `courses.events` (`app.kafka.topics.courses-lifecycle`).
- **Consumer group:** `tema-11-chat-courses`, exclusive to this projection. Kafka delivers a copy
  per group, so already running under another group does not interfere.
- **Envelope:** `event_id`, `event_type`, `event_version`, `timestamp`, `producer`, `payload`.
  Only `event_version = 1` is processed; any other version is acknowledged and skipped.
- **Payload fields used:** `course_cohort_id` (falls back to `course_id`), `status`, `student_id`,
  `professor_id`, `user_id`, `role`.

| Event type | Projection effect |
|---|---|
| `COURSE_COHORT_ACTIVATED` | course → `ACTIVE` |
| `COURSE_COHORT_ARCHIVED` | course → `ARCHIVED` |
| `COURSE_COHORT_DISABLED`, `COURSE_COHORT_DEACTIVATED` | course → `DISABLED` |
| `app.chat.course.draft-event` (default `COURSE_COHORT_CREATED`) | course → `DRAFT` |
| `COURSE_COHORT_STATUS_CHANGED` | course → `status` field, normalized |
| `STUDENT_ENROLLED` | student membership active |
| `STUDENT_UNENROLLED`, `STUDENT_DROPPED`, `STUDENT_DISENROLLED` | student membership closed |
| `PROFESSOR_ASSIGNED` (role `PROFESSOR`) | professor membership active |
| `PROFESSOR_UNASSIGNED`, `PROFESSOR_REMOVED` | professor membership closed |

Every external wording of a state is translated to the canonical `CourseStatus`
(`DRAFT | ACTIVE | ARCHIVED | DISABLED`) by `CourseStatusNormalizer`; an unknown value fails closed
to `DISABLED`. The name of the DRAFT event is a property because that event is not published yet:
the day the contract lands it is a configuration change, not a code change.

The event names and field names above are the ones agreed while T01 is still open. When the contract
is signed, this table is the single place to update.

## Consumption rules (T04)

- **Idempotent by `event_id`:** a redelivered event changes nothing (`chat_course_processed_event`).
- **Ordered by `updated_at`:** an event older than what is stored is dropped, so a rebalance cannot
  roll the projection backwards.
- **Unknown course is created, never discarded.**
- **Corrupt contract** (unparseable JSON, missing `event_id`, missing course, missing user on a
  membership) is **not swallowed**: the exception escapes and the poller's error handler routes the
  record to `courses.events.DLT`. Events the projection has nothing to do with are acknowledged and
  skipped.
- The projection is **read-only outside the consumer**: only `CourseProjectionWriter` writes it.

## Initial backfill (T07)

The consumer group is new, so on its first start it replays the whole topic history (the group's
offset is `earliest`). During that initial backfill the projection must be filled **without** firing
the change hook, or a startup would make whoever reacts to the hook provision chats for courses that
ended long ago.

The switch is `app.chat.course.backfill.silent` (`CHAT_COURSE_BACKFILL_SILENT`, default `false`).
While it is `true`, `CourseProjectionWriter` still writes the projection and records idempotency, but
does **not** publish `CourseProjectionChangedEvent`. Rollout:

1. Deploy with `CHAT_COURSE_BACKFILL_SILENT=true` and let the group drain its backlog.
2. Restart with `CHAT_COURSE_BACKFILL_SILENT=false` (the default); from then on every real change
   fires the hook.

## Internal API (T06)

`CourseProjectionService` answers, with no outbound HTTP:

- `courseStatus(courseId)` — the canonical state, or `DISABLED` when the course is not projected.
- `commonActiveCourses(firstUserId, secondUserId)` — active courses two people share (direct chats).
- `teacherStudentCourses(teacherId, studentId)` — courses that link a teacher and a student, live
  or ended.
- `activeMembers(courseId)` — the current roster of a course, with roles.

When the projection changes, `CourseProjectionChangedEvent` is published inside the writing
transaction. Anyone that must react to an activation or a roster change subscribes to it (with
`@TransactionalEventListener(phase = AFTER_COMMIT)`) instead of consuming Kafka a second time.

## Eligibility cache (T08)

The direct-chat eligibility check ("do these two share an active course?") is answered from a cache
so it stays under 30 ms (BR-01).

- **What is cached:** the active courses of a user, key `chat:activeCourses::<userId>`. It is the
  query `CourseEligibilityService.activeCoursesOf`, in its own bean so Spring's cache interceptor
  applies across the bean boundary.
- **Store:** Redis (`spring.cache.type=redis`), so the invalidation is visible to every replica.
  TTL `5m` (`CHAT_COURSE_CACHE_TTL`) is only a safety net.
- **Invalidation:** `CourseProjectionCacheListener` reacts to `CourseProjectionChangedEvent` after
  commit and empties the cache (`@CacheEvict(allEntries = true)`), so any lifecycle change is
  reflected well inside the 5 s of BR-02.
- **Tests:** the cache runs on the in-memory Spring manager (`spring.cache.type=simple`), so no
  Redis is needed.

During the initial backfill (T07) the hook is silent, so no eviction is fired; the cache is expected
to be cold then. Clear it once after the backfill finishes, before switching `backfill.silent` back
to `false`.

## Migration history

Decision D3 (a Flyway history per module) was superseded when the chat module was unified into the
notifications application (commit `aa3325d`). There is now **one** history, in
`notificaciones/src/main/resources/db/migration`, and the chat migrations were renumbered:

| Version | File | Story |
|---|---|---|
| `V20` | `create_chat_core_schema.sql` | HU3/11 |
| `V21` | `create_chat_message_appeals.sql` | HU 4/5 T01 |
| `V22` | `create_chat_moderation_incident.sql` | HU 4/5 T03 |
| `V23` | `create_moderation_dictionary.sql` | HU4 |
| `V24` | `qualify_parent_channel_guard.sql` | T10 |
| `V25` | `create_chat_moderation_expiry.sql` | T03 |
| **`V33`** | **`create_course_projections.sql`** | **HU3/12 T03** |

`chat/docs/migration-registry.md` carries the full unified numbering. Claim chat migration numbers in
the notifications history from now on.
