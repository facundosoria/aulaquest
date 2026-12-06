import fs from 'node:fs';
import * as T from 'three';
import { loadContactRig, createContactSampler } from './retarget-contact.mjs';

// Original in-place interpretation for the project's Rig_Medium, not an extracted game asset.
// The celebration of the Belgrano supporters and nothing else: one hand comes up, covers one eye
// and stays there, then goes back down. Feet and hands are solved with two-bone IK so the feet
// stay planted and the hand reaches the eye on the big-headed proportions of the rig.

const ID = 'belgrano-pirata';
const DURATION = 6.5;
const FPS = 30;
const OUT = 'src/assets/ranking/animations/emote-' + ID;
/** Where the hand rests on the face, in the space of the head: over the left eye. */
const EYE = [0.22, 0.38, 0.62];

const smooth = x => x * x * (3 - 2 * x);

/** Eased pose-to-pose channel: `[time, ...values]` rows, held before the first and after the last. */
const keys = rows => t => {
  if (t <= rows[0][0]) return rows[0].slice(1);
  for (let i = 1; i < rows.length; i++) {
    const [from, to] = [rows[i - 1], rows[i]];
    if (t <= to[0]) {
      const k = smooth((t - from[0]) / (to[0] - from[0]));
      return from.slice(1).map((v, c) => v + (to[c + 1] - v) * k);
    }
  }
  return rows[rows.length - 1].slice(1);
};

// Moments of the gesture: the hand is on the way until UP, stays until DOWN and is back by END.
// The patch of `avatar-pirate-patch.ts` goes on at 0.7 s, while the hand rises, so it is under
// the hand and shows when it comes down. The clip holds the relaxed stance after END so the
// patch can be seen.
const UP = 1;
const DOWN = 3.9;
const END = 4.5;

// The turn of the chest and of the head, [pitch, yaw, roll], and how far the hips sink.
const chestTurn = keys([
  [0.2, 0, 0, 0],
  [UP, 0.2, 0.12, -0.1],
  [DOWN, 0.2, 0.12, -0.1],
  [END, 0, 0, 0],
]);
const headTurn = keys([
  [0.3, 0, 0, 0],
  [UP, 0.24, 0.12, -0.18],
  [DOWN, 0.24, 0.12, -0.18],
  [END, 0, 0, 0],
]);
const hipDrop = keys([
  [0, 0],
  [UP, 0.03],
  [DOWN, 0.03],
  [END, 0],
]);
/** How much the left hand goes from hanging at the side to the eye. */
const toEye = keys([
  [0.3, 0],
  [UP, 1],
  [DOWN, 1],
  [END, 0],
]);
/** Cartoon stretch: the short arm of the rig cannot reach past the big head otherwise. */
const stretchL = keys([
  [0.3, 1],
  [UP, 1.36],
  [DOWN, 1.36],
  [END, 1],
]);

// Wrist targets in the chest frame, [x, y, z]: +x is the left of the character, +z its front.
const RELAXED_L = [0.5, -0.36, 0.04];
const RELAXED_R = [-0.5, -0.36, 0.04];

const rig = await loadContactRig(fs.readFileSync('src/assets/harbor/world/characters/Knight.glb'));
const bone = name => rig.getObjectByName(name);
rig.updateMatrixWorld(true);

const records = [];
rig.traverse(b => {
  if (b.isBone) records.push({ b, bind: b.quaternion.clone(), values: [] });
});
const hips = bone('hips');
const bindHip = hips.position.clone();
const worldQuat = name => bone(name).getWorldQuaternion(new T.Quaternion());
const worldPos = name => bone(name).getWorldPosition(new T.Vector3());
const bindFoot = { l: worldQuat('footl'), r: worldQuat('footr') };
const ankle = { l: worldPos('footl'), r: worldPos('footr') };
const bindChest = worldQuat('chest');

// A relaxed stance, a little wider than the bind pose.
const stance = {
  l: ankle.l.clone().add(new T.Vector3(0.05, 0, 0.02)),
  r: ankle.r.clone().add(new T.Vector3(-0.05, 0, 0.02)),
};

const floor = createContactSampler(rig, /Cape|Helmet|Visor/, true);

