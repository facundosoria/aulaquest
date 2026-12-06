import * as THREE from 'three';

/** SkeletonUtils clones own skeleton state, but borrow cached geometry, materials and textures. */
export function disposeModelSkeletons(models: readonly THREE.Object3D[]): void {
  const skeletons = new Set<THREE.Skeleton>();
  models.forEach(model =>
    model.traverse(object => {
      if (object instanceof THREE.SkinnedMesh && object.skeleton) skeletons.add(object.skeleton);
    }),
  );
  skeletons.forEach(skeleton => skeleton.dispose());
}
