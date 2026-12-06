import { describe, expect, it } from 'vitest';
import { unreadCountText } from './unread-count';

describe('unreadCountText', () => {
  it('is empty for null, zero and negatives', () => {
    expect(unreadCountText(null)).toBe('');
    expect(unreadCountText(0)).toBe('');
    expect(unreadCountText(-3)).toBe('');
  });

  it('floors fractions and caps at 99+', () => {
    expect(unreadCountText(7.9)).toBe('7');
    expect(unreadCountText(0.5)).toBe('');
    expect(unreadCountText(99)).toBe('99');
    expect(unreadCountText(100)).toBe('99+');
  });
});
