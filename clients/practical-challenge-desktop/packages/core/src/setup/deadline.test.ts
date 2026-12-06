import { describe, expect, it } from 'vitest';
import { createCancellationToken } from '../cancellation';
import { createFakeTime } from '../testing/fakes';
import { boundedBy } from './deadline';

describe('boundedBy', () => {
  it('resolves with the value of a promise that settles in time, and cancels the timer', async () => {
    const time = createFakeTime();
    const result = await boundedBy(Promise.resolve(42), { ms: 5000, schedule: time.schedule });
    expect(result).toEqual({ kind: 'value', value: 42 });
    // The cancelled timer never fires: advancing the clock changes nothing.
    time.advance(10_000);
  });

  it('gives up with `timeout` when the promise never settles', async () => {
    const time = createFakeTime();
    const pending = boundedBy(new Promise<number>(() => undefined), {
      ms: 5000,
      schedule: time.schedule,
    });
    time.advance(4999);
    time.advance(1);
    expect(await pending).toEqual({ kind: 'timeout' });
  });

  it('gives up with `aborted` as soon as the token aborts, and at once when it already did', async () => {
    const time = createFakeTime();
    const token = createCancellationToken();
    const pending = boundedBy(new Promise<number>(() => undefined), {
      ms: 5000,
      schedule: time.schedule,
      signal: token,
    });
    token.abort();
    expect(await pending).toEqual({ kind: 'aborted' });
    expect(
      await boundedBy(new Promise<number>(() => undefined), {
        ms: 5000,
        schedule: time.schedule,
        signal: token,
      }),
    ).toEqual({ kind: 'aborted' });
  });

  it('rejects when the promise rejects in time, and ignores a rejection after the deadline', async () => {
    const time = createFakeTime();
    await expect(
      boundedBy(Promise.reject(new Error('boom')), { ms: 5000, schedule: time.schedule }),
    ).rejects.toThrow('boom');

    let fail: (error: Error) => void = () => undefined;
    const late = new Promise<number>((_resolve, reject) => {
      fail = reject;
    });
    const pending = boundedBy(late, { ms: 10, schedule: time.schedule });
    time.advance(10);
    expect(await pending).toEqual({ kind: 'timeout' });
    // No unhandled rejection: the late failure is swallowed.
    fail(new Error('too late'));
    await Promise.resolve();
  });
});
