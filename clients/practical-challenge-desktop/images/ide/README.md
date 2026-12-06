# TPI IDE image (code-server)

Hardened code-server container for the Assessment App. Spec: `openspec/specs/ide-container/spec.md`.

> **`scripts/run-ide.mjs` and `scripts/verify-ide.mjs` are dev tools, NOT the production path.** They run the IDE on a regular bridge network with **no egress control** (free access to the internet, the LAN and the Docker host) and publish the editor directly, without the Host/Origin checks of the editor gateway. The app does it differently: the IDE lives only on two `--internal` networks, the editor is published by `images/editor-gateway`, and the only way out is the allowlist egress proxy toward the backend. To see that in action run `npm run demo:ide-egress` from the repository root.

> **TEMPORARY SECURITY RISK — repository provisioning Git control channel.** The short-lived clone/push container remains `network:none`; the app runs the fixed `runner/git-control.mjs` listener on guest loopback and forwards bounded binary frames through a session/role-checked `docker exec -i` attachment to the app's loopback-only Smart HTTP relay. The relay can reach only the configured backend origin and fixed assessment Git routes, but app/engine control of this duplex stream is an additional privileged path during provisioning. **Concrete cleanup follow-up:** replace `attachGitControl`, this guest helper, and `git-proof-http-proxy` with a supported engine-native per-container control-channel policy that enforces the same fixed-origin/method limits; remove the temporary channel and this warning only after a live network-isolated clone-and-push test passes on supported Docker engines.

## How the app runs it (IDE-009, IDE-016)

```text
 host 127.0.0.1:<port>   (the only published port of the session)
        |
 +------v-----------+     tpi-egd-<id>  --internal, host-isolated: the IDE's DEDICATED network
 | editor gateway   |     +---------------------------------------------------------------------+
 | Host/Origin      +----->  tpi-ide-<id>:8443  this image: no route out, no external DNS       |
 +------------------+     |      | HTTP(S)_PROXY                                               |
   (also on its own       |      v                                                             |
    regular network,      |  tpi-egide-<id>:3128  IDE egress proxy: backend host:port only --> out
    only to publish)      +---------------------------------------------------------------------+
                              (the IDE is ALSO on:)
                          tpi-egi-<id>  --internal, host-isolated, NO PROXY on it
                          +---------------------------------------------------------------------+
                          |  tpi-ide-<id> <---> tpi-run-<id>-<run>   toolchains, by alias       |
                          |  (RUN-005); the toolchains use THEIR OWN proxy on tpi-egt-<id>      |
                          +---------------------------------------------------------------------+
```

- The IDE container joins **exactly two** internal networks and no other: `tpi-egi-<id>`, which it shares with the toolchains (so `tpi-run` can reach it by alias, RUN-005) and which has **no proxy at all**, and `tpi-egd-<id>`, shared **only** with the IDE proxy and the editor gateway. No toolchain is ever attached to `tpi-egd-<id>`: under toolchain policy `NONE` ("no route at all", RUN-015) a toolchain cannot resolve or reach the IDE proxy, and under `ALLOWLIST` it still cannot (checks `ISO-1` and `ISO-2` of `npm run demo:ide-egress`). The IDE cannot reach the toolchains' proxy either (`RUN-2`). Both networks are `--internal` plus `inhibit_ipv4`, so the bridge has no address in the Docker host (without it a service listening on the host's `0.0.0.0` was reachable through the gateway address, verified on Docker Desktop 29.8). The app does not trust that the engine applied the options: it **reads every network back** (`docker network inspect`: `Internal` and `Options["com.docker.network.bridge.inhibit_ipv4"]`) right after creating it and whenever it reuses one, and fails closed (the start is refused, the network removed) when either is missing. The IDE publishes nothing.
- Docker does not publish ports of containers that are only on internal networks, so the editor is published by **`images/editor-gateway`**, a separate hardened container that forwards to `tpi-ide-<id>:8443` only and enforces Host/Origin (see [`../editor-gateway/README.md`](../editor-gateway/README.md)).
- The IDE gets `HTTP_PROXY`/`HTTPS_PROXY` (and lowercase, `npm_config_*`) pointing at **its own** egress proxy. Its allowlist is the host and port of `API_GATEWAY_URL`: the one channel the telemetry agent, Git and the AI client will use. The app-owned Git relay (`tpi-git-relay`, on the dedicated Git network) is added to `NO_PROXY`/`no_proxy`, so a plain `git push` goes straight to it instead of being answered `403 not allowed by the session policy` by the allowlist proxy. Blocked attempts are reported as `EGRESS_BLOCKED` with `origin: IDE`. Tools that ignore the proxy variables simply find no route. See [`../egress-proxy/README.md`](../egress-proxy/README.md).
- Toolchains (`tpi-run`) share `tpi-egi-<id>`, so the IDE reaches them by alias (RUN-005), but they use a second internal network (`tpi-egt-<id>`) with a wider proxy that the IDE is not on.
- **Development exception:** when the app runs unpackaged and `API_GATEWAY_URL` is loopback (`http://localhost:3000`), the backend cannot be reached from a container, so the IDE proxy allows `host.docker.internal:<port>` (and nothing else) to resolve to a private address. Decided by the app, never by the `stack` or the student; a packaged build never enables it. On Docker without that alias (native Linux) it does not work.

