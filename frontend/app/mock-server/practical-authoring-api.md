# Practical authoring mock (asynchronous repository provisioning)

Opt-in mock of the professor authoring API of `tpi-practical-challenge` with the instant-workspace
contract (C2): a challenge is created in `PROVISIONING` and the GitHub repository appears later.
For local development only. State is in memory.

## Run

Two terminals (pick free ports; the example uses 8301 and 4301):

```bash
# 1. mock server (login + authoring mock)
MOCK_AUTH_PORT=8301 PRACTICAL_AUTHORING_MOCK=1 node mock-server/server.mjs

# 2. front, with the dedicated proxy profile (every /api call goes to the mock)
MOCK_AUTH_PORT=8301 npx ng serve --port 4301 --proxy-config proxy.conf.practical-mock.cjs
```

Log in at `http://localhost:4301` as `usuario3@example.com` / `profesor123` (2FA code `000000`).

Organization login: open `http://localhost:4301/o/tup/login` with the same credentials. The mock
serves the organization `tup` (`db.json`, `organizations`): its public branding, a session that
names it on `/me` (`organization_id`, `organization_slug`), a capabilities snapshot with the
PROFESSOR codes at `/api/users/me/capabilities`, and a membership with write rights for any cohort
id (`/api/course/course-cohorts/:id/membership`, organization sessions only). A root session
(`/login`) keeps the legacy answers: no organization, and `/me/capabilities` answers 404.

## Scenarios

For inline authoring UX previews, open `/challenges/practical/setup/demo-bug-hunting` or
`/challenges/practical/setup/demo-code-completion`. Both demos are ready immediately, with a
Java source, statement and editable answer key. Template and statement saves stay in memory and
reset when the mock restarts. The authoring mock also serves empty chat, notifications and system
settings for the authenticated shell, plus a Java language catalog.

| Open                                                     | What you see                                                                                                                                                                                                                |
| -------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `/challenges/practical/setup/<any-id>?courseId=course-1` | `POST /challenges` (201, `PROVISIONING`), then the banner while the repository is created; no code editor opens until `READY` after ~4 s (`PRACTICAL_AUTHORING_MOCK_READY_MS`).                                             |
| `/challenges/practical/edit/demo-failed`                 | `PROVISIONING` for 2 s ("Cargando repositorio" in place of the editor), then `FAILED` (`GITHUB_RATE_LIMIT`). "Reintentar" goes back to `PROVISIONING` and then `READY` after 3 s, when Monaco and the explorer open.        |
| `/challenges/practical/edit/demo-mismatch`               | `PROVISIONING` for ~4 s, then `READY` with `baseline_matches=false`: the repository changed `Util.java`. The editor waits for it; a local draft saved before (`Main.java` edited) is re-based and both are kept.            |
| `/challenges/practical/edit/demo-conflict`               | Same, but the repository changed `Main.java`: a local draft that also changed `Main.java` is kept and the conflict notice lists it.                                                                                         |
| `/challenges/practical/edit/demo-ready`                  | Already `READY`, no banner.                                                                                                                                                                                                 |
| `/challenges/practical/edit/demo-validating`             | Already `READY`; the first `template/sync` answers `202` with `operation_id`/`validation_id`, and the resend with that `operation_id` commits.                                                                              |
| `/challenges/practical/edit/demo-pool`                   | Base `READY` with two variants in "Variantes": `demo-pool-variant-1` is `READY`, `demo-pool-variant-2` is `FAILED` (`GITHUB_RATE_LIMIT`, retryable). "Reintentar" on variant 2 goes `PROVISIONING`, then `READY` after 3 s. |
| `/challenges/practical/edit/demo-ready`                  | Already `READY`, with no variants: "Agregar variante" in "Variantes" answers `201` `PROVISIONING`, then `READY` after ~4 s. The variant copies the base statement and files.                                                |

The code editor only opens on the real repository content. While the repository is not `READY`
(or its content is still compared with the snapshot), the template editor (`/edit/...`) shows
"Cargando repositorio" in place of Monaco and hides the file explorer; the banner, the tabs and the
open files bar stay. A save refused with `409 challenge-provisioning` closes them the same way until
`READY`. On the setup page (`/setup/...`) such a refused save keeps the content on screen and only
replaces its code editors with the same notice.

Behaviours reproduced: `template/files` is a bare array with `X-Template-Source: SNAPSHOT` and
`X-Template-Snapshot-Id` while provisioning; `template/sync` requires a nonblank JSON
`commit_message` (a `?message=` query never substitutes it; missing or blank answers `400`
`VALIDATION_ERROR` with `errors[].field = commit_message`); `template/sync` answers
`409 challenge-provisioning` with `Retry-After: 2` until `READY`; the statement `PATCH` works in
every state and takes no commit message; an unknown id answers `404` on `GET /challenges/:id`
(demo ids are created on first touch). `GET .../variants` lists the base first, then its variants in
creation order; `POST .../variants` answers `201` with a `PROVISIONING` variant, and `422`
`PRACTICAL_CHALLENGE_VARIANT_NOT_ALLOWED` when the target is a variant or its base is not `READY`.

