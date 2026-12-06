import { describe, expect, it } from 'vitest';

import { isLivesCapBlocked, livesCapOf } from './lives-cap';

const life = (livesGranted?: number | null): Parameters<typeof livesCapOf>[0] => ({
  itemType: 'LIFE',
  configuration: { livesGranted },
});

describe('livesCapOf', () => {
  it('never caps offers that are not lives or when the account is not loaded', () => {
    expect(livesCapOf({ itemType: 'BOOSTER' }, { currentLives: 3, maxLives: 3 })).toEqual({
      maxReached: false,
      room: null,
    });
    expect(livesCapOf(life(1), undefined)).toEqual({ maxReached: false, room: null });
    expect(livesCapOf(undefined, { currentLives: 3, maxLives: 3 }).maxReached).toBe(false);
  });

  it('blocks a life offer once the student has the maximum lives', () => {
    const cap = livesCapOf(life(1), { currentLives: 3, maxLives: 3 });

    expect(cap).toEqual({ maxReached: true, room: null });
    expect(isLivesCapBlocked(cap)).toBe(true);
  });

  it('blocks a life offer that grants more lives than are left to the maximum', () => {
    const cap = livesCapOf(life(3), { currentLives: 1, maxLives: 3 });

    expect(cap).toEqual({ maxReached: false, room: 2 });
    expect(isLivesCapBlocked(cap)).toBe(true);
  });

  it('lets a life offer through when all its lives fit', () => {
    const exact = livesCapOf(life(2), { currentLives: 1, maxLives: 3 });
    const defaultOne = livesCapOf(life(null), { currentLives: 2, maxLives: 3 });

    expect(exact.room).toBeNull();
    expect(isLivesCapBlocked(exact)).toBe(false);
    expect(defaultOne.room).toBeNull();
    expect(isLivesCapBlocked(defaultOne)).toBe(false);
  });
});
