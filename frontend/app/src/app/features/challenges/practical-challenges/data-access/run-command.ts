/**
 * The `docker run` that starts the desktop assessment app in container mode.
 *
 * Port of `buildRunCommand` from `tpi-practical-challenge-desktop`
 * (`packages/core/src/run-command.ts`, contract in `docs/run-command-contract.md`). The web cannot
 * import that package, so this copy keeps the same tokens, quoting and validation, and its spec
 * carries the same golden commands: if the desktop changes the command, both must change together.
 *
 * Every value is validated against a closed character set, so no token can carry whitespace or a
 * shell metacharacter, whatever shell the student pastes the command into.
 */

/** The fixed container name: a second `docker run` fails with "name already in use" (by design). */
export const APP_CONTAINER_NAME = 'tpi-desktop';

/** The app's data volume: install id, session and telemetry buffer survive between runs. */
export const DEFAULT_DATA_VOLUME = 'tpi-desktop-data';

export type RunCommandShell = 'powershell' | 'cmd' | 'bash';

export interface RunCommandInput {
  /** `<repository>@sha256:<64 hex>` (registry image) or `sha256:<64 hex>` (a local image id). */
  readonly imageRef: string;
  /** The code of the backend's `pairing-codes` response (`XXXX-XXXX`). */
  readonly pairingCode: string;
  /** theme:view:palette:accent, captured by the web when opening the app. */
  readonly appearance?: string;
  /** The app's data volume; `tpi-desktop-data` when absent. */
  readonly volumeName?: string;
  /** Only `--add-host=<host>:<ip or host-gateway>` and `--pull=always|missing|never`. */
  readonly extraArgs?: readonly string[];
}

export type RunCommandErrorCode =
  | 'invalid-pairing-code'
  | 'image-not-pinned'
  | 'invalid-image-reference'
  | 'invalid-volume-name'
  | 'extra-arg-not-allowed';

export interface RunCommandError {
  /** The page translates it (`attemptLaunch.commandError.<code>`); it never echoes the rejected value. */
  readonly code: RunCommandErrorCode;
}

export interface RunCommand {
  readonly shell: RunCommandShell;
  /** One line, safest to copy. */
  readonly singleLine: string;
  /** Grouped lines with the shell's continuation character, easier to read. */
  readonly multiLine: string;
}

export type RunCommandResult<T> =
  | { readonly ok: true; readonly value: T }
  | { readonly ok: false; readonly error: RunCommandError };

/** Same alphabet as the backend's codes: no `0`, `1`, `I`, `O`. */
const PAIRING_CODE_PATTERN = /^[A-HJ-NP-Z2-9]{4}-[A-HJ-NP-Z2-9]{4}$/;

/** Flags that confine the app container (desktop `app-container-hardening.ts`), in order. */
const APP_CONTAINER_HARDENING: readonly (readonly string[])[] = [
  ['--cap-drop=ALL', '--cap-add=SETUID', '--cap-add=SETGID'],
  ['--security-opt=no-new-privileges'],
  ['--security-opt=seccomp=unconfined'],
  ['--read-only'],
  [
    '--tmpfs=/tmp:rw,nosuid,nodev,size=256m',
    '--tmpfs=/home/tpi:rw,nosuid,nodev,noexec,size=64m,uid=1000,gid=1000,mode=0700',
  ],
  ['--shm-size=64m'],
  ['--memory-reservation=512m', '--memory=2g', '--memory-swap=2g', '--pids-limit=1024'],
  ['--stop-timeout=20'],
];

const fail = (code: RunCommandErrorCode): RunCommandResult<never> => ({
  ok: false,
  error: { code },
});

const DIGEST = /^sha256:[0-9a-f]{64}$/;
/** A path component of Docker's reference grammar (lowercase, separators `.`, `_`, `__`, `-`). */
const COMPONENT = '[a-z0-9]+(?:(?:\\.|_|__|-+)[a-z0-9]+)*';
const REPOSITORY = new RegExp(`^(?:${COMPONENT}(?::[0-9]{1,5})?/)?${COMPONENT}(?:/${COMPONENT})*$`);
const MAX_REPOSITORY = 255;
const VOLUME = /^[A-Za-z0-9][A-Za-z0-9_.-]{0,63}$/;
const HOST = '[A-Za-z0-9](?:[A-Za-z0-9.-]{0,251}[A-Za-z0-9])?';
const ADD_HOST = new RegExp(`^--add-host=(${HOST}):(host-gateway|[0-9]{1,3}(?:\\.[0-9]{1,3}){3})$`);
/** The relays of the app reach the host through this name: only Docker's own gateway may back it. */
const HOST_ALIAS = 'host.docker.internal';

function allowedExtraArg(arg: string): boolean {
  if (/^--pull=(?:always|missing|never)$/.test(arg)) return true;
  const match = ADD_HOST.exec(arg);
  if (match === null) return false;
  const [, name = '', address = ''] = match;
  if (name.toLowerCase() === HOST_ALIAS) return address === 'host-gateway';
  return address === 'host-gateway' || address.split('.').every(octet => Number(octet) <= 255);
}

