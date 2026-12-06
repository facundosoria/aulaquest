import { describe, expect, it } from 'vitest';

import type { Activity } from '../../../roadmap/data-access/roadmap/roadmap.models';
import type { ResourceEntry } from '../../ui/section-resource-list/section-resource-list.component';
import { studentSegmentsOf } from './student-node-segments';

const node = (id: string): Activity => ({ id, name: id }) as unknown as Activity;
const entry = (key: string): ResourceEntry =>
  ({ key, content: { id: `content-${key}`, title: key } }) as unknown as ResourceEntry;

const keysOf = (segments: ReturnType<typeof studentSegmentsOf>): string[] =>
  segments.map(segment =>
    segment.kind === 'challenges'
      ? `C:${segment.nodes.map(n => n.id).join(',')}`
      : `R:${segment.entries.map(e => e.key).join(',')}`,
  );

describe('studentSegmentsOf', () => {
  it('follows the order of the roadmap, mixing readings and challenges', () => {
    const activities = [node('r1'), node('c1'), node('c2'), node('r2'), node('c3')];
    const segments = studentSegmentsOf(
      activities,
      [node('c1'), node('c2'), node('c3')],
      [entry('r1'), entry('r2')],
    );

    expect(keysOf(segments)).toEqual(['R:r1', 'C:c1,c2', 'R:r2', 'C:c3']);
  });

  it('keeps one run when the kind does not change', () => {
    const segments = studentSegmentsOf(
      [node('r1'), node('r2'), node('r3')],
      [],
      [entry('r3'), entry('r1'), entry('r2')],
    );

    // the order of the roadmap wins over the order the files came in
    expect(keysOf(segments)).toEqual(['R:r1,r2,r3']);
  });

  it('puts a file with no node at the end, with the readings when they close the list', () => {
    const segments = studentSegmentsOf(
      [node('c1'), node('r1')],
      [node('c1')],
      [entry('r1'), entry('loose')],
    );

    expect(keysOf(segments)).toEqual(['C:c1', 'R:r1,loose']);
  });

  it('puts a file with no node after a closing challenge, in a run of its own', () => {
    const segments = studentSegmentsOf(
      [node('r1'), node('c1')],
      [node('c1')],
      [entry('r1'), entry('loose')],
    );

    expect(keysOf(segments)).toEqual(['R:r1', 'C:c1', 'R:loose']);
  });

  it('lists every file when the unit has no activities', () => {
    expect(keysOf(studentSegmentsOf([], [], [entry('a'), entry('b')]))).toEqual(['R:a,b']);
  });

  it('is empty when there is nothing to list', () => {
    expect(studentSegmentsOf([node('m1')], [], [])).toEqual([]);
  });

  it('skips a node that is neither a challenge nor a reading', () => {
    expect(keysOf(studentSegmentsOf([node('m1'), node('r1')], [], [entry('r1')]))).toEqual([
      'R:r1',
    ]);
  });
});
