/**
 * How the walkway line is drawn. The rules (where characters, spots and the
 * door stand, how far the player walks) live on the line, in `x` and `level`.
 * A layout only decides where each point of that line lands on screen, so the
 * same line can later be folded into a tower without touching the rules.
 */

/** A point on screen: `left` in world pixels, `bottomLevel` in levels above the floor. */
export interface ScreenPoint {
  left: number;
  bottomLevel: number;
}

/** Maps a point of the line (`x` in world pixels, `level` in levels) to where it is drawn. */
export interface LevelLayout {
  readonly kind: 'WALKWAY';
  project(x: number, level: number): ScreenPoint;
}

/** The flat walkway: the line is drawn as it is, with no folding. */
export const WALKWAY_LAYOUT: LevelLayout = {
  kind: 'WALKWAY',
  project: (x, level) => ({ left: x, bottomLevel: level }),
};
