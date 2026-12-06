/**
 * The `docker run` that starts the Assessment App in container mode (docs/run-command-contract.md).
 * Pure: the web page (or the try-it kit) gives the image reference and the pairing code and prints
 * the result for the student's shell. Every value is validated against a closed character set, so no
 * token can carry whitespace or a shell metacharacter, whatever shell the student pastes it into.
 */
import { PAIRING_CODE_PATTERN, err, ok, type Result } from '@tpi/contracts';
import { APP_CONTAINER_HARDENING } from './app-container-hardening';
import { isValidAppearance } from './appearance';

/** The fixed container name: a second `docker run` fails with "name already in use" (by design). */
export const APP_CONTAINER_NAME = 'tpi-desktop';
export const DEFAULT_DATA_VOLUME = 'tpi-desktop-data';

/**
 * The registries and repositories the app image may come from. The app container receives the
 * Docker socket, so the image reference is the gate before control of the student's Docker.
 */
export const DEFAULT_ALLOWED_IMAGE_REPOSITORIES: readonly string[] = [
  'ghcr.io/ramiroreyna421291/tpi-desktop',
];

export type RunCommandShell = 'powershell' | 'cmd' | 'bash';

export interface RunCommandInput {
  /** `<repository>@sha256:<64 hex>` (registry image) or `sha256:<64 hex>` (a local image id). */
  readonly imageRef: string;
  /**
   * Repositories a digest-pinned `imageRef` may name, compared exactly; the production repository
   * when absent. A local image id names no registry and is always accepted.
   */
  readonly allowedImageRepositories?: readonly string[];
  /** The code of the backend's `pairing-codes` response (`XXXX-XXXX`). */
  readonly pairingCode: string;
  /** theme:view:palette:accent, captured by the web when opening the app. */
  readonly appearance?: string;
  /** The app's data volume; `tpi-desktop-data` when absent. */
  readonly volumeName?: string;
  /** Only `--add-host=<host>:<ip or host-gateway>` and `--pull=always|missing|never`. */
  readonly extraArgs?: readonly string[];
  /** How the app is shown; WSLg (a Windows window) when absent. */
  readonly ui?: RunCommandUi;
}

/**
 * The app is always shown as a native window.
 * `wslg`: Windows, through WSLg's sockets (nothing to resolve on the host).
 * `x11`: a Linux desktop, through its own X11 socket. The caller resolves and passes the host's
 * `hostname` (the X authority cookie is bound to it), the absolute path of the `xauthority` file to
 * mount read-only, and optionally the `display` (`:0` when absent).
 * `xquartz`: macOS, through the X server XQuartz listens on over TCP. The container runs in Docker
 * Desktop's Linux VM, so there is no socket to mount: the `display` (`host.docker.internal:0` when
 * absent) is a network display, and the image is `linux/amd64` only.
 */
export type RunCommandUi =
  | { readonly kind: 'wslg' }
  | {
      readonly kind: 'x11';
      readonly hostname: string;
      readonly xauthority: string;
      readonly display?: string;
    }
  | { readonly kind: 'xquartz'; readonly display?: string };

export type RunCommandErrorCode =
  | 'invalid-pairing-code'
  | 'image-not-pinned'
  | 'invalid-image-reference'
  | 'image-repository-not-allowed'
  | 'invalid-volume-name'
  | 'extra-arg-not-allowed'
  | 'invalid-hostname'
  | 'invalid-xauthority'
  | 'invalid-display'
  | 'invalid-network-display';

export interface RunCommandError {
  readonly code: RunCommandErrorCode;
  /** A sentence for the page; it never repeats the rejected value. */
  readonly message: string;
}

export interface RunCommand {
  readonly shell: RunCommandShell;
  /** One line, safest to copy. */
  readonly singleLine: string;
  /** Grouped lines with the shell's continuation character, easier to read. */
  readonly multiLine: string;
}

