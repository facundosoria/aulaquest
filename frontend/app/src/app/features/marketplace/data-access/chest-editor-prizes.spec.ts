import { describe, expect, it } from 'vitest';

import { spanishI18n } from '../../../core/i18n/i18n-testing';
import { ChestEditorPrize } from './chest-editor-form';
import { ChestEditorOfferInfo, chestEditorPrizeItems } from './chest-editor-prizes';
import { ChestPrizeResponse } from './chest.models';

describe('chestEditorPrizeItems (US-14145, #14154)', () => {
  const i18n = spanishI18n();
  const prize = (id: number, sourceOfferId: number): ChestEditorPrize => ({
    id,
    sourceOfferId,
    rarity: 'RARE',
    suggestedRarity: 'RARE',
    isCustomRarity: false,
  });
  const offer = (
    overrides: Partial<ChestEditorOfferInfo> & { id: number },
  ): ChestEditorOfferInfo => ({
    name: `Oferta ${overrides.id}`,
    itemType: 'SHIELD',
    icon: { shape: 2, variant: 'azure' },
    ...overrides,
  });
  const saved = (
    overrides: Partial<ChestPrizeResponse> & { sourceOfferId: number },
  ): ChestPrizeResponse => ({
    prizeId: overrides.sourceOfferId * 10,
    rewardKind: 'ITEM',
    position: 0,
    rarity: 'COMMON',
    suggestedRarity: 'COMMON',
    probability: 100,
    itemValue: 50,
    itemType: 'LIFE',
    name: `Copia ${overrides.sourceOfferId}`,
    livesGranted: 1,
    ...overrides,
  });

  it('shows a new prize by the offer as it is today', () => {
    const [item] = chestEditorPrizeItems(
      [prize(1, 5)],
      [],
      [offer({ id: 5, name: 'Escudo' })],
      i18n,
    );

    expect(item).toEqual({
      id: 1,
      sourceOfferId: 5,
      name: 'Escudo',
      kind: 'shield',
      icon: { shape: 2, variant: 'azure' },
      rarity: 'RARE',
    });
  });

  it('shows a saved prize by its frozen copy, even when the offer changed', () => {
    const [item] = chestEditorPrizeItems(
      [prize(1, 5)],
      [saved({ sourceOfferId: 5, name: 'Vida (copia)', iconShape: 3, iconVariant: 'emerald' })],
      [offer({ id: 5, name: 'Escudo editado', itemType: 'BOOST_XP' })],
      i18n,
    );

    expect(item).toMatchObject({
      name: 'Vida (copia)',
      kind: 'heart',
      icon: { shape: 3, variant: 'emerald' },
    });
  });

  it('draws a saved prize with the icon its offer shows today, keeping the copy otherwise', () => {
    const savedShield = saved({
      sourceOfferId: 146,
      name: 'Escudo teoricos',
      itemType: 'SHIELD',
      iconShape: 1,
      iconVariant: 'default',
    });
    const today = new Map([[146, { shape: 1, variant: 'crimson' as const }]]);

    const [recoloured] = chestEditorPrizeItems([prize(1, 146)], [savedShield], [], i18n, today);
    const [unknown] = chestEditorPrizeItems([prize(1, 146)], [savedShield], [], i18n, new Map());

    expect(recoloured).toMatchObject({ name: 'Escudo teoricos', icon: { variant: 'crimson' } });
    expect(unknown.icon).toEqual({ shape: 1, variant: 'default' });
  });

  it('keeps a saved prize whose offer left the catalog', () => {
    const [item] = chestEditorPrizeItems([prize(1, 9)], [saved({ sourceOfferId: 9 })], [], i18n);

    expect(item).toMatchObject({ name: 'Copia 9' });
  });

  it('keeps a saved copy of a boost by duration like any other prize', () => {
    const [item] = chestEditorPrizeItems(
      [prize(1, 6)],
      [saved({ sourceOfferId: 6, itemType: 'BOOST_XP', boostMode: 'TTL', multiplier: 2 })],
      [offer({ id: 6, itemType: 'BOOST_XP' })],
      i18n,
    );

    expect(item).toMatchObject({ name: 'Copia 6', kind: 'xp-boost' });
  });

  it('keeps the order of the editor prizes', () => {
    const items = chestEditorPrizeItems(
      [prize(3, 2), prize(1, 1)],
      [],
      [offer({ id: 1 }), offer({ id: 2 })],
      i18n,
    );

    expect(items.map(i => i.id)).toEqual([3, 1]);
  });

  it('shows a coins prize as the coin named by its amount, never blocked (DEC-035 H6)', () => {
    const coins: ChestEditorPrize = {
      id: 4,
      kind: 'COINS',
      sourceOfferId: null,
      coinAmount: 1500,
      rarity: 'EPIC',
    };
    const [item] = chestEditorPrizeItems(
      [coins],
      [saved({ sourceOfferId: 5 }), { ...saved({ sourceOfferId: 0 }), rewardKind: 'COINS' }],
      [offer({ id: 5 })],
      i18n,
    );

    expect(item).toMatchObject({
      id: 4,
      sourceOfferId: null,
      name: '1.500 monedas',
      kind: 'coin',
      rarity: 'EPIC',
    });
  });

  it('shows an XP prize as the xp sprite named by its amount, never blocked (DEC-033)', () => {
    const xp: ChestEditorPrize = {
      id: 6,
      kind: 'XP',
      sourceOfferId: null,
      xpAmount: 1500,
      rarity: 'RARE',
    };
    const [item] = chestEditorPrizeItems(
      [xp],
      [saved({ sourceOfferId: 5 }), { ...saved({ sourceOfferId: 0 }), rewardKind: 'XP' }],
      [offer({ id: 5 })],
      i18n,
    );

    expect(item).toMatchObject({
      id: 6,
      sourceOfferId: null,
      name: '1.500 XP',
      kind: 'xp',
      rarity: 'RARE',
    });
  });
});
