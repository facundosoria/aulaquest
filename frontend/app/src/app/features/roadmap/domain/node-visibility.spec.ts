import { describe, expect, it } from 'vitest';
import type { Section } from '../data-access/roadmap/roadmap.models';
import { isHiddenFromStudent, withoutHiddenFromStudent } from './node-visibility';

describe('isHiddenFromStudent', () => {
  it('shows a node by default and when it is available', () => {
    expect(isHiddenFromStudent({})).toBe(false);
    expect(isHiddenFromStudent({ available: true })).toBe(false);
    expect(isHiddenFromStudent({ available: true, challengeUnavailable: false })).toBe(false);
  });

  it('hides a node the teacher switched off', () => {
    expect(isHiddenFromStudent({ available: false })).toBe(true);
  });

  it('hides a node whose challenge the Motor archived', () => {
    expect(isHiddenFromStudent({ challengeUnavailable: true })).toBe(true);
  });
});

describe('withoutHiddenFromStudent', () => {
  it('drops only the hidden nodes and keeps the rest of the section as it is', () => {
    const section = {
      id: 's1',
      name: 'Unidad 1',
      activities: [
        { id: 'a', name: 'visible' },
        { id: 'b', name: 'off', available: false },
        { id: 'c', name: 'archived', challengeUnavailable: true },
        { id: 'd', name: 'on', available: true },
      ],
    } as unknown as Section;

    const visible = withoutHiddenFromStudent(section);

    expect(visible.activities.map(node => node.id)).toEqual(['a', 'd']);
    expect(visible.name).toBe('Unidad 1');
    // the original is not touched: the teacher's view still has every node
    expect(section.activities).toHaveLength(4);
  });
});
