import { registerLocaleData } from '@angular/common';
import localeEsAr from '@angular/common/locales/es-AR';
import { beforeAll, describe, expect, it } from 'vitest';

import { CohortParticipant } from './cohort-participant.models';
import {
  CourseGradeBreakdown,
  CourseGradeChallenge,
  CourseGradeMatrix,
  CourseGradeMatrixCell,
  GradebookColumn,
  GradebookStudent,
} from './cohort-grades.models';
import {
  formatGradeScore,
  gradebookCsv,
  gradeCellState,
  gradebookColumns,
  gradebookRows,
  gradebookScope,
  gradebookStudents,
  gradedColumns,
  orderedBreakdown,
  sameGradebookScope,
  toGradebookStudents,
} from './cohort-grades.view';

// The score formatting reads the locale data the app registers at startup (provide-i18n.ts).
beforeAll(() => registerLocaleData(localeEsAr, 'es-AR'));

const column = (challengeId: string, mandatory = true): GradebookColumn => ({
  challengeId,
  title: 'Node ' + challengeId,
  sectionId: 'section-1',
  sectionName: 'Unit 1',
  mandatory,
  approvalThreshold: null,
});

const cell = (overrides: Partial<CourseGradeMatrixCell> = {}): CourseGradeMatrixCell => ({
  challengeId: 'c1',
  countedScore: null,
  countedAttemptId: null,
  verdict: null,
  status: 'NOT_STARTED',
  attemptsUsed: 0,
  pendingCorrection: false,
  ...overrides,
});

const matrix = (overrides: Partial<CourseGradeMatrix> = {}): CourseGradeMatrix => ({
  courseId: 'cohort-1',
  calculatedAt: '2026-10-17T10:00:00',
  rule: 'AVERAGE_MANDATORY',
  approvalThreshold: 60,
  challenges: [],
  rows: [],
  ...overrides,
});

const student = (userId: string, groupIds: string[] = []): GradebookStudent => ({
  userId,
  fullName: 'Student ' + userId,
  studentNumber: null,
  groupIds,
});

describe('gradebookColumns', () => {
  it('orders challenges by section and node, skipping nodes without a challenge', () => {
    const columns = gradebookColumns({
      sections: [
        {
          id: 's2',
          name: 'Unit 2',
          sortOrder: 2,
          nodes: [{ name: 'Final', sortOrder: 1, mandatory: true, challengeId: 'c3' }],
        },
        {
          id: 's1',
          name: 'Unit 1',
          sortOrder: 1,
          nodes: [
            { name: 'Lists', sortOrder: 2, mandatory: false, challengeId: 'c2' },
            { name: 'Reading', sortOrder: 0, mandatory: true },
            { name: 'Loops', sortOrder: 1, mandatory: true, challengeId: 'c1' },
          ],
        },
      ],
    });

    expect(columns.map(item => item.challengeId)).toEqual(['c1', 'c2', 'c3']);
    expect(columns[0]).toMatchObject({ title: 'Loops', sectionId: 's1', sectionName: 'Unit 1' });
    expect(columns.map(item => item.mandatory)).toEqual([true, false, true]);
  });

  it('keeps the first position of a repeated challenge and marks it mandatory if any node is', () => {
    const columns = gradebookColumns({
      sections: [
        {
          id: 's1',
          sortOrder: 1,
          nodes: [
            { name: 'First', sortOrder: 1, mandatory: false, challengeId: 'c1' },
            { name: 'Again', sortOrder: 2, mandatory: true, challengeId: 'c1' },
          ],
        },
      ],
    });

    expect(columns).toHaveLength(1);
    expect(columns[0]).toMatchObject({ title: 'First', mandatory: true });
  });

  it('returns no columns for a missing or empty roadmap', () => {
    expect(gradebookColumns(null)).toEqual([]);
    expect(gradebookColumns({ sections: null })).toEqual([]);
  });
});

