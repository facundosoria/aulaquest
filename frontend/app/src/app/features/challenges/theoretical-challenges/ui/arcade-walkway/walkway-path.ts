import { Spot } from './walkway-stations';

/**
 * Pure geometry of the walkway: where the characters, spots and door stand on
 * the line, how far the player may walk and what they stand next to. No signals
 * and no camera here, so the same rules can draw the line, a tower or rooms.
 */

/** Where the player starts, in world pixels: far enough for the whole sprite to show. */
export const START_X = 160;

/** How close the player has to be to talk to a character or use the door. */
export const TALK_RANGE = 80;

/** Empty floor after the door, so the camera never shows the end of the world. */
export const WORLD_TAIL = 240;

/** Whether the player can go back to a character already answered. */
export type WalkNavigation = 'FREE' | 'FORWARD_ONLY';

/**
 * The fixed positions of a walkway, in world pixels: where each character
 * stands with the door last, the gap between spots, and how many spots each
 * question has.
 */
export interface WalkLayout {
  slots: readonly number[];
  spotGap: number;
  spotCounts: readonly number[];
  /**
   * How far each spot of each question stands from its character, in px, when the spots are
   * not one spot gap apart (a hole takes the room of a whole bridge). Without it every spot
   * is one spot gap after the previous one.
   */
  spotOffsets?: readonly (readonly number[])[];
  /** How close the player has to be to a character or the door; `TALK_RANGE` without it. */
  reach?: number;
  /** How far from a character the player stands to talk to it; half `TALK_RANGE` without it. */
  stand?: number;
}

/** How wide a hole's stretch of bridge is, in spot gaps: a spot is 1, a hole is this many. */
export const HOLE_SPAN = 2.5;

/**
 * How wide a spot is, in spot gaps.
 * @param spot the spot
 * @returns {@link HOLE_SPAN} for a hole, 1 for any other spot
 */
export const spanOfSpot = (spot: Spot): number => (spot.kind === 'hole' ? HOLE_SPAN : 1);

/**
 * Where each spot of a question stands from its character: the first one a spot gap away,
 * then each one as far from the previous as the half of both spans, so a wide spot
 * (a hole) leaves floor around it and a row of ordinary spots keeps one spot gap apart.
 * @param spans how wide each spot is, in spot gaps (1 for an ordinary spot)
 * @param spotGap the distance between two ordinary spots
 * @returns the distance of each spot from its character, in px
 */
export function spotOffsetsOf(spans: readonly number[], spotGap: number): number[] {
  const offsets: number[] = [];
  spans.forEach((span, index) => {
    const previous = offsets[index - 1];
    offsets.push(
      previous === undefined ? spotGap : previous + (spotGap * (spans[index - 1] + span)) / 2,
    );
  });
  return offsets;
}

/**
 * Where each character stands, and the exit last: one spacing after the
 * previous character, plus the room its spots take, if it has any.
 * @param spacing the distance between two characters
 * @param spotGap the distance between two spots
 * @param spotCounts the number of spots of each question, from 0
 * @param spotOffsets where the spots of each question stand from its character, when they are
 *     not one spot gap apart: the room of a question is then up to its last spot
 * @returns the x position of each character, then of the door
 */
export function walkwaySlots(
  spacing: number,
  spotGap: number,
  spotCounts: readonly number[],
  spotOffsets?: readonly (readonly number[])[],
): number[] {
  const xs = [START_X + spacing];
  spotCounts.forEach((spots, index) => {
    const room = spotOffsets ? (spotOffsets[index]?.at(-1) ?? 0) : spots * spotGap;
    xs.push(xs[xs.length - 1] + spacing + room);
  });
  return xs;
}

/**
 * Where a character stands.
 * @param layout the walkway
 * @param index the question, from 0; the door is the last index
 * @returns the x position in world pixels
 */
export function npcXAt(layout: WalkLayout, index: number): number {
  return layout.slots[index];
}

/**
 * Where a spot stands: one spot gap after its character, and one more for each
 * spot before it.
 * @param layout the walkway
 * @param index the question, from 0
 * @param spot the spot, from 0
 * @returns the x position in world pixels
 */
export function spotXAt(layout: WalkLayout, index: number, spot: number): number {
  const offset = layout.spotOffsets?.[index]?.[spot] ?? (spot + 1) * layout.spotGap;
  return npcXAt(layout, index) + offset;
}

/**
 * The end of the world: the door plus the empty tail after it.
 * @param doorX where the door stands
 * @returns the width of the world in pixels
 */
export function worldWidthFor(doorX: number): number {
  return doorX + WORLD_TAIL;
}

