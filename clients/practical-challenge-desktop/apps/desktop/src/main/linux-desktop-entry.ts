import { posix } from 'node:path';
import { LAUNCH_SCHEME } from '@tpi/contracts';

/**
 * Link handler for a development build on Linux (DSK-030).
 *
 * On Linux Electron's `setAsDefaultProtocolClient` ignores the executable and arguments it is given
 * and relies on a desktop entry, so a development build needs one written by hand. This module only
 * builds that entry and drives the user-level registration; it is never bundled into the app.
 */

/** The MIME type the OS uses for `tpi-assessment://` links. */
export const LINK_MIME_TYPE = `x-scheme-handler/${LAUNCH_SCHEME}`;

/** File name of the development entry, in the user's applications directory. */
export const DEV_ENTRY_FILE = 'tpi-assessment-dev.desktop';

/** Control characters, the replacement character and lone surrogates cannot be written safely. */
const UNWRITABLE =
  // eslint-disable-next-line no-control-regex
  /[\u0000-\u001F\u007F�]|[\uD800-\uDBFF](?![\uDC00-\uDFFF])|(?<![\uD800-\uDBFF])[\uDC00-\uDFFF]/;

/**
 * Writes one path as a single `Exec` argument, as the freedesktop Desktop Entry specification
 * requires: double quotes around it; inside, `"`, backtick, `$` and `\` get a backslash and a
 * literal `%` is written `%%`. The entry is a string value, so every backslash is then doubled
 * (a literal backslash ends up as four).
 */
export function execArg(arg: string): string {
  if (arg === '' || UNWRITABLE.test(arg)) {
    throw new Error(`Path cannot be written into a desktop entry: ${JSON.stringify(arg)}`);
  }
  const quoted = arg
    .replace(/[\\"`$]/g, (char) => `\\${char}`)
    .replace(/%/g, '%%')
    .replace(/\\/g, '\\\\');
  return `"${quoted}"`;
}

const STRING_ESCAPES: Readonly<Record<string, string>> = {
  s: ' ',
  n: '\n',
  t: '\t',
  r: '\r',
  '\\': '\\',
};

/**
 * Reads an `Exec` value back into its arguments (undoing the string escapes, then the quoting).
 * Unquoted tokens, such as the `%u` field code, are returned as written.
 */
export function parseExecLine(value: string): string[] {
  const text = value.replace(/\\(.)/g, (whole, char: string) => STRING_ESCAPES[char] ?? whole);
  const args: string[] = [];
  let i = 0;
  while (i < text.length) {
    if (text[i] === ' ') {
      i += 1;
    } else if (text[i] === '"') {
      let arg = '';
      i += 1;
      while (i < text.length && text[i] !== '"') {
        if (text[i] === '\\' && i + 1 < text.length) {
          arg += text.charAt(i + 1);
          i += 2;
        } else if (text[i] === '%' && text[i + 1] === '%') {
          arg += '%';
          i += 2;
        } else {
          arg += text.charAt(i);
          i += 1;
        }
      }
      i += 1;
      args.push(arg);
    } else {
      const end = text.indexOf(' ', i);
      const stop = end === -1 ? text.length : end;
      args.push(text.slice(i, stop));
      i = stop;
    }
  }
  return args;
}

export interface DevDesktopEntryOptions {
  /** The Electron binary of this clone (`node_modules/electron/dist/electron`). */
  readonly electronPath: string;
  /** The app directory Electron is started on (`apps/desktop`). */
  readonly appPath: string;
  /** Electron switches, written before the app path (e.g. `--no-sandbox` when the helper is not set up). */
  readonly electronArgs?: readonly string[];
  /** Extra switches the OS passes when it starts the app for a link (e.g. `--user-data-dir`). */
  readonly extraArgs?: readonly string[];
}

/** The desktop entry of a development build: starts this clone's Electron with the link. */
export function buildDevDesktopEntry(options: DevDesktopEntryOptions): string {
  const args = [
    options.electronPath,
    ...(options.electronArgs ?? []),
    options.appPath,
    ...(options.extraArgs ?? []),
  ]
    .map(execArg)
    .join(' ');
  return [
    '[Desktop Entry]',
    'Type=Application',
    'Name=TPI Assessment (development)',
    `Exec=${args} %u`,
    'NoDisplay=true',
    'Terminal=false',
    `MimeType=${LINK_MIME_TYPE};`,
    '',
  ].join('\n');
}

/** What the registration touches, injected so the unit tests need no real files or commands. */
export interface DevLinkDeps {
  readonly platform: NodeJS.Platform;
  readonly env: Readonly<Record<string, string | undefined>>;
  readonly homeDir: string;
  /** The file's text, or `undefined` when it does not exist. */
  readFile(path: string): string | undefined;
  writeFile(path: string, content: string): void;
  mkdirp(path: string): void;
  /** Deletes the file; `true` when it existed. */
  removeFile(path: string): boolean;
  /** Runs a command without a shell; never throws (a missing command is `ok: false`). */
  run(command: string, args: readonly string[]): { readonly ok: boolean };
}

export interface DevLinkOptions extends DevDesktopEntryOptions {
  readonly remove: boolean;
}

export type DevLinkResult =
  | { readonly kind: 'unsupported' }
  | { readonly kind: 'registered'; readonly entryPath: string; readonly changed: boolean }
  | { readonly kind: 'removed'; readonly entryPath: string; readonly existed: boolean };

function applicationsDir(deps: DevLinkDeps): string {
  const dataHome = deps.env['XDG_DATA_HOME'];
  const base =
    dataHome !== undefined && posix.isAbsolute(dataHome)
      ? dataHome
      : posix.join(deps.homeDir, '.local/share');
  return posix.join(base, 'applications');
}

/**
 * Registers (or removes) the development link handler for the current user. It never needs
 * `sudo`, writes only under the user's data directory and is safe to run again. On Windows and
 * macOS it does nothing: `setAsDefaultProtocolClient` already registers the app there.
 */
export function registerDevProtocol(deps: DevLinkDeps, options: DevLinkOptions): DevLinkResult {
  if (deps.platform !== 'linux') return { kind: 'unsupported' };
  const dir = applicationsDir(deps);
  const entryPath = posix.join(dir, DEV_ENTRY_FILE);

  if (options.remove) {
    const existed = deps.removeFile(entryPath);
    if (existed) deps.run('update-desktop-database', [dir]);
    return { kind: 'removed', entryPath, existed };
  }

  const content = buildDevDesktopEntry(options);
  const changed = deps.readFile(entryPath) !== content;
  if (changed) {
    deps.mkdirp(dir);
    deps.writeFile(entryPath, content);
  }
  if (!deps.run('xdg-mime', ['default', DEV_ENTRY_FILE, LINK_MIME_TYPE]).ok) {
    throw new Error(
      `Could not set ${DEV_ENTRY_FILE} as the handler of ${LINK_MIME_TYPE} with xdg-mime. ` +
        'Install xdg-utils and run the helper again.',
    );
  }
  // Optional: refreshes the MIME cache so the new handler is seen at once.
  if (changed) deps.run('update-desktop-database', [dir]);
  return { kind: 'registered', entryPath, changed };
}