## Layout

| Path | Purpose |
|---|---|
| `Dockerfile` | `debian:bookworm-slim` pinned by digest, code-server pinned by version + sha256, git, agent and terminal extension bundles, users, setuid strip |
| `entrypoint.sh` | Hashes the per-session secret and starts code-server on `:8443` |
| `strip-ai.mjs`, `settings.json` | Build step that removes the bundled Chat/Agent/Copilot features, and the user settings the entrypoint seeds to hide their UI and start with the dark colour theme (`Default Dark Modern`; a user setting, so the student can change it) (see below) |
| `machine-settings.json` | Remote ("Machine") settings the entrypoint seeds: the JVM options of the Java language server and the C# XAML tools off (see Java and C# code completion) |
| `maven-settings.xml` | Maven settings of the Java language server: offline, over the session's Maven repository volume |
| `runner/` | Runner bridge and `tpi-run` plus the temporary fixed Git control-channel helper. See [`runner/README.md`](runner/README.md) |
| `agent-build/` | Generated Node telemetry agent and VS Code terminal-capture extension bundles; created by `npm run agent:build` and ignored by Git |
| `samples/hello-maven/` | Tiny Maven project to try `tpi-run maven test` |
| `samples/hello-node/` | Tiny Node project with a Vitest test and preview server (`npm ci`, then `npm test` or `npm start`) |
| `scripts/run-ide.mjs` | Starts/stops one session on a free loopback port (Node ESM, no deps) |
| `scripts/verify-ide.mjs` | Builds, starts a throwaway session and prints a PASS/FAIL/GAP table |

## Keeping it running (resilience)

- **Pre-flight.** The `image` step resolves and checks every image of the session (IDE, editor gateway, egress proxy, which the toolchain proxy shares) before any container, network or volume is created; a missing one fails the start cleanly. In a packaged app the student reads "The assessment environment is not installed correctly. Reinstall the app or contact support." instead of a developer command. Toolchain images are pulled by digest on first use.
- **Dev image builds.** One `docker build` per image is shared by concurrent callers; a failed rebuild falls back to a good local image (with a warning) instead of blocking Start; quitting cancels a build in flight instead of waiting for it.
- **Health.** Every poll checks the editor container, the IDE proxy (it is rebuilt in place if it died) and the editor gateway (restarted, or recreated on the same port, up to three failed attempts in a row), then the editor itself. When something cannot be recovered the status names the part: "The editor gateway stopped", "The IDE network proxy stopped" or "The editor is not answering", each with what the student can do (Stop, then Resume).
- **Notices.** An empty IDE allowlist (an unusable `API_GATEWAY_URL`) and a proxy log follower that gave up ("blocked connections may no longer be reported") are shown next to the IDE status and logged; they are not silent.
- **Stop.** `stop` stops the editor and the gateway even if one of them refuses, and reports every failure.

## Build

```sh
npm run ide:build
```

To bump code-server, change both `CODE_SERVER_VERSION` and `CODE_SERVER_SHA256` in the Dockerfile (the build fails if the checksum does not match). To bump the base image, `docker pull debian:bookworm-slim` and pin the new `RepoDigests` value in `BASE_IMAGE`.

## Run

```sh
node images/ide/scripts/run-ide.mjs            # prints URL + secret
node images/ide/scripts/run-ide.mjs --list     # known sessions
node images/ide/scripts/run-ide.mjs --stop <id>
```

Open the printed URL and enter the secret on the code-server login page. The launcher prefers host port 8443 and falls back to another free loopback port if it is taken (use `--port N` to change the preferred port).

What the launcher does for each session (everything carries the label `tpi.session=<id>`):

