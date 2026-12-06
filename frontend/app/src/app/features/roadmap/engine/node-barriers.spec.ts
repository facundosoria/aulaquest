import * as THREE from 'three';
import { describe, expect, it, vi } from 'vitest';
import { NodeBarriers } from './node-barriers';
import type { Biome } from '../domain/world-gen/world-types';

const biomes: Biome[] = [
  'desert',
  'meadow',
  'pirate',
  'snow',
  'lava',
  'space',
  'japan',
  'cyberpunk',
  'zombie',
  'cemetery',
];

function fixture(): {
  scene: THREE.Scene;
  model: THREE.Mesh<THREE.BoxGeometry, THREE.MeshBasicMaterial>;
  icon: THREE.Group;
} {
  const scene = new THREE.Scene();
  const model = new THREE.Mesh(new THREE.BoxGeometry(2, 5, 3), new THREE.MeshBasicMaterial());
  model.position.set(7, 2.5, -4);
  const icon = new THREE.Group();
  scene.add(model, icon);
  return { scene, model, icon };
}

describe('thematic node barriers', () => {
  it('does not allocate covers or change visibility when all nodes are already open', () => {
    const { scene, model, icon } = fixture();
    icon.visible = false;
    const children = scene.children.slice();
    const barriers = new NodeBarriers(scene);
    barriers.sync(
      'snow',
      [{ id: 'open', nodeId: 'open', model, adornments: [icon] }],
      () => true,
      true,
    );
    expect(scene.children).toEqual(children);
    expect(model.visible).toBe(true);
    expect(icon.visible).toBe(false);
    expect(barriers.isConcealed(model)).toBe(false);
    barriers.dispose();
  });

  it.each(biomes)(
    'restores pre-existing visibility and leaves shared assets intact in %s',
    biome => {
      const { scene, model, icon } = fixture();
      const sourceGeometry = vi.spyOn(model.geometry, 'dispose');
      const sourceMaterial = vi.spyOn(model.material, 'dispose');
      const material = model.material;
      icon.visible = false;
      const barriers = new NodeBarriers(scene);
      const targets = [{ id: 'node', nodeId: 'node', model, adornments: [icon] }];
      barriers.sync(biome, targets, () => false, false);
      expect(barriers.isConcealed(model)).toBe(true);
      expect(barriers.isConcealed(icon)).toBe(true);
      barriers.sync(biome, targets, () => true, false);
      expect(model.visible).toBe(true);
      expect(icon.visible).toBe(false);
      expect(model.material).toBe(material);
      expect(barriers.isConcealed(model)).toBe(false);
      expect(sourceGeometry).not.toHaveBeenCalled();
      expect(sourceMaterial).not.toHaveBeenCalled();
      barriers.dispose();
    },
  );

  it('preserves an initially invisible source when the world is disposed', () => {
    const { scene, model } = fixture();
    model.visible = false;
    const barriers = new NodeBarriers(scene);
    barriers.sync('meadow', [{ id: 'node', nodeId: 'node', model }], () => false, false);
    barriers.dispose();
    expect(model.visible).toBe(false);
    expect(scene.getObjectByName('node-barrier:node')).toBeUndefined();
  });

  it('releases removed nodes and restores only their own sources', () => {
    const { scene, model } = fixture();
    const second = model.clone();
    scene.add(second);
    const barriers = new NodeBarriers(scene);
    const firstTarget = { id: 'first', nodeId: 'first', model };
    const secondTarget = { id: 'second', nodeId: 'second', model: second };
    barriers.sync('snow', [firstTarget, secondTarget], () => false, false);
    const firstCover = scene.getObjectByName('node-barrier:first')!;
    const mesh = firstCover.getObjectByProperty('isMesh', true) as THREE.Mesh;
    const released = vi.spyOn(mesh.geometry, 'dispose');
    barriers.sync('snow', [secondTarget], () => false, false);
    expect(released).toHaveBeenCalledTimes(1);
    expect(model.visible).toBe(true);
    expect(second.visible).toBe(false);
    expect(scene.getObjectByName('node-barrier:first')).toBeUndefined();
    expect(scene.getObjectByName('node-barrier:second')).toBeDefined();
    barriers.dispose();
    expect(released).toHaveBeenCalledTimes(1);
  });

  it('replaces a model with the same node id without leaving a stale cover or hidden source', () => {
    const { scene, model } = fixture();
    const replacement = model.clone();
    replacement.position.x = -12;
    scene.add(replacement);
    const barriers = new NodeBarriers(scene);
    barriers.sync('snow', [{ id: 'node', nodeId: 'node', model }], () => false, false);
    const oldCover = scene.getObjectByName('node-barrier:node')!;
    barriers.sync('snow', [{ id: 'node', nodeId: 'node', model: replacement }], () => false, false);
    const newCover = scene.getObjectByName('node-barrier:node')!;
    expect(newCover).not.toBe(oldCover);
    expect(oldCover.parent).toBeNull();
    expect(model.visible).toBe(true);
    expect(replacement.visible).toBe(false);
    expect(newCover.position.x).toBeCloseTo(-12);
    barriers.dispose();
    expect(replacement.visible).toBe(true);
  });

  it('does not restart an unlock animation on repeated progress refreshes', () => {
    const { scene, model } = fixture();
    const barriers = new NodeBarriers(scene);
    const targets = [{ id: 'node', nodeId: 'node', model }];
    barriers.sync('space', targets, () => false, true);
    barriers.sync('space', targets, () => true, true);
    barriers.update(0.4, new THREE.PerspectiveCamera(), true);
    barriers.sync('space', targets, () => true, true);
    barriers.update(0.3, new THREE.PerspectiveCamera(), true);
    expect(scene.getObjectByName('node-barrier:node')).toBeUndefined();
    expect(model.visible).toBe(true);
    barriers.dispose();
  });

  it('removes a releasing seal immediately when reduced motion or FX off interrupts it', () => {
    const { scene, model } = fixture();
    const barriers = new NodeBarriers(scene);
    const targets = [{ id: 'node', nodeId: 'node', model }];
    barriers.sync('snow', targets, () => false, true);
    barriers.sync('snow', targets, () => true, true);
    barriers.update(0.1, new THREE.PerspectiveCamera(), true);
    barriers.update(0, new THREE.PerspectiveCamera(), false);
    expect(scene.getObjectByName('node-barrier:node')).toBeUndefined();
    expect(model.visible).toBe(true);
    barriers.dispose();
  });

  it('keeps the lock in front of the cover and facing the camera, including an overhead view', () => {
    const { scene, model } = fixture();
    const barriers = new NodeBarriers(scene);
    barriers.sync('snow', [{ id: 'node', nodeId: 'node', model }], () => false, false);
    const cover = scene.getObjectByName('node-barrier:node')!;
    const lock = cover.getObjectByName('barrier-lock')!;
    const camera = new THREE.PerspectiveCamera();
    camera.position.copy(cover.position).add(new THREE.Vector3(-8, 5, -10));
    camera.lookAt(cover.position);
    barriers.update(0, camera, false);
    expect(lock.position.x).toBeLessThan(0);
    expect(lock.position.z).toBeLessThan(0);
    expect(lock.quaternion.angleTo(camera.quaternion)).toBeCloseTo(0);
    camera.position.copy(cover.position).add(new THREE.Vector3(0, 10, 0));
    camera.lookAt(cover.position);
    barriers.update(0, camera, false);
    expect(lock.position.toArray().every(Number.isFinite)).toBe(true);
    expect(lock.quaternion.toArray().every(Number.isFinite)).toBe(true);
    barriers.dispose();
  });

  it('measures a transformed model in world space and never changes its transform', () => {
    const { scene, model } = fixture();
    const parent = new THREE.Group();
    parent.position.set(-9, 2, 4);
    parent.rotation.y = Math.PI / 3;
    parent.scale.set(1.4, 0.8, 1.8);
    parent.add(model);
    scene.add(parent);
    parent.updateMatrixWorld(true);
    const transform = model.matrix.clone();
    const bounds = new THREE.Box3().setFromObject(model);
    const barriers = new NodeBarriers(scene);
    barriers.sync('snow', [{ id: 'node', nodeId: 'node', model }], () => false, false);
    const cover = scene.getObjectByName('node-barrier:node')!;
    expect(cover.position.x).toBeCloseTo(bounds.getCenter(new THREE.Vector3()).x);
    expect(cover.position.z).toBeCloseTo(bounds.getCenter(new THREE.Vector3()).z);
    expect(cover.position.y).toBeCloseTo(bounds.min.y);
    expect(model.matrix.equals(transform)).toBe(true);
    barriers.dispose();
  });

  it('uses finite fallback bounds for an empty model and never intercepts node picking', () => {
    const scene = new THREE.Scene();
    const model = new THREE.Group();
    model.position.set(3, 2, -5);
    scene.add(model);
    const barriers = new NodeBarriers(scene);
    barriers.sync('snow', [{ id: 'empty', nodeId: 'empty', model }], () => false, false);
    const cover = scene.getObjectByName('node-barrier:empty')!;
    cover.updateMatrixWorld(true);
    const bounds = new THREE.Box3().setFromObject(cover);
    expect(bounds.min.toArray().every(Number.isFinite)).toBe(true);
    expect(bounds.max.toArray().every(Number.isFinite)).toBe(true);
    const ray = new THREE.Raycaster(new THREE.Vector3(3, 2.5, 5), new THREE.Vector3(0, 0, -1));
    expect(ray.intersectObject(cover, true)).toHaveLength(0);
    barriers.dispose();
  });
  it('shows a muted building silhouette through translucent ice without changing or disposing the source asset', () => {
    const { scene, model } = fixture();
    const originalMaterial = model.material;
    const sourceGeometry = vi.spyOn(model.geometry, 'dispose');
    const barriers = new NodeBarriers(scene);
    barriers.sync('snow', [{ id: 'node', nodeId: 'node', model }], () => false, false);
    const cover = scene.getObjectByName('node-barrier:node')!;
    const silhouette = cover.getObjectByName('barrier-silhouette');
    expect(silhouette).toBeDefined();
    expect(silhouette!.visible).toBe(true);
    const ice = cover.getObjectByName('barrier-ice') as THREE.Mesh<
      THREE.BufferGeometry,
      THREE.Material
    >;
    expect(ice).toBeDefined();
    expect(ice.material.transparent).toBe(true);
    expect(ice.material.opacity).toBeLessThan(0.6);
    expect(model.material).toBe(originalMaterial);
    barriers.dispose();
    expect(sourceGeometry).not.toHaveBeenCalled();
    expect(model.visible).toBe(true);
  });
  it('draws cemetery as soft spectral mist rather than a solid rock and freezes its drift in reduced motion', () => {
    const { scene, model } = fixture();
    const barriers = new NodeBarriers(scene);
    barriers.sync('cemetery', [{ id: 'node', nodeId: 'node', model }], () => false, false);
    const mist: THREE.ShaderMaterial[] = [];
    scene.getObjectByName('node-barrier:node')!.traverse(object => {
      if (!(object instanceof THREE.Mesh)) return;
      const material = object.material as THREE.Material;
      if (material instanceof THREE.ShaderMaterial) mist.push(material);
    });
    expect(mist.length).toBeGreaterThan(0);
    expect(mist[0].transparent).toBe(true);
    barriers.update(1, new THREE.PerspectiveCamera(), false);
    expect(mist[0].uniforms['uTime'].value).toBe(0);
    barriers.update(1, new THREE.PerspectiveCamera(), true);
    expect(mist[0].uniforms['uTime'].value).toBeGreaterThan(0);
    barriers.dispose();
  });
  it('conceals a blocked building and its active icon, then restores both on unlock', () => {
    const { scene, model, icon } = fixture();
    const barriers = new NodeBarriers(scene);
    const target = { id: 'tower', nodeId: 'tower', model, adornments: [icon] };
    barriers.sync('snow', [target], () => false, false);
    expect(model.visible).toBe(false);
    expect(icon.visible).toBe(false);
    const cover = scene.getObjectByName('node-barrier:tower')!;
    expect(cover).toBeDefined();
    const box = new THREE.Box3().setFromObject(cover);
    expect(box.min.y).toBeLessThanOrEqual(0);
    expect(box.max.y).toBeGreaterThanOrEqual(5);
    expect(box.min.x).toBeLessThan(6);
    expect(box.max.x).toBeGreaterThan(8);
    barriers.sync('snow', [target], () => true, false);
    expect(model.visible).toBe(true);
    expect(icon.visible).toBe(true);
    expect(scene.getObjectByName('node-barrier:tower')).toBeUndefined();
    barriers.dispose();
  });

  it('follows each attachment rule independently of the tower and leaves roads untouched', () => {
    const { scene, model } = fixture();
    const chest = model.clone();
    const road = new THREE.Group();
    scene.add(chest, road);
    const barriers = new NodeBarriers(scene);
    barriers.sync(
      'meadow',
      [
        { id: 'tower', nodeId: 'tower', model },
        { id: 'chest', nodeId: 'content', model: chest },
      ],
      id => id === 'content',
      false,
    );
    expect(model.visible).toBe(false);
    expect(chest.visible).toBe(true);
    expect(road.visible).toBe(true);
    barriers.dispose();
  });

  it('uses ten different barrier constructions and keeps the lock visible without motion or FX', () => {
    const constructions = new Set<string>();
    for (const biome of biomes) {
      const { scene, model } = fixture();
      const barriers = new NodeBarriers(scene);
      barriers.sync(biome, [{ id: 'node', nodeId: 'node', model }], () => false, false);
      const cover = scene.getObjectByName('node-barrier:node')!;
      constructions.add(cover.userData['theme'] as string);
      expect(cover.getObjectByName('barrier-lock')).toBeDefined();
      const before = cover.scale.clone();
      barriers.update(10, new THREE.PerspectiveCamera(), false);
      expect(cover.scale.equals(before)).toBe(true);
      expect(model.visible).toBe(false);
      barriers.dispose();
    }
    expect(constructions.size).toBe(10);
  });

  it('reuses locked covers across refreshes and releases only its own resources once', () => {
    const { scene, model } = fixture();
    const sharedGeometry = vi.spyOn(model.geometry, 'dispose');
    const sharedMaterial = vi.spyOn(model.material, 'dispose');
    const barriers = new NodeBarriers(scene);
    const targets = [{ id: 'node', nodeId: 'node', model }];
    barriers.sync('lava', targets, () => false, true);
    const cover = scene.getObjectByName('node-barrier:node')!;
    const mesh = cover.getObjectByProperty('isMesh', true) as THREE.Mesh;
    const geometryDispose = vi.spyOn(mesh.geometry, 'dispose');
    barriers.sync('lava', targets, () => false, true);
    expect(scene.getObjectByName('node-barrier:node')).toBe(cover);
    barriers.dispose();
    barriers.dispose();
    expect(geometryDispose).toHaveBeenCalledTimes(1);
    expect(sharedGeometry).not.toHaveBeenCalled();
    expect(sharedMaterial).not.toHaveBeenCalled();
    expect(model.visible).toBe(true);
  });

  it('finishes the unlock transition and handles relocking and biome replacement', () => {
    const { scene, model } = fixture();
    const barriers = new NodeBarriers(scene);
    const targets = [{ id: 'node', nodeId: 'node', model }];
    barriers.sync('space', targets, () => false, true);
    barriers.sync('space', targets, () => true, true);
    expect(model.visible).toBe(true);
    barriers.update(0.2, new THREE.PerspectiveCamera(), true);
    barriers.sync('space', targets, () => false, true);
    expect(model.visible).toBe(false);
    barriers.sync('japan', targets, () => false, false);
    expect(scene.getObjectByName('node-barrier:node')!.userData['theme']).toBe('japan');
    barriers.sync('japan', targets, () => true, true);
    barriers.update(1, new THREE.PerspectiveCamera(), true);
    expect(scene.getObjectByName('node-barrier:node')).toBeUndefined();
    barriers.dispose();
  });
});
