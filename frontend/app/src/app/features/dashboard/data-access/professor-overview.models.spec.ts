import type { CourseCohortItem } from '../../courses/data-access/course-cohort.models';
import {
  ProfessorCourseOverview,
  professorTotals,
  runningCoursesFirst,
} from './professor-overview.models';

const course = (over: Partial<ProfessorCourseOverview>): ProfessorCourseOverview => ({
  id: 'a',
  name: 'Curso A',
  active: null,
  enrolled: null,
  pendingChallenges: null,
  answersContentId: null,
  nextDueAt: null,
  appeals: null,
  requests: null,
  ...over,
});

describe('professorTotals', () => {
  it('sums every course and keeps the closest deadline of the pending challenges', () => {
    const totals = professorTotals([
      course({ id: 'a', pendingChallenges: 2, nextDueAt: '2026-11-09T00:00:00Z', appeals: 0 }),
      course({ id: 'b', pendingChallenges: 1, nextDueAt: '2026-11-05T00:00:00Z', appeals: 1 }),
      course({ id: 'c', pendingChallenges: 0, nextDueAt: '2026-11-04T00:00:00Z' }),
    ]);
    expect(totals.challenges).toBe(3);
    expect(totals.firstDue).toBe('2026-11-05T00:00:00Z');
    expect(totals.appeals).toBe(1);
  });

  it('leaves out what no course could read and counts activity only where it is known', () => {
    const totals = professorTotals([
      course({ id: 'a', active: 6, enrolled: 8 }),
      course({ id: 'b', active: null, enrolled: 30 }),
      course({ id: 'c', active: 0, enrolled: 0 }),
    ]);
    expect(totals.requests).toBeNull();
    expect(totals.active).toBe(6);
    expect(totals.enrolled).toBe(8);
  });
});

describe('runningCoursesFirst', () => {
  const cohort = (id: string, startDate: string, endDate: string): CourseCohortItem =>
    ({ id, startDate, endDate }) as CourseCohortItem;

  it('puts the courses being taught today before the next term and the finished ones', () => {
    const ordered = runningCoursesFirst(
      [
        cohort('next-term', '2027-03-08', '2027-07-02'),
        cohort('started-today', '2026-11-23', '2027-03-23'),
        cohort('finished', '2026-03-01', '2026-07-01'),
        cohort('running', '2026-11-14T00:00:00Z', '2027-04-14T00:00:00Z'),
      ],
      '2026-11-23',
    );
    expect(ordered.map(item => item.id)).toEqual([
      'started-today',
      'running',
      'next-term',
      'finished',
    ]);
  });

  it('keeps a course running on its last day', () => {
    const ordered = runningCoursesFirst(
      [cohort('later', '2027-01-01', '2027-06-01'), cohort('last-day', '2026-08-01', '2026-11-23')],
      '2026-11-23',
    );
    expect(ordered[0].id).toBe('last-day');
  });
});
