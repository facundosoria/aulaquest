import { describe, expect, it } from 'vitest';

import type { CourseRoadmap } from '../../../roadmap/data-access/course-roadmaps/course-roadmaps.models';
import { rankingRoadmapSelection } from './ranking-page.component';

const assignedRoadmaps: CourseRoadmap[] = [
  {
    roadmapId: 'r1',
    courseId: 'c1',
    name: 'Secondary',
    isPrimary: false,
    progressScope: 'ROADMAP',
    archived: false,
    createdAt: '',
    visibleToAll: false,
    groupIds: ['g1'],
  },
  {
    roadmapId: 'r2',
    courseId: 'c1',
    name: 'Main',
    isPrimary: true,
    progressScope: 'ROADMAP',
    archived: false,
    createdAt: '',
    visibleToAll: false,
    groupIds: ['g1'],
  },
];

describe('rankingRoadmapSelection', () => {
  it('selects the primary eligible roadmap for a student and honors another choice', () => {
    expect(rankingRoadmapSelection(assignedRoadmaps, true, '')).toBe('r2');
    expect(rankingRoadmapSelection(assignedRoadmaps, true, 'r1')).toBe('r1');
  });

  it('falls back to course ranking for students without eligible roadmaps', () => {
    expect(rankingRoadmapSelection([], true, '')).toBe('');
  });

  it('keeps staff on course ranking unless they choose an eligible roadmap', () => {
    expect(rankingRoadmapSelection(assignedRoadmaps, false, '')).toBe('');
    expect(rankingRoadmapSelection(assignedRoadmaps, false, 'r1')).toBe('r1');
  });
});
