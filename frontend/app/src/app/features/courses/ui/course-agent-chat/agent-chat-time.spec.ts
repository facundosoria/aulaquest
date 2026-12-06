import { describe, expect, it } from 'vitest';

import { messageInstant } from './agent-chat-time';

describe('messageInstant', () => {
  it('trims microseconds, which some browsers cannot read', () => {
    expect(messageInstant('2026-11-06T21:45:10.123456Z')).toBe('2026-11-06T21:45:10.123Z');
  });

  it('leaves a date without fractions as it is', () => {
    expect(messageInstant('2026-11-06T21:45:10Z')).toBe('2026-11-06T21:45:10Z');
  });

  it('gives nothing for a date it cannot read', () => {
    expect(messageInstant('not a date')).toBeNull();
  });
});
