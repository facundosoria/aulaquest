# TPI — Practical Challenge Desktop

Este proyecto es parte del Trabajo Práctico Integrador (TPI) realizado durante el año 2026,
de la asignatura Programación IV y Metodología de Sistemas II de la carrera
"Tecnicatura Universitaria en Programación" de la
"Universidad Tecnológica Nacional - Facultad Regional Córdoba".

Cliente de **escritorio** del desafío práctico, construido con Electron. No expone
puerto ni base de datos propia: consume la plataforma a través del API Gateway.

## Estado

Proyecto Electron inicializado como monorepo de workspaces npm: `apps/desktop`
(procesos main y preload, renderer) y los paquetes `packages/contracts` y
`packages/core`. La quality gate del repositorio es `npm run verify` (lint, typecheck,
tests con cobertura y build).

## Variables de entorno

Crear un archivo `.env` en la raíz con estas variables (`.env.example` tiene la lista completa,
con las opcionales). El `.env` está ignorado por git y no se commitea nunca.

La app **no usa un token de servicio**: se autentica solo con el token de sesión opaco que obtiene
al vincularse con un intento (pairing). Un token o secreto de servicio es una credencial de
microservicio y nunca debe viajar en una app que se instala en la computadora del alumno.

```
# URL base del API Gateway, sin barra final. Debe ser https en producción y en
# la app empaquetada; http solo se acepta hacia localhost/127.0.0.1/::1 con NODE_ENV=development
API_GATEWAY_URL=http://localhost:8080

# URL base de la web, sin barra final (botón "Open in web" cuando se pierde la sesión)
WEB_APP_URL=http://localhost:4200

# development | production
NODE_ENV=development
```

## Integración con la plataforma

Los contratos que este cliente debe respetar están en [`.skill-hub/`](.skill-hub/):

| Documento | Para qué sirve |
|---|---|
| `api-gateway-contract-for-services-behind-it.md` | Cómo hablar con el gateway |
| `micro-to-micro-calls-with-a-service-token.md` | Autenticación entre servicios backend. **No aplica a esta app**, que nunca tiene un token de servicio |
| `backend-service-integration.md` | Reglas generales de integración |
| `contratos-kafka.md` | Eventos de la plataforma |
| `llm-service-http-contract.md` | Contrato HTTP del servicio de LLM |

Lo que este cliente consume está declarado en [`tpi-integration.yml`](tpi-integration.yml).

## Flujo de ramas

| Desde | Hacia |
|---|---|
| `feature/*` · `fix/*` | `develop` |
| `main` | `develop` |
| `release/*` · `hotfix/*` | `main` |

A `develop` y a `main` no se pushea directo: siempre por Pull Request. El workflow
`Check Pull Request` valida el nombre de la rama al abrirlo, y los rulesets del
repositorio bloquean el force-push y el borrado de ambas ramas.

## Development

The repository is an npm workspaces monorepo (Node >= 24, npm >= 11):

| Path | Purpose |
|---|---|
| `apps/desktop` | Electron app (main, preload, renderer: requirement checks and IDE screens), built with electron-vite |
| `packages/contracts` | Pure TypeScript wire contracts (CON-400 `stack`, CON-600 problem details) |
| `packages/core` | Ports (interfaces) and domain skeleton, no I/O |
| `images/ide` | Hardened code-server image and its dev tools (`run-ide.mjs`, `verify-ide.mjs`) |
| `mock-server` | Mock of the Session API (pairing, consent, token renewal) with shared JSON fixtures: [`mock-server/README.md`](mock-server/README.md) |
| `agent` | Placeholder for a later item |

```bash
npm install        # install all workspaces
npm run verify     # the quality gate
```

`npm run verify` is the gate to pass before a push or a PR. It runs, in order:

1. `npm run lint`: ESLint (typescript-eslint strict) and Prettier check.
2. `npm run typecheck`: `tsc --noEmit` in every workspace.
3. `npm test`: Vitest with V8 coverage; the run fails below 80% lines (statements, functions
   and 70% branches are also enforced).
4. `npm run build`: builds every workspace.

Use `npm run format` to fix formatting.

### Docker integration tests and cleanup demo

`npm run verify` runs unit tests only, so it passes on machines and CI runners without Docker.
The adapter and the session cleanup are also proven against a **real Docker daemon**:

```bash
npm run test:integration   # vitest, *.integration.test.ts; skips cleanly when no daemon answers
npm run demo:cleanup       # creates a fake session + an unrelated container, cleans, prints both
```

The integration tests pull `alpine` pinned by digest, create labelled containers, an internal
network and volumes, assert the hardening on `docker inspect`, and check that cleanup removes only
`tpi.session=<id>` resources (the workspace volume, other sessions and unlabelled containers
survive). Every resource is named with a per-run id and torn down by name; nothing else on the
daemon is touched. CI has no Docker daemon, so this suite is not part of `npm run verify` or of the
GitHub workflows: run it locally before changing `docker-engine.ts` or the cleanup use case.

### Run the app (`npm run dev`)

```bash
cp .env.example .env   # git-ignored; the app fails fast if API_GATEWAY_URL or WEB_APP_URL is missing or invalid
npm run dev            # same as: npm run dev -w @tpi/desktop
```

This opens the Electron window with hot reload. The first screen runs the requirement checks
(DSK-002) on your machine: Docker running and version (>= 24), the container engine (Linux
containers, engine memory (fails below 2 GB, warns below 4 GB), supported flavour: see "Container engine compatibility"),
WSL2 on Windows, RAM (>= 8 GB),
free disk (>= 15 GB, Docker data root included when the host can see it) and a ping to
`${API_GATEWAY_URL}/api/practical-challenge/public/ping`. Each failed check shows what to do;
"Run again" re-runs them and "Continue" stays disabled until all pass. If the Electron binary is
missing (interrupted download), run `node node_modules/electron/install.js` once.

Development paths (the local `docker build` image source, plain http to a loopback backend, the
`TPI_DEV_*` variables, the fixture repository provisioner, the egress exception) are locked twice:
the runtime `app.isPackaged` AND the build-time constant `__TPI_DEV_BUILD__`, which is `true` only
for `npm run dev` or a build made with `TPI_DEV_BUILD=1`. A plain `npm run build` produces a bundle
with the production rules even when launched from an unpackaged Electron.

### Pairing, consent and token renewal (F1: DSK-001, DSK-003, DSK-004, DSK-006, DSK-009)

The app pairs with an attempt through a one-time code. **Students run the app as a Docker image
(container mode, `docs/container-mode.md`):** the web page shows the `docker run` with the code in
`TPI_PAIRING_CODE` and the image from the `desktop_image_ref` of the backend's answer
(`docs/run-command-contract.md`). While no session is active the app also offers a field to type a
code, so a code that expired before the app started (first download of the image) is replaced
without restarting the container. Outside a container the backend's ready `launch_uri`
(`tpi-assessment://pair?code=XXXX-XXXX`, CON-205) still opens the app. To see it work without the backend:

```bash
npm run mock:server      # terminal 1: prints a base URL and a pairing link
# .env: API_GATEWAY_URL=<the printed base URL>   WEB_APP_URL=http://localhost:4200
npm run dev              # terminal 2 (from apps/desktop: npx electron-vite dev)
start "" "tpi-assessment://pair?code=<code>"   # open the printed link (macOS: open, Linux: xdg-open)
npm run demo:pairing     # headless: the real client logic against the mock, no Electron
npm run demo:submit      # headless: pair, then Submit (CON-208) against the mock, no Electron
```

Flow: requirement checks -> **consent** (the current versioned text is fetched from the backend and
verified against its SHA-256; a bundled copy of the backend's version `2` text in `apps/desktop/src/main/consent/` is a
development-only fallback that mirrors it; *Decline* ends the flow and sends nothing)
-> exchange (new Ed25519 key per pairing, only the raw public key leaves the
machine; the `installId` is generated once and survives logout) -> **active session** (the card says
"Activa", or "Activa, reconectando" while a renewal is retrying; there is no live expiry countdown on
screen), kept renewed (a signed renewal at 75% of the token lifetime or 5 minutes before expiry,
whichever is earlier; exponential backoff with full jitter honoring `Retry-After`; an
`assessment-disabled` never wipes the token). When the backend ends the session
(`session-revoked`, `session-expired`, `session-token-invalid`) the app shows why and an "Abrir la página del desafío"
button; it never reconnects by itself. **Log out** wipes the token and the device key (not the
`installId`) and works offline.

- **Secrets.** The device key, the token and the session record are encrypted with Electron
  `safeStorage` into `<userData>`; with no OS encryption available the app refuses to pair (no
  plaintext fallback). The renderer only sees the session state, id and expiry: never a token, key,
  code or the consent payload. Nothing logs them.
