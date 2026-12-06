import { existsSync, readFileSync } from 'node:fs';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { describe, expect, it } from 'vitest';
import { parseStack, stackFromWire } from '@tpi/contracts';
import { MULTI_BACKEND_2FE_STACK_WIRE, MULTI_BACKEND_STACK_WIRE } from '../src/multi-backend-stack';

const FIXTURE_ROOT = join(
  fileURLToPath(new URL('..', import.meta.url)),
  'fixtures',
  'repository',
  'multi-backend',
);
const STACKS = [
  ['multi-backend', MULTI_BACKEND_STACK_WIRE],
  ['multi-backend-2fe', MULTI_BACKEND_2FE_STACK_WIRE],
] as const;

type Toolchain = (typeof MULTI_BACKEND_STACK_WIRE)['toolchains'][number];
const modeOf = (toolchain: Toolchain): string => toolchain.component.mode;

describe('multi-backend mock stacks', () => {
  it.each(STACKS)('both mock stacks satisfy the v2 contract (%s)', (_name, wire) => {
    const parsed = parseStack(stackFromWire(JSON.parse(JSON.stringify(wire))));
    if (!parsed.ok) throw new Error(JSON.stringify(parsed.error));
    expect(parsed.value.toolchains.map((toolchain) => toolchain.alias)).toEqual(
      wire.toolchains.map((toolchain) => toolchain.alias),
    );
  });

  it('declares the components of each stack', () => {
    expect(MULTI_BACKEND_STACK_WIRE.toolchains.map((t) => t.alias)).toEqual([
      'api',
      'java-backend',
      'web',
      'javascript-backend',
    ]);
    expect(MULTI_BACKEND_2FE_STACK_WIRE.toolchains.map((t) => t.alias)).toEqual([
      'api',
      'java-backend',
      'web',
      'angular-frontend',
      'javascript-backend',
    ]);
  });

  it.each(STACKS)(
    'the stacks flag one preview port per backend and none on the dev servers (%s)',
    (_name, wire) => {
      const flagged = wire.ports.filter((port) => 'preview' in port);
      expect(flagged.map((port) => port.toolchain)).toEqual(['api', 'java-backend']);
      for (const port of flagged) {
        const owner = wire.toolchains.find((toolchain) => toolchain.alias === port.toolchain);
        expect(owner && modeOf(owner)).toBe('HTTP_SERVICE');
        expect(owner && 'preview_path' in owner && owner.preview_path).toBe(
          '/swagger-ui/index.html',
        );
      }
      const devServers = wire.toolchains.filter((t) => modeOf(t) === 'BROWSER_DEV_SERVER');
      expect(devServers.length).toBe(wire === MULTI_BACKEND_STACK_WIRE ? 1 : 2);
      for (const devServer of devServers) {
        const ports = wire.ports.filter((port) => port.toolchain === devServer.alias);
        expect(ports.some((port) => 'preview' in port)).toBe(false);
      }
    },
  );

  it.each(STACKS)(
    'the backends run with npm run serve, never a frontend start (%s)',
    (_name, wire) => {
      for (const toolchain of wire.toolchains) {
        const command = 'command' in toolchain ? toolchain.command : undefined;
        if (modeOf(toolchain) === 'HTTP_SERVICE') {
          expect(command).toEqual(['npm', 'run', 'serve']);
        }
        if (modeOf(toolchain) === 'BROWSER_DEV_SERVER') {
          expect(command).toEqual(['npm', 'start']);
        }
      }
    },
  );

  it.each(STACKS)('the fixture folders match the declared workdirs (%s)', (_name, wire) => {
    for (const toolchain of wire.toolchains) {
      expect(toolchain.workdir).toBe(`/workspace/${toolchain.alias}`);
      const folder = join(FIXTURE_ROOT, toolchain.alias);
      expect(existsSync(join(folder, 'package.json'))).toBe(true);
      expect(existsSync(join(folder, 'server.mjs'))).toBe(true);
      const manifest = JSON.parse(readFileSync(join(folder, 'package.json'), 'utf8')) as {
        scripts: Record<string, string>;
        dependencies?: unknown;
      };
      expect(manifest.dependencies).toBeUndefined();
      const command = 'command' in toolchain ? toolchain.command : undefined;
      if (command?.join(' ') === 'npm run serve') expect(manifest.scripts['serve']).toBeDefined();
      if (command?.join(' ') === 'npm start') expect(manifest.scripts['start']).toBeDefined();
    }
  });

  it('every backend page prints its own component name', () => {
    for (const alias of ['api', 'java-backend']) {
      const source = readFileSync(join(FIXTURE_ROOT, alias, 'server.mjs'), 'utf8');
      expect(source).toContain('/swagger-ui/index.html');
      expect(source).toContain(alias);
    }
  });
});
