import { describe, expect, it } from 'vitest';
import { groupUncoveredMessage, managementErrorKey } from './course-roadmaps-error-message';

describe('course roadmap management error messages', () => {
  it('resolves group-uncovered errors to available group names and falls back without them', () => {
    const translate = (key: string, params?: Record<string, string | number>): string =>
      `${key}${params ? `:${String(params['groups'])}` : ''}`;
    expect(
      groupUncoveredMessage(
        'roadmap.group-uncovered',
        { groupIds: ['g1', 'g2'] },
        [
          { id: 'g1', name: 'Group A' },
          { id: 'g2', name: 'Group B' },
        ],
        translate,
      ),
    ).toBe('courseRoadmaps.errors.groupUncoveredWithNames:Group A, Group B');
    expect(groupUncoveredMessage('roadmap.group-uncovered', {}, [], translate)).toBe(
      'courseRoadmaps.errors.groupUncovered',
    );
  });
  it.each([
    [0, 'network'],
    [401, 'session'],
    [403, 'forbidden'],
    [404, 'missing'],
    [409, 'conflict'],
    [400, 'validation'],
    [422, 'validation'],
    [429, 'limited'],
    [503, 'server'],
    [418, 'unknown'],
  ])('explains an unknown code with HTTP status %s', (status, reason) => {
    expect(managementErrorKey('FUTURE_CODE', status)).toBe(`courseRoadmaps.recovery.${reason}`);
  });

  it('preserves agreed name validation instead of masking it with a generic status', () => {
    expect(managementErrorKey('ROADMAP_NAME_TAKEN', 409)).toBe('courseRoadmaps.errors.nameTaken');
    expect(managementErrorKey('roadmap.name-taken', 409, true)).toBe(
      'courseRoadmaps.errors.nameTaken',
    );
  });

  it('keeps an archived clone destination distinct from the source course', () => {
    expect(managementErrorKey('ROADMAP_COURSE_ARCHIVED', 409, true)).toBe(
      'courseRoadmaps.clone.errors.courseArchived',
    );
  });
});
