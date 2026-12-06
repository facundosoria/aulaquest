import * as THREE from 'three';
import { mergeGeometries } from 'three/examples/jsm/utils/BufferGeometryUtils.js';
import { DESERT_KIT } from '../domain/world-gen/desert-kit';
import { canBatchStaticMesh, geometryBatchSignature } from './static-mesh-batching';
import { standardMaterialBatchKey } from './standard-material-batch-key';

const SCALES = new Map<string, number>([
  [DESERT_KIT.annex, 0.28],
  [DESERT_KIT.tower, 0.32],
  [DESERT_KIT.castle, 0.45],
]);

export const isDesertBuilding = (model: string): boolean => SCALES.has(model);

export function fitDesertBuilding(group: THREE.Group, model: string): void {
  const scale = SCALES.get(model);
  if (!scale) return;
  let fitted = group.children.find(child => child.name === 'desert-building-fit');
  if (!fitted) {
    fitted = new THREE.Group();
    fitted.name = 'desert-building-fit';
    fitted.add(...group.children.slice());
    fitted.scale.setScalar(scale);
    fitted.rotation.y = Math.PI;
    group.add(fitted);
  }
  group.updateMatrixWorld(true);
  const spot = group.getWorldPosition(new THREE.Vector3());
  const box = new THREE.Box3().setFromObject(group);
  const center = box.getCenter(new THREE.Vector3());
  const correction = new THREE.Vector3(
    spot.x - center.x,
    spot.y + 0.02 - box.min.y,
    spot.z - center.z,
  );
  correction.applyMatrix3(new THREE.Matrix3().setFromMatrix4(group.matrixWorld).invert());
  if (correction.lengthSq() > 1e-20) fitted.position.add(correction);
}

/** Static, untextured western buildings only. Bake colour into vertices, retaining PBR shading. */
export function batchDesertBuilding(group: THREE.Group): void {
  group.updateMatrixWorld(true);
  const inverse = group.matrixWorld.clone().invert();
  const batches = new Map<string, THREE.Mesh<THREE.BufferGeometry, THREE.MeshStandardMaterial>[]>();
  const profiles = new Map<THREE.Material, string>();
  group.traverse(object => {
    if (!canBatchStaticMesh(object, inverse)) return;
    const mesh = object;
    const material = mesh.material;
    if (
      !(material instanceof THREE.MeshStandardMaterial) ||
      material.type !== 'MeshStandardMaterial' ||
      material.map ||
      material.transparent ||
      material.clippingPlanes?.length ||
      material.onBeforeCompile !== THREE.Material.prototype.onBeforeCompile ||
      material.customProgramCacheKey !== THREE.Material.prototype.customProgramCacheKey
    )
      return;
    let profile = profiles.get(material);
    if (!profile) {
      profile = standardMaterialBatchKey(material);
      profiles.set(material, profile);
    }
    const key = profile + geometryBatchSignature(mesh.geometry);
    const meshes = batches.get(key) ?? [];
    meshes.push(object as THREE.Mesh<THREE.BufferGeometry, THREE.MeshStandardMaterial>);
    batches.set(key, meshes);
  });
  for (const meshes of batches.values()) {
    const copies = meshes.map(mesh => {
      const geometry = mesh.geometry
        .clone()
        .applyMatrix4(inverse.clone().multiply(mesh.matrixWorld));
      const count = geometry.getAttribute('position').count;
      const colours = new Float32Array(count * 3);
      const previous = mesh.material.vertexColors ? geometry.getAttribute('color') : undefined;
      for (let i = 0; i < count; i++) {
        colours[i * 3] = mesh.material.color.r * (previous?.getX(i) ?? 1);
        colours[i * 3 + 1] = mesh.material.color.g * (previous?.getY(i) ?? 1);
        colours[i * 3 + 2] = mesh.material.color.b * (previous?.getZ(i) ?? 1);
      }
      geometry.setAttribute('color', new THREE.BufferAttribute(colours, 3));
      return geometry;
    });
    const merged = mergeGeometries(copies, false);
    copies.forEach(copy => copy.dispose());
    if (!merged) continue;
    const material = meshes[0].material.clone();
    material.color.set(0xffffff);
    material.vertexColors = true;
    const combined = new THREE.Mesh(merged, material);
    combined.name = 'western-building-batch';
    meshes.forEach(mesh => mesh.removeFromParent());
    group.add(combined);
  }
}
