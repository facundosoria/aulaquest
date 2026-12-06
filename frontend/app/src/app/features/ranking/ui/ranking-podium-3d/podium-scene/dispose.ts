import * as THREE from 'three';

/**
 * Frees what the GPU holds for everything under `root`: geometries, materials, the textures of
 * those materials and the shadow maps of the lights. Calling it twice on shared resources is
 * harmless. Only for objects this scene created: the avatar services own their caches and are
 * detached, never disposed from here.
 */
export function disposeObject(root: THREE.Object3D): void {
  root.traverse(object => {
    const mesh = object as Partial<THREE.Mesh>;
    mesh.geometry?.dispose();
    const materials = Array.isArray(mesh.material)
      ? mesh.material
      : mesh.material
        ? [mesh.material]
        : [];
    for (const material of materials) {
      for (const value of Object.values(material)) {
        if (value instanceof THREE.Texture) value.dispose();
      }
      material.dispose();
    }
    if (object instanceof THREE.InstancedMesh) object.dispose();
    if (object instanceof THREE.Light && 'shadow' in object) {
      (object as THREE.DirectionalLight).shadow.map?.dispose();
    }
  });
}
