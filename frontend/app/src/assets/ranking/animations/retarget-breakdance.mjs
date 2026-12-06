import fs from 'node:fs';
import crypto from 'node:crypto';
import * as THREE from 'three';
import { FBXLoader } from 'three/examples/jsm/loaders/FBXLoader.js';
import { contactLift, createContactSampler, loadContactRig } from './retarget-contact.mjs';

const input = process.argv[2];
const stem = process.argv[3] ?? 'winner-breakdance';
if (!/^[a-z0-9-]+$/.test(stem)) throw new Error('Invalid output stem');
if (!input) throw new Error('Pass the source Mixamo FBX path.');
const bytes = fs.readFileSync(input);
const source = new FBXLoader().parse(
  bytes.buffer.slice(bytes.byteOffset, bytes.byteOffset + bytes.byteLength),
  '',
);
const clip = source.animations.find(c => c.duration > 0);
const targetBytes = fs.readFileSync('src/assets/harbor/world/characters/Knight.glb');
const target = await loadContactRig(targetBytes);
target.updateMatrixWorld(true);
source.traverse(n => {
  if (n.isSkinnedMesh) n.skeleton.pose();
});
source.updateMatrixWorld(true);
const sourceContact = createContactSampler(source);
const targetContact = createContactSampler(target, /Cape|Helmet|Visor/, true);
const sourceBindFloor = sourceContact.minY();
const map = {
  hips: 'Hips',
  spine: 'Spine',
  chest: 'Spine2',
  head: 'Head',
  upperarml: 'LeftArm',
  lowerarml: 'LeftForeArm',
  wristl: 'LeftHand',
  handl: 'LeftHand',
  upperarmr: 'RightArm',
  lowerarmr: 'RightForeArm',
  wristr: 'RightHand',
  handr: 'RightHand',
  upperlegl: 'LeftUpLeg',
  lowerlegl: 'LeftLeg',
  footl: 'LeftFoot',
  toesl: 'LeftToeBase',
  upperlegr: 'RightUpLeg',
  lowerlegr: 'RightLeg',
  footr: 'RightFoot',
  toesr: 'RightToeBase',
};
const records = [];
target.traverse(n => {
  if (!n.isBone) return;
  const from = map[n.name] && source.getObjectByName('mixamorig' + map[n.name]);
  records.push({
    node: n,
    from,
    rest: n.quaternion.clone(),
    world: n.getWorldQuaternion(new THREE.Quaternion()),
    sourceRest: from?.getWorldQuaternion(new THREE.Quaternion()).invert(),
    values: [],
  });
});
const hips = target.getObjectByName('hips'),
  sourceHips = source.getObjectByName('mixamorigHips');
const restHip = hips.position.clone();
const heightRatio =
  hips.getWorldPosition(new THREE.Vector3()).y / sourceHips.getWorldPosition(new THREE.Vector3()).y;
const mixer = new THREE.AnimationMixer(source);
const action = mixer.clipAction(clip);
action.setLoop(THREE.LoopOnce, 1);
action.clampWhenFinished = true;
action.play();
const fps = 30,
  frames = Math.ceil(clip.duration * fps) + 1,
  times = [],
  positions = [];
const world = new THREE.Quaternion(),
  parent = new THREE.Quaternion(),
  v = new THREE.Vector3();
for (let frame = 0; frame < frames; frame++) {
  const time = Math.min(clip.duration, frame / fps);
  times.push(time);
  mixer.setTime(time);
  source.updateMatrixWorld(true);
  for (const record of records) {
    const { node, from } = record;
    node.quaternion.copy(record.rest);
    if (from) {
      from.getWorldQuaternion(world).multiply(record.sourceRest).multiply(record.world);
      node.parent.getWorldQuaternion(parent).invert();
      node.quaternion.copy(parent.multiply(world)).normalize();
    }
    if (node === hips) {
      node.position.copy(restHip);
      node.position.y = sourceHips.getWorldPosition(v).y * heightRatio;
    }
    node.updateMatrixWorld(true);
    node.quaternion.toArray(record.values, record.values.length);
  }
  target.updateMatrixWorld(true);
  hips.position.y += contactLift(
    sourceContact.minY(),
    sourceBindFloor,
    heightRatio,
    targetContact.minY(),
  );
  hips.position.toArray(positions, positions.length);
  target.updateMatrixWorld(true);
}
const tracks = records
  .filter(r => r.from)
  .map(r => new THREE.QuaternionKeyframeTrack(r.node.name + '.quaternion', times, r.values));
tracks.push(new THREE.VectorKeyframeTrack('hips.position', times, positions));
const output = new THREE.AnimationClip(stem, clip.duration, tracks).optimize();
const destination = `src/assets/ranking/animations/${stem}.json`;
fs.writeFileSync(
  destination,
  JSON.stringify([THREE.AnimationClip.toJSON(output)], (_key, value) =>
    typeof value === 'number' ? Math.round(value * 1e6) / 1e6 : value,
  ) + '\n',
);
fs.writeFileSync(
  `src/assets/ranking/animations/${stem}.source.json`,
  JSON.stringify(
    {
      source: input.split(/[\\/]/).pop(),
      sha256: crypto.createHash('sha256').update(bytes).digest('hex'),
      duration: clip.duration,
      fps,
      rig: 'Rig_Medium',
      policy: 'One shot; in-place; skinned surface contact; source airtime preserved',
      contactVersion: 2,
      mappedBones: records.filter(r => r.from).map(r => r.node.name),
    },
    null,
    2,
  ) + '\n',
);
console.log(
  JSON.stringify({
    duration: output.duration,
    tracks: tracks.length,
    bytes: fs.statSync(destination).size,
    heightRatio,
  }),
);