- **Protocol handler.** The app registers `tpi-assessment://` (`setAsDefaultProtocolClient`; in
  development the registered command is `electron <apps/desktop>`, so the build in `out/` must exist
  when the OS has to start the app for a link, and the entry lands in `HKCU\Software\Classes\tpi-assessment`
  on Windows). Links arrive through `second-instance` (Windows/Linux) or `open-url` (macOS); only a
  strictly valid `pair` link has any effect, nothing in a link is opened or executed.
- **Server clock (interim).** Renewals and the consent time are stamped with an estimate of the
  server clock taken from the HTTP `Date` header of the answers, anchored to the monotonic clock, until
  batch receipts carry `skewMs` (CON-203, DSK-006).
- **Not wired yet.** Submit and the real Git proxy come with later units (batches and heartbeats are
  sent by the telemetry agent, the AI goes through the tutor preview, and the repository is still the
  fixture provisioner in development). The `stack` of the exchange is used: see "Environment setup
  after pairing".
- **Lost session texts (decision E).** A `session-revoked` answer with `revocation_reason`
  `SUPERSEDED` shows "This session was replaced" with what to do if the student did not pair again,
  and `ADMIN` names the administrator; without the member it stays the generic revocation. **Open in
  web** opens the page of the paired attempt (`/challenges/practical/attempts/{attemptId}`) when the
  exchange told it, else the root of the web. A logout that could not reach the server says that the
  session stays open there until it expires or the attempt is paired again (SES-010).
  `logout` exists on the backend (204) and in the mock; `app-version-unsupported` and
  `assessment-disabled` exist only in the contract (the mock implements them) and
  `mock-server/README.md` lists the divergences found between `shared-contracts` and the backend.
- **Wire casing.** Platform HTTP bodies travel **snake_case** (org convention:
  `snake-case-wire-java` / `snake-case-wire-angular`); the app keeps camelCase and
  `packages/contracts/src/wire.ts` is the only mapping layer, with `wire.test.ts` pinning every wire
  name. Data keys are never converted: a service's `env` keys survive verbatim. Non-HTTP contracts
  (IPC, the Runner bridge protocol, the egress policy file) stay camelCase.
- **Gateway errors.** The API gateway answers some failures itself, before the backend, with its own
  problem types (`too-many-attempts`, `service-unavailable`, `route-not-found`, `not-authenticated`).
  The client decides by HTTP status, `type` and `Retry-After` (seconds or HTTP date): any `429`/`503`
  and `502`/`504` are retried with exponential backoff, full jitter, the `Retry-After` honored and a
  cap; renewals keep the token through all of them. A `route-not-found` during a session means the
  route is not deployed: the app reports "service not available", keeps the token and probes slowly. A
  `not-authenticated` or `access-denied` from the gateway on these anonymous routes is an infrastructure
  error, never a lost session. nginx's `413` and HTML or empty bodies are handled by status. During
  pairing the one-time code is never retried behind the student's back: the student retries. The mock
  reproduces all of this with `gateway-*` modes (`mock-server/README.md`), shown by `npm run demo:pairing`.

### Environment setup after pairing (environment-setup W8-b: DSK-005, DSK-006, DSK-012, DSK-016, DSK-017, DSK-020)

Once the session is `active` **and** the requirement checks passed (the main process re-checks both,
never the renderer), the app prepares the environment by itself. There is no Start button before it is
ready; Retry and Cancel are the only controls. The design is
`openspec/changes/environment-setup/design.md` (sections 2, 3, 4, 9).

```bash
npm run mock:server      # then pair as in the previous section, or, headless:
npm run demo:setup       # pairing -> setup -> READY, then invalid stack, cancel, session lost, ...
```

Steps (the screen lists them with a status): *Checking the challenge* -> *Downloading the
environment* -> *Preparing your workspace* -> *Preparing the repository* -> *Starting the editor* ->
*Reporting the environment*. Every step does real work: the challenge check, the image pulls and the
report (see "Images by digest and the environment report" below), the attempt workspace and the
repository (see "The workspace of the attempt and the repository" below) and the editor. A development
build says on screen that the repository is a local fixture.

- **State machine** (`packages/core/src/setup/orchestrator.ts`): `IDLE`, the six running states,
  `READY`, `FAILED(step, reason, class)`, `CANCELLED(user | session-ended | app-quit)`. A second
  trigger while a run is in progress returns the current state. A retryable failure is retried inside
  the step with the IDE-019 backoff (full jitter, `Retry-After`, cap 60 s, 3 attempts) before the
  student sees it. Cancel aborts the step, waits up to 10 s, then removes the session's containers and
  networks; volumes are never touched. A session that ends (logout, lost, blocked) cancels the setup;
  after `READY` it removes the containers and goes back to idle.
- **Validation.** The delivered `stack` is validated here (`parseStack`), not at pairing: an invalid
  stack is `FAILED(validate)` with the "contact your teacher" class and nothing is created. The stack
  then reaches the Runner and the toolchain egress policy **per session** (`IdeStartRequest.stack`);
  the built-in example stack is no longer the app's source.
- **`stackHash`** is the lowercase hex SHA-256 of the RFC 8785 canonical JSON
  (`packages/contracts/src/jcs.ts`) of the stack **as delivered** (`stackWire`, snake_case, unknown keys
  kept; a session stored by an earlier build has none and must pair again).
