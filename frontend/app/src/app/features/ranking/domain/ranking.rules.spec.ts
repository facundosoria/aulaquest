import { describe, expect, it } from 'vitest';
import { defaultAvatar } from '../../roadmap/data-access/avatar/avatar.models';
import { RankingRow } from '../data-access/ranking.models';
import {
  activeCutoffs,
  coursePlacement,
  censorRow,
  inRiskRegularity,
  isCandidatePromotion,
  positionGap,
  promotionChecklist,
  rankBy,
  rankGroups,
} from './ranking.rules';

function row(over: Partial<RankingRow>): RankingRow {
  return {
    studentId: 'x',
    position: 0,
    name: 'N',
    lastName: 'A',
    fileNumber: '0',
    avatar: defaultAvatar('unspecified'),
    xpTotal: 1000,
    levelProgressPct: null,
    nodeLevel: 5,
    percentile: 0,
    zone: 'none',
    badges: 0,
    lives: 3,
    coins: 0,
    lostLives: 0,
    completedExercises: 0,
    mandatoryPassedPct: 100,
    ...over,
  };
}

describe('zone cutoffs (RF-RNK-09)', () => {
  it('the cutoffs are activated only with 10 or more enrolled', () => {
    expect(activeCutoffs(9)).toBe(false);
    expect(activeCutoffs(10)).toBe(true);
  });
});

describe('promotion candidate / regularity risk', () => {
  it('candidate = P90 + 0 lost lives + 100% mandatory (RF-RNK-05)', () => {
    expect(isCandidatePromotion(row({ zone: 'p90', lostLives: 0, mandatoryPassedPct: 100 }))).toBe(
      true,
    );
    expect(isCandidatePromotion(row({ zone: 'p90', lostLives: 1, mandatoryPassedPct: 100 }))).toBe(
      false,
    );
    // Without the historical lives count, eligibility cannot be confirmed.
    expect(
      isCandidatePromotion(row({ zone: 'p90', lostLives: null, mandatoryPassedPct: 100 })),
    ).toBe(false);
    expect(isCandidatePromotion(row({ zone: 'none', lostLives: 0, mandatoryPassedPct: 100 }))).toBe(
      false,
    );
  });

  it('risk = P10 + unfinished mandatory items (RF-RNK-06)', () => {
    expect(inRiskRegularity(row({ zone: 'p10', mandatoryPassedPct: 70 }))).toBe(true);
    expect(inRiskRegularity(row({ zone: 'p10', mandatoryPassedPct: 100 }))).toBe(false);
    expect(inRiskRegularity(row({ zone: 'none', mandatoryPassedPct: 40 }))).toBe(false);
  });

  it('keeps P10 by place without mandatory challenges while the risk threshold is positive', () => {
    const last = row({ zone: 'p10', mandatoryPassedPct: 100, mandatoryTotal: 0 });
    expect(inRiskRegularity(last)).toBe(true);
    expect(inRiskRegularity(last, { maxLostLives: 0, promotionPct: 100, riskPct: 0 })).toBe(false);
    expect(inRiskRegularity({ ...last, rankingState: 'none' })).toBe(false);
  });
});

describe('positionGap (XP to the position above)', () => {
  const rows = [
    { position: 1, xpTotal: 900 },
    { position: 2, xpTotal: 700 },
    { position: 3, xpTotal: 700 },
  ];

  it('says the first place has nobody above', () => {
    expect(positionGap(rows[0], rows)).toEqual({ kind: 'top' });
  });

  it('gives the XP missing to reach the position above', () => {
    expect(positionGap(rows[1], rows)).toEqual({ kind: 'behind', position: 1, xp: 200 });
  });

  it('marks a tie on XP with the position above', () => {
    expect(positionGap(rows[2], rows)).toEqual({ kind: 'tied', position: 2 });
  });

  it('does not claim an XP tie when requirements put a lower-XP student above', () => {
    const ranked = [
      { position: 1, xpTotal: 500 },
      { position: 2, xpTotal: 1000 },
    ];
    expect(positionGap(ranked[1], ranked)).toBeNull();
  });

  it('measures against the closest place shown above in a trimmed list', () => {
    // A student's list: 1, 2, 3 … 10 … 41.
    const trimmed = [...rows, { position: 10, xpTotal: 500 }, { position: 41, xpTotal: 120 }];
    expect(positionGap({ position: 41, xpTotal: 120 }, trimmed)).toEqual({
      kind: 'behind',
      position: 10,
      xp: 380,
    });
  });

  it('returns null when no row above is in the list', () => {
    expect(positionGap({ position: 5, xpTotal: 10 }, [{ position: 7, xpTotal: 5 }])).toBeNull();
  });

  describe('in SCORE mode (T-45.11)', () => {
    const scoreRows = [
      { position: 1, xpTotal: 100, avgScore: 95.0 },
      { position: 2, xpTotal: 500, avgScore: 90.5 },
      { position: 3, xpTotal: 200, avgScore: 90.5 },
      { position: 4, xpTotal: 900, avgScore: null },
      { position: 5, xpTotal: 800, avgScore: null },
    ];

    it('gives top for position 1', () => {
      expect(positionGap(scoreRows[0], scoreRows, 'SCORE')).toEqual({ kind: 'top' });
    });

    it('gives score difference to position above', () => {
      expect(positionGap(scoreRows[1], scoreRows, 'SCORE')).toEqual({
        kind: 'behind',
        position: 1,
        score: 4.5,
      });
    });

    it('detects tie on score with position above', () => {
      expect(positionGap(scoreRows[2], scoreRows, 'SCORE')).toEqual({
        kind: 'tied',
        position: 2,
      });
    });

    it('shows score difference when row has null score and position above has a score', () => {
      expect(positionGap(scoreRows[3], scoreRows, 'SCORE')).toEqual({
        kind: 'behind',
        position: 3,
        score: 90.5,
      });
    });

    it('detects tie when both row and position above have null score', () => {
      expect(positionGap(scoreRows[4], scoreRows, 'SCORE')).toEqual({
        kind: 'tied',
        position: 4,
      });
    });
  });
});

