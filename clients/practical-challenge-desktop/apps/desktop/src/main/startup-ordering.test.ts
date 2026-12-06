import { describe, expect, it, vi } from 'vitest';
import type { LeftoverSession } from '@tpi/core';
import { createFakeTime, flushPromises } from '../../../../packages/core/src/testing/fakes';
import { createStartupRecoveryCoordinator } from './startup-recovery-coordinator';
import { createDaemonReturnWatcher } from './daemon-return-watcher';

const leftover: LeftoverSession = {
  sessionId: 'old',
  containers: [],
  networks: [],
  volumes: [],
  running: true,
  attemptKeys: [],
  workspaceOnly: false,
};
const report = {
  sessionId: 'old',
  removed: { containers: [], networks: [], volumes: [] },
  preservedVolumes: [],
  failures: [],
};

/** A recovery over a daemon that can be down, a fake clock and a log of what happened in order. */
function world(options: { daemonUp: boolean }) {
  const time = createFakeTime();
  const state = { daemonUp: options.daemonUp, scanFailsOnce: false };
  const order: string[] = [];
  const logs: string[] = [];
  const coordinator = createStartupRecoveryCoordinator({
    cleaner: {
      scanLeftovers: () => {
        order.push('scan');
        if (!state.daemonUp || state.scanFailsOnce) {
          state.scanFailsOnce = false;
          return Promise.reject(new Error('Cannot connect to the Docker daemon'));
        }
        return Promise.resolve([leftover]);
      },
      cleanup: () => {
        order.push('cleanup old');
        return Promise.resolve(report);
      },
    },
    schedule: time.schedule,
    log: (message) => logs.push(message),
  });
  const pings = vi.fn(() => {
    order.push('ping');
    return Promise.resolve(state.daemonUp);
  });
  const watcher = createDaemonReturnWatcher({
    ping: pings,
    recovery: coordinator,
    schedule: time.schedule,
    log: (message) => logs.push(message),
  });
  return { time, state, order, logs, coordinator, watcher, pings };
}

describe('startup ordering (DSK-012: daemon down at start)', () => {
  it('starts the app with Docker down: the scan failure is reported, nothing blocks', async () => {
    const w = world({ daemonUp: false });
    const result = await w.coordinator.start();
    expect(result).toEqual({ scanFailed: true, reports: [] });
    expect(w.coordinator.needsRefresh()).toBe(true);
    // Setup is told to wait for Docker, it is not stuck.
    await expect(w.coordinator.ready()).rejects.toThrow(/leftover scan failed/);
  });

  it('retries the scan by itself when Docker returns and cleans before anything is prepared', async () => {
    const w = world({ daemonUp: false });
    await w.coordinator.start();
    w.watcher.start();

    for (let i = 0; i < 3; i += 1) {
      w.time.advance(5_000);
      await flushPromises();
    }
    // Docker is still down: only pings, no second scan.
    expect(w.order).toEqual(['scan', 'ping', 'ping', 'ping']);

    w.state.daemonUp = true;
    w.time.advance(5_000);
    await flushPromises();
    expect(w.order.slice(-3)).toEqual(['ping', 'scan', 'cleanup old']);
    expect(w.coordinator.needsRefresh()).toBe(false);

    // The setup that was waiting for the scan now finds it done and cleaned.
    await expect(w.coordinator.ready()).resolves.toBeUndefined();
    expect(w.order.filter((step) => step === 'cleanup old')).toHaveLength(1);
  });

  it('stops watching once the scan succeeded', async () => {
    const w = world({ daemonUp: false });
    await w.coordinator.start();
    w.watcher.start();
    w.state.daemonUp = true;
    w.time.advance(5_000);
    await flushPromises();
    const pings = w.pings.mock.calls.length;
    w.time.advance(60_000);
    await flushPromises();
    expect(w.pings.mock.calls).toHaveLength(pings);
  });

  it('keeps trying when the daemon answers a ping but the scan still fails', async () => {
    const w = world({ daemonUp: false });
    await w.coordinator.start();
    w.watcher.start();
    w.state.daemonUp = true;
    w.state.scanFailsOnce = true;
    w.time.advance(5_000);
    await flushPromises();
    expect(w.coordinator.needsRefresh()).toBe(true);
    w.time.advance(5_000);
    await flushPromises();
    expect(w.coordinator.needsRefresh()).toBe(false);
  });

  it('does nothing when the first scan worked', async () => {
    const w = world({ daemonUp: true });
    await w.coordinator.start();
    w.watcher.start();
    w.time.advance(60_000);
    await flushPromises();
    expect(w.pings).not.toHaveBeenCalled();
  });

  it('can be kicked after a wake instead of waiting for its next turn, and stopped', async () => {
    const w = world({ daemonUp: false });
    await w.coordinator.start();
    w.watcher.start();
    w.state.daemonUp = true;
    w.watcher.kick();
    await flushPromises();
    expect(w.coordinator.needsRefresh()).toBe(false);

    const down = world({ daemonUp: false });
    await down.coordinator.start();
    down.watcher.start();
    down.watcher.stop();
    down.time.advance(60_000);
    await flushPromises();
    expect(down.pings).not.toHaveBeenCalled();
  });

  it('never runs two attempts at once', async () => {
    const w = world({ daemonUp: false });
    await w.coordinator.start();
    w.watcher.start();
    w.watcher.kick();
    w.watcher.kick();
    await flushPromises();
    expect(w.pings).toHaveBeenCalledTimes(1);
  });
});