- Publishes `-p 127.0.0.1:<port>:8443` (loopback only on the host).
- `--read-only` rootfs, tmpfs for `/tmp` and `/home/student` (both `nosuid,nodev`).
- `/var/lib/tpi-agent` is a dedicated tmpfs (`uid=1001,gid=1001,mode=0700,size=160m`): the rootfs is read-only, so without it the telemetry agent cannot create its private git push snapshot (`EROFS`) and every push is `unconfirmed`. The snapshot is capped at 128 MiB; tmpfs pages count against the container memory limit. The agent serializes pushes (one snapshot at a time), removes its snapshot after every attempt, and sweeps leftovers of a crashed predecessor (`push-XXXXXX` directories) when it starts.
- **Submit commits first, outside the agent.** Before the SUBMIT push the app runs `git add -A` and records one commit of the working directory with `docker exec` as the student (uid 1000), because the agent user (1001) cannot write `/workspace`. The push below still only reads `.git` and pushes HEAD from a private snapshot, so no agent code or image change is involved in the commit.
- **Limitation: large repositories cannot be pushed.** The agent copies the repository's Git objects (`.git/objects`, loose and packed) into the snapshot and refuses to copy more than 128 MiB. A repository above that cap, or with more than 100,000 object entries, is never pushed by the agent: the attempt ends `unconfirmed` (the app's SUBMIT reports `push-failed`, unchanged) and the app log shows `Git push did not complete: push-attempt failed: git-snapshot-too-large` (a single pack or object file above the cap reports `invalid-git-snapshot-file` instead). The snapshot is deliberately not redesigned (no partial or shallow copies) because it is what keeps student Git metadata out of the trusted push.
- `--cap-drop=ALL`, `--security-opt no-new-privileges`, `--user 1000:1000`.
- `--cpus 2 --memory 3072m --memory-reservation 768m --pids-limit 512` (override with `--cpus`, `--memory`): a guarantee under memory pressure and a high cap that is only a safety net, like the app's IDE container.
- No Docker socket, not privileged, bridge network (not host).
- Workspace volume mounted at `/workspace` with `nosuid,nodev` (see below).

`--stop <id>` removes only the containers and volumes labelled with that session id.

### Per-session secret

