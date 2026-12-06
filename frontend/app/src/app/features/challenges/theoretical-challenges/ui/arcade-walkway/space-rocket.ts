import manifest from '../../../../../../assets/theoretical-challenges/arcade/space/rocket-finale/manifest.json';

import { ROCKET_BODY_HEIGHT, SPACE_PIXEL_SOURCES } from './space-rocket-sprites';

export const SPACE_ROCKET_ART = 'assets/theoretical-challenges/arcade/space/rocket-finale';
export const SPACE_ROCKET_DURATION_MS = 5070;
export const SPACE_ROCKET_SOURCES = [
  ...manifest.files
    .filter(file => file.path.startsWith('fx/'))
    .map(file => `${SPACE_ROCKET_ART}/${file.path}`),
  ...SPACE_PIXEL_SOURCES,
];
export interface RocketGeometry {
  scale: number;
  baseX: number;
  baseY: number;
  rise: number;
  radius: number;
  exitDistance: number;
}
export interface RocketPose {
  x: number;
  y: number;
  angle: number;
}
export const rocketProgress = (time: number, from: number, to: number): number =>
  Math.max(0, Math.min(1, (time - from) / (to - from)));
export const rocketEase = (time: number, from: number, to: number): number => {
  const value = rocketProgress(time, from, to);
  return value * value * (3 - 2 * value);
};

/** Placement stays inside the existing final ground; no terrain or collision bounds change. */
export const rocketGeometry = (
  width: number,
  height: number,
  floor: number,
  anchorScreenX: number,
  petSize: number,
): RocketGeometry => {
  // Opaque artwork is normalized to a 97-unit astronaut and a 288-unit rocket.
  // Size the crew against the real pet, then reserve headroom for the launch trajectory.
  const desiredScale = petSize / 108;
  const availableScale = (height * (1 - floor / 100) - 32) / (ROCKET_BODY_HEIGHT + 24);
  // Keep the approved silhouettes, with more breathing room around the parked crew.
  const scale = Math.max(0.25, Math.min(desiredScale, availableScale) * 0.75);
  const baseX = -petSize / 2 - 112 * scale;
  const baseY =
    (manifest.rocket_world_pivot_px[1] - manifest.rocket_flight_rotation_center_px[1]) * scale;
  const room = Math.max(0, height * (1 - floor / 100) - ROCKET_BODY_HEIGHT * scale - 32);
  const fit = Math.min(1, room / (270 * scale));
  const rise = 140 * scale * fit;
  const radius = 130 * scale * fit;
  return {
    scale,
    baseX,
    baseY,
    rise,
    radius,
    exitDistance: Math.max(2 * radius, width - anchorScreenX + 240 * scale + 16 - baseX - radius),
  };
};

/** Positions and tangents agree at both arc joins; the pivot never switches at liftoff. */
export const rocketPose = (time: number, g: RocketGeometry): RocketPose => {
  if (time < 2620) return { x: g.baseX, y: g.baseY, angle: 0 };
  const omega = Math.PI / 2 / 900;
  if (time < 3250) {
    const t = rocketProgress(time, 2620, 3250);
    const endTangent = g.radius * omega * 630;
    const lift = (-2 * t ** 3 + 3 * t ** 2) * g.rise + (t ** 3 - t ** 2) * endTangent;
    return { x: g.baseX, y: g.baseY + lift, angle: 0 };
  }
  if (time < 4150) {
    const theta = (rocketProgress(time, 3250, 4150) * Math.PI) / 2;
    return {
      x: g.baseX + g.radius * (1 - Math.cos(theta)),
      y: g.baseY + g.rise + g.radius * Math.sin(theta),
      angle: (theta * 180) / Math.PI,
    };
  }
  const t = rocketProgress(time, 4150, 5070);
  const initialTravel = g.radius * omega * 920;
  return {
    x: g.baseX + g.radius + initialTravel * t + (g.exitDistance - initialTravel) * t * t,
    y: g.baseY + g.rise + g.radius,
    angle: 90,
  };
};

export const rocketNozzle = (pose: RocketPose, scale: number): { x: number; y: number } => {
  const theta = (pose.angle * Math.PI) / 180;
  return { x: pose.x - 94 * scale * Math.sin(theta), y: pose.y - 94 * scale * Math.cos(theta) };
};

export const rocketAnimationFrame = (
  name: keyof typeof manifest.animation_groups,
  elapsed: number,
): string => {
  const animation = manifest.animation_groups[name];
  const duration = animation.frame_ms.reduce((sum, value) => sum + value, 0);
  let time = animation.loop
    ? Math.max(0, elapsed) % duration
    : Math.min(duration - 1, Math.max(0, elapsed));
  for (let index = 0; index < animation.frames.length; index++) {
    if (time < animation.frame_ms[index]) return animation.frames[index];
    time -= animation.frame_ms[index];
  }
  return animation.frames[animation.frames.length - 1];
};

export const rocketFrameAt = (time: number): string => {
  if (time < 350) return 'rocket/rocket_idle.png';
  if (time < 530) return `rocket/rocket_door_opening_0${1 + Math.floor((time - 350) / 60)}.png`;
  if (time < 1660) return 'rocket/rocket_door_open.png';
  if (time < 1820) return `rocket/rocket_door_closing_0${1 + Math.floor((time - 1660) / 80)}.png`;
  if (time < 2000) return 'rocket/rocket_idle.png';
  return time < 2620 ? 'rocket/rocket_armed.png' : 'rocket/rocket_flight.png';
};

export interface RocketParticle {
  born: number;
  x: number;
  y: number;
  frame: string;
  opacity: number;
}
/** A particle retains the nozzle's world position at birth, independent of later rocket motion. */
export const rocketTrail = (time: number, geometry: RocketGeometry): RocketParticle[] => {
  const particles: RocketParticle[] = [];
  for (let born = 2620; born <= Math.min(time, SPACE_ROCKET_DURATION_MS); born += 160) {
    const age = time - born;
    if (age >= 480) continue;
    particles.push({
      born,
      ...rocketNozzle(rocketPose(born, geometry), geometry.scale),
      frame: rocketAnimationFrame('trail_particle', age),
      opacity: 1 - age / 480,
    });
  }
  return particles;
};
