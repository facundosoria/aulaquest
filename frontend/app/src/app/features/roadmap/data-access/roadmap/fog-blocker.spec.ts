import { describe, expect, it } from 'vitest';
import { nearestVisibleBlocker } from './fog-blocker';

/** previous: node -> the requirement missing behind it. */
const chain =
  (previous: Record<string, string>) =>
  (id: string): string | undefined =>
    previous[id];

describe('nearestVisibleBlocker', () => {
  it('names the requirement itself when the student can see it', () => {
    const visible = new Set(['b']);
    expect(nearestVisibleBlocker('b', id => visible.has(id), chain({}))).toBe('b');
  });

  it('walks back past locked requirements to the first one the student can see', () => {
    // c waits for b, b waits for a: b is locked (hidden), a is the one to do
    const visible = new Set(['a']);
    expect(nearestVisibleBlocker('b', id => visible.has(id), chain({ b: 'a' }))).toBe('a');
  });

  it('crosses several hidden nodes', () => {
    const visible = new Set(['a']);
    const previous = { d: 'c', c: 'b', b: 'a' };
    expect(nearestVisibleBlocker('d', id => visible.has(id), chain(previous))).toBe('a');
  });

  it('has nothing to name when the chain ends on hidden nodes', () => {
    expect(nearestVisibleBlocker('b', () => false, chain({ b: 'a' }))).toBeUndefined();
  });

  it('has nothing to name when there is no requirement', () => {
    expect(nearestVisibleBlocker(undefined, () => true, chain({}))).toBeUndefined();
  });

  it('does not loop forever on a cycle of hidden nodes', () => {
    expect(nearestVisibleBlocker('a', () => false, chain({ a: 'b', b: 'a' }))).toBeUndefined();
  });
});
