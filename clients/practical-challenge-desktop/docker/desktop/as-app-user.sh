#!/bin/sh
# Runs a command as the app user (uid/gid 1000, docs/container-mode.md "Hardening"), adding the
# group that owns the mounted Docker socket so the app can drive the host's daemon without root.
# The socket's group is read at start because it differs between setups (Docker Desktop mounts it
# as root:root 0660, a Linux engine uses its `docker` group). Needs CAP_SETUID and CAP_SETGID
# (`--cap-add`); after the switch the process has no capabilities, and no-new-privileges keeps it so.
#
# Usage: tpi-as-app-user <command> [args...]
set -eu

if [ "$(id -u)" != 0 ]; then
  exec "$@"
fi

socket=/var/run/docker.sock
if [ -S "$socket" ]; then
  groups="--groups=$(stat -c %g /var/run/docker.sock)"
else
  groups=--clear-groups
fi

# A dry run first: once `exec` replaced this shell nobody could explain a failure.
if ! setpriv --reuid=1000 --regid=1000 "$groups" --inh-caps=-all -- true 2>/dev/null; then
  echo 'TPI Assessment cannot start: it could not switch to its unprivileged user. Copy the docker command again from the course page: it must include --cap-add=SETUID --cap-add=SETGID.' >&2
  exit 5
fi
exec setpriv --reuid=1000 --regid=1000 "$groups" --inh-caps=-all -- "$@"
