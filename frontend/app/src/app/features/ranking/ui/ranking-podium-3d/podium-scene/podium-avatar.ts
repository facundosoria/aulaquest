import * as THREE from 'three';

import { AvatarDancePlayback } from '../../../../harbor/data-access/avatar-dance-playback';

import type { AvatarBuild } from '../../../../harbor/data-access/avatar-modular.service';

/**
 * The student's own character as the podium draws it: the 3D avatar of "My character", fitted to
 * the height of the figure it replaces. Only the own one exists: the backend serves no other
 * student's avatar, and the others stay anonymous (RF-RNK-03).
 */
export interface PodiumAvatar {
  /** Stands on the mount of the own step; feet on the floor of that mount. */
  group: THREE.Object3D;
  /** The pet that roams the floor around the avatar, if it has one. It lives in the scene root. */
  pet: THREE.Object3D | null;
  /** Moves the animations of the body, the pet and the cosmetics. */
  tick(clock: number, dt: number, animate?: boolean): void;
  /** Lets the avatar go. The parts belong to the avatar service caches: released, not disposed. */
  setDancing(active: boolean): void;
  playDance(clip: THREE.AnimationClip, repeat?: boolean): void;
  isDancing(): boolean;
  canDance(): boolean;
  dispose(): void;
}

/** Bounds of what is drawn of an object, skinned meshes included, in world units. */
function visibleBounds(object: THREE.Object3D): THREE.Box3 {
  const box = new THREE.Box3();
  object.updateMatrixWorld(true);
  // Box3.setFromObject also counts hidden modular alternatives and stale bind-pose bounds.
  object.traverseVisible(child => {
    if (!(child instanceof THREE.Mesh)) return;
    const mesh = child as THREE.Mesh<THREE.BufferGeometry, THREE.Material | THREE.Material[]>;
    const materials = Array.isArray(mesh.material) ? mesh.material : [mesh.material];
    if (materials.every(material => !material.visible)) return;
    let bounds: THREE.Box3 | null;
    if (child instanceof THREE.SkinnedMesh) {
      child.skeleton.update();
      child.computeBoundingBox();
      bounds = child.boundingBox;
    } else {
      if (!mesh.geometry.boundingBox) mesh.geometry.computeBoundingBox();
      bounds = mesh.geometry.boundingBox;
    }
    if (bounds) box.union(bounds.clone().applyMatrix4(child.matrixWorld));
  });
  return box;
}

/**
 * Wraps a built avatar so it stands as tall as `height` with its feet at the origin. As in the
 * harbor, the body is animated with its idle clip: the assembler alone leaves the rig in T-pose.
 */
export function fitPodiumAvatar(
  build: AvatarBuild,
  clips: readonly THREE.AnimationClip[],
  height: number,
  celebration: THREE.AnimationClip | null = null,
): PodiumAvatar {
  let mixer: THREE.AnimationMixer | null = null;
  const idle = THREE.AnimationClip.findByName([...clips], 'Idle_A') ?? clips[0];
  if (idle) {
    mixer = new THREE.AnimationMixer(build.body);
    mixer.clipAction(idle).play();
    // Evaluate the relaxed pose even when reduced motion keeps the loop off.
    mixer.update(0);
  }
  build.group.rotation.y = 0;
  const bounds = visibleBounds(build.body);
  const bodyHeight = bounds.max.y - bounds.min.y;
  const scale = bodyHeight > 0 ? height / bodyHeight : 1;

  const wrapper = new THREE.Group();
  build.group.scale.multiplyScalar(scale);
  build.group.position.y = (build.group.position.y - bounds.min.y) * scale;
  wrapper.add(build.group);
  // The avatar casts its shadow on the step like the figure it replaces.
  build.group.traverse(object => {
    if ((object as THREE.Mesh).isMesh) object.castShadow = true;
  });
  // Pets have not entered their orbit/floor position until their first tick.
  build.tick(0, 0);

  const idleAction = mixer && idle ? mixer.clipAction(idle) : null;
  const playback = mixer ? new AvatarDancePlayback(mixer, idleAction) : null;
  let selectedDance = celebration;
  const setDancing = (active: boolean): void => {
    if (active && selectedDance && !playback?.playing) playback?.play(selectedDance);
    else if (!active) playback?.stop();
  };

  return {
    group: wrapper,
    pet: build.groundPet,
    setDancing,
    playDance: (clip, repeat = false) => {
      selectedDance = clip;
      playback?.play(clip, repeat);
    },
    isDancing: () => playback?.playing ?? false,
    canDance: () => !!playback && !!selectedDance,
    tick: (clock, dt, animate = true) => {
      playback?.update(dt, animate);
      if (animate) build.tick(clock, dt);
    },
    dispose: () => {
      playback?.dispose();
      if (mixer) {
        mixer.stopAllAction();
        mixer.uncacheRoot(mixer.getRoot());
        mixer = null;
      }
      build.detach();
    },
  };
}
