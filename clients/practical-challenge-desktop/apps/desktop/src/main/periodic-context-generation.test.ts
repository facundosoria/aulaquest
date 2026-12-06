import { describe, expect, it, vi } from 'vitest';
import { createPeriodicPush } from '@tpi/core';
import {
  createPeriodicContextLifecycle,
  createPeriodicContextGeneration,
  invalidatePeriodicContextAndStop,
} from './periodic-context-generation';

describe('periodic context generation', () => {
  it('handles a rejected active lookup by leaving context unset and keeping the coordinator stopped', async () => {
    const context = {
      current: undefined as
        { sessionId: string; attemptId: string; branch: string; active: boolean } | undefined,
    };
    const timers: (() => void)[] = [];
    const push = vi.fn(() => Promise.resolve('pushed' as const));
    const coordinator = createPeriodicPush({
      intervalMs: 10,
      schedule: (callback) => {
        timers.push(callback);
        return () => undefined;
      },
      context: () => context.current,
      push,
      onOutcome: () => undefined,
    });
    const reportError = vi.fn();
    const lifecycle = createPeriodicContextLifecycle(
      coordinator,
      (next) => {
        context.current = next;
      },
      () => Promise.reject(new Error('lookup unavailable')),
      reportError,
    );
    const unhandledRejection = vi.fn();
    process.on('unhandledRejection', unhandledRejection);

    try {
      lifecycle.onActive({ kind: 'active', sessionId: 'A' });
      await new Promise((resolve) => setImmediate(resolve));

      expect(unhandledRejection).not.toHaveBeenCalled();
      expect(context.current).toBeUndefined();
      expect(timers).toHaveLength(0);
      expect(reportError).toHaveBeenCalledWith(expect.any(Error));
    } finally {
      process.off('unhandledRejection', unhandledRejection);
      lifecycle.stop();
    }
  });

  it('ignores a stale rejected lookup after a newer lookup installs context', async () => {
    const context = {
      current: undefined as
        { sessionId: string; attemptId: string; branch: string; active: boolean } | undefined,
    };
    const timers: (() => void)[] = [];
    const coordinator = createPeriodicPush({
      intervalMs: 10,
      schedule: (callback) => {
        timers.push(callback);
        return () => undefined;
      },
      context: () => context.current,
      push: vi.fn(() => Promise.resolve('pushed' as const)),
      onOutcome: () => undefined,
    });
    let rejectOld!: (error: Error) => void;
    let resolveNew!: (value: {
      sessionId: string;
      attemptId: string;
      repo: { branch: string };
    }) => void;
    let lookupCount = 0;
    const reportError = vi.fn();
    const lifecycle = createPeriodicContextLifecycle(
      coordinator,
      (next) => {
        context.current = next;
      },
      () =>
        ++lookupCount === 1
          ? new Promise((_, reject) => (rejectOld = reject))
          : new Promise((resolve) => (resolveNew = resolve)),
      reportError,
    );
    const unhandledRejection = vi.fn();
    process.on('unhandledRejection', unhandledRejection);

    try {
      lifecycle.onActive({ kind: 'active', sessionId: 'old' });
      lifecycle.onActive({ kind: 'active', sessionId: 'new' });
      resolveNew({ sessionId: 'new', attemptId: 'attempt-new', repo: { branch: 'main' } });
      await Promise.resolve();

      expect(context.current).toMatchObject({ sessionId: 'new', attemptId: 'attempt-new' });
      const timerCountAfterNewContext = timers.length;
      rejectOld(new Error('stale lookup failed'));
      await new Promise((resolve) => setImmediate(resolve));

      expect(unhandledRejection).not.toHaveBeenCalled();
      expect(context.current).toMatchObject({ sessionId: 'new', attemptId: 'attempt-new' });
      expect(timers).toHaveLength(timerCountAfterNewContext);
      expect(reportError).not.toHaveBeenCalled();
    } finally {
      process.off('unhandledRejection', unhandledRejection);
      lifecycle.stop();
    }
  });

  it('invalidates the previous scheduled push immediately when a new active session lookup starts', async () => {
    let context:
      { sessionId: string; attemptId: string; branch: string; active: boolean } | undefined = {
      sessionId: 'A',
      attemptId: 'attempt-A',
      branch: 'branch-A',
      active: true,
    };
    const timers: { callback: () => void; cancelled: boolean }[] = [];
    const push = vi.fn(() => Promise.resolve('pushed' as const));
    const coordinator = createPeriodicPush({
      intervalMs: 10,
      schedule: (callback) => {
        const timer = { callback, cancelled: false };
        timers.push(timer);
        return () => {
          timer.cancelled = true;
        };
      },
      context: () => context,
      push,
      onOutcome: () => undefined,
    });
    coordinator.refresh();
    const oldTimer = timers[0];
    if (oldTimer === undefined) throw new Error('Expected the initial timer to be scheduled');
    let resolveLookup!: (paired: {
      sessionId: string;
      attemptId: string;
      repo: { branch: string };
    }) => void;
    const lookup = new Promise<{ sessionId: string; attemptId: string; repo: { branch: string } }>(
      (resolve) => (resolveLookup = resolve),
    );
    const lifecycle = createPeriodicContextLifecycle(
      coordinator,
      (next) => {
        context = next;
      },
      () => lookup,
    );

    lifecycle.onActive({ kind: 'active', sessionId: 'B' });
    oldTimer.callback();
    await Promise.resolve();

    expect(push).not.toHaveBeenCalled();
    resolveLookup({ sessionId: 'B', attemptId: 'attempt-B', repo: { branch: 'branch-B' } });
    await Promise.resolve();
    expect(context).toMatchObject({ sessionId: 'B', attemptId: 'attempt-B', active: true });
  });

  it('rejects an active lookup that resolves after the session becomes lost', () => {
    const generation = createPeriodicContextGeneration();
    const lookupGeneration = generation.begin();

    generation.invalidate();

    expect(generation.isCurrent(lookupGeneration)).toBe(false);
  });

  it('does not revive periodic work when an inactive session invalidates a pending lookup', async () => {
    let context:
      { sessionId: string; attemptId: string; branch: string; active: boolean } | undefined;
    const timers: (() => void)[] = [];
    const coordinator = createPeriodicPush({
      intervalMs: 10,
      schedule: (callback) => {
        timers.push(callback);
        return () => undefined;
      },
      context: () => context,
      push: vi.fn(() => Promise.resolve('pushed' as const)),
      onOutcome: () => undefined,
    });
    let resolveLookup!: (value: {
      sessionId: string;
      attemptId: string;
      repo: { branch: string };
    }) => void;
    const lifecycle = createPeriodicContextLifecycle(
      coordinator,
      (next) => {
        context = next;
      },
      () => new Promise((resolve) => (resolveLookup = resolve)),
    );

    lifecycle.onActive({ kind: 'active', sessionId: 'session-1' });
    lifecycle.onInactive();
    resolveLookup({ sessionId: 'session-1', attemptId: 'attempt-1', repo: { branch: 'main' } });
    await Promise.resolve();

    expect(context).toBeUndefined();
    expect(timers).toHaveLength(0);
  });

  it('does not revive periodic work when stop invalidates a pending lookup', async () => {
    let context:
      { sessionId: string; attemptId: string; branch: string; active: boolean } | undefined;
    const timers: (() => void)[] = [];
    const coordinator = createPeriodicPush({
      intervalMs: 10,
      schedule: (callback) => {
        timers.push(callback);
        return () => undefined;
      },
      context: () => context,
      push: vi.fn(() => Promise.resolve('pushed' as const)),
      onOutcome: () => undefined,
    });
    let resolveLookup!: (value: {
      sessionId: string;
      attemptId: string;
      repo: { branch: string };
    }) => void;
    const lifecycle = createPeriodicContextLifecycle(
      coordinator,
      (next) => {
        context = next;
      },
      () => new Promise((resolve) => (resolveLookup = resolve)),
    );

    lifecycle.onActive({ kind: 'active', sessionId: 'session-1' });
    lifecycle.stop();
    resolveLookup({ sessionId: 'session-1', attemptId: 'attempt-1', repo: { branch: 'main' } });
    await Promise.resolve();

    expect(context).toBeUndefined();
    expect(timers).toHaveLength(0);
  });

  it.each(['submit cutoff', 'will-quit'] as const)(
    'does not restore periodic context or schedule a timer when a lookup resolves after %s',
    async (shutdown) => {
      const generation = createPeriodicContextGeneration();
      let context:
        { sessionId: string; attemptId: string; branch: string; active: boolean } | undefined;
      const timers: (() => void)[] = [];
      const lookupGeneration = generation.begin();
      let resolveLookup!: (value: {
        sessionId: string;
        attemptId: string;
        repo: { branch: string };
      }) => void;
      const lookup = new Promise<{
        sessionId: string;
        attemptId: string;
        repo: { branch: string };
      }>((resolve) => (resolveLookup = resolve));
      const pendingContext = lookup.then((paired) => {
        if (!generation.isCurrent(lookupGeneration)) return;
        context = {
          sessionId: paired.sessionId,
          attemptId: paired.attemptId,
          branch: paired.repo.branch,
          active: true,
        };
        timers.push(() => undefined);
      });

      let stopped = false;
      const shutdownActions = {
        'submit cutoff': () => {
          invalidatePeriodicContextAndStop(generation, () => {
            stopped = true;
          });
        },
        'will-quit': () => {
          invalidatePeriodicContextAndStop(generation, () => {
            stopped = true;
          });
        },
      };
      shutdownActions[shutdown]();

      resolveLookup({ sessionId: 'session-1', attemptId: 'attempt-1', repo: { branch: 'main' } });
      await pendingContext;

      expect(stopped).toBe(true);
      expect(context).toBeUndefined();
      expect(timers).toHaveLength(0);
    },
  );
});

