# syntax=docker/dockerfile:1
#
# The TPI Assessment App (Electron) in a Linux container, shown as a native window through WSLg on
# Windows (Docker Desktop, WSL2 backend). See docs/container-mode.md for the docker run command, the
# verified matrix and the security notes.
#
# Build from the repository root, naming the environment the image is for (REQUIRED):
#   docker build --platform=linux/amd64 -f docker/desktop/Dockerfile --build-arg TPI_ENV=demo-local -t tpi-desktop-container:demo .
#
# TPI_ENV selects apps/desktop/packaging/environments/<name>.json. Its backend and web URLs are
# BAKED into the app bundle (the `container` runtime flavour): the student's `-e` cannot change them.
# A placeholder environment (production.json today) stops the build. A demo environment
# ("demo": true, demo-local) builds the `container-demo` variant: fixture repository, plain http to a
# loopback mock backend, the local `*:dev` platform images already on the Docker host, and a DEMO
# label in the window. Any other environment pulls the platform images by digest from the image lock.

ARG NODE_IMAGE=node:24-alpine
ARG RUNTIME_IMAGE=debian:bookworm-slim
ARG DOCKER_CLI_VERSION=29.8.0
# sha256 of docker-${DOCKER_CLI_VERSION}.tgz (x86_64). Bump both together: the build stops on a mismatch.
ARG DOCKER_CLI_SHA256=cc21815cf1e2efed867dc9c8b96b46ffed8ea176ffab32b0aacb54726ded8f25

# --- build: npm ci (also downloads the LINUX Electron binary) + electron-vite build -------------
FROM ${NODE_IMAGE} AS build
WORKDIR /src
COPY package.json package-lock.json ./
COPY packages/core/package.json packages/core/
COPY packages/contracts/package.json packages/contracts/
COPY agent/package.json agent/
COPY apps/desktop/package.json apps/desktop/
RUN npm ci --no-audit --no-fund
# The electron package has no postinstall: download the LINUX x64 binary explicitly (checked
# against the checksums.json the package ships). The host's Windows binary is never reused.
RUN ELECTRON_INSTALL_PLATFORM=linux ELECTRON_INSTALL_ARCH=x64 node node_modules/electron/install.js \
 && test -x node_modules/electron/dist/electron
COPY tsconfig.base.json ./
COPY packages packages
COPY agent agent
COPY apps/desktop apps/desktop
# The tutorial's sample is inlined into the main bundle with `?raw` at build time: its sources must
# exist in this stage (the bundle does not read them at run time).
COPY images/ide/samples/hello-maven images/ide/samples/hello-maven
# Every workspace: the renderer resolves @tpi/contracts through its built package entry. The
# container flavour is a build-time marker (TPI_RUNTIME=container inlines the environment file);
# the build fails on a missing, invalid or placeholder environment.
ARG TPI_ENV
RUN test -n "${TPI_ENV}" \
      || { echo 'Set --build-arg TPI_ENV=<name> (apps/desktop/packaging/environments/<name>.json).' >&2; exit 1; } \
 && TPI_RUNTIME=container TPI_ENV="${TPI_ENV}" npm run build \
 && node -e "const e = require('./apps/desktop/packaging/environments/' + process.argv[1] + '.json'); process.stdout.write((e.demo === true ? 'container-demo' : 'container') + '\n')" "${TPI_ENV}" > /src/runtime-flavour

# --- deps: the runtime dependencies of the desktop app --------------------------------------------
# electron-vite leaves `dependencies` (web-tree-sitter, tree-sitter-wasms: the API scanner) external
# in the main bundle, so the runtime image needs them in node_modules next to the app. Only the
# production dependencies of the desktop workspace; no Electron binary, no dev tooling.
FROM ${NODE_IMAGE} AS deps
WORKDIR /src
COPY package.json package-lock.json ./
COPY packages/core/package.json packages/core/
COPY packages/contracts/package.json packages/contracts/
COPY agent/package.json agent/
COPY apps/desktop/package.json apps/desktop/
RUN npm ci --omit=dev --workspace=@tpi/desktop --ignore-scripts --no-audit --no-fund

