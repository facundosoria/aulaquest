import { describe, expect, it } from 'vitest';
import type { StudentChestStatus } from '../../domain/chest-game';
import { RewardChestStatus } from './reward-chest-status';

const ready: StudentChestStatus = {
  enabled: true,
  available: true,
  rewardCoins: 10,
  cooldownRemainingSeconds: 0,
  nextAvailableAt: null,
  expiresAt: null,
};

describe('reward chest status refresh', () => {
  it('does not advertise an expired window or a consumed cached opportunity', async () => {
    const state = new RewardChestStatus();
    await state.refresh('a', () =>
      Promise.resolve({ ...ready, expiresAt: '2026-11-09T12:00:00Z' }),
    );
    expect(state.availableAt(Date.parse('2026-11-09T11:00:00Z'))).toBe(true);
    expect(state.availableAt(Date.parse('2026-11-09T12:00:00Z'))).toBe(false);
    state.invalidate();
    expect(state.status()?.available).toBe(false);
    expect(state.status()?.rewardCoins).toBe(ready.rewardCoins);
  });
  it('keeps a valid same-course status during refresh and after a network error', async () => {
    const state = new RewardChestStatus();
    await state.refresh('a', () => Promise.resolve(ready));
    let reject!: (reason: Error) => void;
    const pending = state.refresh(
      'a',
      () =>
        new Promise((_resolve, fail) => {
          reject = fail;
        }),
    );
    expect(state.status()).toEqual(ready);
    reject(new Error('offline'));
    await pending;
    expect(state.status()).toEqual(ready);
    await state.refresh('a', () => Promise.resolve({ ...ready, available: false }));
    expect(state.status()?.available).toBe(false);
  });
  it('clears the previous course immediately and rejects out-of-order responses', async () => {
    const state = new RewardChestStatus();
    let resolve!: (value: StudentChestStatus) => void;
    const pending = state.refresh(
      'a',
      () =>
        new Promise(done => {
          resolve = done;
        }),
    );
    state.select('b');
    expect(state.status()).toBeNull();
    await state.refresh('b', () => Promise.resolve({ ...ready, available: false }));
    resolve(ready);
    await pending;
    expect(state.status()?.available).toBe(false);
    state.select(null);
    expect(state.status()).toBeNull();
  });
});
