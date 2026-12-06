import { describe, expect, it } from 'vitest';
import {
  buildJapanWaterRoute,
  japanSailingCircuit,
  isWaterSegmentClear,
  JAPAN_BOAT_CLEARANCE,
} from './japan-water-route';

describe('Japan water navigation', () => {
  it('rejects zero-length and non-finite circuits and removes duplicate navigation segments', () => {
    expect(
      japanSailingCircuit([
        { x: 1, z: 1 },
        { x: 1, z: 1 },
      ]),
    ).toEqual({ route: [], lengths: [0], length: 0 });
    expect(
      japanSailingCircuit([
        { x: NaN, z: 1 },
        { x: 3, z: 1 },
      ]).route,
    ).toEqual([]);
    const circuit = japanSailingCircuit([
      { x: 0, z: 0 },
      { x: 0, z: 0 },
      { x: 3, z: 0 },
    ]);
    expect(circuit.route).toHaveLength(2);
    expect(circuit.lengths).toEqual([0, 3, 6]);
    expect(circuit.length).toBe(6);
  });
  it('detours around isolated land and keeps the entire closed route clear for the hull', () => {
    const obstacles = [
      { x: 0, z: 0, radius: 24 },
      { x: -27, z: 0, radius: 3 },
      { x: 0, z: 28, radius: 4 },
      { x: 25, z: -12, radius: 4 },
    ];
    const route = buildJapanWaterRoute(27, 46, obstacles);
    expect(route.length).toBeGreaterThan(3);
    for (let i = 0; i < route.length; i++) {
      expect(isWaterSegmentClear(route[i], route[(i + 1) % route.length], obstacles)).toBe(true);
    }
    expect(route.some(p => Math.hypot(p.x, p.z) > 30)).toBe(true);
  });

  it('rejects a crossing even when both endpoints are water', () => {
    expect(isWaterSegmentClear({ x: -6, z: 0 }, { x: 6, z: 0 }, [{ x: 0, z: 0, radius: 2 }])).toBe(
      false,
    );
    expect(
      isWaterSegmentClear(
        { x: -6, z: 2 + JAPAN_BOAT_CLEARANCE + 0.1 },
        { x: 6, z: 2 + JAPAN_BOAT_CLEARANCE + 0.1 },
        [{ x: 0, z: 0, radius: 2 }],
      ),
    ).toBe(true);
  });

  it('does not place boats when the water region is completely blocked', () => {
    expect(buildJapanWaterRoute(10, 15, [{ x: 0, z: 0, radius: 30 }])).toEqual([]);
  });
});