- **Session and attempt binding.** Containers and networks are labelled with the paired `sessionId`
  and the attempt. The workspace identity is `a-<attemptId>` when the exchange carries `attempt_id`
  (the mock does with `MOCK_ATTEMPT_ID=1`; the backend may not have deployed it yet, design request
  D8) and `s-<sessionId>` otherwise. The exchange may also carry `attempt_deadline` (the attempt's
  deadline, distinct from the token's `expires_at`); the app keeps it with the stored session. The editor
  window counts it down at the right edge of its bar (DSK-006), measured against the server clock; the
  activation's deadline wins over it when the attempt uses activation. See
  `apps/desktop/.impeccable/surfaces/editor-shell.md`. The setup
  shows the setup shows a notice when a new session opened a new workspace
  and kept the old one.
- **Startup ordering.** The crash-recovery scan (DSK-012) starts before the stored session is restored
  and the setup waits for it; a scan that fails is logged and does not block setup.
- **A submitted session is not resumed.** After a submit that closed the attempt (`mode: MANUAL` or
  `alreadyFrozen`) the session id is kept in `<userData>/submitted-sessions.json` (last 20). At launch the
  session controller reads the stored session and, if its id is in that file, unlinks it locally
  (`logout`) BEFORE `restore()` and before any renewal: the state never becomes `active` (so the setup
  does not start) and no token is rotated. The student sees a notice and pairs with a new code. The mark
  is written only after the server answered the submit (never before), so a crash in that window leaves
  the session unmarked until the next submit (idempotent) marks it.
- **Record.** `<userData>/setup-state.json` (atomic write, no secrets, no URL, no stack): session id,
  attempt key, volume name, `stackHash`, last step, failure or cancel cause, milestones. Docker is the
  source of truth; the file is an index and a damaged one is just "no record".
- **IPC.** `setup:state`, `setup:state-changed` (a `SetupView`: states, step statuses, progress, a
  failure sentence written per class, notices), `setup:retry`, `setup:cancel`. The renderer never gets a
  token, the editor secret, the repository URL, the stack or raw engine output.
- **Development flag.** `TPI_DEV_STACK_SUBSTITUTE=example` (Maven; `example-node` is the Node stack) makes the example stack run instead of the
  delivered one **only when an image of the delivered stack does not exist** (a backend that hands out
  placeholder digests such as `maven@sha256:0123...`); a digest mismatch, an unreachable registry or a
  full disk are never substituted. The screen says so and `stackHash` still covers what was delivered;
  the report names the digests of what actually ran. `loadConfig` refuses it in a packaged build and
  the setup assembly ignores it there as a second lock. With the mock:
  `MOCK_STACK=placeholder npm run mock:server`.

### The workspace of the attempt and the repository (environment-setup W8-d: DSK-005, DSK-012, DSK-017, DSK-018, IDE-018)

The workspace belongs to the **attempt**, not to the session. Pairing again for the same attempt gives
back the same volume and the student's work.

- **Volume identity.** `tpi-ws-<attemptKey>` (overlay) over `tpi-ws-<attemptKey>-data`, labels
  `tpi.role=workspace`, `tpi.attempt=<attemptKey>` and `tpi.session=<session that created it>`. The key
  is `a-<attemptId>` when the exchange carries it and `s-<sessionId>` while it does not (the fallback:
  a new session then gets a new volume, the old one is kept and the setup says so). Volumes of earlier
  builds (`tpi-ws-<8 hex>`) are never migrated or touched.
- **Mount rule.** The engine guard lets a container mount a volume of its own session or a
  workspace-role volume whose `tpi.attempt` equals the container's `tpi.attempt`. Nothing else.
  Cleanup stays session-scoped and never removes a workspace volume; the startup scan keeps a session
  that only holds workspace volumes and names the attempt in the log. Before it mounts, the setup
  removes containers of any other app session on the same attempt (one mount at a time).
- **Steps.** *Preparing your workspace* (`PREPARING_WORKSPACE`) makes the volumes, the networks and
  the IDE proxy ready with nothing mounting the volume (`IdeController.prepare`). *Preparing the
  repository* (`PROVISIONING_REPOSITORY`) asks for a token valid for 10 minutes, then calls
  `RepositoryProvisioner.provision` with `repo.url` and `repo.branch` from the exchange, the cancel
  handle and a 15 minute bound. *Starting the editor* only starts the IDE container over that volume
  (`IdeController.launch`).
- **Attempt identity compatibility.** Short valid IDs retain `a-<id>` and existing workspace names.
  Longer IDs use `a-h-<160 bits of SHA-256(id)>`, stable across paired sessions. New backing volumes
  use `.data`, a separator excluded from attempt keys. Matching labelled legacy `-data` backings
  are reused only after ownership, driver and overlay validation; missing/unowned backings fail
  without deleting the workspace. Old session-fallback volumes are kept, without automatic migration.
- **Repository and token boundaries.** Branches use only `[A-Za-z0-9._/-]` plus Git ref rules;
  URLs reject raw/encoded traversal, encoded separators and nested encodings. The Git adapter must
  restrict endpoint paths and disable redirects (`http.followRedirects=false`). Generic `secretEnv`
  is accepted only for provisioner-role containers. IDE authentication uses the separate `ideSecret`
  channel, constrained to role `ide` and the fixed `TPI_IDE_SECRET` key; values stay out of argv.
  Renderer failures use sanitized summaries. Raw adapter diagnostics do not yet guarantee secret
  redaction; scrubbing secret values from Docker stderr/error causes remains a follow-up.
- **Preconditions (P1-P8).** The step checks P2 again before it calls (the address must be on the
  backend, no userinfo, query or fragment, a valid branch; the orchestrator already refused it in
  `VALIDATING`), takes P3-P5 from the workspace step, P6 from the token keeper, P7 from the
  orchestrator's single flight and P8 from the call bound. Tests: `repository-step.test.ts`,
  `app-setup.test.ts`.
- **Failures** map one to one to the failure matrix (design section 8): `network` is
  *check your connection*; `unavailable`, `timeout`, `repo-not-ready` are retried inside the step
  (three attempts, `Retry-After` honoured) and then *try again later*; `auth-rejected` verifies the
  session and retries once; `session-ended` ends the setup as *session ended*; `attempt-not-active`
  is *attempt closed*; `access-denied`, `egress-blocked`, `internal` are *environment broken*;
  `workspace-conflict` is *contact support, nothing was deleted*; `disk-full` is *free disk space*;
  `daemon-unavailable` is *start Docker* and `ENV_DEGRADED{DOCKER}`. The student reads a sentence per
  class, never the reason or the engine's text.
  Two reasons come from the backend Git proxy, read by the host relay before git sees them: `workspace-provisioning`
  (503 while the repository is being created) is retried on its own 90 s budget honouring `Retry-After`
  (see `docs/container-mode.md`), and `workspace-failed` (409) is final and sends the student back to the web.
- **Resume rules.** The orchestrator's rules are volume-level: an empty workspace is provisioned;
  work that is there is never provisioned over (the provisioner answers `already-present` and leaves
  every file alone); a repository of another branch or attempt, or unknown content, is refused with
  `workspace-conflict` and nothing is deleted; a provisioning cut in the middle converges on the next
  run; the IDE is always a fresh container over the same volume and `IDE_RESTARTED` is reported when
  it had started before. A volume the student deleted behind the app is created empty and provisioned
  again, and the setup says the work that was not pushed is gone.
- **Which provisioner.** `selectRepositoryProvisioner` (`repository-provider.ts`): development builds use
  the fixture mock and the setup notice says so; a packaged build has **none** until the Git owner's
  adapter exists, so the repository step fails with the typed `repository-provider-missing`
  (*environment broken*), never a silent skip and never a fixture in a student's workspace. A demo
  build (`demoBuild`) is a build-time decision, not an environment variable.
- **`TPI_DEV_PROVISIONER_SCRIPT`** (development only): the failures the fixture provisioner answers on
  its next calls, one per call, before it works, e.g. `network,unavailable:30,repo-not-ready*2`. It is
  read in the main process through `loadConfig`, which refuses it in a packaged build, and a script it
  does not understand is reported, not ignored.

```bash
npm run demo:setup     # scenarios 16-22: first setup, restart, other branch refused, forced failures, cancel, session lost, no provider
TPI_SKIP_IMAGE_BUILD=1 npx vitest run --config vitest.integration.config.ts apps/desktop/src/main/adapters/attempt-workspace.integration.test.ts
```

### Images by digest and the environment report (environment-setup W8-c: DSK-005, DSK-015, DSK-016, DSK-019, IDE-001)

`PULLING_IMAGES` makes every image of the environment present and verified by digest before anything
starts: the **platform images** (IDE, editor gateway, egress proxy) and **every image of the delivered
stack** (toolchains and services). The Runner's lazy pull stays as a backup for an image removed
mid-session.

- **Pull policy** (`packages/core/src/setup/image-provisioner.ts`). An image already present with the
  expected digest (`hasImage` checks the RepoDigests) is skipped, so a repeated run downloads nothing
  and an interrupted pull continues from the layers Docker kept. Pulls are one by one, with progress
  `image n of m` and cancel (the `docker pull` process is killed). A failed pull never removes what was
  already pulled. Before the first download the disk is checked (the scarcest of the workspace disk and
  the Docker data root): the measured engine size or positive lockfile size of each missing image plus 2 GiB of headroom.
  If any size is unknown (including a zero in the stub lock), setup logs a warning and lets the pull
  report actual disk exhaustion instead of blocking on an invented estimate.
- **One failure class per case** (design section 8, rows "images"). Unreachable registry or network:
  `CHECK_CONNECTION`, retried inside the step (IDE-019: full jitter, cap 60 s, 3 attempts, `Retry-After`
  honoured when the engine reports one). A pull deadline is `pull-timeout` / `RETRY_LATER`: the
  screen says the download is taking too long and offers Retry without blaming the connection.
  Registry 429 or 5xx: `RETRY_LATER`, same retries. A digest that
  does not match: `CHALLENGE_CONFIG`, **never retried**. A manifest that does not exist: `CHALLENGE_CONFIG`
  for a stack image (the development substitution above is the only exception), `ENVIRONMENT_BROKEN` for
  a platform image. Disk full: `FREE_DISK`. The daemon stops: `START_DOCKER` and `ENV_DEGRADED`. The
  Docker adapter derives `network`, `rate-limited` and `disk-full` from the CLI output (a pull is the one
  call whose failure the student can fix or wait out). The Docker CLI hides HTTP `Retry-After`, so
  this adapter cannot supply it; the port preserves it when a future adapter can. Quiet pulls expose
  no byte progress, so their existing overall deadline does not distinguish slow progress from a stall.
- **Startup health failures.** A Runner bridge that exits or misses its readiness deadline is
  `runner-bridge` / `RETRY_LATER` with manual Retry. An IDE or editor gateway that exits while
  starting is `ide-exited` / `ENVIRONMENT_BROKEN` and emits `ENV_DEGRADED` for `IDE`.
  Docker command deadlines are retry guidance, not evidence that the daemon stopped, and do not
  emit a Docker degradation. Ongoing IDE exit telemetry after READY remains deferred to W13-a.
- **Where the platform images come from** (`ImageSourcePort`, `adapters/image-sources.ts`). An
  **unpackaged** build builds them from `images/` when missing, as before, and flags them `local-build`;
  a **packaged** build pulls them from the registry by the digests of `apps/desktop/packaging/images.lock.json`
  (compiled into the main bundle, so asar integrity covers it) and **never builds** on the student's
  machine: the local build source is not even created. A source only resolves a pinned reference; the
  provisioner pulls it, so every download has progress, cancel and the same failure classes.
- **`images.lock.json`** is generated by the image publishing workflow (not created yet: see
  `openspec/changes/app-installer-stability`) and never edited by hand. Format, validated by
  `parseImageLock` (`src/main/image-lock.ts`; unknown keys are an error, so a typo is not silently
  ignored):

  ```json
  {
    "schema": 1,
    "lockId": "2026-11-02.1",
    "source": { "commit": "<sha>", "run": "<workflow run URL>" },
    "images": {
      "ide":           { "repository": "ghcr.io/<org>/tpi-ide", "digest": "sha256:<64 hex>",
                         "platforms": ["linux/amd64", "linux/arm64"], "sizeBytes": 1190000000 },
      "editorGateway": { "repository": "ghcr.io/<org>/tpi-editor-gateway", "digest": "sha256:<64 hex>",
                         "platforms": ["linux/amd64"], "sizeBytes": 0 },
      "egressProxy":   { "repository": "ghcr.io/<org>/tpi-egress-proxy", "digest": "sha256:<64 hex>",
                         "platforms": ["linux/amd64"], "sizeBytes": 0 }
    },
    "mirrors": [],
    "prefetch": [ { "repository": "maven", "digest": "sha256:<64 hex>", "reason": "baseline toolchain" } ]
  }
  ```

  `digest` is the manifest digest the registry serves (the index digest of a multi-arch image); the
  engine verifies it after the pull. `sizeBytes` is the uncompressed size, `0` when not measured.
  `mirrors` and `prefetch` are parsed and not used yet. The committed file is a **stub** (`lockId`
  starts with `stub`, zero digests): it is valid, and a packaged build with a stub (or an invalid)
  lockfile has no platform images and says so instead of pulling a placeholder. No registry, workflow or
  publication exists in this repository yet; only this code path, its tests and the format.
- **What `ideImageDigest` means.** In a packaged build it is the manifest digest of the registry image
  (verified in the RepoDigests after the pull). In a development build it is the **id of the locally
  built image** (the true content address of what ran, but not resolvable in a registry); the
  development build says so on screen. Both match `sha256:<64 hex>`. The contract (CON-101) has no
  field for the origin, so the app does **not** send one: `ideImageOrigin` (`registry` or `local-build`)
  rides in `annotations` of the app's own event, next to the payload and never inside it, until the
  contract accepts the proposed field (design section 5, finding 10).
- **`ENV_REPORTED`** (`REPORTING`, `packages/core/src/setup/report-step.ts`, `environment-events.ts`):
  `{ appVersion, os, dockerVersion, ideImageDigest, toolchainImageDigests[], stackHash }`. The digests are
  the ones the engine confirmed (read back with `ContainerEnginePort.inspectImage`, not what was asked
  for); `toolchainImageDigests` are the toolchains that actually run, sorted and unique (a substituted
  stack reports the example toolchain); `stackHash` is the SHA-256 of the JCS of the stack as delivered.
  `REPORTING` never blocks readiness: a report that cannot be handed is kept (queue) or skipped and
  logged. Within one app process the same report is not handed twice per session (keyed by session
  and the SHA-256 of the JCS payload). A saved `reportedHash` is diagnostic only: it is stripped on
  load and never suppresses delivery. A fresh process reports again because student-editable disk
  state cannot prove delivery. Setup timestamps must match canonical UTC ISO format with milliseconds. `IDE_RESTARTED` is handed first when the IDE
  of this attempt started in an earlier run (`APP_RESTART`, or `USER_RESTART` when the student prepared
  again), and `ENV_DEGRADED` with `component: DOCKER` when the daemon stops during the setup; network,
  configuration and authentication failures are not degradations.
- **Event sink** (`AppEventSink`, `app-event-sinks.ts`). Telemetry's transport is another owner's
  (desktop PR #9): the app hands its events to a port. `createQueuedAppEventSink` queues in memory
  (bounded, order kept, never twice) while no transport is attached and hands the queue over when
  `attach(transport)` is called; `withAppEventLogging` logs one line per event from an allow-list of
  fields (a secret that slipped into a payload never reaches the log). The app uses both and attaches
  nothing yet, so today events are logged and queued. The recording sink for tests is
  `packages/core/src/testing/app-event-fakes.ts`.

```bash
npm run demo:setup       # scenarios 8 to 15: substitution, pull progress, forced digest mismatch,
                         # recovered network failure, disk, Docker stop, packaged vs unpackaged sources
```

The integration test `image-provisioning.integration.test.ts` (`npm run test:integration`, skipped
without a daemon) pulls a few-KB image by digest for real, reads its digest back from the engine,
classifies a manifest that does not exist and builds an `ENV_REPORTED` from the real digests. It
removes only the image it pulled.

### Start the IDE from the app (W4)

After the checks pass, "Continue" opens the pairing screen; once the session is active, "Continue to
the IDE" opens the IDE screen, where the environment setup is already running (there is no Start
button: see "Environment setup after pairing").

```bash
npm run ide:build      # builds tpi-ide:dev from images/ide (needs internet; run it once)
npm run dev            # pair: the setup starts the IDE by itself
```

The setup's editor step goes through the Docker adapter (not through `images/ide/scripts/run-ide.mjs`, which
stays as the standalone dev tool): it resolves the image as `tpi-ide@sha256:<image id>`, prepares
the workspace, creates the session networks and the egress proxy, starts the hardened container on the
internal network, publishes it through the editor gateway on a free loopback port (8443 is preferred,
another port is used when it is taken) and waits until the editor answers. The
editor opens in its own Electron window: the main process performs the code-server login and plants
the session cookie in a private in-memory session, so the per-session secret is never typed, shown
or sent to the renderer. That window has no preload and no Node access, can only load the editor's
loopback origin and only gets clipboard permissions.

