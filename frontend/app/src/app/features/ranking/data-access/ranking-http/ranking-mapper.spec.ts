import { describe, expect, it } from 'vitest';

import { DEFAULT_AVATAR_DANCE } from '../../../harbor/data-access/avatar-dances';
import { defaultAvatar } from '../../../roadmap/data-access/avatar/avatar.models';
import { inRiskRegularity, isCandidatePromotion } from '../../domain/ranking.rules';
import { placeholderAvatar } from '../placeholder-avatar';
import { StaffRankingView, StudentRankingView } from '../ranking.models';
import {
  BackendRankingRow,
  BackendStaffRankingView,
  BackendStudentRankingView,
} from './backend-ranking.dto';
import { SelfProfile, toRankingView } from './ranking-mapper';

const ME = '11111111-2222-3333-4444-555555555555';
const OTHER = 'aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee';

const SELF: SelfProfile = {
  id: ME,
  name: 'Camila',
  lastName: 'Sosa',
  fileNumber: '90001',
  avatar: defaultAvatar('female'),
};

describe('public podium celebration', () => {
  it('preserves the equipped dance while keeping another student anonymous', () => {
    const source = row(1, { studentId: OTHER, celebrationDance: 'thriller' });
    const mapped = toRankingView(studentView({ list: [source] }), SELF) as StudentRankingView;
    expect(mapped.list[0].celebrationDance).toBe('thriller');
    expect(mapped.list[0]).not.toHaveProperty('studentId');
  });

  it('uses the common default for an absent or unrecognized public dance', () => {
    const mapped = toRankingView(
      studentView({ list: [row(1), row(2, { celebrationDance: '../other' })] }),
      SELF,
    ) as StudentRankingView;
    expect(mapped.list.map(item => item.celebrationDance)).toEqual([
      DEFAULT_AVATAR_DANCE,
      DEFAULT_AVATAR_DANCE,
    ]);
  });
});

function row(position: number, over: Partial<BackendRankingRow> = {}): BackendRankingRow {
  return {
    pseudonym: `Estudiante #${String(position).padStart(2, '0')}`,
    xpTotal: 1000 - position,
    position,
    percentile: 50,
    zone: 'none',
    stats: {
      level: 3,
      badges: 2,
      lostLives: null,
      completedExercises: 7,
      mandatoryPassedPct: 100,
      tiebreak: null,
    },
    ...over,
  };
}

function own(position: number, over: Partial<BackendRankingRow> = {}): BackendRankingRow {
  return { ...row(position, over), pseudonym: undefined, studentId: ME };
}

function studentView(over: Partial<BackendStudentRankingView> = {}): BackendStudentRankingView {
  return {
    role: 'STUDENT',
    me: own(2),
    top3: [row(1), row(2), row(3)],
    bottom3: [row(1), row(2), row(3)],
    cutoffs: null,
    list: [row(1), own(2), row(3)],
    totalEnrolled: 3,
    ...over,
  };
}

