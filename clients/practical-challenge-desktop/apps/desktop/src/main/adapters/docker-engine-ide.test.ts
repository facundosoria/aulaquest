/**
 * The adapter features the IDE launch needs (W4): secret environment through the CLI process
 * environment, entrypoint override, tmpfs owner/mode and the overlay-backed workspace volume.
 */
import { describe, expect, it } from 'vitest';
import { attemptLabels, sessionLabels, workspaceVolumeLabels, type ContainerSpec } from '@tpi/core';
import { createDockerEngine } from './docker-engine';
import type { CommandResult, CommandRunner, RunOptions } from './exec';

const DIGEST = `sha256:${'a'.repeat(64)}`;
const IMAGE = `tpi-ide@${DIGEST}`;
const ID = 'd'.repeat(64);
const MOUNTPOINT = '/var/lib/docker/volumes/tpi-ws-s1-data/_data';

const ok = (stdout = ''): CommandResult => ({
  exitCode: 0,
  stdout: Buffer.from(stdout),
  stderr: Buffer.alloc(0),
});
const failed = (stderr: string): CommandResult => ({
  exitCode: 1,
  stdout: Buffer.alloc(0),
  stderr: Buffer.from(stderr),
  failure: 'failed',
});

function engineWith(handlers: readonly [match: string, reply: CommandResult][]) {
  const calls: { args: string[]; options: RunOptions | undefined }[] = [];
  const run: CommandRunner = (_file, args, options) => {
    calls.push({ args: [...args], options });
    const line = args.join(' ');
    const hit = handlers.find(([match]) => line.startsWith(match));
    return Promise.resolve(hit?.[1] ?? failed(`unexpected call: ${line}`));
  };
  return { engine: createDockerEngine({ platform: 'linux', run }), calls };
}

const spec = (overrides: Record<string, unknown> = {}): ContainerSpec => ({
  name: 'tpi-ide-s1',
  image: IMAGE,
  labels: sessionLabels('s1'),
  user: '1000:1000',
  readOnlyRootFs: true,
  dropAllCapabilities: true,
  noNewPrivileges: true,
  ...overrides,
});

describe('secret environment', () => {
  it('keeps the secret value out of the argument vector and in the CLI process environment', async () => {
    const { engine, calls } = engineWith([['create', ok(ID)]]);
    await engine.createContainer(
      spec({
        labels: sessionLabels('s1', { 'tpi.role': 'ide' }),
        env: { MODE: 'x' },
        ideSecret: 'sup3r-secret-value',
      }),
    );
    const [create] = calls;
    expect(create?.args).toContain('TPI_IDE_SECRET');
    expect(create?.args.join(' ')).not.toContain('sup3r-secret-value');
    expect(create?.args.join(' ')).toContain('--env MODE=x --env TPI_IDE_SECRET');
    expect(create?.options?.env).toEqual({ TPI_IDE_SECRET: 'sup3r-secret-value' });
  });

  it('allows a provisioner token only through host env, without an argv value', async () => {
    const { engine, calls } = engineWith([['create', ok(ID)]]);
    await engine.createContainer(
      spec({
        labels: sessionLabels('s1', { 'tpi.role': 'repository-provisioner' }),
        secretEnv: { TOKEN: 'secret-token' },
        network: 'none',
      }),
    );
    expect(calls[0]?.args.join(' ')).not.toContain('secret-token');
    expect(calls[0]?.options?.env).toEqual({ TOKEN: 'secret-token' });
  });

  it('does not touch the process environment when there is no secret', async () => {
    const { engine, calls } = engineWith([['create', ok(ID)]]);
    await engine.createContainer(spec());
    expect(calls[0]?.options?.env).toBeUndefined();
  });

  it('rejects secret names that are unsafe or repeat a plain variable', async () => {
    const { engine, calls } = engineWith([]);
    await expect(
      engine.createContainer(
        spec({
          labels: sessionLabels('s1', { 'tpi.role': 'repository-provisioner' }),
          secretEnv: { 'BAD NAME': 'x' },
        }),
      ),
    ).rejects.toMatchObject({ code: 'denied' });
    await expect(
      engine.createContainer(
        spec({
          labels: sessionLabels('s1', { 'tpi.role': 'repository-provisioner' }),
          env: { A: '1' },
          secretEnv: { A: 'x' },
        }),
      ),
    ).rejects.toMatchObject({ code: 'denied' });
    expect(calls).toHaveLength(0);
  });
});

