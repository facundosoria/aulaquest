import { columnStickyTop } from './community-sticky-top';

describe('columnStickyTop', () => {
  const rem = 16;

  it('sticks one rem below the sticky header when the column fits', () => {
    expect(columnStickyTop({ view: 800, columnHeight: 300, rem, inset: 0 })).toBe(16);
    expect(columnStickyTop({ view: 800, columnHeight: 300, rem, inset: 120 })).toBe(136);
  });

  it('moves up by the part that does not fit, so the end of the column shows', () => {
    expect(columnStickyTop({ view: 600, columnHeight: 900, rem, inset: 0 })).toBe(-316);
  });

  it('does not let the sticky header shrink the room of a column that is taller than the view', () => {
    const withoutHeader = columnStickyTop({ view: 600, columnHeight: 900, rem, inset: 0 });
    expect(columnStickyTop({ view: 600, columnHeight: 900, rem, inset: 120 })).toBe(withoutHeader);
  });

  it('bottom-aligns a column that fits the view but not the room under the header', () => {
    // 600 - 120 - 2 * 16 = 448 of room: a 500px column cannot sit below the header.
    expect(columnStickyTop({ view: 600, columnHeight: 500, rem, inset: 120 })).toBe(84);
  });
});