The launcher generates a random 192-bit secret and passes it to the container as `TPI_IDE_SECRET` (`docker run -e TPI_IDE_SECRET`, taken from the launcher's environment, so it is not in `ps` output). `entrypoint.sh` hashes it with the argon2 module bundled in code-server, unsets the plaintext and starts code-server with `--auth password` and `HASHED_PASSWORD`. Processes inside the container only ever see the hash. The secret is still visible to anyone with host Docker access (`docker inspect`); that is the accepted host-trust boundary (IDE-015).

### Workspace volume: `nosuid,nodev`

A local-driver volume with `o=bind,nosuid,nodev` does **not** work: Docker only performs the plain bind mount and silently drops the flags (verified on Docker Desktop 29.8; the mount shows up as `rw,relatime`). Because real filesystems do honour mount flags, the workspace is an **overlayfs** volume with an empty lower layer:

- `tpi-ws-<id>-data`: plain named volume holding `lower/` (empty), `upper/` (the files) and `work/`.
- `tpi-ws-<id>`: local-driver volume, `type=overlay`, `o=nosuid,nodev,lowerdir=...,upperdir=...,workdir=...`.

The container sees `rw,nosuid,nodev,relatime` on `/workspace`. Data persists across container restarts and any other container (the Runner, RUN-004) can mount `tpi-ws-<id>` to get the same view with the same flags. Tradeoff: the paths in the overlay options are daemon-side paths, so this works wherever the Docker daemon can see its own `/var/lib/docker/volumes` (native Linux and Docker Desktop), and it adds an overlay layer to the volume.

## Verify

```sh
node images/ide/scripts/verify-ide.mjs              # builds, runs, asserts, removes the session
node images/ide/scripts/verify-ide.mjs --no-build   # reuse the existing image
node images/ide/scripts/verify-ide.mjs --keep       # leave the session running
```

Exit code is 1 on any `FAIL`. `GAP` marks a documented limitation that does not fail the run.

## Requirement coverage

| Requirement | Status |
|---|---|
| IDE-001 image (code-server, git, telemetry agent, versioned) | Agent and terminal-capture extension bundles are immutable image files; the app sends `ENV_REPORTED` with resolved image/toolchain digests and `stackHash` |
| IDE-002 no Docker access | Covered |
| IDE-003 unprivileged student | Covered (no sudo, setuid stripped, distinct `tpiagent` uid, `/var/lib/tpi-agent` 0700); signing keys stay in agent memory and the encrypted durable queue stays in Electron OS secure storage |
| IDE-005/006/007 file, terminal and redaction evidence | Workspace watcher reconciles the tree hash; the bundled shell integration extension sends bounded PTY commands/output and copy/paste evidence to the agent's local socket (copy keeps only metadata and the sanitized-text fingerprint); redaction happens before signing |
| IDE-008/012/013 chain, heartbeat and offline buffer | The agent stores signed batches atomically in OS-encrypted storage, caps the queue at 60 MiB, and emits `BUFFER_RESUMED` after network/buffer/disk recovery |
| IDE-009 no marketplace, egress, no built-in AI | Covered: gallery disabled; internal networks (read back, fail closed) + allowlist proxy to the backend only, on a network no toolchain joins; the built-in Chat/Agent/Copilot features are removed from the image (below). Open: UDP/IPv6, `stack.ports` publishing; see "Residual risks" |
| IDE-015 token provisioning | Session token stays in Electron main and is sent only in the batch transport header; it is never passed to the agent process or student environment |
| IDE-016 resources and ports | Covered in the app: CPU/memory/pids limits, loopback-only publish, per-session secret, free-port fallback, Host and Origin enforced on HTTP and WebSocket by the editor gateway. The standalone `run-ide.mjs` still has the code-server gap (below) |
| IDE-017 image identity | Covered for system paths (read-only rootfs, tmpfs home/tmp) |
| IDE-014 Runner client | Covered: `tpi-run` and the `mvn`, `npm`, `npx`, `ng` and `dotnet` shims talk to the bridge over a private unix socket; no Docker CLI fallback |
| IDE-018 workspace volume | Covered for the IDE container (`nosuid,nodev`, persistent); the toolchain containers mount the same volume (`tpi-run`, see `runner/README.md`) |

### Built-in Chat / Agent / Copilot are removed (IDE-009, IDE-011)

code-server 4.140 (VS Code 1.140) ships a Chat / "Build with Agent" panel, the GitHub Copilot extension and the GitHub/Microsoft sign-in and tunnel extensions. `strip-ai.mjs` runs while the image is built and:

- deletes the extensions `copilot`, `github`, `github-authentication`, `microsoft-authentication` and `tunnel-forwarding`;
- removes `defaultChatAgent`, `voiceWsUrl`, `aiConfig` and `agentsTelemetryAppName` from `product.json` (the workbench builds its Chat view, setup flow and status entry only when a default chat agent is defined);
- sets `configurationDefaults` for the server side (extension host): `chat.disableAIFeatures: true`, `chat.agent.enabled: false`, telemetry off, update mode none;
- fails the build if the layout of the release changes (missing file, extension still there), so a version bump cannot silently bring the panel back.

**What actually hides the UI** is `settings.json` (same keys, plus the secondary side bar visible by default, where the TPI assistant view lives), which the entrypoint copies to the user settings (`~/.local/share/code-server/User/settings.json`, on tmpfs, so pristine on every start): the web workbench never receives `product.json` defaults (the server hands the browser only a trimmed `productConfiguration`), so product-level defaults alone left the Chat view, the "Toggle Chat" title button and the "Copilot status" entry visible. Measured on the running editor over CDP: before, the activity bar had `Chat`, the title bar `Toggle Chat`, the status bar `Copilot status` and the DOM had `workbench.panel.chat`; after, none of those, the secondary side bar holds only the TPI assistant and there is no Chat view. **Residual:** the command palette still lists one entry, `Chat: Use AI Features with Copilot for free...` (the setup command that the core registers regardless); it cannot do anything here (no sign-in extension, no route out). The student can edit their own settings, which only brings back an empty shell; nothing in the container can serve an AI feature.

The only AI in the IDE will be ours, through the backend (a later unit). Checked by `EDIT-6` of `npm run demo:ide-egress` (files and seeded settings) and by inspecting the running editor over CDP.

### Java code completion

The IDE completes Java like VS Code does (classes, methods and signatures of the JDK, of the project and
of its Maven libraries) with the **Language Support for Java** extension by Red Hat (EPL-2.0). How it is
kept within the rules of the assessment:

- **Bundled and pinned.** The linux-x64 build comes from Open VSX at build time, pinned by version and
  sha256 (`JAVA_EXTENSION_VERSION`, `JAVA_EXTENSION_SHA256`); there is still no marketplace at run time
  (IDE-009). It goes with code-server's built-in extensions (`lib/vscode/extensions/redhat.java`, ~190 MB,
  root-owned), like the TPI extensions (`tpi.telemetry-capture`, `tpi.assistant`, `tpi.tutor`,
  `tpi.language-support`), so the student cannot uninstall any of them; only the language packs in
  `/opt/tpi/extensions` are copied into the student's tmpfs on every start. It brings its own JRE to run the language server; the IDE still has no real JDK or Maven (`java`, `javac` and `jar` in the terminal are shims over the Maven toolchain's JDK) for the
  student, who keeps building and running through `tpi-run`.
