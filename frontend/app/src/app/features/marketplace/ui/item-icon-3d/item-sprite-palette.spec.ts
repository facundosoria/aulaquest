import { describe, expect, it, vi } from 'vitest';

import { itemSpriteMarkup, parsePixelRuns, tintRamp } from './item-sprite';

vi.mock('@2026-p4-fe/ui', async importOriginal => {
  const kit = await importOriginal<typeof import('@2026-p4-fe/ui')>();
  return {
    ...kit,
    // Simulate a kit upgrade that changes the azure palette without changing its public API.
    applyItemVariant: (
      ...[markup, kind, variant]: Parameters<typeof kit.applyItemVariant>
    ): string => kit.applyItemVariant(markup, kind, variant === 'azure' ? 'emerald' : variant),
  };
});

describe('item tint compatibility with kit palette updates', () => {
  it('derives recolouring slots from the installed kit rather than copied azure hexes', () => {
    const tinted = parsePixelRuns(itemSpriteMarkup('shield', 2, '#e03131') ?? '');
    expect(tinted.some(run => tintRamp('#e03131').includes(run.color))).toBe(true);
  });
});