# --- docker: the static docker CLI client only (no daemon) -------------------------------------
FROM ${NODE_IMAGE} AS docker-cli
ARG DOCKER_CLI_VERSION
ARG DOCKER_CLI_SHA256
RUN wget -q -O /tmp/docker.tgz \
      "https://download.docker.com/linux/static/stable/x86_64/docker-${DOCKER_CLI_VERSION}.tgz" \
 && echo "${DOCKER_CLI_SHA256}  /tmp/docker.tgz" | sha256sum -c - \
 && tar -xzf /tmp/docker.tgz -C /tmp docker/docker \
 && /tmp/docker/docker --version

# --- runtime: Chromium/GTK runtime libraries + Electron + the built app ------------------------
FROM ${RUNTIME_IMAGE}
RUN apt-get update \
 && apt-get install -y --no-install-recommends \
      ca-certificates \
      fonts-dejavu-core \
      libasound2 \
      libatk-bridge2.0-0 \
      libcups2 \
      libdrm2 \
      libgbm1 \
      libgtk-3-0 \
      libnss3 \
      libx11-xcb1 \
      libxcomposite1 \
      libxdamage1 \
      libxkbcommon0 \
      libxrandr2 \
      libxss1 \
      libxshmfence1 \
      x11-utils \
 && rm -rf /var/lib/apt/lists/*
COPY --from=docker-cli /tmp/docker/docker /usr/local/bin/docker
COPY --from=build /src/node_modules/electron/dist /opt/electron
# app.getAppPath() is /app/apps/desktop; the app finds the repository root two levels up (the
# fixture repository of the demo variant lives there; a non-demo build never reads it).
COPY --from=build /src/apps/desktop/package.json /app/apps/desktop/package.json
COPY --from=build /src/apps/desktop/out /app/apps/desktop/out
# Resolved from /app/apps/desktop/out/main by walking up to /app/node_modules.
COPY --from=deps /src/node_modules /app/node_modules
COPY docker/desktop/check-runtime-deps.cjs /tmp/check-runtime-deps.cjs
# Smoke check: the image must be able to resolve what the main bundle imports at runtime (this
# crashed the app at startup with "Cannot find module 'web-tree-sitter'"). Electron runs it as plain
# Node; the build stops when a runtime dependency or its WASM file is missing.
RUN ELECTRON_RUN_AS_NODE=1 /opt/electron/electron /tmp/check-runtime-deps.cjs \
      /app/apps/desktop /app/apps/desktop/out/main \
 && rm /tmp/check-runtime-deps.cjs
COPY mock-server/fixtures/repository /app/mock-server/fixtures/repository
# The entrypoint reads it: only container-demo accepts arguments after the image name.
COPY --from=build /src/runtime-flavour /usr/local/share/tpi/runtime-flavour
COPY docker/desktop/entrypoint.sh /usr/local/bin/tpi-desktop
COPY docker/desktop/as-app-user.sh /usr/local/bin/tpi-as-app-user
# The app user (uid 1000; APP_CONTAINER_UID in packages/core/src/app-container-hardening.ts). /data
# belongs to it so a fresh named volume mounted there inherits that owner. No setuid sandbox helper:
# Chromium uses its namespace sandbox (docs/container-mode.md, "Hardening").
RUN chmod 0755 /usr/local/bin/tpi-desktop /usr/local/bin/tpi-as-app-user \
 && groupadd --gid 1000 tpi \
 && useradd --uid 1000 --gid 1000 --home-dir /home/tpi --no-create-home --shell /usr/sbin/nologin tpi \
 && mkdir -p /data /home/tpi \
 && chown 1000:1000 /data /home/tpi \
 && rm -f /opt/electron/chrome-sandbox
ARG TPI_ENV
# TPI_RUNTIME is the image-level marker; the app checks it against the build-time one and reports a
# disagreement (the build-time marker always wins).
ENV TPI_RUNTIME=container \
    NODE_ENV=production \
    HOME=/home/tpi \
    ELECTRON_DISABLE_SECURITY_WARNINGS=1
LABEL org.tpi.runtime="container" \
      org.tpi.environment="${TPI_ENV}"
ENTRYPOINT ["/usr/local/bin/tpi-desktop"]
