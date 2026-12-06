import { describe, expect, it } from 'vitest';

import { isSectionManagedInCourses } from './section-ownership';

describe('isSectionManagedInCourses', () => {
  it('identifies sections linked to Courses', () => {
    expect(isSectionManagedInCourses({ courseSectionId: 'courses-section' })).toBe(true);
  });

  it('does not classify unlinked or missing sections as Courses-managed', () => {
    expect(isSectionManagedInCourses({})).toBe(false);
    expect(isSectionManagedInCourses({ courseSectionId: '' })).toBe(false);
    expect(isSectionManagedInCourses(undefined)).toBe(false);
    expect(isSectionManagedInCourses(null)).toBe(false);
  });
});
