import { describe, expect, it } from 'vitest';

import {
  CHEST_ICON_KINDS,
  chestIconOf,
  chestVariantForShape,
  pickableChestVariants,
} from './chest-icon';

describe('chestIconOf', () => {
  it('draws the classic chest while the backend does not send an icon', () => {
    expect(chestIconOf({})).toEqual({ shape: 1, kind: 'chest', variant: 'default' });
    expect(chestIconOf(null)).toEqual({ shape: 1, kind: 'chest', variant: 'default' });
  });

  it('maps every stored shape to its kit drawing, in order', () => {
    const kinds = CHEST_ICON_KINDS.map((_, index) => chestIconOf({ iconShape: index + 1 }).kind);

    expect(kinds).toEqual([
      'chest',
      'chest-cheap',
      'chest-iron',
      'chest-emerald',
      'chest-coins',
      'chest-hearts',
    ]);
  });

  it('brings a shape out of range into the drawings the kit has', () => {
    expect(chestIconOf({ iconShape: 99 }).kind).toBe('chest-hearts');
    expect(chestIconOf({ iconShape: 0 }).kind).toBe('chest');
  });

  it('keeps a known colour and falls back to default on an unknown one', () => {
    expect(chestIconOf({ iconVariant: 'emerald' }).variant).toBe('emerald');
    expect(chestIconOf({ iconVariant: 'gold' }).variant).toBe('default');
  });

  it('keeps a stored colour even when the picker does not offer it for that shape', () => {
    expect(chestIconOf({ iconShape: 1, iconVariant: 'amber' }).variant).toBe('amber');
  });
});

describe('pickableChestVariants', () => {
  const ALL = ['default', 'azure', 'amethyst', 'amber', 'emerald', 'crimson'];
  const without = (variant: string): string[] => ALL.filter(option => option !== variant);

  it('leaves out the colour that repeats the artwork of each drawing', () => {
    expect(pickableChestVariants(1)).toEqual(without('amber'));
    expect(pickableChestVariants(4)).toEqual(without('emerald'));
    expect(pickableChestVariants(5)).toEqual(without('amber'));
    expect(pickableChestVariants(6)).toEqual(without('crimson'));
  });

  it('offers every colour on the drawings without a lookalike', () => {
    expect(pickableChestVariants(2)).toEqual(ALL);
    expect(pickableChestVariants(3)).toEqual(ALL);
  });
});

describe('chestVariantForShape', () => {
  it('keeps the colour when the new shape offers it', () => {
    expect(chestVariantForShape(2, 'amber')).toBe('amber');
    expect(chestVariantForShape(1, 'emerald')).toBe('emerald');
  });

  it('goes back to default when the new shape hides it', () => {
    expect(chestVariantForShape(1, 'amber')).toBe('default');
    expect(chestVariantForShape(4, 'emerald')).toBe('default');
    expect(chestVariantForShape(6, 'crimson')).toBe('default');
  });
});
