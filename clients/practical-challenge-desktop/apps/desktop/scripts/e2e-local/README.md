# Local E2E of the SQL screen (Desktop only)

Runs the path of the SQL exercise through the **same controller the IPC uses** (`createSqlExerciseController`), with real
Docker and real Git, and a **labelled mock of Practical**. It does not start Practical, Sandbox, Gateway or Users (the
back cannot be integrated today because of the migrations block): everything that depends on them is reported
`NO PROBADO`.

```powershell
# from the repository root; needs Docker, the IDE image tpi-ide:dev and the SQL image sandbox-sql-h2:local
node apps/desktop/scripts/e2e-local/run.mjs
```

The report is printed and written to `.screenshots/e2e/report.md`. The exit code is 1 if a step fails.

## What each part is

| Part | Label | Notes |
| ---- | ----- | ----- |
| Local trial | REAL | The SQL runner image of Sandbox (`sandbox-sql-h2:local`), isolated, through `createSqlLocalRunner`. |
| Workspace | REAL | A container of `tpi-ide:dev`, a Docker volume on `/workspace`, `docker exec` as uid 1000, the real `commitWorkingTree`. |
| Git remote and push | REAL | A bare repository in a second volume, by file path; the push is a plain `git push` without `--force`. |
| Practical routes | MOCK | `mock-practical.ts`: `GET /sql`, `POST /sql/run`, `POST /sql/cancel`, `POST /submit`. Answers go through the same zod schemas as the real client (`sqlGitAttemptViewSchema`, `sqlRunSchema`). |
| Docker down | MOCK | Simulated: the Docker of the machine is not stopped. |

Not exercised: the telemetry agent push (`push-attempt`), the `tpi-git-relay` container, the Electron window with a paired
session, Sandbox grading, regrade and the worker.

## Steps

1 open (view: MOCK; answer file: REAL) · 2 edit · 3 local trial · 4 server verification (MOCK) · 5 save (commit and push) ·
6 deliver (MOCK freeze of the saved commit) · N3 Practical without Sandbox at delivery (503, work kept) · 7 push another
commit after delivering (what was delivered does not change, the session no longer saves) · N1 image missing · N2 Docker
down · N4 expired token (401) · N5 closed attempt (409).

## Running against the real back later

The mock keeps the contract of `docs/app_doc/sql-git-contract.md`. When Practical can be integrated, replace the mock by the
real base URL and a real attempt token in `run.ts` (`startMockPractical` and `MOCK_TOKEN`); the steps stay the same.
