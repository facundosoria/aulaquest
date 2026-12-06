import { describe, expect, it } from 'vitest';
import {
  createFatalErrorHandlers,
  runGuardedStart,
  startupErrorCode,
  type StartupGuardDeps,
} from './startup-guard';

function fakes(order: string[] = []) {
  const logged: string[] = [];
  const boxes: { title: string; content: string }[] = [];
  const exits: number[] = [];
  const deps: StartupGuardDeps = {
    log: {
      error: (message) => {
        logged.push(message);
      },
    },
    showError: (title, content) => {
      order.push('showError');
      boxes.push({ title, content });
    },
    releaseLock: () => {
      order.push('releaseLock');
    },
    exit: (code) => {
      order.push('exit');
      exits.push(code);
    },
    describeError: (error) => ({ message: error instanceof Error ? error.message : 'x' }),
  };
  return { deps, logged, boxes, exits, order };
}

describe('runGuardedStart', () => {
  it('does nothing extra when start succeeds', async () => {
    const f = fakes();
    await runGuardedStart(() => undefined, f.deps);
    expect(f.exits).toEqual([]);
    expect(f.boxes).toEqual([]);
  });

  it('logs, shows a coded error box, releases the lock and exits 1 when start throws', async () => {
    const f = fakes();
    await runGuardedStart(() => {
      throw new TypeError('boom');
    }, f.deps);
    expect(f.logged).toEqual(['startup failed']);
    expect(f.boxes).toHaveLength(1);
    expect(f.boxes[0]?.content).toContain(startupErrorCode(new TypeError('x')));
    expect(f.boxes[0]?.content).not.toContain('boom');
    expect(f.order).toEqual(['showError', 'releaseLock', 'exit']);
    expect(f.exits).toEqual([1]);
  });

  it('handles a rejected promise the same way', async () => {
    const f = fakes();
    await runGuardedStart(() => Promise.reject(new Error('late')), f.deps);
    expect(f.exits).toEqual([1]);
  });

  it('still releases the lock and exits when the error box itself fails', async () => {
    const f = fakes();
    const deps: StartupGuardDeps = {
      ...f.deps,
      showError: () => {
        throw new Error('no display');
      },
    };
    await expect(
      runGuardedStart(() => {
        throw new Error('boom');
      }, deps),
    ).rejects.toThrow('no display');
    expect(f.order).toEqual(['releaseLock', 'exit']);
  });
});

describe('startupErrorCode', () => {
  it('is short and stable per error type', () => {
    expect(startupErrorCode(new TypeError('a'))).toBe(startupErrorCode(new TypeError('b')));
    expect(startupErrorCode(new TypeError('a'))).toMatch(/^TPI-START-[0-9A-F]{4}$/);
    expect(startupErrorCode('nope')).toMatch(/^TPI-START-/);
  });
});

describe('createFatalErrorHandlers', () => {
  it('only logs and flushes: it never shows anything', () => {
    const logged: string[] = [];
    let flushes = 0;
    const handlers = createFatalErrorHandlers({
      log: {
        error: (message) => {
          logged.push(message);
        },
      },
      describeError: () => ({}),
      flush: () => {
        flushes += 1;
      },
    });
    handlers.onUncaughtException(new Error('x'), 'uncaughtException');
    handlers.onUnhandledRejection(new Error('y'));
    expect(logged).toEqual(['uncaught exception', 'unhandled rejection']);
    expect(flushes).toBe(2);
  });
});
