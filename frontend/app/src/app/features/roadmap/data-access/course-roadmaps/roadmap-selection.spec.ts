import { describe, expect, it } from 'vitest';

import type { CourseRoadmap } from './course-roadmaps.models';
import { rankingRoadmapSelection } from './roadmap-selection';

const roadmap = (roadmapId: string, isPrimary = false): CourseRoadmap => ({
  roadmapId,
  courseId: 'course',
  name: roadmapId,
  isPrimary,
  progressScope: 'COURSE',
  archived: false,
  createdAt: '2026-11-01T00:00:00Z',
});

describe('rankingRoadmapSelection', () => {
  const choices = [roadmap('secondary'), roadmap('primary', true)];

  it('keeps the student selection while it remains in the supplied choices', () => {
    expect(rankingRoadmapSelection(choices, true, 'secondary')).toBe('secondary');
  });

  it('falls back to the primary when the selected roadmap is no longer available', () => {
    expect(rankingRoadmapSelection(choices, true, 'removed')).toBe('primary');
  });

  it('falls back to the first choice when no primary is supplied', () => {
    expect(rankingRoadmapSelection([roadmap('first'), roadmap('next')], true, '')).toBe('first');
  });

  it('returns no student selection for an empty list', () => {
    expect(rankingRoadmapSelection([], true, 'removed')).toBe('');
  });

  it('keeps a staff selection while it remains available', () => {
    expect(rankingRoadmapSelection(choices, false, 'secondary')).toBe('secondary');
  });

  it('keeps the course-wide staff view instead of automatically selecting the primary', () => {
    expect(rankingRoadmapSelection(choices, false, '')).toBe('');
    expect(rankingRoadmapSelection(choices, false, 'removed')).toBe('');
  });
});