describe('promotionChecklist (RF-RNK-05 one condition at a time)', () => {
  it('meets every condition of a promotion candidate', () => {
    expect(promotionChecklist({ zone: 'p90', lostLives: 0, mandatoryPassedPct: 100 }, 24)).toEqual({
      zone: 'ok',
      lostLives: 'ok',
      mandatory: 'ok',
    });
  });

  it('shows what is missing', () => {
    expect(promotionChecklist({ zone: 'none', lostLives: 2, mandatoryPassedPct: 80 }, 24)).toEqual({
      zone: 'pending',
      // A lost life cannot be won back: that condition is lost for good, not pending.
      lostLives: 'failed',
      mandatory: 'pending',
    });
  });

  it('leaves the zone unknown while the cohort has fewer than 10 enrolled', () => {
    expect(
      promotionChecklist({ zone: 'none', lostLives: 0, mandatoryPassedPct: 100 }, 7).zone,
    ).toBe('unknown');
  });

  it('leaves lost lives unknown when the source did not bring them', () => {
    expect(
      promotionChecklist({ zone: 'p90', lostLives: null, mandatoryPassedPct: 100 }, 24).lostLives,
    ).toBe('unknown');
  });

  it('does not claim all mandatory challenges passed when none exist yet', () => {
    expect(
      promotionChecklist(
        { zone: 'none', lostLives: 0, mandatoryPassedPct: 100, mandatoryTotal: 0 },
        12,
      ).mandatory,
    ).toBe('unknown');
  });
});

describe('rankBy (RF-RNK-11 cascade in another order)', () => {
  const r = (over: Partial<RankingRow>): RankingRow => row({ xpTotal: 0, ...over });

  it('places by XP and breaks a tie with the cascade, saying which criterion did it', () => {
    const places = rankBy(
      [
        r({ xpTotal: 100, badges: 1 }),
        r({ xpTotal: 300 }),
        r({ xpTotal: 100, badges: 3 }),
        r({ xpTotal: 100, badges: 3, lostLives: 2 }),
      ],
      'XP',
    );

    expect(places.map(p => [p.index, p.position, p.tiebreak])).toEqual([
      [1, 1, null],
      [2, 2, 'lostLives'],
      // Same badges as the row above: the lost lives settle it.
      [3, 3, 'lostLives'],
      [0, 4, 'badges'],
    ]);
  });

  it('leaves lost lives out of a tie where someone has no value, as the backend does', () => {
    const places = rankBy(
      [
        r({ xpTotal: 100, lostLives: 1, completedExercises: 5 }),
        r({ xpTotal: 100, lostLives: null, completedExercises: 2 }),
        r({ xpTotal: 100, lostLives: 0, completedExercises: 1 }),
        // Another tie, with every value known: the lost lives settle it.
        r({ xpTotal: 50, lostLives: 2 }),
        r({ xpTotal: 50, lostLives: 0 }),
      ],
      'XP',
    );

    // The unknown is not a clean record: the tie of 100 XP goes by completed exercises.
    expect(places.map(p => [p.index, p.position, p.tiebreak])).toEqual([
      [0, 1, 'completedExercises'],
      [1, 2, 'completedExercises'],
      [2, 3, 'completedExercises'],
      [4, 4, 'lostLives'],
      [3, 5, 'lostLives'],
    ]);
  });

  it('uses the completed exercises and then who reached that XP first', () => {
    const places = rankBy(
      [
        r({ xpTotal: 50, completedExercises: 2, xpReachedAt: '2026-10-01T10:00:00Z' }),
        r({ xpTotal: 50, completedExercises: 2, xpReachedAt: '2026-10-01T09:00:00Z' }),
        r({ xpTotal: 50, completedExercises: 4 }),
      ],
      'XP',
    );

    expect(places.map(p => p.index)).toEqual([2, 1, 0]);
    expect(places[2].tiebreak).toBe('reachedFirst');
  });

  it('gives each row its own place, in the order they came, when nothing tells them apart', () => {
    const places = rankBy(
      [r({ xpTotal: 900 }), r({ xpTotal: 100 }), r({ xpTotal: 100 }), r({ xpTotal: 50 })],
      'XP',
    );

    expect(places.map(p => [p.index, p.position])).toEqual([
      [0, 1],
      [1, 2],
      [2, 3],
      [3, 4],
    ]);
    expect(places.map(p => p.tiebreak)).toEqual([null, null, null, null]);
  });

  it('places by grade with the rows without a grade last', () => {
    const places = rankBy(
      [r({ avgScore: 60 }), r({ avgScore: null }), r({ avgScore: 95 })],
      'SCORE',
    );

    expect(places.map(p => p.index)).toEqual([2, 0, 1]);
  });
});

