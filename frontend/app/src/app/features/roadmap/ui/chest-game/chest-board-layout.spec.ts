import { describe, expect, it } from 'vitest';
import { chestCardHeight } from './chest-board-layout';

describe('chest board layout', () => {
  it('reserves the result space before sizing the four rows', () => {
    expect(chestCardHeight(500, 180, 7, 28, 4, 700)).toBe(75);
    expect(chestCardHeight(500, 100, 7, 28, 4, 700)).toBe(95);
  });

  it('fits narrow boards by width and keeps usable targets in extreme heights', () => {
    expect(chestCardHeight(600, 100, 5, 28, 4, 280)).toBe(51);
    expect(chestCardHeight(200, 180, 5, 28, 4, 280)).toBe(44);
  });

  it('caps large cards and supports the two-row landscape board', () => {
    expect(chestCardHeight(1000, 100, 7, 28, 4, 1000)).toBe(96);
    expect(chestCardHeight(220, 80, 14, 28, 4, 1000)).toBe(64);
  });
});
