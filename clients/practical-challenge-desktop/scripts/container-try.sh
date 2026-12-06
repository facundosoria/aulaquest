#!/usr/bin/env bash
# Try the containerized Assessment App (demo), then clean up: the bash twin of
# scripts/container-try.ps1 for Git Bash on Windows. (From a WSL distro it needs its own `npm ci` in
# that distro, since node_modules holds platform-specific esbuild binaries; not verified.)
#
#   bash scripts/container-try.sh [--rebuild | --no-build] [--stack maven|node|composed]
#
# --rebuild builds the demo image again; --no-build never builds (a missing image stops the try with
# the build command). Without either, a missing image is built (several minutes the first time).
# --stack node makes the mock deliver the Node stack (alias `node`) instead of the Maven one;
# --stack composed delivers the Java + Node stack of HU23-C (aliases `maven` and `node`). While
# the try waits, `H` copies the sample project of the stack (hello-node for node and composed,
# hello-maven for maven) into the workspace of the running IDE, so `cd hello-node && npm ci && npm test`
# can be tried at once.
#
# Starts the mock backend on this computer (port 8089), mints a pairing code, prints the ready
# `docker run` (bash form) and waits for Enter (or Ctrl+C). Then it stops the demo app container
# (only when it runs the demo image), removes the containers, networks and volumes of the sessions
# the try's mock created (label tpi.session=<their ids>, nothing else), removes the try's data volume
# and stops the mock. Nothing else is touched. See docs/container-mode.md.
set -u

repo=$(cd "$(dirname "$0")/.." && pwd)
# TPI_TRY_IMAGE: another tag of a demo build (the default is the one the docs build).
image=${TPI_TRY_IMAGE:-tpi-desktop-container:demo}
app=tpi-desktop
volume=tpi-try-data
port=8089
state_dir="$repo/out/try"
mock_bundle="$state_dir/mock-server.mjs"
printer_bundle="$state_dir/print-run-command.mjs"
label=tpi.session
# No global MSYS_NO_PATHCONV: node and docker build need Git Bash to convert the /c/... paths of
# this repository. The printed command carries its own MSYS_NO_PATHCONV=1 for the WSLg mounts.
# On Linux (a native desktop) the printed command shows the app as a window through X11 instead; on
# macOS it shows the window through XQuartz (X11 over TCP). The kit never runs `xhost` itself: it
# relaxes X access control, so the student runs it knowingly.

die() {
  echo "$*" >&2
  exit 1
}

build_mode=auto
sample=hello-maven
usage='usage: bash scripts/container-try.sh [--rebuild | --no-build] [--stack maven|node|composed]'
while [ $# -gt 0 ]; do
  case "$1" in
    --rebuild) build_mode=always ;;
    --no-build) build_mode=never ;;
    --stack)
      case "${2:-}" in
        maven) ;;
        node | composed) sample=hello-node ;;
        *) die "$usage" ;;
      esac
      # The mock reads MOCK_STACK; without --stack maven the environment is left as it is.
      [ "${2}" = maven ] || export MOCK_STACK="${2}"
      shift
      ;;
    *) die "$usage" ;;
  esac
  shift
done