- **The libraries come from the toolchains.** The app creates one volume per session,
  `tpi-m2-<sessionId>` (labels `tpi.session`, `tpi.role=maven-cache`), and mounts it **read-only** in the
  IDE at `/opt/tpi/maven-repository`. Maven toolchains mount it read-write at the same path and use it as
  their local repository (`-Dmaven.repo.local`), so what `mvn` downloads is what the editor completes.
  **The libraries are there before the editor opens:** right after the IDE container starts, the app
  runs `mvn --batch-mode --quiet dependency:go-offline` once per Maven toolchain, in a toolchain
  container like any run (same image, limits, isolation and egress), and the editor step of the setup
  waits for it (at most 3 minutes per toolchain; past it, or without network, the session starts anyway
  and the libraries arrive with the student's first `mvn`). `go-offline` and not `dependency:resolve`:
  the language server imports the project offline and needs the build plugins too, or it cannot
  configure the project and completes nothing. It downloads without compiling or testing and writes
  nothing into the workspace, but it is not "without executing the project": Maven loads the build
  extensions and plugins the `pom.xml` declares (see "The libraries before the editor opens"); it is not a run of the student (no `RUN_STARTED`/`RUN_FINISHED`,
  not in the Runner panel). Measured on a Spring Boot project (web, JPA, H2, test): 44 s, 124 MB. A
  Resume does not repeat it (the volume of the session still has them). The volume is not under `/workspace` (it never reaches
  the telemetry or the delivery), it is a cache of the session, removed by cleanup, and a toolchain only
  mounts it when it is the plain session volume (local driver, no driver options); otherwise the run goes
  on as before, with the repository on its throwaway HOME. Ownership: the image has
  `/opt/tpi/maven-repository` empty and owned by the student, the IDE mounts the new volume first, and
  Docker copies that ownership into it, so a toolchain writes it as uid 1000 whatever its image holds.
- **Nothing is written into the workspace.** `java.autobuild.enabled: false` (a build of the language
  server would put its own classes in `target/` and could make `mvn` skip compiling, hiding the
  student's compilation errors) and no project metadata at the root (`.project`, `.classpath`,
  `.settings/`). The Maven import does create the empty `target/classes` and `target/test-classes`
  folders, as `mvn` itself does; git does not keep empty folders.
- **Offline and off the proxy.** Maven offline over that repository (`maven-settings.xml`), no Gradle
  import, no JDK detection, no Red Hat telemetry. The language server also runs with
  `-Djdt.ls.disableProxies=true`: through the IDE's egress proxy, its own lookups (Buildship's list of
  Gradle versions on `services.gradle.org`, JDK docs on `docs.oracle.com`) were refused and reported as
  `EGRESS_BLOCKED` of the student on every session. Without the proxy they find no route and fail quietly.
- **Bounded memory.** One JVM (`java.server.launchMode: Standard`, no separate syntax server) with
  `-Xmx512m`. `java.jdt.ls.vmargs` is a `machine-overridable` setting, which a remote window (the editor)
  only reads from the remote settings, so it is in `machine-settings.json`, seeded into
  `~/.local/share/code-server/Machine/settings.json`. Measured on a Spring Boot project (web, JPA, H2,
  test) in the previous 2 GiB IDE container with `-Xmx768m`: the whole container peaked at about
  1.0-1.2 GiB while completing. The peak with `-Xmx512m` (measured in the former 1.5 GiB container, now capped at 3 GiB) is to be re-measured.
- **Workspace trust is off** (`security.workspace.trust.enabled: false`). code-server opened the folder in
  restricted mode, where the Java extension only runs its syntax server and offers no completion. The
  repository is the student's own and the student already runs commands in this container as the same
  user, so trust protected nothing here. In a trusted workspace a `.vscode/settings.json` of the project
  could set the language server's JVM options; that runs code as the student, in the student's own
  container, which the terminal already allows.