const setWorldQuat = (b, world) => {
  const parent = b.parent.getWorldQuaternion(new T.Quaternion());
  b.quaternion.copy(parent.invert().multiply(world));
  b.updateMatrixWorld(true);
};
const turn = (name, pitch, yaw, roll) => {
  const b = bone(name);
  const delta = new T.Quaternion().setFromEuler(new T.Euler(pitch, yaw, roll, 'YXZ'));
  setWorldQuat(b, delta.multiply(b.getWorldQuaternion(new T.Quaternion())));
};
/** Swings a bone so its child lands on `point`, keeping the twist it already had. */
const swingTo = (name, childName, point) => {
  const b = bone(name);
  const from = b.getWorldPosition(new T.Vector3());
  const current = worldPos(childName).sub(from).normalize();
  const wanted = point.clone().sub(from).normalize();
  const delta = new T.Quaternion().setFromUnitVectors(current, wanted);
  setWorldQuat(b, delta.multiply(b.getWorldQuaternion(new T.Quaternion())));
};
/** Two-bone IK: places `end` on `target`, bending the middle joint towards `pole`. */
const solve = (upper, lower, end, target, pole) => {
  const base = worldPos(upper);
  const a = worldPos(lower).distanceTo(base);
  const b = worldPos(end).distanceTo(worldPos(lower));
  const toTarget = target.clone().sub(base);
  const reach = T.MathUtils.clamp(toTarget.length(), Math.abs(a - b) + 1e-3, a + b - 1e-3);
  const dir = toTarget.normalize();
  const cos = (a * a + reach * reach - b * b) / (2 * a * reach);
  const sin = Math.sqrt(Math.max(0, 1 - cos * cos));
  const side = pole
    .clone()
    .sub(dir.clone().multiplyScalar(pole.dot(dir)))
    .normalize();
  const joint = base
    .clone()
    .addScaledVector(dir, a * cos)
    .addScaledVector(side, a * sin);
  swingTo(upper, lower, joint);
  swingTo(lower, end, base.clone().addScaledVector(dir, reach));
};

const times = [];
const positions = [];
const stretchValues = [];

for (let f = 0; f <= DURATION * FPS; f++) {
  const t = f / FPS;
  times.push(t);
  for (const r of records) r.b.quaternion.copy(r.bind);
  const [arm] = stretchL(t);
  bone('upperarml').scale.setScalar(arm);
  stretchValues.push(arm, arm, arm);

  // A slow breath while the hand stays on the eye, so the pose does not freeze.
  const settle = x => smooth(Math.min(1, Math.max(0, x)));
  const hold = settle((t - UP) / 0.4) * settle((DOWN - t) / 0.4);
  const breath = Math.sin(((t - UP) * Math.PI * 2) / 1.6) * hold;
  hips.position.set(bindHip.x, bindHip.y - hipDrop(t)[0] + breath * 0.006, bindHip.z - 0.01);
  rig.updateMatrixWorld(true);

  for (const s of ['l', 'r']) {
    const outward = s === 'l' ? 0.25 : -0.25;
    solve(
      'upperleg' + s,
      'lowerleg' + s,
      'foot' + s,
      stance[s],
      new T.Vector3(outward, 0, 1).normalize(),
    );
    setWorldQuat(bone('foot' + s), bindFoot[s]);
  }

  const [pitch, yaw, roll] = chestTurn(t);
  turn('spine', pitch * 0.45 - breath * 0.01, yaw * 0.45, roll * 0.45);
  turn('chest', pitch * 0.55 - breath * 0.015, yaw * 0.55, roll * 0.55);
  const [hp, hy, hr] = headTurn(t);
  turn('head', hp - pitch * 0.5, hy - yaw * 0.5, hr);

  // Hands, in the frame of the chest so they travel with it.
  const chest = bone('chest');
  const origin = chest.getWorldPosition(new T.Vector3());
  const frame = chest.getWorldQuaternion(new T.Quaternion()).multiply(bindChest.clone().invert());
  const place = v => new T.Vector3(...v).applyQuaternion(frame).add(origin);
  const [cover] = toEye(t);
  const left = place(RELAXED_L).lerp(bone('head').localToWorld(new T.Vector3(...EYE)), cover);
  solve(
    'upperarml',
    'lowerarml',
    'wristl',
    left,
    new T.Vector3(1, -0.7 + cover * 0.3, -0.5 - cover).applyQuaternion(frame).normalize(),
  );
  solve(
    'upperarmr',
    'lowerarmr',
    'wristr',
    place(RELAXED_R),
    new T.Vector3(-1, -0.7, -0.5).applyQuaternion(frame).normalize(),
  );

  // The whole skin rests on the floor.
  hips.position.y -= floor.minY();
  rig.updateMatrixWorld(true);
  for (const r of records) r.b.quaternion.toArray(r.values, r.values.length);
  hips.position.toArray(positions, positions.length);
}

const tracks = records.map(
  r => new T.QuaternionKeyframeTrack(r.b.name + '.quaternion', times, r.values),
);
tracks.push(new T.VectorKeyframeTrack('hips.position', times, positions));
tracks.push(new T.VectorKeyframeTrack('upperarml.scale', times, stretchValues));
const clip = new T.AnimationClip('emote-' + ID, DURATION, tracks).optimize();
fs.writeFileSync(OUT + '.json', JSON.stringify([T.AnimationClip.toJSON(clip)]) + '\n');
fs.writeFileSync(
  OUT + '.source.json',
  JSON.stringify(
    {
      source: 'authored-' + ID,
      duration: DURATION,
      fps: FPS,
      rig: 'Rig_Medium',
      contactVersion: 2,
      policy: 'Authored in-place gesture; two-bone IK feet and hands; skinned floor contact',
      mappedBones: records.map(r => r.b.name),
    },
    null,
    2,
  ) + '\n',
);
