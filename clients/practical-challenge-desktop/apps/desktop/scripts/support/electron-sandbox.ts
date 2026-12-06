import { existsSync, statSync } from 'node:fs';
import { createRequire } from 'node:module';
import { dirname, join } from 'node:path';
import type { SandboxHelperStat } from '../../src/main/linux-sandbox';

/** Stat of the `chrome-sandbox` helper next to this clone's Electron binary, or `undefined`. */
export function electronSandboxHelper(requireFrom: string): SandboxHelperStat | undefined {
  const binary = createRequire(requireFrom)('electron') as unknown;
  if (typeof binary !== 'string') return undefined;
  const helper = join(dirname(binary), 'chrome-sandbox');
  if (!existsSync(helper)) return undefined;
  const { uid, mode } = statSync(helper);
  return { uid, mode };
}
