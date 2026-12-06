import { describe, expect, it } from 'vitest';
import { seaRoute, type SeaObstacle, type SeaPoint } from './sea-route';
import { ZONE_ISLAND_RADIUS, zoneApproach, zoneIslandSpots } from './zone-island';

const SEA = { clearance: 1.75, halfX: 47, halfZ: 32 };

/** The closest the route gets to any island, measured from its coast. */
function closestToLand(route: SeaPoint[], islands: readonly SeaObstacle[]): number {
  let closest = Infinity;
  for (let i = 1; i < route.length; i++) {
    const [a, b] = [route[i - 1], route[i]];
    const samples = Math.max(1, Math.ceil(Math.hypot(b.x - a.x, b.z - a.z) / 0.25));
    for (let s = 0; s <= samples; s++) {
      const t = s / samples;
      const p = { x: a.x + (b.x - a.x) * t, z: a.z + (b.z - a.z) * t };
      for (const o of islands) closest = Math.min(closest, Math.hypot(p.x - o.x, p.z - o.z) - o.r);
    }
  }
  return closest;
}

describe('sea route of the archipelago boat (HU-58)', () => {
  it('sails straight when no island is on the way', () => {
    const from = { x: -10, z: 0 };
    const to = { x: 10, z: 0 };

    expect(seaRoute(from, to, [{ x: 0, z: 20, r: 3 }], SEA)).toEqual([from, to]);
  });

  it('goes around an island in the middle instead of through it', () => {
    const island = { x: 0, z: 0, r: 4 };
    const from = { x: -15, z: 0 };
    const to = { x: 15, z: 0 };

    const route = seaRoute(from, to, [island], SEA);

    expect(route[0]).toEqual(from);
    expect(route.at(-1)).toEqual(to);
    expect(route.length).toBeGreaterThan(2);
    expect(closestToLand(route, [island])).toBeGreaterThan(1);
  });

  it('reaches a zone island behind its unit without crossing the unit', () => {
    // A unit off the center, as the archipelago lays it, with its zone on the open-sea side
    const unit = { x: 20, z: 0, r: 4.8 };
    const [spot] = zoneIslandSpots(unit.x, unit.z, unit.r, 1);
    const zone = { x: spot.x, z: spot.z, r: ZONE_ISLAND_RADIUS * 0.9 };
    const dock = zoneApproach(spot);
    const from = { x: -10, z: 0 };

    const route = seaRoute(from, { x: dock.x, z: dock.z }, [unit, zone], SEA);

    expect(closestToLand(route, [unit])).toBeGreaterThan(1);
    expect(route.at(-1)).toEqual({ x: dock.x, z: dock.z });
  });

  it('finds its way through many islands, the zones of a unit too', () => {
    const unit = { x: 0, z: 10, r: 4.8 };
    const zones = zoneIslandSpots(unit.x, unit.z, unit.r, 9).map(spot => ({
      x: spot.x,
      z: spot.z,
      r: ZONE_ISLAND_RADIUS * 0.9,
    }));
    const islands = [unit, ...zones, { x: -20, z: -10, r: 5 }, { x: 22, z: -8, r: 5 }];
    const from = { x: 0, z: -28 };
    const dock = zoneApproach(zoneIslandSpots(unit.x, unit.z, unit.r, 9)[8]);

    const route = seaRoute(from, { x: dock.x, z: dock.z }, islands, SEA);

    expect(route.length).toBeGreaterThan(2);
    // Every stretch keeps off the land, the last one up to the pier of the target zone
    expect(closestToLand(route.slice(0, -1), islands)).toBeGreaterThan(1);
  });

  it('keeps the straight line when the target is closed in by land', () => {
    const from = { x: -20, z: 0 };
    const to = { x: 20, z: 0 };
    const ring = Array.from({ length: 24 }, (_, i) => ({
      x: 20 + Math.cos((i / 24) * Math.PI * 2) * 6,
      z: Math.sin((i / 24) * Math.PI * 2) * 6,
      r: 2,
    }));

    expect(seaRoute(from, to, ring, SEA)).toEqual([from, to]);
  });
});
