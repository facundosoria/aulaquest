#!/bin/sh
# Entrypoint of the containerized app (container runtime flavour, see docs/container-mode.md).
# Extra arguments are refused (exit 6) except in the demo image, which passes them to Electron. The flavour and the backend URLs are baked into the app
# bundle at build time; TPI_RUNTIME (set by the image) is only cross-checked by the app.
#
# Hardening (docs/container-mode.md, "Hardening"): started as root only to switch to uid 1000 with
# the Docker socket's group (tpi-as-app-user); Electron runs WITH Chromium's namespace sandbox,
# which needs user namespaces (`--security-opt=seccomp=unconfined`, Docker's default profile
# refuses them). Without a usable sandbox the app does not start: it never falls back to
# --no-sandbox.
# --ozone-platform=x11: WSLg's XWayland; TPI_OZONE_PLATFORM=wayland tries native Wayland instead.
# --disable-gpu: no /dev/dxg in the container, so there is no GPU to use; software rendering.
# Exit codes: 3 no display, 4 no browser sandbox, 6 unexpected arguments, 7 unused (was the invalid
# browser port of the removed browser mode), 8 browser mode (TPI_UI=web) refused.
set -eu

# What the student's command may NOT change (docs/container-mode.md, "Security notes"): variables
# that would turn Electron into plain Node, attach a debugger, load a renderer from elsewhere or point
# the Docker CLI at another daemon are dropped, and the data directory is always /data.
unset NODE_OPTIONS ELECTRON_RUN_AS_NODE ELECTRON_RENDERER_URL \
  DOCKER_HOST DOCKER_CONTEXT DOCKER_CONFIG DOCKER_TLS_VERIFY DOCKER_CERT_PATH TPI_USER_DATA_DIR

# Nothing may follow the image name in a real image: extra arguments would reach Electron
# (--remote-debugging-port, --inspect, --no-sandbox, --user-data-dir...). Only the demo image
# (container-demo, baked at build time in a read-only file) accepts them, for local evidence.
flavour=container
if [ -r /usr/local/share/tpi/runtime-flavour ]; then
  read -r flavour </usr/local/share/tpi/runtime-flavour || flavour=container
fi
if [ "$#" -gt 0 ] && [ "$flavour" != container-demo ]; then
  echo 'TPI Assessment cannot start: unexpected arguments after the image name.' >&2
  echo 'Copy the docker command again from the course page and run it unchanged: nothing may follow the image name.' >&2
  exit 6
fi

# Browser mode (TPI_UI=web) is no longer supported: the app is only shown as a native window.
if [ "${TPI_UI:-}" = web ]; then
  echo 'TPI Assessment cannot start: browser mode is no longer supported.' >&2
  echo 'Start the container with the window command instead (see docs/container-mode.md).' >&2
  exit 8
fi

if [ "$(id -u)" = 0 ]; then
  exec /usr/local/bin/tpi-as-app-user "$0" "$@"
fi

# The display pre-check (requirement `display`): without a reachable X server Electron prints
# "Missing X server or $DISPLAY" and exits before any window or check exists, so the student would
# see nothing useful. Tell them what to do instead (same text as DISPLAY_REMEDIATION in
# packages/core/src/container-checks.ts; a unit test keeps both equal; the network display text is
# DISPLAY_REMEDIATION_NETWORK there).
if [ "${TPI_OZONE_PLATFORM:-x11}" = x11 ]; then
  display_number=''
  network_host=''
  case "${DISPLAY:-}" in
    :[0-9]* | unix:[0-9]*)
      display_number=${DISPLAY#*:}
      display_number=${display_number%%.*}
      ;;
    ?*:[0-9]*)
      # A network display (XQuartz on macOS): <host>:<n>[.<s>] is the X server at <host>:6000+<n>.
      network_host=${DISPLAY%:*}
      display_number=${DISPLAY##*:}
      display_number=${display_number%%.*}
      ;;
  esac
  case "$display_number" in
    *[!0-9]*) display_number='' ;;
  esac
  if [ -n "$network_host" ]; then
    # Run the X11 handshake and authorization as the same app user as Electron.
    if [ -z "$display_number" ] ||
      ! timeout 3 xdpyinfo -display "$DISPLAY" >/dev/null 2>&1; then
      echo 'TPI Assessment cannot start: no display.' >&2
      echo 'The app cannot reach the X server at the display it was given. On macOS install XQuartz, open XQuartz > Settings > Security and enable "Allow connections from network clients", restart XQuartz, run "xhost +localhost" in a Terminal, then run the docker command again.' >&2
      exit 3
    fi
  elif [ -z "$display_number" ] || [ ! -S "/tmp/.X11-unix/X$display_number" ]; then
    echo 'TPI Assessment cannot start: no display.' >&2
    echo 'The app cannot reach the Windows display (WSLg). In PowerShell run "wsl --update", then "wsl --shutdown", restart Docker Desktop and run the docker command again. WSLg needs Windows 10 21H2 or newer, or Windows 11, and the docker command must include the WSLg options (-e DISPLAY=:0 and the /run/desktop/mnt/host/wslg mounts).' >&2
    exit 3
  fi
fi

# The sandbox pre-check: Chromium would abort with "No usable sandbox!" (same text as
# SANDBOX_REMEDIATION in packages/core/src/app-container-hardening.ts).
if ! unshare --user true 2>/dev/null; then
  echo 'TPI Assessment cannot start: no browser sandbox.' >&2
  echo 'The app cannot start its browser sandbox. Copy the docker command again from the course page: it must include --security-opt=seccomp=unconfined (Docker blocks the sandbox without it). If it does, update Docker Desktop and WSL ("wsl --update") and try again.' >&2
  exit 4
fi

exec /opt/electron/electron \
  --ozone-platform="${TPI_OZONE_PLATFORM:-x11}" \
  --disable-gpu \
  --disable-dev-shm-usage \
  --user-data-dir=/data \
  /app/apps/desktop \
  "$@"
