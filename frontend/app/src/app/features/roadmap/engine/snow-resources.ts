import * as THREE from 'three';

/** All resources belong to the snow scenery, never the shared GLB cache. */
export class SnowResources {
  private readonly geometries = new Set<THREE.BufferGeometry>();
  private readonly materials = new Set<THREE.Material>();
  private readonly batches: THREE.InstancedMesh[] = [];
  private readonly dummy = new THREE.Object3D();
  private disposed = false;

  geometry<T extends THREE.BufferGeometry>(value: T): T {
    this.geometries.add(value);
    return value;
  }
  material<T extends THREE.Material>(value: T): T {
    this.materials.add(value);
    return value;
  }
  surface(color: number): THREE.MeshLambertMaterial {
    return this.material(new THREE.MeshLambertMaterial({ color, flatShading: true }));
  }
  batch(
    parent: THREE.Group,
    name: string,
    shape: THREE.BufferGeometry,
    material: THREE.Material,
    capacity: number,
  ): THREE.InstancedMesh {
    const mesh = new THREE.InstancedMesh(shape, material, capacity);
    mesh.name = name;
    mesh.receiveShadow = true;
    mesh.raycast = (): void => undefined;
    parent.add(mesh);
    this.batches.push(mesh);
    return mesh;
  }
  put(
    mesh: THREE.InstancedMesh,
    index: number,
    x: number,
    y: number,
    z: number,
    sx: number,
    sy: number,
    sz: number,
    yaw = 0,
  ): void {
    this.dummy.position.set(x, y, z);
    this.dummy.scale.set(sx, sy, sz);
    this.dummy.rotation.set(0, yaw, 0);
    this.dummy.updateMatrix();
    mesh.setMatrixAt(index, this.dummy.matrix);
  }
  upload(): void {
    for (const mesh of this.batches) {
      mesh.instanceMatrix.needsUpdate = true;
      mesh.computeBoundingSphere();
    }
  }
  dispose(): void {
    if (this.disposed) return;
    this.disposed = true;
    // Instanced meshes own GPU instance buffers; shared shapes/materials are released only once.
    // The same path also rolls back a partially built valley after a cosmetic allocation failure.
    this.batches.forEach(mesh => mesh.dispose());
    this.geometries.forEach(shape => shape.dispose());
    this.materials.forEach(material => material.dispose());
  }
}
