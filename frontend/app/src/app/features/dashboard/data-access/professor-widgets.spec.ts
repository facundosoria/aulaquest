import type { StudentActivitySummary } from '../../admin/data-access/reports.models';
import type { CourseCohortItem } from '../../courses/data-access/course-cohort.models';
import type { Roadmap } from '../../roadmap/data-access/roadmap/roadmap.models';
import type { ProfessorCourseOverview } from './professor-overview.models';
import {
  appealCourses,
  AtRiskEntry,
  atRiskStudents,
  challengeNames,
  closingThisWeek,
  correctionsByCourse,
  enrollmentCourses,
  mostAtRisk,
  pendingAppeals,
  pendingCorrections,
  todayClasses,
  ungradedTotals,
} from './professor-widgets';

const cohort = (id: string, settings: Record<string, unknown>): CourseCohortItem =>
  ({ id, courseBaseName: id, settings }) as unknown as CourseCohortItem;

const course = (
  id: string,
  extra: Partial<ProfessorCourseOverview> = {},
): ProfessorCourseOverview => ({
  id,
  name: `Curso ${id}`,
  active: 1,
  enrolled: 2,
  pendingChallenges: null,
  answersContentId: null,
  nextDueAt: null,
  appeals: null,
  requests: null,
  ...extra,
});

const student = (
  id: string,
  riskLevel: StudentActivitySummary['riskLevel'],
  extra: Partial<StudentActivitySummary> = {},
): StudentActivitySummary =>
  ({
    studentId: id,
    riskLevel,
    previousRiskLevel: null,
    lastActivityAt: null,
    ...extra,
  }) as StudentActivitySummary;

const roadmap = (activities: { name: string; challengeId?: string; until?: string }[]): Roadmap =>
  ({
    sections: [
      {
        activities: [],
        subsections: [
          {
            activities: activities.map(a => ({
              name: a.name,
              challengeId: a.challengeId,
              availableUntil: a.until,
            })),
          },
        ],
      },
    ],
  }) as unknown as Roadmap;