describe('toRankingView — student view', () => {
  it('maps the row number independently of the shared place for a peer and the student', () => {
    const me = own(16, { displayPosition: 17 });
    const peer = row(16, { displayPosition: 18 });
    const view = toRankingView(studentView({ me, list: [me, peer] }), SELF) as StudentRankingView;

    expect(view.me).toMatchObject({ position: 16, displayPosition: 17, percentile: 50 });
    expect(view.list[1]).toMatchObject({ position: 16, displayPosition: 18, percentile: 50 });
    expect(view.list[1]).not.toHaveProperty('studentId');
  });

  it('numbers an entire legacy student list in official order and preserves its standings', () => {
    const list = Array.from({ length: 23 }, (_, index) =>
      index >= 15 ? row(16, { percentile: 35, zone: 'none' }) : row(index + 1),
    );
    const view = toRankingView(
      studentView({ visibility: 'FULL', totalEnrolled: 23, list }),
      SELF,
    ) as StudentRankingView;

    const tie = view.list.slice(15);
    expect(tie.map(row => row.displayPosition)).toEqual([16, 17, 18, 19, 20, 21, 22, 23]);
    expect(
      tie.every(row => row.position === 16 && row.percentile === 35 && row.zone === 'none'),
    ).toBe(true);
  });

  it.each(['FULL', 'COMPACT'] as const)(
    'leaves the number absent in a partial %s ranking from an older server',
    visibility => {
      const view = toRankingView(
        studentView({ visibility, totalEnrolled: 23, list: [row(16), row(16)] }),
        SELF,
      ) as StudentRankingView;

      expect(view.list.map(row => row.displayPosition)).toEqual([undefined, undefined]);
    },
  );

  it('numbers a visible compact tie after a rank change from an older API', () => {
    const me = own(3);
    const view = toRankingView(
      studentView({ visibility: 'COMPACT', totalEnrolled: 4, me, list: [row(2), row(3), me] }),
      SELF,
    ) as StudentRankingView;
    expect(view.list.map(item => [item.position, item.displayPosition])).toEqual([
      [2, 2],
      [3, 3],
      [3, 4],
    ]);
    expect(view.me).toMatchObject({ position: 3, displayPosition: 4, zone: 'none' });
  });

  it.each([
    { total: 2, list: [row(1), own(1)], expected: [1, 2] },
    { total: 7, list: [row(3), row(3), own(3)], expected: [5, 6, 7] },
    {
      total: 23,
      list: [row(16), own(16, { displayPosition: 18 }), row(16)],
      expected: [17, 18, 19],
    },
    { total: 23, list: [row(16), own(16), row(16)], expected: [undefined, undefined, undefined] },
  ])(
    'only derives row numbers when the compact window can be located (%s)',
    ({ total, list, expected }) => {
      const me = list.find(item => item.studentId === ME)!;
      const view = toRankingView(
        studentView({ visibility: 'COMPACT', totalEnrolled: total, list, me }),
        SELF,
      ) as StudentRankingView;
      expect(view.list.map(item => item.displayPosition)).toEqual(expected);
      expect(view.list.map(item => item.position)).toEqual(list.map(item => item.position));
    },
  );

  it('keeps the server disclosure flags and the own identity when peer data is redacted', () => {
    const peer = row(1, {
      studentId: undefined,
      profile: undefined,
      xpTotal: undefined as unknown as number,
    });
    const view = toRankingView(
      studentView({
        visibility: 'FULL',
        hiddenFields: ['NAME', 'XP', 'STATE'],
        list: [peer, own(2)],
      }),
      SELF,
    ) as StudentRankingView;

    expect(view.hiddenFields).toEqual(['NAME', 'XP', 'STATE']);
    expect(view.list[0]).not.toHaveProperty('studentId');
    expect(view.list[0]).not.toHaveProperty('name');
    expect(view.list[1]).toMatchObject({ studentId: ME, name: 'Camila', xpTotal: 998 });
  });

  it('keeps every row anonymous except the own one', () => {
    const view = toRankingView(studentView(), SELF) as StudentRankingView;

    expect(view.role).toBe('STUDENT');
    expect(view.list.filter(r => 'name' in r)).toHaveLength(1);
    expect(view.list[0]).toMatchObject({ pseudonym: 'Estudiante #01', position: 1 });
    expect(view.list[0]).not.toHaveProperty('studentId');
    expect(view.top3.every(r => 'pseudonym' in r && !('name' in r))).toBe(true);
    expect(view.totalEnrolled).toBe(3);
  });

  it('completes the own row with the session name, file number and avatar', () => {
    const view = toRankingView(studentView(), SELF) as StudentRankingView;

    expect(view.me).toMatchObject({
      studentId: ME,
      name: 'Camila',
      lastName: 'Sosa',
      fileNumber: '90001',
      avatar: SELF.avatar,
      position: 2,
    });
    expect(view.list[1]).toEqual(view.me);
  });

  it('recognises the own row by the response even if the session has no user id', () => {
    const view = toRankingView(studentView(), { ...SELF, id: null }) as StudentRankingView;

    expect(view.me?.name).toBe('Camila');
    expect(view.list[1]).toMatchObject({ studentId: ME, name: 'Camila' });
  });

  it('keeps the view without an own row when the response brings none', () => {
    const view = toRankingView(
      studentView({ me: null, list: [row(1), row(2)] }),
      SELF,
    ) as StudentRankingView;

    expect(view.me).toBeNull();
    expect(view.list.every(r => 'pseudonym' in r)).toBe(true);
  });

  describe('when the backend leaks the identity of other students', () => {
    const leaked = (position: number): BackendRankingRow =>
      row(position, {
        pseudonym: undefined,
        studentId: OTHER,
        profile: {
          firstNames: 'Mateo',
          lastNames: 'Delgado',
          fileNumber: '12345',
          avatarUrl: 'https://cdn.example/mateo.png',
        },
      });

    it('keeps a row of somebody else anonymous even with studentId and profile', () => {
      const view = toRankingView(
        studentView({ list: [leaked(1), own(2), row(3)] }),
        SELF,
      ) as StudentRankingView;

      const other = view.list[0];
      expect(other).toHaveProperty('pseudonym');
      expect(other).not.toHaveProperty('studentId');
      expect(other).not.toHaveProperty('name');
      expect(other).not.toHaveProperty('lastName');
      expect(other).not.toHaveProperty('fileNumber');
      expect(other.photoUrl ?? null).toBeNull();
      expect(JSON.stringify(other)).not.toMatch(/Mateo|Delgado|12345|mateo\.png|aaaaaaaa/);
    });

    it('keeps a row of somebody else anonymous with COMPACT visibility', () => {
      const view = toRankingView(
        studentView({ visibility: 'COMPACT', list: [leaked(1), own(2), row(3)] }),
        SELF,
      ) as StudentRankingView;

      const other = view.list[0];
      expect(other).toHaveProperty('pseudonym');
      expect(other).not.toHaveProperty('studentId');
      expect(other).not.toHaveProperty('name');
      expect(JSON.stringify(other)).not.toMatch(/Mateo|Delgado|12345|mateo\.png|aaaaaaaa/);
    });

    it('maps the public peer profile with FULL visibility', () => {
      const view = toRankingView(
        studentView({ visibility: 'FULL', list: [leaked(1), own(2), row(3)] }),
        SELF,
      ) as StudentRankingView;

      const other = view.list[0];
      expect(other).toMatchObject({
        studentId: OTHER,
        name: 'Mateo',
        lastName: 'Delgado',
        photoUrl: 'https://cdn.example/mateo.png',
        fileNumber: '',
      });
    });

    it('still identifies the own row of the same list', () => {
      const view = toRankingView(
        studentView({ list: [leaked(1), own(2), leaked(3)] }),
        SELF,
      ) as StudentRankingView;

      expect(view.list[1]).toMatchObject({ studentId: ME, name: 'Camila', lastName: 'Sosa' });
      expect(view.list.filter(r => 'name' in r)).toHaveLength(1);
    });

    it('identifies nobody when the response has no own row and the session has no id', () => {
      const view = toRankingView(studentView({ me: null, list: [leaked(1), leaked(2)] }), {
        ...SELF,
        id: null,
      }) as StudentRankingView;

      expect(view.list.every(r => 'pseudonym' in r && !('name' in r))).toBe(true);
    });

    it('keeps top3, bottom3 and cutoffs anonymous even if they carry an identity', () => {
      const view = toRankingView(
        studentView({
          top3: [leaked(1), leaked(2), leaked(3)],
          bottom3: [leaked(1), leaked(2), leaked(3)],
          cutoffs: { p90: leaked(1), p10: leaked(3) },
        }),
        SELF,
      ) as StudentRankingView;

      const rows = [...view.top3, ...view.bottom3, view.cutoffs!.p90, view.cutoffs!.p10].filter(
        r => r !== null,
      );
      expect(rows.every(r => !('name' in r) && !('studentId' in r))).toBe(true);
      expect(JSON.stringify(rows)).not.toMatch(/Mateo|Delgado|12345|mateo\.png/);
    });
  });

  it('maps stats, level and the tiebreak criterion', () => {
    const tied = row(1, {
      stats: {
        level: 4,
        levelProgressPct: 0,
        badges: 5,
        lostLives: null,
        completedExercises: 9,
        mandatoryPassedPct: 80,
        tiebreak: 'completed_exercises',
      },
    });
    const view = toRankingView(studentView({ list: [tied, own(2)] }), SELF) as StudentRankingView;

    expect(view.list[0]).toMatchObject({
      nodeLevel: 4,
      levelProgressPct: 0,
      badges: 5,
      completedExercises: 9,
      mandatoryPassedPct: 80,
      tiebreak: 'completedExercises',
    });
    expect(view.list[1].tiebreak).toBeNull();
  });

  it('maps the reached-first tiebreak and when the student reached their XP', () => {
    const tied = row(1, {
      stats: { ...row(1).stats, xpReachedAt: '2026-10-20T14:03:27Z', tiebreak: 'reached_first' },
    });
    const view = toRankingView(studentView({ list: [tied, own(2)] }), SELF) as StudentRankingView;

    expect(view.list[0]).toMatchObject({
      xpReachedAt: '2026-10-20T14:03:27Z',
      tiebreak: 'reachedFirst',
    });
    expect(view.list[1].xpReachedAt).toBeNull();
  });

  it('leaves what the endpoint does not bring as unavailable, never as zero', () => {
    const noLevel = row(1, { stats: { ...row(1).stats, level: null } });
    const view = toRankingView(
      studentView({ list: [noLevel, own(2)] }),
      SELF,
    ) as StudentRankingView;

    expect(view.list[0]).toMatchObject({
      nodeLevel: null,
      levelProgressPct: null,
      lostLives: null,
      lives: null,
      coins: null,
    });
  });

  it('maps thresholds from legacy cutoff rows, or null for a small cohort', () => {
    const cutoffs = { p90: row(1, { zone: 'p90' }), p10: row(10, { zone: 'p10' }) };
    const withCutoffs = toRankingView(studentView({ cutoffs }), SELF) as StudentRankingView;

    expect(withCutoffs.cutoffs?.p90).toEqual({
      position: 1,
      zone: 'p90',
      xpTotal: 999,
      avgScore: null,
    });
    expect(withCutoffs.cutoffs?.p10).toEqual({
      position: 10,
      zone: 'p10',
      xpTotal: 990,
      avgScore: null,
    });
    const withoutCandidate = toRankingView(
      studentView({ cutoffs: { p90: null, p10: row(10, { zone: 'p10' }) } }),
      SELF,
    ) as StudentRankingView;
    expect(withoutCandidate.cutoffs?.p90).toBeNull();
    expect((toRankingView(studentView(), SELF) as StudentRankingView).cutoffs).toBeNull();
  });

  it('preserves a zero score and ignores legacy XP placeholders in score cutoffs', () => {
    const view = toRankingView(
      studentView({
        rankingOrder: 'SCORE',
        cutoffs: {
          p90: { position: 1, zone: 'p90', xpTotal: 0, stats: { avgScore: 0 } },
          p10: { position: 10, zone: 'p10', stats: {} },
        },
      }),
      SELF,
    ) as StudentRankingView;

    expect(view.cutoffs?.p90).toEqual({ position: 1, zone: 'p90', xpTotal: null, avgScore: 0 });
    expect(view.cutoffs?.p10).toEqual({ position: 10, zone: 'p10', xpTotal: null, avgScore: null });
  });

  it('gives each anonymous row a stable placeholder avatar', () => {
    const view = toRankingView(studentView(), SELF) as StudentRankingView;

    expect(view.list[0].avatar).toEqual(placeholderAvatar('Estudiante #01'));
  });

  it('maps avgScore, rankingOrder, and roadmapId (T-45.11)', () => {
    const scoredRow = row(1, {
      stats: {
        ...row(1).stats,
        avgScore: 87.5,
      },
    });
    const view = toRankingView(
      studentView({
        list: [scoredRow, own(2)],
        rankingOrder: 'SCORE',
        roadmapId: 'roadmap-45',
      }),
      SELF,
    ) as StudentRankingView;

    expect(view.rankingOrder).toBe('SCORE');
    expect(view.roadmapId).toBe('roadmap-45');
    expect(view.list[0].avgScore).toBe(87.5);
    expect(view.list[1].avgScore).toBeNull();
  });
});

