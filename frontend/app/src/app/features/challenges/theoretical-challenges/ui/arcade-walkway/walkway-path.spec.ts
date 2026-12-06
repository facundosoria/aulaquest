import {
  gapOfSpot,
  HOLE_SPAN,
  lastStopX,
  maxWalkX,
  nearbyCharacter,
  nearbySpotAt,
  nextWalkTarget,
  npcXAt,
  pendingQuestions,
  spanOfSpot,
  spotOffsetsOf,
  spotXAt,
  START_X,
  TALK_RANGE,
  walkwaySlots,
  WalkLayout,
  WORLD_TAIL,
  worldWidthFor,
} from './walkway-path';
import { Spot } from './walkway-stations';

describe('walkway path', () => {
  /** The layout of a walkway with the given spots per question, and a spacing of 420 and a gap of 130. */
  const layoutOf = (spotCounts: number[]): WalkLayout => ({
    slots: walkwaySlots(420, 130, spotCounts),
    spotGap: 130,
    spotCounts,
  });

  const atAnyLevel = (): boolean => true;

  describe('walkwaySlots', () => {
    it('puts the first character one spacing after the start, and the door one spacing after the last', () => {
      expect(walkwaySlots(420, 130, [0, 0])).toEqual([
        START_X + 420,
        START_X + 840,
        START_X + 1260,
      ]);
    });

    it('moves each character by the room one spot takes', () => {
      expect(walkwaySlots(420, 130, [1, 0])).toEqual([580, 1130, 1550]);
    });

    it('adds the room of every spot of each question', () => {
      expect(walkwaySlots(420, 130, [2, 3])).toEqual([580, 1260, 2070]);
    });
  });

  describe('npcXAt and spotXAt', () => {
    it('gives the position of a character, and of each spot one spot gap further', () => {
      const layout = layoutOf([2]);
      expect(npcXAt(layout, 0)).toBe(580);
      expect(spotXAt(layout, 0, 0)).toBe(710);
      expect(spotXAt(layout, 0, 1)).toBe(840);
    });
  });

  describe('spots of different width', () => {
    it('keeps ordinary spots one spot gap apart', () => {
      expect(spotOffsetsOf([1, 1, 1], 130)).toEqual([130, 260, 390]);
    });

    it('leaves floor around a wide spot, so the next plank lies past the end of its bridge', () => {
      const offsets = spotOffsetsOf([1, 1, HOLE_SPAN, 1, HOLE_SPAN], 100);

      expect(offsets).toEqual([100, 200, 375, 550, 725]);
      // The bridge of the first hole ends 125 px after its centre, before the next plank at 175.
      expect(offsets[3] - offsets[2]).toBeGreaterThan((HOLE_SPAN * 100) / 2);
    });

    it('puts each spot at its own offset, and the next character past the last one', () => {
      const spotOffsets = [spotOffsetsOf([1, HOLE_SPAN], 130), []];
      const layout: WalkLayout = {
        slots: walkwaySlots(420, 130, [2, 0], spotOffsets),
        spotGap: 130,
        spotCounts: [2, 0],
        spotOffsets,
      };

      expect(spotXAt(layout, 0, 1)).toBe(npcXAt(layout, 0) + 130 + 227.5);
      expect(npcXAt(layout, 1)).toBe(npcXAt(layout, 0) + 420 + 357.5);
    });

    it('is the same walkway as before when every spot is ordinary', () => {
      const spotOffsets = [spotOffsetsOf([1, 1], 130), spotOffsetsOf([1, 1, 1], 130)];

      expect(walkwaySlots(420, 130, [2, 3], spotOffsets)).toEqual(walkwaySlots(420, 130, [2, 3]));
    });

    it('keeps a plank span fixed when its answer is very long', () => {
      const short = spanOfSpot({ kind: 'plank', gap: 0, option: 0, label: '404' });
      const long = spanOfSpot({
        kind: 'plank',
        gap: 0,
        option: 0,
        label: 'long answer '.repeat(1000),
      });
      expect(short).toBe(1);
      expect(long).toBe(short);
      expect(spotOffsetsOf([short, short, HOLE_SPAN], 130)).toEqual(
        spotOffsetsOf([long, long, HOLE_SPAN], 130),
      );
    });

    it('widens only the holes', () => {
      expect(spanOfSpot({ kind: 'hole', gap: 0 })).toBe(HOLE_SPAN);
      expect(spanOfSpot({ kind: 'plank', gap: 0, option: 0, label: 'a' })).toBe(1);
      expect(spanOfSpot({ kind: 'altar' })).toBe(1);
    });
  });

  describe('worldWidthFor', () => {
    it('adds the empty tail after the door', () => {
      expect(worldWidthFor(1420)).toBe(1420 + WORLD_TAIL);
    });
  });

  describe('lastStopX', () => {
    it('is the character itself when the question has no spots', () => {
      expect(lastStopX(layoutOf([0, 2]), 0)).toBe(580);
    });

    it('is the last spot when the question has spots', () => {
      const layout = layoutOf([0, 2]);
      expect(lastStopX(layout, 1)).toBe(spotXAt(layout, 1, 1));
    });
  });

  describe('pendingQuestions', () => {
    it('lists the questions not visited yet, in order', () => {
      expect(pendingQuestions(4, new Set([1]))).toEqual([0, 2, 3]);
    });

    it('lists every question when none is visited', () => {
      expect(pendingQuestions(2, new Set())).toEqual([0, 1]);
    });
  });

  describe('maxWalkX', () => {
    const layout = layoutOf([0, 2]);
    const worldWidth = worldWidthFor(1550);

    it('lets a FREE player reach the end of the world, pending or not', () => {
      expect(maxWalkX(layout, 'FREE', [0, 1], worldWidth)).toBe(worldWidth - WORLD_TAIL / 2);
    });

    it('stops a FORWARD_ONLY player at the last spot of the first pending question', () => {
      expect(maxWalkX(layout, 'FORWARD_ONLY', [1], worldWidth)).toBe(lastStopX(layout, 1));
    });

    it('stops a FORWARD_ONLY player at the first pending character, not at the one after', () => {
      expect(maxWalkX(layout, 'FORWARD_ONLY', [0, 1], worldWidth)).toBe(580);
    });

    it('lets a FORWARD_ONLY player reach the end of the world when every question is visited', () => {
      expect(maxWalkX(layout, 'FORWARD_ONLY', [], worldWidth)).toBe(worldWidth - WORLD_TAIL / 2);
    });
  });

  describe('nearbyCharacter', () => {
    const layout = layoutOf([0, 0]);
    // Characters at 580 and 1000, the door at 1420.

    it('reports a character within the talk range, inclusive', () => {
      expect(nearbyCharacter(layout, 580 + TALK_RANGE, true, atAnyLevel)).toBe(0);
    });

    it('reports nothing just outside the talk range', () => {
      expect(nearbyCharacter(layout, 580 + TALK_RANGE + 1, true, atAnyLevel)).toBeNull();
    });

    it('reports the door when the player is in reach of it', () => {
      expect(nearbyCharacter(layout, 1420, true, atAnyLevel)).toBe('door');
    });

    it('reports nothing in the air', () => {
      expect(nearbyCharacter(layout, 580, false, atAnyLevel)).toBeNull();
    });

    it('reports nothing on another level', () => {
      expect(nearbyCharacter(layout, 580, true, () => false)).toBeNull();
    });
  });

  describe('nearbySpotAt', () => {
    // One question with two spots: the character at 580 and its spots at 710 and 840.
    const layout = layoutOf([2]);

    it('reports the spot in reach, the nearest one when two are close', () => {
      expect(nearbySpotAt(layout, 720, true, atAnyLevel)).toEqual({ question: 0, spot: 0 });
      expect(nearbySpotAt(layout, 800, true, atAnyLevel)).toEqual({ question: 0, spot: 1 });
    });

    it('reports nothing when no spot is within half a spot gap', () => {
      expect(nearbySpotAt(layout, 600, true, atAnyLevel)).toBeNull();
    });

    it('reports nothing in the air or on another level', () => {
      expect(nearbySpotAt(layout, 720, false, atAnyLevel)).toBeNull();
      expect(nearbySpotAt(layout, 720, true, () => false)).toBeNull();
    });
  });

  describe('gapOfSpot', () => {
    it('gives the gap of a plank or a hole', () => {
      const plank: Spot = { kind: 'plank', gap: 2, option: 0, label: 'y' };
      const hole: Spot = { kind: 'hole', gap: 1 };
      expect(gapOfSpot(plank)).toBe(2);
      expect(gapOfSpot(hole)).toBe(1);
    });

    it('gives nothing for a door, or when no spot is stood at', () => {
      const door: Spot = { kind: 'door', letter: 'V', label: 'Verdadero', response: {} };
      expect(gapOfSpot(door)).toBeNull();
      expect(gapOfSpot(null)).toBeNull();
      expect(gapOfSpot(undefined)).toBeNull();
    });
  });

  describe('nextWalkTarget', () => {
    // Characters at 580, 1000, 1420 and the door at 1840.
    const layout = layoutOf([0, 0, 0]);

    it('goes to the first pending character ahead of the player', () => {
      expect(nextWalkTarget([0, 1, 2], layout, 500, 'FREE')).toBe(0);
    });

    it('skips the characters already visited', () => {
      expect(nextWalkTarget([1, 2], layout, 500, 'FREE')).toBe(1);
    });

    it('counts a character as ahead only beyond half a talk range from the player', () => {
      expect(nextWalkTarget([0, 1], layout, 580 - TALK_RANGE / 2 - 1, 'FREE')).toBe(0);
      expect(nextWalkTarget([0, 1], layout, 580 - TALK_RANGE / 2, 'FREE')).toBe(1);
    });

    it('goes back to the first pending character in FREE when none is ahead', () => {
      expect(nextWalkTarget([0], layout, 1000, 'FREE')).toBe(0);
    });

    it('goes to the door in FORWARD_ONLY when no pending character is ahead', () => {
      expect(nextWalkTarget([0], layout, 1000, 'FORWARD_ONLY')).toBe('door');
    });

    it('goes to the door when every character is visited', () => {
      expect(nextWalkTarget([], layout, 500, 'FREE')).toBe('door');
    });
  });
});
