import { readFileSync, readdirSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';
import {
  classifyEngine,
  evaluateEngineCompat,
  type EngineFlavour,
  type EngineTier,
  type HostOs,
} from '@tpi/core';
import { createDockerProbe } from './docker-probe';
import type { CommandResult, CommandRunner } from './exec';

interface EngineFixture {
  readonly _comment: string;
  readonly verified: boolean;
  readonly host: HostOs;
  readonly context: string;
  readonly endpoint: string;
  readonly info: Record<string, unknown>;
  readonly server: Record<string, unknown>;
  readonly expected: {
    readonly flavour: EngineFlavour;
    readonly tier: EngineTier;
    readonly failingChecks: readonly string[];
  };
}

const dir = join(__dirname, '__fixtures__', 'engines');
const names = readdirSync(dir).filter((f) => f.endsWith('.json'));
const load = (name: string): EngineFixture =>
  JSON.parse(readFileSync(join(dir, name), 'utf8')) as EngineFixture;

const ok = (stdout: string): CommandResult => ({
  exitCode: 0,
  stdout: Buffer.from(stdout),
  stderr: Buffer.alloc(0),
});
const failed: CommandResult = {
  exitCode: 1,
  stdout: Buffer.alloc(0),
  stderr: Buffer.from('boom'),
  failure: 'failed',
};

/** Answers the exact commands the probe runs from a recorded fixture. */
function runnerFor(
  fixture: EngineFixture,
  calls: string[][] = [],
  overrides: Partial<Record<'info' | 'context' | 'endpoint', CommandResult>> = {},
): CommandRunner {
  return (file, args) => {
    calls.push([file, ...args]);
    const [cmd, sub] = args;
    if (cmd === 'version') return Promise.resolve(ok(JSON.stringify(fixture.server)));
    if (cmd === 'info') return Promise.resolve(overrides.info ?? ok(JSON.stringify(fixture.info)));
    if (cmd === 'context' && sub === 'show') {
      return Promise.resolve(overrides.context ?? ok(`${fixture.context}\n`));
    }
    if (cmd === 'context' && sub === 'inspect') {
      return Promise.resolve(overrides.endpoint ?? ok(`${JSON.stringify(fixture.endpoint)}\n`));
    }
    return Promise.resolve(failed);
  };
}

const probeOf = (fixture: EngineFixture, env: Record<string, string> = {}) =>
  createDockerProbe({
    platform: fixture.host === 'windows' ? 'win32' : fixture.host === 'macos' ? 'darwin' : 'linux',
    run: runnerFor(fixture),
    env,
  });

describe('recorded docker info fixtures', () => {
  it('exactly one fixture is verified and names tell the truth', () => {
    const verified = names.filter((n) => load(n).verified);
    expect(verified).toEqual(['verified-docker-desktop-windows.json']);
    for (const name of names) {
      expect(name.startsWith(load(name).verified ? 'verified-' : 'invented-')).toBe(true);
      expect(load(name)._comment).toMatch(
        load(name).verified ? /VERIFIED/ : /INVENTED \(UNVERIFIED\)/,
      );
    }
  });

  it.each(names)('%s is classified and judged as recorded', async (name) => {
    const fixture = load(name);
    const info = await probeOf(fixture).info?.();
    expect(info).toBeDefined();
    if (info === undefined) return;
    const engine = classifyEngine(info, fixture.host);
    expect({ flavour: engine.flavour, tier: engine.tier }).toEqual({
      flavour: fixture.expected.flavour,
      tier: fixture.expected.tier,
    });
    const failing = evaluateEngineCompat(info, fixture.host)
      .filter((c) => c.status === 'fail')
      .map((c) => c.id);
    expect(failing).toEqual(fixture.expected.failingChecks);
  });

  it('the verified fixture says Docker Desktop, tier 1 (this machine)', async () => {
    const fixture = load('verified-docker-desktop-windows.json');
    const info = await probeOf(fixture).info?.();
    expect(info).toMatchObject({
      osType: 'linux',
      memTotalBytes: 16732622848,
      serverVersion: '29.8.0',
      contextName: 'desktop-linux',
      endpoint: 'npipe:////./pipe/dockerDesktopLinuxEngine',
      platformName: 'Docker Desktop 4.92.0 (240144)',
      rootless: false,
    });
    if (info === undefined) return;
    expect(classifyEngine(info, 'windows')).toMatchObject({ flavour: 'docker-desktop', tier: 1 });
  });
});

describe('createDockerProbe.info', () => {
  const fixture = load('invented-docker-engine-linux.json');

  it('asks only fixed, read-only commands as argument vectors', async () => {
    const calls: string[][] = [];
    const probe = createDockerProbe({
      platform: 'linux',
      run: runnerFor(fixture, calls),
      env: {},
    });
    await probe.info?.();
    expect(calls.map((c) => c.slice(0, 3))).toEqual(
      expect.arrayContaining([
        ['docker', 'version', '--format'],
        ['docker', 'info', '--format'],
        ['docker', 'context', 'show'],
        ['docker', 'context', 'inspect'],
      ]),
    );
    for (const call of calls) expect(call[0]).toBe('docker');
  });

  it('detects rootless from SecurityOptions', async () => {
    const rootless = load('invented-docker-engine-linux-rootless.json');
    expect((await probeOf(rootless).info?.())?.rootless).toBe(true);
  });

  it('DOCKER_HOST wins over the context endpoint', async () => {
    const info = await probeOf(fixture, { DOCKER_HOST: 'ssh://deploy@remote.example' }).info?.();
    expect(info?.endpoint).toBe('ssh://deploy@remote.example');
  });

  it('rejects when docker info fails or prints garbage', async () => {
    const failing = createDockerProbe({
      platform: 'linux',
      run: runnerFor(fixture, [], { info: failed }),
      env: {},
    });
    await expect(failing.info?.()).rejects.toMatchObject({ code: 'unavailable' });
    const garbage = createDockerProbe({
      platform: 'linux',
      run: runnerFor(fixture, [], { info: ok('not json') }),
      env: {},
    });
    await expect(garbage.info?.()).rejects.toMatchObject({ code: 'invalid-response' });
  });

  it('tolerates a missing context: facts are still returned with unknown context', async () => {
    const probe = createDockerProbe({
      platform: 'linux',
      run: runnerFor(fixture, [], { context: failed, endpoint: failed }),
      env: {},
    });
    expect(await probe.info?.()).toMatchObject({ contextName: '', endpoint: '' });
  });

  it('treats a non-numeric memory as 0 so the memory check fails closed', async () => {
    const odd = { ...fixture, info: { ...fixture.info, MemTotal: 'lots' } };
    expect((await probeOf(odd).info?.())?.memTotalBytes).toBe(0);
  });
});
