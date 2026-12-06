import { describe, expect, it, vi } from 'vitest';
import { createCancellationToken } from './cancellation';

describe('createCancellationToken', () => {
  it('starts not aborted and runs the listener once on abort', () => {
    const token = createCancellationToken();
    const listener = vi.fn();
    expect(token.aborted).toBe(false);
    token.onAbort(listener);
    token.abort();
    expect(token.aborted).toBe(true);
    expect(listener).toHaveBeenCalledTimes(1);
  });

  it('is idempotent: a second abort does not fire the listeners again', () => {
    const token = createCancellationToken();
    const listener = vi.fn();
    token.onAbort(listener);
    token.abort();
    token.abort();
    expect(listener).toHaveBeenCalledTimes(1);
  });

  it('runs a listener registered after the abort immediately', () => {
    const token = createCancellationToken();
    token.abort();
    const listener = vi.fn();
    token.onAbort(listener);
    expect(listener).toHaveBeenCalledTimes(1);
  });

  it('runs a listener registered during the dispatch and never again', () => {
    const token = createCancellationToken();
    const calls: string[] = [];
    token.onAbort(() => {
      calls.push('first');
      token.onAbort(() => calls.push('late'));
    });
    token.abort();
    token.abort();
    expect(calls).toEqual(['first', 'late']);
  });
});
