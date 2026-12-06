export const FERRYMAN_ART = 'assets/theoretical-challenges/arcade/cemetery/ferryman';
export const FERRYMAN_DURATION_MS = 3800;

/** Shared by the foreground shoreline and the visual dock; both use world coordinates. */
export function cemeteryDockWidth(width: number, height: number): number {
  return Math.min(height * 0.38, width * 0.45);
}

/** The first fifth of the dock rests on land; the rest spans the water. */
export function cemeteryShoreOffset(width: number, height: number): number {
  return -cemeteryDockWidth(width, height) * 0.4;
}

const progress = (time: number, from: number, to: number): number =>
  Math.min(1, Math.max(0, (time - from) / (to - from)));
const ease = (value: number): number => value * value * (3 - 2 * value);

export interface FerrymanFrame {
  approach: number;
  boarding: number;
  departure: number;
  bell: number;
  fog: number;
  done: boolean;
}

/** Pure visual clock. Submission, grading and the correction tour belong to the parent. */
export function ferrymanFrame(time: number): FerrymanFrame {
  return {
    approach: ease(progress(time, 400, 1300)),
    boarding: ease(progress(time, 1300, 2100)),
    departure: ease(progress(time, 2100, 3500)),
    bell: time < 400 ? Math.sin(time / 40) * (1 - time / 400) * 8 : 0,
    fog: time < 1300 ? 0.6 * (1 - progress(time, 400, 1300)) : progress(time, 2400, 3500),
    done: time >= FERRYMAN_DURATION_MS,
  };
}
