# syntax=docker/dockerfile:1
#
# TPI Assessment IDE image (code-server + git), hardened.
# Spec: openspec/specs/ide-container/spec.md (IDE-001/002/003/016/017/018).

# Base: debian:bookworm-slim, pinned by digest (resolved with `docker pull` + RepoDigests).
ARG BASE_IMAGE=debian@sha256:3783cc01769c7b2b1b83a5c5ad96c815348e28ed7da68e2e3687004faa906251

# ---------------------------------------------------------------------------
# Stage 1: download and verify the pinned code-server release.
# ---------------------------------------------------------------------------
FROM ${BASE_IMAGE} AS fetch
ARG CODE_SERVER_VERSION=4.140.0
# sha256 of code-server-${CODE_SERVER_VERSION}-linux-amd64.tar.gz (matches the digest GitHub reports for the release asset).
ARG CODE_SERVER_SHA256=864c5d01c808ade57e4d12c708717be7a187219fded60428f263b9e2da9f6b48
RUN apt-get update \
 && apt-get install -y --no-install-recommends ca-certificates curl \
 && rm -rf /var/lib/apt/lists/*
RUN curl -fsSL -o /tmp/code-server.tar.gz \
      "https://github.com/coder/code-server/releases/download/v${CODE_SERVER_VERSION}/code-server-${CODE_SERVER_VERSION}-linux-amd64.tar.gz" \
 && echo "${CODE_SERVER_SHA256}  /tmp/code-server.tar.gz" | sha256sum -c - \
 && mkdir -p /opt/code-server \
 && tar -xzf /tmp/code-server.tar.gz -C /opt/code-server --strip-components=1

# No built-in AI/agent features (IDE-009, IDE-011): the Chat panel, the Copilot extension and the
# sign-in extensions that go with it are removed here, while the tree is still writable. The script
# fails the build if the release layout changed and the panel could come back.
COPY strip-ai.mjs /tmp/strip-ai.mjs
RUN /opt/code-server/lib/node /tmp/strip-ai.mjs /opt/code-server/lib/vscode

# Display-language packs (Spanish and Portuguese-Brazil; English is built in). They come from Open
# VSX at build time, pinned by version and sha256 (the IDE has no marketplace at run time), and are
# unpacked as extension folders that the entrypoint seeds and registers (`langpacks.mjs`). A pack that
# fails stops the build (the loop alone returns the last pack's status), and the build checks at the
# end that both languages are there.
ARG LANGPACK_VERSION=1.131.0
ARG LANGPACK_ES_SHA256=f08326d86e11ae4a6486b3217aa27eaaecf8f4bdd2597ac1fb450f9d346bebda
ARG LANGPACK_PT_BR_SHA256=31cd674f7ae6f10cfb05f882f7bc01fe4e4e3cf9049bcaea4617338a537256e7
RUN apt-get update \
 && apt-get install -y --no-install-recommends unzip \
 && rm -rf /var/lib/apt/lists/* \
 && mkdir -p /opt/tpi/langpacks \
 && for pack in "es:vscode-language-pack-es:${LANGPACK_ES_SHA256}" "pt-br:vscode-language-pack-pt-BR:${LANGPACK_PT_BR_SHA256}"; do \
      lang="${pack%%:*}"; rest="${pack#*:}"; name="${rest%%:*}"; sha="${rest#*:}"; \
      curl -fsSL -o "/tmp/${lang}.vsix" \
        "https://open-vsx.org/api/MS-CEINTL/${name}/${LANGPACK_VERSION}/file/MS-CEINTL.${name}-${LANGPACK_VERSION}.vsix" \
      && echo "${sha}  /tmp/${lang}.vsix" | sha256sum -c - \
      && unzip -q "/tmp/${lang}.vsix" "extension/*" -d "/tmp/${lang}" \
      && mv "/tmp/${lang}/extension" "/opt/tpi/langpacks/ms-ceintl.${name}-${LANGPACK_VERSION}" \
      && rm -rf "/tmp/${lang}" "/tmp/${lang}.vsix" \
      || exit 1; \
    done \
 && /opt/code-server/lib/node -e ' \
      const { readFileSync, readdirSync } = require("node:fs"); \
      const dir = "/opt/tpi/langpacks"; \
      const ids = readdirSync(dir).flatMap((name) => \
        JSON.parse(readFileSync(`${dir}/${name}/package.json`, "utf8")).contributes?.localizations?.map((l) => l.languageId) ?? []); \
      for (const id of ["es", "pt-br"]) if (!ids.includes(id)) { console.error(`language pack ${id} missing`); process.exit(1); }'

# Java code completion (the Language Support for Java extension by Red Hat, EPL-2.0). From Open VSX at
# build time, the linux-x64 build pinned by version and sha256 like the language packs (the IDE has no
# marketplace at run time). It brings its own JRE to run the language server, so the image gets no JDK
# for the student. It goes with code-server's built-in extensions, not to /opt/tpi/extensions: the
# entrypoint copies that folder into the student's tmpfs on every start, and this one is ~190 MB.
# Its settings (offline, no build into the workspace, no telemetry) are in settings.json.
ARG JAVA_EXTENSION_VERSION=1.58.0
ARG JAVA_EXTENSION_SHA256=45049a2273c78814287fb31a45255e5ce1fdbe34161bb9f1ba8f62a6aa84bdfc
RUN curl -fsSL -o /tmp/java.vsix \
      "https://open-vsx.org/api/redhat/java/linux-x64/${JAVA_EXTENSION_VERSION}/file/redhat.java-${JAVA_EXTENSION_VERSION}@linux-x64.vsix" \
 && echo "${JAVA_EXTENSION_SHA256}  /tmp/java.vsix" | sha256sum -c - \
 && unzip -q /tmp/java.vsix "extension/*" -d /tmp/java \
 && mv /tmp/java/extension /opt/code-server/lib/vscode/extensions/redhat.java \
 && rm -rf /tmp/java /tmp/java.vsix \
 && test -x /opt/code-server/lib/vscode/extensions/redhat.java/jre/*/bin/java \
 && ln -s "$(echo /opt/code-server/lib/vscode/extensions/redhat.java/jre/*)" /opt/code-server/lib/vscode/extensions/redhat.java/jre-current

