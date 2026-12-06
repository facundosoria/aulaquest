import fs from 'node:fs';
import { AnimationClip, AnimationMixer, Vector3 } from 'three';
import { expect, it } from 'vitest';
import { loadContactRig } from '../../src/assets/ranking/animations/retarget-contact.mjs';
it('alternates the hands, holds the feet still and returns to its entry pose', async () => {
  const rig = await loadContactRig(
    fs.readFileSync('src/assets/harbor/world/characters/Knight.glb'),
  );
  const clip = AnimationClip.parse(
    JSON.parse(fs.readFileSync('src/assets/ranking/animations/emote-six-seven.json'))[0],
  );
  const mixer = new AnimationMixer(rig);
  mixer.clipAction(clip).play();
  const heights = [];
  const feet = [];
  for (const t of [0.9375, 1.5125, 2.0875, 2.6625]) {
    mixer.setTime(t);
    rig.updateMatrixWorld(true);
    const l = rig.getObjectByName('wristl').getWorldPosition(new Vector3());
    const r = rig.getObjectByName('wristr').getWorldPosition(new Vector3());
    heights.push(l.y - r.y);
    feet.push(rig.getObjectByName('footl').getWorldPosition(new Vector3()));
  }
  expect(heights[0]).toBeGreaterThan(0.1);
  expect(heights[1]).toBeLessThan(-0.1);
  expect(heights[2]).toBeGreaterThan(0.1);
  expect(heights[3]).toBeLessThan(-0.1);
  expect(Math.max(...feet.map(p => p.distanceTo(feet[0])))).toBeLessThan(0.001);
  for (const track of clip.tracks) {
    expect([...track.values.slice(0, track.getValueSize())]).toEqual([
      ...track.values.slice(-track.getValueSize()),
    ]);
  }
});
