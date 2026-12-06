/**
 * The daemon-return rescan (DSK-012) with the REAL coordinator and the REAL watcher: only the Docker
 * cleaner and the clock are fakes. The supervision tests fake the whole scan, so they cannot tell
 * whether the coordinator actually scans and cleans after Docker comes back.
 */
import { describe, expect, it, vi } from 'vitest';
import type { LeftoverSession } from '@tpi/core';
import { createFakeTime, flushPromises } from '../../../../packages/core/src/testing/fakes';
import {
  createDaemonReturnWatcher,
  DAEMON_WATCH_FAST_ATTEMPTS,
  DAEMON_WATCH_INTERVAL_MS,
  DAEMON_WATCH_MAX_INTERVAL_MS,
} from './daemon-return-watcher';
import { createStartupRecoveryCoordinator } from './startup-recovery-coordinator';

const leftover = (sessionId: string): LeftoverSession => ({
  sessionId,
  containers: [],
  networks: [],
  volumes: [],
  running: true,
  attemptKeys: [],
  workspaceOnly: false,
});
const report = (sessionId: string) => ({
  sessionId,
  removed: { containers: [], networks: [], volumes: [] },
  preservedVolumes: [],
  failures: [],
});

function world(scan: () => Promise<readonly LeftoverSession[]>) {
  const time = createFakeTime();
  const cleanup = vi.fn((sessionId: string) => Promise.resolve(report(sessionId)));
  const scanLeftovers = vi.fn(scan);
  const coordinator = createStartupRecoveryCoordinator({
    cleaner: { scanLeftovers, cleanup },
    schedule: time.schedule,
    log: () => undefined,
  });
  return { time, cleanup, scanLeftovers, coordinator };
}

describe('Docker was down at start: the real watcher drives the real coordinator', () => {
  it('waits for the daemon, then scans and cleans what the previous run left', async () => {
    let engineUp = false;
    const w = world(() =>
      engineUp ? Promise.resolve([leftover('old')]) : Promise.reject(new Error('offline')),
    );
    expect(await w.coordinator.start()).toMatchObject({ scanFailed: true });
    expect(w.coordinator.needsRefresh()).toBe(true);

    const watcher = createDaemonReturnWatcher({
      ping: () => Promise.resolve(engineUp),
      recovery: w.coordinator,
      schedule: w.time.schedule,
    });
    watcher.start();
    w.time.advance(DAEMON_WATCH_INTERVAL_MS);
    await flushPromises();
    expect(w.cleanup).not.toHaveBeenCalled();

    engineUp = true;
    w.time.advance(DAEMON_WATCH_INTERVAL_MS);
    await flushPromises();
    expect(w.cleanup).toHaveBeenCalledExactlyOnceWith('old');
    expect(w.coordinator.needsRefresh()).toBe(false);

    // It stopped by itself: nothing is armed any more.
    w.time.advance(10 * DAEMON_WATCH_INTERVAL_MS);
    await flushPromises();
    expect(w.scanLeftovers).toHaveBeenCalledTimes(2);
  });
});

describe('the watcher backs off while Docker stays away (review F19)', () => {
  it('polls every 5 s at first, then slows down to a cap, and starts over after a kick', async () => {
    const w = world(() => Promise.reject(new Error('offline')));
    await w.coordinator.start();
    const delays: number[] = [];
    const watcher = createDaemonReturnWatcher({
      ping: () => Promise.resolve(false),
      recovery: w.coordinator,
      schedule: (callback, delayMs) => {
        delays.push(delayMs);
        return w.time.schedule(callback, delayMs);
      },
    });
    watcher.start();
    for (let i = 0; i < 40; i += 1) {
      w.time.advance(DAEMON_WATCH_MAX_INTERVAL_MS);
      await flushPromises();
    }
    expect(delays.slice(0, DAEMON_WATCH_FAST_ATTEMPTS).every((d) => d === 5_000)).toBe(true);
    expect(delays[DAEMON_WATCH_FAST_ATTEMPTS + 1] ?? 0).toBeGreaterThan(5_000);
    expect(Math.max(...delays)).toBe(DAEMON_WATCH_MAX_INTERVAL_MS);
    // Never above the cap.
    expect(delays.every((d) => d <= DAEMON_WATCH_MAX_INTERVAL_MS)).toBe(true);

    // The machine woke up: the next wait is short again.
    delays.length = 0;
    watcher.kick();
    await flushPromises();
    expect(delays.at(-1)).toBe(5_000);
  });
});

describe('Docker went away and came back during the session (review F16)', () => {
  it('scans again even though the first scan had succeeded, and spares the live session', async () => {
    let found: readonly LeftoverSession[] = [];
    const w = world(() => Promise.resolve(found));
    await w.coordinator.start();
    expect(w.coordinator.needsRefresh()).toBe(false);
    expect(w.scanLeftovers).toHaveBeenCalledTimes(1);

    // While Docker was away a previous session's resources reappeared next to the live session's.
    found = [leftover('live'), leftover('stale')];
    await w.coordinator.rescanAfterDaemonReturn('live');
    expect(w.scanLeftovers).toHaveBeenCalledTimes(2);
    expect(w.cleanup).toHaveBeenCalledExactlyOnceWith('stale');
  });

  it('spares a tutorial in progress: its resources are not cleaned when Docker returns', async () => {
    const tutorial = 'tpi-tutorial-0123456789ab';
    const w = world(() => Promise.resolve([leftover(tutorial), leftover('stale')]));
    await w.coordinator.start();
    w.cleanup.mockClear();
    await w.coordinator.rescanAfterDaemonReturn(undefined);
    expect(w.cleanup).toHaveBeenCalledExactlyOnceWith('stale');
  });

  it('cleans every leftover when there is no live session', async () => {
    const w = world(() => Promise.resolve([leftover('a'), leftover('b')]));
    await w.coordinator.start();
    w.cleanup.mockClear();
    await w.coordinator.rescanAfterDaemonReturn(undefined);
    expect(w.cleanup.mock.calls.map(([id]) => id)).toEqual(['a', 'b']);
  });

  it('shares one scan between concurrent returns', async () => {
    const w = world(() => Promise.resolve([]));
    await w.coordinator.start();
    await Promise.all([
      w.coordinator.rescanAfterDaemonReturn('live'),
      w.coordinator.rescanAfterDaemonReturn('live'),
    ]);
    expect(w.scanLeftovers).toHaveBeenCalledTimes(2);
  });

  it('leaves a retry due when the rescan itself fails', async () => {
    let fail = false;
    const w = world(() => (fail ? Promise.reject(new Error('flaky')) : Promise.resolve([])));
    await w.coordinator.start();
    fail = true;
    await w.coordinator.rescanAfterDaemonReturn('live');
    expect(w.coordinator.needsRefresh()).toBe(true);
    fail = false;
    await w.coordinator.refreshIfFailed();
    expect(w.coordinator.needsRefresh()).toBe(false);
  });

  it('does not rescan in the middle of a scan that is already running', async () => {
    const w = world(() => Promise.resolve([]));
    const starting = w.coordinator.start();
    await w.coordinator.rescanAfterDaemonReturn('live');
    await starting;
    expect(w.scanLeftovers).toHaveBeenCalledTimes(1);
  });
});
