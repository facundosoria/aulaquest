import { describe, expect, it } from 'vitest';

import { insideAny, standSpot } from './stand-spot';

const near = (a: number, b: number): boolean => Math.abs(a - b) < 1e-9;

describe('standSpot', () => {
  const center = { x: 0, z: 0 };

  it('stands on the side that faces the character when it is free', () => {
    const p = standSpot(center, 2, { x: 0, z: 10 }, () => true);
    expect(p).not.toBeNull();
    expect(near(p!.x, 0)).toBe(true);
    expect(near(p!.z, 2)).toBe(true);
  });

  it('keeps the ring distance from the center', () => {
    const p = standSpot(center, 1.5, { x: 3, z: -4 }, () => true)!;
    expect(near(Math.hypot(p.x, p.z), 1.5)).toBe(true);
  });

  it('turns around the target until it finds a free point, closest to the facing side first', () => {
    // Only the half below the target (z < 0) is free; the character comes from above
    const p = standSpot(center, 2, { x: 0, z: 10 }, q => q.z < -0.1)!;
    expect(p.z).toBeLessThan(0);
    // The first free candidates turning from the top are at ±120° from it, not straight below
    expect(near(Math.abs(p.x), 2 * Math.sin((2 * Math.PI) / 3))).toBe(true);
  });

  it('returns null when no point around the target is free', () => {
    expect(standSpot(center, 2, { x: 1, z: 1 }, () => false)).toBeNull();
  });

  it('works when the character stands on the center itself', () => {
    expect(standSpot(center, 2, center, () => true)).not.toBeNull();
  });
});

describe('insideAny', () => {
  const tower = { x: 0, z: 0, r: 0.84 };

  it('reserves the full rectangular building footprint without blocking distant corners', () => {
    const building = { ...tower, bounds: { minX: -2, maxX: 2, minZ: -0.5, maxZ: 0.5 } };
    expect(insideAny({ x: 1.8, z: 0 }, [building], 0.5)).toBe(true);
    expect(insideAny({ x: 0, z: 1.2 }, [building], 0.5)).toBe(false);
  });

  it('counts the character radius as part of the obstacle', () => {
    // Tower collider 0.84 + character 0.5 = 1.34: the old tower spot at 1.14 was inside
    expect(insideAny({ x: 1.14, z: 0 }, [tower], 0.5)).toBe(true);
    expect(insideAny({ x: 1.5, z: 0 }, [tower], 0.5)).toBe(false);
  });

  it('is false with no obstacles', () => {
    expect(insideAny({ x: 0, z: 0 }, [], 0.5)).toBe(false);
  });
});
