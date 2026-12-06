import { TestBed } from '@angular/core/testing';
import { afterEach, expect, it, vi } from 'vitest';

import { createMarketCelebration } from './market-celebration';

afterEach(() => vi.useRealTimers());

it('celebrates only an explicitly successful item for one cycle, clearing each item independently', () => {
  vi.useFakeTimers();
  const celebration = TestBed.runInInjectionContext(() => createMarketCelebration<number>());
  expect(celebration.active().size).toBe(0);
  celebration.play(1);
  vi.advanceTimersByTime(300);
  celebration.play(2);
  vi.advanceTimersByTime(300);
  expect([...celebration.active()]).toEqual([2]);
  vi.advanceTimersByTime(300);
  expect(celebration.active().size).toBe(0);
});
