/**
 * The heights of the walkway (spike): every question stands on a platform of
 * its own level, the ladders join the levels, and the ship's deck, when there
 * is one, stands over the dock. Everything here is pure: the component feeds
 * the time and the input, and gets back where the player is.
 */

/** A stretch of the walkway at one level, `[from, to)` in px. */
export interface Segment {
  from: number;
  to: number;
  level: number;
}

/** A step between two levels: it lets the player climb from `low` to `high`. */
export interface Ladder {
  /** Where the ladder stands, in px: on the low side, against the wall. */
  x: number;
  /** The edge between the two levels, in px: the wall the ladder leans on. */
  edge: number;
  low: number;
  high: number;
  /** `1` when the high side is on the right, `-1` when it is on the left. */
  upperSide: -1 | 1;
}

/** The whole walkway: its levels and the steps that join them. */
export interface Terrain {
  segments: Segment[];
  ladders: Ladder[];
}

/** What the walkway is built from: where the things stand, in px. */
export interface TerrainInput {
  startX: number;
  /** Per question: its character and its last spot (the character when it has none). */
  questions: readonly { npcX: number; lastX: number }[];
  doorX: number;
  pattern: readonly number[];
  /** Where the ship's deck starts, or null without a ship. */
  deckFrom: number | null;
  deckLevel: number;
  /** How far from its wall a ladder stands, in px: half its width on screen. 0 by default. */
  ladderInset?: number;
}

/** What the player is doing: walking, climbing a ladder or falling down an edge. */
export type PlayerMode = 'walk' | 'climb' | 'fall';

/** Where the player is: `level` is the height, `ladder` the step being climbed. */
export interface PlayerState {
  x: number;
  level: number;
  mode: PlayerMode;
  ladder: number | null;
}

/** px: how close to a ladder the player can grab it, on top of how far it stands from its wall. */
export const LADDER_REACH = 24;
/** px: where the player stands after leaving a ladder. */
export const STAND_OFF = 14;
/** levels per second. */
export const CLIMB_SPEED = 2.5;
/** levels per second. */
export const FALL_SPEED = 6;

/** px: a wall stops the player this far before its edge. */
const WALL_GAP = 0.5;

/**
 * Builds the segments and the ladders of the walkway. Each question stands on
 * a platform of `pattern[i % pattern.length]` levels, between the middle of
 * the gap before its character and the middle of the gap after its last spot;
 * the ground is at level 0, and the ship's deck, when there is one, starts at
 * `deckFrom` and stands at `deckLevel`.
 * @param input the positions of the things on the walkway
 * @returns the segments, in order, and a ladder on every edge between two levels
 */
export function buildTerrain(input: TerrainInput): Terrain {
  const { startX, questions, doorX, pattern, deckFrom, deckLevel } = input;
  if (deckFrom === null && pattern.every(level => level === 0)) {
    return { segments: [{ from: -Infinity, to: Infinity, level: 0 }], ladders: [] };
  }

  const levelOf = (index: number): number =>
    pattern.length > 0 ? pattern[index % pattern.length] : 0;

  // The edge before each question is halfway between the previous spot and its character.
  const edges: number[] = [];
  let previousX = startX;
  for (const question of questions) {
    edges.push((previousX + question.npcX) / 2);
    previousX = question.lastX;
  }
  const endEdge = (previousX + doorX) / 2;

  // The ground before the first edge, then one platform per question.
  const starts = [-Infinity, ...edges];
  const ends = [...edges, endEdge];
  const levels = [0, ...questions.map((_, index) => levelOf(index))];
  let pieces: Segment[] = starts.map((from, index) => ({
    from,
    to: ends[index],
    level: levels[index],
  }));
  pieces.push({ from: endEdge, to: Infinity, level: 0 });

  if (deckFrom !== null) {
    pieces = [...cutAt(pieces, deckFrom), { from: deckFrom, to: Infinity, level: deckLevel }];
  }

  const segments = mergeSegments(pieces.filter(piece => piece.from < piece.to));
  return { segments, ladders: laddersOf(segments, input.ladderInset ?? 0) };
}

