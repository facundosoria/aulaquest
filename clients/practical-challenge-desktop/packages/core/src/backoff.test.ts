import { describe, expect, it } from 'vitest';
import { DEFAULT_BACKOFF, backoffDelayMs, type BackoffPolicy } from './backoff';

const policy: BackoffPolicy = { baseMs: 1000, capMs: 60_000, maxRetryAfterMs: 120_000 };

describe('backoffDelayMs', () => {
  it('uses full jitter: anywhere in [0, window)', () => {
    expect(backoffDelayMs(0, policy, () => 0)).toBe(0);
    expect(backoffDelayMs(0, policy, () => 0.5)).toBe(500);
    expect(backoffDelayMs(0, policy, () => 0.999999)).toBeLessThan(1000);
  });

  it('doubles the window on every attempt', () => {
    const nearTop = () => 0.999999;
    expect(backoffDelayMs(1, policy, nearTop)).toBeLessThan(2000);
    expect(backoffDelayMs(1, policy, nearTop)).toBeGreaterThanOrEqual(1000);
    expect(backoffDelayMs(3, policy, nearTop)).toBeLessThan(8000);
    expect(backoffDelayMs(3, policy, nearTop)).toBeGreaterThanOrEqual(4000);
  });

  it('caps the window, however many attempts failed', () => {
    for (const attempt of [6, 7, 20, 1000]) {
      expect(backoffDelayMs(attempt, policy, () => 0.999999)).toBeLessThan(policy.capMs);
    }
  });

  it('spreads clients that fail at the same moment', () => {
    const delays = new Set<number>();
    for (let i = 0; i < 20; i++) {
      delays.add(backoffDelayMs(4, policy, () => i / 20));
    }
    expect(delays.size).toBe(20);
  });

  it('waits at least Retry-After plus jitter', () => {
    const lower = backoffDelayMs(0, policy, () => 0, 30);
    const upper = backoffDelayMs(0, policy, () => 0.999999, 30);
    expect(lower).toBe(30_000);
    expect(upper).toBeGreaterThanOrEqual(30_000);
    expect(upper).toBeLessThan(31_000);
  });

  it('clamps an absurd Retry-After', () => {
    expect(backoffDelayMs(0, policy, () => 0, 86_400)).toBe(policy.maxRetryAfterMs);
  });

  it.each([0, -5, Number.NaN, Number.POSITIVE_INFINITY])('ignores Retry-After %s', (value) => {
    expect(backoffDelayMs(0, policy, () => 0, value)).toBe(0);
  });

  it('survives a misbehaving random source', () => {
    expect(backoffDelayMs(2, policy, () => Number.NaN)).toBe(0);
    expect(backoffDelayMs(2, policy, () => 5)).toBeLessThan(4000);
    expect(backoffDelayMs(-3, policy, () => 0.5)).toBe(500);
  });

  it('has defaults that keep a renewal retry under a few minutes', () => {
    expect(DEFAULT_BACKOFF.capMs).toBeLessThanOrEqual(5 * 60_000);
  });
});
