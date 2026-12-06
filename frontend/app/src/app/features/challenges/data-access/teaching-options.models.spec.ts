import { CourseCohortDetail } from '../../courses/data-access/cohort-detail.models';
import { toTeachingOptions, validTeachingDestination } from './teaching-options.models';

const cohort = (overrides: Partial<CourseCohortDetail> = {}): CourseCohortDetail => ({
  id: 'cohort-1',
  courseBaseId: 'course-1',
  courseBaseName: 'Programming',
  status: 'ACTIVE',
  startDate: '2026-03-01',
  endDate: '2026-11-30',
  professorRole: 'PROFESSOR',
  ...overrides,
});

describe('teaching options', () => {
  it('deduplicates courses and cohorts without discarding another cohort of the same course', () => {
    const options = toTeachingOptions([cohort(), cohort(), cohort({ id: 'cohort-2' })]);
    expect(options.courses).toEqual([{ value: 'course-1', label: 'Programming' }]);
    expect(options.cohorts.length).toBe(2);
  });
  it('excludes archived, read-only, non-teaching and unresolved assignments', () => {
    expect(
      toTeachingOptions([
        cohort({ status: 'ARCHIVED' }),
        cohort({ professorRole: 'PROFESSOR_READ_ONLY' }),
        cohort({ professorRole: undefined }),
        cohort({ courseBaseId: '' }),
      ]).cohorts,
    ).toEqual([]);
  });
  it('accepts only matching route destinations, including legacy course-only context', () => {
    const options = toTeachingOptions([
      cohort(),
      cohort({ id: 'cohort-2', courseBaseId: 'course-2' }),
    ]);
    expect(validTeachingDestination(options, 'course-1', 'cohort-1')).toBe(true);
    expect(validTeachingDestination(options, 'course-1', undefined)).toBe(true);
    expect(validTeachingDestination(options, 'course-1', 'cohort-2')).toBe(false);
    expect(validTeachingDestination(options, 'unknown', 'cohort-1')).toBe(false);
    expect(validTeachingDestination(options, undefined, 'cohort-1')).toBe(false);
  });
});