const MESSAGES: Readonly<Record<RunCommandErrorCode, string>> = {
  'invalid-pairing-code':
    'The pairing code is not valid: it must be two groups of four characters, like 7KQX-M2XP.',
  'image-not-pinned':
    'The app image must be pinned by digest (<repository>@sha256:<64 hex>) or be a local image id (sha256:<64 hex>).',
  'invalid-image-reference':
    'The app image reference has characters or a shape that a docker command must not contain.',
  'image-repository-not-allowed':
    'The app image comes from a repository this app does not trust; use the image the page gave you.',
  'invalid-volume-name':
    'The data volume name must start with a letter or digit and use only letters, digits, "_", "." and "-" (64 at most).',
  'extra-arg-not-allowed':
    'Only --add-host=<host>:<address> and --pull=always|missing|never can be added to the command.',
  'invalid-hostname':
    'The host name must use only letters, digits, "." and "-", and start and end with a letter or digit (253 characters at most).',
  'invalid-xauthority':
    'The X authority file must be an X authority file such as ~/.Xauthority: an absolute path made only of letters, digits and "_", ".", "/", ":", "=", "+", ",", "@", "-", with no ".." segment, whose name is .Xauthority, .Xauthority-<suffix>, .mutter-Xwaylandauth.<suffix> or xauth_<suffix>.',
  'invalid-display': 'The X display must look like :0 or :0.0 (digits only).',
  'invalid-network-display':
    'The X display must look like host.docker.internal:0 (a host name or address, a colon, and digits).',
};

const fail = (code: RunCommandErrorCode): Result<never, RunCommandError> =>
  err({ code, message: MESSAGES[code] });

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
  return address === 'host-gateway' || address.split('.').every((octet) => Number(octet) <= 255);
}

const HOSTNAME = /^[A-Za-z0-9](?:[A-Za-z0-9.-]*[A-Za-z0-9])?$/;
const MAX_HOSTNAME = 253;
const DISPLAY = /^:[0-9]+(?:\.[0-9]+)?$/;
const NETWORK_DISPLAY = /^[A-Za-z0-9](?:[A-Za-z0-9.-]*[A-Za-z0-9])?:[0-9]{1,3}(?:\.[0-9]{1,3})?$/;
const DEFAULT_NETWORK_DISPLAY = `${HOST_ALIAS}:0`;

/** The file names X servers give the authority cookie: `~/.Xauthority`, mutter, `xauth`. */
const XAUTHORITY_NAME =
  /^(?:\.Xauthority(?:-[A-Za-z0-9._-]+)?|\.mutter-Xwaylandauth\.[A-Za-z0-9._-]+|xauth_[A-Za-z0-9._-]+)$/;

/** GDM's own file, whose bare name `Xauthority` is only trusted in this exact location. */
const GDM_XAUTHORITY = /^\/run\/user\/[0-9]+\/gdm\/Xauthority$/;

function validXauthority(path: string): boolean {
  if (!ALLOWED.test(path) || !path.startsWith('/')) return false;
  const segments = path.split('/');
  if (segments.includes('..')) return false;
  return GDM_XAUTHORITY.test(path) || XAUTHORITY_NAME.test(segments.at(-1) ?? '');
}

function checkImage(
  imageRef: string,
  allowedRepositories: readonly string[],
): RunCommandErrorCode | undefined {
  if (DIGEST.test(imageRef)) return undefined;
  const at = imageRef.lastIndexOf('@');
  if (at < 0) return 'image-not-pinned';
  const repository = imageRef.slice(0, at);
  if (!DIGEST.test(imageRef.slice(at + 1))) return 'image-not-pinned';
  if (repository.length > MAX_REPOSITORY || !REPOSITORY.test(repository)) {
    return 'invalid-image-reference';
  }
  return allowedRepositories.includes(repository) ? undefined : 'image-repository-not-allowed';
}