/**
 * The level of the walkway under a point.
 * @param terrain the walkway
 * @param x the point, in px
 * @returns the level of the segment that contains `x`
 */
export function levelAt(terrain: Terrain, x: number): number {
  return terrain.segments.find(segment => segment.from <= x && x < segment.to)?.level ?? 0;
}

/**
 * The highest level of the walkway between two points, both included: the height the player has to
 * reach to get across, even when the two points are on the same level.
 * @param terrain the walkway
 * @param a one point, in px
 * @param b the other point, in px
 * @returns the highest level of a segment that touches the stretch between them
 */
export function peakLevelBetween(terrain: Terrain, a: number, b: number): number {
  const low = Math.min(a, b);
  const high = Math.max(a, b);
  return terrain.segments
    .filter(segment => segment.from <= high && segment.to > low)
    .reduce((peak, segment) => Math.max(peak, segment.level), 0);
}

/** Advances an automatic route using the same collisions and climbing speed as manual play. */
export function stepAutopilot(
  terrain: Terrain,
  state: PlayerState,
  destination: number,
  distance: number,
  seconds: number,
): PlayerState | null {
  const toward = (x: number): number =>
    state.x + Math.sign(x - state.x) * Math.min(Math.abs(x - state.x), distance);
  let targetX = toward(destination);
  let climb: -1 | 0 | 1 = 0;
  if (state.mode === 'climb') {
    const ladder = state.ladder === null ? undefined : terrain.ladders[state.ladder];
    if (!ladder) return null;
    // Finish on the side of this ladder that leads toward the destination.
    climb = (destination - ladder.edge) * ladder.upperSide >= 0 ? 1 : -1;
  } else if (state.mode === 'walk') {
    const direction = Math.sign(destination - state.x) as -1 | 0 | 1;
    const edge = firstEdge(terrain, state.x, destination, direction);
    if (edge !== null && enteringLevel(terrain, edge, direction) > state.level) {
      // Resolve the next wall, not a distant peak or a cheaper ladder behind the player.
      const ladder = terrain.ladders.find(item => item.edge === edge && item.low === state.level);
      if (!ladder) return null;
      if (Math.abs(ladder.x - state.x) <= LADDER_REACH + Math.abs(ladder.x - ladder.edge)) {
        climb = 1;
      } else {
        targetX = toward(ladder.x);
      }
    } else if (edge !== null) {
      // Land immediately beyond a descending edge before planning the next platform.
      targetX = toward(
        direction > 0
          ? Math.min(destination, edge + STAND_OFF)
          : Math.max(destination, edge - STAND_OFF),
      );
    }
  }
  return stepPlayer(terrain, state, { targetX, climb }, seconds);
}

/**
 * Moves the player for `seconds`, according to what they are doing.
 * Walking goes towards `targetX`, stops before a wall, and falls over an
 * edge down; a `climb` input grabs a ladder in reach at the right level;
 * climbing and falling ignore `targetX`.
 * @param terrain the walkway
 * @param state where the player is
 * @param input where the player wants to go, and whether they climb (up) or go down (-1)
 * @param seconds the time that has passed
 * @returns where the player is after that time
 */
export function stepPlayer(
  terrain: Terrain,
  state: PlayerState,
  input: { targetX: number; climb: -1 | 0 | 1 },
  seconds: number,
): PlayerState {
  if (state.mode === 'climb') {
    return climbing(terrain, state, input.climb, seconds);
  }
  if (state.mode === 'fall') {
    return falling(terrain, state, seconds);
  }
  if (input.climb !== 0) {
    const index = grabbableLadder(terrain, state, input.climb);
    if (index !== null) {
      return { x: terrain.ladders[index].x, level: state.level, mode: 'climb', ladder: index };
    }
  }
  return walking(terrain, state, input.targetX);
}

