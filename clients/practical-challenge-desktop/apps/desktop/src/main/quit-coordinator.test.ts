import { describe, expect, it } from 'vitest';
import { createQuitCoordinator, type QuitEvent } from './quit-coordinator';

function deferred(): { promise: Promise<void>; resolve: () => void; reject: (e: unknown) => void } {
  let resolve: () => void = () => undefined;
  let reject: (e: unknown) => void = () => undefined;
  const promise = new Promise<void>((res, rej) => {
    resolve = res;
    reject = rej;
  });
  return { promise, resolve, reject };
}

function event(): { event: QuitEvent; prevented: () => number } {
  let prevented = 0;
  return {
    event: {
      preventDefault: () => {
        prevented += 1;
      },
    },
    prevented: () => prevented,
  };
}

describe('createQuitCoordinator', () => {
  it('lets the quit through when there is no work', () => {
    let shutdowns = 0;
    const coordinator = createQuitCoordinator({
      hasWork: () => false,
      shutdown: () => {
        shutdowns += 1;
        return Promise.resolve();
      },
      quit: () => undefined,
    });
    const e = event();
    coordinator.beforeQuit(e.event);
    expect(e.prevented()).toBe(0);
    expect(shutdowns).toBe(0);
  });

  it('holds the first quit, releases once and then quits', async () => {
    const release = deferred();
    let shutdowns = 0;
    let quits = 0;
    const coordinator = createQuitCoordinator({
      hasWork: () => true,
      shutdown: () => {
        shutdowns += 1;
        return release.promise;
      },
      quit: () => {
        quits += 1;
      },
    });

    const first = event();
    coordinator.beforeQuit(first.event);
    expect(first.prevented()).toBe(1);

    // Electron asks again while the release is running: held, but not started twice.
    const second = event();
    coordinator.beforeQuit(second.event);
    expect(second.prevented()).toBe(1);
    expect(shutdowns).toBe(1);
    expect(quits).toBe(0);

    release.resolve();
    await release.promise;
    await Promise.resolve();
    expect(quits).toBe(1);

    // The app is quitting now: no further hold.
    const third = event();
    coordinator.beforeQuit(third.event);
    expect(third.prevented()).toBe(0);
    expect(shutdowns).toBe(1);
  });

  it('reports a failed release and still quits', async () => {
    let reported: unknown;
    let quits = 0;
    const coordinator = createQuitCoordinator({
      hasWork: () => true,
      shutdown: () => Promise.reject(new Error('daemon gone')),
      quit: () => {
        quits += 1;
      },
      onError: (error) => {
        reported = error;
      },
    });
    const e = event();
    coordinator.beforeQuit(e.event);
    await Promise.resolve();
    await Promise.resolve();
    expect((reported as Error).message).toBe('daemon gone');
    expect(quits).toBe(1);
  });

  describe('the overall deadline (H4)', () => {
    /** A manual clock: `fire` runs the pending timers, `cancelled` tells a timer was cleared. */
    function clock() {
      const timers: { callback: () => void; delayMs: number; cancelled: boolean }[] = [];
      return {
        schedule: (callback: () => void, delayMs: number) => {
          const timer = { callback, delayMs, cancelled: false };
          timers.push(timer);
          return () => {
            timer.cancelled = true;
          };
        },
        timers,
        fire: () => {
          for (const timer of timers) if (!timer.cancelled) timer.callback();
        },
      };
    }

    it('exits the app for good when the release is wedged past the deadline', () => {
      const wedged = new Promise<void>(() => undefined);
      const time = clock();
      let quits = 0;
      let exits = 0;
      const errors: unknown[] = [];
      const coordinator = createQuitCoordinator({
        hasWork: () => true,
        shutdown: () => wedged,
        quit: () => {
          quits += 1;
        },
        exit: () => {
          exits += 1;
        },
        schedule: time.schedule,
        deadlineMs: 15_000,
        onError: (error) => errors.push(error),
      });
      coordinator.beforeQuit(event().event);
      expect(time.timers.map((t) => t.delayMs)).toEqual([15_000]);
      expect(exits).toBe(0);

      time.fire();
      expect(exits).toBe(1);
      expect(quits).toBe(0);
      expect((errors[0] as Error).message).toMatch(/did not finish/);

      // Whatever Electron asks next is let through: the release is over.
      const later = event();
      coordinator.beforeQuit(later.event);
      expect(later.prevented()).toBe(0);
    });

    it('does not exit when the release finishes in time, and a late finish quits only once', async () => {
      const release = deferred();
      const time = clock();
      let quits = 0;
      let exits = 0;
      const coordinator = createQuitCoordinator({
        hasWork: () => true,
        shutdown: () => release.promise,
        quit: () => {
          quits += 1;
        },
        exit: () => {
          exits += 1;
        },
        schedule: time.schedule,
      });
      coordinator.beforeQuit(event().event);
      release.resolve();
      await release.promise;
      await Promise.resolve();
      expect(quits).toBe(1);
      expect(time.timers[0]?.cancelled).toBe(true);
      time.fire();
      expect(exits).toBe(0);
    });

    it('does not quit a second time when a wedged release finishes after the deadline', async () => {
      const release = deferred();
      const time = clock();
      let quits = 0;
      const coordinator = createQuitCoordinator({
        hasWork: () => true,
        shutdown: () => release.promise,
        quit: () => {
          quits += 1;
        },
        exit: () => undefined,
        schedule: time.schedule,
      });
      coordinator.beforeQuit(event().event);
      time.fire();
      release.resolve();
      await release.promise;
      await Promise.resolve();
      expect(quits).toBe(0);
    });

    it('has a default deadline of 15 seconds', () => {
      const time = clock();
      const coordinator = createQuitCoordinator({
        hasWork: () => true,
        shutdown: () => new Promise<void>(() => undefined),
        quit: () => undefined,
        exit: () => undefined,
        schedule: time.schedule,
      });
      coordinator.beforeQuit(event().event);
      expect(time.timers[0]?.delayMs).toBe(15_000);
    });
  });
});