# C# code completion: "C#" by muhammad-sammy (the MIT build of Microsoft's C# extension that Open VSX
# carries) with its Roslyn language server, and the .NET Install Tool it depends on (MIT). Both pinned
# like the Java extension. Neither brings a .NET SDK: the IDE reads the SDK and the NuGet packages of
# the session's own C# toolchain image, read-only (see /opt/tpi/dotnet below and settings.json), so the
# language server loads the project with exactly the SDK that builds it. The debugger (.debugger) is
# removed: a program runs through the Runner, never inside the IDE. The archive keeps owner-only
# execute bits (0744), so group and others get the owner's bits: the student runs the server.
# The extension installs its debugger and WebAssembly bridge at run time into its own (read-only)
# folder: an `install.Lock` (what it checks) marks them as present, so it does not try and log failures;
# a debug session still finds no debugger. Roslyn's MEF cache goes to /tmp (the entrypoint creates it).
# They are NOT built-in extensions: they live in /opt/tpi/dotnet-extensions and the entrypoint links
# them into the student's extensions only when the SDK is mounted. Without it (a Docker command line
# older than 28.1, or no C# toolchain) the extension would try to download .NET and show errors.
ARG CSHARP_EXTENSION_VERSION=2.160.9-g01198ecc1f
ARG CSHARP_EXTENSION_SHA256=3be755b4ccdb2a31d435910b6ff6c13ca34993ba085202f939be97a674fc0189
ARG DOTNET_RUNTIME_EXTENSION_VERSION=3.2.0
ARG DOTNET_RUNTIME_EXTENSION_SHA256=a4cff5409f66e3827ee2c6a727ae59382290a182a653ca0f9ac97c63536ee541
RUN curl -fsSL -o /tmp/csharp.vsix \
      "https://open-vsx.org/api/muhammad-sammy/csharp/linux-x64/${CSHARP_EXTENSION_VERSION}/file/muhammad-sammy.csharp-${CSHARP_EXTENSION_VERSION}@linux-x64.vsix" \
 && echo "${CSHARP_EXTENSION_SHA256}  /tmp/csharp.vsix" | sha256sum -c - \
 && curl -fsSL -o /tmp/dotnet-runtime.vsix \
      "https://open-vsx.org/api/ms-dotnettools/vscode-dotnet-runtime/${DOTNET_RUNTIME_EXTENSION_VERSION}/file/ms-dotnettools.vscode-dotnet-runtime-${DOTNET_RUNTIME_EXTENSION_VERSION}.vsix" \
 && echo "${DOTNET_RUNTIME_EXTENSION_SHA256}  /tmp/dotnet-runtime.vsix" | sha256sum -c - \
 && unzip -q /tmp/csharp.vsix "extension/*" extension.vsixmanifest -d /tmp/csharp \
 && mv /tmp/csharp/extension.vsixmanifest /tmp/csharp/extension/.vsixmanifest \
 && unzip -q /tmp/dotnet-runtime.vsix "extension/*" -d /tmp/dotnet-runtime \
 && rm -rf /tmp/csharp/extension/.debugger \
 && mkdir -p /opt/tpi/dotnet-extensions \
 && mv /tmp/csharp/extension "/opt/tpi/dotnet-extensions/muhammad-sammy.csharp-${CSHARP_EXTENSION_VERSION}" \
 && mv /tmp/dotnet-runtime/extension "/opt/tpi/dotnet-extensions/ms-dotnettools.vscode-dotnet-runtime-${DOTNET_RUNTIME_EXTENSION_VERSION}" \
 && rm -rf /tmp/csharp /tmp/dotnet-runtime /tmp/csharp.vsix /tmp/dotnet-runtime.vsix \
 && chmod -R go=u-w /opt/tpi/dotnet-extensions \
 && cd "/opt/tpi/dotnet-extensions/muhammad-sammy.csharp-${CSHARP_EXTENSION_VERSION}" \
 && mkdir .debugger .vswebassemblybridge \
 && touch .debugger/install.Lock .vswebassemblybridge/install.Lock \
 && ln -s /tmp/tpi-roslyn-cache .roslyn/cache \
 && cd / \
 && test -x "/opt/tpi/dotnet-extensions/muhammad-sammy.csharp-${CSHARP_EXTENSION_VERSION}/.roslyn/Microsoft.CodeAnalysis.LanguageServer"

