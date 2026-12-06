import { describe, expect, it } from 'vitest';
import { idList, uniqueId } from './ids';

describe('a11y ids', () => {
  it('never repeats an id', () => {
    expect(uniqueId('generic-x')).not.toBe(uniqueId('generic-x'));
  });

  it('joins the ids that are set, in order, or returns null', () => {
    expect(idList('a-error', false, '', 'a-count')).toBe('a-error a-count');
    expect(idList(false, '')).toBeNull();
  });
});
