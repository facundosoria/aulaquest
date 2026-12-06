/**
 * The try-it kit's printer (scripts/container-try.ps1, scripts/container-try.sh): turns command-line
 * options into the `docker run` of `buildRunCommand`, so the kit prints exactly what the web page
 * would. Pure: the entry point (`try-run-command-main.ts`) writes the result and exits.
 *
 *   --image <ref> --code <code> [--volume <name>] [--shell powershell|cmd|bash] [--layout single|multi]
 *   [--ui wslg|x11|xquartz [--hostname <name> --xauthority <path>] [--display <display>]]
 *
 * `--ui x11` (a Linux desktop) needs the host's name and X authority file; `--ui xquartz` (macOS)
 * needs nothing (`--display host:N` is optional); `wslg` is the default.
 */
import { buildRunCommand, type RunCommandShell, type RunCommandUi } from '@tpi/core';

export interface PrintResult {
  /** 0 printed, 1 a value the builder refused, 2 a usage error. */
  readonly exitCode: 0 | 1 | 2;
  readonly stdout: string;
  readonly stderr: string;
}

const USAGE =
  'usage: --image <ref> --code <code> [--volume <name>] [--shell powershell|cmd|bash] [--layout single|multi] [--ui wslg|x11|xquartz [--hostname <name> --xauthority <path>] [--display <display>]]';
const OPTIONS = new Set([
  '--image',
  '--code',
  '--volume',
  '--shell',
  '--layout',
  '--ui',
  '--hostname',
  '--xauthority',
  '--display',
]);
const SHELLS: ReadonlySet<string> = new Set(['powershell', 'cmd', 'bash']);

const usage = (problem: string): PrintResult => ({
  exitCode: 2,
  stdout: '',
  stderr: `${problem}\n${USAGE}\n`,
});

export function printRunCommand(argv: readonly string[]): PrintResult {
  const options = new Map<string, string>();
  for (let i = 0; i < argv.length; i += 2) {
    const name = argv[i] ?? '';
    const value = argv[i + 1];
    if (!OPTIONS.has(name) || value === undefined) return usage(`unexpected argument ${name}`);
    options.set(name, value);
  }
  const image = options.get('--image');
  const code = options.get('--code');
  if (image === undefined || code === undefined) return usage('--image and --code are required');
  const shell = options.get('--shell') ?? 'powershell';
  if (!SHELLS.has(shell)) return usage('--shell must be powershell, cmd or bash');
  const layout = options.get('--layout') ?? 'multi';
  if (layout !== 'single' && layout !== 'multi') return usage('--layout must be single or multi');
  const volume = options.get('--volume');
  const ui = options.get('--ui') ?? 'wslg';
  let runUi: RunCommandUi = { kind: 'wslg' };
  if (ui === 'x11') {
    const hostname = options.get('--hostname');
    const xauthority = options.get('--xauthority');
    if (hostname === undefined || xauthority === undefined) {
      return usage('--ui x11 needs --hostname and --xauthority');
    }
    const display = options.get('--display');
    runUi = { kind: 'x11', hostname, xauthority, ...(display === undefined ? {} : { display }) };
  } else if (ui === 'xquartz') {
    const display = options.get('--display');
    runUi = { kind: 'xquartz', ...(display === undefined ? {} : { display }) };
  } else if (ui !== 'wslg') {
    return usage('--ui must be wslg, x11 or xquartz');
  }

  const built = buildRunCommand(
    {
      imageRef: image,
      pairingCode: code,
      ui: runUi,
      ...(volume === undefined ? {} : { volumeName: volume }),
    },
    shell as RunCommandShell,
  );
  if (!built.ok) return { exitCode: 1, stdout: '', stderr: `${built.error.message}\n` };
  return {
    exitCode: 0,
    stdout: `${layout === 'single' ? built.value.singleLine : built.value.multiLine}\n`,
    stderr: '',
  };
}
