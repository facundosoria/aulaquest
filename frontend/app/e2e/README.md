# Running every browser suite

The suites need three different servers, so they run in three groups. Every spec
asserts the Spanish copy: `playwright.config.ts` sets the browser locale to
`es-AR`, because the app boots in the browser's language when it supports it.

That locale is global: a new spec that asserts English (or the fallback language)
runs in Spanish too unless it overrides it with `test.use({ locale: 'en-US' })`
at the top of its `describe`.

| Group                                   | Servers                                                                                            | Command                                                                    |
| --------------------------------------- | -------------------------------------------------------------------------------------------------- | -------------------------------------------------------------------------- |
| Most specs                              | `ng serve` (4200) and `npm run mock:auth` (8001); the runner starts both when they are not running | `npx playwright test --grep-invert "calibration\|grading-plan"`            |
| Grading plan (`grading-plan-*.spec.ts`) | `npm run dev:grading-plan` (4201, `gradingPlanEnabled: true`) and the auth mock                    | `E2E_BASE_URL=http://127.0.0.1:4201 npx playwright test e2e/grading-plan-` |
| Calibration (`calibration-*.spec.ts`)   | `npm run mock:calibration` and `npm run dev:calibration-mock` (4200), started by hand              | see «Calibration copilot browser check» below                              |

The grading plan specs fail on the default dev server: `environment.ts` keeps the
grading plan off, so the rubric tab never shows its summary panel.

# Dynamic parameter browser check

Run `npm run test:e2e:parameters` after `npm install`. The Playwright runner starts
the Angular development server and the repository's authentication mock when
they are not already running. It uses the bundled Chromium by default; set
`E2E_BROWSER_CHANNEL` (for example `msedge` or `chrome`) to use an installed browser,
and `E2E_BASE_URL` / `E2E_AUTH_MOCK_URL` to point at servers on other hosts or ports.

The test logs in as the mock ADMIN, opens `/admin/parameters`, confirms that
the Courses `develop` catalog is received but empty, then selects a Roadmap
capability and creates it with a changed initial value. Browser requests to
Backoffice are intercepted with contract fixtures derived from the `develop`
branches of `2026-P4-BE/tpi-course` and `2026-P4-BE/tpi-roadmap`; the test checks
the exact POST metadata and the refreshed catalog row.

This is an end-to-end **frontend browser flow with a simulated Backoffice
boundary**, not a Kafka/Backoffice/Courses integration test. To validate the
real integration, run current Backoffice and Roadmap services with Kafka,
enable Backoffice's catalog consumer, wait for a catalog snapshot, and repeat
the creation against those services. Courses cannot offer a catalog-backed
parameter until T02 declares and consumes one in production code.

# Teacher learning map and prerequisites browser checks

```bash
npx playwright test e2e/learning-map-editor.spec.ts e2e/learning-map-relate.spec.ts e2e/prerequisites-screen.spec.ts --reporter=line
```

Same runner as above: it reuses a dev server already listening on port 4200 (or
starts one) and starts the authentication mock (`npm run mock:auth`, port 8001)
when it is not running. The specs log in as the mock PROFESSOR
(`usuario3@example.com`, 2FA bypass `000000`).

| Spec                           | Screen and flows                                                                                                                                                                                                                                                         |
| ------------------------------ | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `learning-map-editor.spec.ts`  | `/roadmap/teacher/course/:id/map`: regions, cards and the saved arrow beside the course summary; a selected card's popover and read-only connections; «Regla de nodo» from the ⋮ menu (first requirement, «Cualquiera» with «+ XP mínimo», «Descartar», an emptied rule) |
| `learning-map-relate.spec.ts`  | A real mouse drag from the port of the selected card to another card, which saves «requiere» at once; drops refused on the card itself and on a cycle; an arrow's relation, «Editar regla» and removing the requirement there                                            |
| `prerequisites-screen.spec.ts` | `/roadmap/teacher/course/:id/requirements?owner=section…`: checking units, Todos / Cualquiera, «+ XP mínimo», «Guardar y volver», the chevron and «Combinar condiciones»                                                                                                 |
| `roadmap-teacher.fixtures.ts`  | Shared fixture: login, the stateful fake backend and map and prerequisites helpers (not a spec)                                                                                                                                                                          |

No backend is called. `roadmap-teacher.fixtures.ts` intercepts every `/api/**`
request except the auth mock's `/api/users/**` with `page.route`: the roadmap
(`/api/roadmap/**`, snake_case bodies as in `backend-roadmap.dto.ts`), the
Courses cohort reads and the app shell (system settings, notifications, chat).
The roadmap fake keeps state, so a rule `PATCH` changes the next read, and it
records every rule write with its exact wire body for the assertions. Any
request it does not know is answered 404 and fails the test, so a new backend
call shows up here first.

The node inspector is read-only: a node's rule is edited on the prerequisites
screen (`owner=node`), which «Regla de nodo» and a relation's «Editar regla» open.
The drag runs with real `page.mouse` events from the port only the selected card
draws, after the cards stop moving (`settledBox`), and reads the target box again
once the button is down. The
default viewport of these specs is 1600 × 1000, so no card sits in the 48 px
auto-pan band of the map edges.

# Calibration copilot browser check

`e2e/calibration-copilot.spec.ts` covers the teacher's calibration assistant on the demo course
`calibration-demo`: it opens `/courses/calibration-demo/ai-consumption/calibration/assistant`, sends a
message and sees the answer with its quick option, then sends `#fallar` and sees the provider failure
notice with «Reintentar». A second test seeds a session at the last task through the copilot API, checks
the notice of the rehearsals far from the target, approves the summary and follows the handoff to the
review by cards of the draft it made. Three more tests cover a challenge: it is handed over like a course (the summary says it rules from the next attempt), a frozen challenge (`reto-congelado` in the mock) warns that the new calibration does not replace the one that graded its students, and the scope task picks the rubric (inheriting is blocked in the course `curso-sin-calibracion`). `e2e/calibration-hub.spec.ts` checks the copilot card of the course
hub and its absence on the platform hub (same mocks), the "Desafíos del curso" section of the course hub (the five cases of the mock: inherits, own, frozen, course rubric newer, unnamed) and the way from a challenge to its own assistant session and back ("Continuar con el asistente"). The challenge names come from `GET /api/roadmap/courses/:id/challenges`, which `proxy.conf.calibration-mock.cjs` also sends to the mock. It fails on any uncaught page error or any console error that does not come from
an unrelated backend route. It logs in as the mock PROFESSOR (`usuario3@example.com`, 2FA bypass
`000000`) and deletes any open copilot session before and after the run, so it starts from nothing.

The copilot routes exist only in the calibration mock, so run both servers by hand first, in two terminals:

```bash
npm run mock:calibration
npm run dev:calibration-mock
```

Then run the spec against them, with Chromium from the repository:

```bash
E2E_BASE_URL=http://127.0.0.1:4200 npx playwright test e2e/calibration-copilot.spec.ts e2e/calibration-hub.spec.ts --reporter=line
```

Set `E2E_AUTH_MOCK_URL` if the calibration mock listens somewhere other than `http://127.0.0.1:8001`
(`MOCK_SERVER_PORT` changes the mock port). `dev:calibration-mock` always serves on port 4200, so
`E2E_BASE_URL` must point there unless you run `ng serve` yourself with the same `--proxy-config`.

The standard `playwright.config.ts` reuses servers that are already running (`reuseExistingServer`); the
auth-mock readiness check on `/api/users/me` accepts the mock's 401, so the calibration mock started by hand
is reused instead of starting `mock:auth`.
