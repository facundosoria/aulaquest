import { describe, expect, it } from 'vitest';

import {
  CHEST_REFRESH_MARGIN_MS,
  CHEST_RETRY_MS,
  chestRefreshDelayMs,
  formatChestCooldown,
} from './chest-cooldown';

describe('chest cooldown', () => {
  it('asks again a little after the cooldown ends, so the rounded-down second is covered', () => {
    expect(chestRefreshDelayMs(60)).toBe(60_000 + CHEST_REFRESH_MARGIN_MS);
    expect(CHEST_REFRESH_MARGIN_MS).toBeGreaterThanOrEqual(1000);
  });

  it('retries soon when Roadmap says not ready with no whole second left, instead of stopping', () => {
    expect(chestRefreshDelayMs(0)).toBe(CHEST_RETRY_MS);
    expect(chestRefreshDelayMs(-1)).toBe(CHEST_RETRY_MS);
  });

  it('never shows an empty time', () => {
    expect(formatChestCooldown(0, 0)).toBe('1m');
    expect(formatChestCooldown(45, 0)).toBe('1m');
    expect(formatChestCooldown(60, 59)).toBe('1m');
  });

  it('shows minutes and hours', () => {
    expect(formatChestCooldown(12 * 60, 0)).toBe('12m');
    expect(formatChestCooldown(2 * 3600 + 5 * 60, 0)).toBe('2h 5m');
    expect(formatChestCooldown(3600, 120)).toBe('58m');
  });
});
