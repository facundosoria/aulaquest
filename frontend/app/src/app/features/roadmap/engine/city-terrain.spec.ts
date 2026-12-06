import * as THREE from 'three';
import { describe, it, expect } from 'vitest';
import { buildCityTerrain, cityGroundHeight } from './city-terrain';
import { genCitySectionWorld } from '../domain/world-gen/city-world';
describe('city terrain rendering', () => {
  it('renders elevated land and sloped streets with finite geometry', () => {
    const layout = genCitySectionWorld(
      {
        id: 'city',
        title: 'City',
        description: '',
        order: 1,
        biome: 'japan',
        modules: Array.from({ length: 10 }, (_, i) => ({
          id: `n${i}`,
          title: 'Node',
          description: '',
          order: i,
          attachments: [],
          iconKey: 'generic_sword',
        })),
      },
      'course',
    );
    const terrain = buildCityTerrain(layout, 2, Math.sqrt(3));
    terrain.updateMatrixWorld(true);
    const bounds = new THREE.Box3().setFromObject(terrain);
    expect(bounds.max.y).toBeGreaterThan(1);
    const surface = terrain.getObjectByName('city-walkable-surface')!;
    for (const tile of layout.roads) {
      const x = 2 * (tile.q + tile.r / 2) + 0.3,
        z = Math.sqrt(3) * tile.r + 0.2;
      const ray = new THREE.Raycaster(new THREE.Vector3(x, 100, z), new THREE.Vector3(0, -1, 0));
      const hit = ray.intersectObject(surface)[0];
      expect(hit).toBeDefined();
      expect(Math.abs(cityGroundHeight(layout, x, z, 2, Math.sqrt(3)) - hit.point.y)).toBeLessThan(
        0.025,
      );
    }
    terrain.traverse(o => {
      if (o instanceof THREE.Mesh) {
        const p = (o as THREE.Mesh).geometry.getAttribute('position');
        for (let i = 0; i < p.count; i++) expect(Number.isFinite(p.getY(i))).toBe(true);
      }
    });
    expect(cityGroundHeight(layout, 6 + 10, Math.sqrt(3) * 10, 2, Math.sqrt(3))).toBeGreaterThan(0);
    expect(cityGroundHeight({ ...layout, city: false }, 6, 10, 2, Math.sqrt(3))).toBe(0);
  });
});
