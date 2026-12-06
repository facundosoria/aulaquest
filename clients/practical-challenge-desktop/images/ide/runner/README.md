# Runner bridge and `tpi-run` client

The IDE container has no Docker CLI and no Docker socket (IDE-002). Builds, programs and tests run
in toolchain containers that **the app** starts (Toolchain Runner, `openspec/specs/toolchain-runner`).
This directory is the in-container half of the path between the student's terminal and the Runner.

```text
 student terminal                IDE container                                        host (Electron app)
 ───────────────  unix socket  ───────────────────────────  docker exec -i (stdio)  ──────────────────────
  tpi-run / mvn / npm ──────►   tpi-bridge.mjs (tpiagent)  ◄──────────────────────►  runner-bridge.ts
  (student, 1000)  /run/tpi/        relays, validates nothing                          └► RunnerService
                   runner.sock                                                              └► toolchain container
```

| File | Where it ends up | Purpose |
|---|---|---|
| `tpi-bridge.mjs` | `/opt/tpi/bridge/tpi-bridge.mjs` | Bridge process. Started by the app with `docker exec -i -u 1001:1000` (user `tpiagent`, group `student`) |
| `tpi-run.mjs`, `tpi-run` | `/opt/tpi/runner/`, `/usr/local/bin/tpi-run` | The client the student types (IDE-014) |
| `tpi-run-args.mjs` | `/opt/tpi/runner/tpi-run-args.mjs` | What the client makes of its arguments: the default command of an alias and the inferred `kind` (pure, unit tested) |
| `mvn` | `/usr/local/bin/mvn` | Shim: `mvn <args>` is `tpi-run maven <args>` |
| `npm`, `npx`, `ng` | `/usr/local/bin/npm`, `/usr/local/bin/npx`, `/usr/local/bin/ng` | Shims: `npm <args>` is `tpi-run node <args>`, `npx <args>` is `tpi-run node npx <args>`, `ng <args>` is `tpi-run node npx ng <args>` (the project's Angular CLI). There is no `node` shim: `node` in the IDE stays code-server's own |

Both scripts run with code-server's bundled Node (`/opt/code-server/lib/node`): no extra runtime, no
dependencies. The app opens **no host port** for this; the only listener is the unix socket inside
the container.

## Using it

```sh
tpi-run maven test                     # runs `mvn test` in the Maven toolchain container
mvn -q package                         # same thing, through the shim
tpi-run maven -- sleep 5               # anything after `--` is the exact command (argv, no shell)
tpi-run --kind RUN --cwd /workspace/app maven -- java -version
tpi-run node test                      # runs `npm test` in the Node toolchain container
npm ci && npm test                     # same thing, through the shims (each is one run)
npx vitest run                         # `tpi-run node npx vitest run`
ng serve                               # `npx ng serve`: RUN, with `--host 0.0.0.0` added
tpi-run node node app.js               # a command that starts with a tool of the alias runs as is
tpi-run node -- node app.js            # explicit Node command when no npm script exists
tpi-run attach r-1a2b3c4d              # re-attach to a run (output is buffered by the app)
```

The command runs in the directory you are in (it must be inside `/workspace`), on the same
workspace volume, so files written by the build are visible in the IDE. Output streams live;
Ctrl-C (SIGINT/SIGTERM) cancels the run. Exit status: the command's own code, or `124` timeout, `137` out of memory, `130`
cancelled, `125` engine failure, `64` usage, `2` request rejected, `75` too many runs, `69` bridge
unavailable.

### Default command and `kind`

When the command after the alias does not start with a tool of that alias, `tpi-run` puts the default
one in front: `maven` runs `mvn`; `dotnet` runs `dotnet`; `node` runs `npm` (its tools are `npm`, `npx` and `node`). Any other
alias needs the command after `--`. The tool names `mvn`, `npm` and `npx` are accepted where the alias goes:
`tpi-run mvn test` is `tpi-run maven test`. A command after `--` that starts with an option
(`tpi-run maven -- -q spring-boot:run`) gets the tool of the alias in front (`mvn -q spring-boot:run`).

To start a Spring Boot app use `mvn spring-boot:run` (or `tpi-run maven spring-boot:run`): `tpi-run` adds
`-DskipTests` to `spring-boot:run` and the exec plugin goals unless the command already sets
`-DskipTests` or `-Dmaven.test.skip`, so the starter tests do not run (and fail) before the server starts.

`--kind` wins when given. Otherwise the client infers it (it is advisory: the app only checks it against
the kinds the stack allows for the alias, RUN-002, and the frames do not change):

| Alias | Rule |
|---|---|
| `maven` and aliases other than `node`/`dotnet` | `TEST` when an argument is `test`, else `BUILD` |
| `dotnet` | Default executable `dotnet`; `dotnet test` is `TEST`, `dotnet run` is `RUN`, restore/build/other commands are `BUILD` |
| `node` | `TEST`: `npm test`, `npm t`, `npm run test` / `test:*`, `npx vitest` (also `jest`, `mocha`, `ava`), `npm exec vitest`, `node --test`. `RUN`: `node file.js`, `npm start`, `npm run start` / `dev` / `serve`, `npx tsx` / `ts-node`. `BUILD`: everything else (`npm install`, `npm ci`, `npm run build`, `npx tsc`) |

### Alias fallback (v2 compositions)

A v2 composition names each toolchain after its component (`api`, `web`), not after the language, so
the app resolves a shim alias to the component: `maven`, `node` and `dotnet` fall back to the only
declared toolchain whose `runner_profile` is that alias, case-insensitively. A declared alias always
wins (a stack with a toolchain literally named `dotnet` keeps using it), two components of the same
profile are told apart by the working directory: the one whose folder holds the `cwd` (equal or
inside it, on a `/` boundary) runs, and from anywhere else (the workspace root included) the request
is rejected with `unknown-alias` naming every component with its folder, so `npm ci` from
`/workspace/web` runs in the frontend of that folder. Any other unknown alias still fails.
The run then carries the component alias (`api`) and, when requested from `/workspace`, starts in
that component's folder, so `dotnet build`, `mvn test` and `npm start` need no `tpi-run`, no `--cwd`
and no `cd`. Nothing changes in these files or in the wire protocol; the client still sends the shim
alias and the app decides. See `docs/stack-v2-components.md` ("Shims and component aliases").

## The Maven repository of a session

Maven toolchains mount the session's volume `tpi-m2-<sessionId>` at `/opt/tpi/maven-repository` and use it
as their local repository (`MAVEN_OPTS` adds `-Dmaven.repo.local=/opt/tpi/maven-repository`). A later run
in a new container finds what an earlier one downloaded, and the IDE reads the same volume (read-only) for
Java code completion (see [`../README.md`](../README.md#java-code-completion)). The app fills it once
right after the IDE starts, with `mvn dependency:go-offline` straight through the executor (not a Runner
run: no run events, nothing in the panel), so the editor completes the libraries from the first moment.
The same prefetch runs `npm ci` for Node toolchains and `dotnet restore` for .NET ones
(`apps/desktop/src/main/dependency-prefetch.ts`). The IDE creates the volume
and gives it the student's ownership; a toolchain never creates it, and only mounts it when it is the plain
session volume (local driver, no driver options, the session's labels). Otherwise the run goes on as before,
with the repository on the throwaway HOME. It is not under `/workspace`, it is not capped in size (as the npm
cache) and cleanup removes it with the other session resources (RUN-013). Egress is unchanged: Maven still
reaches Maven Central only through the egress proxy.

Every toolchain run also gets explicit memory settings for its runtime, derived from the (clamped) container
limit: Maven runs set `JAVA_TOOL_OPTIONS=-XX:MaxRAMPercentage=25 -XX:+UseSerialGC` (every JVM of the run,
`spring-boot:run` forks included), Node runs set `NODE_OPTIONS=--max-old-space-size` to half the limit (at
most 768 MB) and .NET runs set `DOTNET_gcServer=0` (workstation GC). A variable of the same name declared by
the stack wins over them (`heapSizingEnvironment` in `apps/desktop/src/main/adapters/docker-toolchain-executor.ts`).

## The Node toolchain

The backend delivers it as the toolchain with the alias `node` (the official `node` image, pinned by
digest, `kinds` `BUILD`/`RUN`/`TEST`). The app tells it from the Maven one by the alias `node` or the image
repository `node`; every other toolchain keeps the Maven extractors it always had.

- **Test summary (RUN-014).** The Runner reads `passed`, `failed` and `skipped` from the **Vitest default
  reporter**: the `Tests  1 failed | 6 passed | 1 skipped | 1 todo (9)` line that `vitest run` prints last
  (`todo` counts as skipped). That is the contract with the template: its `test` script must be
  `vitest run` with no `reporters` in the Vitest configuration. A custom reporter changes the output and
  no summary is reported. The `json` reporter is not an option either: Vitest 5 writes its file into the
  workspace (`.vitest/json/output.json`) instead of printing it. As with Surefire the summary is
  **untrusted** (the student controls that stdout): it is shown, never used to grade.
- **Classification** (`build` of `RUN_FINISHED`, for `BUILD` and `TEST` runs; the `BuildOutcome` values are
  the existing ones): `SUCCESS` on exit 0; `COMPILE_ERROR` when `error TS####` was printed;
  `DEPENDENCY` for `npm error code` (or `npm ERR! code`) `E404`, `E403`, `ENOTFOUND`, `ETIMEDOUT`,
  `ECONNRESET`, `ECONNREFUSED`, `EAI_AGAIN` or `ETARGET`; `TEST_FAILED` for a `FAIL` line, a failed count in
  Vitest's summary or a parsed `failed` above 0; `TIMEOUT`, `OOM`, `CANCELLED` and `DAEMON_ERROR` from how the
  run ended; `UNKNOWN` when nothing explains a non-zero exit. `evidence` carries `COMPILATION_ERROR`,
  `DEPENDENCY_FAILURE` and `VITEST_FAILURE`; `lastGoal` is never set. There is no `TEST_COMPILE_ERROR` or
  `UP_TO_DATE` for Node. A `RUN` run is not observed, as for Maven.
- **npm cache.** Every run is a throwaway container, so the app mounts the volume `tpi-npm-<sessionId>`
  (labels `tpi.session` and `tpi.role=npm-cache`, **no** `tpi.attempt`) at `/home/node` of Node toolchains
  only, with `npm_config_cache=/home/node/.npm`. A later `npm ci` in a new container finds the packages
  (`npm ci --offline` works after one online install). It is not under `/workspace`, so it never reaches the
  telemetry or the delivery, and cleanup removes it with the other session resources (RUN-013). It is
  not capped in size and not shared between sessions. Egress is unchanged: npm still leaves only
  through the egress proxy (`registry.npmjs.org`, ports 80 and 443).
- **Telemetry.** The workspace watcher does not enter `.git`, `node_modules`, `.angular` or `dist` (at any
  depth), so installed dependencies neither flood the events nor count towards the tree hash. The
  editor hides `node_modules` in the explorer and leaves the three out of search and file watching.

Try it with the sample `images/ide/samples/hello-node` (see `demo:runner` and `scripts/container-try.sh --stack node`).

## Wire protocol (version 1)

Newline-delimited JSON, UTF-8, one object per line, at most 512 KiB per line (a longer line is
dropped). The TypeScript side is `apps/desktop/src/main/adapters/runner-protocol.ts`.

**Client to bridge** (one request per connection, plus `cancel`):

| Frame | Meaning |
|---|---|
| `{"t":"run","request":{alias,kind,command,cwd}}` | RUN-002 request. Forwarded **untouched**: the app validates it and rejects unknown fields, image references, unknown aliases and a `cwd` outside the workspace |
| `{"t":"attach","runId":"..."}` | Follow a run again: buffered output is replayed, then live |
| `{"t":"cancel"}` | Cancel the run of this connection |

**Bridge to client** (relayed from the app): `accepted {runId, alias, kind}`, `out {stream, data}`,
`done {runId, exitCode, terminatedBy, durationMs, message?}` (`terminatedBy` is `EXIT`, `TIMEOUT`,
`OOM`, `CANCELLED` or `DAEMON_ERROR`), `error {code, message}`. A rejected request gets `error` and
no container is started.

**App to bridge** (stdin of the exec): `hello {v, secret}` (first frame), `to {conn, frame}` (relay
`frame` to a client), `close {conn}`, `shutdown`.

**Bridge to app** (stdout of the exec), every frame signed: `ready`, `req {conn, op, request|runId}`,
`cancel {conn}`, `gone {conn}`. Each carries `n` (0, 1, 2, ... strictly increasing) and
`mac` = HMAC-SHA256 (hex) of `JSON.stringify` of the frame without `mac`, keyed with the secret from
`hello`. `conn` ids are assigned by the bridge; a client cannot choose one.

A client that **started** a run and disconnects without `cancel` (its terminal was closed, it was
killed) **cancels** it, as closing a terminal stops its program: a server would otherwise live on
unseen and refuse the next one (`server-already-running`). Its output stays buffered (1 MiB per run,
RUN-008). A client that only followed a run (`attach`) leaves it going, and when the whole bridge
dies no client is reported gone: those runs keep going and `tpi-run attach` picks them up.

## Authorization, and what it does not give you (RUN-001)

RUN-001 was written for a network API where the student side would hold a secret. Here the caller is
the student's own terminal inside the container, so a secret on that side would be readable by
the student and prove nothing. The controls are therefore:

1. **No network path.** The socket lives on a tmpfs inside the container (`/run/tpi`, mode `0750`,
   `tpiagent:student`); the socket is `0660 tpiagent:student`. Other containers, other sessions and
   host processes have no route to it. Only code running with the student's group (the student
   terminal, which is the intended caller) can connect.
2. **The bridge is not the student.** It runs as `tpiagent` (uid 1001), so the student cannot read
   its memory or `/proc/<pid>/environ`, cannot ptrace it and cannot signal it (the container has no
   capabilities). The per-session secret exists only in its memory.
3. **Per-session secret on the app channel.** The app generates a random 256-bit secret for each
   bridge start and sends it on stdin (never argv, environment or a file). Frames from the bridge are
   signed and sequence-numbered; the app drops anything unsigned, signed with another session's
   secret, replayed or out of order. A bridge left over from a previous session cannot drive the
   current one.
4. **The app decides, the bridge relays.** The request model is validated app-side (RUN-002,
   RUN-003). A hostile student can write whatever bytes they like to the socket; the worst outcome is
   a run request that the app rejects or runs inside the hardened toolchain envelope.

Residual risk, stated plainly: anyone who can run code as the student can submit run requests;
that is by design. Anyone with Docker access on the host can `docker exec` into the container, read
everything and impersonate the bridge protocol (the host is the trust boundary, as for IDE-015). The
concurrency cap (2 runs), the per-run timeout for ordinary commands, and the memory/CPU/pids limits
bound what a student can consume. A declared-port server is session-scoped and remains alive until
the run is cancelled or the IDE session closes/submits.
