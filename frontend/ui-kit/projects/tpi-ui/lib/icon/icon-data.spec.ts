import { describe, expect, it } from 'vitest';
import { PIXEL_ICONS } from './icon-data';

/** Read non-overlapping clockwise scanline rectangles emitted for the pixel arrows. */
function arrowCells(path: string): Set<string> {
  const cells = new Set<string>();
  const pattern = /M(\d+) (\d+)h(\d+)v1h-(\d+)z/g;
  const rectangles = [...path.matchAll(pattern)];
  expect(rectangles.map(match => match[0]).join('')).toBe(path);
  for (const [, rawX, rawY, rawWidth, reverseWidth] of rectangles) {
    expect(rawWidth).toBe(reverseWidth);
    for (let x = +rawX; x < +rawX + +rawWidth; x++) {
      const cell = `${x},${rawY}`;
      expect(cells.has(cell)).toBe(false);
      cells.add(cell);
    }
  }
  return cells;
}

describe('pixel arrow geometry', () => {
  it('keeps the horizontal shafts joined to the heads without cancellation gaps', () => {
    for (const name of ['arrow-left', 'arrow-right'] as const) {
      const cells = arrowCells(PIXEL_ICONS[name]);
      for (let y = 11; y <= 12; y++)
        for (let x = 4; x < 20; x++) expect(cells.has(`${x},${y}`)).toBe(true);
    }
  });
  it('keeps the vertical shafts joined to the heads', () => {
    for (const name of ['arrow-up', 'arrow-down'] as const) {
      const cells = arrowCells(PIXEL_ICONS[name]);
      for (let x = 11; x <= 12; x++)
        for (let y = 4; y < 20; y++) expect(cells.has(`${x},${y}`)).toBe(true);
    }
  });
});
