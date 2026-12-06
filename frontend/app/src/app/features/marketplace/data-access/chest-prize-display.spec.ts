import { describe, expect, it } from 'vitest';

import { FakeI18nPort } from '../../../core/i18n/i18n-testing';
import { chestPrizeKind, chestPrizeLabel } from './chest-prize-display';

const i18n = new FakeI18nPort({
  'marketplace.chests.coinsPrize.nameOne': '{{ amount }} moneda',
  'marketplace.chests.coinsPrize.nameMany': '{{ amount }} monedas',
  'marketplace.chests.xpPrize.name': '{{ amount }} XP',
});

describe('chest prize display (DEC-031, DEC-035 H6)', () => {
  describe('chestPrizeKind', () => {
    it('draws a coins prize as a coin, whatever its item fields', () => {
      expect(chestPrizeKind({ rewardKind: 'COINS', itemType: null, coinAmount: 50 })).toBe('coin');
    });

    it('draws an item prize with its item type sprite', () => {
      expect(chestPrizeKind({ rewardKind: 'ITEM', itemType: 'SHIELD' })).toBe('shield');
      expect(chestPrizeKind({ rewardKind: 'ITEM', itemType: 'LIFE' })).toBe('heart');
      expect(chestPrizeKind({ rewardKind: 'ITEM', itemType: 'BOOST_XP' })).toBe('xp-boost');
      expect(chestPrizeKind({ rewardKind: 'ITEM', itemType: 'BOOST_COINS' })).toBe('coins-boost');
    });

    it('treats a prize without rewardKind, like an old draw, as an item', () => {
      expect(chestPrizeKind({ itemType: 'LIFE' })).toBe('heart');
    });
  });

  describe('chestPrizeLabel', () => {
    it('names a coins prize by its amount, grouped by thousands, ignoring the backend label', () => {
      expect(
        chestPrizeLabel({ rewardKind: 'COINS', coinAmount: 1500 }, 'backend label', i18n),
      ).toBe('1.500 monedas');
      expect(chestPrizeLabel({ rewardKind: 'COINS', coinAmount: 150 }, 'ignored', i18n)).toBe(
        '150 monedas',
      );
    });

    it('uses the singular for one coin', () => {
      expect(chestPrizeLabel({ rewardKind: 'COINS', coinAmount: 1 }, 'ignored', i18n)).toBe(
        '1 moneda',
      );
    });

    it('keeps the item name for an item prize', () => {
      expect(
        chestPrizeLabel({ rewardKind: 'ITEM', coinAmount: null }, 'Escudo de bronce', i18n),
      ).toBe('Escudo de bronce');
    });

    it('falls back to the backend label when a coins prize has no amount', () => {
      expect(chestPrizeLabel({ rewardKind: 'COINS' }, '150 monedas', i18n)).toBe('150 monedas');
    });

    it('names an XP prize by its amount, grouped by thousands, ignoring the backend label', () => {
      expect(chestPrizeLabel({ rewardKind: 'XP', xpAmount: 1500 }, 'backend label', i18n)).toBe(
        '1.500 XP',
      );
      expect(chestPrizeLabel({ rewardKind: 'XP', xpAmount: 1 }, 'ignored', i18n)).toBe('1 XP');
    });

    it('falls back to the backend label when an XP prize has no amount', () => {
      expect(chestPrizeLabel({ rewardKind: 'XP', xpAmount: null }, '300 XP', i18n)).toBe('300 XP');
    });
  });

  describe('XP prizes (DEC-033)', () => {
    it('draws an XP prize with the xp sprite, whatever its item fields', () => {
      expect(chestPrizeKind({ rewardKind: 'XP', itemType: null, xpAmount: 300 })).toBe('xp');
    });
  });
});
