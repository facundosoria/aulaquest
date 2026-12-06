import { describe, expect, it } from 'vitest';
import { ZONE_ISLAND_RADIUS, buildZoneIsland, zoneApproach, zoneIslandSpots } from './zone-island';

describe('zone islands of the archipelago (HU-58)', () => {
  it('floats the zones beside their unit, on its open-sea side, without touching it', () => {
    const spots = zoneIslandSpots(24, 0, 4.8, 3);

    expect(spots).toHaveLength(3);
    for (const spot of spots) {
      const distance = Math.hypot(spot.x - 24, spot.z);
      expect(distance).toBeGreaterThan(4.8 + ZONE_ISLAND_RADIUS);
      expect(spot.x).toBeGreaterThan(24 - 1);
    }
  });

  it('keeps two zones of the same unit apart', () => {
    const [a, b] = zoneIslandSpots(-24, 10, 4.8, 2);

    expect(Math.hypot(a.x - b.x, a.z - b.z)).toBeGreaterThan(ZONE_ISLAND_RADIUS * 2);
  });

  it('never overlaps many zones of a unit: the ones that do not fit go to a farther ring', () => {
    const spots = zoneIslandSpots(0, 10, 4.8, 9);

    expect(spots).toHaveLength(9);
    for (let i = 0; i < spots.length; i++) {
      for (let j = i + 1; j < spots.length; j++) {
        const apart = Math.hypot(spots[i].x - spots[j].x, spots[i].z - spots[j].z);
        expect(apart).toBeGreaterThan(ZONE_ISLAND_RADIUS * 2);
      }
    }
    const distances = spots.map(spot => Math.hypot(spot.x, spot.z - 10));
    expect(Math.max(...distances)).toBeGreaterThan(Math.min(...distances) + ZONE_ISLAND_RADIUS);
  });

  it('keeps the zones inside the map board', () => {
    for (const spot of zoneIslandSpots(42, 26, 4.8, 4)) {
      expect(Math.abs(spot.x)).toBeLessThanOrEqual(48);
      expect(Math.abs(spot.z)).toBeLessThanOrEqual(32);
    }
  });

  it('places the boat off the far coast, facing the island', () => {
    const spot = { x: 30, z: 0, angle: 0 };

    const approach = zoneApproach(spot);

    expect(approach.x).toBeGreaterThan(30 + ZONE_ISLAND_RADIUS);
    expect(approach.z).toBeCloseTo(0);
    // Heading west (back to the island): sin(heading) < 0
    expect(Math.sin(approach.heading)).toBeLessThan(0);
  });

  it('crowns the island with a portal that faces its unit', () => {
    const island = buildZoneIsland({ x: 30, z: 0, angle: 0 }, { x: 24, z: 0 }, 'zombie', 'open');

    const portal = island.group.getObjectByName('zone-portal')!;
    expect(island.group.position.x).toBe(30);
    expect(Math.sin(portal.rotation.y)).toBeLessThan(0);
    expect(island.selection.visible).toBe(false);
  });

  it('dresses the portal in the style of the biome', () => {
    const at = { x: 30, z: 0, angle: 0 };
    const unit = { x: 24, z: 0 };
    const ice = (biome: 'snow' | 'meadow'): unknown =>
      buildZoneIsland(at, unit, biome, 'open').group.getObjectByName('zone-portal-ice');

    expect(ice('snow')).toBeTruthy();
    expect(ice('meadow')).toBeUndefined();
  });

  it('bars the portal of a locked zone, and only of a locked one', () => {
    const at = { x: 30, z: 0, angle: 0 };
    const unit = { x: 24, z: 0 };

    expect(
      buildZoneIsland(at, unit, 'meadow', 'locked').group.getObjectByName('zone-portal-bar'),
    ).toBeTruthy();
    expect(
      buildZoneIsland(at, unit, 'meadow', 'open').group.getObjectByName('zone-portal-bar'),
    ).toBeUndefined();
    expect(
      buildZoneIsland(at, unit, 'meadow', 'complete').group.getObjectByName('zone-portal-bar'),
    ).toBeUndefined();
  });
});
