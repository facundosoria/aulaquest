import * as THREE from 'three';
import { describe, expect, it } from 'vitest';
import { LAVA_KIT } from '../domain/world-gen/lava-kit';
import { fitLavaBuilding, stripLavaBuildingScenery } from './lava-buildings';

describe('lava building placement', () => {
  it('removes detached terrain and bridge supports while keeping architectural children', () => {
    const group = new THREE.Group();
    for (const name of [
      'Isla_roca_superficie',
      'Puente_arco_0',
      'Plinto_fortaleza',
      'Anclaje_cadena',
    ]) {
      const part = new THREE.Group();
      part.name = name;
      group.add(part);
    }
    const tower = new THREE.Group();
    tower.name = 'Torre_pared';
    const ornament = new THREE.Group();
    ornament.name = 'Puente_balcon';
    tower.add(ornament);
    group.add(tower);
    stripLavaBuildingScenery(group, LAVA_KIT.castle);
    expect(group.children).toEqual([tower]);
    expect(tower.children).toEqual([ornament]);
    stripLavaBuildingScenery(group, LAVA_KIT.castle);
    expect(group.children).toEqual([tower]);
    stripLavaBuildingScenery(tower, '/another-biome.glb');
    expect(tower.children).toEqual([ornament]);
  });

  it.each([
    [LAVA_KIT.annex, 1.92],
    [LAVA_KIT.tower, 2.28],
    [LAVA_KIT.castle, 4.48],
  ] as const)(
    'fits %s to its footprint and seats an off-center base without cumulative scaling',
    (model, width) => {
      const group = new THREE.Group();
      const mesh = new THREE.Mesh(new THREE.BoxGeometry(6, 8, 10));
      mesh.position.set(3, -1, -4);
      group.add(mesh);
      group.position.set(12, 2, -6);
      fitLavaBuilding(group, model, 2.5);
      const box = new THREE.Box3().setFromObject(group);
      const size = box.getSize(new THREE.Vector3());
      expect(Math.max(size.x, size.z)).toBeCloseTo(width);
      const ground = (): number =>
        group.getObjectByName('lava-building-fit')!.localToWorld(new THREE.Vector3()).y;
      expect(ground()).toBeCloseTo(2.48);
      expect(box.getCenter(new THREE.Vector3()).x).toBeCloseTo(12);
      expect(box.getCenter(new THREE.Vector3()).z).toBeCloseTo(-6);
      fitLavaBuilding(group, model, 2.5);
      expect(new THREE.Box3().setFromObject(group)).toEqual(box);
      group.position.set(4, 1, 7);
      group.rotation.y = Math.PI / 3;
      fitLavaBuilding(group, model);
      const moved = new THREE.Box3().setFromObject(group);
      expect(ground()).toBeCloseTo(0.98);
      expect(moved.getCenter(new THREE.Vector3()).x).toBeCloseTo(4);
      expect(moved.getCenter(new THREE.Vector3()).z).toBeCloseTo(7);
      mesh.geometry.dispose();
      (mesh.material as THREE.Material).dispose();
    },
  );

  it('does not wrap or modify buildings from another biome', () => {
    const group = new THREE.Group();
    const child = new THREE.Group();
    group.add(child);
    fitLavaBuilding(group, 'toString');
    expect(group.children).toEqual([child]);
    expect(group.scale.toArray()).toEqual([1, 1, 1]);
  });
});
