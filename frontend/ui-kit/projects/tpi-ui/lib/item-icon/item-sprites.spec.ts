import { describe, expect, it } from 'vitest';
import { ITEM_ICON_CHEST_KINDS } from './item-icon.models';
import { ITEM_SPRITES } from './item-sprites';

describe('item sprites', () => {
  it('has a sprite for every chest kind', () => {
    for (const kind of ITEM_ICON_CHEST_KINDS) expect(ITEM_SPRITES[kind]).toBeTruthy();
  });

  it('has every tier of the tiered items (shield 1-4, heart 1-3, boosts 1-3)', () => {
    const tiers: Record<string, number> = { shield: 4, heart: 3, 'xp-boost': 3, 'coins-boost': 3 };
    for (const [kind, max] of Object.entries(tiers)) {
      for (let tier = 1; tier <= max; tier++) {
        expect(ITEM_SPRITES[`${kind}${tier}`], `${kind}${tier}`).toBeTruthy();
      }
    }
  });

  it('only contains SVG path markup coloured with six-digit hex fills', () => {
    for (const [name, markup] of Object.entries(ITEM_SPRITES)) {
      expect(markup, name).toMatch(/<path /);
      expect(markup, name).not.toMatch(/<script|on\w+=/i);
      const fills = [...markup.matchAll(/fill="([^"]+)"/g)].map(match => match[1]);
      expect(fills.length, name).toBeGreaterThan(0);
      for (const fill of fills) expect(fill, name).toMatch(/^#[0-9a-f]{6}$/i);
    }
  });
});