Controls: **Stop** halts the container (workspace kept), **Resume** starts a fresh container over
the same workspace (the port may change), **Close session** removes the session containers and
network (workspace kept), **Open editor** reopens the window. Quitting the app also removes the
session containers and network and keeps the workspace volume (running in the tray is a later
unit). In development the app (re)builds the three dev images (`tpi-ide:dev`, the egress proxy and
the editor gateway) itself on the first start of a run, which is cheap when the layers are cached, so
a changed Dockerfile or script is never run from a stale image; a packaged app never builds. The image reference needs the containerd image store (Docker Desktop's default): with the
classic store a locally built image has no digest to pin.

Workspace: `tpi-ws-<attemptKey>` is an overlayfs volume mounted `nosuid,nodev` (IDE-018) over the plain
volume `tpi-ws-<attemptKey>-data`; both carry `tpi.role=workspace` and `tpi.attempt=<attemptKey>`, so
cleanup keeps them (see "The workspace of the attempt and the repository"). The secret travels to the container through the
`docker` CLI's own environment (`--env TPI_IDE_SECRET` without a value), never in the argument
vector. Gateway ping needs a reachable `API_GATEWAY_URL` for the checks to pass.

`npm run test:integration` also runs `docker-ide-provider.integration.test.ts`: it starts the real
`tpi-ide:dev` image through the adapter and skips cleanly without a daemon or without the image.

The IDE container is no longer on a regular network: it sits only on the session `--internal` network
and the editor is published by a separate gateway container. See the next section.

### IDE egress control and editor gateway (IDE-009, IDE-016, RUN-005)

From a terminal inside the IDE there is **no way out** to the internet, the LAN, the Docker host or
other sessions; the only exit is the allowlist egress proxy, and it only lets the backend through.

```bash
npm run demo:ide-egress     # REAL demo: tries to get out from inside the IDE, prints a PASS/FAIL table
npm run test:integration    # includes ide-egress.integration.test.ts (same checks, asserted)
```

- **Network.** The IDE joins exactly two `--internal`, host-isolated networks (the bridge has no
  address in the Docker host; the app reads each network back and refuses one without the isolation).
  `tpi-egi-<id>` is shared with the toolchains, so the IDE reaches them by alias (RUN-005), and has
  **no proxy**. `tpi-egd-<id>` is dedicated to the IDE, its proxy and the editor gateway: no toolchain
  is ever attached to it, so under toolchain policy `NONE` there is no route to the IDE proxy either
  (RUN-015). The IDE publishes nothing and has no default route, no external DNS.
- **Editor.** Docker does not publish ports of containers that are only on internal networks, so the
  editor is published by the **editor gateway** ([`images/editor-gateway`](images/editor-gateway/README.md)):
  a hardened reverse proxy that forwards only to the IDE and enforces `Host` (`127.0.0.1:<port>` or
  `localhost:<port>`) and `Origin` (same loopback origin) on HTTP and WebSocket. Absolute-form
  requests, `CONNECT` and oversized headers are refused.
- **Exit.** The IDE has `HTTP(S)_PROXY` pointing at its own egress proxy (`tpi-egide-<id>`, on
  `tpi-egd-<id>`, the same
  image as the toolchains' proxy, [`images/egress-proxy`](images/egress-proxy/README.md)). Its
  allowlist is the **host and port of `API_GATEWAY_URL`**, the one channel the telemetry agent, Git
  and the AI client will use. Blocked attempts are `EGRESS_BLOCKED` with `origin: IDE`
  (they appear in the Blocked connections list of the app, source `IDE`, and in the log). The
  proxy's policy now allows ports **per host** and still refuses private, loopback and link-local
  addresses.
- **Development exception.** A backend on `http://localhost:3000` (the host) cannot be reached from a
  container. Only when the app runs unpackaged **and** `API_GATEWAY_URL` is loopback, the IDE proxy
  also allows `host.docker.internal:<port>` to resolve to a private address. The app decides it
  (`!app.isPackaged`); a `stack`, the student and a packaged build cannot. It needs Docker Desktop's
  `host.docker.internal` (it does not exist on native Linux Docker).
- **The backend URL must be baked in a packaged build.** The allowlist derives from
  `API_GATEWAY_URL`, which is an environment variable and therefore student-editable in an unpackaged
  build. A packaged build must fix the backend URL as a build-time constant (packaging unit, DSK-001;
  see the TODO in `apps/desktop/src/main/config.ts`). There is no baked-in default yet, so the app
  cannot warn about a difference; an unusable URL (no allowlist at all) is shown next to the IDE
  status and logged.
- **No built-in AI.** The Chat/Agent panel, Copilot and the sign-in extensions of code-server are
  removed from the image (`images/ide/strip-ai.mjs`); see `images/ide/README.md`.
- `images/ide/scripts/run-ide.mjs` and `verify-ide.mjs` remain as **dev tools with no egress
  control**: they are not the production path.

The app, `npm run test:integration` and the demo rebuild the three dev images themselves
(`npm run ide:build`, `egress:build` and `editor-gateway:build` do it by hand); Docker's layer cache
makes it cheap.

Resilience: every image of the session is checked before anything is created; a dead editor gateway
or IDE proxy is brought back, and when that is not possible the status names the part that stopped;
a failed dev image rebuild falls back to the existing local image and quitting cancels a build in
flight (see [`images/ide/README.md`](images/ide/README.md)).

Known gaps: UDP/QUIC and IPv6 are not wired (there is no route either); the published ports of
`stack.ports` are TCP only (the app-owned forwarder is a TCP proxy; a UDP mapping fails the run with
a configuration error); a name that resolves to a private address is refused
by the proxy but the IDE has no DNS of its own, so it is only reachable through the proxy.

### Run builds and tests from the IDE terminal (W5)

The IDE has no Docker. A student runs `tpi-run maven test` (or just `mvn test`: a shim forwards it;
`npm test` and `npx` likewise reach the Node toolchain through `tpi-run node`) in the IDE terminal, and
the app starts a hardened **toolchain container** (Maven or Node) on the same
workspace volume and streams its output back live. Each run produces `RUN_STARTED`/`RUN_FINISHED`
(CON-104) for the app and appears in the **Runner** panel of the IDE screen (run id, toolchain, kind,
status, exit code, duration, how it ended).

```bash
npm run ide:build       # rebuild tpi-ide:dev: it now contains the bridge and tpi-run
npm run demo:runner     # REAL end-to-end run: IDE session -> tpi-run maven test -> events -> teardown
npm run test:integration   # includes runner-bridge.integration.test.ts (needs Docker; Maven Central for the build)
```

How it fits together (details and the wire protocol in
[`images/ide/runner/README.md`](images/ide/runner/README.md)):

- **Bridge, no host port.** When the IDE starts, the app attaches a bridge process inside the IDE
  container with `docker exec -i` (through the Docker adapter). The bridge listens on a unix socket
  inside the container; `tpi-run` talks to it; the bridge relays to the app over the exec's stdio.
  The IDE container still has no Docker socket or CLI.
- **Stack.** The session `stack` (CON-400) is the built-in example in
  `apps/desktop/src/main/example-stack.ts` until the session API supplies one: one `maven` toolchain,
  `maven@sha256:99e61abc...` (`maven:3.9-eclipse-temurin-21`), limits 2 CPU / 1536 MB / 512 pids /
  600 s. The image is pulled by digest on first use (the first run takes longer) and verified. A
  `node` example stack (`node@sha256:0e5f90...`, `node:22`) sits next to it for JavaScript and
  TypeScript challenges: `TPI_DEV_STACK_SUBSTITUTE=example-node`, or `MOCK_STACK=node` on the mock.
- **Request model (RUN-002).** `{alias, kind: BUILD|RUN|TEST, command, cwd}`. Raw image references,
  unknown fields (`privileged`, `mounts`, ...), aliases missing from the stack and a `cwd` outside
  `/workspace` are rejected and nothing starts. `command` is an argv array, never a shell string.
- **Toolchain container (RUN-004).** Non-root (1000:1000), `cap-drop=ALL`, `no-new-privileges`,
  read-only root filesystem, the workspace volume (`nosuid,nodev`) at the declared workdir and nothing
  else from the host, no socket, not privileged, session network, labelled `tpi.session=<id>`, removed
  when the run ends. Created through the same policy guard as every other container.
- **Limits and endings.** CPU, memory and pids from the stack; `timeoutSec` is enforced by the
  Runner (`TIMEOUT`), plus `OOM`, `CANCELLED` (Ctrl-C in `tpi-run`), `DAEMON_ERROR`. At most 2 runs
  at once. A client that disconnects does not lose output: it is buffered and `tpi-run attach <runId>`
  picks it up.
- **Events.** `RunnerService` hands `RUN_STARTED`/`RUN_FINISHED` to an `onRunEvent` callback (today the
  main process logs them); the telemetry transport that signs and ships them comes later. `testSummary`
  is extracted from Maven Surefire output (or, for the `node` toolchain, from the Vitest default
  reporter): it is **untrusted** (the student controls that stdout) and
  informational only — it is never graded on.

Known gaps in this unit: Maven has **no dependency cache** (each run re-downloads its dependencies;
the Node toolchain keeps an npm cache in a per-session volume) and run events are not yet shipped to the
backend. Declared services and published ports are implemented (see below).

### Declared services and published ports (W5, RUN-005, RUN-006, RUN-010)

Before the first run of a session, the app starts every service declared in `stack.services` and
publishes every entry of `stack.ports`:

```bash
npm run test:integration   # includes services.integration.test.ts (needs Docker)
```

- **Same session network.** Each service joins the session `--internal` network under its declared
  `alias`, so the IDE and every toolchain reach it by name (`db:5432`, RUN-005 scenario) and it has
  no route out at all (RUN-015). Alias validation rejects the app's reserved namespace: nothing
  starting with `tpi-` (the Git relay's `tpi-git-relay` included) and `localhost` (validation lives
  in `isServiceAlias`, applied by the policy and the supervisor). A service runs the
  challenge-declared image with its own env and limits, mounts no host path and no named volume
  (data is ephemeral, RUN-010), and is capped at `512` pids (an app-side default; the CON-400
  schema has no pids for services).
- **Accepted service envelope (documented exemption).** Services get `no-new-privileges` like every
  other container, but NOT the read-only root filesystem or `cap-drop ALL` of the toolchains: the
  image comes from the challenge stack (not from the student) and commonly writes its data
  directory as root before dropping privileges (a database image cannot start frozen or without
  `SETUID`). Their isolation is the internal network, the missing host mounts, the missing socket
  and the limits; the app-owned forwarder that faces the host port stays fully hardened.
- **Health gate.** A service that declares `health` is waited on with `docker exec` running its own
  `cmd` until exit 0 or **its** `health.timeoutSec` elapses (never a global constant); the run then
  fails with a service error naming the alias, the command and the configured timeout. A service
  without `health` is started and the run proceeds. A cancelled or timed-out run aborts the wait
  immediately instead of hanging until the timeout.
- **Declaration drift (RUN-010).** A service or forwarder container carries the hash of the exact
  declaration it was created from (`tpi.spec`). It is reused only while the hash matches; a changed
  env, image, limit or mapping recreates it, and anything of the session the current stack does not
  declare (say, a forwarder of a removed mapping) is removed when the session is ensured, so a
  stale forwarder can never keep publishing an undeclared port.
- **Published ports.** Only `stack.ports` entries are published, on `127.0.0.1` (RUN-006). A
  container on an `--internal` network cannot publish, and on Docker Desktop a publishing network
  cannot be kept egress-free (its NAT happens above the bridge), so each declared port is published
  by a small app-owned **forwarder** container (`images/egress-proxy/forward.mjs`, the
  editor-gateway pattern): the service itself stays internal-only. The forwarder forwards to the
  ONE service that declares the mapping's container port, and the app resolves that service's
  **literal IPv4 address** on the session network and passes it to the forwarder, which refuses
  anything but a literal address: an unresolvable alias can never fall back to a host or LAN DNS
  search domain (fail closed; no address means no forwarder and a configuration error).
  `portMapping.name` is a human label: the target is resolved by container port, and a mapping that
  no service or more than one could serve fails the run with a configuration error before anything
  starts. The forwarder is verified to be running after it starts; if it exited right away the run
  fails instead of leaving the declared port dark.
- **Conflicts are explicit.** A taken host port fails the run with a conflict naming the port; no
  other port is picked (the editor gateway keeps its own re-pick, which is its documented
  behaviour). UDP mappings fail with a configuration error (TCP forwarder); IPv6 is not wired.
- **Cleanup.** Service and forwarder containers and the forwarder network carry `tpi.session`; the
  session cleaner removes them at session end (RUN-013), taking their anonymous volumes with them
  (a database image's `VOLUME` data is ephemeral, it must not accumulate on the host disk), and the
  workspace volume is preserved.

### Egress control of the toolchains (W3, RUN-015, CON-110)

A toolchain container can reach the hosts the `stack` allows and nothing else:

```bash
npm run egress:build       # builds tpi-egress-proxy:dev from images/egress-proxy (dev builds it by itself)
npm run demo:egress        # REAL demo: Maven Central works, other hosts are blocked and reported
npm run demo:runner        # the Maven build still works through the proxy
npm run test:integration   # includes egress.integration.test.ts (needs Docker; Maven Central for the downloads)
```

- **How.** Each session gets a Docker network created with `--internal` (no route to the internet,
  no external DNS) for the toolchains, and an **allowlist forward proxy** container
  ([`images/egress-proxy`](images/egress-proxy/README.md)) attached to that network AND to a regular
  outbound network. A toolchain reaches the outside only through the proxy
  (`HTTP(S)_PROXY`/`NO_PROXY`, `npm_config_proxy`; Maven ignores both, so it gets a read-only
  `settings.xml` passed with `--settings`). The proxy resolves DNS itself, so the toolchain needs
  no resolver and DNS exfiltration is closed too.
- **Policy.** `deriveEgressPolicy(stack.network)`: `ALLOWLIST` is the platform baseline
  (`repo.maven.apache.org`, `registry.npmjs.org`) plus `stack.network.hosts`, exact hostnames only,
  ports 80 and 443 only; `NONE` creates no proxy at all, only the internal network. The example
  stack declares `{ egress: 'ALLOWLIST', hosts: [] }`.
- **Proxy container.** Non-root, `cap-drop=ALL`, `no-new-privileges`, read-only rootfs, CPU, memory
  and pids limits, labelled `tpi.session=<id>` (the cleaner removes it with the session), no published
  port. The allowlist is a read-only file in a session volume (`/etc/egress/policy.json`), not
  environment. If the proxy cannot start, the run fails (fail closed).
- **`EGRESS_BLOCKED` (CON-110).** The proxy accumulates denials per destination and reason for one
  second and prints one JSON line per group carrying the total `count` (a retry loop reports the true
  number of blocked attempts without flooding the log); the app parses it, aggregates `count` per
  destination (and run) over a window (5 s by default), and
  emits `{ origin: 'RUNNER', runId?, destinationHost, destinationPort, protocol, count }` through the
  same `onRunEvent` callback as the run events. `runId` comes from the name of the container that
  made the attempt (the proxy resolves it from Docker's embedded DNS); it is left out when that
  cannot be told. The Runner panel lists the blocked destinations.
- **Accepted gaps.** Traffic that ignores the proxy simply finds no route (it fails closed, but no
  event names its destination). UDP/QUIC and IPv6 are not wired (there is no route for them either).
  The allowlist is matched by destination name and the proxy refuses loopback, RFC1918, CGNAT
  (`100.64/10`), link-local and multicast addresses, both as literals and after the DNS lookup, so an
  allowlisted name cannot resolve into the host or the LAN. Two limits remain: **domain fronting**
  (the proxy sees the CONNECT host, not the TLS SNI inside the tunnel: a client can reach an allowed
  host and speak any virtual host over it) and **attribution** (the run is derived from the first
  label of the container's PTR name, so a session id containing dots loses it). **The IDE container
  is covered by its own proxy** (see "IDE egress control and editor gateway" above): the toolchains and
  the IDE no longer share a proxy, so a student cannot use the toolchains' allowlist from the IDE.

### Repository provisioning port (environment-setup W8-a, DSK-018)

The setup of the environment asks for the attempt's repository through one port,
`RepositoryProvisioner` (`packages/core/src/ports/repository-provisioner.ts`), and nothing else.
Git itself (the proxy, the protocol, the credential helper) is owned by another teammate; this
repository only ships the port, a conformance suite and a fixture mock behind it. It is **not wired
into the app flow in this section's unit** (W8-d calls it from the setup: see "The workspace of the
attempt and the repository").

```ts
provision(request, { signal, onProgress }): Promise<
  | { kind: 'provisioned'; headCommit?: string }
  | { kind: 'already-present'; headCommit?: string }
  | { kind: 'failed'; reason; retryable; retryAfterSec?; detail? }   // 14 reasons, closed set
>
```

The doc comment of `provision` lists what the caller guarantees (P1-P8: active session, validated
`repo.url` and `repo.branch`, images present, workspace volume present and mounted by nothing, a token
valid for 10 minutes, one call per attempt, a bounded call) and what every adapter must do (A1-A11:
never touch existing work, never delete what it cannot prove it created, converge after any
interruption, token never in argv, env, workspace or logs, label and remove what it creates, stop
within 10 s, own files by uid 1000, reach only the backend, at most 4 progress events per second,
one reason per failure, and neutralize the repo-local git configuration the student can write
(`core.hooksPath`, `core.fsmonitor`, `credential.helper`, `core.sshCommand`) before any git command
that runs with a token, or use a git directory outside the workspace: A11). The reasons, their `retryable` flag and the student-facing class are data:
`PROVISION_FAILURE_REASONS` and `PROVISION_FAILURE_INFO` (design section 6.5). The full contract is
section 6 of [`openspec/changes/environment-setup/design.md`](openspec/changes/environment-setup/design.md).

**Notes for the Git implementer.** Section 6 is binding; Appendix A of that design collects
non-binding suggestions (clone on the IDE egress path, staging directory plus rename, a nonce marker
outside the volume, a host-side probe to classify errors git hides, and how to honour A11, the
repo-local configuration the student can poison). Two differences between the
design text and the code: `@tpi/core` has no `AbortSignal`, so `ProvisionOptions.signal` is the
core `CancellationToken` (`aborted`, `onAbort`); and the token accessor is `SessionTokenAccessor`,
because `SessionCredentials` already names `{ sessionId, token }` in the session API port
(`SessionTokenKeeper.token(minValidityMs)` implements it). Prove an adapter with the shared suite:

```ts
import { describeRepositoryProvisionerContract } from '<repo>/packages/core/src/testing/repository-provisioner.contract';

describeRepositoryProvisionerContract('my adapter', async () => ({
  provisioner,          // your RepositoryProvisioner
  engine,               // the guarded ContainerEnginePort it runs on
  ideImage,             // verified image with git, tar, base64 and uid 1000
  createWorkspace,      // creates a labelled, empty, unmounted workspace volume (a distinct one per call)
  workspace: probe,     // list / write / read / filesContaining over a volume
  dispose,              // removes what the scenario created
  // optional: scriptFailure (per-reason scenarios), hostSpawns (argv of host processes), ideEgress
}), {
  // optional, and each one needs its reason (it is reported as skipped, never as passed):
  // skip: { abort: 'why the adapter cannot be cancelled' },
  // unsupported: { scriptFailure: 'why the adapter cannot fail on demand' },  // else A10 scenarios FAIL
  // authenticates: false,   // only for an adapter that never asks the token accessor (else P6 is checked)
});
```

`apps/desktop/src/main/adapters/fixture-repository-provisioner.test.ts` (fake engine, no Docker) and
`...integration.test.ts` (real Docker, real overlay workspace) are two complete examples. Test support
is imported by relative path, like `testing/fakes`: it imports `vitest`, so it is not in the `@tpi/core`
build. The suite aborts the call at the first `transferring` progress event, so an adapter must report
it before it moves data; it also kills the engine after every operation of a provisioning in turn
(`RecordingEngine.killAfter`) and requires the next call to converge. The suite tests itself:
`repository-provisioner.contract.mutants.test.ts` runs it against one deliberately broken adapter per
obligation (A1 to A11, and the token rules of P6) and requires each to FAIL the scenario that guards
it, so a suite that checks nothing is caught (`runContractScenarios` is the programmatic entry point).

**Fixture mock** (`createFixtureRepositoryProvisioner({ fixtureDir })`): copies
`mock-server/fixtures/repository/default` into the workspace through a one-shot container (no network,
user 1000, read-only root, the labels of A5), makes one local commit on `repo.branch` and sets no
remote. A second call answers `already-present` without writing; unknown content, the repository of
another attempt or another branch is `workspace-conflict`. It cannot be created in a packaged build
unless `demoBuild` is set, and the setup notice names it. The failure script makes the next calls fail
with typed reasons, so every row of the failure matrix can be tried without a Git server
(`TPI_DEV_PROVISIONER_SCRIPT` is read by `loadConfig` in the main process and refused in a packaged
build; the demo reads it too):

```bash
npm run demo:repository                                   # provisioned, then already-present
TPI_DEV_PROVISIONER_SCRIPT=unavailable:30 npm run demo:repository      # unavailable (retry after 30 s), then works
# syntax: reason, reason:retryAfterSec, reason*N, comma separated, e.g. network,repo-not-ready*2
TPI_SKIP_IMAGE_BUILD=1 npx vitest run --config vitest.integration.config.ts apps/desktop/src/main/adapters/fixture-repository-provisioner.integration.test.ts
```

Recovery rejects unsafe or duplicate `MANIFEST` names before any move or deletion; entries must be
single top-level names, excluding `.`, `..`, `.git` and staging names. Markers require version 1 and
a 16-hex nonce; a recovered marker's nonce must match its staging directory. **Remaining follow-up:**
the fixture still stores provenance only inside the student-writable volume. Matching nonce syntax
and stage names does not prove ownership against a forged marker or STATE file. A trusted nonce
store outside the volume, with crash-safe writes and migration policy, remains required before
this recovery mechanism is used for a real Git adapter (design appendix A). The fixture is dev/demo only.


### Professor view: author the content of a challenge (stage 1, mock only)

**PROVISIONAL.** The professor flow runs against `mock-server` only. There is no real PROFESSOR
identity yet (AUTH MOCK); the mock imitates the backend contract so that stage 2 is configuration plus
real auth, not a redesign. Role gating (hide the view from students, route by role in the deep link) is
stage 2 too.

**The app does not create the challenge: it only uploads content.** The challenge already exists when
the professor arrives. The exchange of the launch code returns, besides the authoring token, the **Motor
context** of the challenge:

```json
{
  "authoringSessionToken": "...", "expiresAt": "2026-10-03T13:00:00Z", "role": "PROFESSOR",
  "challengeId": "motor-1", "courseId": "course-1",
  "metadata": {
    "title": "Sum of two numbers", "difficulty": "BASIC",
    "type": "ALGORITHMS_WITH_AUTOMATIC_TESTS", "language": "JAVA",
    "statement": "Read two integers and print their sum."
  }
}
```

`difficulty` is `BASIC | MEDIUM | ADVANCED`; `type` one of `ALGORITHMS_WITH_AUTOMATIC_TESTS | REFACTORING |
TIMED_HACKATHON | ARCHITECTURE_AND_MICROSERVICES_MODELING | CODE_COMPLETION | BUG_HUNTING`; `language`
`JAVA`; `statement` is optional. The screen shows `challengeId`, `courseId`, `title`, `type`, `language`
and `difficulty` **read-only** (they are not typed). The professor edits only the **content**: the
statement (pre-loaded from `metadata.statement` when it comes), the starter code and the tests.

**The only POST of the app** is `POST {base}/challenges/{id}/template/sync` (`{ files: [{path, content}],
deletedPaths? }` -> `{ commitSha, branch, committedAt }`), to the `challengeId` of the session (it is not
chosen by the renderer). "Publish content" has a single step ("Publishing content…") and then shows the
commit. If the backend answers `challenge-not-found` the screen shows it as an error.
TODO (stage 2): the create of metadata is done by the web/Motor; if the team decides that the app does
it, re-add the hand-off (`challengeId` + `courseId`) to `POST {base}/challenges`.

The files are built by the pure `buildTemplateFiles` of `@tpi/core` from the form:

| Form | File in the template |
|---|---|
| Statement | `consigna.md` |
| Starter code (the editor, a `.java` or a project) | `starter/<project path>` (a lone file is `starter/Main.java`) |
| Public cases | `tests/public/<slug>.json` |
| Private cases | `tests/private/<slug>.json` |

Each test file is `{ "name", "input", "expectedOutput" }`; the folder (not a field) decides the visibility.
The slug comes from the case name (lowercase, no accents, `-` separated; repeated names get `-2`, `-3`).
The backend rule "at least one public case" is checked before anything is sent.

**Mock vs real.**

| | |
|---|---|
| Real (shape follows the backend) | `POST /challenges/{id}/template/sync`, the enums, the file layout, the "incomplete content" refusal |
| Mock (disappears in stage 2) | the professor deep link and its exchange (`/public/authoring/sessions`, fixed token, and the Motor context it returns), the auth header `X-Authoring-Token`, the default base path |
| Not confirmed with the backend | the private base path (`CHALLENGE_API_BASE_PATH`, default `/api/practical-challenge`); who creates the challenge and how its metadata reaches the professor |

- **Routes in one place.** `packages/contracts/src/challenge-authoring.ts` (`CHALLENGE_ENDPOINTS`,
  `CHALLENGE_API_BASE_PATH`). The base path can be overridden with `CHALLENGE_API_BASE_PATH`; the host is
  still `API_GATEWAY_URL`.
- **Auth.** The authoring token never reaches the renderer: it stays in the main process and travels only
  in `X-Authoring-Token`. Stage 2: replace it by the identity of a person with role PROFESSOR through the
  gateway (`X-User-*`), not the assessment token.
- **Limits (request side).** Each POST body is capped at **2 MiB** (`AUTHORING_LIMITS.maxRequestBytes`,
  checked by the adapter before sending). The template is capped at 1 MiB of text and 400 files; a
  starter file at 256 KiB; a `.java` loaded from a single file at 64 KiB (checked by size BEFORE reading).

**Starter code editor and project upload.** The starter is edited in a local **Monaco** editor (Java
highlighting, theme and colours follow the panel appearance; see `docs/ui-theme.md`). It
can be typed, loaded from a `.java` ("Load from file") or taken from a project **.zip** ("Upload project
(.zip)"). The zip is opened in the **main** process (`fflate`; the renderer has no `fs`) and the whole
project tree is kept under `starter/` (not collapsed to one file):

- text files only (binaries and files above 256 KiB are left out and counted); `__MACOSX`, `.git`,
  `.DS_Store`, `Thumbs.db` are ignored; a single top folder shared by every file is removed. At least one
  `.java` is required. With several files the screen shows the tree: click a file to edit it in the
  editor, "Remove file" drops it from the project.
- limits (`ARCHIVE_LIMITS` in `@tpi/core`, checked from the zip directory BEFORE inflating anything):
  zip file 5 MiB, 1000 entries, 25 MiB declared uncompressed in total, 200 project files, 1 MiB of project
  text. A zip with a path outside the root (`..`, absolute, drive letter), a symlink or an encrypted
  entry is refused as a whole; zip64 and split archives are not supported. Nothing is ever written to disk.

### Content Security Policy

`apps/desktop/src/renderer/index.html` keeps `default-src 'none'`, `script-src 'self'` (no inline, no
eval) and `connect-src 'none'` (the renderer has no network). Monaco needs three additions, all
bundled locally (no CDN):

| Directive | Why |
|---|---|
| `style-src 'self' 'unsafe-inline'` (was `'self'`) | Monaco injects `<style>` elements at runtime. It only affects styles, not scripts; with `default-src 'none'`, `connect-src 'none'` and `img-src 'self' data:` there is no channel to exfiltrate through CSS. |
| `font-src 'self'` (new) | The icon font (codicon) is served from the app bundle. |
| `worker-src blob:` (new) | The editor worker is inlined in the bundle (`?worker&inline`) and created from a `blob:` URL. |

The dev server policy (`electron.vite.config.ts`) repeats them. CodeMirror 6 was not needed as a
fallback: it also injects styles, so it would have needed the same `style-src` relaxation.

Run it end to end:

```bash
npm run mock:server      # terminal 1: also prints a professor link and the dev code DEVP-ST22
# .env: API_GATEWAY_URL=<the printed base URL>   NODE_ENV=development
npm run dev              # terminal 2
```

1. **Dev button.** On the first screen press **Professor mode** (shown only in development, never in a
   packaged app). It exchanges the dev code with the mock and opens the "Create a challenge" screen.
2. **Deep link.** Print a fresh single use link with `curl -X POST <base>/__mock/authoring-code` (the mock
   also prints one at start) and open it: `start "" "tpi-assessment://author?code=XXXX-XXXX"` (macOS `open`,
   Linux `xdg-open`), the same way as the `pair` link. With `npm run dev` running, the command line also
   works through the single instance lock, once `npm run build` has produced `out/`:
   `cd apps/desktop && npx electron . "tpi-assessment://author?code=XXXX-XXXX"`. Protocol registration is
   not reliable in `electron-vite dev`: use the dev button if the OS does not deliver the link.
3. The screen opens with the **Motor context already loaded and read-only** (challenge id `motor-1`, course,
   title, type, language, difficulty) and the statement pre-loaded. Edit the statement, write the starter
   (the editor, a `.java` or a project zip) and add at least one **public** case (private ones are
   optional); press **Publish content**. The panel shows "Publishing content…" and then the commit
   (`commitSha`, branch) and what was uploaded.
4. `curl <base>/__mock/state` lists the challenges (each exchange seeds a new one: `motor-1`, `motor-2`...),
   how many files each template has and the commits. Without a public case nothing is sent. To see the
   backend's "incomplete content" refusal call `POST <base>/api/practical-challenge/challenges/<id>/template/sync`
   with the `X-Authoring-Token` header and a body without `tests/public/*.json` (fixture
   `template-sync-request.incomplete.json`). `POST <base>/__mock/reset` forgets the seeded challenge, so the
   next publish shows the `challenge-not-found` error.

## Logs, diagnostics and crash dumps (DSK-025)

- **Logs.** The main process has no `console.*` left: everything goes through a `Logger` over the
  `LogSink` port (`packages/core/src/logging/`). Each record is redacted BEFORE the sink sees it:
  bearer and Basic credentials, `token`/`secret`/`password` style pairs, pairing codes, JWT shaped
  tokens, URL userinfo and query strings, long hex and base64 strings (image digests are kept). Level
  `info` by default; in a development run `TPI_LOG_LEVEL=debug` and a console mirror are available.
- **File.** `userData/logs/main.log` (JSON lines), rotated at 5 MB into `main.1.log` ... `main.4.log`.
  In container mode `userData` is the data volume (`--user-data-dir=/data`), so the logs outlive the
  container. `write` never touches the disk: records are queued and flushed in the background; the last
  bytes are written synchronously on quit. Uncaught exceptions, renderer and child process crashes are
  logged; a `start()` that throws is logged with a short code, releases the single-instance lock and exits.
- **Diagnostics.** The "Diagnostics" area at the bottom of every screen has "Copy diagnostics" (text
  summary copied by the main process) and "Save diagnostics zip" (the renderer only learns the file
  name). The zip holds `summary.txt` (app, Electron/Chrome/Node, OS, checks, engine facts, flavour and
  tier, image presence, setup state, supervision state, labelled resources) and the last 2000 log lines,
  sanitized again. Session ids, attempt keys, the install id and `tpi-ws-*` volume names appear only as
  fingerprints.
- **Crash dumps.** `crashReporter` with `uploadToServer: false`: minidumps stay in
  `app.getPath('crashDumps')`, those older than 30 days are removed at start, and they are NEVER put in
  the zip (a minidump is process memory and can hold tokens or codes); the footer tells the student they
  stay on this computer.

## Runtime supervision

While a session is active the app supervises its environment (DSK-012, DSK-015, DSK-024). The decisions
are a pure policy in `packages/core/src/supervision/`; the probes live in
`apps/desktop/src/main/ide-controller.ts` and extend its 15 s health poll, in the same single flight as
every IDE operation.

| Component | Probe | Recovery | `ENV_DEGRADED` component |
|---|---|---|---|
| Docker engine | ping (two failed pings = lost; 5 s polls while lost) | none: it waits, then the leftover scan and a health check | `DOCKER` |
| IDE container | container state | `stop` + `resume` over the same workspace volume, editor reopened | `IDE` |
| Editor (container runs, no answer) | `/healthz` through the gateway, three polls in a row | same | `IDE` |
| Editor gateway, IDE proxy | provider health report | same | `IDE`, `SERVICE` |
| Toolchain proxy | container state (only after the first run) | the dead container is removed; the next run builds it again | `TOOLCHAIN` |

- **Budgets.** The IDE parts share one budget (3 restarts in 10 minutes); the toolchain proxy has its
  own (5 in 10). Backoff is full jitter. When a budget is spent the IDE panel offers "Restart the
  environment", which resets the budget and recreates the IDE.
- **Events.** `ENV_DEGRADED` once per outage per component; `IDE_RESTARTED` after every recreation.
  A quit during an attempt or the setup records a proposed `APP_QUIT` event, kept local until CON-111
  has a type for it.
- **Docker returns.** A daemon that was down at start gets its leftover scan repeated when it answers
  (`daemon-return-watcher.ts`); one that returns mid-session triggers a rescan that spares the live session.
- **Sleep and wake.** `powerMonitor` `suspend` pauses the probes, `resume` restarts them with a 30 s
  grace period. In a container there is usually no logind or D-Bus: `guardPowerSource` makes a missing
  or refusing monitor a logged no-op, and supervision then simply runs without those hints.
- **Tests.** Policy and controller tests use a fake clock; `ide-supervision.integration.test.ts` kills
  a throwaway container against a real daemon
  (`TPI_SKIP_IMAGE_BUILD=1 npm run test:integration -- ide-supervision`; it only touches `tpirs*`).

## Remove app data (DSK-009)

"Remove app data..." (Diagnostics footer): the main process builds a dry-run inventory, the renderer
shows it and sends only the ticked workspaces with what was typed; the plan is rebuilt from the live
inventory at run time. Only resources carrying the app's labels are listed. Refused while a session is
active. A workspace (overlay plus backing volume, one unit) is deleted only when chosen and its key's
last 4 characters are typed; evidence not yet sent is called out. Logs, crash dumps, the installation id
and the other app files on the data volume go; the platform images are listed and never removed. Logout
wipes the token, the session record, the device key and the stored setup state. Integration test:
`TPI_SKIP_IMAGE_BUILD=1 npm run test:integration -- data-removal` (`tpirs*` resources only).

## Container engine compatibility (DSK-028)

- **Engine facts** (`createDockerProbe().info()`): fixed `docker info --format` template, `docker
  version` platform and components, `docker context show` and the context endpoint (`DOCKER_HOST` wins).
  A slow `docker info` is retried once with a longer timeout and reported as "Docker is still starting".
- **Classifier** (`packages/core/src/engine-compat.ts`). Tier 1: Docker Desktop, Docker Engine on Linux.
  Tier 2 (tolerated, best effort): Rancher Desktop dockerd, Colima, Docker Engine in WSL2. Tier 3
  (refused): Podman, rootless Docker, remote, unknown. Verified only for Docker Desktop on Windows (the
  `verified-*` fixture); the others are `invented-*` fixtures.
- **Checks** `engine-os-type`, `engine-memory` (fails below 2 GB and warns below 4 GB, with a 0.93 reporting margin) and
  `engine-supported`, `skipped` while Docker is down. An engine that cannot give the needed network
  isolation is reported as unsupported, not as "reinstall the app".
  In the container flavour `engine-os-type` and `engine-memory` are read from the engine through the
  socket (the same 2 GB floor and 4 GB recommendation) and `engine-supported` is `not-applicable`:
  the classifier would describe the mounted socket, not the student's engine.
- **Diagnostics** list flavour, tier, classification reason, endpoint (home folder as `~`) and rootless.

## Tutor preview inside the IDE

After pairing and starting the IDE in development, press `Ctrl+Shift+P` and run
**TPI: Open Tutor (Preview)**. This panel calls the real assessment backend through the configured
Gateway and keeps its local conversation in Electron main. Simulated replies require an explicit
`TPI_TUTOR_FAKE_MODE` in development. Restart the app with `npm run dev` and start
the IDE again to load the updated bundled extension.

See [the tutor extension guide](agent/tutor-extension/README.md) for the request path, failure modes,
scope and Docker integration test.

## Pendiente de definir

- [ ] Completar `team` en `tpi-integration.yml`
- [ ] Completar `.github/CODEOWNERS` con los responsables
- [ ] Completar `.tpi/.tpi` con el nombre de la app y los integrantes
- [ ] Definir el workflow de build y empaquetado del instalador

### Packaged release readiness

`npm run build:packaged` runs the shared readiness assertion before compiling the desktop app.
`TPI_PACKAGED_TARGET=1 npm run build` selects the same guard and disables development paths.
The committed placeholder image lock and missing production repository provider deliberately fail
this target: publish real image digests and install the Git owner?s adapter before release. Renaming
the lock does not make zero digests usable; unknown image sizes remain acceptable. Plain
`npm run build` and development remain available for validation.

At runtime, production rules apply the same readiness check before host, Docker, or backend
requirement probes. An invalid installation shows an App installation failure and blocks consent
(including direct IPC calls); the fixture provider cannot satisfy release readiness.

Release also requires the PR #9 telemetry transport and verified backend delivery. The packaged
build assertion checks images and provider selection; it does not verify telemetry transport.
`ENV_REPORTED` is client self-attestation, so its hash and reported digests are not server proof
of an untampered environment. In the placeholder lock, `sizeBytes: 0` means unknown disk usage.
Post-READY supervision is described in [Runtime supervision](#runtime-supervision).
Registry-dependent integration suites skip when the registry availability preflight fails; their
assertion and provisioning failures remain test failures once that preflight succeeds.
