import fs from 'node:fs';
import * as T from 'three';
import { loadContactRig, createContactSampler } from './retarget-contact.mjs';

// Authored gesture for Rig_Medium: four alternating palm-up beats, soft entry and exit.
const rig = await loadContactRig(fs.readFileSync('src/assets/harbor/world/characters/Knight.glb'));
// Enter from a relaxed standing pose rather than exposing the rig's bind pose.
const idle = T.AnimationClip.parse(
  JSON.parse(fs.readFileSync('src/assets/ranking/animations/bronze-standing-pose.json'))[0],
);
const idleMixer = new T.AnimationMixer(rig);
idleMixer.clipAction(idle).play();
idleMixer.setTime(0);
rig.updateMatrixWorld(true);
const bones = [];
rig.traverse(b => {
  if (b.isBone) bones.push({ b, rest: b.quaternion.clone(), values: [] });
});
const hips = rig.getObjectByName('hips');
const restHip = hips.position.clone();
const floor = createContactSampler(rig, /Cape|Helmet|Visor/, true);
const times = [],
  positions = [];
const duration = 6;
const smooth = t => t * t * (3 - 2 * t);
const aim = (name, direction) => {
  const b = rig.getObjectByName(name);
  const world = new T.Quaternion().setFromUnitVectors(
    new T.Vector3(0, 1, 0),
    direction.normalize(),
  );
  const parent = b.parent.getWorldQuaternion(new T.Quaternion()).invert();
  b.quaternion.copy(parent.multiply(world));
  b.updateMatrixWorld(true);
};
for (let f = 0; f <= 180; f++) {
  const t = f / 30;
  times.push(t);
  const weight = smooth(Math.min(1, t / 0.65, (duration - t) / 0.65));
  const beat = Math.sin(((t - 0.65) * Math.PI * 2) / 1.15);
  const blend = new Map();
  for (const r of bones) r.b.quaternion.copy(r.rest);
  hips.position.copy(restHip);
  rig.updateMatrixWorld(true);
  const chest = rig.getObjectByName('chest');
  chest.rotateZ(beat * 0.045 * weight);
  rig.updateMatrixWorld(true);
  for (const [side, suffix] of [
    [1, 'l'],
    [-1, 'r'],
  ]) {
    // Elbows beside the ribs; forearms reach forward, alternating above and below each other.
    aim('upperarm' + suffix, new T.Vector3(side * 0.13, -0.23, 0.035));
    aim('lowerarm' + suffix, new T.Vector3(side * 0.035, 0.035 + side * beat * 0.15, 0.245));
    const wrist = rig.getObjectByName('wrist' + suffix);
    const handWorld = new T.Quaternion().setFromRotationMatrix(
      new T.Matrix4().makeBasis(
        new T.Vector3(-1, 0, 0),
        new T.Vector3(0, 0, 1),
        new T.Vector3(0, 1, 0),
      ),
    );
    wrist.quaternion.copy(
      wrist.parent.getWorldQuaternion(new T.Quaternion()).invert().multiply(handWorld),
    );
    wrist.updateMatrixWorld(true);
  }
  for (const r of bones) blend.set(r.b.name, r.b.quaternion.clone());
  for (const r of bones) r.b.quaternion.copy(r.rest).slerp(blend.get(r.b.name), weight);
  rig.updateMatrixWorld(true);
  hips.position.y -= floor.minY();
  rig.updateMatrixWorld(true);
  for (const r of bones) r.b.quaternion.toArray(r.values, r.values.length);
  hips.position.toArray(positions, positions.length);
}
const tracks = bones.map(
  r => new T.QuaternionKeyframeTrack(r.b.name + '.quaternion', times, r.values),
);
tracks.push(new T.VectorKeyframeTrack('hips.position', times, positions));
const clip = new T.AnimationClip('emote-six-seven', duration, tracks).optimize();
fs.writeFileSync(
  'src/assets/ranking/animations/emote-six-seven.json',
  JSON.stringify([T.AnimationClip.toJSON(clip)]) + '\n',
);
fs.writeFileSync(
  'src/assets/ranking/animations/emote-six-seven.source.json',
  JSON.stringify(
    {
      source: 'authored-six-seven',
      duration,
      fps: 30,
      rig: 'Rig_Medium',
      policy: 'Authored alternating palm-up gesture; planted feet; soft entry and exit',
      contactVersion: 2,
      mappedBones: bones.map(r => r.b.name),
    },
    null,
    2,
  ) + '\n',
);
