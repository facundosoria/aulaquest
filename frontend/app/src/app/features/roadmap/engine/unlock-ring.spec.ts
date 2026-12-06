import * as THREE from 'three';
import { describe, expect, it } from 'vitest';

import {
  UNLOCK_PULSE_SECONDS,
  UNLOCK_RING_COLOR,
  advanceUnlockRing,
  createSelectionRing,
  createUnlockRing,
  disposeUnlockRing,
} from './unlock-ring';

describe('selection and unlock markers', () => {
  it('finishes the magenta unlock without removing the steady sky-blue selection', () => {
    const scene = new THREE.Scene();
    const point = new THREE.Vector3(4, 0, 8);
    const selection = createSelectionRing(point, 1.5);
    const unlock = createUnlockRing(point, 2);
    scene.add(selection.mesh, unlock.mesh);

    expect((selection.mesh.material as THREE.MeshBasicMaterial).color.getHex()).toBe(0x38bdf8);
    expect((unlock.mesh.material as THREE.MeshBasicMaterial).color.getHex()).toBe(
      UNLOCK_RING_COLOR,
    );
    expect(advanceUnlockRing(unlock, UNLOCK_PULSE_SECONDS)).toBe(true);
    disposeUnlockRing(unlock);

    expect(scene.children).toEqual([selection.mesh]);
    expect((selection.mesh.material as THREE.MeshBasicMaterial).opacity).toBe(0.9);
    expect(selection.mesh.scale.x).toBe(1);
    disposeUnlockRing(selection);
    expect(scene.children).toHaveLength(0);
  });
});