describe('gradedColumns', () => {
  it('keeps only the challenges Motor graded, with its title, content type and threshold', () => {
    const graded = gradedColumns(
      [column('c1'), column('draft')],
      matrix({
        challenges: [
          {
            challengeId: 'c1',
            title: 'Loops TP',
            contentType: 'PRACTICAL',
            mandatory: true,
            weight: 1,
            approvalThreshold: 70,
          },
        ],
      }),
    );

    expect(graded).toEqual([
      { ...column('c1'), title: 'Loops TP', approvalThreshold: 70, contentType: 'PRACTICAL' },
    ]);
  });

  it('preserves the roadmap node content type when Motor sends null', () => {
    const fromRoadmap = gradebookColumns({
      sections: [
        {
          id: 's1',
          name: 'Unit 1',
          sortOrder: 1,
          nodes: [
            {
              type: 'THEORETICAL_CHALLENGE',
              name: 'Quiz 1',
              sortOrder: 1,
              mandatory: true,
              challengeId: 't1',
            },
          ],
        },
      ],
    });
    const graded = gradedColumns(
      fromRoadmap,
      matrix({
        challenges: [
          {
            challengeId: 't1',
            title: 'Quiz 1',
            contentType: null,
            mandatory: true,
            weight: 1,
            approvalThreshold: 60,
          },
        ],
      }),
    );

    expect(graded[0]?.contentType).toBe('THEORETICAL');
  });

  it('falls back to the roadmap name when Motor has no title', () => {
    const graded = gradedColumns(
      [column('c1')],
      matrix({
        challenges: [
          {
            challengeId: 'c1',
            title: ' ',
            contentType: null,
            mandatory: null,
            weight: null,
            approvalThreshold: null,
          },
        ],
      }),
    );

    expect(graded[0].title).toBe('Node c1');
  });

  it('has no columns without a matrix', () => {
    expect(gradedColumns([column('c1')], null)).toEqual([]);
  });
});

describe('gradebookStudents', () => {
  const participant = (overrides: Partial<CohortParticipant>): CohortParticipant => ({
    id: 'enrollment',
    userId: 'user',
    email: 'usuario59@example.com',
    role: 'STUDENT',
    status: 'VALIDATED',
    ...overrides,
  });

  it('keeps validated students only, sorted by name, with their groups and file number', () => {
    const students = gradebookStudents([
      participant({ userId: 'u2', fullName: 'Zoe Diaz', studentNumber: ' 4120 ' }),
      participant({
        userId: 'u1',
        firstName: 'Ana',
        lastName: 'Alvarez',
        groups: [{ id: 'g1', courseCohortId: 'x', name: 'A' }],
      }),
      participant({ userId: 'u3', status: 'PENDING', fullName: 'Pending' }),
      participant({ userId: 'u4', role: 'PROFESSOR', fullName: 'Teacher' }),
    ]);

    expect(students).toEqual([
      { userId: 'u1', fullName: 'Alvarez, Ana', studentNumber: null, groupIds: ['g1'] },
      { userId: 'u2', fullName: 'Zoe Diaz', studentNumber: '4120', groupIds: [] },
    ]);
  });

  it('falls back to the email when the participant has no name', () => {
    expect(gradebookStudents([participant({ userId: 'u1' })])[0].fullName).toBe(
      'usuario59@example.com',
    );
  });
});

describe('toGradebookStudents', () => {
  const participant = (overrides: Partial<CohortParticipant>): CohortParticipant => ({
    id: 'enrollment',
    userId: 'user',
    email: 'usuario59@example.com',
    role: 'STUDENT',
    status: 'VALIDATED',
    ...overrides,
  });

  it('keeps validated active students in original backend order without sorting', () => {
    const students = toGradebookStudents([
      participant({ userId: 'u2', fullName: 'Zoe Diaz' }),
      participant({ userId: 'u1', fullName: 'Ana Alvarez' }),
      participant({ userId: 'u3', status: 'PENDING', fullName: 'Pending' }),
      participant({ userId: 'u4', role: 'PROFESSOR', fullName: 'Teacher' }),
      participant({ userId: 'u5', status: 'INACTIVE', fullName: 'Inactive' }),
    ]);

    expect(students.map(s => s.userId)).toEqual(['u2', 'u1']);
    expect(students[0].fullName).toBe('Zoe Diaz');
    expect(students[1].fullName).toBe('Ana Alvarez');
  });
});

describe('gradeCellState', () => {
  it.each([
    [undefined, 'notStarted'],
    [cell({ status: 'NOT_STARTED' }), 'notStarted'],
    [cell({ status: 'IN_PROGRESS' }), 'inProgress'],
    [cell({ status: 'IN_PROGRESS', pendingCorrection: true }), 'pendingCorrection'],
    [cell({ status: 'COMPLETED', verdict: 'PASSED' }), 'passed'],
    [cell({ status: 'FAILED', verdict: 'FAILED' }), 'failed'],
    [cell({ status: 'IN_PROGRESS', verdict: 'FAILED' }), 'failed'],
  ] as const)('maps %o to %s', (input, expected) => {
    expect(gradeCellState(input)).toBe(expected);
  });
});

