# Teacher submission tracking

Route: `/challenges/:challengeId/tracking?cohortId=<course-cohort UUID>`.
Both identifiers are required. Missing context shows an explicit message; there is
no default challenge, implicit cohort or global selection state.

## Data contracts

- Header (loaded once per context):
  - Motor: `GET /engine-challenge/challenges/{id}/summary`
  - Courses: `GET /course/course-cohorts/{cohortId}`
- Summary cards:
  - Motor: `GET /engine-challenge/courses/{cohortId}/challenges/{id}/attempts/summary`
    (`students_with_attempts`, `solving`, `pending`, `finished`)
  - Courses: `GET /course/course-cohorts/{cohortId}/participants?role=STUDENT&status=VALIDATED&page=0&size=1`
    (`totalElements` for `total` and `notStarted = max(0, enrolled - students_with_attempts)`)
- Table page (one row per student, server-paginated with standalone `generic-pagination`):
  - **Roster view** (default, sort by `name`, includes not started):
    `GET /course/course-cohorts/{cohortId}/participants?role=STUDENT&status=VALIDATED&sort=NAME&page&size[&search]`
    joined with
    `GET /engine-challenge/courses/{cohortId}/challenges/{id}/students/latest-attempts?student_ids=<page ids>&page=0&size=<count>`.
  - **Attempts view** (sort by `started_at_desc | status | score_desc | score_asc`, or `hideNotStarted` in theoretical tracking):
    `GET /engine-challenge/courses/{cohortId}/challenges/{id}/students/latest-attempts?sort&page&size[&status][&student_ids]`
    (`X-Total-Count` for total), naming students through `MiniProfileService.names(ids)` (or the participants lookup when searching; more than 100 matches asks the teacher to refine the search).
- Per-student attempt history (loaded lazily on row expand via `GenericTableRowDetail` and cached until the next invalidation or annulment):
  - Motor: `GET /engine-challenge/courses/{cohortId}/challenges/{id}/attempts?student_ids=<studentId>`.
- Live updates:
  - Subscribes to `ResourceInvalidationService.watch('course-attempts', { courseId, challengeId }, ...)`
    instead of polling; reloads the current page, summary, and any open row history in the background while preserving page, search, and sort.
- Mutations:
  - `POST /engine-challenge/challenges/{id}/intentos/{attemptId}/anulacion` with a non-blank `reason`.
    Row actions act on the student's latest attempt; older attempts can be annulled from the expanded row detail.
    An HTTP 409 preserves the reason and reports that the attempt cannot be annulled in its current state.

All requests use the application's HTTP client, interceptors and session. Switching context cancels pending requests.

## Summary & row semantics

- Each table row represents one student with their latest attempt and total attempt count.
- Summary counts unique students by their latest attempt (computed on the server by Motor) combined with validated cohort enrollments for **Not started**.
- **Finished** includes completed attempts and exceptional closures, as its card hint states. Pending correction has its own card; unknown states are counted separately in the explanatory text.
- Scores are displayed as returned, including zero; no `/100` scale is invented. `null` remains unavailable. Approval is taken from `verdict`.
- Closures without an academic result (annulled, expired, abandoned, closed without result) use an outlined badge, so an annulled attempt is not read as a failed grade.
- Annulment is `FAILED` with `closureReason: CANCELLED`. Only known open statuses show the action, labelled with the student's name (and attempt number in the history detail). The action column appears when the cohort role allows annulment (`PROFESSOR` or `GESTOR`) or when the viewer has the `viewAttemptEvidence` capability on a `PRACTICAL` challenge.

## Evidence hand-off

The per-row entry point is `EvidenceEntryLinkComponent`, imported directly from
`practical-challenges/evidence/ui/evidence-entry-link`. It navigates to
`/challenges/practical/attempts/:intentoId/review`; both the control and the
route guard require the `viewAttemptEvidence` capability.

## Verification

Run `npx ng test --no-watch --include=src/app/features/challenges/data-access --include=src/app/features/challenges/pages/submission-tracking-page`
and `npm run verify`.
