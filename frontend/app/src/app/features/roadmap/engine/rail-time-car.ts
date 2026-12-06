import * as THREE from 'three';
import { mergeGeometries } from 'three/examples/jsm/utils/BufferGeometryUtils.js';
import { buildTimeCarEffects } from './time-car-effects';
import { canBatchStaticMesh, geometryBatchSignature } from './static-mesh-batching';
import { disposeModelSkeletons } from './model-resources';

export const RAIL_TIME_CAR_LENGTH = 3.8;

export { RAIL_TIME_CAR_ASSET } from './desert-assets';

/**
 * Consumes an exclusively owned scene clone (e.g. AssetCacheService.load), never a cache root.
 * Mutates its hierarchy, transforms and mesh flags; shared source buffers/materials stay unchanged.
 */
export function buildRailTimeCar(model: THREE.Group): {
  group: THREE.Group;
  body: THREE.Group;
  wheels: THREE.Mesh[];
  updateEffects(time: number, strength: number): void;
  dispose(): void;
} {
  const group = new THREE.Group();
  group.name = 'desert-delorean';
  const ownedGeometry = new Set<THREE.BufferGeometry>();
  model.updateMatrixWorld(true);
  const inverse = model.matrixWorld.clone().invert();
  const batches = new Map<string, THREE.Mesh<THREE.BufferGeometry, THREE.Material>[]>();
  model.traverse(object => {
    if (!canBatchStaticMesh(object, inverse)) return;
    const mesh = object;
    const key = mesh.material.uuid + geometryBatchSignature(mesh.geometry);
    const meshes = batches.get(key) ?? [];
    meshes.push(mesh);
    batches.set(key, meshes);
  });
  // Batch only identical surfaces; never modify cached geometry.
  for (const meshes of batches.values()) {
    if (meshes.length < 2) continue;
    const surface = meshes[0].material;
    const copies = meshes.map(mesh =>
      mesh.geometry.clone().applyMatrix4(inverse.clone().multiply(mesh.matrixWorld)),
    );
    const merged = mergeGeometries(copies, false);
    copies.forEach(copy => copy.dispose());
    if (!merged) continue;
    ownedGeometry.add(merged);
    const combined = new THREE.Mesh(merged, surface);
    combined.name = 'delorean-batch-' + surface.name;
    meshes.forEach(mesh => mesh.removeFromParent());
    model.add(combined);
  }
  const bounds = new THREE.Box3().setFromObject(model);
  const length = bounds.getSize(new THREE.Vector3()).x;
  if (length <= 0) throw new Error('The DeLorean model has no visible body');
  model.scale.multiplyScalar(RAIL_TIME_CAR_LENGTH / length);
  // The source car faces -X; the locomotive travels along +X.
  model.quaternion.premultiply(
    new THREE.Quaternion().setFromAxisAngle(new THREE.Vector3(0, 1, 0), Math.PI),
  );
  model.updateMatrixWorld(true);
  bounds.setFromObject(model);
  const center = bounds.getCenter(new THREE.Vector3());
  const tires = new THREE.Box3();
  model.traverse(object => {
    const mesh = object as THREE.Mesh<THREE.BufferGeometry, THREE.Material | THREE.Material[]>;
    if (!mesh.isMesh) return;
    const surfaces = Array.isArray(mesh.material) ? mesh.material : [mesh.material];
    if (surfaces.some(surface => /^wheels(?:_2)?$/.test(surface.name)))
      tires.union(new THREE.Box3().setFromObject(mesh));
    mesh.castShadow = true;
    mesh.receiveShadow = true;
    mesh.raycast = (): void => undefined;
  });
  model.position.x -= center.x;
  model.position.z -= center.z;
  model.position.y -= tires.isEmpty() ? bounds.min.y : tires.min.y;
  group.add(model);
  const effects = buildTimeCarEffects();
  group.add(effects.group);
  group.updateMatrixWorld(true);
  return {
    group,
    body: model,
    updateEffects: (time: number, strength: number): void => effects.update(time, strength),
    // All four source wheels share a mesh: retain them rather than rotating the complete car.
    wheels: [],
    dispose: (): void => {
      group.removeFromParent();
      effects.dispose();
      ownedGeometry.forEach(geometry => geometry.dispose());
      disposeModelSkeletons([model]);
      // Original materials and geometry belong to AssetCacheService.
    },
  };
}
