import {
  CohortRole,
  CohortStatus,
  CourseCohortItem,
} from '../../courses/data-access/course-cohort.models';
import { sortCohortsForPicker } from './cohort-picker-order';

function cohort(id: string, status: CohortStatus): CourseCohortItem {
  return {
    id,
    courseBaseName: id,
    status,
    startDate: '2026-03-01',
    endDate: '2026-07-31',
    professorRole: CohortRole.Professor,
  };
}

describe('sortCohortsForPicker', () => {
  it('puts active cohorts first, then drafts, then archived', () => {
    const sorted = sortCohortsForPicker([
      cohort('archived', 'ARCHIVED'),
      cohort('draft', 'DRAFT'),
      cohort('active', 'ACTIVE'),
    ]);

    expect(sorted.map(c => c.id)).toEqual(['active', 'draft', 'archived']);
  });

  it('keeps the backend order among cohorts with the same status', () => {
    const sorted = sortCohortsForPicker([
      cohort('a2', 'ACTIVE'),
      cohort('d1', 'DRAFT'),
      cohort('a1', 'ACTIVE'),
    ]);

    expect(sorted.map(c => c.id)).toEqual(['a2', 'a1', 'd1']);
  });

  it('does not mutate the input array', () => {
    const input = [cohort('d', 'DRAFT'), cohort('a', 'ACTIVE')];

    sortCohortsForPicker(input);

    expect(input.map(c => c.id)).toEqual(['d', 'a']);
  });
});
