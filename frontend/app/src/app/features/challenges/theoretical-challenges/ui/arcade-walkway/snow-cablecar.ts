export const CABLECAR_ART = 'assets/theoretical-challenges/arcade/snow/cablecar';
export const CABLECAR_DURATION_MS = 3900;
export const CABLE_SLOPE = 0.18;
/** Wheel axle on the normalized 128×160 cabin, below its transparent top margin. */
export const CABLE_HANGER_Y = 29 / 160;

const progress = (time: number, from: number, to: number): number =>
  Math.min(1, Math.max(0, (time - from) / (to - from)));
const ease = (value: number): number => value * value * (3 - 2 * value);

export interface CablecarFrame {
  approach: number;
  boarding: number;
  departure: number;
  open: boolean;
  avalanche: number;
  bell: number;
  sway: number;
  done: boolean;
}

/** Visual timing only; the parent retains the existing registered delivery and review. */
export function cablecarFrame(time: number): CablecarFrame {
  return {
    approach: ease(progress(time, 350, 1150)),
    boarding: ease(progress(time, 1300, 2100)),
    departure: ease(progress(time, 2300, 3550)),
    open: time >= 1150 && time < 2250,
    avalanche: progress(time, 2200, 3550),
    bell: time < 350 ? Math.sin(time / 35) * (1 - time / 350) * 7 : 0,
    sway: Math.sin(time / 190) * (time >= 1150 && time < 2300 ? 0.4 : 1.2),
    done: time >= CABLECAR_DURATION_MS,
  };
}
