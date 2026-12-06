import { formatIsoDay } from '../../../core/format';

import {
  StudentCourse,
  courseCategoryOf,
  filterStudentCourses,
  freeLivesOf,
  toStudentCourse,
} from './student-courses.models';

const dateFormatter = (
  locale = 'es-AR',
): { date: (value: string, timeZone?: string) => string } => ({
  date: (value: string, _timeZone?: string): string => formatIsoDay(value, locale) ?? value,
});

function course(partial: Partial<StudentCourse> & { id: string }): StudentCourse {
  return {
    name: partial.id,
    subject: partial.id,
    period: '01/03/2026 – 30/06/2026',
    startDate: '2026-03-01',
    endDate: '2026-06-30',
    active: true,
    status: 'ACTIVE',
    ...partial,
  };
}

describe('freeLivesOf (#2434)', () => {
  it('takes the held lives out of the current ones', () => {
    expect(freeLivesOf({ lives: 3, reservedLives: 1 })).toBe(2);
    expect(freeLivesOf({ lives: 3, reservedLives: 3 })).toBe(0);
  });

  it('counts every life as free when none is held', () => {
    expect(freeLivesOf({ lives: 2 })).toBe(2);
  });

  it('never goes below zero when the holds outnumber the current lives', () => {
    expect(freeLivesOf({ lives: 1, reservedLives: 2 })).toBe(0);
  });
});

describe('toStudentCourse', () => {
  it('writes the period with the formatter it is given', () => {
    const cohort = {
      id: 'c-1',
      courseBaseName: 'Programación IV',
      status: 'ACTIVE' as const,
      startDate: '2026-03-01',
      endDate: '2026-06-30',
    };
    expect(
      toStudentCourse(cohort, null, undefined, undefined, null, 'en', dateFormatter('en')).period,
    ).toBe('03/01/2026 – 06/30/2026');
  });

  it('maps the cohort id, name, period and active status', () => {
    expect(
      toStudentCourse(
        {
          id: 'c-1',
          courseBaseName: 'Programación IV',
          status: 'ACTIVE',
          startDate: '2026-03-01',
          endDate: '2026-06-30',
        },
        null,
        undefined,
        undefined,
        null,
        'es-AR',
        dateFormatter(),
      ),
    ).toEqual({
      id: 'c-1',
      name: 'Programación IV',
      subject: 'Programación IV',
      period: '01/03/2026 – 30/06/2026',
      startDate: '2026-03-01',
      endDate: '2026-06-30',
      active: true,
      status: 'ACTIVE',
      description: undefined,
      color: undefined,
      modality: undefined,
      startTime: undefined,
      endTime: undefined,
      classroom: undefined,
      tags: undefined,
      stats: undefined,
      professors: undefined,
      sections: undefined,
    });
  });

  it('treats non-active cohorts as history', () => {
    const archived = toStudentCourse(
      {
        id: 'c-2',
        courseBaseName: 'Legislación',
        status: 'ARCHIVED',
        startDate: '2025-03-01',
        endDate: '2025-06-30',
      },
      null,
      undefined,
      undefined,
      null,
      'es-AR',
      dateFormatter(),
    );

    expect(archived.active).toBe(false);
    expect(archived.status).toBe('ARCHIVED');
  });

  it('maps accounting stats, custom display name and settings correctly', () => {
    const mapped = toStudentCourse(
      {
        id: 'c-10',
        courseBaseName: 'Base Name',
        status: 'ACTIVE',
        startDate: '2026-03-01',
        endDate: '2026-06-30',
        settings: {
          displayName: 'Custom Course Name',
          description: 'A rich course description',
          color: '#3b82f6',
          modality: 'VIRTUAL',
          professors: [{ name: 'Prof. Casamayor', email: 'usuario77@example.com' }],
          sections: [{ id: 'sec-1', title: 'Unidad 1', activitiesCount: 5 }],
        },
      },
      {
        lives: 3,
        maxLives: 5,
        coins: 1250,
        level: 4,
        currentXp: 350,
        levelXp: 500,
      },
      undefined,
      undefined,
      undefined,
      'es-AR',
      dateFormatter(),
    );

    expect(mapped.name).toBe('Custom Course Name');
    expect(mapped.description).toBe('A rich course description');
    expect(mapped.color).toBe('#3b82f6');
    expect(mapped.modality).toBe('VIRTUAL');
    expect(mapped.stats).toEqual({
      lives: 3,
      maxLives: 5,
      coins: 1250,
      xp: null,
      level: 4,
      currentXp: 350,
      levelXp: 500,
    });
    expect(mapped.professors).toEqual([{ name: 'Prof. Casamayor', email: 'usuario77@example.com' }]);
    expect(mapped.sections).toEqual([{ id: 'sec-1', title: 'Unidad 1', activitiesCount: 5 }]);
  });

  it('keeps an unparseable date as received', () => {
    const mapped = toStudentCourse(
      {
        id: 'c-3',
        courseBaseName: 'X',
        status: 'ACTIVE',
        startDate: 'sin fecha',
        endDate: '2026-06-30',
      },
      null,
      undefined,
      undefined,
      null,
      'es-AR',
      dateFormatter(),
    );

    expect(mapped.period).toBe('sin fecha – 30/06/2026');
  });
});