describe('the periodic context of the paired session', () => {
  function build(
    lookup: () => Promise<
      { sessionId: string; attemptId?: string | undefined; repo: { branch: string } } | undefined
    >,
  ) {
    const context = {
      current: undefined as
        { sessionId: string; attemptId: string; branch: string; active: boolean } | undefined,
    };
    const timers: (() => void)[] = [];
    const coordinator = createPeriodicPush({
      intervalMs: 10,
      schedule: (callback) => {
        timers.push(callback);
        return () => undefined;
      },
      context: () => context.current,
      push: vi.fn(() => Promise.resolve('pushed' as const)),
      onOutcome: () => undefined,
    });
    const lifecycle = createPeriodicContextLifecycle(
      coordinator,
      (next) => {
        context.current = next;
      },
      lookup,
    );
    return { context, timers, lifecycle };
  }

  it('arms the push with the branch of the paired session', async () => {
    const { context, timers, lifecycle } = build(() =>
      Promise.resolve({ sessionId: 'A', attemptId: 'attempt-A', repo: { branch: 'main' } }),
    );

    lifecycle.onActive({ kind: 'active', sessionId: 'A' });
    await new Promise((resolve) => setImmediate(resolve));

    expect(context.current).toMatchObject({
      sessionId: 'A',
      attemptId: 'attempt-A',
      branch: 'main',
      active: true,
    });
    expect(timers).toHaveLength(1);
    lifecycle.stop();
  });

  it('does not arm the push when the paired session is not the active one', async () => {
    const { context, timers, lifecycle } = build(() =>
      Promise.resolve({ sessionId: 'other', attemptId: 'attempt-A', repo: { branch: 'main' } }),
    );

    lifecycle.onActive({ kind: 'active', sessionId: 'A' });
    await new Promise((resolve) => setImmediate(resolve));

    expect(context.current).toBeUndefined();
    expect(timers).toHaveLength(0);
    lifecycle.stop();
  });

  it('does not arm the push when the paired session has no attempt id', async () => {
    const { context, timers, lifecycle } = build(() =>
      Promise.resolve({ sessionId: 'A', repo: { branch: 'main' } }),
    );

    lifecycle.onActive({ kind: 'active', sessionId: 'A' });
    await new Promise((resolve) => setImmediate(resolve));

    expect(context.current).toBeUndefined();
    expect(timers).toHaveLength(0);
    lifecycle.stop();
  });

  it('reports a failed lookup by its error name only, never the error message', async () => {
    const consoleError = vi.spyOn(console, 'error').mockImplementation(() => undefined);
    const { context, timers, lifecycle } = build(() =>
      Promise.reject(new Error('the stored token is a-secret-value')),
    );

    try {
      lifecycle.onActive({ kind: 'active', sessionId: 'A' });
      await new Promise((resolve) => setImmediate(resolve));

      expect(consoleError).toHaveBeenCalledWith('Periodic session lookup failed (Error).');
      expect(consoleError.mock.calls.flat().join(' ')).not.toContain('a-secret-value');
      expect(context.current).toBeUndefined();
      expect(timers).toHaveLength(0);
    } finally {
      consoleError.mockRestore();
      lifecycle.stop();
    }
  });
});
