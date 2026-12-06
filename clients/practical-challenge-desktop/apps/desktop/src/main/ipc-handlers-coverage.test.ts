import { readFileSync, readdirSync, statSync } from 'node:fs';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { describe, expect, it } from 'vitest';

// Every channel the renderer can invoke through the transport must have a main-process handler.
// Without one the call is silently dropped in the main process (or never answered): this is how
// "Commit y subir cambios" stopped pushing when workbench:push lost its handler in the PR split.

const desktopRoot = fileURLToPath(new URL('../..', import.meta.url));
const transportSource = readFileSync(join(desktopRoot, 'src/shared/transport.ts'), 'utf8');
const mainRoot = join(desktopRoot, 'src/main');

/**
 * Channels invoked from the transport that are answered without a literal `bus.handle(IPC_CHANNELS.<name>`
 * call. Each entry says where the handler really is. Keep this list short.
 */
const HANDLED_ELSEWHERE: Readonly<Record<string, string>> = {
  // index.ts registers the `routes` table with a computed key, `[IPC_CHANNELS.ideStatus]: ...`, and then
  // loops `bus.handle(channel, () => handler())` over it. The seven channels below are all in that table.
  ideStop: 'routes table in src/main/index.ts',
  ideResume: 'routes table in src/main/index.ts',
  ideClose: 'routes table in src/main/index.ts',
  ideOpen: 'routes table in src/main/index.ts',
  ideStatus: 'routes table in src/main/index.ts',
  telemetryStatus: 'routes table in src/main/index.ts',
  previewStatus: 'routes table in src/main/index.ts',
};

function collectMainSources(dir: string): string[] {
  return readdirSync(dir).flatMap((entry) => {
    const path = join(dir, entry);
    if (statSync(path).isDirectory()) return collectMainSources(path);
    if (!path.endsWith('.ts') || path.endsWith('.test.ts')) return [];
    return [readFileSync(path, 'utf8')];
  });
}

// `invokeIde(IPC_CHANNELS.x)` is a thin wrapper over `transport.invoke(channel)`, so its call sites
// count as invocations too. The pass-through `transport.invoke(channel)` inside the wrapper is not one.
function invokedChannels(source: string): string[] {
  const calls = [...source.matchAll(/\binvokeIde\(|transport\.invoke\((?!channel\))/g)].length;
  const named = [
    ...source.matchAll(/(?:\binvokeIde|transport\.invoke)\(\s*IPC_CHANNELS\.(\w+)/g),
  ].map((m) => m[1] as string);
  // A call whose channel is not a literal IPC_CHANNELS member would escape the check: fail loudly.
  expect(named.length, 'every transport invoke must pass IPC_CHANNELS.<name>').toBe(calls);
  return [...new Set(named)].sort();
}

function handledChannels(sources: readonly string[]): Set<string> {
  const handled = new Set<string>();
  for (const source of sources) {
    // `sqlHandle` is index.ts's wrapper over `bus.handle` for the SQL view (registered without the sender guard).
    for (const m of source.matchAll(
      /(?:(?:bus|ipcMain)\.handle|\bsqlHandle)\(\s*IPC_CHANNELS\.(\w+)/g,
    )) {
      handled.add(m[1] as string);
    }
  }
  return handled;
}

describe('IPC handler coverage', () => {
  const invoked = invokedChannels(transportSource);
  const handled = handledChannels(collectMainSources(mainRoot));

  it('finds the invoked channels in the transport', () => {
    expect(invoked.length).toBeGreaterThan(50);
    expect(invoked).toContain('workbenchPush');
  });

  it('gives every invoked channel a main-process handler', () => {
    const missing = invoked.filter(
      (name) => !handled.has(name) && HANDLED_ELSEWHERE[name] === undefined,
    );
    expect(missing).toEqual([]);
  });

  it('keeps the allowlist free of channels that now have a handler', () => {
    const stale = Object.keys(HANDLED_ELSEWHERE).filter((name) => handled.has(name));
    expect(stale).toEqual([]);
  });
});
