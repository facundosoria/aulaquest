import { describe, expect, it } from 'vitest';

import { humanDuration } from './human-duration';

describe('humanDuration', () => {
  it.each([
    [null, null],
    [30, { unit: 'seconds', count: 30 }],
    [600, { unit: 'minutes', count: 10 }],
    [7200, { unit: 'hours', count: 2 }],
    [172800, { unit: 'days', count: 2 }],
  ])('formats %s', (seconds, expected) => {
    expect(humanDuration(seconds)).toEqual(expected);
  });
});
