# Changelog

Formato basado en [Keep a Changelog](https://keepachangelog.com/es-ES/1.1.0/).

## [Unreleased]

## [1.2.0] - 2026-11-23

### Added
- Deadline-upload capability read from the IDE image: Desktop used to advertise it only with `TPI_DEADLINE_UPLOAD=1`, and never in the builds that run their locked platform images, so a published IDE image able to seal the workspace could not turn it on. The capability now belongs to the IDE image that will run: a locked build reads the labels the image lock records for the pinned image (the image is not on the host until the setup pulls it), a development build builds it from the checkout, and a container demo asks the local image. The lock records those labels from the published image (`tpi.ide.deadline-upload=1` on `tpi-ide` prod30-20261123-1; see `docs/release-images.md`). The deadline submission is wired whenever the runtime can push, and stays inert until the server advertises a window, which only happens for a session that negotiated the capability when it paired.

## [1.1.0] - 2026-11-23

### Added
- Robot skins: the student can wear a red, silver or gold robot (blue stays the free default). The overlay draws the robot with a closed palette per skin (metal finish for silver and gold, antenna and visor unchanged), and `tpi.assistant.robotSkin` (right click on the robot, Shift+F10 or the command palette) lists the skins the student owns. The IDE never sees the session token: the app asks Practical, which asks Roadmap and Market. `MOCK_ROBOT_SKINS` drives the mock server. See `docs/assistant-robot.md`.

- The robot wears out with the consultations that are left, and the chat shows a ring: when the teacher limits the consultations of a challenge, the robot (no number, only its state) goes from healthy (above 0.6 of the budget left), to tired (antenna bends and dims, drooping eyes), to worn (a spring pops and a screw comes loose), to almost dead (at 0.15 or less: sparks, smoke and a shiver) and switched off at 0 (crossed eyes, a grey body and a hanging arm). The chat header gets a ring that empties and goes from blue to amber (below 0.6) to red (below 0.25), with the consultations left in the middle and a tooltip "You have N of M queries left" on hover and keyboard focus. With no budget, or unlimited consultations, there is no ring and the robot never wears out. The texts say "consultations" (es/en/pt) instead of turns and steps, and the old "Turn 2/5 · 120 steps" line is gone (an unlimited budget shows "Queries made: N"). With `prefers-reduced-motion` the worn poses stay but nothing moves. See `docs/assistant-robot.md`.

- Guided IDE tutorial: when the exchange carries `ide_tutorial: true` (only the tutorial challenge), the IDE starts in a wizard. The overlay dims the page except for the part it explains and the robot points at it step by step (activity bar, explorer, editor, terminal, assistant, status bar), with two short missions, progress, and a sober mode (no robot) only when the student switched the robot off; there is no way to skip it, the challenge is the tutorial. Texts in es/en/pt. Without the flag nothing changes. The app sets `TPI_IDE_TUTORIAL=1` in the IDE container; `TPI_DEV_IDE_TUTORIAL=1` (outside production) forces it for testing. See `docs/ide-tutorial.md`.

- Assistant usage budget (consultations per challenge): when the teacher sets a limit, `tpi.assistant` shows how many consultations are left (a ring in the chat header, see the entry above; in Spanish, English and Portuguese; the steps are only a metric of the platform that the student never sees) read from the `X-AI-Budget-Turns-Used`, `-Turns-Max` and `-Steps-Used` headers of every assistant step and from the optional `ai_budget` object of the pairing answer (a missing turn maximum is unlimited). It warns once in the chat when few consultations are left (at most the larger of 5 and 10 % of the maximum), turns the question box into "No queries available (5/5)" when they are spent, and treats `403 ai-policy-denied` with `reason` `TURN_BUDGET` as a state instead of an error. An older backend (no headers, no `ai_budget`) and a challenge without budget behave as before; any other `reason` keeps the generic denial. See `agent/assistant-extension/README.md` and `docs/assistant-runner-protocol.md`.

- One integrated preview tab per frontend dev server, like backends: every `BROWSER_DEV_SERVER` component of a v2 stack that you start gets its own tab `preview:<alias>`, ordered IDE, API, frontends and then backends in composition order. Each has its own run, health monitor, gateway instance and close button (closing one stops only that component's frontend); the first dev server takes focus and a command without a tab acts on the selected preview. A single dev server behaves as before (one tab, same focus, close stops it). The Runner keeps one frontend run per component alias (a newer run of the same alias replaces the older one; another alias never does). Telemetry payloads are unchanged. See `docs/stack-v2-components.md`.

- One integrated preview tab per previewable backend, next to the IDE, the API tab and the frontend preview. Each backend preview has its own gateway, its own close button (the server keeps running; the frontend tab still stops its run) and one reload that acts on the selected preview; the tabs are keyboard reachable (Arrow, Home, End, Delete) and scroll horizontally when there are many.

- C#, JavaScript and TypeScript code completion in the IDE, after Java's. C#: the Roslyn language server of the C# extension by muhammad-sammy (MIT, Open VSX, pinned by version and sha256, debugger removed) with the .NET SDK and NuGet packages read straight from the session's C# toolchain image, mounted once, whole and read-only (new `imageMounts` of `ContainerSpec`, `--mount type=image`, only for the IDE container; Docker 28 or later in the engine and in the `docker` command line, otherwise the IDE starts without them); `dotnet` in the terminal stays the Runner shim, only the language server is pointed at the SDK, and it never restores, runs tests or downloads by itself. JavaScript/TypeScript: code-server's built-in support, offline (no automatic type acquisition); the new bundled `tpi.language-support` extension restarts the TypeScript server after every `npm install`, which it does not pick up on its own. The prefetch before the editor opens now covers every language (`dependency-prefetch.ts`: `mvn dependency:go-offline`, `npm ci --ignore-scripts`, `dotnet restore`; the toolchains are fetched in parallel, and no lifecycle script of the project runs outside the Runner), run where the project is (the shallowest folder of the workdir with a `pom.xml`, a `package-lock.json` or a solution/`.csproj`), not only at the workdir. The C# extensions are linked into the editor only when the SDK is mounted (an older `docker` command line does not know image mounts): otherwise they would try to download .NET and show errors. The IDE image grows about 400 MB (Java language support ~190 MB, C# ~170 MB, ICU ~37 MB): update `sizeBytes` in `images.lock.json` when the image is published. The bundled Java JRE is executable by the student, a documented residual risk like the mounted .NET SDK. A **Run** button in the editor title and F5/Ctrl+F5 run the file in the editor (or its tests) through the Runner, in a `TPI: Ejecutar` terminal of the extension; while it runs the button is **Stop** (also Shift+F5), and closing that terminal stops the run too; closing any terminal now stops the run it started (the app cancels a run whose `tpi-run` disconnected, an `attach` excepted), so a server no longer lives on unseen and blocks the next one with `server-already-running`, instead of looking for a debugger the IDE does not have (`run-target.mjs`; the C# offer to generate debug assets is off). A v1 toolchain whose workdir is a folder of the workspace (`/workspace/components/api`) mounts the volume at `/workspace` like a v2 component (`sharesWorkspaceVolume`, from develop) and runs inside that folder, so absolute paths written by the editor (`dotnet build ${workspaceFolder}/...`) mean the same in the toolchain. `toolchainFamily` now follows the `runner_profile` of a v2 component, so a C# component named `api` gets the .NET environment and extractors. The IDE terminal has an `ng` shim (`ng <args>` is `npx ng <args>` through the Runner, the project's Angular CLI), so `ng serve` works like `npx ng serve`, `--host 0.0.0.0` and preview included. See `images/ide/README.md`.

- Java code completion in the IDE, like VS Code's IntelliSense: classes, methods and signatures of the JDK, the project and its Maven libraries, from the Language Support for Java extension by Red Hat bundled in the IDE image (Open VSX, pinned by version and sha256, no marketplace at run time). The libraries come from a per-session volume `tpi-m2-<sessionId>` that Maven toolchains now use as their local repository (so a later run does not download everything again) and that the IDE mounts read-only. The app fills it before the editor opens: right after the IDE starts it runs `mvn dependency:go-offline` per Maven toolchain (dependencies and build plugins; it loads the build extensions and plugins of the `pom.xml`, in the toolchain container, and is not a run of the student) and the setup waits for it, at most 3 minutes; without network the session starts anyway. The language server works offline, writes nothing into the workspace (no autobuild, no project metadata), sends no telemetry, stays off the egress proxy (its own Gradle and JDK-docs lookups would otherwise be reported as `EGRESS_BLOCKED`) and has a bounded heap (`-Xmx768m`, set in the remote settings, the only ones a remote window reads for it). Workspace trust is off in the IDE: in restricted mode the extension offers no completion. See `images/ide/README.md`.

- The IDE assistant `tpi.assistant` no longer resends whole files in every step: a per-session read cache answers a re-read of an unchanged file for a range the model already has with a short note (`unchanged since your earlier read in this conversation (<n> lines, sha256 <8 hex>); …`), always after hashing the file on disk, and drops the entry when an edit is applied (not when the student rejects it), when a file is saved or when the hash changes (cleared with a new chat, or another session or policy reported by a poll that reached the app); `read_file`, `list_dir` and `search` results that are superseded (read again later, file changed) become one-line stubs between the steps of a turn, and also the ones older than the last two turns before each turn, keeping every message and the `tool_call_id` pairing (ids made unique in the conversation); `read_file` returns at most 32 KiB, cut on a line boundary with a note saying how to ask for the rest; and the system prompt and tool definitions are frozen so the request prefix stays byte-stable for provider prompt caches. Local caps per attempt policy: `ASSISTED` 8 steps, `AGENT` 12, both with 8 tool calls per step; a turn the server stops at its own cap (`TURN_CAP`) is shown as "ask a new question to continue". The wire to Practical is unchanged. On the 3-turn test fixture the characters sent drop by 51 %. A phase 2 (non-streaming) step now waits 90 s instead of 60 s, in the app and in the extension, the longest llm lets an Agent step run; a stream keeps its 5-minute cap. See `agent/assistant-extension/README.md`.

- The IDE assistant `tpi.assistant` applies the local caps of the attempt policy: `ASSISTED` 8 steps and 8 tool calls per step, `AGENT` 20 steps and 12 tool calls per step (matching practical's per-turn and llm's per-step caps), and a turn the server stops at its cap (`params.reason = TURN_CAP`) tells the student to ask a new question instead of showing a policy denial.

- Levelled AI assistance (tema 05): the exchange carries a four-value `ai_policy` (`NONE < SOCRATIC_TUTOR < ASSISTED < AGENT`, unknown reads as `NONE`) and `attempt_mode` (`PRACTICE` by default); the app sends `X-Assessment-Contract: 1.1`. The policy decides the AI surface of the IDE (`isTutorPolicyEnabled` for the tutor, `agent/assistant-extension/policy.mjs` for the assistant); the tutor panel shows the policy and the mode and has a "next hint" button. The IDE client of `ASSISTED` and `AGENT` is the own extension `tpi.assistant` (Copilot cannot be seeded with its secret key per session, see `docs/ide-copilot.md`): it talks to the new `ai` frame of the Runner socket (`docs/assistant-runner-protocol.md`), the main process (`AiAssistantController`, `createHttpAiAssistant`) refuses `NONE` and `SOCRATIC_TUTOR` locally, adds the session token and calls `POST …/ai/completions` (one answer in phase 2, incremental `ai-delta` / `ai-end` with cancel in phase 3). Under consent version 6 (`consent-6.es.md`, the first text that names the assistant requests and answers, the proposed edits with paths, patch hashes, line fingerprints and their resolution, the hashes of the IDE AI settings and who launched a run; version 5 does not disclose them, so a session paired under it records none) the agent records `IDE_AI_SETTINGS_CHANGED`, `AGENT_EDIT_PROPOSED`, `AGENT_EDIT_RESOLVED`, `AGENT_EDIT_REVERTED`, and `RUN_STARTED` carries `launchedBy`. A dev stub of the endpoint lives in `apps/desktop/scripts/ai-completions-stub.ts`.

- Levelled AI assistance, hardening after review: the agent tools judge every path by its real location (a new file under a linked directory, a dangling link) and `search` never follows a symbolic link; `run_in_terminal` only runs known `tpi-run` tasks (Maven goals, `npm test|start|install|ci|run <script>`, `dotnet build|test|run|restore|clean`) and the app applies the same rule to every run marked `launchedBy: AGENT`, so `tpi-run node -- cat .env` is refused; an accepted edit is written as ranges after re-reading the document and is refused when it has unsaved changes or is no longer the reviewed text, the review times out after 10 minutes and `AGENT_EDIT_RESOLVED` is always emitted; `AGENT_EDIT_REVERTED` is recorded only for lines of an accepted edit that the student removed (a proposal, a rejected edit and the assistant's own write never count); the AI settings watcher reads each file on its own and marks an unreadable one (`unreadable: true`); phase 2 answers are read up to the bridge limit, a cancel aborts the HTTP call in both phases, `stream: true` needs `turn_id`, `tool_choice` and `max_tokens` are validated, a stream ends on its `end` event and the SSE parser counts UTF-8 bytes with a budget per stream; the Git proxy paths send `ASSESSMENT_CONTRACT_VERSION`; `tpi.assistant` declares limited support for untrusted workspaces (Ask only). See `agent/assistant-extension/README.md` and `docs/assistant-runner-protocol.md`.

- Readiness signal before the activation: when the setup reaches the activation wait (images pulled and workspace prepared), the app sends `POST …/assessment/sessions/{id}/ready` (assessment session token, no body, `204`, idempotent; new `sessionReadyPath` and `SessionLifecycleApi.ready`) before the first status read and on every poll until the server takes it; a new wait or a new session sends it again. With the readiness signal required on the backend (`app.assessment.activation.require-desktop-ready` of Practical), the attempt only activates after it, so the academic clock starts right before the clone instead of during the image download. A network error, a 5xx, a 429 or a timeout only retries on the next poll and never aborts the wait; an older backend without the route (`404 route-not-found`) or a definitive refusal stops the signal and the wait goes on as before. The heartbeat is unchanged. See `docs/container-mode.md`.

- Attempt countdown in the editor window (DSK-006): the bar of the editor shows the time left on the attempt (`H:MM:SS`, every second) at its right edge, where it stays fixed while the language notice, the preview controls or a warning come and go. The deadline is the activation's (the academic clock starts at activation) or, for a peer without activation, the exchange's `attempt_deadline`; without either the countdown is hidden. The main process sends the time left measured against the server clock (`SessionController.serverNowMs`, new `remainingMs` of the shell snapshot) and the shell counts it down with the monotonic clock, so moving the PC clock does not change it; it never pauses or extends the attempt. At 15 and 5 minutes the countdown turns amber and red, and a warning next to it, in the same colour, says "Quedan {m} minutos. Hacé commit de tus cambios." with a "Entendido" button (each mark warns once; a dismissed warning comes back only at the next mark); at the deadline the countdown reads "Tiempo agotado" and the warning goes away. In a window narrower than 480 px the countdown drops its "Tiempo restante" label and keeps the time. An eye button inside the countdown hides and shows the time, like the one of a password field; the main process keeps the choice for the whole run (`hide-countdown` / `show-countdown` shell commands, `countdownHidden` of the snapshot), so reopening the editor keeps it, and the warnings still show while the time is hidden. The warnings show whether or not there are unpushed commits: the app has no unpushed-commit signal yet. The browser mode (`TPI_UI=web`) has no editor bar and shows no countdown.

- Preview console log: under consent version 5 the preview also reports `BROWSER_CONSOLE_LOG`, a bounded batch (at most 20 distinct entries per 10 s window, a `dropped` counter for the rest) of the messages the page writes to its console, with level, first line cut to 300 characters, repetitions, script path and line; hot reload noise is ignored and secrets are redacted by the agent. What is typed in the developer tools is still not recorded. Consent text 5 ships as a pinned draft (`consent-5.es.md`) and is not offered until the backend makes it current. See `docs/preview-telemetry.md`.

- Assistant chat redesign (tema 05): the chat of `tpi.assistant` groups the read-only tool calls under one collapsible block with the line range and a short count of each step, renders a safe subset of markdown, and reviews a proposed edit in a card in the chat (one switch per change, Apply / Reject all / Open in editor, a collapsed result line) instead of the editor diff plus modal, which stays as the fallback when the chat is not visible. The card reports an edit as applied only after the write happened and says why when it did not (unsaved changes, file changed, review timed out); hiding the chat view keeps the card pending instead of rejecting the edit. See `agent/assistant-extension/README.md`.

- Assistant agent capabilities (tema 05): the Agent of `tpi.assistant` sees the project in one step (`list_dir` with `depth` 2-4, and a project map of depth 8 in the system prompt of every Agent turn), is asked to group independent calls in one step, runs a project in a subfolder (`run_in_terminal` `cwd`, `mvn` / `npm` accepted as aliases), refuses with a hint a toolchain the folder is not (`wrong-toolchain`), and starts servers (`spring-boot:run`, `npm start`, `npm run serve|dev`, `dotnet run`) in the background without blocking the turn, each in a VS Code terminal of its own that stops it when closed. Every turn ends with a visible message: at the step cap, after a lookup loop or after an empty answer one more tool-less step asks for a summary, or the extension words one itself, and the chat shows "Turn closed: used 12 of 12 steps. There is work pending." with a **Continue** button (or "Done · used N of 12 steps."). The chat shows the active editor file (path, line, unsaved state) in a context bar and attaches it to the message, removable; the review card warns, without blocking, when a change adds an internet URL. No server, policy or sandbox limit changes. See `agent/assistant-extension/README.md`.

- Backend URLs for a frontend dev server: a `RUN` of a v2 `FRONTEND` / `BROWSER_DEV_SERVER` component (student or AI agent) gets `TPI_SERVICE_<ID>_URL=http://<alias>:<container_port>` for every `HTTP_SERVICE` component and `TPI_API_TARGET` for the backend it depends on (or the only one), computed from the session stack, so templates never hardcode a host (`componentRunEnvOf`, new optional `env` of `ToolchainRunSpec`, Docker executor only; platform variables always win). No wire change. See `docs/stack-v2-components.md`.

### Changed
- The IDE assistant `tpi.assistant` no longer caps the steps of a turn (it stopped `ASSISTED` turns at 8 steps and `AGENT` turns at 12): a turn ends when the model answers, the student stops it, a loop guard closes it (identical lookups, refused steps, empty lookups, the focus on the edit tools) or the server ends it at its token or time cap per turn (`TURN_CAP`). Steps are still counted and shown as a plain number ("Done · used 31 steps."); the `closing` event no longer carries `maxSteps` and the `step-cap` outcome is gone. The 8 tool calls per step and the turns budget per attempt (`max_turns`) do not change.

- Dynamic WSL memory instead of the fixed 5 GB standard (replaces #173): the engine memory check (`engine-memory`, host and container flavours) fails only below 2 GB (`MIN_ENGINE_MEMORY_BYTES`, the app cannot start the assessment), warns between 2 and 4 GB (`RECOMMENDED_ENGINE_MEMORY_BYTES`; the student can go on and is told what to close to free memory) and passes above, with no upper bound; both keep the 0.93 reporting margin. The `engine-memory-cap` check is removed (the app does not know the computer's RAM, so it cannot know the ceiling the launch script writes, `min(6 GB, RAM - 2 GB)`), with its `vmMemory` probe and its es/en/pt texts. No remediation asks for `memory=5GB` any more (the manual fix says `memory=4GB`, Colima `--memory 4`). New optional `memoryReservationMb` of the container limits (`--memory-reservation=<n>m`, never above `memoryMb`): the IDE container reserves 768 MB with a 3 GB cap (was 1.5 GB) and the app container is run with `--memory-reservation=512m --memory=2g --memory-swap=2g` (was 1536m); gateways, egress proxies and the student's toolchains keep their hard caps. The ceiling, the active cache release by the `run.ps1` watcher and its known gap (no release when the app is started without the course command) are documented in "Memoria de WSL" of `docs/container-mode.md`. The desktop image must be released before the launch script that writes the new ceiling.

- Toolchain runs size their runtime memory explicitly: Maven runs set `JAVA_TOOL_OPTIONS=-XX:MaxRAMPercentage=25 -XX:+UseSerialGC` (every JVM of the run, including the application `spring-boot:run` forks; each JVM prints one `Picked up JAVA_TOOL_OPTIONS` line), Node runs set `NODE_OPTIONS=--max-old-space-size` to half the container limit (at most 768 MB) and .NET runs use workstation GC (`DOTNET_gcServer=0`). A variable of the same name declared by the stack wins. The IDE, the SQL runner and the microVM mode are unchanged.

- The app container (`tpi-desktop`) gets the smaller limits of the standard WSL VM: `--memory=1536m` with `--memory-swap=1536m` (no swap beyond the limit), `--shm-size=64m` (Docker's default, kept explicit) and a 256m `/tmp`. The entrypoint passes `--disable-dev-shm-usage`, so Chromium keeps its shared memory in `/tmp`; the peak measured with the editor and a preview open was 1060 MB of cgroup memory (595 MB anon). The app never reads its own limits: the flags come from the command the course page renders, and `APP_CONTAINER_HARDENING` mirrors it.

- The IDE container fits in 1.5 GB: `memoryMb: 1536` (was 2048), the Java language server runs with `-Xmx512m` (was 768m) and the TypeScript server is capped at 512 MB (was 1 GiB). Its tmpfs sizes are unchanged (they count against the limit) and the telemetry agent keeps 160 MB for its 128 MiB push snapshot. The bundled settings (`images/ide`) change: the IDE image must be rebuilt and re-locked in the release.

- The editor, API and preview gateways and both egress proxies (toolchain `tpi-egress-*` and IDE `tpi-egide-*`) go from 128 MB to 96 MB (`GATEWAY_MEMORY_MB`, `EGRESS_PROXY_MEMORY_MB`). Forwarders, the Git relay and the one-shot init containers stay at 64 MB. Measured sidecars use 12-71 MB of cgroup memory, most of it reclaimable page cache.

### Fixed
- The IDE assistant `tpi.assistant` no longer shows a tool call that the model wrote as text (DeepSeek DSML, `<｜tool▁calls▁begin｜>` or Qwen/Hermes `<tool_call>`) as if it were the answer, with the patch never applied. The loop holds that markup back while streaming, asks the same step once more (new `step_id`, same `turn_id`) and, if it leaks again, closes the turn with a localized notice (es, en, pt-br: "The model's reply came back malformed and was not applied. Try again.") keeping only the prose; the chat page strips the markup too and the output channel logs the route and outcome.

- `engine-memory-cap` no longer blocks a WSL VM bigger than the 5 GB / 2 GB standard: with at least the standard memory and swap it is a warning (the assessment fits; the VM only keeps more memory than it should) and the app goes on. It still fails below the standard and when the numbers cannot be read. A student who started the app without the course page command (a direct `docker run`, or WSL running from before) was kept out with plenty of memory.

- `engine-memory-cap` no longer fails on an engine that has no `.wslconfig` when `/proc/meminfo` cannot be read or parsed: the kernel release is decided first, so a native Linux, macOS or Hyper-V kernel is "Does not apply" even without the numbers (only a WSL 2 kernel, or an unreadable kernel release, fails closed), and the shared `WSL_KERNEL` classifier also recognises the early WSL 2 kernels (`4.19.128-microsoft-standard`) without matching the WSL 1 kernel (`4.4.0-19041-Microsoft`). The README, the configuration reference and the engine threshold comments now state the real 5 GiB floor with the 0.93 reporting margin instead of 6 GiB and 0.9.

- The IDE assistant `tpi.assistant` no longer leaves the Agent waiting on "Proposing a change" when the review card never reaches the chat (seen 2026-11-16 after an editor restart: three proposals, no card, no dialog, until the student stopped the turn). The chat page now confirms every card it draws (`review-shown`); a card that is not confirmed within 8 s is taken back (`review-moved`, a late card collapses to "The review opened in an editor dialog") and the editor diff plus dialog takes the review. The card is tried whenever there is a chat view, also one VS Code reports as hidden, since that report was wrong after the restart; a really hidden chat gets the dialog after the 8 s. Each review now leaves its way in **Output > TPI Assistant** (card or dialog and why, whether VS Code called the chat visible, when the card was shown, what was accepted), never code. See `agent/assistant-extension/README.md`.

- A v2 stack with two or more previewable backends no longer fails setup with `validate/stack-invalid` ("only one port can be the preview"): each server component (`HTTP_SERVICE` or `BROWSER_DEV_SERVER`) may flag one preview port, and a second flagged port of the same component is still rejected.

- Starting a second server in the same container-mode session (for example the API after the frontend) no longer fails with "endpoint with name tpi-desktop already exists in network tpi-svcp-<session>": joining the app container to a session network is idempotent (it checks membership first, and treats Docker's "endpoint already exists" as joined only when the container really is on that network), and the app container leaves the session forwarder network only when the last server run that needs it is released, not when the first one ends.

- A session whose attempt was already submitted is no longer resumed when the app opens again: the backend may keep such a session alive, so the stored one used to come back as active and the setup tried to prepare the environment of a closed attempt. After a submit that closed the attempt (`mode: MANUAL` or `alreadyFrozen`, the same condition as the cut-off of the environment) the session id is remembered in `<userData>/submitted-sessions.json` (last 20, atomic write, no secrets). At launch the stored session is checked against that index BEFORE it is restored or renewed, so the state never goes `active` and no token rotation is spent on it; it is unlinked locally and the student sees a notice and pairs with the new code. A failure to write the mark never blocks the submit; if the app dies between the server's answer and the mark the session is not remembered, and pressing Submit again (idempotent, `alreadyFrozen`) writes it.

- The API tab gateway is reachable on Linux: the app container is now allowed to join the `tpi-edg-api-gateway-<session>` network (role `api-gateway-network`), as it already could for the editor and preview gateways. Before, the join was denied ("The app container may join only the editor gateway or forwarder network of its session"), the relay fell back to `host.docker.internal:<port>`, and that address cannot reach a port Docker publishes only on `127.0.0.1` (DSK-011), so every connection failed with `Relay to host.docker.internal:<port> failed: ECONNREFUSED` when the servers started.

- "Iniciar los servidores" works for the server components of a v2 composition (they failed with "falta el puerto publicado o el verificador" and the run was cancelled with exit 137). A toolchain container only joins `--internal` networks, where Docker silently skips `--publish`, so the declared (or `host_publication: AUTO`) port was never published and the readiness could not be checked. The ports of a server run are now published, on `127.0.0.1`, by app-owned TCP forwarders (the mechanism the declared services already used: new `ServiceSupervisorPort.publishToolchainPorts`, role `toolchain-forwarder`) that join the session internal network and the forwarder network, point to the literal address of the toolchain container and are removed when the run ends. A forwarder that does not stay running, a taken host port or a container without an address fails the run with the reason.

- A delivery never includes generated output even when the challenge repo has no `.gitignore` (or an incomplete one): when the workspace is prepared and before every submit/sync, Desktop writes the default directory excludes (`node_modules/`, `.angular/`, `dist/`, `bin/`, `obj/`, `target/`, `TestResults/`, `.vs/`) to the local `.git/info/exclude` without duplicating lines (resolving the gitdir when `.git` is a gitfile), and removes those folders from the index only (`git rm -r --cached`), leaving the files on disk. This unblocks attempts that had `node_modules` staged by an earlier sync: `git add -A` no longer re-adds them and the throw-away index used to measure the tree is cleaned too (HEAD could still carry them). Only directory pathspecs are used, so a legitimate file such as `src/dist-utils.ts` is never excluded. The 500 files / 5 MiB bound is evaluated after these exclusions, and when it is still exceeded the student text names the largest folders that would be included (`WorkingTreeCommitOutcome.largestFolders`).

- A push whose answer was lost no longer reports "your work was not submitted" when the commit did arrive (finding B-037: GitHub answered 500 and a 38 s push was cut with a 502 while the commit was already in the repository). When `git push` does not confirm, the agent reads the delivery branch of the remote with `git ls-remote` (same restrictions as the push, but without the single-use submit id, which the IDE's Git control sidecar only lets a receive-pack carry, and with a 15 s limit instead of the push's 120 s) and, if its tip is exactly the commit it pushed, answers `up-to-date`. Any doubt (read refused, other commit, not a single full sha) keeps it `unconfirmed`, so a stale delivery is never accepted.

- A new link or typed code is no longer refused as "ya hay una sesión activa" when the stored session already ended on the server after the app started (submitted and past its grace, revoked or expired; findings B-027 and B-032). The app checks the stored session with a renewal first, as it does at start, discards it if it ended and then pairs the new code at once; a renewal that fails for now (offline) keeps the refusal, announced once the check answers. A confirmation by the server is reused for 30 s and shared by concurrent arrivals, so a code typed right after the check at start does not rotate the token twice.

- Tutor after a submit: the cut-off of the tutor was a flag of the whole process, so once an attempt was submitted no later attempt in the same container could use the tutor (the panel said "El tutor no está disponible") until the container was recreated. The submitted state is now tied to the session that submitted (`createTutorSessionSync`), and the next session that pairs gets its own tutor.

- The IDE shims work in a v2 composition, where each toolchain alias is a component id: `mvn`, `npm`/`npx` and `dotnet` resolve to the only declared component whose runner profile is that alias (a declared alias still wins, and two components of the same profile reject with `unknown-alias` naming both, later narrowed by the working-directory rule below), the run carries the component alias, and a request from `/workspace` starts in the component's folder instead of being refused. v1 stacks keep exact matching; the request model, the wire contract and the IDE image are unchanged. See `docs/stack-v2-components.md`.

- The IDE shims now work in a challenge with two components of the same runner profile (two frontends): when `npm`, `npx`, `mvn` or `dotnet` is not a declared alias and two or more components run that profile, the run goes to the component whose folder holds the working directory (`npm ci` from `/workspace/web` runs in `angular-frontend`, from `/workspace/frontend/src` in `web`; paths compare on a `/` boundary, so `/workspace/web` never matches `/workspace/webapp`). From a folder that belongs to none of them, the workspace root included, the request is still rejected with `unknown-alias`, now naming every candidate with its folder (`run it inside the folder of one of web (/workspace/frontend), angular-frontend (/workspace/web)`) instead of asking for an alias the shim cannot send. Declared aliases, a single candidate, v1 stacks and the start-servers button are unchanged. See `docs/stack-v2-components.md`.

## [1.0.0] - 2026-11-02

### Added
- Tutor material selector in the IDE: the tutor panel lists the course material of the attempt (its unit and the previous ones) as a collapsible list of checkboxes, so the student chooses which material the tutor answers from. The app reads it with `GET …/assessment/sessions/{id}/ai/materials` (new `AiTutorPort.listMaterials`; loaded in the background when the chat opens, never delays a question, and a failed or empty list hides the selector) and sends the choice as `document_ids` in every message (new `TutorRequest.documentIds`; a retry keeps the original selection). The choice is part of the presentation state (`materials`, `selectedMaterialIds`) and the panel changes it with the new `select` action, which the controller validates (at most 100 ids of at most 128 characters; ids that were not listed are dropped). A `422` from the platform is the new `invalid-selection` failure: the question leaves the chat and stays in the box. Needs the backend route `GET …/ai/materials`. See `agent/tutor-extension/README.md`.

### Fixed
- Maven Runner inference now classifies `mvn spring-boot:run` as `RUN`, including shorthand, options and combined build goals. An exact `test` argument still takes precedence as `TEST`; ordinary Maven builds and explicit wrapper passthrough inference are unchanged.

### Added
- Language selector: the student flow (header, the five steps, the technical drawer, the "Remove app data" screen and the SQL exercise screen) can be read in Spanish, English or Portuguese. An `ES | EN | PT` control in the header switches it at once, without a restart or losing the step, and the choice is kept in the window's own storage (`tpi.locale`) and restored before the first screen is drawn; Spanish stays the default and the fallback when nothing valid is saved or storage is blocked. The renderer catalog is now `i18n/es.ts` (source of the keys) plus `i18n/en.ts` and `i18n/pt.ts`, typed so that a missing key is a compile error, and `t`/`tn` read the current language on every call (`i18n/index.ts`), so the fixed texts of `index.html` are written from the catalog (`language.ts`) and the few texts that were evaluated at import are now functions. The SQL screen follows the language while it is open: labels, the open tab, an open delivery confirmation or conflict card and the last result are written again, and the editor text and the unsaved state are untouched. The renderer reports the language to the main process (`app:set-locale`, `window.tpi.app.setLocale`, validated against `es|en|pt`), and the IDE follows it: the IDE image bundles the Spanish and Portuguese-Brazil VS Code language packs (Open VSX `MS-CEINTL`, pinned by version and sha256), `images/ide/langpacks.mjs` registers them in `languagepacks.json` on every start, and the entrypoint writes `User/argv.json` from `TPI_IDE_LANGUAGE`, which code-server re-reads on every page load. A language change in a running IDE runs `langpacks.mjs --set-language` inside the container as the student (no restart); the editor window then offers "Reload the editor" instead of reloading by itself, so no unsaved work is lost. The editor window's own labels, the tutor panel (catalog chosen by `vscode.env.language`, failure texts keyed by code) and the command titles of both bundled extensions (`package.nls.*.json`) are translated too. This changes `images/ide`: a release needs the IDE image rebuilt, published and its digest locked again (`docs/release-images.md`); the dev flow rebuilds `tpi-ide:dev` by itself. The finished sentences that `packages/core` and the main process build (check remediations, session, pairing, setup, submit and supervision messages, data removal, the editor window errors, the SQL environment step text) are in `packages/core/src/messages/{es,en,pt}.ts` and read through `m(key, params)`; the main process sets their language (`setMessageLocale`) and the renderer asks for the session, setup and IDE state again after a change, and runs the checks again when their result is on screen. The Spanish text is byte-identical, so the existing tests are unchanged. Module-level constants that held such text are now functions or getters. What stays on screen after a language change follows it too: the one-off notices of the flow (the consent was declined, a failed copy or link) are kept as functions and written again on every draw; a pairing failure (an expired code, no connection...) writes its text each time it is read, and the main process sends the renderer a plain copy in the current language; a submit failure keeps only its reason, which the renderer words with `describeSubmitFailure(reason, locale)` from the core catalog (the renderer's own copy of the "could not confirm" text is gone). The editor window's "Reload the editor" offer shows only while the IDE is set to a language other than the one its page loaded in, so going back to that language before reloading takes it away, and closing the preview no longer hides it. The IDE keeps the latest choice: a change made while it is starting, stopped or recovering is applied to the new container before its page opens (the container reports the language it was created with in `IdeHandle.language`), changes run one at a time so quick clicks cannot finish out of order, the editor window is told the language that was applied, and a failed change is tried again on the next change, start or opening. A change can never hold the IDE: the helper runs under `/usr/bin/timeout -k 2 10` inside the container and the app gives up after 15 s, and `langpacks.mjs` writes `argv.json` to a temporary file and renames it, so a killed helper never leaves it cut. The IDE image build fails when a language pack fails to download, verify or unpack, and checks that both packs are there. The texts still evaluated once now follow a change too: the setup step badges, the removal rejection reasons, the unsupported-engine setup failure, the key-generation and unexpected-exchange pairing failures, the setup notices, the SQL environment step line and the engine check details (`(compatible)`, `Linux containers`, `unknown`); the SQL status line keeps its latest notice over an older result, and the "Remove app data" screen words its inventory, result and confirmation fields again without losing the ticks or the typed text. See `docs/i18n.md`. Professor mode stays English.
- The code editor of the SQL screen (Monaco) opens in the language the app was opened in: Spanish when the app is in Spanish, English when it is in English or Portuguese (Monaco 0.57 ships a complete Spanish message table and an empty Portuguese one). It cannot follow a change made while it is open, because Monaco reads its table when it loads, so an `i` icon next to the language selector explains it (the SQL editor has no Portuguese and a language change needs a restart). The icon is a plain circle with an `i` that looks the same whatever the app language: violet in Arcade (light or dark), slate in Sober dark and teal in Sober light. `monaco-nls.ts` loads Monaco's own Spanish table first and `monaco-language.ts` keeps or drops it; no translation is written or maintained here. See `docs/i18n.md`.
- The `i` icon next to the language selector is shown only while the SQL screen has its code editor open, since the note is about that editor and a student working in the Java IDE has no use for it.
- The menu bar of the window (File, Edit, View, Window) follows the language of the app. It keeps the items and roles of Electron's default menu; the names come from `appMenu.*` in the core catalog and `app-menu.ts` builds the menu again on every language change.
- Insertion telemetry: a large block of text that enters a file without the keyboard paste the editor capture records (drag and drop, a context menu paste, a command) is reported as `EDITOR_INSERTION` (source `AGENT`): the file, the size, a SHA-256 of the sanitized text computed exactly like the paste fingerprint, and the reason `NO_KEYBOARD_PASTE`. The text never leaves the machine and the backend rejects a payload that carries it. A permanent change listener in the IDE extension feeds a pure detector (`insertion-detector.ts`) that reports a change only when it adds at least 100 code points to a file being edited, and never for undo and redo, a reload from disk or Git, documents that are not files, formatting, autocomplete and snippets, or the paste the shortcut capture already records. Reported only for a session whose accepted consent is version 4 or later (`consentCoversInsertion`): the host reads the stored `consentVersion` and tells the agent at bootstrap. The bundled consent text is now version 4, a verbatim copy of the backend `4.es.md` (it adds the insertions, the device fingerprint and the comparison between the students of one challenge and course, with the five-year retention wording unchanged); `consent-2.es.md` and `consent-3.es.md` are unchanged and the mock server publishes version `4`. The backend must catalog `EDITOR_INSERTION` first: one unknown event rejects the whole batch. See `docs/insertion-telemetry.md`.
- Preview telemetry: the integrated preview that shows the student's running web application now reports, through the telemetry agent, its creation and removal (`PREVIEW_WINDOW_OPENED`/`_CLOSED`), the browser developer tools (`DEVTOOLS_OPENED`/`_CLOSED`), a console error summary (`BROWSER_CONSOLE_SUMMARY`: counts plus at most five shortened errors) and every request, navigation or popup it refused (`EGRESS_BLOCKED` with `origin=PREVIEW`, aggregated per destination, no URL path or query). All are sourced `APP`; no page content or request body is reported. The run events of a declared-port dev server carry the optional `serverPort`. Reported only for a session whose accepted consent is version 3 or later (the pairing now stores `consentVersion` with the session). The bundled consent text is now version 3, a verbatim copy of the backend `3.es.md`; `consent-2.es.md` is unchanged. See `docs/preview-telemetry.md`.

### Changed
- Development: the renderer reads the workspace packages (`@tpi/core`, `@tpi/contracts`, `@tpi/agent`) from source through the same alias as main and preload (`electron.vite.config.ts`), instead of `packages/core/dist`, which only `npm run build` refreshes. An old `dist` went unnoticed while the renderer imported only types and long-standing values; a newer export left the window blank.
- Composition startup now submits independent servers concurrently and gates each dependent only on its own server dependencies, without a global readiness barrier. Reports retain stable topological order; abort and stop wait for every created run to finish, including already-ready servers. v1 execution and the CONSOLE dependency exception are unchanged.
- Submit now saves the whole working directory before it pushes: after the telemetry flush and before the push, the app runs `git add -A` and records one commit (`chore: automatic submission snapshot`, fixed non-personal identity) on top of the student's HEAD, so uncommitted work is no longer silently dropped. The step runs in the IDE container as the student (the telemetry agent user cannot write `/workspace`), with the student's `.git` treated as untrusted: pinned git dir and work tree (a `.git` that is a gitfile or symlink to elsewhere fails), `core.hooksPath=/dev/null`, `core.fsmonitor=false`, no signing, empty environment, no global or system config, and the measured tree is the committed tree (`commit-tree` plus a compare-and-swap `update-ref`). Nothing is deleted or ignored beyond the student's own `.gitignore`. A tree beyond the Sandbox bounds (500 files or 5 MiB) stops the submit BEFORE pushing with `too-large` (the index is restored); any other failure is the new `commit-failed` reason. A clean tree continues. The Submit copy no longer tells the student to run `git add -A && git commit` (the copy-command button is gone). New core port: `SubmitDeps.commitWorkingTree`.
- Tutor webview: neutral Spanish throughout (`lang="es"`, panel and status bar labels, transport errors and the tutor failure messages), role-based chat bubbles with a tutor avatar, a header with subtitle, a typing indicator, auto-scroll, `aria-live` log, reduced-motion support and theme-aware colors. Enter sends, Shift+Enter inserts a newline, IME composition never sends.

### Added
- Stack v2 (`schema_version` 2) with components that carry a persisted role: `runner_profile` (`maven`, `node`, `dotnet`), `component {function, mode}` per toolchain and an optional `preview` flag per port. Desktop runs a `RUN` as a server by that mode, starts a component in its own folder of the shared workspace (the volume is mounted at `/workspace`; `cwd` outside the component folder is refused), and previews the flagged port or the only browser dev server. v2 is strict: unknown keys are rejected, not dropped. It accepts three optional orchestration fields: `readiness` (a TCP connect or an HTTP GET 2xx on the loopback port, with a deadline), `depends_on` (`[{component_id}]`, acyclic, servers only) and `host_publication: AUTO` (the engine allocates the host port and Desktop reads it back). A `RUN` with dependencies is refused unless each is running, then waits until each is ready. The Edge preview is unchanged. A v1 stack is parsed, hashed and run exactly as before, and Desktop still does not announce `supported_stack_versions`. A composition caller (`createCompositionRunner`, `startComposition` on the session provider) starts the server components in dependency order with caller-supplied commands, waits for readiness, reports ports, internal endpoints and the Edge preview, and reports failures per component (`failed`/`skipped`/`cancelled`) while unrelated components keep going. See `docs/stack-v2-components.md`.
- Stack v2 `depends_on` accepts the form Practical persists: `kind` `START_AFTER` (any other component) or `HTTP_API` (an `HTTP_SERVICE` target, with a required `proxy_prefix` `/[a-z][a-z0-9-]{0,30}` unique per component), unique per target and kind; the kind-less form keeps its meaning. A run waits once per server target; a `START_AFTER` on a `CONSOLE` component holds nothing back. A v2 server without `readiness` is no longer ready because its container runs: its port must accept a TCP connect within 300 s (v1 unchanged). The composition refuses a concurrent start (`in-progress`) and a non-token `signal`, and gains `stop()` (session `stopCurrentComposition`, IPC `runner:stop-composition`, `window.tpi.runner.stopComposition()`), which aborts a start in flight and stops the runs it left up; stopping the IDE stops the composition first. `proxy_prefix` is not yet wired into the dev server.
- Tutor welcome message: when the chat opens, Electron main calls the new `AiTutorPort.openConversation` once per session (`POST .../ai/conversation`, empty body, idempotent; response `{conversation_id?, welcome_message?}`) and seeds the welcome as the first tutor message, stored in the in-memory conversation so it is never duplicated on reopen or webview reload. Any failure of that call is swallowed (warn log) and the chat works without a welcome.
- Standalone C#/.NET toolchain: explicit dotnet family, isolated IDE command shim, VSTest summaries and compiler/restore classification, offline SDK image recipe with locked MSTest dependencies, and integration/release instructions. Unknown toolchains no longer inherit Maven extractors. Activation still requires published images and staging validation.
- Secure preview loopback gateway (HU24-C / Taiga #12090): a second hardened `images/editor-gateway` instance serves the student's preview window. It reuses the same security policy (`Host`/`Origin` validation, `CONNECT`/`upgrade` rejection), hardening (read-only, `cap-drop=ALL`, `no-new-privileges`, 0.5 CPU, 128 MB, 64 PIDs, digest pinning), and `127.0.0.1` port publication, but with its own upstream (the declared preview server port), bridge network, and relay. `withLoopbackRelay` now manages a role-scoped map (`editor-gateway` | `preview-gateway`) for simultaneous, independent relays and cleanup. Verified by unit tests (invalid Host 421, invalid Origin 403, duplicate Host, CONNECT, non-WebSocket upgrade, simultaneous relays, independent/full cleanup) and integration test (skips cleanly without Docker/image).
- Preview window and hostile testing (HU24-D-T01/T02 / Taiga #12095): isolated Electron preview window with four main-process-owned states (`unavailable`, `starting`, `ready`, `error`) and typed IPC (`preview:open`, `preview:close`, `preview:status`, `preview:status-changed`). The preview gateway enforces the same security policy as the editor gateway (`Host`/`Origin` validation, `CONNECT`/`upgrade` rejection, target validation, header stripping). The Electron preview window isolates the student's preview with sandbox, no preload, no Node, unique in-memory partition, all permissions denied, exact-origin request/navigation guards (`data:`, `blob:`, `about:`, `devtools:` rejected), popups/webviews/cross-origin denied, fixed title, storage cleared on close. Hostile integration test (`docker-editor-gateway.hostile.integration.test.ts`) exercises the preview gateway against a real Docker daemon and the real `tpi-editor-gateway:dev` image, verifying rejection of cross-origin navigation/redirects, popups, permission requests, webview, `data:`/`blob:`/`about:`/`devtools:` schemes, Docker socket access, and IPC exposure. All 19 hostile integration tests pass against a real daemon; the test skips cleanly without Docker/image. The concurrent Java+Node resource measurement was not executed due to environment prerequisites; the 6 GiB `minEngineMemoryBytes` threshold remains unchanged pending measured evidence.
- Declared-port toolchain servers (RUN-005/006/007/012/013; HU24-B): a `RUN` whose alias owns `stack.ports` stays active until exit, cancel, or its toolchain timeout (capped at one hour), receives that DNS-valid alias on the internal session network, and publishes only its declared ports on `127.0.0.1`. Servers are separate from the two ordinary run slots, with one active server per alias (`server-already-running`). Ctrl-C, IDE stop/restart, session shutdown, timeout, and engine failure retain the existing `RUN_FINISHED.terminatedBy` semantics and remove the container and alias.
- Optional `ports[].toolchain` in the session `stack` (CON-400, RUN-006; HU24-A): the alias of the toolchain whose server a port serves, additive and with `schema_version` still 1. The stack schema rejects an alias the stack does not declare and a port that a service also declares ("a service or a toolchain, never both"); `resolvePortTargets` tells service targets from toolchain targets, and the service supervisor publishes only service targets while the targeted server run publishes toolchain ports. A stack without the field behaves as before. An app without this change drops the field and fails such a port with "no service declares it".
- The shared Java + Node exchange fixture and the composed example stack now declare one `ports` entry, `frontend` 4200/4200 TCP with `toolchain: node` (HU24-A). The fixture changes in the backend and the Desktop together and its SHA-256 is now `c19028c0…`; the Desktop publishes it only while the Node server run is live.
- `BUG_FIXING` challenge type in the authoring contract (`CHALLENGE_TYPES`), as the backend now serves it: the professor screen shows it as "Bug fixing" and, for that type only, tells the professor to upload the code with the bug planted in it, since the platform runs the hidden tests against that code and opens attempts only when at least one of them fails (`describeStarterForType`). `BUG_HUNTING` and `CODE_COMPLETION` are unchanged.
- Composed Java + Node mock stack for HU23-C, with Maven and Node digests shared with the backend M4 mock. HU23-C exercises `npm` and `mvn`; the later HU24 increments declare and publish the Node server port only for an active server run.
- HU23-C T02: `MOCK_STACK=composed` and the composed example consume the byte-identical canonical backend Java + Node exchange fixture, with checksum/parser and live mock exchange tests. Setup/egress demos select toolchains by alias rather than array position. Unknown image repositories now emit a visible runtime-profile warning in the run log while retaining the hardened defaults; Maven/Node profiles remain unchanged. Bridge-to-Runner coverage verifies that npm on a Java-only stack returns `unknown-alias` without execution.
- Node (JavaScript/TypeScript) toolchain for the Runner, next to Maven and without changing it. `tpi-run node …` runs `npm` unless the command starts with `npm`, `npx` or `node`; the IDE image gets `npm` and `npx` shims (no `node` shim: `node` stays code-server's). The client infers the `kind` of Node commands (`npm test`, `npm run test`, `npx vitest` are `TEST`; `npm install`/`ci`/`run build` are `BUILD`; `node file.js` and `npm start` are `RUN`); the frames and the Maven rule (`test` in the command is `TEST`) are unchanged.
- RUN-014 for Node: `createVitestSummaryParser` reads `passed`/`failed`/`skipped` from the Vitest default reporter (`vitest run`, no custom `reporters`; `todo` counts as skipped), next to the Surefire one and picked by toolchain (alias `node` or the `node` image). Still untrusted output, shown only. `createNodeBuildObserver` classifies Node runs with the existing `BuildOutcome` values: `COMPILE_ERROR` for `error TS####`, `DEPENDENCY` for `npm error code` `E404`/`E403`/`ENOTFOUND`/`ETIMEDOUT`/…, `TEST_FAILED`, plus the termination outcomes. The run event contract is untouched.
- npm cache between runs: Node toolchains mount the session volume `tpi-npm-<sessionId>` at `/home/node` with `npm_config_cache` pointing at it, so `npm ci` is not cold in every throwaway container. Outside `/workspace` (not in telemetry or the delivery), labelled `tpi.session` only, removed with the session (RUN-013). Maven toolchains mount exactly what they did.
- Example Node stack (`node@sha256:0e5f90…`, `node:22`, alias `node`) and `hello-node` (`images/ide/samples`, a Vitest test). `TPI_DEV_STACK_SUBSTITUTE=example-node` runs it (`example` still means Maven), `MOCK_STACK=node` makes the mock deliver it, and `scripts/container-try.sh --stack node` tries it (`H` copies the sample into the running IDE).
- The telemetry watcher does not enter `node_modules`, `.angular` or `dist` (as it does not enter `.git`), so they stay out of the events and the tree hash; the IDE settings hide `node_modules` in the explorer and leave the three out of search and file watching.
- Repository step waits for a workspace the backend is still creating: the Git relay reports a 503 `workspace-provisioning` (retried on its own 90 s budget honouring `Retry-After`, shown as "Preparando tu repositorio...") and a 409 `workspace-failed` (final, back to the web). The mock server's Git proxy can answer both.

### Security
- Run-command generator hardening (audit batch A, code only). The app image must come from an allowed repository: `buildRunCommand` refuses a digest-pinned image whose repository is not in `allowedImageRepositories` (default `DEFAULT_ALLOWED_IMAGE_REPOSITORIES`, the production `ghcr.io/ramiroreyna421291/tpi-desktop`) with the new error code `image-repository-not-allowed`, because the app container receives `/var/run/docker.sock`; a local image id (demo) is still accepted. The Linux `x11` command only accepts an X authority file name (`.Xauthority`, `.Xauthority-<s>`, `.mutter-Xwaylandauth.<s>`, `xauth_<s>`, or GDM's exact `/run/user/<uid>/gdm/Xauthority`), so `/`, `/etc/shadow` or the Docker socket can no longer be mounted as the cookie. Toolchain containers are capped at 4 CPUs, 4096 MB and 1024 pids whatever the stack asks for (today's stack uses 2 CPUs, 1536 MB, 512 pids). `isSafeRelativePath` rejects `:`, Windows device names (`CON`, `nul.txt`, `COM1`...) and segments ending in a dot or space, which matters if an archive is ever written to an NTFS disk.
- The npm cache volume does not widen the Runner: it is a named session volume (no host path), never labelled with the attempt, so no other session or attempt can mount it; egress stays the proxy allowlist, images stay pinned by digest and the student's command still cannot pick the image.
- Submit carries the device proof of the current session (S3-HU16): the body `{session_id, signed_at, signature}` is the paired device's Ed25519 signature over `"tpi-assessment-submit\n" + session_id + "\n" + signed_at`, taken from the server clock like the renewal and the logout (`createSubmitSigner`, `submitSigningText`, `submitRequestToWire`). The backend refuses a device that a newer pairing replaced, which the token alone could not tell apart. A stale signature (`signature-invalid`) corrects the server clock from the refusal and the proof is signed once again, so a session restored at startup on a computer whose clock is off still submits; refused again, the submit is `device-unverified` (check the date and time, or pair again). Without the device key, or when the stored session is no longer the one being submitted, the session is over. The mock server checks the proof like the backend, including the attempt-scoped token of a replaced device. **Must ship together with the backend change** (2026-P4-BE/tpi-practical-challenge#201): an older app can no longer submit against it.

### Fixed
- C# local test summaries now include VSTest `Skipped!` totals for all-skipped runs, including chunked output, without treating them as grading evidence.
- C# toolchain image builds reuse existing UID/GID 1000 from the SDK base instead of failing on account collisions, while preserving numeric non-root execution and readable preloaded packages.
- Browser mode: every response of the UI server now carries `Content-Security-Policy: frame-ancestors 'none'` and `X-Frame-Options: DENY` (the `<meta>` CSP is ignored for `frame-ancestors`), and a `GET` on `localhost:<port>` is redirected to `127.0.0.1:<port>` (other methods 421) so the host-only code-server cookie set by `/ide/open` is sent to the editor URL.
- The agent's Git push was always `unconfirmed` in the production IDE container: the push snapshot directory `/var/lib/tpi-agent` sits on the read-only rootfs (`EROFS`). The IDE container now mounts a private tmpfs there (`uid=1001,gid=1001,mode=0700,size=160m`), the snapshot byte cap is 128 MiB (tmpfs counts against the 2 GiB container limit), and a failed attempt now reports a short reason that the app logs as a warning ("Git push did not complete: <reason>", sanitized, at most 200 characters, once per minute per distinct reason). The agent now serializes push attempts, sweeps leftover `push-XXXXXX` snapshot directories on start, and the integration and verification suites exercise the production read-only rootfs and tmpfs list, the real agent identity (`1001:1000`) and the default private directory.
- Workspace scan telemetry reliability (TR-1): workspace scanner now continues over symlinks, oversized (>4 MiB) files, unreadable files, and NFC-normalized duplicate paths, hashing and emitting events for the valid regular-file subset while strictly excluding anomalies from `createWorkspaceTreeHash`. Added detailed warning messages with item counts per exclusion class, explicit partial marker, agent logging with warning code and message, and 60-second warning throttling.
- Editor supervision loop hardening (TR-2): editor supervision now requires consecutive gateway failures before escalating to restart or degraded state, bypasses restarting when the editor itself responds successfully even if gateway health is stale, preserves the allocated editor port across recovery, re-arms restart exhaustion budgets upon confirmed healthy responses, and keeps secret tokens redacted across all logging and warning surfaces.
- A plain `git push` from the IDE terminal failed with `403 Egress to tpi-git-relay:43125 is not allowed by the session policy`: the IDE environment sent the app-owned Git relay through the allowlist egress proxy. `proxyEnvironment` takes optional extra no-proxy hosts and the IDE container passes the relay alias (`GIT_RELAY_ALIAS`, now a shared constant); toolchain containers keep the old `NO_PROXY`.

### Known limitations
- The agent cannot push repositories whose `.git` objects exceed 128 MiB (or have more than 100,000 object entries): the snapshot is capped, the attempt ends `unconfirmed` with reason `git-snapshot-too-large` in the app log (`invalid-git-snapshot-file` when a single pack file is above the cap), and SUBMIT reports `push-failed` as for any other unconfirmed push. See `images/ide/README.md`.

### Changed
- Assessment panel appearance: the panel is no longer strictly "always dark"; it now supports light and dark themes with arcade and sober views, matching the platform appearance. The legacy palette in `styles/tokens.css` is retained as a fallback while the active design tokens now come from `styles/platform-theme.css` and `styles/appearance.css`.
- The run-command generator now produces only the `wslg` command and the new Linux `x11` window command; browser mode is no longer generated, `TPI_UI=web` is refused (entrypoint exit 8, and the app refuses to start), its code stays as inactive code until a follow-up removes it. macOS is experimental via XQuartz (see Added), not verified on a real Mac.

### Added
- Platform appearance synchronization: the assessment panel accepts an optional `TPI_APPEARANCE` environment variable (`<theme>:<view>:<palette>:<accent>`) forwarded via the launch command to inherit web theme preferences, with interactive theme and view toggles in the panel header.
- macOS window through XQuartz (experimental, not verified on a real Mac): the run-command generator has a new `xquartz` ui (`--platform=linux/amd64`, `DISPLAY=host.docker.internal:0`, new error code `invalid-network-display`), the container entrypoint and the `display` requirement understand a network `DISPLAY` (bounded `xdpyinfo` X11 handshake and authorization checks as the app user, with XQuartz remediation text), `scripts/container-try.sh` prints the command and the XQuartz prerequisites on macOS, and the `display` requirement is now titled "Display". Checked on Linux with Xvfb over TCP as a stand-in X server.
- Docs: running the container image as a native window on a Linux desktop (X11 socket, `XAUTHORITY` cookie and host name), verified against the production environment, and a plain-language summary of the browser mode in `docs/container-browser-ui-summary.md`.
- IDE: the editor starts with the dark colour theme (`workbench.colorTheme: Default Dark Modern` in the seeded user settings of `images/ide/settings.json`). It is a user setting, so the student can change it. It reaches students with the next published IDE image (the app pulls it by digest from `images.lock.json`).
- Production environment for the container image: `production.json` points at `https://aulaquest.marketplace-utn.tech` (no longer a placeholder) and `images.lock.json` pins the three platform images published to GHCR by digest. `downloadPageUrl` is the web root because the web app has no download page (the container flavour does not read it).
- Submit from the app (CON-208, HU-25), happy path. `SubmitApiPort` and `createSubmit` in `packages/core` call `POST /assessment/attempts/{attemptId}/submit` with `Authorization: Bearer` (scope `SUBMIT`) and no body: the server freezes the head of the delivery branch itself. This is a private route introduced by backend PR #128; the response schema and snake_case wire mappers live in `packages/contracts`, and `alreadyFrozen` is a success. The IDE screen has a Submit panel with a confirmation, an in-flight state, a success state and a generic error text. A lost or ambiguous answer (timeout, network, the gateway fallback `503 service-unavailable`, a bare 503/429, unmapped 5xx) is reported as `unconfirmed` ("could not confirm, safe to try again"; the route is idempotent) because the freeze may already have happened; only refusals known to come before the freeze (`assessment-disabled`, `assessment-not-configured`, `provider-unavailable`, `provider-rate-limited`) say "nothing was submitted", any 401 ends the session, and the call waits up to 30 s (configurable, above the 25 s of the gateway). An answer that arrives after the session changed (logout, then another pairing) is ignored and the new session starts ready, and the in-flight deduplication is per session and attempt. The mock server implements the route (`/__mock/attempt {hasCommit}`), and `npm run demo:submit` exercises it. Not yet: flushing the telemetry buffer and pushing the branch before the call (HU-25 steps 1 and 2), retries, and ending the local session after the flush grace.
- Session refresh uses a signed device request, including after the current JWT expires, and logout uses a signed device request with a strictly increasing timestamp. Both behaviors depend on backend PR #128.
- Operational hardening rescued from the closed installer stack (PRs #20-#25) for container mode; see
  `docs/rescue-notes.md` for what was brought, what was dropped and why.
- Logs, diagnostics and local crash dumps (U6, DSK-025). A `LogSink` port, structured logger and
  redaction in `packages/core/src/logging/`; a rotating (5 MB x 5), bounded, non-blocking JSON-lines file
  sink under `userData/logs` (the data volume in container mode); every `console.*` of the main process
  goes through it (console mirror only in development). "Copy diagnostics" / "Save diagnostics zip" in
  the renderer footer (typed IPC with sender checks; nothing crosses from the renderer) build a zip
  with a summary and the last 2000 redacted log lines, with session ids, attempt keys, the install id and
  `tpi-ws-*` volume names masked. `crashReporter` runs with `uploadToServer: false`; dumps older than 30
  days are removed and are never included in the zip.
- Runtime supervisor and sleep/wake handling (U7, DSK-012, DSK-015, DSK-024). A pure policy in
  `packages/core/src/supervision/` (per-component restart budgets, full-jitter backoff, `ENV_DEGRADED`
  once per outage, 30 s grace after a resume) drives probes in the IDE controller's health poll: Docker
  engine ping, IDE container, editor, editor gateway, IDE proxy and toolchain proxy. A dead IDE is
  recreated over the same workspace volume and reported with `IDE_RESTARTED`; a restart storm stops at
  the budget and the IDE panel offers "Restart the environment". A daemon that was down at start gets its
  leftover scan repeated when it returns, and one that returns mid-session triggers a rescan that spares
  the live session. `powerMonitor` `suspend`/`resume` go through `guardPowerSource`, which never throws
  when the monitor is missing or refuses a subscription (no logind/D-Bus in a container).
- Remove app data (U9, DSK-009). "Remove app data..." (Diagnostics footer) lists what it would remove,
  refuses while a session is active, removes the app's own files and the labelled session resources,
  never selects a workspace by default and deletes one (overlay and backing volume as one unit) only when
  the student ticks it and types the last 4 characters of its key; it warns about evidence not yet sent.
  Logout also wipes the stored setup state.
- Container engine compatibility (U10, DSK-028, DSK-002). The probe reads the engine (OSType, memory,
  CPUs, context, endpoint, rootless) and a classifier labels it supported, tolerated or unsupported. New
  checks `engine-os-type`, `engine-memory` (>= 6 GB) and `engine-supported`, `skipped` while Docker is
  down; a slow `docker info` is retried once and reported as "Docker is still starting"; an engine without
  the needed network isolation is reported as unsupported instead of "reinstall the app". Diagnostics show
  the flavour and tier.
- A quit during an attempt or the setup records a proposed `APP_QUIT` event before the release, kept
  local (queue and log) until CON-111 has a type for it.

- The exchange response accepts an optional `attempt_deadline` (ISO-8601 instant, the attempt's
  deadline; `expires_at` stays the token expiry), next to the optional `attempt_id`. Absent is fine
  (the backend may not send either yet); present but invalid fails validation. The mock server delivers
  it with `MOCK_ATTEMPT_ID=1`.

- Browser mode for the container (`TPI_UI=web`): the app runs without a window and serves its UI over HTTP
  on a loopback-published port, so students on any OS with Docker (no WSLg) use it from a browser and
  open the IDE in a second tab. `buildRunCommand` gets a `ui` option (`web` with `hostPort` and
  `containerPort`, error `invalid-web-port`), the entrypoint gets exit code 7 (invalid browser port), and
  the display check is not applicable in this mode. Access is by a link with a token printed to the
  container's stdout, an `HttpOnly` cookie, and `Host`/`Origin` checks. Implemented, unit tested and run
  end to end from a built image in a real browser; the editor flow was verified on native Linux Docker
  Engine without host-side shims for the editor (the app container joins the session network and relays to
  the gateway by name). Docker Desktop and WSL are not verified. See `docs/container-browser-ui.md`,
  `docs/container-mode.md` and `docs/run-command-contract.md`.

### Changed
- Renderer: the app is always dark and uses the palette and typeface of the institutional UI Kit (`@2026-p4-fe/ui` 0.3.2 dark tokens copied into the shared `styles/tokens.css`, which also feeds the guided student flow, `data-theme="dark"`, `color-scheme: dark`, `nativeTheme.themeSource = 'dark'`, bundled IBM Plex Sans). The light palette and `prefers-color-scheme` are gone. The only colour that departs from the kit is `--text-danger`, which keeps error text at WCAG AA contrast; the remaining derived values (control border, status tints, button labels) only fill what the kit lacks. Component shapes are unchanged. See `docs/ui-theme.md`.

### Fixed
- A startup failure is logged with a short code, releases the single-instance lock and exits; uncaught
  exceptions and rejections are only logged.
- The atomic state writer tolerates Windows sharing errors (the flaky concurrent-save test).
- Container mode: pairing built the device key storage without the container volume backend, so every
  run failed with `repository/access-denied`; all secure storages now go through `createSecretStorage`.
- Container mode: the setup disk check read the home directory (a 64 MB tmpfs), so a first run that had
  to pull images failed with `images/disk-full`; it now reads the user data directory (`/data`).

### Changed
- Container mode and the typed code (DSK-001 as amended 2026-10-07): an expired code now tells the
  student to type a new one in the app instead of restarting it; `run-command-contract.md` says the
  running app takes a typed code while no session is active and that `imageRef` is the backend's
  `desktop_image_ref`; the README describes pairing in container mode.
- The workspace volume belongs to the attempt (`environment-setup` W8-d, DSK-012, DSK-017):
  `tpi-ws-<attemptKey>` and `-data`, labels `tpi.attempt` and `tpi.role=workspace`, `s-<sessionId>` while
  the exchange has no attempt id (the old volume is kept and the setup says so). `IdeProviderPort`
  gains `prepare` (workspace, networks and IDE proxy, nothing mounting the volume) and `launch`;
  `start` is both. The engine mount guard accepts a workspace-role volume of the container's own
  attempt; cleanup never removes a workspace volume and the startup scan keeps a session that only
  holds workspace volumes.
- The setup's workspace and repository steps are real. The repository is put into the workspace through
  the `RepositoryProvisioner` port (preconditions P1-P8 checked by the step, every typed failure mapped
  to the failure model, the workspace never touched when work exists). Development builds use the
  fixture mock and say so; a packaged build has no provider yet and fails the step with
  `repository-provider-missing` instead of skipping it. The editor step now only starts the IDE
  container over the prepared volume.
- `TPI_DEV_STACK_SUBSTITUTE=example` now substitutes the example stack only when an image of the
  delivered stack does not exist (never for a digest mismatch, an unreachable registry or a full disk),
  is ignored by the setup assembly in a packaged build, and the report names the digests of what ran.
  `SetupOrchestratorDeps.developmentStackSubstitute` is gone: the images step decides, and the `done`
  outcome of a step can now carry the stack that runs, the verified images and the report hash to the
  steps after it (`environment-setup` W8-c).
- The setup screen shows "Checking the platform images" while the image sources resolve (a development
  build may build them) and "Image n of m" while it pulls.
- Environment setup after pairing (`environment-setup` W8-b). The IDE and the Runner use the stack
  and the session id of the pairing exchange instead of the built-in example stack and a local id:
  `IdeStartRequest` carries the stack and `IdeController.launch` replaces `start`. There is no Start IDE
  button any more: the setup starts the IDE by itself and its Retry is the way back. The workspace
  volume is named after the paired session until the attempt-keyed volumes land (W8-d). The
  crash-recovery scan now starts before the session restore and the setup waits for it.
- `local-session.json` and its helper are removed: the paired session id is the only session identity.
- IDE hardening, pre-PR review fixes. The IDE proxy now lives on a DEDICATED `--internal` network
  (`tpi-egd-<id>`, shared only by the IDE, the IDE proxy and the editor gateway); `tpi-egi-<id>`, the
  network the IDE shares with the toolchains (RUN-005), has no proxy on it. A toolchain under policy
  `NONE` can no longer `CONNECT` through the IDE proxy to the backend (RUN-015 "no route at all"), and
  cannot reach the editor gateway either. `IdeEgressNetworking` gains `proxyNetwork`;
  `demo:ide-egress` / `ide-egress.integration.test.ts` assert both directions (`ISO-1`, `ISO-2`,
  `RUN-2`) and read the network flags back (`NET-1`).
- The IDE channel's proxy asks for tighter connection limits than the toolchains' (`IDE_PROXY_LIMITS`:
  64 connections per source, 60 s idle); the policy file carries them.
- `IdeProviderPort` gains `healthReport` (health plus the failing part); the IDE status can name
  "The editor gateway stopped" or "The IDE network proxy stopped" and what to do about it.
- A dev image rebuild that fails no longer blocks Start when a good local image exists (warning
  instead); concurrent resolves share one `docker build`; quitting cancels a build in flight.
- Requirement check text for the Docker engine explains why an old engine is refused. The floor
  stays at Docker Engine 24: `inhibit_ipv4` exists since 20.10 (`HOST_ISOLATION_MIN_DOCKER_MAJOR`),
  and every network is verified at runtime anyway.

### Fixed
- The README no longer asks for a `SERVICE_TOKEN`: the app authenticates only with the session token of
  the pairing, and a service credential must never ship in an app installed on a student's computer.
  It also says that the web opens the `launch_uri` the backend returns instead of building the link,
  and the "Not wired yet" list and mock divergences 1 and 2 match the current backend.
- The telemetry agent no longer retries forever the problems the ingestion boundary marks as
  permanent (`session-not-active`, `malformed`, `signature-invalid`, ...): the head batch is parked
  and persisted, so a restarted agent does not resend it either. `idempotency-conflict` rebuilds the
  batch under a new id, `event-id-conflict` drops the events the store already has and lets the
  chain-break resync re-anchor the receipt, and `batch-too-large` splits the batch (halving down to
  one event). An unrecognized 4xx problem gets bounded attempts; 429/5xx/network keep the backoff
  with jitter and `Retry-After`.
- The known error slugs match what the backend really emits: `malformed` and `event-id-conflict`
  replace the stale `batch-malformed`/`batch-replay` entries (unknown slugs stay tolerated).
- `npm run demo:pairing` reads the web-side pairing code through the wire mapper (it stopped at the
  first step reading camelCase off the snake_case body) and `npm run demo:setup` scenario 13
  exercises the disk pre-check again with sized fake platform images.
- Stale "logout is contract only" notes are gone (the backend answers 204), session, consent, tutor
  and telemetry send the one exported contract version (1.0), and the bundled consent text is
  documented as a development-only fallback the backend rejects.
- Networks are read back after creation and on reuse (`ContainerEnginePort.inspectNetwork`,
  `assertNetworkIsolation`): an engine that ignored `--internal` or `inhibit_ipv4` can no longer leave
  the IDE on a network that reaches the Docker host; the session fails closed.
- Editor gateway: a WebSocket upgrade the editor does not accept (anything but `101`) is relayed and
  closed instead of becoming a raw tunnel; only the connect has the short timeout (a slow answer is no
  longer cut at 10 s, the idle limit is 5 min); uncaught errors are logged (kind and name only) and the
  gateway keeps serving.
- The IDE provider supervises the editor gateway (restart, or recreate on the same port, bounded) and
  the IDE proxy (rebuilt in place), `stop` stops the gateway even when the editor refuses, and every
  image (IDE, editor gateway, egress proxy) is checked before any container is created, with a
  student-facing message in a packaged app.
- The proxy log follower backs off, resets its attempts after a healthy stretch, replays from the
  last timestamp seen without counting a denial twice, and says so (log + notice next to the status)
  when it gives up.
- An empty IDE allowlist (unusable `API_GATEWAY_URL`) is logged and shown next to the IDE status.
- Egress proxy: refuses `192.0.0.0/24`, `192.0.2.0/24`, `198.18.0.0/15`, `198.51.100.0/24` and
  `203.0.113.0/24` as upstreams; caps the connections one source may hold (default 64 of 256).

### Documented, not fixed
- The editor gateway is the only dual-homed container the student can reach (accepted); per-destination
  caps; `host.docker.internal` on native Linux; traffic that ignores the proxy fails closed without an
  event; the proxy's peer cache is keyed by source address (an address reused within 5 s can be
  attributed to the previous container); the backend URL must be baked into a packaged build (DSK-001).

### Added
- Lost session texts and logout (decision E, HU-04, HU-46). `session-revoked` answers are read with
  their `revocation_reason` (shared contracts 1.4-draft): `SUPERSEDED` becomes the lost reason
  `superseded` ("This session was replaced", with what to do if the student did not pair again) and
  `ADMIN` becomes `revoked-by-admin`; an answer without it stays a plain revocation. A logout that
  could not reach the server now says the session stays open there (SES-010). "Open in web" opens the
  page of the paired attempt when the exchange told it. The mock answers `revocation_reason` and
  `retry_after_seconds` like the backend.
- Consent accessibility (HU-03): the consent is a labelled region with a heading that takes the focus
  when it appears, the text is announced as a document and a hint tells keyboard users how to reach
  Decline and Accept. Declining now says plainly that no session was created, nothing was sent and
  how to go on.
- Typing the pairing code (SWF-003, HU-01/HU-44). When the link of the web page does not open the
  app, the pairing screen offers a field for the code shown on the web: spaces, dashes and case are
  normalized (`normalizePairingCode`), and the code then takes exactly the path of a link
  (`PairingFlow.beginWithCode`, same guards, consent first). New IPC channel `pairing:submit-code`
  behind the trusted-sender guard; the answer never echoes the code and the field is cleared once
  the pairing moves on.
- `TPI_DEV_PROVISIONER_SCRIPT` (development only, read by `loadConfig`, refused in a packaged build):
  scripted failures of the fixture repository provisioner for the setup (`environment-setup` W8-d).
- `demo:setup` scenarios 16-22 (first setup, restart with the work intact, a repository of another
  branch refused, forced provisioning failures, cancel and session loss mid-provisioning, a build
  without a provider) and `attempt-workspace.integration.test.ts` on a real Docker daemon
  (`environment-setup` W8-d).
- Image pulls by digest and the environment report (`environment-setup`, W8-c, DSK-005, DSK-015,
  DSK-016, DSK-019, IDE-001). `PULLING_IMAGES` ensures the platform images and every image of the
  delivered stack (`createImageProvisioner`, `createImagesStep`): skips what is present, pulls one by
  one with progress and cancel, checks the disk first, never deletes what was pulled, retries
  unreachable registries with the IDE-019 backoff and never retries a digest mismatch. The Docker
  adapter classifies pull failures (`network`, `rate-limited`, `disk-full` are new `PortError` codes)
  and `ContainerEnginePort.inspectImage` reads the id, digests and size back from the engine.
- `ImageSourcePort` with a registry source (the digests of `apps/desktop/packaging/images.lock.json`,
  compiled into the main bundle, validated by `parseImageLock`, a stub until images are published) and
  a local build source (unpackaged builds, flagged `local-build`). A packaged build never builds.
- `REPORTING`: `ENV_REPORTED` (CON-101) with the digests the engine confirmed and the `stackHash` of
  the stack as delivered, `IDE_RESTARTED` after a restart and `ENV_DEGRADED{DOCKER}` when the daemon
  stops during the setup (CON-111), through the new `AppEventSink` port with a queued sink (no
  transport yet) and a logging decorator. The origin of the IDE image stays outside the contract payload.
- `demo:setup` scenarios 8 to 15 and `image-provisioning.integration.test.ts` (real Docker).
- Setup orchestrator (`environment-setup`, W8-b, DSK-005, DSK-006, DSK-012, DSK-016, DSK-017, DSK-020).
  `createSetupOrchestrator` in `@tpi/core`: state machine (`IDLE`, six running states, `READY`,
  `FAILED`, `CANCELLED(user | session-ended | app-quit)`), gating on an active session AND passed checks
  (re-read in the main process), single flight, in-step retries with the IDE-019 backoff, cancellation
  (abort, 10 s grace, session cleanup, volumes kept), session end handling, startup-scan ordering and a
  secret-free `setup-state.json`. The app runs it by itself after pairing, with a setup screen (steps,
  Retry, Cancel), typed `setup:*` IPC and `npm run demo:setup`. The workspace and repository steps are
  explicit `skipped` adapters until W8-d (the image and report steps came with W8-c).
- `stackHash` over the stack as delivered: `stackWire` is kept in the stored session and hashed with an
  isolated RFC 8785 canonicalizer (`canonicalizeJcs`); the exchange accepts an optional `attempt_id`
  (the workspace follows the attempt when present, the session otherwise).
- `TPI_DEV_STACK_SUBSTITUTE=example` (development only, refused by `loadConfig` in a packaged build)
  and `MOCK_STACK=placeholder` / `MOCK_ATTEMPT_ID=1` for the mock server.
- Repository provisioning port (`environment-setup`, W8-a, DSK-018). `RepositoryProvisioner` in
  `@tpi/core`: the one place where the setup will ask for the attempt's repository (Git is owned by
  another teammate). It carries the request (attempt and workspace identity, `repo.url`, `repo.branch`),
  an in-memory token accessor (`SessionTokenAccessor`), progress, a cancellation handle and a typed
  outcome (`provisioned`, `already-present`, or one of 14 failure reasons with their retry and student
  action metadata). P1-P8 (what the caller guarantees) and A1-A10 (what every adapter must do) are
  documented next to the types. The shared conformance suite
  `describeRepositoryProvisionerContract` (`packages/core/src/testing`) checks any adapter: empty
  workspace, second call, student work, unknown content, another attempt or branch, abort within 10 s,
  a crash sweep over every engine operation, the token never in argv, env, workspace or logs, labels and
  cleanup, network, progress and every failure reason.
- Fixture mock provisioner (`createFixtureRepositoryProvisioner`): seeds the workspace from
  `mock-server/fixtures/repository/default` in a one-shot container with no network, runs a local
  `git init` and one commit, sets no remote. Resumable after a crash (the staging `.git` carries the
  marker and moves last), refuses unknown content, a repository of another attempt and another branch,
  and cannot be created in a packaged build unless it is a labelled demo build. A failure script
  (`TPI_DEV_PROVISIONER_SCRIPT=network,unavailable:30,repo-not-ready*2` syntax,
  `parseFailureScript`) simulates every failure reason. `npm run demo:repository` shows it on real
  Docker. It is not wired into the app flow yet (W8-b and W8-d).
- `SessionTokenKeeper.token(minValidityMs)`: hands out a token valid for at least that long (renews
  first when needed), rejects with `SessionEndedError` or `SessionTokenUnavailableError`.
  `tpi.attempt` label helpers (`ATTEMPT_LABEL_KEY`, `attemptLabels`) for the attempt-keyed workspace of W8-d.
- Professor view v4: the app no longer creates the challenge. The exchange of the launch code now returns
  the Motor context (`challengeId`, `courseId` and `metadata`: title, difficulty, type, language, statement?)
  and the mock seeds the challenge as already created. The only POST of the app is
  `POST /challenges/{id}/template/sync`; "Publish content" is one step and shows the commit.
  The metadata is read-only on the screen; only the statement (pre-loaded from Motor), the starter and the
  tests are edited. Removed: `createChallenge` and `requestChallengeId` (port, use case, adapter, IPC), the
  `GET /__mock/motor-challenge` endpoint and the metadata inputs. The mock keeps `POST /challenges`, unused.
  Supersedes the two step model of v3 below.
- Professor view v3: the creation model is now the real one, in two steps and file-based.
  `POST /challenges` (hand-off or complete payload, real enums `BASIC|MEDIUM|ADVANCED` and the 6 challenge
  types) and `POST /challenges/{id}/template/sync` (`{files, deletedPaths?}` -> `{commitSha, branch,
  committedAt}`), orchestrated by the `publish` use case of `@tpi/core`, with a retry that only uploads when
  step 2 fails. The pure `buildTemplateFiles` maps the form to `consigna.md`, `starter/**`,
  `tests/public/<slug>.json` and `tests/private/<slug>.json` (at least one public case). The zip starter keeps
  the whole project tree (no longer a single `Main.java`) and the screen shows it as a tree. The form uses
  the real metadata (course id, type, difficulty, read-only Motor `challengeId`), public/private case
  groups and a two step progress panel with the commit. The mock imitates the backend (incl. the "incomplete
  content" refusal) plus a simulated Motor id endpoint. Replaces the single `POST /desafios` of the earlier
  entries below.
- Professor view v2: Monaco editor for the starter (local bundle, Java highlighting, theme from the
  CSS tokens; CSP gains `style-src 'unsafe-inline'`, `font-src 'self'` and `worker-src blob:`),
  "Upload project (.zip)" that extracts the starter in the main process (`fflate`, limits and
  path traversal / symlink refusal in `@tpi/core` `selectStarterFromArchive`, adapter
  `fflate-archive.ts`, session `starter-zip.ts`), test cases as cards with a Public/Private toggle,
  per-field validation marks and a two column responsive layout.
- Professor view (stage 1, against the mock only): `tpi-assessment://author?code=...` deep link
  (same scheme and strict parser style as `pair`), a mock authoring exchange (AUTH MOCK, no real
  PROFESSOR identity yet), the challenge creation screen (title, statement, difficulty, starter code
  with "Load from file", editable test cases, optional ids) and `POST {base}/desafios` sent with
  `X-Authoring-Token`. Contracts in `@tpi/contracts` `challenge-authoring`, port and use case in
  `@tpi/core`, adapter `challenge-api-http.ts`, `CHALLENGE_API_BASE_PATH` config, mock routes and
  fixtures. Role gating and real auth are stage 2.
- IDE hardening (IDE-009, IDE-016, RUN-005, CON-110): the IDE container now sits ONLY on the session
  `--internal` network (no route to the internet, the LAN, the Docker host or other sessions; no
  external DNS; no published port). The editor is published by a new **editor gateway**
  (`images/editor-gateway`: Node built-ins only, non-root, cap-drop ALL, read-only rootfs, fixed
  upstream, no secret) that enforces `Host` (`127.0.0.1:<port>` / `localhost:<port>`) and `Origin`
  on plain HTTP and WebSocket and refuses absolute-form requests, `CONNECT` and oversized headers;
  `createDockerEditorGateway` / `EditorGatewayPort` (build-if-missing in dev, free-port fallback,
  removed with the session).
- The only exit of the IDE is its own allowlist egress proxy (`createDockerIdeEgress` /
  `IdeEgressPort`, `tpi-egide-<id>`), with `HTTP(S)_PROXY` set in the IDE; its allowlist is the host
  and port of `API_GATEWAY_URL` (`deriveIdeEgressPolicy`). A development exception allows
  `host.docker.internal:<port>` to resolve to a private address, decided by the app only when it is
  unpackaged and the backend is loopback. Blocked attempts are `EGRESS_BLOCKED` with `origin: IDE`
  through the same aggregator and run-event path; the Blocked connections list shows the source.
- `strip-ai.mjs` (build step of `images/ide`): removes the built-in Chat/Agent panel, the Copilot and
  sign-in extensions and the chat agent wiring from code-server, switches the AI features off by
  default and fails the build if the release layout changes (IDE-009, IDE-011).
- `npm run demo:ide-egress`: tries to get out from inside the IDE (internet, DNS, Docker host, other
  networks, other containers), shows the backend getting through the proxy and everything else
  blocked, checks the editor gateway and the hardening of the three containers, and prints a
  PASS/FAIL table. `ide-egress.integration.test.ts` asserts the same checks on a real daemon;
  `vitest.integration-setup.config.js` rebuilds the dev images before the integration suite.
- Project skeleton: npm workspaces, strict TypeScript, ESLint, Prettier and Vitest with an
  80% line coverage gate (`npm run verify`).
- `@tpi/contracts`: problem details (CON-600), digest helpers and `stack` validation (CON-400).
- `@tpi/core`: ports, session labels and requirement thresholds (DSK-002).
- `apps/desktop`: hardened Electron shell (context isolation, sandbox, strict CSP, single
  instance) and a typed, fail-fast config loader with `.env.example`.
- Placeholders for `images/ide`, `agent` and `mock-server`.
- Requirement checks (DSK-002, W1): `@tpi/core` `runRequirementChecks` use case (Docker running
  and version, WSL2, RAM, free disk including the Docker data root, backend connectivity) with a
  remediation per failed check and the OS and Docker version report (DSK-010); a `skipped`
  status and a `connectivity` check id.
- `apps/desktop`: host, Docker CLI and backend ping adapters; typed `contextBridge` API
  (`window.tpi.checks.run()`); checks screen with "Run again" and a gated "Continue".
- Docker engine adapter (DSK-005, DSK-011, W2): `createDockerEngine` implements the full
  `ContainerEnginePort` over the `docker` CLI (`execFile`, argument vectors): pull by digest with
  post-pull verification (`PortError('integrity')` on mismatch), hardened create (cap-drop ALL,
  no-new-privileges, read-only rootfs, tmpfs `nosuid,nodev`, cpu/memory/pids limits, loopback-only
  ports, named volumes owned by the session), start/stop/kill/wait/inspect/remove, internal
  networks, labelled volumes and log collection or streaming.
- `@tpi/core`: `assertContainerSpecAllowed` refuses privileged mode, the host network, the Docker
  socket, host path mounts and unknown options with `PortError('denied')`; every created resource
  must carry `tpi.session`.
- `@tpi/core`: `createSessionResourceCleaner` removes only `tpi.session=<id>` resources and keeps
  the volume labelled `tpi.role=workspace` (DSK-012, RUN-013); `scanLeftovers()` finds resources of
  any session grouped by id for crash recovery.
- `npm run test:integration`: tests against a real Docker daemon (skipped when none is reachable;
  not part of `npm run verify`). `npm run demo:cleanup`: prints a fake session before and after
  cleanup next to an unrelated container.
- IDE in the app (DSK-005, DSK-006, IDE-016, IDE-018, W4): `createDockerIdeProvider` implements
  `IdeProviderPort` over `ContainerEnginePort` (overlay `nosuid,nodev` workspace volume, session
  network, hardened code-server container on a free loopback port, readiness wait, stop, resume
  and a shutdown that keeps the workspace); the adapter gained `secretEnv` (secret through the CLI
  environment, never the argument vector), `entrypoint`, tmpfs owner/mode and overlay-backed
  volumes derived from a same-session backing volume.
- `apps/desktop`: IDE controller, typed `window.tpi.ide` API with status events, IDE screen
  (Start IDE, Stop, Resume, Close session, Open editor) and a locked-down editor window logged in
  by the main process; quitting removes session containers and keeps the workspace. `npm run
  ide:build` builds the dev image.
- Toolchain Runner and IDE-to-Runner bridge (RUN-001..RUN-009, RUN-012, RUN-013, IDE-014, DSK-007, W5):
  `@tpi/core` `createRunnerService` (RUN-002 request validation that rejects raw images, unknown
  fields, unknown aliases and a `cwd` outside the workspace; concurrency cap; timeout, cancel, OOM
  and engine-failure endings; bounded output replay buffer; Surefire `testSummary`) behind a new
  `ToolchainExecutorPort`; `@tpi/contracts` run event types (CON-104).
- `apps/desktop`: `createDockerToolchainExecutor` (hardened throwaway toolchain container on the
  session workspace volume, digest-verified pull), the bridge host (`docker exec -i` into the IDE
  container, per-session secret, HMAC-signed sequence-numbered frames), the example `maven` stack
  (image pinned by digest), a runner-aware IDE provider and a Runner panel with the run log.
  `ContainerEnginePort` gains `attachProcess`, `oomKilled`, `noCopy` volume mounts and `exec` tmpfs.
- `images/ide`: `tpi-bridge.mjs`, the `tpi-run` client and an `mvn` shim (code-server's bundled Node,
  no Docker CLI), a `/run/tpi` tmpfs for the bridge socket, a sample Maven project and extra
  `verify-ide.mjs` checks. `npm run demo:runner` runs the whole path against a real daemon.
- Integration tests of the bridge and the Runner on a real daemon (live output, exit code, events,
  hardening, TIMEOUT, CANCEL, cleanup).
- `apps/desktop`: crash recovery at start (DSK-012): `recoverLeftoverSessions` scans every
  `tpi.session=<id>` resource, cleans the leftover sessions and logs the report; a Docker daemon
  that is down never blocks the app from starting.
- `@tpi/core`: `CancellationToken` plus a `signal` on `ToolchainExecutorPort.start`: cancelling a
  run kills an in-flight `docker pull` (the engine bridges the token to the process signal).
  `cancelActive`/`cancelAll` give up after `cancelDeadlineMs` (default 10 s) so IDE stop and quit
  cannot hang; the run timeout is armed at submit, and a cancelled/timed-out run reports
  `CANCELLED`/`TIMEOUT` instead of `DAEMON_ERROR`. Retained runs are capped
  (`maxRetainedRuns`, default 20): the oldest finished runs are evicted with their output.
- `apps/desktop`: bridge robustness: a dead or desynced bridge is reported and re-attached up to
  three times, the image refuses to replace a live socket and keeps its client frame limit under
  the host's, and the IDE controller polls the provider health (DSK-015) so the UI shows an
  unresponsive editor. The `docker` demo/integration helper and the session-id and student-user
  constants are shared (`scripts/support/docker-cli.ts`, `@tpi/core` `isValidSessionId`,
  `STUDENT_USER`).
- Egress proxy hardening (RUN-015): `images/egress-proxy/policy.mjs` keeps the pure helpers the
  tests exercise; the address denylist now covers RFC1918, CGNAT (`100.64/10`), link-local,
  loopback and multicast, both for IP literals and for the address the DNS lookup returned;
  IP-literal hosts are refused by the `stack` schema and by `deriveEgressPolicy`; the proxy
  accumulates denials per destination and second and logs the total `count` (CON-110), and it
  reports the bound port; `npm run verify` starts
  the real `proxy.mjs` against local sockets (invalid policy, malformed CONNECT, unresolvable
  host, private address, case/trailing-dot normalization) and pins golden fixtures for the policy
  file and the deny line.

- Egress control of the toolchain containers (RUN-015, CON-110, W3): `@tpi/core`
  `deriveEgressPolicy` (platform baseline registries plus `stack.network.hosts`, or `NONE`),
  `createEgressBlockAggregator` and `createProxyLogParser` (`EGRESS_BLOCKED` aggregated per
  destination over a configurable window, 5 s by default) behind a new `EgressGatewayPort`;
  `@tpi/contracts` `EGRESS_BLOCKED` event type (part of `RunEvent`).
- `images/egress-proxy`: a Node built-ins allowlist forward proxy (HTTP and HTTPS `CONNECT`, exact
  hostnames, ports 80/443, structured denial log), base image pinned by digest.
- `apps/desktop`: `createDockerEgressGateway` (per-session `--internal` network, outbound network,
  hardened proxy container, read-only policy volume, readiness wait, log parsing), toolchains on the
  internal network with proxy variables and a Maven `settings.xml`, a blocked-destinations list in
  the Runner panel, `npm run egress:build` and `npm run demo:egress`. `ContainerSpec` gains
  `extraNetworks`.
- Integration tests of the egress control on a real daemon (Maven Central through the proxy and a real
  `mvn test`, blocked host with `EGRESS_BLOCKED`, raw IP, DNS and no-proxy traffic without a route,
  `NONE`, no published port, cleanup).

- Pairing, consent and token renewal (DSK-001, DSK-003, DSK-004, DSK-006, DSK-009, F1):
  `@tpi/contracts` wire schemas for the exchange, renewal and pairing-code bodies (PR #77 shapes), a
  strict `tpi-assessment://pair` link parser and the renewal signing text; `@tpi/core` `PairingFlow`,
  `SessionTokenKeeper` (renewal before expiry, backoff with full jitter and `Retry-After`, stop on
  `session-revoked`/`session-expired`/`session-token-invalid`, `assessment-disabled` never wipes),
  `Logout` (local wipe first, keeps the `installId`, works offline), `ServerClock` (interim estimate
  from the HTTP `Date` header), a typed `SessionState` machine and error mapping by problem `type`;
  new ports `SessionApiPort`, `DeviceCryptoPort`, `ConsentTextPort` and `Schedule`.
- `apps/desktop`: `fetch` session API adapter, Ed25519 device key with `node:crypto`, secure storage
  over Electron `safeStorage` (no plaintext fallback), versioned consent text `2026-1`, the
  `tpi-assessment://` protocol handler (`second-instance`, `open-url`), typed session and pairing IPC,
  a consent screen, a pairing status screen with an expiry countdown, Log out, and a session-lost
  message with an "Open in web" button; `WEB_APP_URL` in the typed config and `.env.example`.
- `mock-server`: Session API mock faithful to PR #77 (pairing codes, exchange, renewal with real Ed25519
  verification, token filter) plus contract-only logout, `app-version-unsupported` and
  `assessment-disabled`, dev control endpoints and shared JSON fixtures. `npm run mock:server` and
  `npm run demo:pairing`. Its tests run over localhost against the real client code.
- Gateway failures (IDE-019, F1): `@tpi/core` `classifyGatewayFailure` and gateway-aware pairing and
  renewal decisions. The API gateway answers some failures itself, before the backend: any `429` and
  `503` (`too-many-attempts`, `service-unavailable`) and `502`/`504` are retried honoring `Retry-After`
  (seconds or HTTP date) with exponential backoff, full jitter and a cap; `route-not-found` (404) is
  reported as "service not available" without wiping the token and probed again only at the backoff
  cap; an nginx `413`, HTML or empty bodies are classified by status without breaking the parser.
  `mock-server` gains the `gateway-429`, `gateway-503`, `gateway-404`, `gateway-timeout`,
  `nginx-413` and `gateway-502-html` modes (optionally for the next N requests), and
  `npm run demo:pairing` shows a gateway 503 with recovery and a 429 honoring `Retry-After`.
- Lost answers (F1 pre-PR review): `mock-server` gains the `drop-after-effect` mode (the exchange or
  renewal is applied, then the answer is lost: socket closed, or held past the client timeout), listed
  in the mode list `main.ts` prints and in the README, with end-to-end tests against the real client.
  A renewal that fails at the network level is now retried quickly (three attempts after a jittered
  1-5 s, with the old token and a later `signedAt`), inside the 60 s overlap of the previous token,
  before the normal capped backoff; an exchange whose answer is lost tells the student the code may
  have been used and to request a new one from the web. Known limit: two lost answers in a row, and an
  orphaned session blocking the next pairing, need server-side idempotency (README, divergence 13: a
  finding for the backend owners).
- The pairing state carries a masked `codeHint` (`7K••-••XP`) shown on the consent and retry screens.

### Fixed
- `images/egress-proxy/Dockerfile` did not copy `policy.mjs`, so a proxy image built from the
  Dockerfile (instead of an older local build) crashed on start; it now does, and a unit test
  checks that every local module the scripts import is in the image.

### Changed
- Wire casing (org convention `snake-case-wire-java` / `snake-case-wire-angular`): the session API
  bodies (CON-200..205), the authoring bodies, the `stack` (CON-400) and the runner/egress events
  (CON-104/110) travel snake_case; the app keeps camelCase and `packages/contracts/src/wire.ts` is
  the only mapping layer (`wire.test.ts` pins the names, data keys like a service's `env` are never
  converted). The mock server speaks the same wire and its fixtures are snake_case.
- The egress policy is per destination (`{ host, ports, allowPrivate? }`): `EgressPolicy.hosts` and
  `ports` become `destinations`, the proxy policy file is version 2 and a host is allowed only on
  the ports listed for it (it was ports 80 and 443 for every host). Private, loopback and
  link-local ranges stay refused; `allowPrivate` is accepted for `host.docker.internal` only.
- One egress proxy per channel: the toolchains keep theirs, now on a second `--internal` network
  (`tpi-egt-<id>`) that the IDE is not on, so the IDE cannot use the toolchains' wider allowlist
  (`ToolchainNetworking.extraNetworks`). `createProxyChannel` holds the shared lifecycle.
- `NetworkSpec.hostIsolated` (Docker `inhibit_ipv4`): every internal network of a session gives the
  bridge no address in the Docker host. A plain `--internal` network still answered on its gateway
  address, so a service listening on `0.0.0.0` of the Docker host (Docker VM on Docker Desktop) was
  reachable from inside it; the integration check proves it is not any more.
- `createDockerIdeProvider` takes `egress`, `egressPolicy` and `gateway` (no more `findPort`); the
  IDE container is created on the internal network with proxy variables and without `ports`, and
  resume keeps the port when it is still free.
- The IDE standalone dev launcher and `verify-ide.mjs` are documented as dev tools with no egress
  control; their Origin/Host `GAP` rows now point to the editor gateway tests.
- ESLint and Prettier skip `images/editor-gateway` and `images/ide/strip-ai.mjs` (plain ESM).
- The dev image sources rebuild once per run (`rebuild`, development only): a Dockerfile or script
  change (policy format v2, IDE settings) is never run from a stale local image.
- The egress proxy resolves the container behind a denial when it happens (it did when the
  one-second window closed, by which time a short `curl` run was gone and the `runId` was lost).
- F1 pre-PR review fixes. Security: the server `Date` header is trusted only from successful responses
  and from the `signature-invalid` and `consent-required` refusals, and ignored when it is more than
  24 h away from the PC clock; `API_GATEWAY_URL` must be https in production and in any packaged build
  (plain http only for loopback hosts in development); the HTTP adapter caps the response body while
  reading it (up front on `Content-Length`, cancelling the stream at 64 KiB); a new link while a
  pairing waits for consent or a retry no longer replaces its code (it is ignored with a notice), and a
  link that arrives while the stored session is being restored waits for the restore to finish.
  Reliability: the renewal signing floor is rebased when the PC clock ran ahead of the server (it made
  every retry sign a future time) and reset per session; a renewal that resumes after logout or stop
  aborts before it can wipe a newly paired session; an unexpected throw in key generation or in the
  exchange ends in a usable failure; the floor between renewals is clamped to half of the remaining
  life, so a 30 s token is renewed before it expires; the core fakes build the exchange response from
  the shared fixture.
- A renewal answered `access-denied` no longer ends the session: gateway auth errors on the anonymous
  session routes (`not-authenticated`, `access-denied`, `session-closed`, `session-superseded`) are
  infrastructure errors that keep the token. Only `session-revoked`, `session-expired` and
  `session-token-invalid` (plus the backend `attempt-not-active`) end it.
- `SecureStoragePort` gains `clearDeviceKey` and the session record (`getSession`, `setSession`,
  `clearSession`); "Continue" after the checks opens the pairing screen instead of the IDE screen.
- Toolchain containers join the session `--internal` network instead of the regular session network;
  the example stack declares `network: { egress: 'ALLOWLIST', hosts: [] }`.
- ESLint skips `images/egress-proxy` (plain ESM that runs inside the proxy image).
- `IdeProviderPort` is redesigned around a session (`start`, `health`, `stop`, `resume`,
  `shutdown`); the handle carries the editor secret, which never leaves the main process.
- IDE stop stops the Runner bridge BEFORE cancelling the active runs (no run can start during
  stop) and resume rolls the resumed container back when the bridge cannot attach; `PortError`
  codes map to student-facing text, and `testSummary` is documented as untrusted (parsed from
  student-controlled stdout, never graded on).
- `EGRESS_BLOCKED` aggregation caps the destinations per window and warns about the dropped ones;
  the proxy-log parser counts oversized lines instead of dropping them silently; a
  `docker logs -f` stream that ends while the proxy runs is re-followed with `--since` (bounded)
  and warned about. The README lists the remaining egress gaps (domain fronting/SNI, dotted
  session-id attribution).
- ESLint skips `images/ide/runner` too (plain ESM that runs inside the IDE image).
- The editor window refuses `data:`, `blob:`, `about:` and `devtools:` navigations (they stay
  allowed for subresource requests); `ide:start` is now gated in the main process on the last
  green requirement-check report, and the quit coordination and the IPC sender guard live in
  separate unit-tested modules.
- ESLint and Prettier skip `images/ide/scripts` (standalone Node dev tools outside every tsconfig).
- `HostSystemPort.wsl2Status()` now returns `{ status, detail? }` and `Wsl2Status` gains `broken`
  (WSL2 installed but its VM cannot start). `ContainerEnginePort` extends a new read-only
  `ContainerEngineProbe` (`ping`, `version`, `dataRoot`).
- `ContainerEnginePort` gains `killContainer`, `waitContainer`, `containerLogs`, `streamLogs`, a
  `tmpfs` option and a `ResourceFilter` (`labels` and `hasLabelKeys`) for the list methods.
- `assertContainerSpecAllowed` now requires the full hardened envelope on EVERY container
  (read-only rootfs, cap-drop ALL, no-new-privileges) and refuses root users (`root`, `0`) and the
  default `bridge` network. `createDockerEngine` also checks that the session network belongs to
  the same session and caps every container's logs (`local` driver, 10 MB x 3 files).
- Renderer CSP is relaxed only under the Vite dev server (hot reload); built output keeps the
  strict policy.
- Estructura inicial del repositorio: convenciones del TPI, contratos de
  integracion y validacion de nombres de rama.

- fix: distinguish an uncertain tutor result from a closed session and preserve
  the original question ID for explicit recovery without adding another turn (#6569).
