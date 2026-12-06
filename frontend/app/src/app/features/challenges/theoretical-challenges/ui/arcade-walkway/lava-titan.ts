import manifest from '../../../../../../assets/theoretical-challenges/arcade/lava/titan/v2/manifest.json';

export const TITAN_ART = 'assets/theoretical-challenges/arcade/lava/titan/v2';
export const TITAN_DURATION_MS = manifest.sequence_total_ms_approx;
export const TITAN_MOUNT_MS = manifest.mascot_tween.mount_interval_ms;
export const TITAN_RETURN_MS = manifest.mascot_tween.dismount_interval_ms;

export interface TitanAsset {
  path: string;
  width_px: number;
  height_px: number;
  anchor_px: readonly number[];
  layer_order: number;
  seat_anchor_px?: readonly number[];
}

const assets = new Map<string, TitanAsset>(
  manifest.files.filter(file => !file.path.startsWith('previews/')).map(file => [file.path, file]),
);
export const TITAN_SOURCES = [...assets.keys()].map(path => `${TITAN_ART}/${path}`);

export const titanAsset = (path: string): TitanAsset => {
  const asset = assets.get(path);
  if (!asset) throw new Error(`Missing titan asset: ${path}`);
  return asset;
};

export const titanProgress = (time: number, start: number, end: number): number => {
  const value = Math.max(0, Math.min(1, (time - start) / (end - start)));
  return value * value * (3 - 2 * value);
};

export const titanAnimationFrame = (
  name: keyof typeof manifest.animations,
  elapsed: number,
): string => {
  const animation = manifest.animations[name];
  const duration = animation.frame_duration_ms.reduce((sum, value) => sum + value, 0);
  let time = animation.loop
    ? Math.max(0, elapsed) % duration
    : Math.min(duration - 1, Math.max(0, elapsed));
  for (let index = 0; index < animation.frames.length; index++) {
    if (time < animation.frame_duration_ms[index]) return animation.frames[index];
    time -= animation.frame_duration_ms[index];
  }
  return animation.frames[animation.frames.length - 1];
};

/** The pet boards a stable palm and returns to safety before the first sinking pose. */
export const titanFrame = (time: number): { pose: string | null; seat: readonly number[] } => {
  let pose: string | null = null;
  if (time >= 720 && time < 1640) pose = titanAnimationFrame('rise', time - 720);
  else if (time >= 1640 && time < 2140) pose = titanAnimationFrame('hand_extend', time - 1640);
  else if (time >= 2140 && time < 2640) pose = 'titan/hand_hold_01.png';
  else if (time >= 2640 && time < 2840) pose = 'titan/hand_hold_02.png';
  else if (time >= 2840 && time < 3400) pose = titanAnimationFrame('lift', time - 2840);
  else if (time >= 3400 && time < 3940) pose = titanAnimationFrame('hand_lower', time - 3400);
  else if (time >= 3940 && time < 4200) pose = 'titan/hand_hold_01.png';
  else if (time >= 4200 && time < 5110) pose = titanAnimationFrame('sink', time - 4200);
  return { pose, seat: pose ? (titanAsset(pose).seat_anchor_px ?? [290, 139]) : [290, 139] };
};
