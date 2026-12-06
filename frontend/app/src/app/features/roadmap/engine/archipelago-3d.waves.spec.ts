import { describe, expect, it } from 'vitest';

import { gerstnerWave, waveCoastalFactor, waveHeight } from './archipelago-3d.waves';

const ISLAND = { x: 0, z: 0 };

describe('archipelago waves', () => {
  it('leaves the open sea at full swell when there are no islands', () => {
    expect(waveCoastalFactor(20, 20, [])).toBe(1);
  });

  it('calms the water next to an island and recovers it on the open sea', () => {
    expect(waveCoastalFactor(0, 0, [ISLAND])).toBeCloseTo(0.08);
    expect(waveCoastalFactor(20, 20, [ISLAND])).toBe(1);
  });

  it('uses the same coastal factor for the height and the Gerstner wave', () => {
    const t = 3.25;
    const height = waveHeight(0, 0, t, [ISLAND]);
    const gerstner = gerstnerWave(0, 0, t, [ISLAND]);

    expect(gerstner.y).toBeCloseTo(height);
    expect(gerstner.normHeight).toBeGreaterThanOrEqual(0);
    expect(gerstner.normHeight).toBeLessThanOrEqual(1);
  });

  it('keeps the horizontal displacement bounded', () => {
    const point = gerstnerWave(12, -7, 8, [{ x: 40, z: 40 }]);

    expect(Math.abs(point.x - 12)).toBeLessThan(0.05);
    expect(Math.abs(point.z + 7)).toBeLessThan(0.05);
  });
});
