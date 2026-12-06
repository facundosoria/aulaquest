import { describe, expect, it } from 'vitest';

import { RoadmapSelection } from './roadmap-selection';

describe('RoadmapSelection', () => {
  it('starts on the primary roadmap', () => {
    const selection = new RoadmapSelection();
    expect(selection.selected()).toBeNull();
    expect(selection.roadmapIdFor('course-a')).toBeNull();
  });

  it('returns the selected roadmap only for its own course', () => {
    const selection = new RoadmapSelection();
    selection.select('course-a', 'roadmap-a');
    expect(selection.roadmapIdFor('course-a')).toBe('roadmap-a');
    expect(selection.roadmapIdFor('course-b')).toBeNull();
  });

  it('replaces the previous course selection', () => {
    const selection = new RoadmapSelection();
    selection.select('course-a', 'roadmap-a');
    selection.select('course-b', 'roadmap-b');
    expect(selection.roadmapIdFor('course-a')).toBeNull();
    expect(selection.roadmapIdFor('course-b')).toBe('roadmap-b');
  });

  it('clears the previous selection when returning to the primary roadmap', () => {
    const selection = new RoadmapSelection();
    selection.select('course-a', 'roadmap-a');
    selection.select('course-a', null);
    expect(selection.selected()).toBeNull();
    expect(selection.roadmapIdFor('course-a')).toBeNull();
  });
});