### C# code completion

The IDE completes C# (the .NET base library, the project and its NuGet packages) with the Roslyn language
server of **C#** by muhammad-sammy (MIT, the open build of Microsoft's C# extension that Open VSX
carries) and the **.NET Install Tool** it depends on (MIT, `ms-dotnettools.vscode-dotnet-runtime`).

- **Bundled and pinned** like the Java extension (`CSHARP_EXTENSION_*`, `DOTNET_RUNTIME_EXTENSION_*`),
  in `/opt/tpi/dotnet-extensions` (~170 MB, mostly Roslyn), **not** with code-server's built-in ones: the
  entrypoint links them into the student's extensions (a symlink, nothing copied to the tmpfs) only when
  `/opt/tpi/dotnet/dotnet` resolves (the image is mounted). Without the SDK they would try to download .NET and show "Unable to
  connect to the index server" errors; this way the editor simply has no C# extension (and other
  languages do not load it at all). The archive keeps owner-only execute
  bits, so the build gives group and others the owner's bits (the student runs the server). Its debugger
  (`.debugger`) is removed: a program runs through the Runner, never inside the IDE. An empty `install.Lock` in
  `.debugger` and `.vswebassemblybridge` keeps the extension from trying to install them at run time
  (and logging the failure); Roslyn's MEF cache is a link to `/tmp/tpi-roslyn-cache`.
- **No SDK in the image: the session's own.** The language server needs a .NET SDK to load the project
  (MSBuild) and the NuGet packages it references. The app mounts the **session's C# toolchain image,
  whole and read-only**, at `/opt/tpi/csharp-toolchain` (Docker's `--mount type=image`, the new
  `imageMounts` of `ContainerSpec`, allowed only for the IDE container and only a pinned image), and the
  IDE image has `/opt/tpi/dotnet` → `csharp-toolchain/usr/share/dotnet` and `/opt/tpi/nuget` →
  `csharp-toolchain/opt/tpi/nuget` as symlinks (dangling, so harmless, when nothing is mounted). One
  mount and no `image-subpath` on purpose: Docker 28.x refuses two mounts of the same image ("mount
  already exists with name") and `image-subpath` needs a 28.1 command line. Nothing is copied (a copy of
  the ~800 MB took 56 s per session) and the IDE loads the project with exactly the SDK and packages that
  build it. The NuGet folder keeps its path because the toolchain's restore writes `/opt/tpi/nuget/...`
  into `obj/project.assets.json`. Image mounts need **Docker 28 or later in the engine and in the
  `docker` command line** the app runs (the first `docker` on the PATH: a separately installed older CLI,
  such as Chocolatey's `docker-cli` ahead of Docker Desktop's, does not know `type=image`). When the create
  is refused the IDE starts without it (one developer-log warning) and without the C# extension: the
  student only loses C# completion.