function checkImage(imageRef: string): RunCommandErrorCode | undefined {
  if (DIGEST.test(imageRef)) return undefined;
  const at = imageRef.lastIndexOf('@');
  if (at < 0) return 'image-not-pinned';
  const repository = imageRef.slice(0, at);
  if (!DIGEST.test(imageRef.slice(at + 1))) return 'image-not-pinned';
  if (repository.length > MAX_REPOSITORY || !REPOSITORY.test(repository)) {
    return 'invalid-image-reference';
  }
  return undefined;
}

/** The argument groups after `docker`, one group per printed line. */
function argGroups(input: RunCommandInput): RunCommandResult<readonly (readonly string[])[]> {
  if (!PAIRING_CODE_PATTERN.test(input.pairingCode)) return fail('invalid-pairing-code');
  const imageProblem = checkImage(input.imageRef);
  if (imageProblem !== undefined) return fail(imageProblem);
  const volume = input.volumeName ?? DEFAULT_DATA_VOLUME;
  if (!VOLUME.test(volume)) return fail('invalid-volume-name');
  // Cosmetic preferences must never prevent starting an assessment.
  const appearance =
    input.appearance?.trim() === input.appearance &&
    /^(light|dark):(arcade|sober):(electric|neon):(default|[0-9a-fA-F]{6})$/.test(
      input.appearance ?? '',
    )
      ? input.appearance
      : undefined;
  const extra = input.extraArgs ?? [];
  if (!extra.every(allowedExtraArg)) {
    return fail('extra-arg-not-allowed');
  }

  return {
    ok: true,
    value: [
      ['run', '--rm', '--name', APP_CONTAINER_NAME],
      ...APP_CONTAINER_HARDENING,
      [
        '-e',
        'DISPLAY=:0',
        '-e',
        'WAYLAND_DISPLAY=wayland-0',
        '-e',
        'XDG_RUNTIME_DIR=/mnt/wslg/runtime-dir',
      ],
      [
        '-v',
        '/run/desktop/mnt/host/wslg/.X11-unix:/tmp/.X11-unix',
        '-v',
        '/run/desktop/mnt/host/wslg:/mnt/wslg',
      ],
      ['-v', '/var/run/docker.sock:/var/run/docker.sock'],
      ['-v', `${volume}:/data`],
      ['-e', `TPI_PAIRING_CODE=${input.pairingCode}`],
      ...(appearance === undefined ? [] : [['-e', `TPI_APPEARANCE=${appearance}`]]),
      ...(extra.length === 0 ? [] : [extra]),
      [input.imageRef],
    ],
  };
}

/**
 * The validated argument vector after `docker`.
 * @param input image, code and optional volume and flags
 * @returns the arguments, or the reason they were refused
 */
export function runCommandArgs(input: RunCommandInput): RunCommandResult<readonly string[]> {
  const groups = argGroups(input);
  return groups.ok ? { ok: true, value: groups.value.flat() } : groups;
}

/** Tokens that need no quoting in any of the three shells. */
const PLAIN = /^[A-Za-z0-9_./:=+-]+$/;
/** What may appear at all after validation; anything else is a programming error here. */
const ALLOWED = /^[A-Za-z0-9_./:=+,@-]+$/;

function quote(token: string, shell: RunCommandShell): string {
  if (!ALLOWED.test(token)) throw new Error('run command token outside the allowed character set');
  if (PLAIN.test(token)) return token;
  // `,` and `@` are plain for cmd and bash; PowerShell can read them as array or splat syntax, so
  // single quotes (literal, nothing inside them is special) keep the token as it is.
  return shell === 'powershell' ? `'${token}'` : token;
}

const CONTINUATION: Readonly<Record<RunCommandShell, string>> = {
  powershell: '`',
  cmd: '^',
  bash: '\\',
};

/**
 * The command for one shell; `MSYS_NO_PATHCONV=1` keeps Git Bash from rewriting the Linux paths.
 * @param input image, code and optional volume and flags
 * @param shell the shell the student pastes it into
 * @returns the command in one line and in grouped lines, or the reason it was refused
 */
export function buildRunCommand(
  input: RunCommandInput,
  shell: RunCommandShell,
): RunCommandResult<RunCommand> {
  const groups = argGroups(input);
  if (!groups.ok) return groups;
  const prefix = shell === 'bash' ? 'MSYS_NO_PATHCONV=1 docker' : 'docker';
  const lines = groups.value.map(group => group.map(token => quote(token, shell)).join(' '));
  const [first = '', ...rest] = lines;
  const all = [`${prefix} ${first}`, ...rest.map(line => `  ${line}`)];
  return {
    ok: true,
    value: {
      shell,
      singleLine: all.map(line => line.trim()).join(' '),
      multiLine: all
        .map((line, index) => (index === all.length - 1 ? line : `${line} ${CONTINUATION[shell]}`))
        .join('\n'),
    },
  };
}

/**
 * The command that downloads the app image once, before requesting a code: the first download
 * can take longer than the validity of a code.
 * @param imageRef pinned image reference
 * @param shell the shell the student pastes it into
 * @returns `docker pull <image>` quoted for the shell, or undefined for an invalid reference or a
 *          local image id (already on the computer, nothing to download)
 */
export function buildPullCommand(imageRef: string, shell: RunCommandShell): string | undefined {
  if (DIGEST.test(imageRef) || checkImage(imageRef) !== undefined) return undefined;
  return `docker pull ${quote(imageRef, shell)}`;
}
