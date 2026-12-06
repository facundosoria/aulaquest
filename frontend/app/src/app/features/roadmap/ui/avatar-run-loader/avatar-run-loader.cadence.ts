/**
 * Pace of the running avatar on the loading screen of Adventure Mode. It is pure so the rhythm of
 * the mini-game is covered without WebGL: the component only feeds it the keys and the frame time.
 */

/** Side of the stride a key drives. */
export type StrideSide = 'left' | 'right';

/** Pace with nobody playing, and the floor it decays to. */
export const BASE_CADENCE = 0.25;
/** Flat out. */
export const MAX_CADENCE = 1;
/** Gain of one valid step. Repeating the same side does not count. */
export const STEP_BOOST = 0.11;
/** Lost per second without input: holding the top needs about 3.6 steps per second. */
export const CADENCE_DECAY = 0.4;
/** Steps shown by the meter. */
export const CHEVRON_COUNT = 4;
/** From this pace the screen celebrates once. */
export const TOP_CADENCE = 0.95;

/** Keys of each side. The world of the roadmap already steers with arrows, so both work here. */
const SIDE_OF_KEY: Readonly<Record<string, StrideSide>> = {
  a: 'left',
  arrowleft: 'left',
  d: 'right',
  arrowright: 'right',
};

/** Side a key drives, or `null` when the key is not part of the game. `key` is already lowercase. */
export function sideOfKey(key: string): StrideSide | null {
  return Object.hasOwn(SIDE_OF_KEY, key) ? SIDE_OF_KEY[key] : null;
}

/** Result of a valid step. */
export interface CadenceStep {
  readonly cadence: number;
  readonly lastSide: StrideSide;
}

/**
 * Applies one key press: the pace only grows when the side alternates, so mashing one key does
 * nothing. It never punishes a repeated side, it just does not reward it.
 * @returns the new pace, or `null` when the press does not count
 */
export function boost(
  cadence: number,
  side: StrideSide,
  lastSide: StrideSide | null,
): CadenceStep | null {
  if (side === lastSide) return null;
  return { cadence: Math.min(MAX_CADENCE, cadence + STEP_BOOST), lastSide: side };
}

/** Pace after `delta` seconds without input. */
export function decay(cadence: number, delta: number): number {
  return Math.max(BASE_CADENCE, cadence - CADENCE_DECAY * Math.max(delta, 0));
}

/** Normalised pace the scene draws with: 0 with nobody playing, 1 flat out. */
export function paceOf(cadence: number): number {
  const span = MAX_CADENCE - BASE_CADENCE;
  return Math.min(1, Math.max(0, (cadence - BASE_CADENCE) / span));
}

/** Filled steps of the meter, 0 to {@link CHEVRON_COUNT}. */
export function chevronsOf(cadence: number): number {
  return Math.ceil(paceOf(cadence) * CHEVRON_COUNT);
}