# ---------------------------------------------------------------------------
# Stage 2: runtime image.
# ---------------------------------------------------------------------------
FROM ${BASE_IMAGE}
ARG CODE_SERVER_VERSION=4.140.0
ARG TPI_IDE_VERSION=0.2.0
ARG JAVA_EXTENSION_VERSION=1.58.0
ARG CSHARP_EXTENSION_VERSION=2.160.9-g01198ecc1f
LABEL org.opencontainers.image.title="tpi-ide" \
      org.opencontainers.image.version="${TPI_IDE_VERSION}" \
      tpi.ide.code-server.version="${CODE_SERVER_VERSION}" \
      tpi.ide.telemetry-agent="2" \
      tpi.ide.deadline-upload="1" \
      tpi.ide.language-packs="es,pt-br" \
      tpi.ide.java-extension="redhat.java@${JAVA_EXTENSION_VERSION}" \
      tpi.ide.csharp-extension="muhammad-sammy.csharp@${CSHARP_EXTENSION_VERSION}"

# git + CA certs, and ICU for the C# language server (without it .NET runs culture-invariant and the
# design-time build warns about every localized resource of every NuGet package). No docker CLI, no sudo.
RUN apt-get update \
 && apt-get install -y --no-install-recommends git ca-certificates libicu72 \
 && rm -rf /var/lib/apt/lists/*

COPY --from=fetch /opt/code-server /opt/code-server
# The display-language packs, next to the other bundled extensions (root-owned, read-only for student).
COPY --from=fetch /opt/tpi/langpacks/ /opt/tpi/extensions/
# The C# extensions, linked by the entrypoint only when the session mounts a .NET SDK.
COPY --from=fetch /opt/tpi/dotnet-extensions/ /opt/tpi/dotnet-extensions/
RUN ln -s /opt/code-server/bin/code-server /usr/local/bin/code-server

# Users:
#  - student  (uid 1000): unprivileged, owns /workspace.
#  - tpiagent (uid 1001): separate system user; its private dir is not readable by student.
RUN groupadd --gid 1000 student \
 && useradd --uid 1000 --gid 1000 --create-home --home-dir /home/student --shell /bin/bash student \
 && groupadd --system --gid 1001 tpiagent \
 && useradd --system --uid 1001 --gid 1001 --no-create-home --home-dir /var/lib/tpi-agent --shell /usr/sbin/nologin tpiagent \
 && mkdir -p /workspace /var/lib/tpi-agent /opt/code-server/lib/vscode/extensions/tpi.telemetry-capture-1.0.0 /opt/code-server/lib/vscode/extensions/tpi.tutor-1.0.0 /opt/code-server/lib/vscode/extensions/tpi.language-support-1.0.0 /opt/code-server/lib/vscode/extensions/tpi.assistant-1.0.0 /opt/tpi/maven-repository /opt/tpi/csharp-toolchain \
 && chown student:student /workspace \
 && chown student:student /opt/tpi/maven-repository \
 && chmod 0755 /workspace \
 && chown tpiagent:tpiagent /var/lib/tpi-agent \
 && chmod 0700 /var/lib/tpi-agent \
 && ln -s /opt/tpi/csharp-toolchain/usr/share/dotnet /opt/tpi/dotnet \
 && ln -s /opt/tpi/csharp-toolchain/opt/tpi/nuget /opt/tpi/nuget

# The TPI extensions (telemetry capture, assistant, tutor, language support) are code-server built-in
# extensions: root-owned and read-only under lib/vscode/extensions, so the student cannot uninstall them.
# /opt/tpi/extensions only keeps the display-language packs the entrypoint seeds into the user dir.
# Strip every setuid/setgid bit so there is no escalation path (IDE-003).
RUN find / -xdev -type f \( -perm -4000 -o -perm -2000 \) -exec chmod a-s {} + \
 && test -z "$(find / -xdev -type f \( -perm -4000 -o -perm -2000 \) -print)"

COPY --chmod=0755 entrypoint.sh /usr/local/bin/tpi-ide-entrypoint
# Default user settings seeded on every start (AI features off, see entrypoint.sh). Root-owned.
COPY --chmod=0644 settings.json /opt/tpi/settings.json
# Remote (Machine) settings: the Java language server's JVM options (see entrypoint.sh).
COPY --chmod=0644 machine-settings.json /opt/tpi/machine-settings.json
# Maven settings of the Java language server: offline, over the session's Maven repository volume that
# the app mounts read-only at /opt/tpi/maven-repository (the toolchains fill it). The empty directory
# above is the student's so that Docker gives the new volume that ownership; the IDE never writes it.
COPY --chmod=0644 maven-settings.xml /opt/tpi/maven-settings.xml
# Registers the language packs and sets the display language (see entrypoint.sh).
COPY --chmod=0644 langpacks.mjs /opt/tpi/langpacks.mjs

# Runner bridge and client (RUN-001, IDE-014). The bridge is started by the app with `docker exec` as
# tpiagent; `tpi-run` (and the `mvn`, `npm`, `npx`, `ng` and `dotnet` shims) is what the student runs. They use
# code-server's bundled Node, so no extra runtime and no Docker CLI/socket is added. Root-owned,
# read-only for student.
COPY --chmod=0755 runner/tpi-bridge.mjs /opt/tpi/bridge/tpi-bridge.mjs
COPY --chmod=0755 runner/tpi-run.mjs /opt/tpi/runner/tpi-run.mjs
COPY --chmod=0644 runner/tpi-run-args.mjs /opt/tpi/runner/tpi-run-args.mjs
COPY --chmod=0755 runner/tpi-run /usr/local/bin/tpi-run
COPY --chmod=0755 runner/mvn /usr/local/bin/mvn
# `java`, `javac` and `jar` for the student's terminal: shims over the JDK of the Maven toolchain (there is no
# JDK in the IDE image). The Java language server keeps using the JRE bundled with its extension.
COPY --chmod=0755 runner/java /usr/local/bin/java
COPY --chmod=0755 runner/javac /usr/local/bin/javac
COPY --chmod=0755 runner/jar /usr/local/bin/jar
# `npm` and `npx` for the Node toolchain. There is deliberately no `node` shim: code-server's own Node
# must stay the one that `node` means inside the IDE.
COPY --chmod=0755 runner/npm /usr/local/bin/npm
COPY --chmod=0755 runner/npx /usr/local/bin/npx
# `ng` is `npx ng`: the project's Angular CLI, in the Node toolchain like any npx.
COPY --chmod=0755 runner/ng /usr/local/bin/ng
COPY --chmod=0755 runner/dotnet /usr/local/bin/dotnet
COPY --chmod=0755 runner/git-control.mjs /opt/tpi/runner/git-control.mjs
COPY --chmod=0755 agent-build/telemetry-agent.mjs /opt/tpi/agent/telemetry-agent.mjs
COPY --chmod=0644 agent-build/tpi.telemetry-capture-1.0.0/package.json /opt/code-server/lib/vscode/extensions/tpi.telemetry-capture-1.0.0/package.json
COPY --chmod=0644 agent-build/tpi.telemetry-capture-1.0.0/extension.js /opt/code-server/lib/vscode/extensions/tpi.telemetry-capture-1.0.0/extension.js
COPY --chmod=0644 agent-build/tpi.tutor-1.0.0/package.json /opt/code-server/lib/vscode/extensions/tpi.tutor-1.0.0/package.json
COPY --chmod=0644 agent-build/tpi.tutor-1.0.0/extension.js /opt/code-server/lib/vscode/extensions/tpi.tutor-1.0.0/extension.js
# Restarts the TypeScript server after an npm install, so completion knows the new packages.
COPY --chmod=0644 agent-build/tpi.language-support-1.0.0/package.json /opt/code-server/lib/vscode/extensions/tpi.language-support-1.0.0/package.json
COPY --chmod=0644 agent-build/tpi.language-support-1.0.0/extension.js /opt/code-server/lib/vscode/extensions/tpi.language-support-1.0.0/extension.js
# The command titles per display language (`package.nls.json`, `package.nls.es.json`, `package.nls.pt-br.json`).
COPY --chmod=0644 agent-build/tpi.telemetry-capture-1.0.0/package.nls*.json /opt/code-server/lib/vscode/extensions/tpi.telemetry-capture-1.0.0/
COPY --chmod=0644 agent-build/tpi.tutor-1.0.0/package.nls*.json /opt/code-server/lib/vscode/extensions/tpi.tutor-1.0.0/
COPY --chmod=0644 agent-build/tpi.language-support-1.0.0/package.nls*.json /opt/code-server/lib/vscode/extensions/tpi.language-support-1.0.0/
COPY --chmod=0644 agent-build/tpi.assistant-1.0.0/package.json /opt/code-server/lib/vscode/extensions/tpi.assistant-1.0.0/package.json
COPY --chmod=0644 agent-build/tpi.assistant-1.0.0/extension.js /opt/code-server/lib/vscode/extensions/tpi.assistant-1.0.0/extension.js
COPY --chmod=0644 agent-build/tpi.assistant-1.0.0/package.nls*.json /opt/code-server/lib/vscode/extensions/tpi.assistant-1.0.0/
# The assistant robot: a script drawn over the workbench. Its name carries a content hash (code-server caches
# static files for a year), `overlay.json` says which, and `patch-workbench.mjs` adds the <script> to
# workbench.html. It fails the build if the layout of the release changed; the tree stays read-only for the student.
# COPY --chmod applies one mode to the folder and its files: 0644 on a folder removes the search bit, so the
# student could not list it and the script answered 404. The folder is set back to 0755 right after the copy.
COPY --chmod=0644 agent-build/tpi-overlay/ /opt/code-server/lib/vscode/out/vs/code/browser/tpi/
RUN chmod 0755 /opt/code-server/lib/vscode/out/vs/code/browser/tpi
COPY patch-workbench.mjs /tmp/patch-workbench.mjs
RUN /opt/code-server/lib/node /tmp/patch-workbench.mjs /opt/code-server/lib/vscode /opt/code-server/lib/vscode/out/vs/code/browser/tpi/overlay.json \
 && rm /tmp/patch-workbench.mjs

# No marketplace / telemetry / update checks (IDE-009 groundwork).
# The .NET variables are for the C# language server over the SDK the app mounts at /opt/tpi/dotnet:
# no telemetry or first-run banner (the cultures come from the image's ICU, above).
ENV EXTENSIONS_GALLERY="{}" \
    DOTNET_CLI_TELEMETRY_OPTOUT=1 \
    DOTNET_NOLOGO=1 \
    DOTNET_SKIP_FIRST_TIME_EXPERIENCE=1 \
    HOME=/home/student \
    SHELL=/bin/bash \
    TPI_IDE_PORT=8443

USER 1000:1000
WORKDIR /workspace
EXPOSE 8443
ENTRYPOINT ["/usr/local/bin/tpi-ide-entrypoint"]
