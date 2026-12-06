import { describe, expect, it, vi } from 'vitest';
import type { LeftoverSession, SetupView } from '@tpi/core';
import { createFakeTime, flushPromises } from '../../../../packages/core/src/testing/fakes';
import { deferred, createSetupHarness } from '../../../../packages/core/src/testing/setup-fakes';
import {
  createStartupRecoveryCoordinator,
  createRecoveryChecksRecorded,
} from './startup-recovery-coordinator';

const session: LeftoverSession = {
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

function fixture(scan: () => Promise<readonly LeftoverSession[]>) {
  const time = createFakeTime();
  const cleanup = vi.fn(() => Promise.resolve(report));
  const scanLeftovers = vi.fn(scan);
  const coordinator = createStartupRecoveryCoordinator({
    cleaner: { scanLeftovers, cleanup },
    schedule: time.schedule,
    log: () => undefined,
  });
  return { coordinator, time, cleanup, scanLeftovers };
}

describe('startup recovery coordination', () => {
  it('keeps ownership until destructive cleanup finishes and memoizes success', async () => {
    const f = fixture(() => Promise.resolve([session]));
    const cleaned = deferred<typeof report>();
    f.cleanup.mockImplementationOnce(() => cleaned.promise);
    let finished = false;
    const pending = f.coordinator.start().then(() => {
      finished = true;
    });
    await flushPromises();
    const ready = f.coordinator.ready();
    const refresh = f.coordinator.refreshIfFailed();
    f.time.advance(30_000);
    await flushPromises();
    expect(finished).toBe(false);
    expect(f.scanLeftovers).toHaveBeenCalledOnce();
    cleaned.resolve(report);
    await Promise.all([pending, ready, refresh]);
    await f.coordinator.refreshIfFailed();
    await f.coordinator.start();
    expect(f.scanLeftovers).toHaveBeenCalledOnce();
  });

  it.each(['ready', 'running', 'cancelling', 'checks-failed'] as const)(
    'does not refresh global recovery in %s',
    async (kind) => {
      const f = fixture(() => Promise.reject(new Error('offline')));
      await f.coordinator.start();
      const view: SetupView = {
        state: kind === 'ready' ? 'ready' : kind === 'running' ? 'running' : 'cancelled',
        cancelling: kind === 'cancelling',
        steps: [],
        canCancel: false,
        canRetry: false,
      };
      const recorded = createRecoveryChecksRecorded({
        recovery: f.coordinator,
        checksPassed: () => kind !== 'checks-failed',
        setup: () => ({ view: () => view, checksChanged: () => undefined }),
      });
      await recorded();
      expect(f.scanLeftovers).toHaveBeenCalledOnce();
    },
  );

  it('shares a failed refresh between concurrent checks without immediately rescanning again', async () => {
    const f = fixture(() => Promise.reject(new Error('offline')));
    await f.coordinator.start();
    await Promise.all([f.coordinator.refreshIfFailed(), f.coordinator.refreshIfFailed()]);
    expect(f.scanLeftovers).toHaveBeenCalledTimes(2);
  });

  it('ignores a cancelled run and a timed-out old scan after recovery starts its retry', async () => {
    const oldScan = deferred<readonly LeftoverSession[]>();
    const f = fixture(() => oldScan.promise);
    void f.coordinator.start();
    const h = createSetupHarness({ startupReady: () => f.coordinator.ready() });
    await h.orchestrator.start();
    await h.orchestrator.cancel('user');
    f.time.advance(10_000);
    await h.flush();
    f.scanLeftovers.mockResolvedValueOnce([]);
    const recorded = createRecoveryChecksRecorded({
      recovery: f.coordinator,
      checksPassed: () => true,
      setup: () => h.orchestrator,
    });
    await recorded();
    // Cancelled setup needs explicit Retry; passing checks must not restart it.
    expect(h.steps.images.calls).toHaveLength(0);
    await h.orchestrator.retry();
    oldScan.resolve([session]);
    await h.settled();
    expect(f.cleanup).not.toHaveBeenCalled();
    expect(h.steps.images.calls).toHaveLength(1);
    expect(h.orchestrator.view().state).toBe('ready');
  });

  it('uses fixed failure logs and tolerates a logger that throws', async () => {
    const log = vi.fn(() => {
      throw new Error('logger private data');
    });
    const time = createFakeTime();
    const coordinator = createStartupRecoveryCoordinator({
      cleaner: {
        scanLeftovers: () => Promise.reject(new Error('raw private diagnostic')),
        cleanup: () => Promise.resolve(report),
      },
      schedule: time.schedule,
      log,
    });
    expect(await coordinator.start()).toMatchObject({ scanFailed: true });
    expect(log).toHaveBeenCalledExactlyOnceWith(
      'Crash recovery: scan failed or timed out; no late scan cleanup will run.',
    );
    await expect(coordinator.ready()).rejects.toThrow('Startup leftover scan failed');
  });
  it('bounds an unanswered scan and prevents its late result from starting cleanup', async () => {
    const scan = deferred<readonly LeftoverSession[]>();
    const f = fixture(() => scan.promise);
    let result: unknown;
    void f.coordinator.start().then((value) => {
      result = value;
    });
    f.time.advance(10_000);
    await flushPromises();
    expect(result).toEqual({ scanFailed: true, reports: [] });
    scan.resolve([session]);
    await flushPromises();
    expect(f.cleanup).not.toHaveBeenCalled();
  });

  it('reruns a failed production recovery before setup can provision images, sharing concurrent checks', async () => {
    let online = false;
    const f = fixture(() =>
      online ? Promise.resolve([session]) : Promise.reject(new Error('offline')),
    );
    await f.coordinator.start();
    const cleaned = deferred<typeof report>();
    f.cleanup.mockImplementationOnce(() => cleaned.promise);
    online = true;
    const h = createSetupHarness({
      startupReady: () => f.coordinator.ready(),
      deps: { checksPassed: () => true },
    });
    const recorded = createRecoveryChecksRecorded({
      recovery: f.coordinator,
      checksPassed: () => true,
      setup: () => h.orchestrator,
    });
    const first = recorded();
    const second = recorded();
    await h.flush();
    expect(h.steps.images.calls).toHaveLength(0);
    expect(f.cleanup).toHaveBeenCalledOnce();
    cleaned.resolve(report);
    await Promise.all([first, second]);
    await h.settled();
    expect(h.steps.images.calls).toHaveLength(1);
    expect(f.scanLeftovers).toHaveBeenCalledTimes(2);
  });
});
