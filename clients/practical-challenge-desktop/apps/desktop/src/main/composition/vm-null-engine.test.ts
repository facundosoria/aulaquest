import { describe, expect, it } from 'vitest';

import { createNullContainerEngine } from './vm';

describe('VM null container engine', () => {
  const engine = createNullContainerEngine();
  const refused = /Container operations are disabled in VM runtime/;

  it('reports no container capability and an empty inventory', async () => {
    await expect(engine.ping()).resolves.toBe(false);
    await expect(engine.version()).resolves.toMatchObject({
      engineVersion: '0.0.0-vm',
      os: 'linux',
    });
    await expect(engine.dataRoot()).resolves.toBeUndefined();
    await expect(engine.hasImage('any')).resolves.toBe(false);
    await expect(engine.inspectImage('any')).resolves.toBeUndefined();
    await expect(engine.stopContainer('c')).resolves.toBeUndefined();
    await expect(engine.killContainer('c')).resolves.toBeUndefined();
    await expect(engine.waitContainer('c')).resolves.toBe(0);
    await expect(engine.containerLogs('c')).resolves.toEqual({ stdout: '', stderr: '' });
    await expect(engine.removeContainer('c')).resolves.toBeUndefined();
    await expect(engine.listContainers({})).resolves.toEqual([]);
    await expect(engine.removeNetwork('n')).resolves.toBeUndefined();
    await expect(engine.listNetworks({})).resolves.toEqual([]);
    await expect(engine.removeVolume('v')).resolves.toBeUndefined();
    await expect(engine.listVolumes({})).resolves.toEqual([]);
  });

  it('refuses every operation that would create or attach a resource', async () => {
    const refusedCalls = [
      () => engine.pullByDigest('image', ('sha256:' + 'a'.repeat(64)) as never),
      () => engine.createContainer({} as never),
      () => engine.startContainer('c'),
      () => engine.inspectContainer('c'),
      () => engine.attachProcess({} as never),
      () => engine.createNetwork({} as never),
      () => engine.inspectNetwork('n'),
      () => engine.createVolume({} as never),
      () => engine.inspectVolume('v'),
    ];
    for (const call of refusedCalls) {
      await expect(call()).rejects.toThrow(refused);
    }
  });

  it('returns an inert log stream that is already finished', async () => {
    const stream = engine.streamLogs('c', () => undefined);
    stream.stop();
    await expect(stream.done).resolves.toBeUndefined();
  });
});
