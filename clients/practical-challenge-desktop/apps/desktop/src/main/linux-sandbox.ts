import { constants } from 'node:os';

/**
 * Development start on Linux: Chromium aborts at launch ("The SUID sandbox helper binary was found,
 * but is not configured correctly") when Electron's `chrome-sandbox` is not owned by root with the
 * setuid bit, and recent Ubuntu releases block the namespace sandbox that would replace it. A
 * development run then needs `--noSandbox`. This only decides that; it is never bundled into the
 * app, and a packaged build installs the helper with the right mode.
 */

/** The part of `fs.Stats` the decision needs. */
export interface SandboxHelperStat {
  readonly uid: number;
  readonly mode: number;
}

export interface SandboxCheckInput {
  readonly platform: NodeJS.Platform;
  /** `chrome-sandbox` next to the Electron binary, or `undefined` when it is not there. */
  readonly sandbox: SandboxHelperStat | undefined;
}

const SETUID_BIT = 0o4000;

/** `true` only on Linux, when the helper exists but is not root-owned with the setuid bit. */
export function needsNoSandbox(input: SandboxCheckInput): boolean {
  if (input.platform !== 'linux' || input.sandbox === undefined) return false;
  return input.sandbox.uid !== 0 || (input.sandbox.mode & SETUID_BIT) === 0;
}

/** How to keep the sandbox instead (needs `sudo`; Electron reinstalls undo it). */
export const SANDBOX_FIX_HINT =
  'To keep the sandbox instead: sudo chown root:root node_modules/electron/dist/chrome-sandbox && ' +
  'sudo chmod 4755 node_modules/electron/dist/chrome-sandbox';

/**
 * What the dev launcher exits with once `electron-vite` ended: its own code, or `128 + signal
 * number` (the shell convention) when a signal killed it, so a crash is never reported as success.
 */
export function exitStatusOf(code: number | null, signal: NodeJS.Signals | null): number {
  if (code !== null) return code;
  if (signal !== null) return 128 + ((constants.signals[signal] as number | undefined) ?? 0);
  return 1;
}
