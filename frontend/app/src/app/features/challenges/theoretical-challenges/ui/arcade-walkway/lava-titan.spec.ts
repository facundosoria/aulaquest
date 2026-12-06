import { describe, expect, it } from 'vitest';
import { TITAN_DURATION_MS, TITAN_SOURCES, titanFrame, titanProgress } from './lava-titan';

describe('Lava titan V2 timeline', () => {
  it('offers a stable hand during the complete 380 ms boarding interval', () => {
    expect(titanFrame(720).pose).toBe('titan/rise_01.png');
    expect(titanFrame(1640).pose).toBe('titan/hand_extend_01.png');
    for (const time of [2260, 2400, 2639]) {
      expect(titanFrame(time).pose).toBe('titan/hand_hold_01.png');
      expect(titanFrame(time).seat).toEqual([290, 139]);
    }
    expect(TITAN_DURATION_MS).toBe(5740);
  });
  it('keeps the pet safe before sinking and removes the titan before review', () => {
    expect(titanFrame(3400).pose).toBe('titan/hand_lower_01.png');
    expect(titanFrame(3820).seat).toEqual([290, 139]);
    expect(titanProgress(4200, 3820, 4200)).toBe(1);
    expect(titanFrame(4199).pose).toBe('titan/hand_hold_01.png');
    expect(titanFrame(4200).pose).toBe('titan/sink_01.png');
    expect(titanFrame(5110).pose).toBeNull();
    expect(titanFrame(TITAN_DURATION_MS).pose).toBeNull();
  });
  it('loads only production assets from V2, without the old pool or preview images', () => {
    expect(TITAN_SOURCES).toHaveLength(40);
    expect(TITAN_SOURCES.every(path => path.includes('/v2/'))).toBe(true);
    expect(TITAN_SOURCES.some(path => /previews|lava_pool|eruption|smoke/.test(path))).toBe(false);
  });
});
