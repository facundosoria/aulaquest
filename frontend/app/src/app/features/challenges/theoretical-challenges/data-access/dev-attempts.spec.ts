import { expect, vi } from 'vitest';

import { ANSWERABLE_TYPES } from '../ui/theory-question-answer/theory-question-answer.models';
import { stationOf } from '../ui/arcade-walkway/walkway-stations';
import {
  DEV_ARCADE_ATTEMPT_ID,
  DEV_ATTEMPT_ID,
  DEV_CASTLE_ATTEMPT_ID,
  DEV_CEMETERY_ATTEMPT_ID,
  DEV_CLIFFS_ATTEMPT_ID,
  DEV_CYBERPUNK_ATTEMPT_ID,
  DEV_BRIDGE_ATTEMPT_ID,
  DEV_DOORS_ATTEMPT_ID,
  DEV_JAPAN_ATTEMPT_ID,
  DEV_LAVA_ATTEMPT_ID,
  DEV_MACHINES_ATTEMPT_ID,
  DEV_MATCH_ATTEMPT_ID,
  DEV_ORDER_ATTEMPT_ID,
  DEV_PIRATE_ISLAND_ATTEMPT_ID,
  DEV_PIRATE_STRESS_ATTEMPT_ID,
  DEV_PYRAMIDS_ATTEMPT_ID,
  DEV_SNOW_ATTEMPT_ID,
  DEV_SPACE_ATTEMPT_ID,
  DEV_TYPES_ATTEMPT_ID,
  DEV_ZOMBIE_ATTEMPT_ID,
  isDevAttempt,
  DEV_ATTEMPT_LINKS,
  DEV_GATE,
  loadDevAttempts,
  loadedDevAttempts,
} from './dev-attempts';
import { devContent, devScore, devWorld, gradeDevAttempt, DEV_QUIZ_IDS } from './dev-attempts.data';