`GET /challenges?course_cohort_id=<id>` lists the base challenges of that cohort (variants hidden)
with `variant_count` counting every pool row, the base included: `demo-pool` answers 3, a challenge
without variants 1. The teacher catalog reads it for the "N variantes" badge. The demo ids of the
cohort `mock-course-cohort` are created when the list is first read. The mock does not serve the
teacher catalog itself (`/engine-challenge/challenges`), so the catalog page of the mock lists no
challenges; the badge only shows once the page has a cohort selected for tracking.

`MOCK_AUTH_PORT` also overrides the port of the mock login server (default 8001).

## Recalculate grades (teacher page)

`/challenges/practical/recalculation/<row id>` (also reached from the "Recalcular notas" button of a
READY row in "Variantes") serves the bulk grade recalculation of a row, from
`practical-grading-recalculation-api.mjs`. Both demo rows have an active plan version, seeded by the
grading plan mock (`practical-grading-plan-api.mjs`, `DEMO_ACTIVE_PLAN_VERSIONS`).

| Open                                                      | What you see                                                                                                                                                                                                  |
| --------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `/challenges/practical/recalculation/demo-pool-variant-1` | Preview of 5 affected attempts, compatible. Confirm with a reason: `201` with 1 updated (`attempt-001`), 1 unchanged, 1 skipped (`NO_ORIGINAL_RUN`) and 2 conflicts (`attempt-004`, `attempt-005`) to decide. |
| `/challenges/practical/recalculation/demo-pool`           | Preview of 2 attempts graded with a version that has a new item and a changed threshold: "No se puede recalcular", with each reason. The confirmation is off.                                                 |

Reason words on a demo row: a reason with `reject` answers `422` `PRACTICAL_GRADING_RECALCULATION_REJECTED`
with `params.problems` (the plan changed after the preview); a reason with `running` answers `201` with
status `RUNNING` and no outcomes, and the same recalculation reads `COMPLETED` after 3 s
(`PRACTICAL_RECALCULATION_MOCK_RUNNING_MS`). Deciding a conflict twice answers `409`
`PRACTICAL_GRADING_RECALCULATION_CONFLICT` (the "recalculate again" path). Taking the recalculated grade of `attempt-005` answers `409`
`PRACTICAL_GRADING_RECALCULATION_ITEM_STALE` (its grade changed after the recalculation: the same path, with
the code the backend uses; keeping the manual grade still works). An attempt that was never a
conflict answers the same `409`; an unknown attempt or recalculation answers `404`
`PRACTICAL_GRADING_RECALCULATION_NOT_FOUND`. Rows outside the demo pool answer `404`
`PRACTICAL_CHALLENGE_NOT_FOUND`. Decisions and recalculations are in memory and reset on restart.

## Fix the bug screenshot scenarios

Use the same authoring mock and proxy commands above, from the branch being reviewed. Leave
`PRACTICAL_LAUNCH_MOCK` unset: its generic challenge route would override authoring details.
Sign in as the professor, then open one of these editor routes:

| Route                                              | Preview and save behavior                                                                    |
| -------------------------------------------------- | -------------------------------------------------------------------------------------------- |
| `/challenges/practical/edit/demo-bugfix-valid`     | A private test detects the bug; the public test passes. Saving succeeds.                     |
| `/challenges/practical/edit/demo-bugfix-invalid`   | All private tests pass. Saving returns 409 `PRACTICAL_BUG_FIX_PREVIEW_INVALID`.              |
| `/challenges/practical/edit/demo-bugfix-failed`    | Compilation fails. Saving returns 409 `PRACTICAL_BUG_FIX_PREVIEW_COMPILATION_FAILED`.        |
| `/challenges/practical/edit/demo-bugfix-misplaced` | A test is in `wrong-folder/`. Preview and save return 400 `PRACTICAL_TEST_SOURCE_MISPLACED`. |

Edit a file (for example, add a comment to `Main.java`) to enable **Guardar cambios**.
Confirm the save prompt with a nonblank commit message. The mock requires `commit_message`
in the JSON body, including the continuation of a pending validation.
Every save starts a new validation, independently of **Probar el borrador**, and returns an
operation/validation pair. The frontend polls the validation and continues the save; rejected
drafts never replace the stored files. A successful save updates the saved baseline.

These are fixed response fixtures for screenshots, not a Java runner: editing the code does
not change the scenario's outcome. Pending validations last about 1.5 seconds by default
(`PRACTICAL_BUGFIX_MOCK_DELAY_MS`). State resets on mock restart. All routes run only when
`PRACTICAL_AUTHORING_MOCK=1`; the application and production bundles never import these fixtures.
