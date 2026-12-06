import * as THREE from 'three';
import { describe, expect, it } from 'vitest';
import { SnowResources } from './snow-resources';
import { buildSnowWildlife } from './snow-wildlife';

describe('snow wildlife buffers', () => {
  it.each([0, 1, 3, 7])('allocates every part from the actual layout of %s rinks', count => {
    const owner = new SnowResources();
    const ponds = Array.from({ length: count }, (_, i) => new THREE.Vector2(i * 20, 0));
    const wildlife = buildSnowWildlife(owner, ponds);
    for (const mesh of wildlife.group.children as THREE.InstancedMesh[]) {
      expect(mesh.count, mesh.name).toBe(mesh.instanceMatrix.count);
      expect(Array.from(mesh.instanceMatrix.array).every(Number.isFinite), mesh.name).toBe(true);
    }
    expect((wildlife.group.getObjectByName('penguins') as THREE.InstancedMesh).count).toBe(
      count * 3,
    );
    owner.dispose();
  });

  it('does not upload frozen poses or the static ice on every frame', () => {
    const owner = new SnowResources();
    const wildlife = buildSnowWildlife(owner, [new THREE.Vector2(30, 0)]);
    const meshes = wildlife.group.children as THREE.InstancedMesh[];
    const versions = (): number[] => meshes.map(mesh => mesh.instanceMatrix.version);
    const ice = wildlife.group.getObjectByName('skating-ponds') as THREE.InstancedMesh;
    const iceVersion = ice.instanceMatrix.version;
    wildlife.update(0.1, false);
    expect(ice.instanceMatrix.version).toBe(iceVersion);
    const frozen = versions();
    for (let i = 0; i < 10; i++) wildlife.update(0.1, true);
    expect(versions()).toEqual(frozen);
    wildlife.update(0.1, false);
    expect(versions()).not.toEqual(frozen);
    owner.dispose();
  });
});