describe('entrypoint and tmpfs options', () => {
  it('maps the entrypoint override and tmpfs owner and mode', async () => {
    const { engine, calls } = engineWith([['create', ok(ID)]]);
    await engine.createContainer(
      spec({
        entrypoint: '/bin/mkdir',
        command: ['-p', '/workspace/upper'],
        tmpfs: [
          { target: '/tmp', sizeMb: 256, mode: '1777' },
          { target: '/home/student', sizeMb: 512, uid: 1000, gid: 1000, mode: '0700' },
        ],
      }),
    );
    const args = calls[0]?.args ?? [];
    expect(args).toContain('--entrypoint');
    expect(args[args.indexOf('--entrypoint') + 1]).toBe('/bin/mkdir');
    expect(args).toContain('/tmp:rw,nosuid,nodev,size=256m,mode=1777');
    expect(args).toContain('/home/student:rw,nosuid,nodev,size=512m,uid=1000,gid=1000,mode=0700');
    expect(args.slice(args.indexOf(IMAGE))).toEqual([IMAGE, '-p', '/workspace/upper']);
  });

  it('refuses a malformed entrypoint, tmpfs owner or mode', async () => {
    const { engine, calls } = engineWith([]);
    for (const bad of [
      { entrypoint: 'mkdir' },
      { entrypoint: '/bin/sh -c x' },
      { tmpfs: [{ target: '/tmp', uid: -1 }] },
      { tmpfs: [{ target: '/tmp', gid: 1.5 }] },
      { tmpfs: [{ target: '/tmp', mode: '9999' }] },
      { tmpfs: [{ target: '/tmp', mode: '1777,exec' }] },
    ]) {
      await expect(engine.createContainer(spec(bad))).rejects.toMatchObject({ code: 'denied' });
    }
    expect(calls).toHaveLength(0);
  });
});

describe('overlay-backed workspace volume', () => {
  const backing = (labels: Record<string, string> | null, mountpoint = MOUNTPOINT) =>
    JSON.stringify([{ Name: 'tpi-ws-s1-data', Labels: labels, Mountpoint: mountpoint }]);

  it('derives the overlay options from the backing volume mountpoint', async () => {
    const { engine, calls } = engineWith([
      ['volume inspect', ok(backing(sessionLabels('s1')))],
      ['volume create', ok('tpi-ws-s1\n')],
    ]);
    await engine.createVolume({
      name: 'tpi-ws-s1',
      labels: workspaceVolumeLabels('s1'),
      overlayOver: 'tpi-ws-s1-data',
    });
    expect(calls[1]?.args).toEqual([
      'volume',
      'create',
      '--driver',
      'local',
      '--opt',
      'type=overlay',
      '--opt',
      'device=overlay',
      '--opt',
      `o=nosuid,nodev,lowerdir=${MOUNTPOINT}/lower,upperdir=${MOUNTPOINT}/upper,workdir=${MOUNTPOINT}/work`,
      '--label',
      'tpi.role=workspace',
      '--label',
      'tpi.session=s1',
      'tpi-ws-s1',
    ]);
  });

  it('refuses a missing backing volume, another session and unsafe mountpoints', async () => {
    const wanted = {
      name: 'tpi-ws-s1',
      labels: workspaceVolumeLabels('s1'),
      overlayOver: 'tpi-ws-s1-data',
    };
    const missing = engineWith([['volume inspect', ok('[]')]]);
    await expect(missing.engine.createVolume(wanted)).rejects.toMatchObject({ code: 'not-found' });

    const foreign = engineWith([['volume inspect', ok(backing(sessionLabels('other')))]]);
    await expect(foreign.engine.createVolume(wanted)).rejects.toMatchObject({ code: 'denied' });

    for (const mountpoint of ['', 'relative/path', '/data,upperdir=/etc', '/data:/etc']) {
      const unsafe = engineWith([['volume inspect', ok(backing(sessionLabels('s1'), mountpoint))]]);
      await expect(unsafe.engine.createVolume(wanted)).rejects.toMatchObject({
        code: 'invalid-response',
      });
      expect(unsafe.calls.some((c) => c.args[1] === 'create')).toBe(false);
    }

    const badRef = engineWith([]);
    await expect(
      badRef.engine.createVolume({ ...wanted, overlayOver: '/etc' }),
    ).rejects.toMatchObject({ code: 'denied' });
    expect(badRef.calls).toHaveLength(0);
  });
});

