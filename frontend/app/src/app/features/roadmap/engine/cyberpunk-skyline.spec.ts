import * as THREE from 'three';
import { describe, expect, it } from 'vitest';

import type { WorldLayout } from '../domain/world-gen/world-gen';
import { buildSkyline, driftClouds } from './cyberpunk-skyline';

interface SkylineFixture {
  scene: THREE.Scene;
  result: ReturnType<typeof buildSkyline>;
  shell: THREE.InstancedMesh;
  fxRoot: THREE.Sprite;
  facade: THREE.InstancedMesh;
  cloudTexture: THREE.Texture;
}

function skyline(): SkylineFixture {
  const scene = new THREE.Scene();
  const layout = {
    tiles: [
      { q: 0, r: 0 },
      { q: 10, r: 0 },
      { q: 0, r: 10 },
    ],
    islets: [],
    ridge: [],
    roads: [],
  } as unknown as WorldLayout;
  const cloudTexture = new THREE.Texture();
  const result = buildSkyline({ scene, layout, ax: (q, r) => [q, r], cloudTexture });
  const shell = result.objs.find(
    object => (object as THREE.InstancedMesh).isInstancedMesh,
  ) as THREE.InstancedMesh;
  const fxRoot = result.clouds.find(cloud => cloud.userData['skylineFxRoot'])!;
  const facade = fxRoot.children[0] as THREE.InstancedMesh;
  return { scene, result, shell, fxRoot, facade, cloudTexture };
}

describe('cyberpunk skyline', () => {
  it('builds stepped supertall silhouettes and attached facade details in two instanced draws', () => {
    const { scene, result, shell, fxRoot, facade } = skyline();
    expect(shell.count).toBe(30 * 6);
    expect(facade.count).toBeGreaterThan(1800);
    expect(facade.count).toBeLessThan(4000);
    expect(fxRoot.children).toEqual([facade]);
    expect(
      scene.children.filter(object => (object as THREE.InstancedMesh).isInstancedMesh),
    ).toEqual([shell]);
    expect(result.objs.filter(object => (object as THREE.InstancedMesh).isInstancedMesh)).toEqual([
      shell,
    ]);
    expect(shell.castShadow).toBe(false);
    expect(facade.castShadow).toBe(false);
    expect((facade.material as THREE.MeshBasicMaterial).toneMapped).toBe(false);

    const matrix = new THREE.Matrix4();
    const position = new THREE.Vector3();
    const scale = new THREE.Vector3();
    const rotation = new THREE.Quaternion();
    const widths: number[] = [];
    let highest = -Infinity;
    for (let index = 0; index < 6; index++) {
      shell.getMatrixAt(index, matrix);
      matrix.decompose(position, rotation, scale);
      widths.push(scale.x);
      highest = Math.max(highest, position.y + scale.y / 2);
    }
    expect(widths[0]).toBeGreaterThan(widths[1]);
    expect(widths[1]).toBeGreaterThan(widths[2]);
    expect(highest).toBeGreaterThan(20);
  });

  it('keeps silhouette scenery when FX is off and leaves facade fixed during cloud drift', () => {
    const { result, shell, fxRoot, facade } = skyline();
    const facadeMatrix = facade.instanceMatrix.array.slice();
    for (const cloud of result.clouds) cloud.visible = false;
    expect(shell.visible).toBe(true);
    expect(fxRoot.visible).toBe(false);
    driftClouds(result.clouds, 200);
    expect(fxRoot.position.x).toBe(0);
    expect(fxRoot.position.z).toBe(0);
    expect(facade.instanceMatrix.array).toEqual(facadeMatrix);
    for (const cloud of result.clouds) cloud.visible = true;
    expect(fxRoot.visible).toBe(true);
  });

  it('uses deterministic geometry and exposes owned resources for service disposal', () => {
    const first = skyline();
    const second = skyline();
    expect(first.shell.instanceMatrix.array).toEqual(second.shell.instanceMatrix.array);
    expect(first.facade.instanceMatrix.array).toEqual(second.facade.instanceMatrix.array);
    expect(first.result.objs).toContain(first.fxRoot);
    expect(first.result.objs).toContain(first.shell);
    expect(first.shell.geometry).not.toBe(first.facade.geometry);
    expect(first.shell.material).not.toBe(first.facade.material);
    expect(first.result.clouds).toHaveLength(136);
  });
});