- **`dotnet` in the terminal is still the Runner.** The SDK is not on the student's PATH, so `dotnet`
  stays the shim. Only the language server is pointed at it: `dotnet.server.environmentVariables` gives
  it `DOTNET_HOST_PATH` and its own PATH (without them Roslyn starts its MSBuild host through the shim,
  which ends with `tpi-run`'s exit 69), and `omnisharp.dotNetCliPaths` / `existingDotnetPath` give the
  extensions the same SDK. The image has ICU (`libicu72`, ~37 MB): culture-invariant .NET made the design-time
  build warn about every localized resource of every NuGet package (`NETSDK1188`, hundreds of lines).
- **The packages are there before the editor opens.** The prefetch of the libraries (below) runs
  `dotnet restore` in the C# toolchain, egress NONE as always, from the image's own NuGet cache. When the
  student restores again later, Roslyn reloads the projects by itself (it watches `project.assets.json`).
- **It never restores, runs or downloads by itself**: OmniSharp off (it would be downloaded),
  automatic restore off, file-based programs off, test CodeLens off, XAML tools off, no telemetry,
  `NuGetAudit=false`. Its design-time build does write what `dotnet build` writes first into `obj/`
  (`*.AssemblyInfo.cs`, `*.GlobalUsings.g.cs`, `.editorconfig`, caches) and one coverage mapping file under
  `bin/`, never an assembly, so a later `dotnet build` still compiles everything; `bin/` and `obj/` are
  ignored by the telemetry watcher and by the template's `.gitignore`.
- **Memory**: the server was about 480-520 MB on the ASP.NET + MSTest template; the IDE container peaked
  at about 750 MB (measured with the former 1.5 GiB cap; the cap is now 3 GiB).
- **Residual risk**: the mounted SDK is executable by the student (the language server runs as the
  student), and the rest of the (public) toolchain image is readable under `/opt/tpi/csharp-toolchain`,
  so `/opt/tpi/dotnet/dotnet run` inside the IDE container bypasses the Runner, as code-server's
  own `node` already allows for JavaScript. It stays inside the IDE container's limits, networks and
  egress proxy; the editor offers no way to it (no debugger, no test CodeLens).
- **Residual risk (same category): the bundled Java JRE.** The Red Hat Java extension brings its JRE
  (`/opt/code-server/lib/vscode/extensions/redhat.java/jre/*/bin/java`), executable by the student, so
  `java` can run a class inside the IDE container without the Runner. It cannot be made non-executable:
  the language server (jdt.ls) runs as the student user and needs to execute it. Same limits as above
  (IDE container's resources, networks and egress proxy).

### JavaScript and TypeScript code completion

code-server's built-in TypeScript support completes JavaScript and TypeScript, the standard library and
the project with no extension added. The libraries are the project's `node_modules`:

- **Installed before the editor opens**: the prefetch (below) runs `npm ci --ignore-scripts` in the Node
  toolchain (lifecycle scripts are skipped, see below; it needs the `package-lock.json`; without one it fails, writes nothing and the session goes on).
- **An install while the editor is open** (`npm install x` through the Runner) is not seen by the
  TypeScript server on its own, because the editor does not watch `node_modules`. The bundled
  `tpi.language-support` extension (`agent/language-support-extension`) looks every 3 s at
  `node_modules/.package-lock.json` (which npm writes at the end of every install) in the workspace and
  its first-level folders, and restarts the TypeScript server when it changes.
- **Offline**: no automatic type acquisition (it downloads `@types` from npm), no package info from the
  registry on hover. The TypeScript server is capped at 512 MB (`typescript.tsserver.maxTsServerMemory`).

### Run button and F5 (all languages)

The IDE has no debugger (a program runs in its toolchain container, never in the editor's), so the
bundled `tpi.language-support` extension turns the usual "run" gestures into a Runner run: a **▶ Run**
button in the editor title (and the editor's context menu) for C#, Java, JavaScript and TypeScript
files, and **F5 / Ctrl+F5** (when no debug session is active, which there never is). It saves the files
and starts the command itself, as an argv (no shell), in the nearest folder above the file with a
`.csproj`, `pom.xml` or `package.json`, showing its output in a terminal of its own (`TPI: Ejecutar`,
a pseudo-terminal of the extension, `run-session.mjs`). While it runs the button is **■ Stop** (also
Shift+F5 and Ctrl-C in that terminal): it sends SIGINT to `tpi-run`, which asks the Runner to cancel
the run. Closing that terminal, or running again, stops the previous run first (and waits for it: a second
server of the same alias is refused with `server-already-running`). Closing any terminal stops the
run it started, too: the app cancels a run whose `tpi-run` disconnects (`runner/README.md`). The command is what the
student would type there (`agent/language-support-extension/run-target.mjs`):

| File | Command |
|---|---|
| C# in a test project (MSTest, xUnit, NUnit, `Microsoft.NET.Test.Sdk` or `IsTestProject`) | `dotnet test` |
| other C# | `dotnet run` |
| Java under `src/test` | `mvn test -Dtest=<Class>` |
| Java in a Spring Boot project | `mvn spring-boot:run` |
| Java with a `main` | `mvn compile exec:java -Dexec.mainClass=<package.Class>` (otherwise `mvn compile`) |
| JS/TS test file (`*.test.*`, `*.spec.*`) with a `test` script | `npm test` |
| JS/TS with a `start` script | `npm start` |
| other JavaScript / TypeScript | `tpi-run node -- node <file>` / `npx tsx <file>` |

Every command starts with a Runner shim or `tpi-run`: the button adds no capability, it runs what the
student could type (a file name is one argument, never read by a shell). It is not the challenge's
declared RUN command (a v1 stack has none; the app's "start the servers" uses the v2 one). The C#
extension's offer to generate `launch.json`/`tasks.json` for its debugger is turned off
(`csharp.suppressBuildAssetsNotification`).

### The libraries before the editor opens (all languages)

Right after the IDE container starts, the app runs one command per toolchain of a known family
(`apps/desktop/src/main/dependency-prefetch.ts`): `mvn dependency:go-offline` (Maven), `npm ci --ignore-scripts` (Node),
`dotnet restore` (.NET). Each runs in a toolchain container like any run (same image, limits, isolation
and egress), is not a run of the student (no run events, not in the Runner panel) and is bounded to 3
minutes; the editor step of the setup waits for them, and a failure or a timeout never fails the start.
A Resume does not repeat it. A v2 component is recognised by its `runner_profile` (`toolchainFamily`).
The project is often in a folder of the workdir (`/workspace/components/api/Exercise.slnx` under a
`/workspace` workdir), where the bare command would fail (`MSB1003`, no `pom.xml`, no lockfile): the
command runs through a fixed `sh -c` script that finds the shallowest level with project files (up to
three levels down, skipping `node_modules`, `target`, `bin`, `obj` and hidden folders; solutions before
`.csproj` for .NET; `package-lock.json` for npm) and runs the tool there, the file names passed only as
quoted arguments. Without a project it does nothing.

It does not compile the project or run its tests, but it is not free of project code, because the
workspace may already hold the attempt's work (the prefetch runs on every launch, also when the
repository step found the work `already-present`). `npm ci` runs with `--ignore-scripts`, so the
preinstall/install/postinstall/prepare scripts of the package and its dependencies do not run outside
the Runner's run events (the student's own `npm ci` through the Runner still runs them). What remains:
`mvn dependency:go-offline` loads the build extensions and plugins the `pom.xml` declares, and
`dotnet restore` has MSBuild evaluate the project, which can run the targets and imports it declares.
Both run in the toolchain container (same isolation and egress, none for .NET), not in the IDE.

### Origin / Host enforcement (IDE-016)

code-server rejects a WebSocket upgrade whose `Origin` does not match the request `Host` (403, covered by `verify-ide.mjs`). It does **not** check `Origin` on plain HTTP, nor validate `Host` against an allowlist (a DNS-rebinding page using `Host: evil.example` + `Origin: http://evil.example` passes its WebSocket check). That is closed in the app by the **editor gateway** (`images/editor-gateway`): `Host` must be exactly `127.0.0.1:<port>` or `localhost:<port>` and `Origin`, when present, the same loopback origin, on plain HTTP and on WebSocket upgrades. The rows of `verify-ide.mjs` that talk to code-server directly stay `GAP` on purpose and now point to the gateway tests (`apps/desktop/src/main/adapters/editor-gateway.test.ts`, `ide-egress.integration.test.ts`).

### Residual risks (accepted or documented, not fixed here)

- **The editor gateway is the only dual-homed container the student can reach.** It sits on `tpi-egd-<id>` and on its own regular bridge (that is what lets Docker publish its port). It is a fixed-upstream reverse proxy that refuses absolute-form requests and `CONNECT`, is non-root and read-only, and holds no secret; the student could in principle send it requests from the IDE, which only ever reach the editor. Accepted.
- **The backend allowlist comes from `API_GATEWAY_URL`**, which is student-editable in an unpackaged build. A packaged build must bake the backend URL in as a build-time constant (see `apps/desktop/src/main/config.ts`, packaging unit DSK-001); until then the app does not verify it against anything. No signing scheme was invented for it.
- **`host.docker.internal` on native Linux** does not exist: the development exception does not work there (it is a development convenience only).
- **Traffic that ignores the proxy variables fails closed** (there is no route), but it produces no `EGRESS_BLOCKED` event: only what reaches the proxy is reported.
- **Per-destination caps** (connections or bytes per allowed host) are not implemented; only the per-source connection cap and the idle timeout of the proxy (see `../egress-proxy/README.md`).
- **The proxy caches the container name of a source address for 5 s** (to attribute a denial). If an address is reused by another container inside that window the denial can be attributed to the previous one; keying it by container id would need the proxy to know ids, which Docker's embedded DNS does not give it. Low impact: it only affects the `peer` field.

### Not covered yet

- Editor-selection context (the selection tracker) is not wired yet; terminal shell integration captures commands and bounded output through `/run/tpi/telemetry.sock`.
- Copy/paste capture covers the keyboard shortcuts (Ctrl/Cmd+C and Ctrl/Cmd+V). The context and application menus still invoke the editor's built-in actions directly and are not captured; validating them on the packaged code-server version remains open.
- Git remote/credential helper (IDE-010), AI client (IDE-011).
- Retry/backoff (IDE-019).