describe('professor widgets', () => {
  // Wednesday 18/11/2026, 23:30 local time: a late class stays on its own day.
  const now = new Date(2026, 10, 18, 23, 30);

  it('lists the classes of the local day from the course schedule, live when going on', () => {
    const classes = todayClasses(
      [
        cohort('c1', {
          classDays: ['WEDNESDAY'],
          startTime: '22:00',
          endTime: '23:59',
          classroom: 'Aula 204',
        }),
        cohort('c2', { classDays: ['THURSDAY'], startTime: '08:00', endTime: '12:00' }),
      ],
      [course('c1', { enrolled: null })],
      now,
    );

    expect(classes.length).toBe(1);
    expect(classes[0].room).toBe('Aula 204');
    expect(classes[0].live).toBe(true);
    // An enrollment that could not be read is left out, not shown as 0 students.
    expect('studentsCount' in classes[0]).toBe(false);
  });

  it('titles pending corrections with the roadmap name, closest professor deadline first', () => {
    const overview = [
      course('c1', {
        pendingByContent: [
          {
            contentId: 'k1',
            challengeId: 'ch1',
            pending: 2,
            nextDueAt: null,
            nextTeacherDueAt: '2026-11-25T10:00:00Z',
          },
          {
            contentId: 'k2',
            challengeId: 'ch2',
            pending: 4,
            nextDueAt: null,
            nextTeacherDueAt: '2026-11-19T10:00:00Z',
          },
          { contentId: 'k3', pending: 0, nextDueAt: null },
        ],
      }),
    ];
    const names = challengeNames(
      new Map([['c1', roadmap([{ name: 'Consultas con JOIN', challengeId: 'ch2' }])]]),
    );

    const items = pendingCorrections(overview, names, 'Sin nombre');

    expect(items.map(item => [item.title, item.count])).toEqual([
      ['Consultas con JOIN', 4],
      ['Sin nombre', 2],
    ]);
  });

  it('counts ungraded answers and contents, and says nothing when no course could be read', () => {
    expect(ungradedTotals([course('c1', { pendingByContent: null })])).toBeNull();
    expect(
      ungradedTotals([
        course('c1', {
          pendingByContent: [
            { contentId: 'k1', pending: 3, nextDueAt: null },
            { contentId: 'k2', pending: 4, nextDueAt: null },
          ],
        }),
        course('c2', { pendingByContent: null }),
      ]),
    ).toEqual({ answers: 7, contents: 2 });
  });

  it('counts the attempts behind the pending answers, not the answers', () => {
    const quiz = course('c1', {
      pendingByContent: [
        { contentId: 'k1', challengeId: 'ch1', pending: 4, nextDueAt: null },
        { contentId: 'k2', challengeId: 'ch2', pending: 3, nextDueAt: null },
      ],
      // Four open answers of one student, three of another: one attempt each.
      pendingAttempts: new Map([
        ['k1', 1],
        ['k2', 1],
      ]),
    });

    expect(ungradedTotals([quiz])).toEqual({ answers: 2, contents: 2 });
    expect(pendingCorrections([quiz], new Map(), 'Sin título').map(row => row.count)).toEqual([
      1, 1,
    ]);
  });

  it('writes an appeal as the grade before it over the maximum, oldest first, with no student', () => {
    const appeals = pendingAppeals([
      course('c1', {
        pendingAppeals: [
          {
            appealId: 'a2',
            statement: 'Observable',
            points: 100,
            previousPoints: 45,
            createdAt: '2026-11-17T00:00:00Z',
          } as never,
          {
            appealId: 'a1',
            statement: 'LEFT JOIN',
            points: 100,
            previousPoints: 60,
            createdAt: '2026-11-15T00:00:00Z',
          } as never,
        ],
      }),
    ]);

    expect(`${appeals[0].points}/${appeals[0].max}`).toBe('60/100');
    expect(appeals[0].statement).toBe('LEFT JOIN');
    expect(Object.keys(appeals[0])).not.toContain('student');
  });

  it('lists the courses with appeals, how many and the oldest, oldest first', () => {
    const appeal = (createdAt: string): never => ({ appealId: createdAt, createdAt }) as never;
    const courses = appealCourses([
      course('c1', { pendingAppeals: [appeal('2026-11-20T00:00:00Z')] }),
      course('c2'),
      course('c3', {
        pendingAppeals: [appeal('2026-11-18T00:00:00Z'), appeal('2026-11-16T00:00:00Z')],
      }),
    ]);

    expect(courses.map(entry => [entry.courseId, entry.count])).toEqual([
      ['c3', 2],
      ['c1', 1],
    ]);
    expect(courses[0].oldestAt?.toISOString()).toBe('2026-11-16T00:00:00.000Z');
  });

  it('groups every challenge to grade by course, the course due first on top', () => {
    const item = (contentId: string, pending: number, nextDueAt: string | null): never =>
      ({ contentId, challengeId: contentId, pending, nextDueAt }) as never;
    const groups = correctionsByCourse(
      [
        course('c1', {
          pendingByContent: [item('q1', 4, '2026-11-28T00:00:00Z'), item('q2', 0, null)],
          // Four answers of one student: one attempt.
          pendingAttempts: new Map([['q1', 1]]),
        }),
        course('c2'),
        course('c3', {
          pendingByContent: [
            item('q3', 1, '2026-11-25T00:00:00Z'),
            item('q4', 2, null),
            item('q5', 1, '2026-11-26T00:00:00Z'),
          ],
        }),
      ],
      new Map(),
      'Sin nombre',
    );

    expect(groups.map(group => group.courseId)).toEqual(['c3', 'c1']);
    // Every challenge, not the two the widget shows.
    expect(groups[0].items.map(entry => entry.challengeId)).toEqual(['q3', 'q5', 'q4']);
    expect(groups[1].items.map(entry => [entry.challengeId, entry.count])).toEqual([['q1', 1]]);
  });

  it('lists the courses with enrollment requests, oldest request first', () => {
    const courses = enrollmentCourses([
      { courseId: 'c1', course: 'Uno', pending: 3, oldestAt: new Date('2026-11-20') },
      { courseId: 'c2', course: 'Dos', pending: 1, oldestAt: new Date('2026-11-10') },
    ]);

    expect(courses.map(entry => [entry.courseId, entry.count])).toEqual([
      ['c2', 1],
      ['c1', 3],
    ]);
  });

  it('puts RED first, then the longest without activity, and leaves GREEN out', () => {
    const entries: AtRiskEntry[] = [
      {
        courseId: 'c1',
        course: 'C1',
        student: student('s1', 'YELLOW', { lastActivityAt: '2026-11-10T00:00:00Z' }),
        maxLives: 3,
      },
      {
        courseId: 'c1',
        course: 'C1',
        student: student('s2', 'RED', { lastActivityAt: '2026-11-16T00:00:00Z' }),
        maxLives: 3,
      },
      {
        courseId: 'c1',
        course: 'C1',
        student: student('s3', 'RED', { lastActivityAt: '2026-11-09T00:00:00Z' }),
        maxLives: 3,
      },
      { courseId: 'c1', course: 'C1', student: student('s4', 'GREEN'), maxLives: 3 },
    ];

    expect(mostAtRisk(entries, 4).map(entry => entry.student.studentId)).toEqual([
      's3',
      's2',
      's1',
    ]);
  });

  it('maps RED to high, keeps the previous level («empeoró») and current over maximum lives', () => {
    const [worse] = atRiskStudents(
      [
        {
          courseId: 'c1',
          course: 'Base de Datos I',
          student: student('s1', 'RED', { previousRiskLevel: 'YELLOW', currentLives: 1 }),
          maxLives: 3,
        },
      ],
      new Map([['s1', 'Tomás Giménez']]),
      'Sin nombre',
    );

    expect(worse.risk).toBe('high');
    expect(worse.previousRisk).toBe('medium');
    expect(`${worse.lives} de ${worse.maxLives}`).toBe('1 de 3');
    expect(worse.name).toBe('Tomás Giménez');
  });

  it('counts the challenges closing from now to Sunday, and is null when no roadmap was read', () => {
    const map = new Map<string, Roadmap | null>([
      [
        'c1',
        roadmap([
          {
            name: 'Cierra el viernes',
            challengeId: 'a',
            until: new Date(2026, 10, 20, 23, 0).toISOString(),
          },
          {
            name: 'Cerró ayer',
            challengeId: 'b',
            until: new Date(2026, 10, 17, 23, 0).toISOString(),
          },
          {
            name: 'Cierra el lunes',
            challengeId: 'c',
            until: new Date(2026, 10, 23, 9, 0).toISOString(),
          },
          { name: 'Material', until: new Date(2026, 10, 20, 9, 0).toISOString() },
        ]),
      ],
      ['c2', null],
    ]);

    expect(closingThisWeek(map, now)).toBe(1);
    expect(closingThisWeek(new Map([['c1', null]]), now)).toBeNull();
  });
});