/**
 * Whether the player stands on the ground: walking, and at the level of the walkway under them.
 * @param terrain the walkway
 * @param state where the player is
 * @returns true when the player is walking on a platform
 */
export function onGround(terrain: Terrain, state: PlayerState): boolean {
  return state.mode === 'walk' && state.level === levelAt(terrain, state.x);
}

/**
 * The hint for the ladder in reach, if the player can take it.
 * @param terrain the walkway
 * @param state where the player is
 * @returns `'↑: subir'` or `'↓: bajar'`, or null when no ladder can be taken
 */
export function ladderPrompt(terrain: Terrain, state: PlayerState): 'up' | 'down' | null {
  if (!onGround(terrain, state)) {
    return null;
  }
  if (grabbableLadder(terrain, state, 1) !== null) {
    return 'up';
  }
  if (grabbableLadder(terrain, state, -1) !== null) {
    return 'down';
  }
  return null;
}

/**
 * The pieces before `x`, with the ones that reach past it cut short.
 * @param pieces the segments, in order
 * @param x the point where they stop
 * @returns the segments that start before `x`, ending at `x` at most
 */
function cutAt(pieces: Segment[], x: number): Segment[] {
  return pieces
    .filter(piece => piece.from < x)
    .map(piece => (piece.to > x ? { ...piece, to: x } : piece));
}

/**
 * Joins the neighbouring segments that have the same level.
 * @param pieces the segments, in order and without gaps
 * @returns the segments with no two neighbours at the same level
 */
function mergeSegments(pieces: Segment[]): Segment[] {
  const merged: Segment[] = [];
  for (const piece of pieces) {
    const last = merged[merged.length - 1];
    if (last?.level === piece.level) {
      last.to = piece.to;
    } else {
      merged.push({ ...piece });
    }
  }
  return merged;
}

/**
 * A ladder on every edge where the level changes, leaning on the wall from the low side.
 * @param segments the segments, in order
 * @param inset how far from the wall each ladder stands, in px
 * @returns the ladders, from left to right
 */
function laddersOf(segments: Segment[], inset: number): Ladder[] {
  const ladders: Ladder[] = [];
  for (let index = 1; index < segments.length; index++) {
    const before = segments[index - 1];
    const after = segments[index];
    if (before.level !== after.level) {
      ladders.push({
        x: after.from - (after.level > before.level ? 1 : -1) * inset,
        edge: after.from,
        low: Math.min(before.level, after.level),
        high: Math.max(before.level, after.level),
        upperSide: after.level > before.level ? 1 : -1,
      });
    }
  }
  return ladders;
}

/**
 * The nearest ladder in reach that can be taken in that direction from the player's level.
 * @param terrain the walkway
 * @param state where the player is
 * @param climb `1` to go up (from the low side), `-1` to go down (from the high side)
 * @returns the index of the ladder, or null when none can be taken
 */
function grabbableLadder(terrain: Terrain, state: PlayerState, climb: -1 | 0 | 1): number | null {
  let nearest: number | null = null;
  let nearestDistance = Infinity;
  for (let index = 0; index < terrain.ladders.length; index++) {
    const ladder = terrain.ladders[index];
    const distance = Math.abs(ladder.x - state.x);
    const fromRightLevel = climb > 0 ? state.level === ladder.low : state.level === ladder.high;
    if (
      climb !== 0 &&
      fromRightLevel &&
      distance <= LADDER_REACH + Math.abs(ladder.x - ladder.edge) &&
      distance < nearestDistance
    ) {
      nearest = index;
      nearestDistance = distance;
    }
  }
  return nearest;
}

/**
 * Walks to `targetX`, which the component already paces: stops before a higher
 * side, falls down to a lower one.
 * @param terrain the walkway
 * @param state where the player is
 * @param targetX where the player wants to go, in px
 * @returns where the player is after walking
 */
