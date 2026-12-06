import { describe, it, expect } from 'vitest';
import * as THREE from 'three';
import { findDesertDuelSite } from './desert-duel-site';
import { buildProcedural } from './world-3d.procedural';

describe('desert ambient placement', () => {
  it('keeps the full walking area outside obstacles and inside the flat sand', () => {
    const obstacles = [{ x: -11, z: -7, r: 6 }];
    const site = findDesertDuelSite(obstacles, 0, 0, 20, 1.8)!;
    expect(site).not.toBeNull();
    expect(Math.hypot(Math.abs(site.x) + 1.8, Math.abs(site.z) + 4.2)).toBeLessThanOrEqual(24);
    expect(
      Math.hypot(Math.max(0, Math.abs(site.x + 11) - 1.8), Math.max(0, Math.abs(site.z + 7) - 4.2)),
    ).toBeGreaterThan(6);
    expect(site).toEqual(findDesertDuelSite(obstacles, 0, 0, 20, 1.8));
  });
  it('omits the cosmetic duel rather than placing it through a crowded map', () => {
    expect(findDesertDuelSite([{ x: 0, z: 0, r: 100 }], 0, 0, 12, 1.8)).toBeNull();
  });
  it('makes windmill legs converge toward their tops', () => {
    const model = buildProcedural('proc:desert_windmill');
    model.updateMatrixWorld(true);
    const legs = model.children.filter(
      o => o instanceof THREE.Mesh && Math.abs(o.position.y - 0.9) < 0.001,
    );
    expect(legs).toHaveLength(4);
    for (const leg of legs) {
      const top = leg.localToWorld(new THREE.Vector3(0, 0.5, 0));
      const bottom = leg.localToWorld(new THREE.Vector3(0, -0.5, 0));
      expect(Math.hypot(top.x, top.z)).toBeLessThan(Math.hypot(bottom.x, bottom.z));
    }
  });
});
