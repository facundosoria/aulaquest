import { describe, expect, it } from 'vitest';

import {
  CourseChallengeCalibration,
  governingOf,
  toChallengeRows,
} from './course-challenges.models';

const item = (over: Partial<CourseChallengeCalibration>): CourseChallengeCalibration => ({
  challenge_id: 'c-1',
  governing: 'INHERITS',
  course_calibration_newer: false,
  copilot_session_active: false,
  ...over,
});

describe('course challenges rows', () => {
  it('takes the name from the server, then from Roadmap, and leaves it empty when nobody has it', () => {
    const rows = toChallengeRows(
      [
        item({ challenge_id: 'a', title: 'Del servidor' }),
        item({ challenge_id: 'b' }),
        item({ challenge_id: 'c', title: null }),
      ],
      new Map([
        ['a', 'De Roadmap'],
        ['b', 'De Roadmap B'],
      ]),
    );
    expect(rows.map(row => [row.challengeId, row.name])).toEqual([
      ['b', 'De Roadmap B'],
      ['a', 'Del servidor'],
      ['c', ''],
    ]);
  });

  it('orders the named challenges alphabetically and the unnamed ones last', () => {
    const rows = toChallengeRows(
      [item({ challenge_id: 'x' }), item({ challenge_id: 'z' }), item({ challenge_id: 'y' })],
      new Map([
        ['z', 'Árbol'],
        ['y', 'Banco'],
      ]),
    );
    expect(rows.map(row => row.challengeId)).toEqual(['z', 'y', 'x']);
  });

  it('carries what governs each challenge, the newer course rubric and the open session', () => {
    const [row] = toChallengeRows(
      [
        item({
          governing: 'FROZEN',
          course_calibration_newer: true,
          copilot_session_active: true,
        }),
      ],
      new Map(),
    );
    expect(row).toMatchObject({
      governing: 'FROZEN',
      courseCalibrationNewer: true,
      sessionActive: true,
    });
  });

  it('carries the moment of the freeze only for a frozen challenge with a readable date', () => {
    const at = '2026-10-20T14:30:00Z';
    const rows = toChallengeRows(
      [
        item({ challenge_id: 'a', governing: 'FROZEN', frozen_at: at }),
        item({ challenge_id: 'b', governing: 'FROZEN', frozen_at: null }),
        item({ challenge_id: 'c', governing: 'FROZEN', frozen_at: 'no es una fecha' }),
        item({ challenge_id: 'd', governing: 'OWN', frozen_at: at }),
        item({ challenge_id: 'e', governing: 'FROZEN' }),
      ],
      new Map(),
    );
    expect(rows.map(row => [row.challengeId, row.frozenAt])).toEqual([
      ['a', at],
      ['b', null],
      ['c', null],
      ['d', null],
      ['e', null],
    ]);
  });

  it('reads a governing it does not know as inheriting', () => {
    expect(governingOf('SOMETHING_NEW')).toBe('INHERITS');
    expect(governingOf('OWN')).toBe('OWN');
    expect(governingOf('FROZEN')).toBe('FROZEN');
  });
});
