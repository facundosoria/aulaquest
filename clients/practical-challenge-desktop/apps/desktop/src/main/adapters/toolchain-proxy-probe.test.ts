import { describe, expect, it } from 'vitest';
import { sessionLabels, type ContainerInfo, type ContainerState } from '@tpi/core';
import { createToolchainProxyProbe } from './toolchain-proxy-probe';
import { egressResourceNames } from './docker-egress-gateway';

const names = egressResourceNames('s1');

const container = (name: string, state: ContainerState): ContainerInfo => ({
  id: `id-${name}`,
  name,
  image: 'tpi-egress-proxy@sha256:abc',
  state,
  labels: sessionLabels('s1'),
});

function engineWith(containers: readonly ContainerInfo[]) {
  const removed: string[] = [];
  const filters: unknown[] = [];
  return {
    removed,
    filters,
    engine: {
      listContainers: (filter: unknown) => {
        filters.push(filter);
        return Promise.resolve(containers);
      },
      removeContainer: (id: string) => {
        removed.push(id);
        return Promise.resolve();
      },
    },
  };
}

describe('toolchain proxy probe (DSK-024)', () => {
  it('has nothing to supervise before the first toolchain run created the proxy', async () => {
    const e = engineWith([container(names.ideProxy, 'running')]);
    const probe = createToolchainProxyProbe({ engine: e.engine });
    expect(probe.component).toBe('toolchain-proxy');
    expect(await probe.check('s1')).toBe(true);
  });

  it('is healthy while the toolchain proxy runs', async () => {
    const e = engineWith([container(names.proxy, 'running')]);
    expect(await createToolchainProxyProbe({ engine: e.engine }).check('s1')).toBe(true);
    // Only the resources of this session are looked at.
    expect(JSON.stringify(e.filters[0])).toContain('s1');
  });

  it('notices a toolchain proxy that exited or died, and not the IDE proxy', async () => {
    for (const state of ['exited', 'dead'] as const) {
      const e = engineWith([container(names.proxy, state), container(names.ideProxy, 'running')]);
      expect(await createToolchainProxyProbe({ engine: e.engine }).check('s1')).toBe(false);
    }
    const ideProxyDown = engineWith([
      container(names.proxy, 'running'),
      container(names.ideProxy, 'exited'),
    ]);
    expect(await createToolchainProxyProbe({ engine: ideProxyDown.engine }).check('s1')).toBe(true);
  });

  it('recovers by removing the dead proxy: the next run builds it again with the same policy', async () => {
    const e = engineWith([container(names.proxy, 'exited')]);
    const probe = createToolchainProxyProbe({ engine: e.engine });
    expect(await probe.recover('s1')).toBe(true);
    expect(e.removed).toEqual([`id-${names.proxy}`]);
  });

  it('does not recover what is not there or not dead', async () => {
    const e = engineWith([container(names.proxy, 'running')]);
    const probe = createToolchainProxyProbe({ engine: e.engine });
    expect(await probe.recover('s1')).toBe(false);
    expect(e.removed).toEqual([]);
  });

  it('says it could not recover when the engine refuses the removal', async () => {
    const probe = createToolchainProxyProbe({
      engine: {
        listContainers: () => Promise.resolve([container(names.proxy, 'exited')]),
        removeContainer: () => Promise.reject(new Error('busy')),
      },
    });
    expect(await probe.recover('s1')).toBe(false);
  });

  it('refuses an invalid session id instead of building a filter from it', async () => {
    const e = engineWith([]);
    const probe = createToolchainProxyProbe({ engine: e.engine });
    await expect(probe.check('not valid!')).rejects.toThrow();
  });
});
