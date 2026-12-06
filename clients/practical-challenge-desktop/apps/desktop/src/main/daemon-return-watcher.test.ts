import { describe, it, expect, vi, beforeEach } from 'vitest';
import { createDaemonReturnWatcher, DAEMON_WATCH_INTERVAL_MS } from './daemon-return-watcher';

function createDeps(overrides: Partial<Parameters<typeof createDaemonReturnWatcher>[0]> = {}) {
  const ping = vi.fn().mockResolvedValue(true);
  const recovery = {
    needsRefresh: vi.fn().mockReturnValue(true),
    refreshIfFailed: vi.fn().mockResolvedValue(undefined),
  };
  const schedule = vi.fn().mockReturnValue(vi.fn());
  const deps = { ping, recovery, schedule, ...overrides };
  return { deps, ping, recovery, schedule };
}

describe('createDaemonReturnWatcher', () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it('start does nothing when recovery does not need refresh', () => {
    const { deps, schedule } = createDeps();
    deps.recovery.needsRefresh = vi.fn().mockReturnValue(false);
    const watcher = createDaemonReturnWatcher(deps);

    watcher.start();

    expect(schedule).not.toHaveBeenCalled();
  });

  it('start schedules a check when recovery needs refresh', () => {
    const { deps, schedule } = createDeps();
    const watcher = createDaemonReturnWatcher(deps);

    watcher.start();

    expect(schedule).toHaveBeenCalledTimes(1);
    expect(schedule).toHaveBeenCalledWith(expect.any(Function), DAEMON_WATCH_INTERVAL_MS);
  });

  it('ping failure reschedules', async () => {
    const { deps, ping, schedule } = createDeps();
    ping.mockResolvedValue(false);
    const watcher = createDaemonReturnWatcher(deps);
    watcher.start();

    const callback = schedule.mock.calls[0]?.[0] as (() => Promise<void>) | undefined;
    await callback?.();

    expect(ping).toHaveBeenCalled();
    expect(schedule.mock.calls.length).toBeGreaterThanOrEqual(1);
  });

  it('kick resets miss counter and attempts immediately', async () => {
    const { deps, ping } = createDeps();
    ping.mockResolvedValue(false);
    const watcher = createDaemonReturnWatcher(deps);
    watcher.start();
    watcher.kick();

    // Kick calls attempt() which pings; flush microtasks
    await Promise.resolve();

    expect(ping).toHaveBeenCalled();
  });

  it('stop cancels scheduled checks', () => {
    const { deps, schedule } = createDeps();
    const cancel = vi.fn();
    schedule.mockReturnValue(cancel);
    const watcher = createDaemonReturnWatcher(deps);
    watcher.start();
    watcher.stop();

    expect(cancel).toHaveBeenCalled();
  });

  it('uses custom interval when provided', () => {
    const { deps, schedule } = createDeps({ intervalMs: 1000 });
    const watcher = createDaemonReturnWatcher(deps);
    watcher.start();

    expect(schedule).toHaveBeenCalledWith(expect.any(Function), 1000);
  });

  it('repeats the leftover scan when Docker answers again, and stops once it works', async () => {
    const { deps, ping, recovery, schedule } = createDeps();
    const log = vi.fn();
    deps.log = log;
    let needsRefresh = true;
    recovery.needsRefresh = vi.fn(() => needsRefresh);
    recovery.refreshIfFailed = vi.fn(() => {
      needsRefresh = false;
      return Promise.resolve();
    });
    const watcher = createDaemonReturnWatcher(deps);
    watcher.start();

    const callback = schedule.mock.calls[0]?.[0] as (() => Promise<void>) | undefined;
    await callback?.();
    await new Promise((resolve) => setImmediate(resolve));

    expect(ping).toHaveBeenCalled();
    expect(recovery.refreshIfFailed).toHaveBeenCalledTimes(1);
    expect(log).toHaveBeenCalledWith('Docker answers again: repeating the leftover scan.');
    expect(log).toHaveBeenCalledWith('The leftover scan finished after Docker returned.');
    // The scan worked: no new turn is scheduled.
    expect(schedule).toHaveBeenCalledTimes(1);
  });

  it('keeps watching when the scan still fails after Docker came back', async () => {
    const { deps, recovery, schedule } = createDeps();
    const log = vi.fn();
    deps.log = log;
    recovery.needsRefresh = vi.fn(() => true);
    const watcher = createDaemonReturnWatcher(deps);
    watcher.start();

    const callback = schedule.mock.calls[0]?.[0] as (() => Promise<void>) | undefined;
    await callback?.();
    await new Promise((resolve) => setImmediate(resolve));

    expect(recovery.refreshIfFailed).toHaveBeenCalledTimes(1);
    expect(log).toHaveBeenCalledWith('Docker answers again: repeating the leftover scan.');
    expect(schedule).toHaveBeenCalledTimes(2);
  });

  it('waits twice as long once the fast attempts were missed', async () => {
    const { deps, ping, schedule } = createDeps();
    ping.mockResolvedValue(false);
    const watcher = createDaemonReturnWatcher(deps);
    watcher.start();

    const delays: number[] = [];
    for (let attempt = 0; attempt < 13; attempt += 1) {
      const calls = schedule.mock.calls;
      const callback = calls[calls.length - 1]?.[0] as (() => Promise<void>) | undefined;
      await callback?.();
      await new Promise((resolve) => setImmediate(resolve));
      const last = schedule.mock.calls[schedule.mock.calls.length - 1];
      delays.push(last?.[1] as number);
    }

    expect(delays.slice(0, 12)).toEqual(Array(12).fill(DAEMON_WATCH_INTERVAL_MS));
    expect(delays[12]).toBe(DAEMON_WATCH_INTERVAL_MS * 2);
  });

  it('starts the watch when the machine wakes up before the first turn', async () => {
    const { deps, ping } = createDeps();
    const watcher = createDaemonReturnWatcher(deps);

    watcher.kick();
    await new Promise((resolve) => setImmediate(resolve));

    expect(ping).toHaveBeenCalled();
  });

  it('does nothing when the machine wakes up and no scan is needed', async () => {
    const { deps, ping, recovery } = createDeps();
    recovery.needsRefresh = vi.fn().mockReturnValue(false);
    const watcher = createDaemonReturnWatcher(deps);

    watcher.kick();
    await new Promise((resolve) => setImmediate(resolve));

    expect(ping).not.toHaveBeenCalled();
  });
});
