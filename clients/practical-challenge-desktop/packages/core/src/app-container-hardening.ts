/**
 * Hardening of the APP container (container mode, docs/container-mode.md): the `docker run` flags
 * that confine the Electron app which drives the student's Docker daemon. Pure data, shared by the
 * run command builder, the docs and the Docker integration test that asserts them with
 * `docker inspect`.
 *
 * The image starts as root ONLY to read the Docker socket's group and switch to uid 1000 with that
 * group (docker/desktop/as-app-user.sh); Electron then runs without capabilities and with
 * Chromium's own sandbox.
 */

/** The unprivileged user of the image (docker/desktop/Dockerfile). */
export const APP_CONTAINER_UID = 1000;

export interface HardeningFlag {
  /** Single-token arguments, each safe in PowerShell, cmd and bash without quoting. */
  readonly args: readonly string[];
  /** What the flag buys (rendered in docs/container-mode.md). */
  readonly why: string;
}

export const APP_CONTAINER_HARDENING: readonly HardeningFlag[] = [
  {
    args: ['--cap-drop=ALL', '--cap-add=SETUID', '--cap-add=SETGID'],
    why: 'No Linux capabilities except the two the entrypoint needs to switch from root to uid 1000 with the Docker socket group; after the switch the process has none (effective and permitted sets empty).',
  },
  {
    args: ['--security-opt=no-new-privileges'],
    why: 'No process in the container can gain privileges through setuid binaries or file capabilities, so the switch to uid 1000 cannot be undone.',
  },
  {
    args: ['--security-opt=seccomp=unconfined'],
    why: "Lets Chromium build its own sandbox: Docker's default seccomp profile refuses user namespaces without CAP_SYS_ADMIN, which would force --no-sandbox. Renderers then run in their own user and PID namespaces under Chromium's stricter seccomp-bpf policy, and cannot open the Docker socket.",
  },
  {
    args: ['--read-only'],
    why: 'The image filesystem cannot be modified at run time; only /data (the volume) and the tmpfs mounts below are writable.',
  },
  {
    args: [
      '--tmpfs=/tmp:rw,nosuid,nodev,size=256m',
      '--tmpfs=/home/tpi:rw,nosuid,nodev,noexec,size=64m,uid=1000,gid=1000,mode=0700',
    ],
    why: "Scratch space in memory, gone when the container stops: /tmp (Chromium's shared memory files, because the entrypoint passes --disable-dev-shm-usage) and the app user's home (Docker CLI and font caches).",
  },
  {
    args: ['--shm-size=64m'],
    why: "Kept explicit at Docker's default: the entrypoint passes --disable-dev-shm-usage (docker/desktop/entrypoint.sh:96), so Chromium keeps its shared memory in /tmp, not /dev/shm.",
  },
  {
    args: ['--memory-reservation=512m', '--memory=2g', '--memory-swap=2g', '--pids-limit=1024'],
    why: 'Guarantees the app 512 MB when the Docker VM runs short of memory and caps it at 2 GB, a safety net well above the measured peak (1060 MB of cgroup memory, 595 MB anon, with the editor and a preview open); the same value for swap means no swap beyond the cap. The IDE and toolchain containers have their own limits.',
  },
  {
    args: ['--stop-timeout=20'],
    why: '`docker stop tpi-desktop` (the documented way out of "name already in use") waits 20 s before SIGKILL instead of Docker\'s 10 s, longer than the app\'s own 15 s quit deadline, so the session containers are always removed.',
  },
];

/** The flags in order, ready to place in a `docker run`. */
export function hardeningArgs(): readonly string[] {
  return APP_CONTAINER_HARDENING.flatMap((flag) => flag.args);
}

/**
 * Printed by the entrypoint when Chromium's namespace sandbox cannot start (a command without the
 * seccomp option, or a kernel without user namespaces). The app refuses to run without its sandbox.
 */
export const SANDBOX_REMEDIATION =
  'The app cannot start its browser sandbox. Copy the docker command again from the course page: it must include --security-opt=seccomp=unconfined (Docker blocks the sandbox without it). If it does, update Docker Desktop and WSL ("wsl --update") and try again.';