describe('toRankingView — staff view', () => {
  const staff: BackendStaffRankingView = {
    role: 'STAFF',
    rows: [
      { ...row(1, { zone: 'p90' }), pseudonym: undefined, studentId: OTHER },
      { ...row(2, { zone: 'p10' }), pseudonym: undefined, studentId: ME },
    ],
    cutoffs: { p90: 1, p10: 2 },
    totalEnrolled: 2,
  };

  it('maps STAFF to the teacher view with every row identified', () => {
    const view = toRankingView(staff, { ...SELF, id: null }) as StaffRankingView;

    expect(view.role).toBe('TEACHER');
    expect(view.rows.map(r => r.studentId)).toEqual([OTHER, ME]);
    expect(view.cutoffs).toEqual({ p90: 1, p10: 2 });
    expect(view.totalEnrolled).toBe(2);
  });

  it('labels rows without any piece of the id until the profiles are available (T-24.3)', () => {
    const view = toRankingView(staff, { ...SELF, id: null }) as StaffRankingView;

    expect(view.rows[0]).toMatchObject({
      name: 'Estudiante',
      lastName: '',
      fileNumber: '',
    });
    expect(view.rows[0].avatar).toEqual(placeholderAvatar(OTHER));
  });

  it('fills the names and the file number from the profile the ranking brings', () => {
    const withProfile = {
      ...staff,
      rows: staff.rows.map((r, i) =>
        i === 0
          ? {
              ...r,
              profile: { firstNames: 'Camila', lastNames: 'Sosa', fileNumber: '404909' },
            }
          : r,
      ),
    };
    const view = toRankingView(withProfile, { ...SELF, id: null }) as StaffRankingView;

    expect(view.rows[0]).toMatchObject({
      name: 'Camila',
      lastName: 'Sosa',
      fileNumber: '404909',
    });
  });

  it('keeps the data status and when the view was built (T-45.7)', () => {
    const at = '2026-10-16T12:00:00Z';
    const built = { dataStatus: 'STALE', generatedAt: at } as const;

    expect(toRankingView({ ...staff, ...built }, SELF)).toMatchObject(built);
    expect(toRankingView(studentView(built), SELF)).toMatchObject(built);
  });

  it('defaults availableGroups to an empty array when absent on the wire', () => {
    const student = toRankingView(studentView(), SELF);
    expect(student.availableGroups).toEqual([]);

    const teacher = toRankingView(staff, SELF);
    expect(teacher.availableGroups).toEqual([]);
  });

  it('copies availableGroups when present on the wire', () => {
    const groups = [{ id: 'g-1', name: 'Comisión 1K1' }];
    const student = toRankingView({ ...studentView(), availableGroups: groups }, SELF);
    expect(student.availableGroups).toEqual(groups);

    const teacher = toRankingView({ ...staff, availableGroups: groups }, SELF);
    expect(teacher.availableGroups).toEqual(groups);
  });

  it('maps rankingOrder, roadmapId and avgScore for staff view (T-45.11)', () => {
    const staffWithOrder: BackendStaffRankingView = {
      ...staff,
      rankingOrder: 'SCORE',
      roadmapId: 'roadmap-staff-1',
      rows: [
        {
          ...staff.rows[0],
          stats: {
            ...staff.rows[0].stats,
            avgScore: 92.0,
          },
        },
        staff.rows[1],
      ],
    };
    const view = toRankingView(staffWithOrder, SELF) as StaffRankingView;

    expect(view.rankingOrder).toBe('SCORE');
    expect(view.roadmapId).toBe('roadmap-staff-1');
    expect(view.rows[0].avgScore).toBe(92.0);
    expect(view.rows[1].avgScore).toBeNull();
  });

  it('rounds avgScore to 1 decimal place and keeps null as null (T-45.11)', () => {
    const rawStaff: BackendStaffRankingView = {
      ...staff,
      rows: [
        {
          ...staff.rows[0],
          stats: {
            ...staff.rows[0].stats,
            avgScore: 86.66666666666667,
          },
        },
        {
          ...staff.rows[1],
          stats: {
            ...staff.rows[1].stats,
            avgScore: null,
          },
        },
      ],
    };
    const view = toRankingView(rawStaff, SELF) as StaffRankingView;
    expect(view.rows[0].avgScore).toBe(86.7);
    expect(view.rows[1].avgScore).toBeNull();
  });
});

describe('mapped rows against the ranking rules', () => {
  it('does not certify a P90 candidate while historical lost lives are unavailable', () => {
    const top = row(1, { zone: 'p90' });
    const view = toRankingView(studentView({ list: [top, own(2)] }), SELF) as StudentRankingView;

    expect(isCandidatePromotion(view.list[0])).toBe(false);
  });

  it('a P10 row with pending mandatory challenges is at risk', () => {
    const last = row(3, { zone: 'p10', stats: { ...row(3).stats, mandatoryPassedPct: 40 } });
    const view = toRankingView(studentView({ list: [own(2), last] }), SELF) as StudentRankingView;

    expect(inRiskRegularity(view.list[1])).toBe(true);
  });
});
