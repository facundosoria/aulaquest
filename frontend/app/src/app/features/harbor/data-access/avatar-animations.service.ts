import { Injectable } from '@angular/core';
import * as THREE from 'three';
import { GLTFLoader, type GLTF } from 'three/examples/jsm/loaders/GLTFLoader.js';

const GENERAL_ANIMATIONS_URL = 'assets/harbor/world/characters/Rig_Medium_General.glb';

/** Animation data shared by harbor and ranking; mixers and their bindings belong to each scene. */
@Injectable({ providedIn: 'root' })
export class AvatarAnimationsService {
  private readonly loader = new GLTFLoader();
  private clipsPromise: Promise<THREE.AnimationClip[]> | null = null;

  /** Cache the in-flight request too. Callers must not mutate the shared clips. */
  loadClips(): Promise<THREE.AnimationClip[]> {
    return (this.clipsPromise ??= this.loader
      .loadAsync(GENERAL_ANIMATIONS_URL)
      .then(gltf => {
        const clips = gltf.animations;
        this.releaseAuxiliaryScenes(gltf);
        return clips;
      })
      .catch((error: unknown) => {
        // A temporary network/parse failure must not poison the session cache.
        this.clipsPromise = null;
        throw error;
      }));
  }

  private releaseAuxiliaryScenes(gltf: GLTF): void {
    const resources = new Set<{ dispose(): void }>();
    for (const scene of new Set([gltf.scene, ...gltf.scenes])) {
      scene.traverse(object => {
        if (!(object instanceof THREE.Mesh)) return;
        const mesh = object as THREE.Mesh<THREE.BufferGeometry, THREE.Material | THREE.Material[]>;
        resources.add(mesh.geometry);
        const materials = Array.isArray(mesh.material) ? mesh.material : [mesh.material];
        for (const material of materials) {
          resources.add(material);
          for (const value of Object.values(material) as unknown[]) {
            if (value instanceof THREE.Texture) resources.add(value);
          }
        }
        if (object instanceof THREE.SkinnedMesh) resources.add(object.skeleton);
      });
    }
    for (const resource of resources) resource.dispose();
    // Only the clips escape this promise; the GLTF, parser and auxiliary scenes can be collected.
  }
}