describe('gradebookRows', () => {
  it('joins the roster with Motor rows and fills students without attempts', () => {
    const rows = gradebookRows(
      [student('u1'), student('u2')],
      [column('c1'), column('c2')],
      matrix({
        rows: [
          {
            studentId: 'u1',
            finalScore: 75.5,
            status: 'IN_PROGRESS',
            cells: [
              cell({
                challengeId: 'c1',
                countedScore: 75.5,
                verdict: 'PASSED',
                status: 'COMPLETED',
              }),
              cell({ challengeId: 'c2', status: 'IN_PROGRESS', pendingCorrection: true }),
            ],
          },
          { studentId: 'dropped', finalScore: 10, status: 'FAILED', cells: [] },
        ],
      }),
    );

    expect(rows.map(row => row.student.userId)).toEqual(['u1', 'u2']);
    expect(rows[0]).toMatchObject({
      finalScore: 75.5,
      status: 'IN_PROGRESS',
      passedChallenges: 1,
      pendingCorrections: 1,
    });
    expect(rows[0].cells).toEqual([
      { challengeId: 'c1', score: 75.5, state: 'passed' },
      { challengeId: 'c2', score: null, state: 'pendingCorrection' },
    ]);
    expect(rows[1]).toMatchObject({
      finalScore: null,
      status: 'NOT_STARTED',
      pendingCorrections: 0,
    });
    expect(rows[1].cells.map(item => item.state)).toEqual(['notStarted', 'notStarted']);
  });
});

describe('formatGradeScore', () => {
  it('keeps at most one decimal in the active locale and leaves a missing score empty', () => {
    expect(formatGradeScore(75.55, 'es-AR')).toBe('75,6');
    expect(formatGradeScore(80, 'en')).toBe('80');
    expect(formatGradeScore(null, 'es-AR')).toBeNull();
  });
});

describe('gradebookScope', () => {
  it('sends every column and the mandatory subset', () => {
    expect(gradebookScope([column('c1'), column('c2', false)])).toEqual({
      challengeIds: ['c1', 'c2'],
      mandatoryChallengeIds: ['c1'],
    });
  });
});

describe('orderedBreakdown', () => {
  const challenge = (challengeId: string): CourseGradeChallenge => ({
    challengeId,
    title: challengeId,
    contentType: null,
    mandatory: true,
    weight: 1,
    approvalThreshold: 60,
    bestScore: null,
    countedScore: null,
    countedAttemptId: null,
    verdict: null,
    status: 'NOT_STARTED',
    attemptsUsed: 0,
    attemptsLeft: 1,
    pendingCorrection: false,
    attempts: [],
  });

  it('follows the gradebook column order and leaves unknown challenges last', () => {
    const breakdown: CourseGradeBreakdown = {
      studentId: 'u1',
      finalScore: null,
      status: 'IN_PROGRESS',
      rule: 'AVERAGE_MANDATORY',
      approvalThreshold: 60,
      calculatedAt: null,
      challenges: [challenge('extra'), challenge('c2'), challenge('c1')],
    };

    expect(
      orderedBreakdown(breakdown, [column('c1'), column('c2')]).map(item => item.challengeId),
    ).toEqual(['c1', 'c2', 'extra']);
  });
});