/** The argument groups after `docker`, one group per printed line. */
function argGroups(
  input: RunCommandInput,
): Result<readonly (readonly string[])[], RunCommandError> {
  if (!PAIRING_CODE_PATTERN.test(input.pairingCode)) return fail('invalid-pairing-code');
  const imageProblem = checkImage(
    input.imageRef,
    input.allowedImageRepositories ?? DEFAULT_ALLOWED_IMAGE_REPOSITORIES,
  );
  if (imageProblem !== undefined) return fail(imageProblem);
  const volume = input.volumeName ?? DEFAULT_DATA_VOLUME;
  if (!VOLUME.test(volume)) return fail('invalid-volume-name');
  const safeAppearance =
    input.appearance !== undefined && isValidAppearance(input.appearance)
      ? input.appearance
      : undefined;
  const extra = input.extraArgs ?? [];
  if (!extra.every(allowedExtraArg)) {
    return fail('extra-arg-not-allowed');
  }

  const ui = input.ui ?? { kind: 'wslg' };
  let uiGroups: readonly (readonly string[])[];
  if (ui.kind === 'x11') {
    const display = ui.display ?? ':0';
    if (ui.hostname.length > MAX_HOSTNAME || !HOSTNAME.test(ui.hostname)) {
      return fail('invalid-hostname');
    }
    if (!validXauthority(ui.xauthority)) return fail('invalid-xauthority');
    if (!DISPLAY.test(display)) return fail('invalid-display');
    uiGroups = [
      ['--hostname', ui.hostname],
      ['-e', `DISPLAY=${display}`, '-e', 'XAUTHORITY=/tmp/.Xauthority'],
      ['-v', `${ui.xauthority}:/tmp/.Xauthority:ro`, '-v', '/tmp/.X11-unix:/tmp/.X11-unix'],
    ];
  } else if (ui.kind === 'xquartz') {
    const display = ui.display ?? DEFAULT_NETWORK_DISPLAY;
    const host = display.slice(0, display.lastIndexOf(':'));
    if (host.length > MAX_HOSTNAME || !NETWORK_DISPLAY.test(display)) {
      return fail('invalid-network-display');
    }
    uiGroups = [['--platform=linux/amd64'], ['-e', `DISPLAY=${display}`]];
  } else {
    uiGroups = [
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
    ];
  }

  return ok([
    ['run', '--rm', '--name', APP_CONTAINER_NAME],
    ...APP_CONTAINER_HARDENING.map((flag) => flag.args),
    ...uiGroups,
    ['-v', '/var/run/docker.sock:/var/run/docker.sock'],
    ['-v', `${volume}:/data`],
    ['-e', `TPI_PAIRING_CODE=${input.pairingCode}`],
    ...(safeAppearance === undefined ? [] : [['-e', `TPI_APPEARANCE=${safeAppearance}`]]),
    ...(extra.length === 0 ? [] : [extra]),
    [input.imageRef],
  ]);
}

/** The validated argument vector after `docker` (for a program that runs it without a shell). */
export function runCommandArgs(input: RunCommandInput): Result<readonly string[], RunCommandError> {
  const groups = argGroups(input);
  return groups.ok ? ok(groups.value.flat()) : groups;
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

/** The command for one shell; `MSYS_NO_PATHCONV=1` keeps Git Bash from rewriting the Linux paths. */
export function buildRunCommand(
  input: RunCommandInput,
  shell: RunCommandShell,
): Result<RunCommand, RunCommandError> {
  const groups = argGroups(input);
  if (!groups.ok) return groups;
  const prefix = shell === 'bash' ? 'MSYS_NO_PATHCONV=1 docker' : 'docker';
  const lines = groups.value.map((group) => group.map((token) => quote(token, shell)).join(' '));
  const [first = '', ...rest] = lines;
  const all = [`${prefix} ${first}`, ...rest.map((line) => `  ${line}`)];
  return ok({
    shell,
    singleLine: all.map((line) => line.trim()).join(' '),
    multiLine: all
      .map((line, index) => (index === all.length - 1 ? line : `${line} ${CONTINUATION[shell]}`))
      .join('\n'),
  });
}

/** What Docker prints when `tpi-desktop` already exists, and what the page should say instead. */
export const NAME_IN_USE_ERROR = `Conflict. The container name "/${APP_CONTAINER_NAME}" is already in use`;
export const NAME_IN_USE_MESSAGE = `The app is already running on this computer. Use its window, or close it. If no window is visible, run "docker stop ${APP_CONTAINER_NAME}", wait until it returns, and paste the command again.`;
