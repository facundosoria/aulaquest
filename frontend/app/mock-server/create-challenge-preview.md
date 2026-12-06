# Create challenge preview

Development-only, opt-in preview of the first challenge creation screen. No production source imports these fixtures. The existing dummy Users login issues an in-memory session for the seeded PROFESSOR; the proxy sends every `/api` request to this local mock server.

Run from this worktree with dependencies installed:

```powershell
node mock-server/run-create-challenge-preview.mjs
```

Open `http://127.0.0.1:4398/challenges/new?courseCohortId=11111111-1111-4111-8111-111111111111`. Sign in with the existing dummy professor account documented in `mock-server/server.mjs`; its 2FA bypass is `000000`. Stop both servers with Ctrl+C. A normal `npm start` does not enable this profile. The fixture flag is `CREATE_CHALLENGE_PREVIEW=1`; unset it to disable these routes. `PRACTICAL_AUTHORING_MOCK=1` supplies the existing shell stubs.

Mocked routes: `POST /api/users/public/platform/login`, `POST /api/users/public/platform/2fa/verify`, `POST /api/users/public/platform/refresh`, `GET /api/users/me/capabilities`, `GET /api/course/course-cohorts/me`, `GET /api/course/course-cohorts/:id`, `GET /api/engine-challenge/challenges/authoring-parameters`, `GET /api/practical-challenge/technology-catalog`, `POST /api/practical-challenge/technology-catalog/composition`, and `GET /api/practical-challenge/technology-catalog/composition-capabilities`. The existing dummy Users server handles organization login, 2FA, `/me`, refresh and logout. The catalog follows Practical's Swagger and `practical-technology-catalog.md`: every technology is available (Java, C#, SQL, JavaScript, TypeScript, Angular and H2). SQL publishes the SQL query and, as Practical does, the inline types (bug hunting and code completion), where SQL is the language of the one file the student reads (see `docs/inline-challenge-authoring.md`). The course is an active professor assignment in Programación IV; no real service or credential is involved.