describe('gradebookCsv', () => {
  const labels = {
    student: 'Alumno',
    studentNumber: 'Legajo',
    final: 'Nota final',
    status: 'Estado',
    cellState: {
      notStarted: 'Sin empezar',
      inProgress: 'En curso',
      pendingCorrection: 'Pendiente de corrección',
      passed: 'Aprobado',
      failed: 'Desaprobado',
    },
    courseStatus: {
      APPROVED: 'Aprobado',
      FAILED: 'Desaprobado',
      IN_PROGRESS: 'En curso',
      NOT_STARTED: 'Sin empezar',
    },
  };

  it('writes a BOM, a header and one semicolon separated line per student', () => {
    const rows = gradebookRows(
      [
        { userId: 'u1', fullName: 'Pérez; Ana "Anita"', studentNumber: '41200', groupIds: [] },
        { userId: 'u2', fullName: 'Gómez, Luis', studentNumber: null, groupIds: [] },
      ],
      [column('c1')],
      matrix({
        rows: [
          {
            studentId: 'u1',
            finalScore: 75.5,
            status: 'APPROVED',
            cells: [cell({ challengeId: 'c1', countedScore: 75.5, status: 'COMPLETED' })],
          },
        ],
      }),
    );

    const csv = gradebookCsv([column('c1')], rows, labels, 'es-AR');

    expect(csv.startsWith('\uFEFF')).toBe(true);
    expect(csv.slice(1).split('\r\n')).toEqual([
      'Alumno;Legajo;Node c1;Nota final;Estado',
      '"Pérez; Ana ""Anita""";41200;75,5;75,5;Aprobado',
      'Gómez, Luis;;Sin empezar;;Sin empezar',
      '',
    ]);
  });

  it('separates with commas in en-US and keeps a name that holds a comma in one cell', () => {
    const rows = gradebookRows(
      [
        { userId: 'u1', fullName: 'Doe, Jane', studentNumber: '41200', groupIds: [] },
        { userId: 'u2', fullName: 'Pérez; Ana', studentNumber: null, groupIds: [] },
      ],
      [column('c1')],
      matrix({
        rows: [
          {
            studentId: 'u1',
            finalScore: 75.5,
            status: 'APPROVED',
            cells: [cell({ challengeId: 'c1', countedScore: 75.5, status: 'COMPLETED' })],
          },
        ],
      }),
    );

    const csv = gradebookCsv([column('c1')], rows, labels, 'en-US');

    expect(csv.slice(1).split('\r\n')).toEqual([
      'Alumno,Legajo,Node c1,Nota final,Estado',
      '"Doe, Jane",41200,75.5,75.5,Aprobado',
      'Pérez; Ana,,Sin empezar,,Sin empezar',
      '',
    ]);
  });
  it('neutralizes a challenge title that would run as a formula in the header', () => {
    const malicious = { ...column('c1'), title: '=HYPERLINK("http://x","click")' };
    const rows = gradebookRows(
      [{ userId: 'u1', fullName: 'Ana', studentNumber: '1', groupIds: [] }],
      [malicious],
      matrix({ rows: [] }),
    );

    const header = gradebookCsv([malicious], rows, labels, 'es-AR').slice(1).split('\r\n')[0];

    expect(header).toBe('Alumno;Legajo;"\'=HYPERLINK(""http://x"",""click"")";Nota final;Estado');
  });

  it('neutralizes a student name or number that starts with a formula character', () => {
    const rows = gradebookRows(
      [
        { userId: 'u1', fullName: '@cmd', studentNumber: '+123', groupIds: [] },
        { userId: 'u2', fullName: '-Luis', studentNumber: null, groupIds: [] },
      ],
      [column('c1')],
      matrix({ rows: [] }),
    );

    const lines = gradebookCsv([column('c1')], rows, labels, 'es-AR')
      .slice(1)
      .split('\r\n');

    expect(lines[1]).toBe("'@cmd;'+123;Sin empezar;;Sin empezar");
    expect(lines[2]).toBe("'-Luis;;Sin empezar;;Sin empezar");
  });

  it('neutralizes a formula with the en-US comma delimiter too, quoting it when it holds a comma', () => {
    const rows = gradebookRows(
      [{ userId: 'u1', fullName: '=SUM(1,2)', studentNumber: '@x', groupIds: [] }],
      [column('c1')],
      matrix({ rows: [] }),
    );

    const lines = gradebookCsv([column('c1')], rows, labels, 'en-US')
      .slice(1)
      .split('\r\n');

    expect(lines[1]).toBe('"\'=SUM(1,2)",\'@x,Sin empezar,,Sin empezar');
  });

  it('keeps scores and states as they were', () => {
    const rows = gradebookRows(
      [{ userId: 'u1', fullName: 'Ana', studentNumber: '1', groupIds: [] }],
      [column('c1'), column('c2')],
      matrix({
        rows: [
          {
            studentId: 'u1',
            finalScore: 85.5,
            status: 'APPROVED',
            cells: [cell({ challengeId: 'c1', countedScore: 85.5, status: 'COMPLETED' })],
          },
        ],
      }),
    );

    const lines = gradebookCsv([column('c1'), column('c2')], rows, labels, 'es-AR')
      .slice(1)
      .split('\r\n');

    expect(lines[1]).toBe('Ana;1;85,5;Sin empezar;85,5;Aprobado');
  });

  it('keeps the BOM, the semicolon and the CRLF line ends after the change', () => {
    const rows = gradebookRows(
      [{ userId: 'u1', fullName: 'Ana', studentNumber: '1', groupIds: [] }],
      [column('c1')],
      matrix({ rows: [] }),
    );

    const csv = gradebookCsv([column('c1')], rows, labels, 'es-AR');

    expect(csv.startsWith('﻿')).toBe(true);
    expect(csv.endsWith('\r\n')).toBe(true);
    expect(csv.slice(1).split('\r\n')[0]).toBe('Alumno;Legajo;Node c1;Nota final;Estado');
  });
});

describe('sameGradebookScope', () => {
  it('is true for new objects with the same challenges, order and mandatory ones', () => {
    expect(
      sameGradebookScope([column('c1'), column('c2', false)], [column('c1'), column('c2', false)]),
    ).toBe(true);
    expect(sameGradebookScope([], [])).toBe(true);
  });

  it('is false when a challenge, the order or the mandatory flag changes', () => {
    const base = [column('c1'), column('c2')];
    expect(sameGradebookScope(base, [column('c1')])).toBe(false);
    expect(sameGradebookScope(base, [column('c2'), column('c1')])).toBe(false);
    expect(sameGradebookScope(base, [column('c1'), column('c3')])).toBe(false);
    expect(sameGradebookScope(base, [column('c1'), column('c2', false)])).toBe(false);
  });
});