describe('dev attempts', () => {
  it('provides the same untimed stress quiz in every supported world', () => {
    const worlds = {
      meadow: 'MEADOW',
      desert: 'DESERT',
      snow: 'SNOW',
      lava: 'LAVA',
      space: 'SPACE',
      zombie: 'ZOMBIE',
      cyberpunk: 'CYBERPUNK',
      cemetery: 'CEMETERY',
      japan: 'JAPAN',
      pirate: 'PIRATE_ISLAND',
    };
    for (const [slug, world] of Object.entries(worlds)) {
      const id = `dev-arcade-${slug}-stress`;
      expect(isDevAttempt(id)).toBe(true);
      expect(devWorld(id)).toBe(world);
      const content = devContent(id);
      expect(content.closesAt).toBeNull();
      expect(content.presentationMode).toBe('ARCADE');
      expect(content.questions).toEqual(devContent(DEV_PIRATE_STRESS_ATTEMPT_ID).questions);
      expect(content.questions).toHaveLength(16);
      expect(gradeDevAttempt(id, {}).status).toBe('NO_ANSWERS');
    }
  });

  it('reuses every stress case in an untimed meadow attempt without changing the pirate demo', () => {
    const id = 'dev-arcade-meadow-stress';
    expect(isDevAttempt(id)).toBe(true);
    expect(devWorld(id)).toBe('MEADOW');
    const content = devContent(id);
    expect(content.closesAt).toBeNull();
    expect(content.presentationMode).toBe('ARCADE');
    expect(content.questions).toEqual(devContent(DEV_PIRATE_STRESS_ATTEMPT_ID).questions);
    expect(content.questions).toHaveLength(16);
    expect(devWorld(DEV_PIRATE_STRESS_ATTEMPT_ID)).toBe('PIRATE_ISLAND');
  });

  it('keeps the visual stress attempt untimed without removing ordinary demo deadlines', () => {
    expect(devContent(DEV_PIRATE_STRESS_ATTEMPT_ID).closesAt).toBeNull();
    expect(devContent(DEV_PIRATE_ISLAND_ATTEMPT_ID).closesAt).toEqual(expect.any(String));
  });

  it('covers every supported answer type with isolated long-content pirate fixtures', () => {
    const content = devContent(DEV_PIRATE_STRESS_ATTEMPT_ID);
    const long = content.questions.slice(2);
    expect([...new Set(long.map(question => question.type))].sort()).toEqual(
      [...ANSWERABLE_TYPES].sort(),
    );
    expect(long.every(question => question.statement.length > 2000)).toBe(true);
    expect(new Set(content.questions.map(question => question.itemVersionId)).size).toBe(
      content.questions.length,
    );
    expect(devWorld(DEV_PIRATE_STRESS_ATTEMPT_ID)).toBe('PIRATE_ISLAND');
    expect(JSON.stringify(content)).not.toContain('"key"');
    expect(devContent(DEV_PIRATE_ISLAND_ATTEMPT_ID).questions).toHaveLength(5);
  });

  afterEach(() => vi.restoreAllMocks());

  it('keeps the list of ids of the gate and the quizzes of the data in step', () => {
    expect([...DEV_QUIZ_IDS].sort()).toEqual(DEV_ATTEMPT_LINKS.map(link => link.id).sort());
  });

  it('opens no test attempt outside of development mode, so the key cannot be reached (PR #408)', async () => {
    vi.spyOn(DEV_GATE, 'isOpen').mockReturnValue(false);

    for (const link of DEV_ATTEMPT_LINKS) {
      expect(isDevAttempt(link.id)).toBe(false);
    }
    expect(loadedDevAttempts()).toBeNull();
    await expect(loadDevAttempts()).rejects.toThrow('development mode');
  });

  it('loads the quizzes in development mode', async () => {
    const data = await loadDevAttempts();

    expect(loadedDevAttempts()).toBe(data);
    expect(data.devContent(DEV_ATTEMPT_ID).contentId).toBe('dev-content');
  });

  it('knows its test attempts and nothing else', () => {
    expect(isDevAttempt(DEV_ATTEMPT_ID)).toBe(true);
    expect(isDevAttempt(DEV_ARCADE_ATTEMPT_ID)).toBe(true);
    expect(isDevAttempt(DEV_CASTLE_ATTEMPT_ID)).toBe(true);
    expect(isDevAttempt('3f0c8d4e-0000-0000-0000-000000000000')).toBe(false);
  });

  it('puts each arcade quiz in a roadmap world, and never sends the key', () => {
    expect(devContent(DEV_ATTEMPT_ID).presentationMode).toBe('CLASSIC');
    expect(devWorld(DEV_ATTEMPT_ID)).toBeNull();
    expect(devWorld(DEV_ARCADE_ATTEMPT_ID)).toBe('MEADOW');
    expect(devWorld(DEV_CASTLE_ATTEMPT_ID)).toBe('MEADOW');
    expect(devWorld(DEV_CYBERPUNK_ATTEMPT_ID)).toBe('CYBERPUNK');
    expect(devWorld(DEV_CLIFFS_ATTEMPT_ID)).toBe('MEADOW');
    expect(devWorld(DEV_CEMETERY_ATTEMPT_ID)).toBe('CEMETERY');
    expect(devWorld(DEV_SNOW_ATTEMPT_ID)).toBe('SNOW');
    expect(devWorld(DEV_LAVA_ATTEMPT_ID)).toBe('LAVA');
    expect(devWorld(DEV_SPACE_ATTEMPT_ID)).toBe('SPACE');
    expect(devWorld(DEV_PIRATE_ISLAND_ATTEMPT_ID)).toBe('PIRATE_ISLAND');
    expect(devWorld(DEV_JAPAN_ATTEMPT_ID)).toBe('JAPAN');
    expect(devWorld(DEV_ZOMBIE_ATTEMPT_ID)).toBe('ZOMBIE');
    expect(devWorld(DEV_PYRAMIDS_ATTEMPT_ID)).toBe('DESERT');
    expect(devWorld(DEV_DOORS_ATTEMPT_ID)).toBe('MEADOW');
    expect(devWorld(DEV_BRIDGE_ATTEMPT_ID)).toBe('MEADOW');
    expect(devWorld(DEV_ORDER_ATTEMPT_ID)).toBe('CYBERPUNK');
    expect(devWorld(DEV_MATCH_ATTEMPT_ID)).toBe('JAPAN');
    expect(JSON.stringify(devContent(DEV_CASTLE_ATTEMPT_ID))).not.toContain('key');
  });

  it('adds up to 100 points in every quiz', () => {
    for (const id of [
      DEV_ATTEMPT_ID,
      DEV_ARCADE_ATTEMPT_ID,
      DEV_CEMETERY_ATTEMPT_ID,
      DEV_CYBERPUNK_ATTEMPT_ID,
      DEV_CLIFFS_ATTEMPT_ID,
      DEV_CEMETERY_ATTEMPT_ID,
      DEV_SNOW_ATTEMPT_ID,
      DEV_LAVA_ATTEMPT_ID,
      DEV_SPACE_ATTEMPT_ID,
      DEV_PIRATE_ISLAND_ATTEMPT_ID,
      DEV_PIRATE_STRESS_ATTEMPT_ID,
      DEV_JAPAN_ATTEMPT_ID,
      DEV_ZOMBIE_ATTEMPT_ID,
      DEV_PYRAMIDS_ATTEMPT_ID,
      DEV_DOORS_ATTEMPT_ID,
      DEV_BRIDGE_ATTEMPT_ID,
      DEV_ORDER_ATTEMPT_ID,
      DEV_MATCH_ATTEMPT_ID,
    ]) {
      const total = devContent(id).questions.reduce((sum, question) => sum + question.points, 0);
      expect(total).toBe(100);
    }
  });

  it('walks the pirate island quiz through every mechanic, in order, for 100 points', () => {
    const questions = devContent(DEV_PIRATE_ISLAND_ATTEMPT_ID).questions;

    expect(questions.map(question => stationOf(question)?.mechanic)).toEqual([
      'DOORS',
      'BRIDGE',
      'SCROLLS',
      'DELIVERY',
      'DOORS',
    ]);
    expect(questions.reduce((sum, question) => sum + question.points, 0)).toBe(100);
  });

  describe('scores each kind of answer', () => {
    it('one option', () => {
      expect(devScore({ kind: 'single', index: 1 }, { selectedIndex: 1 })).toBe(1);
      expect(devScore({ kind: 'single', index: 1 }, { selectedIndex: 0 })).toBe(0);
    });

    it('several options, where a wrong one takes a right one away', () => {
      const key = { kind: 'multiple', indexes: [0, 2, 3] } as const;
      expect(devScore(key, { selectedIndexes: [0, 2, 3] })).toBe(1);
      expect(devScore(key, { selectedIndexes: [0, 2] })).toBeCloseTo(2 / 3);
      expect(devScore(key, { selectedIndexes: [0, 1] })).toBe(0);
    });

    it('true or false and numbers', () => {
      expect(devScore({ kind: 'value', value: true }, { value: true })).toBe(1);
      expect(devScore({ kind: 'value', value: 8 }, { value: 8 })).toBe(1);
      expect(devScore({ kind: 'value', value: 8 }, { value: 7 })).toBe(0);
    });

    it('short text, ignoring case and spaces', () => {
      expect(devScore({ kind: 'text', answers: ['sql'] }, { answer: '  SQL ' })).toBe(1);
      expect(devScore({ kind: 'text', answers: ['sql'] }, { answer: 'nosql' })).toBe(0);
    });

    it('an order, all or nothing', () => {
      const key = { kind: 'order', order: ['a', 'b', 'c'] } as const;
      expect(devScore(key, { order: ['a', 'b', 'c'] })).toBe(1);
      expect(devScore(key, { order: ['b', 'a', 'c'] })).toBe(0);
    });

    it('pairs and gaps, one part at a time', () => {
      const pairs = { kind: 'pairs', pairs: { A: '1', B: '2' } } as const;
      expect(
        devScore(pairs, {
          pairs: [
            { left: 'A', right: '1' },
            { left: 'B', right: '1' },
          ],
        }),
      ).toBe(0.5);
      expect(devScore({ kind: 'gaps', indexes: [1, 0] }, { selectedIndexes: [1, 2] })).toBe(0.5);
    });

    it('an answer of another shape, as wrong', () => {
      expect(devScore({ kind: 'single', index: 1 }, 'B')).toBe(0);
      expect(devScore({ kind: 'pairs', pairs: { A: '1' } }, undefined)).toBe(0);
    });
  });

  it('grades the whole castle quiz over 100', () => {
    const result = gradeDevAttempt(
      DEV_CASTLE_ATTEMPT_ID,
      {
        201: { selectedIndexes: [0, 2, 3] },
        202: {
          pairs: [
            { left: 'WHERE', right: 'Filtra filas' },
            { left: 'GROUP BY', right: 'Agrupa filas' },
            { left: 'ORDER BY', right: 'Ordena el resultado' },
          ],
        },
        203: { answer: 'SQL' },
        204: { selectedIndex: 1 },
        205: { value: false },
      },
      new Date('2026-10-04T12:00:00Z'),
    );

    expect(result.status).toBe('GRADED');
    expect(result.grade).toBe(80);
    expect(result.submittedAt).toBe('2026-10-04T12:00:00.000Z');
    expect(result.items.find(item => item.itemVersionId === 205)?.pointsObtained).toBe(0);
  });

  it('leaves a quiz with an open answer pending of a professor, without a grade', () => {
    const result = gradeDevAttempt(DEV_MACHINES_ATTEMPT_ID, {
      701: { value: 12.5 },
      703: { answer: 'Sirve de base para otras clases.' },
    });

    expect(result.status).toBe('UNDER_REVIEW');
    expect(result.correction).toBe('DEFERRED');
    expect(result.grade).toBeNull();
    expect(result.items.find(item => item.itemVersionId === 701)?.pointsObtained).toBe(25);
    expect(result.items.find(item => item.itemVersionId === 703)?.pointsObtained).toBeNull();
  });

  it('closes a quiz without answers with no grade', () => {
    const result = gradeDevAttempt(DEV_ARCADE_ATTEMPT_ID, {});

    expect(result.status).toBe('NO_ANSWERS');
    expect(result.grade).toBeNull();
    expect(result.items).toEqual([]);
  });

  describe('calculated questions (HU38)', () => {
    it('is a test attempt of the calculated and the cloze questions, 100 points in all', () => {
      expect(isDevAttempt(DEV_TYPES_ATTEMPT_ID)).toBe(true);
      const { questions } = devContent(DEV_TYPES_ATTEMPT_ID);

      expect(questions.map(question => question.type)).toEqual([
        'CALCULATED',
        'CALCULATED_SIMPLE',
        'CALCULATED_MULTIPLE_CHOICE',
        'CLOZE',
        'CLOZE',
      ]);
      expect(questions.slice(0, 3).map(question => question.payload)).toEqual([
        { values: { b: 7, h: 3 } },
        { values: { x: 4 } },
        { values: { b: 7 }, options: [9, 12, 14, 16] },
      ]);
      expect(questions.reduce((sum, question) => sum + question.points, 0)).toBe(100);
    });

    it('grades a calculated number as right within its tolerance only', () => {
      const key = { kind: 'near', value: 21, tolerance: 0.5 } as const;

      expect(devScore(key, { value: 21.4 })).toBe(1);
      expect(devScore(key, { value: 22 })).toBe(0);
      expect(devScore(key, { value: '21' })).toBe(0);
      expect(devScore(key, undefined)).toBe(0);
    });

    it('grades the whole quiz over 100, with one calculated answer wrong and two blanks wrong', () => {
      const result = gradeDevAttempt(
        DEV_TYPES_ATTEMPT_ID,
        {
          801: { value: 21 },
          802: { value: 15 },
          803: { selectedIndex: 2 },
          804: {
            blanks: [
              { index: 0, response: { selectedIndex: 0 } },
              { index: 1, response: { answer: 'Gosling' } },
            ],
          },
          805: {
            blanks: [
              { index: 0, response: { value: true } },
              { index: 1, response: { value: 1996 } },
            ],
          },
        },
        new Date('2026-10-09T10:00:00Z'),
      );

      expect(result.status).toBe('GRADED');
      expect(result.grade).toBe(60);
    });
  });

  describe('cloze questions (HU40)', () => {
    const JAVA = 804;
    const LICENSE = 805;

    const pointsOf = (
      answers: Record<number, unknown>,
      itemVersionId: number,
    ): number | null | undefined =>
      gradeDevAttempt(DEV_TYPES_ATTEMPT_ID, answers).items.find(
        item => item.itemVersionId === itemVersionId,
      )?.pointsObtained;

    it('gives the whole question when every blank is right, and the points of a blank when it is wrong', () => {
      const bothRight = {
        blanks: [
          { index: 0, response: { selectedIndex: 0 } },
          { index: 1, response: { answer: 'James Gosling' } },
        ],
      };
      const firstWrong = {
        blanks: [
          { index: 0, response: { selectedIndex: 1 } },
          { index: 1, response: { answer: 'James Gosling' } },
        ],
      };

      expect(pointsOf({ [JAVA]: bothRight }, JAVA)).toBe(20);
      expect(pointsOf({ [JAVA]: firstWrong }, JAVA)).toBe(10);
    });

    it('compares a short answer without case and without the spaces at its ends', () => {
      const answer = {
        blanks: [
          { index: 0, response: { selectedIndex: 0 } },
          { index: 1, response: { answer: '  JAMES gosling ' } },
        ],
      };

      expect(pointsOf({ [JAVA]: answer }, JAVA)).toBe(20);
    });

    it('grades a true or false blank and a numeric blank, the numeric one with no tolerance', () => {
      const pointsFor = (blanks: unknown[]): number | null | undefined =>
        pointsOf({ [LICENSE]: { blanks } }, LICENSE);

      expect(
        pointsFor([
          { index: 0, response: { value: true } },
          { index: 1, response: { value: 1995 } },
        ]),
      ).toBe(20);
      expect(
        pointsFor([
          { index: 0, response: { value: false } },
          { index: 1, response: { value: 1995 } },
        ]),
      ).toBe(10);
      expect(
        pointsFor([
          { index: 0, response: { value: true } },
          { index: 1, response: { value: 1994 } },
        ]),
      ).toBe(10);
      expect(
        pointsFor([
          { index: 0, response: { value: true } },
          { index: 1, response: { value: '1995' } },
        ]),
      ).toBe(10);
    });

    it('counts a blank that is not in the answer as wrong', () => {
      expect(
        pointsOf({ [LICENSE]: { blanks: [{ index: 0, response: { value: true } }] } }, LICENSE),
      ).toBe(10);
    });
  });
});