/**
 * The last place a question's spots reach, or its character when it has none.
 * @param layout the walkway
 * @param index the question, from 0
 * @returns the x position in world pixels
 */
export function lastStopX(layout: WalkLayout, index: number): number {
  const spots = layout.spotCounts[index] ?? 0;
  return spots > 0 ? spotXAt(layout, index, spots - 1) : npcXAt(layout, index);
}

/**
 * The questions not talked to yet, in order.
 * @param count the number of questions
 * @param visited the questions already talked to
 * @returns their indexes, from 0
 */
export function pendingQuestions(count: number, visited: ReadonlySet<number>): number[] {
  return Array.from({ length: count }, (_, index) => index).filter(index => !visited.has(index));
}

/**
 * How far the player may walk. In `FORWARD_ONLY` they cannot walk past the first
 * character not talked to yet; in `FREE` only the end of the world stops them.
 * @param layout the walkway
 * @param navigation the navigation of the attempt
 * @param pending the questions not talked to yet, in order
 * @param worldWidth the width of the world
 * @returns the farthest x the player can reach
 */
export function maxWalkX(
  layout: WalkLayout,
  navigation: WalkNavigation,
  pending: readonly number[],
  worldWidth: number,
): number {
  if (navigation === 'FREE' || pending.length === 0) {
    return worldWidth - WORLD_TAIL / 2;
  }
  // A question with doors or a bridge lets the player reach all of its spots.
  return lastStopX(layout, pending[0]);
}

/**
 * What the player stands next to: the door, a character, or nothing. Nothing
 * while in the air, and only at the player's own level.
 * @param layout the walkway
 * @param playerX where the player stands
 * @param grounded whether the player stands on the ground
 * @param atLevel whether a point x is on the player's level
 * @returns the character's index, 'door', or null
 */
export function nearbyCharacter(
  layout: WalkLayout,
  playerX: number,
  grounded: boolean,
  atLevel: (x: number) => boolean,
): number | 'door' | null {
  if (!grounded) {
    return null;
  }
  const doorX = npcXAt(layout, layout.spotCounts.length);
  const reach = layout.reach ?? TALK_RANGE;
  if (Math.abs(playerX - doorX) <= reach && atLevel(doorX)) {
    return 'door';
  }
  const index = layout.spotCounts.findIndex(
    (_, i) => Math.abs(playerX - npcXAt(layout, i)) <= reach && atLevel(npcXAt(layout, i)),
  );
  return index === -1 ? null : index;
}

/**
 * The spot the player stands at: the nearest one in reach. A spot is in reach
 * only within half a spot gap, so the nearest one wins over the rest.
 * @param layout the walkway
 * @param playerX where the player stands
 * @param grounded whether the player stands on the ground
 * @param atLevel whether a point x is on the player's level
 * @returns the question and the spot, or null
 */
export function nearbySpotAt(
  layout: WalkLayout,
  playerX: number,
  grounded: boolean,
  atLevel: (x: number) => boolean,
): { question: number; spot: number } | null {
  if (!grounded) {
    return null;
  }
  let best: { question: number; spot: number } | null = null;
  let bestDistance = Math.min(TALK_RANGE, layout.spotGap / 2);
  for (let question = 0; question < layout.spotCounts.length; question++) {
    for (let spot = 0; spot < layout.spotCounts[question]; spot++) {
      const x = spotXAt(layout, question, spot);
      const distance = Math.abs(playerX - x);
      if (distance <= bestDistance && atLevel(x)) {
        best = { question, spot };
        bestDistance = distance;
      }
    }
  }
  return best;
}

/**
 * The gap a plank or hole of a spot fills, to light it on the sign.
 * @param spot the spot the player stands at, if any
 * @returns its gap, or null for a door or a spot without a gap
 */
export function gapOfSpot(spot: Spot | null | undefined): number | null {
  return spot && (spot.kind === 'plank' || spot.kind === 'hole') ? spot.gap : null;
}

/**
 * Where the player goes next: the first pending character ahead of them, else
 * (in `FREE` only) the first one left, else the door.
 * @param pending the questions not talked to yet, in order
 * @param layout the walkway
 * @param playerX where the player stands
 * @param navigation the navigation of the attempt
 * @returns the question's index, or 'door'
 */
export function nextWalkTarget(
  pending: readonly number[],
  layout: WalkLayout,
  playerX: number,
  navigation: WalkNavigation,
): number | 'door' {
  // The player stands `stand` away from the character they talk to: that one is not ahead.
  const stand = layout.stand ?? TALK_RANGE / 2;
  const ahead = pending.find(index => npcXAt(layout, index) > playerX + stand);
  const target = ahead ?? (navigation === 'FREE' ? pending[0] : undefined);
  return target ?? 'door';
}
