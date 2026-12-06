import { describe, expect, it, vi } from 'vitest';
import { createStateRefresher } from './state-refresh';

describe('createStateRefresher', () => {
  it('runs every loader and reports them all as succeeded', async () => {
    const a = vi.fn(() => Promise.resolve());
    const b = vi.fn(() => Promise.resolve());
    const refresher = createStateRefresher({ loaders: { a, b }, onError: vi.fn() });
    await expect(refresher.refresh()).resolves.toEqual({ succeeded: ['a', 'b'], failed: [] });
    expect(a).toHaveBeenCalledTimes(1);
    expect(b).toHaveBeenCalledTimes(1);
  });

  it('keeps going when one loader rejects and reports it to onError', async () => {
    const boom = new Error('down');
    const after = vi.fn(() => Promise.resolve());
    const onError = vi.fn();
    const refresher = createStateRefresher({
      loaders: { first: () => Promise.reject(boom), after },
      onError,
    });
    await expect(refresher.refresh()).resolves.toEqual({ succeeded: ['after'], failed: ['first'] });
    expect(after).toHaveBeenCalledTimes(1);
    expect(onError).toHaveBeenCalledWith('first', boom);
  });

  it('treats a loader that throws synchronously like a rejection', async () => {
    const after = vi.fn(() => Promise.resolve());
    const refresher = createStateRefresher({
      loaders: {
        bad: () => {
          throw new Error('sync');
        },
        after,
      },
      onError: vi.fn(),
    });
    await expect(refresher.refresh()).resolves.toEqual({ succeeded: ['after'], failed: ['bad'] });
  });

  it('starts all loaders before any of them settles', () => {
    const started: string[] = [];
    const slow = (name: string) => () => {
      started.push(name);
      return new Promise<void>(() => undefined);
    };
    const refresher = createStateRefresher({
      loaders: { one: slow('one'), two: slow('two') },
      onError: vi.fn(),
    });
    void refresher.refresh();
    expect(started).toEqual(['one', 'two']);
  });

  it('can be called repeatedly and runs the loaders each time', async () => {
    const loader = vi.fn(() => Promise.resolve());
    const refresher = createStateRefresher({ loaders: { loader }, onError: vi.fn() });
    await refresher.refresh();
    await refresher.refresh();
    expect(loader).toHaveBeenCalledTimes(2);
  });

  it('lets concurrent refreshes run independently, each with its own summary', async () => {
    let calls = 0;
    const loader = () => {
      calls += 1;
      return calls === 1 ? Promise.reject(new Error('first fails')) : Promise.resolve();
    };
    const refresher = createStateRefresher({ loaders: { loader }, onError: vi.fn() });
    const [first, second] = await Promise.all([refresher.refresh(), refresher.refresh()]);
    expect(first).toEqual({ succeeded: [], failed: ['loader'] });
    expect(second).toEqual({ succeeded: ['loader'], failed: [] });
  });
});
