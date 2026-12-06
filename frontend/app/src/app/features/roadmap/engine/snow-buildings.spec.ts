import * as THREE from 'three';
import { describe, expect, it } from 'vitest';
import { SNOW_KIT } from '../domain/world-gen/snow-kit';
import { fitSnowBuilding, stripSnowBuildingScenery } from './snow-buildings';

describe('snow building placement', () => {
  it('preserves ornaments parented to architecture even when their names match exterior props', () => {
    const group = new THREE.Group();
    const portal = new THREE.Group();
    portal.name = 'Portal_jamba';
    for (const name of ['Antorcha_mural', 'Estandarte_portal', 'Valla_balcon']) {
      const ornament = new THREE.Group();
      ornament.name = name;
      portal.add(ornament);
    }
    group.add(portal);
    stripSnowBuildingScenery(group, SNOW_KIT.castle);
    expect(portal.children.map(object => object.name)).toEqual([
      'Antorcha_mural',
      'Estandarte_portal',
      'Valla_balcon',
    ]);
  });
  it.each([
    [SNOW_KIT.annex, 1.92],
    [SNOW_KIT.tower, 2.28],
    [SNOW_KIT.castle, 3.84],
  ] as const)(
    'fits %s without changing its map transform or accumulating scale',
    (model, width) => {
      const group = new THREE.Group();
      const mesh = new THREE.Mesh(new THREE.BoxGeometry(6, 8, 10));
      mesh.position.set(3, -1, -4);
      group.add(mesh);
      group.position.set(12, 2, -6);
      fitSnowBuilding(group, model, 2.5);
      const bounds = new THREE.Box3().setFromObject(group);
      const size = bounds.getSize(new THREE.Vector3());
      expect(Math.max(size.x, size.z)).toBeCloseTo(width);
      expect(bounds.min.y).toBeLessThan(2.5);
      const support = (): number =>
        group.getObjectByName('snow-building-fit')!.localToWorld(new THREE.Vector3(0, 0.075, 0)).y;
      expect(support()).toBeCloseTo(2.48);
      expect(group.position.toArray()).toEqual([12, 2, -6]);
      expect(bounds.getCenter(new THREE.Vector3()).x).toBeCloseTo(12);
      expect(bounds.getCenter(new THREE.Vector3()).z).toBeCloseTo(-6);
      fitSnowBuilding(group, model, 2.5);
      expect(new THREE.Box3().setFromObject(group)).toEqual(bounds);
      group.position.set(4, 1, 7);
      group.rotation.y = Math.PI / 3;
      fitSnowBuilding(group, model);
      const moved = new THREE.Box3().setFromObject(group);
      expect(moved.min.y).toBeLessThan(1);
      expect(support()).toBeCloseTo(0.98);
      expect(moved.getCenter(new THREE.Vector3()).x).toBeCloseTo(4);
      expect(moved.getCenter(new THREE.Vector3()).z).toBeCloseTo(7);
      mesh.geometry.dispose();
      (mesh.material as THREE.Material).dispose();
    },
  );
  it('leaves other biome models untouched', () => {
    const group = new THREE.Group();
    const child = new THREE.Group();
    group.add(child);
    fitSnowBuilding(group, 'toString');
    expect(group.children).toEqual([child]);
  });
  it('removes the island, bridge, supports and freestanding props while retaining architecture', () => {
    const group = new THREE.Group();
    for (const name of [
      'Isla_roca_superficie',
      'Puente_arco_0',
      'Puente_larguero_0',
      'Grua_plataforma',
      'Caja_grande',
      'Santuario_pared',
      'Escalera_peldano_0',
      'Portal_jamba',
    ]) {
      const part = new THREE.Group();
      part.name = name;
      group.add(part);
    }
    stripSnowBuildingScenery(group, SNOW_KIT.castle);
    expect(group.children.map(p => p.name)).toEqual([
      'Santuario_pared',
      'Escalera_peldano_0',
      'Portal_jamba',
    ]);
    stripSnowBuildingScenery(group, SNOW_KIT.castle);
    expect(group.children).toHaveLength(3);
    const other = new THREE.Group();
    const island = new THREE.Group();
    island.name = 'Isla_roca_superficie';
    other.add(island);
    stripSnowBuildingScenery(other, '/other-biome.glb');
    expect(other.children).toEqual([island]);
  });
});
