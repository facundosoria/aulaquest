import { describe, expect, it } from 'vitest';

import { pickPageSize } from './page-size-menu';

describe('pickPageSize', () => {
  it('accepts a typed size like 35', () => {
    expect(pickPageSize(10, '35')).toBe(35);
  });

  it.each(['0', '101', '2.5', 'abc'])('falls back (null) on %s', raw => {
    expect(pickPageSize(10, raw)).toBeNull();
  });

  it('returns null when the size equals the current one', () => {
    expect(pickPageSize(10, '10')).toBeNull();
  });
});
