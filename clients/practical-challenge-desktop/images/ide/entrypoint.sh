#!/bin/bash
# Starts code-server with a per-session secret.
#
# The plaintext secret arrives in TPI_IDE_SECRET (set by the host launcher). It is hashed
# with the argon2 module bundled in code-server and immediately removed from the environment, so the
# student terminal and child processes only ever see the hash (HASHED_PASSWORD).
# Note: code-server's `auth: password` login is what enforces the secret on every request.
set -euo pipefail

if [ -z "${TPI_IDE_SECRET:-}" ]; then
  echo "tpi-ide: TPI_IDE_SECRET is required" >&2
  exit 64
fi

# code-server has no hash CLI; use the argon2 module that ships with it (secret read from env, never argv).
HASHED_PASSWORD="$(cd /opt/code-server && ./lib/node -e 'require("argon2").hash(process.env.TPI_IDE_SECRET).then((h) => process.stdout.write(h))')"
unset TPI_IDE_SECRET
if [ -z "${HASHED_PASSWORD}" ]; then
  echo "tpi-ide: failed to hash session secret" >&2
  exit 70
fi
export HASHED_PASSWORD

# The TPI extensions are code-server built-in extensions (lib/vscode/extensions, root-owned), so the
# student cannot uninstall them. /opt/tpi/extensions only holds the display-language packs; the user
# extensions dir is on tmpfs, so seed it from that set on every start. No marketplace.
EXT_DIR="${HOME}/.local/share/code-server/extensions"
mkdir -p "${EXT_DIR}"
if [ -n "$(ls -A /opt/tpi/extensions 2>/dev/null)" ]; then
  cp -a /opt/tpi/extensions/. "${EXT_DIR}/"
fi
# C# code completion only when the app mounted the .NET SDK of the session's C# toolchain: linked, not
# copied (they are ~150 MB and the extensions dir is on tmpfs). Without the SDK they stay out, so the
# editor never tries to download .NET and shows no errors about it.
if [ -x /opt/tpi/dotnet/dotnet ]; then
  mkdir -p /tmp/tpi-roslyn-cache
  for extension in /opt/tpi/dotnet-extensions/*; do
    [ -d "${extension}" ] && ln -sfn "${extension}" "${EXT_DIR}/$(basename "${extension}")"
  done
fi

# Display language (es, en or pt-br). The language packs bundled in the image are registered every
# start (`langpacks.mjs`, the user dir is on tmpfs) and the language the app asked for is written to
# `User/argv.json`, which code-server re-reads on every page load: the app can change it later with
# `langpacks.mjs --set-language` and the student only reloads the editor. Without
# TPI_IDE_LANGUAGE the editor follows the browser, as code-server does by default. A failure here
# must never keep the editor from starting: it just stays in English.
CODE_SERVER_NODE=/opt/code-server/lib/node
USER_DATA_DIR="${HOME}/.local/share/code-server"
"${CODE_SERVER_NODE}" /opt/tpi/langpacks.mjs "${EXT_DIR}" "${USER_DATA_DIR}" \
  || echo "tpi-ide: language packs not registered" >&2
if [ -n "${TPI_IDE_LANGUAGE:-}" ]; then
  "${CODE_SERVER_NODE}" /opt/tpi/langpacks.mjs --set-language "${USER_DATA_DIR}" "${TPI_IDE_LANGUAGE}" \
    || echo "tpi-ide: display language not set" >&2
fi

# Default user settings of the IDE (IDE-009, IDE-011): every built-in AI feature off, no experiments,
# no telemetry or update checks. The web workbench only receives a trimmed product configuration
# from the server, so `product.json` defaults never reach it: user settings are what hides the
# Chat/Agent UI. The user dir is on tmpfs, so this is rewritten (pristine) on every start.
USER_SETTINGS_DIR="${HOME}/.local/share/code-server/User"
mkdir -p "${USER_SETTINGS_DIR}"
cp /opt/tpi/settings.json "${USER_SETTINGS_DIR}/settings.json"
# The telemetry agent (tpiagent) watches the AI-related user settings (IDE_AI_SETTINGS_CHANGED, consent v5),
# so the directory chain down to them must be traversable and the files readable. The student still owns
# and can edit them: the IDE is a first barrier and the change is evidence.
chmod a+rx "${HOME}" "${HOME}/.local" "${HOME}/.local/share" "${USER_DATA_DIR}" "${USER_SETTINGS_DIR}" 2>/dev/null || true
chmod a+r "${USER_SETTINGS_DIR}/settings.json" 2>/dev/null || true

# Remote ("Machine") settings: the editor runs its extensions on the server, where a setting with a
# `machine` or `machine-overridable` scope is only read from here, never from the user settings. The
# Java language server's JVM options are one: a bounded heap, and no proxy for the language server
# (it works offline; through the proxy, its own lookups of Gradle versions and JDK docs would be
# reported as blocked connections of the student). Rewritten (pristine) on every start, like the above.
MACHINE_SETTINGS_DIR="${HOME}/.local/share/code-server/Machine"
mkdir -p "${MACHINE_SETTINGS_DIR}"
cp /opt/tpi/machine-settings.json "${MACHINE_SETTINGS_DIR}/settings.json"

# Inside the container we must listen on all interfaces so Docker can forward the port.
# Loopback-only exposure is enforced on the HOST side: -p 127.0.0.1:<port>:8443.
exec code-server \
  --auth password \
  --bind-addr "0.0.0.0:${TPI_IDE_PORT:-8443}" \
  --disable-telemetry \
  --disable-update-check \
  --disable-getting-started-override \
  --user-data-dir "${HOME}/.local/share/code-server" \
  --extensions-dir "${EXT_DIR}" \
  /workspace