describe('filterStudentCourses', () => {
  const courses: readonly StudentCourse[] = [
    course({ id: 'b', name: 'Metodología de Sistemas II', active: true }),
    course({ id: 'a', name: 'Gestión de Desarrollo de Software', active: true }),
    course({ id: 'o', name: 'Curso Viejo', active: false }),
  ];

  const ids = (list: readonly StudentCourse[]): string[] => list.map(item => item.id);

  it('orders the names by name the way the given language does', () => {
    const named = [
      course({ id: 'nu', name: 'Ñu' }),
      course({ id: 'nube', name: 'Nube' }),
      course({ id: 'oso', name: 'Oso' }),
    ];

    expect(ids(filterStudentCourses(named, 'all', 'name', undefined, 'es-AR'))).toEqual([
      'nube',
      'nu',
      'oso',
    ]);
    expect(ids(filterStudentCourses(named, 'all', 'name', undefined, 'en'))).toEqual([
      'nu',
      'nube',
      'oso',
    ]);
  });

  it('keeps active courses on the En curso tab', () => {
    expect(ids(filterStudentCourses(courses, 'active', 'recent'))).toEqual(['b', 'a']);
  });

  it('keeps inactive courses on the Historial tab', () => {
    expect(ids(filterStudentCourses(courses, 'history', 'recent'))).toEqual(['o']);
  });

  it('keeps everything on the Todas tab', () => {
    expect(ids(filterStudentCourses(courses, 'all', 'recent'))).toEqual(['b', 'a', 'o']);
  });

  it('sorts by name', () => {
    expect(ids(filterStudentCourses(courses, 'all', 'name'))).toEqual(['o', 'a', 'b']);
  });

  it('sorts by recent access timestamp descending', () => {
    const timestamps = { b: 1000, a: 5000, o: 3000 };
    expect(ids(filterStudentCourses(courses, 'all', 'recent', timestamps))).toEqual([
      'a',
      'o',
      'b',
    ]);
  });
});

describe('courseCategoryOf', () => {
  it('gives a course the same kit category every time, from 1 to 8', () => {
    const ids = ['c-1', 'c-2', '534177d8-ff5e-4701-889b-05a861596ea9', ''];
    for (const id of ids) {
      const category = courseCategoryOf(id);
      expect(category).toBe(courseCategoryOf(id));
      expect(category).toBeGreaterThanOrEqual(1);
      expect(category).toBeLessThanOrEqual(8);
    }
    expect(new Set(['a', 'b', 'c', 'd', 'e'].map(courseCategoryOf)).size).toBeGreaterThan(1);
  });
});
