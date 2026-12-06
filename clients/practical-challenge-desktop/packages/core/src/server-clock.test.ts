import { describe, expect, it } from 'vitest';
import type { Clock } from './ports/clock';
import { MAX_PLAUSIBLE_SKEW_MS, createServerClock } from './server-clock';

function fakeClock(wallMs: number, monotonicMs = 0) {
  const state = { wallMs, monotonicMs };
  const clock: Clock = { nowMs: () => state.wallMs, monotonicMs: () => state.monotonicMs };
  return {
    clock,
    /** Time passes normally: both clocks advance. */
    tick(ms: number) {
      state.wallMs += ms;
      state.monotonicMs += ms;
    },
    /** The student moves the PC clock: only the wall clock jumps. */
    jumpWall(ms: number) {
      state.wallMs += ms;
    },
  };
}

describe('ServerClock', () => {
  it('uses the wall clock until a response was seen', () => {
    const fake = fakeClock(1_000_000);
    const server = createServerClock(fake.clock);
    expect(server.nowMs()).toBe(1_000_000);
    expect(server.skewMs()).toBe(0);
  });

  it('adopts the server time of the Date header, centered in its one second resolution', () => {
    const fake = fakeClock(1_000_000);
    const server = createServerClock(fake.clock);
    server.observe(1_090_000); // the server is 90 s ahead of the PC
    expect(server.nowMs()).toBe(1_090_500);
    expect(server.skewMs()).toBe(90_500);
  });

  it('keeps following the server as time passes', () => {
    const fake = fakeClock(1_000_000);
    const server = createServerClock(fake.clock);
    server.observe(940_000); // the server is 60 s behind
    fake.tick(10_000);
    expect(server.nowMs()).toBe(940_500 + 10_000);
  });

  it('is not moved by a jump of the PC wall clock', () => {
    const fake = fakeClock(1_000_000);
    const server = createServerClock(fake.clock);
    server.observe(1_000_000);
    fake.tick(5_000);
    const before = server.nowMs();
    fake.jumpWall(3_600_000); // +1 hour on the PC clock
    expect(server.nowMs()).toBe(before);
  });

  it('uses the latest observation', () => {
    const fake = fakeClock(1_000_000);
    const server = createServerClock(fake.clock);
    server.observe(1_100_000);
    fake.tick(1_000);
    server.observe(1_001_000);
    expect(server.nowMs()).toBe(1_001_500);
  });

  it('reports whether the observation was adopted', () => {
    const fake = fakeClock(1_000_000);
    const server = createServerClock(fake.clock);
    expect(server.observe(1_090_000)).toBe(true);
    expect(server.observe(Number.NaN)).toBe(false);
  });

  it.each([
    ['ahead', 1 + MAX_PLAUSIBLE_SKEW_MS],
    ['behind', -1 - MAX_PLAUSIBLE_SKEW_MS],
  ])(
    'ignores a Date more than 24 h %s of the PC clock and keeps the previous estimate',
    (_n, d) => {
      const fake = fakeClock(10 * MAX_PLAUSIBLE_SKEW_MS);
      const server = createServerClock(fake.clock);
      server.observe(10 * MAX_PLAUSIBLE_SKEW_MS + 60_000);
      const before = server.nowMs();

      expect(server.observe(10 * MAX_PLAUSIBLE_SKEW_MS + d)).toBe(false);
      expect(server.nowMs()).toBe(before);
    },
  );

  it('adopts a skew right at the bound', () => {
    const fake = fakeClock(10 * MAX_PLAUSIBLE_SKEW_MS);
    const server = createServerClock(fake.clock);
    expect(server.observe(10 * MAX_PLAUSIBLE_SKEW_MS + MAX_PLAUSIBLE_SKEW_MS)).toBe(true);
  });

  it.each([Number.NaN, Number.POSITIVE_INFINITY])('ignores %s', (value) => {
    const fake = fakeClock(1_000_000);
    const server = createServerClock(fake.clock);
    server.observe(value);
    expect(server.nowMs()).toBe(1_000_000);
  });
});
