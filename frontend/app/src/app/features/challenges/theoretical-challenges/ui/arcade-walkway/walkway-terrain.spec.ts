import {
  CLIMB_SPEED,
  FALL_SPEED,
  LADDER_REACH,
  PlayerState,
  STAND_OFF,
  Terrain,
  TerrainInput,
  buildTerrain,
  ladderPrompt,
  levelAt,
  onGround,
  peakLevelBetween,
  stepPlayer,
  stepAutopilot,
} from './walkway-terrain';

describe('walkway terrain', () => {
  /** Five questions with the pattern [0, 1, 2, 1, 0]; edges at 105, 205, 305 and 405. */
  const fiveQuestions: TerrainInput = {
    startX: 0,
    questions: [
      { npcX: 50, lastX: 60 },
      { npcX: 150, lastX: 160 },
      { npcX: 250, lastX: 260 },
      { npcX: 350, lastX: 360 },
      { npcX: 450, lastX: 460 },
    ],
    doorX: 500,
    pattern: [0, 1, 2, 1, 0],
    deckFrom: null,
    deckLevel: 0,
  };
  const terrain: Terrain = buildTerrain(fiveQuestions);

  const walker = (x: number, level: number): PlayerState => ({
    x,
    level,
    mode: 'walk',
    ladder: null,
  });

  for (const [from, to] of [
    [1650, 1050],
    [1050, 1150],
    [1650, 50],
    [50, 1650],
  ]) {
    it(`reaches ${to} from ${from} across repeated steps without revisiting ladders`, () => {
      const route = buildTerrain({
        ...fiveQuestions,
        questions: Array.from({ length: 16 }, (_, index) => ({
          npcX: 50 + index * 100,
          lastX: 60 + index * 100,
        })),
        doorX: 1700,
        ladderInset: 20,
      });
      let state = walker(from, levelAt(route, from));
      const climbed: number[] = [];
      for (let frame = 0; frame < 2000; frame++) {
        const next = stepAutopilot(route, state, to, 8, 0.016);
        expect(next).not.toBeNull();
        if (next === null) break;
        if (next.mode === 'climb' && state.mode !== 'climb') climbed.push(next.ladder!);
        state = next;
        if (state.mode === 'walk' && Math.abs(state.x - to) < 0.5) break;
      }
      expect(state.x).toBeCloseTo(to, 1);
      expect(state.level).toBe(levelAt(route, to));
      expect(new Set(climbed).size).toBe(climbed.length);
    });
  }

  it('builds a flat walkway without steps when the pattern is empty', () => {
    const flat = buildTerrain({ ...fiveQuestions, pattern: [] });
    expect(flat).toEqual({ segments: [{ from: -Infinity, to: Infinity, level: 0 }], ladders: [] });
  });

  it('builds a flat walkway when the pattern is all zeros', () => {
    const flat = buildTerrain({ ...fiveQuestions, pattern: [0, 0] });
    expect(flat.segments).toEqual([{ from: -Infinity, to: Infinity, level: 0 }]);
    expect(flat.ladders).toEqual([]);
  });

  it('puts each question on its level, with a step on every edge', () => {
    expect(terrain.segments).toEqual([
      { from: -Infinity, to: 105, level: 0 },
      { from: 105, to: 205, level: 1 },
      { from: 205, to: 305, level: 2 },
      { from: 305, to: 405, level: 1 },
      { from: 405, to: Infinity, level: 0 },
    ]);
    expect(terrain.ladders).toEqual([
      { x: 105, edge: 105, low: 0, high: 1, upperSide: 1 },
      { x: 205, edge: 205, low: 1, high: 2, upperSide: 1 },
      { x: 305, edge: 305, low: 1, high: 2, upperSide: -1 },
      { x: 405, edge: 405, low: 0, high: 1, upperSide: -1 },
    ]);
  });

  it('joins the neighbouring segments that have the same level', () => {
    const joined = buildTerrain({
      startX: 0,
      questions: [
        { npcX: 50, lastX: 60 },
        { npcX: 150, lastX: 160 },
        { npcX: 250, lastX: 260 },
      ],
      doorX: 300,
      pattern: [1, 1, 0],
      deckFrom: null,
      deckLevel: 0,
    });
    expect(joined.segments).toEqual([
      { from: -Infinity, to: 25, level: 0 },
      { from: 25, to: 205, level: 1 },
      { from: 205, to: Infinity, level: 0 },
    ]);
    expect(joined.ladders).toEqual([
      { x: 25, edge: 25, low: 0, high: 1, upperSide: 1 },
      { x: 205, edge: 205, low: 0, high: 1, upperSide: -1 },
    ]);
  });

  it('adds the dock and the deck of a ship, with a fractional deck level', () => {
    const withShip = buildTerrain({
      startX: 0,
      questions: [{ npcX: 50, lastX: 60 }],
      doorX: 200,
      pattern: [1],
      deckFrom: 300,
      deckLevel: 2.5,
    });
    expect(withShip.segments).toEqual([
      { from: -Infinity, to: 25, level: 0 },
      { from: 25, to: 130, level: 1 },
      { from: 130, to: 300, level: 0 },
      { from: 300, to: Infinity, level: 2.5 },
    ]);
    expect(withShip.ladders).toEqual([
      { x: 25, edge: 25, low: 0, high: 1, upperSide: 1 },
      { x: 130, edge: 130, low: 0, high: 1, upperSide: -1 },
      { x: 300, edge: 300, low: 0, high: 2.5, upperSide: 1 },
    ]);
  });

  it('reads the level under a point', () => {
    expect(levelAt(terrain, 0)).toBe(0);
    expect(levelAt(terrain, 105)).toBe(1);
    expect(levelAt(terrain, 250)).toBe(2);
  });

  it('reads the highest level between two points, even when both are on the ground', () => {
    expect(levelAt(terrain, 50)).toBe(0);
    expect(levelAt(terrain, 450)).toBe(0);
    expect(peakLevelBetween(terrain, 50, 450)).toBe(2);
    expect(peakLevelBetween(terrain, 450, 50)).toBe(2);
    expect(peakLevelBetween(terrain, 50, 90)).toBe(0);
    expect(peakLevelBetween(terrain, 110, 150)).toBe(1);
  });

  it('stops a walker before a higher wall', () => {
    const next = stepPlayer(terrain, walker(90, 0), { targetX: 200, climb: 0 }, 1);
    expect(next).toEqual({ x: 104.5, level: 0, mode: 'walk', ladder: null });
    const stillStuck = stepPlayer(terrain, next, { targetX: 200, climb: 0 }, 1);
    expect(stillStuck.x).toBe(104.5);
    expect(stillStuck.mode).toBe('walk');
  });

  it('reaches a target more than 120 px away on flat ground in one step', () => {
    const flat = buildTerrain({ ...fiveQuestions, pattern: [] });
    const next = stepPlayer(flat, walker(0, 0), { targetX: 300, climb: 0 }, 0.1);
    expect(next).toEqual({ x: 300, level: 0, mode: 'walk', ladder: null });
  });

  it('falls over an edge down and lands on the level below', () => {
    const falling = stepPlayer(terrain, walker(110, 1), { targetX: 50, climb: 0 }, 1);
    expect(falling.mode).toBe('fall');
    expect(falling.level).toBe(1);

    const landed = stepPlayer(terrain, falling, { targetX: 50, climb: 0 }, 1);
    expect(landed.mode).toBe('walk');
    expect(landed.level).toBe(0);
    expect(onGround(terrain, landed)).toBe(true);
  });

  it('falls to the right over an edge too', () => {
    const falling = stepPlayer(terrain, walker(300, 2), { targetX: 400, climb: 0 }, 1);
    expect(falling.mode).toBe('fall');
    expect(falling.level).toBe(2);
    expect(falling.x).toBe(400);

    const landed = stepPlayer(terrain, falling, { targetX: 400, climb: 0 }, 1);
    expect(landed.mode).toBe('walk');
    expect(landed.level).toBe(1);
  });

  it('climbs a ladder up with its upper side on the right, and stands past it', () => {
    const grabbed = stepPlayer(terrain, walker(100, 0), { targetX: 100, climb: 1 }, 0);
    expect(grabbed).toEqual({ x: 105, level: 0, mode: 'climb', ladder: 0 });

    const halfway = stepPlayer(terrain, grabbed, { targetX: 0, climb: 1 }, 0.2);
    expect(halfway.mode).toBe('climb');
    expect(halfway.level).toBeCloseTo(0.5);

    const top = stepPlayer(terrain, halfway, { targetX: 0, climb: 1 }, 1);
    expect(top).toEqual({ x: 105 + STAND_OFF, level: 1, mode: 'walk', ladder: null });
    expect(onGround(terrain, top)).toBe(true);
  });

  it('climbs a ladder down with its upper side on the right, and stands before it', () => {
    const top = walker(105 + STAND_OFF, 1);
    const grabbed = stepPlayer(terrain, top, { targetX: 0, climb: -1 }, 0);
    expect(grabbed).toEqual({ x: 105, level: 1, mode: 'climb', ladder: 0 });

    const bottom = stepPlayer(terrain, grabbed, { targetX: 0, climb: -1 }, 1);
    expect(bottom).toEqual({ x: 105 - STAND_OFF, level: 0, mode: 'walk', ladder: null });
  });

  it('stands a ladder on the low side, against its wall, when it has an inset', () => {
    const inset = buildTerrain({ ...fiveQuestions, ladderInset: 20 });
    expect(inset.ladders[0]).toEqual({ x: 85, edge: 105, low: 0, high: 1, upperSide: 1 });
    expect(inset.ladders[3]).toEqual({ x: 425, edge: 405, low: 0, high: 1, upperSide: -1 });

    // Stopped at the wall, the player is 20 px from the ladder and can still take it.
    const atWall = stepPlayer(inset, walker(104.5, 0), { targetX: 104.5, climb: 1 }, 0);
    expect(atWall).toEqual({ x: 85, level: 0, mode: 'climb', ladder: 0 });

    // Up, past the wall; down again, at the foot of the ladder.
    const top = stepPlayer(inset, atWall, { targetX: 0, climb: 1 }, 1);
    expect(top).toEqual({ x: 105 + STAND_OFF, level: 1, mode: 'walk', ladder: null });
    const grabbed = stepPlayer(inset, top, { targetX: 0, climb: -1 }, 0);
    const bottom = stepPlayer(inset, grabbed, { targetX: 0, climb: -1 }, 1);
    expect(bottom).toEqual({ x: 85, level: 0, mode: 'walk', ladder: null });
  });

  it('climbs a ladder whose upper side is on the left, both ways', () => {
    const bottom = walker(405 + STAND_OFF, 0);
    const grabbed = stepPlayer(terrain, bottom, { targetX: 0, climb: 1 }, 0);
    expect(grabbed.mode).toBe('climb');
    expect(grabbed.ladder).toBe(3);

    const top = stepPlayer(terrain, grabbed, { targetX: 0, climb: 1 }, 1);
    expect(top).toEqual({ x: 405 - STAND_OFF, level: 1, mode: 'walk', ladder: null });

    const grabbedDown = stepPlayer(terrain, top, { targetX: 0, climb: -1 }, 0);
    expect(grabbedDown).toEqual({ x: 405, level: 1, mode: 'climb', ladder: 3 });

    const backDown = stepPlayer(terrain, grabbedDown, { targetX: 0, climb: -1 }, 1);
    expect(backDown).toEqual({ x: 405 + STAND_OFF, level: 0, mode: 'walk', ladder: null });
  });

  it('does not grab a ladder from the wrong level', () => {
    // Standing at level 1 next to the ladder at 105 (low 0, high 1): going up needs level 0.
    const wrongLevel = stepPlayer(terrain, walker(100, 1), { targetX: 100, climb: 1 }, 1);
    expect(wrongLevel.mode).toBe('walk');
    expect(wrongLevel.ladder).toBeNull();
  });

  it('does not grab a ladder out of reach', () => {
    const outOfReach = stepPlayer(
      terrain,
      walker(105 - LADDER_REACH - 1, 0),
      { targetX: 80, climb: 1 },
      0,
    );
    expect(outOfReach.mode).toBe('walk');
  });

  it('hangs on the ladder when no climb is pressed', () => {
    const grabbed = stepPlayer(terrain, walker(100, 0), { targetX: 100, climb: 1 }, 0);
    const hanging = stepPlayer(terrain, grabbed, { targetX: 0, climb: 0 }, 1);
    expect(hanging).toEqual(grabbed);
  });

  it('falls at the fall speed', () => {
    const falling: PlayerState = { x: 110, level: 2, mode: 'fall', ladder: null };
    const next = stepPlayer(terrain, falling, { targetX: 0, climb: 0 }, 0.1);
    expect(next.level).toBeCloseTo(2 - FALL_SPEED * 0.1);
    expect(next.mode).toBe('fall');
  });

  it('climbs at the climb speed', () => {
    const grabbed = stepPlayer(terrain, walker(100, 0), { targetX: 100, climb: 1 }, 0);
    const next = stepPlayer(terrain, grabbed, { targetX: 0, climb: 1 }, 0.1);
    expect(next.level).toBeCloseTo(CLIMB_SPEED * 0.1);
  });

  it('shows the hint for the ladder in reach, from the level it can be taken', () => {
    expect(ladderPrompt(terrain, walker(100, 0))).toBe('up');
    expect(ladderPrompt(terrain, walker(119, 1))).toBe('down');
    expect(ladderPrompt(terrain, walker(50, 0))).toBeNull();
    expect(ladderPrompt(terrain, walker(100, 1))).toBeNull();
    expect(ladderPrompt(terrain, { x: 105, level: 0, mode: 'climb', ladder: 0 })).toBeNull();
  });
});
