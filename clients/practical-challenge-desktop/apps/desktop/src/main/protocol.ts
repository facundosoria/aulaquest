import {
  LAUNCH_SCHEME,
  buildLaunchUri,
  buildReviewLaunchUri,
  launchSchemeFor,
} from '@tpi/contracts';

/** The OS scheme the container app registers (DSK-001, CON-205); the microVM app has its own. */
export const PROTOCOL_SCHEME = LAUNCH_SCHEME;

/** The OS scheme the app of an execution runtime registers. */
export function protocolSchemeFor(runtime: 'docker' | 'vm'): string {
  return launchSchemeFor(runtime);
}

/**
 * Container mode: `docker run -e TPI_PAIRING_CODE=XXXX-XXXX ...` stands in for the browser opening
 * `tpi-assessment://pair?code=XXXX-XXXX`, since a containerized app cannot receive an OS link.
 */
export const PAIRING_CODE_ENV = 'TPI_PAIRING_CODE';

/**
 * Container mode of a teacher review: `docker run -e TPI_REVIEW_CODE=XXXX-XXXX ...` stands in for
 * `tpi-assessment://review?code=XXXX-XXXX`. A review code never becomes a pairing link, and the
 * review launches its own controller.
 */
export const REVIEW_CODE_ENV = 'TPI_REVIEW_CODE';

/** Ticket that goes with the review code; the same pair the web hands out. */
export const REVIEW_TICKET_ENV = 'TPI_REVIEW_TICKET';

/**
 * Reads `TPI_REVIEW_CODE` or `TPI_PAIRING_CODE` once and turns it into the link it stands for, so it
 * takes the exact path of a link: the strict parser of the contracts validates the code (an invalid one
 * is rejected like a bad link) and the host is always `review` or `pair`. A review code wins when both
 * are present, but only for the container scheme: the microVM app has no reviewer mode and ignores it.
 * Both variables are removed from `env` so the processes the app spawns (the docker CLI) never inherit
 * the code. The code is never logged.
 */
export function takeLaunchUriFromEnv(
  env: Record<string, string | undefined>,
  scheme: string = PROTOCOL_SCHEME,
): string | undefined {
  const review = takeCode(env, REVIEW_CODE_ENV);
  const ticket = takeCode(env, REVIEW_TICKET_ENV);
  const pairing = takeCode(env, PAIRING_CODE_ENV);
  // Reviewer mode exists only in the container app: the microVM build ignores the review code.
  if (review !== undefined && scheme === PROTOCOL_SCHEME) {
    return buildReviewLaunchUri(review, ticket);
  }
  return pairing === undefined ? undefined : buildLaunchUri(pairing, scheme);
}

/**
 * Reads and removes a code from the environment.
 * @param env the process environment
 * @param name the variable that carries the code
 * @returns the trimmed code, or undefined when the variable is absent or blank
 */
function takeCode(env: Record<string, string | undefined>, name: string): string | undefined {
  const raw = env[name];
  // eslint-disable-next-line @typescript-eslint/no-dynamic-delete -- the code must leave the env
  delete env[name];
  const code = raw?.trim() ?? '';
  return code === '' ? undefined : code;
}

/**
 * Finds the pairing link in a command line (Windows and Linux deliver it in `argv`). It only
 * selects the candidate string; whether it is a valid `pair` link is decided by the strict parser
 * of the contracts. Nothing from the link is ever opened or executed.
 */
export function findLaunchUri(
  argv: readonly string[],
  scheme: string = PROTOCOL_SCHEME,
): string | undefined {
  const prefix = `${scheme}:`.toLowerCase();
  return argv.find((arg) => arg.toLowerCase().startsWith(prefix));
}

/** The part of Electron's `app` the registration needs. */
export interface ProtocolApp {
  setAsDefaultProtocolClient(protocol: string, path?: string, args?: string[]): boolean;
}

export interface ProtocolRegistrationOptions {
  readonly isPackaged: boolean;
  /** `process.execPath`. */
  readonly execPath: string;
  /** `app.getAppPath()`: the directory Electron is started on in development. */
  readonly appPath: string;
  /**
   * Development only: extra command line switches the OS passes when it starts the app for a link,
   * e.g. a custom `--user-data-dir`, so that instance shares the data dir (and the single instance
   * lock) of the running one and the link reaches it.
   */
  readonly extraArgs?: readonly string[];
  /** The scheme to register; the container app's one when omitted. */
  readonly scheme?: string;
}

/**
 * Registers `tpi-assessment://` with the OS. A packaged app registers itself; in development the
 * OS must start `electron <appPath> <link>`, so the executable and the app path are given
 * explicitly (otherwise the OS would start a bare Electron with no app).
 */
export function registerProtocolClient(
  app: ProtocolApp,
  options: ProtocolRegistrationOptions,
): boolean {
  const scheme = options.scheme ?? PROTOCOL_SCHEME;
  return options.isPackaged
    ? app.setAsDefaultProtocolClient(scheme)
    : app.setAsDefaultProtocolClient(scheme, options.execPath, [
        options.appPath,
        ...(options.extraArgs ?? []),
      ]);
}