describe('attempt workspace mounts (DSK-017)', () => {
  const volumes = (name: string, labels: Record<string, string>) =>
    JSON.stringify([{ Name: name, Labels: labels, Mountpoint: MOUNTPOINT }]);
  const attemptSpec = (session: string, attempt: string) =>
    spec({
      name: `tpi-ide-${session}`,
      labels: attemptLabels(session, attempt, { 'tpi.role': 'ide' }),
      mounts: [{ volume: 'tpi-ws-a-77', target: '/workspace' }],
    });

  it('lets a container of another session mount the workspace volume of its own attempt', async () => {
    const { engine, calls } = engineWith([
      ['volume inspect', ok(volumes('tpi-ws-a-77', workspaceVolumeLabels('s1', 'a-77')))],
      ['create', ok(ID)],
    ]);
    await expect(engine.createContainer(attemptSpec('s2', 'a-77'))).resolves.toBe(ID);
    expect(calls.some((c) => c.args[0] === 'create')).toBe(true);
  });

  it('keeps refusing the workspace volume of another attempt, a plain volume and a container without an attempt', async () => {
    const other = engineWith([
      ['volume inspect', ok(volumes('tpi-ws-a-77', workspaceVolumeLabels('s1', 'a-77')))],
    ]);
    await expect(other.engine.createContainer(attemptSpec('s2', 'a-78'))).rejects.toMatchObject({
      code: 'denied',
    });

    const plain = engineWith([
      ['volume inspect', ok(volumes('tpi-ws-a-77', attemptLabels('s1', 'a-77')))],
    ]);
    await expect(plain.engine.createContainer(attemptSpec('s2', 'a-77'))).rejects.toMatchObject({
      code: 'denied',
    });

    const noAttempt = engineWith([
      ['volume inspect', ok(volumes('tpi-ws-a-77', workspaceVolumeLabels('s1', 'a-77')))],
    ]);
    await expect(
      noAttempt.engine.createContainer(
        spec({
          name: 'tpi-ide-s2',
          labels: sessionLabels('s2'),
          mounts: [{ volume: 'tpi-ws-a-77', target: '/workspace' }],
        }),
      ),
    ).rejects.toMatchObject({ code: 'denied' });
    for (const run of [other, plain, noAttempt]) {
      expect(run.calls.some((c) => c.args[0] === 'create')).toBe(false);
    }
  });

  it('builds the overlay over the backing volume of an earlier session of the same attempt only', async () => {
    const wanted = (attempt: string) => ({
      name: 'tpi-ws-a-77',
      labels: workspaceVolumeLabels('s2', attempt),
      overlayOver: 'tpi-ws-a-77-data',
    });
    const backing = (labels: Record<string, string>) => volumes('tpi-ws-a-77-data', labels);

    const same = engineWith([
      ['volume inspect', ok(backing(workspaceVolumeLabels('s1', 'a-77')))],
      ['volume create', ok('tpi-ws-a-77\n')],
    ]);
    await expect(same.engine.createVolume(wanted('a-77'))).resolves.toBe('tpi-ws-a-77');

    const another = engineWith([
      ['volume inspect', ok(backing(workspaceVolumeLabels('s1', 'a-77')))],
    ]);
    await expect(another.engine.createVolume(wanted('a-78'))).rejects.toMatchObject({
      code: 'denied',
    });
    expect(another.calls.some((c) => c.args[1] === 'create')).toBe(false);
  });
});