function walking(terrain: Terrain, state: PlayerState, targetX: number): PlayerState {
  const direction = Math.sign(targetX - state.x) as -1 | 0 | 1;
  if (direction === 0) {
    return state;
  }
  const edge = firstEdge(terrain, state.x, targetX, direction);
  if (edge === null) {
    return { ...state, x: targetX };
  }
  if (enteringLevel(terrain, edge, direction) > state.level) {
    return { ...state, x: edge - direction * WALL_GAP };
  }
  return { x: targetX, level: state.level, mode: 'fall', ladder: null };
}

/**
 * The first edge crossed when walking from `fromX` to `toX`.
 * @param terrain the walkway
 * @param fromX where the walk starts, in px
 * @param toX where the walk ends, in px
 * @param direction `1` walking right, `-1` walking left
 * @returns the position of the edge, or null when no edge is crossed
 */
function firstEdge(
  terrain: Terrain,
  fromX: number,
  toX: number,
  direction: -1 | 0 | 1,
): number | null {
  const edges = terrain.segments.map(segment => segment.from).filter(Number.isFinite);
  const crossed = edges.filter(edge =>
    direction > 0 ? fromX < edge && edge <= toX : toX < edge && edge <= fromX,
  );
  if (crossed.length === 0) {
    return null;
  }
  return direction > 0 ? Math.min(...crossed) : Math.max(...crossed);
}

/**
 * The level of the segment the player walks into when crossing an edge.
 * @param terrain the walkway
 * @param edge the position of the edge, in px
 * @param direction `1` walking right, `-1` walking left
 * @returns the level on the far side of the edge
 */
function enteringLevel(terrain: Terrain, edge: number, direction: -1 | 0 | 1): number {
  const segment =
    direction > 0
      ? terrain.segments.find(candidate => candidate.from === edge)
      : terrain.segments.find(candidate => candidate.to === edge);
  return segment?.level ?? 0;
}

/**
 * Climbs up or down the ladder the player holds; leaves it at either end.
 * @param terrain the walkway
 * @param state where the player is, holding a ladder
 * @param climb `1` to go up, `-1` to go down, `0` to hang still
 * @param seconds the time that has passed
 * @returns where the player is after climbing
 */
function climbing(
  terrain: Terrain,
  state: PlayerState,
  climb: -1 | 0 | 1,
  seconds: number,
): PlayerState {
  const ladder = state.ladder === null ? undefined : terrain.ladders[state.ladder];
  if (!ladder) {
    return { ...state, mode: 'walk', ladder: null };
  }
  if (climb === 0) {
    return state;
  }
  const level = state.level + climb * CLIMB_SPEED * seconds;
  if (climb > 0 && level >= ladder.high) {
    return {
      x: ladder.edge + ladder.upperSide * STAND_OFF,
      level: ladder.high,
      mode: 'walk',
      ladder: null,
    };
  }
  if (climb < 0 && level <= ladder.low) {
    return {
      // At the foot of the ladder, or a step off the wall when it stands against it.
      x: ladder.edge - ladder.upperSide * Math.max(STAND_OFF, Math.abs(ladder.x - ladder.edge)),
      level: ladder.low,
      mode: 'walk',
      ladder: null,
    };
  }
  return { ...state, level };
}

/**
 * Falls down the edge until the player lands on the level below.
 * @param terrain the walkway
 * @param state where the player is, falling
 * @param seconds the time that has passed
 * @returns where the player is after falling
 */
function falling(terrain: Terrain, state: PlayerState, seconds: number): PlayerState {
  const landing = levelAt(terrain, state.x);
  const level = state.level - FALL_SPEED * seconds;
  if (level <= landing) {
    return { x: state.x, level: landing, mode: 'walk', ladder: null };
  }
  return { ...state, level };
}