# The ids of the sessions the try's mock created (the tpi.session label values of the demo's
# containers, networks and volumes), one per line.
mock_session_ids() {
  local state rest
  state=$(curl -fsS --max-time 3 "http://127.0.0.1:$port/__mock/state" 2>/dev/null) || return 0
  rest=$state
  while [[ $rest =~ \"sessionId\":\"([A-Za-z0-9-]+)\" ]]; do
    echo "${BASH_REMATCH[1]}"
    rest=${rest#*"${BASH_REMATCH[0]}"}
  done
}

# Copies the sample project into /workspace of the running IDE of this try's sessions, as the student
# (uid 1000, so the files stay editable from the IDE and writable by the toolchain). Nothing outside
# the IDE containers labelled with a session of this try's mock is touched.
copy_sample() {
  local session id copied=0
  for session in $(mock_session_ids); do
    for id in $(docker ps -q --no-trunc --filter "label=$label=$session" --filter label=tpi.role=ide); do
      if tar -C "$repo/images/ide/samples" -cf - "$sample" \
        | docker exec -i --user 1000:1000 "$id" tar -xf - -C /workspace; then
        echo "Copied $sample to /workspace/$sample. In the IDE terminal: cd $sample"
        copied=1
      fi
    done
  done
  [ "$copied" = 1 ] || echo 'No running IDE of this try found yet: wait for the editor and try again.'
}

mock_pid=''
created_volume=0
cleaned=0
cleanup() {
  [ "$cleaned" = 1 ] && return
  cleaned=1
  echo
  # Asked before anything stops: only this try's mock knows its sessions.
  local ids=''
  [ -n "$mock_pid" ] && ids=$(mock_session_ids)
  local environment
  if environment=$(docker container inspect --format '{{index .Config.Labels "org.tpi.environment"}}' "$app" 2>/dev/null); then
    if [ "$environment" = demo-local ]; then
      echo "Stopping the demo app ($app)..."
      docker stop --time 30 "$app" >/dev/null 2>&1
      docker rm -f "$app" >/dev/null 2>&1
    else
      echo "Left alone: the container $app is not the demo image (environment '$environment')."
    fi
  fi
  local removed=0 session id
  for session in $ids; do
    for id in $(docker ps -aq --no-trunc --filter "label=$label=$session"); do
      docker rm -f "$id" >/dev/null && removed=$((removed + 1))
    done
    for id in $(docker network ls -q --no-trunc --filter "label=$label=$session"); do
      docker network rm "$id" >/dev/null && removed=$((removed + 1))
    done
    for id in $(docker volume ls -q --filter "label=$label=$session"); do
      docker volume rm "$id" >/dev/null && removed=$((removed + 1))
    done
  done
  echo "Removed $removed container(s), network(s) and volume(s) of the try's sessions."
  [ "$created_volume" = 1 ] && docker volume rm "$volume" >/dev/null 2>&1
  if [ -n "$mock_pid" ]; then
    kill "$mock_pid" 2>/dev/null && echo 'Mock backend stopped.'
    wait "$mock_pid" 2>/dev/null
  fi
  rm -f "$state_dir/state.sh"
  echo 'Clean.'
}

# --- 1. prerequisites ---------------------------------------------------------------------------
docker version --format '{{.Server.Version}}' >/dev/null 2>&1 \
  || die 'Docker is not running (or not installed). Start Docker Desktop and try again.'
[ -e "$state_dir/state.json" ] || [ -e "$state_dir/state.sh" ] \
  && die 'A previous try was not cleaned up (or one is running): run scripts/container-try-cleanup.ps1 first.'
(echo >"/dev/tcp/127.0.0.1/$port") 2>/dev/null \
  && die "Port $port is already in use (another mock backend?). Stop it and try again."
docker container inspect "$app" >/dev/null 2>&1 \
  && die "A container named $app exists. Close the app (or run: docker stop $app) and try again."
docker volume inspect "$volume" >/dev/null 2>&1 \
  && die "The volume $volume already exists (left by an earlier try?). Remove it with: docker volume rm $volume"
for dev in tpi-ide:dev tpi-egress-proxy:dev tpi-editor-gateway:dev; do
  docker image inspect "$dev" >/dev/null 2>&1 \
    || die "The demo needs the image $dev. Build it first: npm run ide:build; npm run egress:build; npm run editor-gateway:build"
  [ "$(docker image inspect --format '{{.Architecture}}' "$dev")" = amd64 ] \
    || die "$dev is not linux/amd64. Rebuild the demo services: npm run ide:build; npm run egress:build; npm run editor-gateway:build"
done
[ -d "$repo/node_modules/esbuild" ] || die 'Install the dependencies first: npm ci'

# --- 2. the app image ---------------------------------------------------------------------------
image_missing=0
docker image inspect "$image" >/dev/null 2>&1 || image_missing=1
[ "$image_missing" = 1 ] && [ "$build_mode" = never ] \
  && die "The image $image is missing. Build it first (from the repository root): docker build --platform=linux/amd64 -f docker/desktop/Dockerfile --build-arg TPI_ENV=demo-local -t $image ."
if [ "$build_mode" = always ] || [ "$image_missing" = 1 ]; then
  echo "Building $image. This may take several minutes (the first build downloads Electron and Debian packages); later builds take seconds. Use --no-build to skip building."
  docker build --platform=linux/amd64 -f "$repo/docker/desktop/Dockerfile" --build-arg TPI_ENV=demo-local -t "$image" "$repo" \
    || die "The build of $image failed (see above)."
fi
[ "$(docker image inspect --format '{{.Architecture}}' "$image")" = amd64 ] \
  || die "$image is not linux/amd64. Rebuild it explicitly: bash scripts/container-try.sh --rebuild"
image_id=$(docker image inspect --format '{{.Id}}' "$image")
[ "$(docker image inspect --format '{{index .Config.Labels "org.tpi.environment"}}' "$image")" = demo-local ] \
  || die "$image is not a demo build: the try needs --build-arg TPI_ENV=demo-local."

# --- 3. mock backend + pairing code -------------------------------------------------------------
mkdir -p "$state_dir"
esbuild="$repo/node_modules/esbuild/bin/esbuild"
"$esbuild" "$repo/mock-server/src/main.ts" --bundle --platform=node --format=esm \
  --tsconfig="$repo/mock-server/tsconfig.json" --outfile="$mock_bundle" --log-level=warning \
  || die 'The mock backend could not be built.'
"$esbuild" "$repo/mock-server/src/try-run-command-main.ts" --bundle --platform=node --format=esm \
  --tsconfig="$repo/mock-server/tsconfig.json" --outfile="$printer_bundle" --log-level=warning \
  || die 'The command printer could not be built.'

# From here on the try owns tpi-try-data (it did not exist, checked above).
created_volume=1
trap cleanup EXIT
trap 'exit 130' INT TERM
node "$mock_bundle" >"$state_dir/mock.log" 2>&1 &
mock_pid=$!
# A marker for scripts/container-try-cleanup.ps1 if this shell dies before cleaning up.
echo "mock_pid=$mock_pid" >"$state_dir/state.sh"

new_code() {
  local minted
  for _ in $(seq 1 40); do
    minted=$(curl -fsS -X POST -H 'content-type: application/json' -d '{}' \
      "http://127.0.0.1:$port/__mock/pairing-code" 2>/dev/null)
    if [[ $minted =~ \"code\":\"([A-Z0-9-]+)\" ]]; then
      echo "${BASH_REMATCH[1]}"
      return 0
    fi
    sleep 0.5
  done
  return 1
}

# --- 4. the command ------------------------------------------------------------------------------
# On a Linux desktop the window is the host's X11 display: the printed command carries the host name
# and the X authority file (XAUTHORITY, else ~/.Xauthority) that the container mounts read-only.
ui_args=()
if [ "$(uname -s)" = Linux ]; then
  xauthority=${XAUTHORITY:-}
  [ -n "$xauthority" ] && [ -f "$xauthority" ] || xauthority="$HOME/.Xauthority"
  [ -f "$xauthority" ] \
    || die 'No X authority file found (XAUTHORITY or ~/.Xauthority): the app window needs a graphical Linux session. Log in to a desktop session and try again.'
  ui_args=(--ui x11 --hostname "$(hostname)" --xauthority "$xauthority")
elif [ "$(uname -s)" = Darwin ]; then
  [ -x /opt/X11/bin/xhost ] || command -v xhost >/dev/null 2>&1 \
    || die 'XQuartz is not installed: the app window on macOS needs it. Install it from https://www.xquartz.org (or: brew install --cask xquartz), open it once, and try again.'
  ui_args=(--ui xquartz)
fi

# On macOS the container runs in Docker Desktop's Linux VM and draws on XQuartz over TCP.
xquartz_prerequisites() {
  echo
  echo 'macOS window (XQuartz). Before you run the command below:'
  echo '  1. Install XQuartz (https://www.xquartz.org, or: brew install --cask xquartz) and open it.'
  echo '  2. In XQuartz, open Settings > Security and enable "Allow connections from network clients".'
  echo '  3. Quit and open XQuartz again.'
  echo '  4. In a Terminal run: xhost +localhost'
  echo '     (this kit does not run it for you: it lets local connections draw on your X server).'
  echo 'Not verified on every Mac; the image is linux/amd64, so Apple Silicon runs it under emulation.'
}

show_command() {
  local code command
  code=$(new_code) || die "The mock backend did not answer (see $state_dir/mock.log)."
  command=$(node "$printer_bundle" --image "$image_id" --code "$code" --volume "$volume" --shell bash --layout multi ${ui_args[@]+"${ui_args[@]}"}) \
    || die 'The docker command could not be built.'
  echo
  echo "Mock backend running on http://127.0.0.1:$port. Pairing code (valid 5 minutes, single use): $code"
  if [ "$(uname -s)" = Darwin ]; then
    xquartz_prerequisites
    echo
    echo 'Then paste this in ANOTHER Terminal window:'
  else
    echo
    echo 'Paste this in ANOTHER terminal (Git Bash, or any terminal on Linux), or run the PowerShell kit for the PowerShell form:'
  fi
  echo
  echo "$command"
  echo
  echo 'The app window appears; accept the consent and wait for the editor. Close the app window when done.'
}

show_command
while :; do
  echo
  read -r -p "Press Enter here to clean up (it also stops the app if it is still open), type N and Enter for a new pairing code (when the app says the pairing did not complete), or H and Enter to copy $sample into the running IDE " answer || break
  case "$answer" in
    h | H)
      copy_sample
      continue
      ;;
    n | N) ;;
    *) break ;;
  esac
  if docker container inspect "$app" >/dev/null 2>&1; then
    echo "Close the app window first (or run: docker stop $app), then type N again."
    continue
  fi
  show_command
done