describe('rankGroups (ranking of groups)', () => {
  const r = (id: string, over: Partial<RankingRow>): RankingRow =>
    row({ studentId: id, xpTotal: 0, avgScore: null, ...over });
  const rows = [
    r('a', { position: 1, xpTotal: 900, avgScore: 80 }),
    r('b', { position: 2, xpTotal: 300, avgScore: null }),
    r('c', { position: 3, xpTotal: 600, avgScore: 60 }),
    r('d', { position: 4, xpTotal: 0, avgScore: 90 }),
  ];
  const groups = [
    { id: 'g1', name: 'Equipo 1', memberIds: ['a', 'b'] },
    { id: 'g2', name: 'Equipo 2', memberIds: ['c', 'd', 'gone'] },
    { id: 'g3', name: 'Vacío', memberIds: ['gone'] },
  ];

  it('averages the XP of every member and the grade of those that have one', () => {
    const [first, second] = rankGroups(rows, groups, 'XP');

    expect(first).toMatchObject({ id: 'g1', position: 1, size: 2, avgXp: 600, avgScore: 80 });
    // A member not in the ranking any more does not count.
    expect(second).toMatchObject({ id: 'g2', position: 2, size: 2, avgXp: 300, avgScore: 75 });
    expect(first.members.map(m => m.studentId)).toEqual(['a', 'b']);
  });

  it('orders by grade in grade mode, and leaves out a group with no member', () => {
    const ranked = rankGroups(rows, groups, 'SCORE');

    expect(ranked.map(g => [g.id, g.position])).toEqual([
      ['g1', 1],
      ['g2', 2],
    ]);
    expect(rankGroups(rows, [groups[2]], 'XP')).toEqual([]);
  });

  it('breaks a grade tie between groups without a grade by XP, then by name', () => {
    const ungraded = [
      r('x', { position: 1, xpTotal: 10, avgScore: null }),
      r('y', { position: 2, xpTotal: 100, avgScore: null }),
      r('z', { position: 3, xpTotal: 100, avgScore: null }),
    ];
    const level = [
      { id: 'a', name: 'A', memberIds: ['x'] },
      { id: 'c', name: 'C', memberIds: ['z'] },
      { id: 'b', name: 'B', memberIds: ['y'] },
    ];

    expect(rankGroups(ungraded, level, 'SCORE').map(g => [g.name, g.position])).toEqual([
      ['B', 1],
      ['C', 2],
      ['A', 3],
    ]);
  });

  it('gives each group a place of its own, by name when the averages are level', () => {
    const level = [
      { id: 'z', name: 'Zeta', memberIds: ['a'] },
      { id: 'y', name: 'Alfa', memberIds: ['a'] },
    ];

    expect(rankGroups(rows, level, 'XP').map(g => [g.name, g.position])).toEqual([
      ['Alfa', 1],
      ['Zeta', 2],
    ]);
  });
});

describe('censorRow', () => {
  it('drops id, name, file number and photo, and keeps the stats under the pseudonym', () => {
    const censored = censorRow(
      row({ studentId: 'abc', name: 'Mateo', fileNumber: '123', photoUrl: 'u.png', xpTotal: 40 }),
      'Lambda veloz',
    );

    expect(censored).toMatchObject({ pseudonym: 'Lambda veloz', xpTotal: 40 });
    for (const key of ['studentId', 'name', 'lastName', 'fileNumber', 'photoUrl']) {
      expect(censored).not.toHaveProperty(key);
    }
  });
});

describe('coursePlacement', () => {
  it('shares consecutive course zones and percentiles at both cutoffs', () => {
    expect(coursePlacement(1, 24)).toEqual({ zone: 'p90', percentile: 100 });
    expect(coursePlacement(2, 24)).toEqual({ zone: 'p90', percentile: 96 });
    expect(coursePlacement(3, 24)).toEqual({ zone: 'none', percentile: 92 });
    expect(coursePlacement(23, 24)).toEqual({ zone: 'p10', percentile: 8 });
    expect(coursePlacement(1, 9)).toEqual({ zone: 'none', percentile: 100 });
    expect(coursePlacement(1, 0)).toEqual({ zone: 'none', percentile: 0 });
  });
});
