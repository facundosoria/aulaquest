import { PetKind, StudentPet } from '../../data-access/student-pet';

export const RESCUE_ART = 'assets/theoretical-challenges/arcade/zombie/rescue-hd';
export const RESCUE_ZOMBIE_ART = `${RESCUE_ART}/zombie-cop`;
export const RESCUE_DURATION_MS = 3800;

export interface RescueAttachment {
  /** Relative to the existing sprite canvas, measured from its bottom center. */
  x: number;
  y: number;
  mode: 'hook' | 'beam';
}

/** Species-specific attachment overrides; unknown or scene characters use the light extraction. */
export const RESCUE_ATTACHMENTS: Partial<Record<PetKind, RescueAttachment>> = {
  DRONE: { x: 0, y: 0.48, mode: 'beam' },
  OVNI: { x: 0, y: 0.5, mode: 'beam' },
  ROBOT: { x: 0, y: 0.7, mode: 'beam' },
  ROBOT_V2: { x: 0, y: 0.7, mode: 'beam' },
};

export const rescueAttachment = (pet: StudentPet | null): RescueAttachment =>
  (pet ? RESCUE_ATTACHMENTS[pet.kind] : undefined) ?? { x: 0, y: 0.55, mode: 'beam' };

const progress = (ms: number, from: number, to: number): number =>
  Math.min(1, Math.max(0, (ms - from) / (to - from)));

/** A staggered rush from the left, reaching the pickup point only after the pet starts rising. */
export const rescueZombieFrame = (
  ms: number,
  index: number,
): {
  entrance: number;
  chase: number;
  animation: 'walk' | 'reach';
  frame: number;
} => {
  const time = Math.max(0, ms - index * 130);
  const arrived = ms >= 2350 + index * 100;
  return {
    entrance: progress(time, 0, 450),
    chase: progress(time, 0, 2350 - index * 30),
    animation: arrived ? 'reach' : 'walk',
    frame: arrived ? Math.floor((ms * 3) / 1000) % 2 : Math.floor((time * 7) / 1000) % 4,
  };
};

/** One stride per body-relative distance, rather than a fixed leg cadence at every speed. */
export const zombieStride = (
  distance: number,
  height: number,
): { frame: number; bounce: number } => {
  const phase = (Math.max(0, distance) / Math.max(1, height * 0.48)) % 1;
  return {
    frame: Math.floor(phase * 4),
    bounce: Math.sin(phase * Math.PI * 2) ** 2 * height * 0.025,
  };
};

/** Visual timeline only: it cannot submit, grade, or settle an attempt. */
export const rescueFrame = (
  ms: number,
): {
  beacon: string;
  rotor: number;
  effect: number;
  entrance: number;
  rope: number;
  lift: number;
  departure: number;
} => ({
  beacon: ms < 220 ? '01_active' : ms < 500 ? '02_transmitting' : '03_confirmed',
  rotor: Math.floor(ms / 125) % 3,
  effect: Math.floor(ms / 150) % 3,
  entrance: progress(ms, 500, 1300),
  rope: progress(ms, 1300, 1800),
  lift: progress(ms, 1800, 2700),
  departure: progress(ms, 2900, RESCUE_DURATION_MS),
});
