import fs from 'node:fs';
import { AnimationClip, AnimationMixer, LoopOnce, Vector3 } from 'three';
import { beforeAll, describe, expect, it } from 'vitest';
import { AVATAR_DANCES } from '../../src/app/features/harbor/data-access/avatar-dances.ts';
import {
  contactLift,
  loadContactRig,
} from '../../src/assets/ranking/animations/retarget-contact.mjs';

let rig;
const meshes = [];
const skeletons = new Set();
const clearance = new Map();

beforeAll(async () => {
  rig = await loadContactRig(fs.readFileSync('src/assets/harbor/world/characters/Knight.glb'));
  rig.traverse(mesh => {
    if (mesh.isSkinnedMesh && !/Cape|Helmet|Visor/.test(mesh.name)) {
      meshes.push(mesh);
      skeletons.add(mesh.skeleton);
    }
  });
});

describe('emote surface contacts', () => {
  it('retains source airtime and only raises a penetrating target to its contact plane', () => {
    expect(contactLift(0.5, 0, 0.5, -0.1)).toBeCloseTo(0.348);
    expect(contactLift(0, 0, 0.5, -0.1)).toBeCloseTo(0.1);
    expect(contactLift(-0.1, 0, 0.5, 0.2)).toBeCloseTo(-0.2);
  });

  for (const emote of AVATAR_DANCES) {
    it(`${emote.id} keeps its deformed body above the podium throughout the clip`, () => {
      const base = `src/assets/ranking/animations/${emote.asset}`;
      expect(JSON.parse(fs.readFileSync(`${base}.source.json`)).contactVersion).toBe(2);
      const clip = AnimationClip.parse(JSON.parse(fs.readFileSync(`${base}.json`))[0]);
      skeletons.forEach(skeleton => skeleton.pose());
      const mixer = new AnimationMixer(rig);
      const action = mixer.clipAction(clip).setLoop(LoopOnce, 1);
      action.clampWhenFinished = true;
      action.play();
      let lowest = Infinity,
        highest = -Infinity;
      const point = new Vector3();
      // Include times between baked frames: interpolation must not tunnel through the floor.
      for (let sample = 0; sample <= 60; sample++) {
        mixer.setTime((clip.duration * sample) / 60);
        rig.updateMatrixWorld(true);
        skeletons.forEach(skeleton => skeleton.update());
        let floor = Infinity;
        for (const mesh of meshes) {
          for (let index = 0; index < mesh.geometry.attributes.position.count; index++) {
            mesh.getVertexPosition(index, point).applyMatrix4(mesh.matrixWorld);
            floor = Math.min(floor, point.y);
          }
        }
        lowest = Math.min(lowest, floor);
        highest = Math.max(highest, floor);
      }
      mixer.stopAllAction();
      mixer.uncacheRoot(rig);
      clearance.set(emote.id, highest);
      expect(lowest, `${emote.id} skin penetrated by ${-lowest}`).toBeGreaterThan(-0.012);
    });
  }

  it('preserves an airborne acrobatic kick while a headspin stays supported', () => {
    expect(clearance.get('flip-kick')).toBeGreaterThan(0.1);
    expect(clearance.get('headspin')).toBeLessThan(0.08);
  });
});
