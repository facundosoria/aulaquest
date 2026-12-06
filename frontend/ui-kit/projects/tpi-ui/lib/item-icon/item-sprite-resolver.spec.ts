import { describe, expect, it } from 'vitest';
import { resolveItemSprite, resolveItemSpriteName } from './item-sprite-resolver';
import { ITEM_SPRITES } from './item-sprites';
import {
  applyItemVariant,
  isItemIconTint,
  ITEM_ICON_VARIANT_KINDS,
  ITEM_ICON_VARIANTS,
} from './item-variants';
import { ItemKind } from './item-icon.models';

describe('shared item sprite resolution', () => {
  it.each<[ItemKind, number | undefined, string]>([
    ['shield', 9, 'shield4'],
    ['shield', 0, 'shield1'],
    ['shield', 2.6, 'shield3'],
    ['heart', NaN, 'heart1'],
    ['xp-boost', Infinity, 'xp-boost1'],
    ['coins-boost', undefined, 'coins-boost1'],
    ['chest-emerald', 4, 'chest-emerald'],
    ['ai-token', 4, 'ai-token'],
  ])('resolves %s at tier %s to %s', (kind, tier, expected) => {
    expect(resolveItemSpriteName(kind, tier)).toBe(expected);
    expect(resolveItemSprite(kind, { tier })).toBe(ITEM_SPRITES[expected]);
  });

  it('keeps all untinted named variants identical to existing sprite data', () => {
    for (const kind of ITEM_ICON_VARIANT_KINDS) {
      for (const variant of ITEM_ICON_VARIANTS) {
        const source = ITEM_SPRITES[resolveItemSpriteName(kind, 2)];
        expect(resolveItemSprite(kind, { tier: 2, variant })).toBe(
          applyItemVariant(source, kind, variant),
        );
      }
    }
  });

  it('preserves geometry, gem details and semantic accents without render-only geometry', () => {
    for (const kind of ['chest-emerald', 'chest-hearts', 'ai-token', 'shield'] as const) {
      const source = resolveItemSprite(kind);
      const tinted = resolveItemSprite(kind, { tint: '#12ab34' });
      expect(tinted).not.toBe(source);
      expect(tinted).not.toMatch(/clipPath|stroke|<g|<defs/);
      expect([...tinted.matchAll(/d="([^"]+)"/g)].map(match => match[1])).toEqual(
        [...source.matchAll(/d="([^"]+)"/g)].map(match => match[1]),
      );
    }
    const emerald = resolveItemSprite('chest-emerald', { tint: '#12ab34' });
    for (const fill of ['#3cd30d', '#75f01b', '#c0ff34'])
      expect(emerald).toContain(`fill="${fill}"`);
    const hearts = resolveItemSprite('chest-hearts', { tint: '#12ab34' });
    for (const fill of ['#94091e', '#f0323c']) expect(hearts).toContain(`fill="${fill}"`);
  });

  it('validates exact hex strings, normalizes case, and falls back for unknown variants', () => {
    expect(isItemIconTint('#12AB34')).toBe(true);
    for (const value of [undefined, null, '#abc', '#123456\n', '<svg/>', 42])
      expect(isItemIconTint(value)).toBe(false);
    expect(resolveItemSprite('shield', { tint: '#12AB34' })).toBe(
      resolveItemSprite('shield', { tint: '#12ab34' }),
    );
    expect(resolveItemSprite('shield', { variant: 'unknown' as never })).toBe(
      ITEM_SPRITES['shield1'],
    );
    expect(resolveItemSprite('shield', { variant: 'unknown' as never, tint: '#12ab34' })).toBe(
      resolveItemSprite('shield', { tint: '#12ab34' }),
    );
    expect(resolveItemSprite('unknown' as ItemKind)).toBe('');
    expect(resolveItemSprite('__proto__' as ItemKind)).toBe('');
    expect(resolveItemSprite('__proto__' as ItemKind, { tint: '#12ab34' })).toBe('');
  });
});
