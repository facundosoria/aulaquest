import { describe, expect, it } from 'vitest';

import { FakeI18nPort } from '../../../core/i18n/i18n-testing';
import { ChestPrizeResponse } from './chest.models';
import { chestPrizeIcons } from './chest-prize-icons';

const i18n = new FakeI18nPort({ 'marketplace.chests.coinsPrize.nameMany': '{{ amount }} monedas' });

const prize = (position: number, extra: Partial<ChestPrizeResponse> = {}): ChestPrizeResponse =>
  ({
    prizeId: position,
    position,
    name: `P${position}`,
    itemType: 'SHIELD',
    ...extra,
  }) as ChestPrizeResponse;

describe('chestPrizeIcons', () => {
  it('keeps the prize order and the stored icon of each offer', () => {
    const { icons, hidden } = chestPrizeIcons(
      [prize(2, { itemType: 'LIFE', iconShape: 2, iconVariant: 'emerald' }), prize(1)],
      i18n,
    );
    expect(icons.map(i => i.name)).toEqual(['P1', 'P2']);
    expect(icons[1]).toMatchObject({ kind: 'heart', icon: { shape: 2, variant: 'emerald' } });
    expect(hidden).toBe(0);
  });

  it('counts the prizes beyond the limit', () => {
    const { icons, hidden } = chestPrizeIcons(
      [1, 2, 3, 4].map(p => prize(p)),
      i18n,
      3,
    );
    expect(icons).toHaveLength(3);
    expect(hidden).toBe(1);
  });

  it('draws a coins prize as a coin named by its amount (DEC-035 H6)', () => {
    const { icons } = chestPrizeIcons(
      [prize(1, { rewardKind: 'COINS', itemType: null, coinAmount: 150, name: '150 monedas' })],
      i18n,
    );
    expect(icons[0]).toMatchObject({ kind: 'coin', name: '150 monedas' });
  });
});
