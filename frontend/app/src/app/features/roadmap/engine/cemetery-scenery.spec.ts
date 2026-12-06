import * as THREE from 'three';
import { describe, expect, it, vi } from 'vitest';
import { buildCemeteryScenery } from './cemetery-scenery';

const land = Array.from({ length: 22 }, (_, i) => ({ x: i * 2, z: Math.sin(i / 4) * 5 }));

describe('Cemetery landscape', () => {
  it('keeps the ground rim beyond a very long offset world', () => {
    const scenery = buildCemeteryScenery(
      [
        { x: 500, z: -100 },
        { x: 5500, z: -100 },
      ],
      2,
    );
    scenery.group.updateMatrixWorld(true);
    const ground = scenery.group.getObjectByName('cemetery-ground')!;
    const bounds = new THREE.Box3().setFromObject(ground);
    expect(bounds.min.x).toBeLessThanOrEqual(500 - 330);
    expect(bounds.max.x).toBeGreaterThanOrEqual(5500 + 330);
    scenery.dispose();
  });
  it('loads land even when the random gate leaves all tree geometry empty', () => {
    const scenery = buildCemeteryScenery([{ x: 0, z: 0 }], 2, () => 0.99);
    expect(scenery.group.getObjectByName('cemetery-trees')).toBeUndefined();
    expect(scenery.group.getObjectByName('cemetery-ground')).toBeDefined();
    scenery.dispose();
  });
  it.each([1, 2, 3.5])('preserves a branched path and its input at world scale %s', scale => {
    const path = Array.from({ length: 9 }, (_, i) => ({ x: i * scale, z: 0 })).concat(
      Array.from({ length: 7 }, (_, i) => ({ x: 4 * scale, z: i * scale })),
    );
    const original = structuredClone(path);
    const scenery = buildCemeteryScenery(path, scale);
    expect(path).toEqual(original);
    for (const decoration of scenery.placements) {
      for (const tile of path) {
        expect(
          Math.hypot(decoration.x - tile.x, decoration.z - tile.z) - decoration.radius,
        ).toBeGreaterThan(1.3 * scale);
      }
    }
    scenery.dispose();
  });

  it('builds a finite fallback landscape for a world with no tiles', () => {
    const scenery = buildCemeteryScenery([], 2);
    expect(scenery.placements.length).toBeGreaterThan(0);
    expect(scenery.placements.every(p => Number.isFinite(p.x) && Number.isFinite(p.z))).toBe(true);
    expect(() => {
      scenery.update(0.1);
      scenery.dispose();
      scenery.update(1);
    }).not.toThrow();
  });

  it('fills the surroundings without placing scenery over playable hexes', () => {
    const scenery = buildCemeteryScenery(land, 2);
    expect(scenery.placements.length).toBeGreaterThan(100);
    expect(new Set(scenery.placements.map(p => p.kind))).toEqual(
      new Set(['district', 'graveyard', 'cypress', 'lantern', 'haunted-tree', 'ruin']),
    );
    for (const p of scenery.placements) {
      for (const tile of land) {
        expect(Math.hypot(p.x - tile.x, p.z - tile.z)).toBeGreaterThan(p.radius + 2.5);
      }
    }
    const ground = scenery.group.getObjectByName('cemetery-ground') as THREE.Mesh;
    expect(new THREE.Box3().setFromObject(ground).getSize(new THREE.Vector3()).x).toBeGreaterThan(
      500,
    );
    const terrain = ground.geometry.getAttribute('position');
    const heights = Array.from({ length: terrain.count }, (_, i) => terrain.getZ(i));
    expect(Math.max(...heights) - Math.min(...heights)).toBeGreaterThan(0.1);
    expect(scenery.group.getObjectByName('cemetery-spirits')).toBeDefined();
    expect(scenery.group.getObjectByName('cemetery-ground-fog')).toBeDefined();
    scenery.dispose();
  });

  it('is deterministic, freezes ambient motion and releases owned resources once', () => {
    const a = buildCemeteryScenery(land, 2);
    const b = buildCemeteryScenery(land, 2);
    expect(a.placements).toEqual(b.placements);
    const wisps = a.group.getObjectByName('cemetery-fireflies') as THREE.Points;
    const start = Array.from(wisps.geometry.attributes['position'].array);
    a.update(1, true);
    expect(Array.from(wisps.geometry.attributes['position'].array)).toEqual(start);
    a.group.visible = false;
    a.update(1);
    expect(Array.from(wisps.geometry.attributes['position'].array)).toEqual(start);
    a.group.visible = true;
    a.update(1);
    expect(Array.from(wisps.geometry.attributes['position'].array)).not.toEqual(start);
    const released = vi.fn();
    wisps.geometry.addEventListener('dispose', released);
    a.dispose();
    a.dispose();
    expect(released).toHaveBeenCalledTimes(1);
    expect(a.group.children).toHaveLength(0);
    b.dispose();
  });
});
