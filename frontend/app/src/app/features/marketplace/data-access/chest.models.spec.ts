import { describe, expect, it } from 'vitest';

import {
  CHEST_RARITIES,
  CHEST_RARITY_ORDER,
  DEFAULT_CHEST_RARITY_WEIGHTS,
  compareRarity,
  formatProbability,
  isCoinsPrize,
  isItemPrize,
  isXpPrize,
  rarityRank,
  suggestRarity,
  toChestOrderStatusEvent,
} from './chest.models';
import { MAX_CHEST_COIN_PRIZE, MAX_CHEST_XP_PRIZE } from './market-input-limits';

describe('Chest models constants & pure helpers', () => {
  describe('rarity order and rank', () => {
    it('defines the 4 rarities in ascending order', () => {
      expect(CHEST_RARITIES).toEqual(['COMMON', 'RARE', 'EPIC', 'LEGENDARY']);
      expect(CHEST_RARITY_ORDER).toEqual(CHEST_RARITIES);
    });

    it('returns the correct rank for each rarity', () => {
      expect(rarityRank('COMMON')).toBe(0);
      expect(rarityRank('RARE')).toBe(1);
      expect(rarityRank('EPIC')).toBe(2);
      expect(rarityRank('LEGENDARY')).toBe(3);
    });

    it('compares rarities hierarchically', () => {
      expect(compareRarity('COMMON', 'RARE')).toBeLessThan(0);
      expect(compareRarity('RARE', 'COMMON')).toBeGreaterThan(0);
      expect(compareRarity('EPIC', 'EPIC')).toBe(0);
      expect(compareRarity('COMMON', 'LEGENDARY')).toBeLessThan(0);
      expect(compareRarity('LEGENDARY', 'EPIC')).toBeGreaterThan(0);
    });

    it('has expected default rarity weights (60 / 25 / 12 / 3)', () => {
      expect(DEFAULT_CHEST_RARITY_WEIGHTS).toEqual({
        common: 60,
        rare: 25,
        epic: 12,
        legendary: 3,
      });
    });
  });

  describe('suggestRarity (DEC-031, DEC-032)', () => {
    const CHEST_PRICE = 100;

    it('suggests COMMON when item value is strictly less than chest price (< 1.0 ratio)', () => {
      expect(suggestRarity(0, CHEST_PRICE)).toBe('COMMON');
      expect(suggestRarity(50, CHEST_PRICE)).toBe('COMMON');
      expect(suggestRarity(99, CHEST_PRICE)).toBe('COMMON');
    });

    it('suggests RARE when ratio is between 1.0 and strictly less than 1.5', () => {
      expect(suggestRarity(100, CHEST_PRICE)).toBe('RARE');
      expect(suggestRarity(120, CHEST_PRICE)).toBe('RARE');
      expect(suggestRarity(149, CHEST_PRICE)).toBe('RARE');
    });

    it('suggests EPIC when ratio is between 1.5 and strictly less than 2.5', () => {
      expect(suggestRarity(150, CHEST_PRICE)).toBe('EPIC');
      expect(suggestRarity(200, CHEST_PRICE)).toBe('EPIC');
      expect(suggestRarity(249, CHEST_PRICE)).toBe('EPIC');
    });

    it('suggests LEGENDARY when ratio is 2.5 or greater', () => {
      expect(suggestRarity(250, CHEST_PRICE)).toBe('LEGENDARY');
      expect(suggestRarity(500, CHEST_PRICE)).toBe('LEGENDARY');
      expect(suggestRarity(1000, CHEST_PRICE)).toBe('LEGENDARY');
    });

    it('throws when chest price is zero or negative', () => {
      expect(() => suggestRarity(50, 0)).toThrow('Chest price must be positive');
      expect(() => suggestRarity(50, -10)).toThrow('Chest price must be positive');
    });
  });

  describe('formatProbability', () => {
    const NBSP = ' ';

    it('formats probabilities in es-AR with a comma and a non-breaking space before the sign', () => {
      expect(formatProbability(25, 'es-AR')).toBe(`25${NBSP}%`);
      expect(formatProbability(12.5, 'es-AR')).toBe(`12,5${NBSP}%`);
      expect(formatProbability(17.65, 'es-AR')).toBe(`17,65${NBSP}%`);
      expect(formatProbability(0.01, 'es-AR')).toBe(`0,01${NBSP}%`);
      expect(formatProbability(100, 'es-AR')).toBe(`100${NBSP}%`);
      expect(formatProbability(0, 'es-AR')).toBe(`0${NBSP}%`);
    });

    it('formats probabilities in pt-BR like es-AR', () => {
      expect(formatProbability(17.65, 'pt-BR')).toBe(`17,65${NBSP}%`);
    });

    it('writes the English sign right after the number', () => {
      expect(formatProbability(12.5, 'en')).toBe('12.5%');
      expect(formatProbability(0.01, 'en-US')).toBe('0.01%');
    });

    it('rounds to at most two decimals', () => {
      expect(formatProbability(33.333333, 'es-AR')).toBe(`33,33${NBSP}%`);
      expect(formatProbability(66.666666, 'en')).toBe('66.67%');
      expect(formatProbability(0.004, 'es-AR')).toBe(`0${NBSP}%`);
    });

    it('parses numeric strings correctly', () => {
      expect(formatProbability('25', 'es-AR')).toBe(`25${NBSP}%`);
      expect(formatProbability('12.50', 'en-US')).toBe('12.5%');
    });

    it('returns empty string for null, undefined, empty string, NaN, infinite or negative values', () => {
      expect(formatProbability(null, 'es-AR')).toBe('');
      expect(formatProbability(undefined, 'es-AR')).toBe('');
      expect(formatProbability('', 'es-AR')).toBe('');
      expect(formatProbability('invalid', 'es-AR')).toBe('');
      expect(formatProbability(Number.NaN, 'es-AR')).toBe('');
      expect(formatProbability(Number.POSITIVE_INFINITY, 'es-AR')).toBe('');
      expect(formatProbability(-5, 'es-AR')).toBe('');
    });
  });

  describe('toChestOrderStatusEvent', () => {
    it('converts a confirmed chest order detail with drawn prize into a status event', () => {
      const event = toChestOrderStatusEvent({
        orderId: 42,
        courseId: 'COURSE_PROG4',
        coinPrice: 100,
        status: 'CONFIRMED',
        createdAt: '2026-10-26T12:00:00Z',
        chestId: 10,
        orderKind: 'CHEST',
        drawnPrize: {
          rewardId: 1,
          chestId: 10,
          chestName: 'Cofre Raro',
          rewardName: 'Escudo protector',
          rarity: 'RARE',
          itemType: 'SHIELD',
          itemValue: 120,
          usableInExams: false,
        },
      });

      expect(event).toEqual({
        orderId: '42',
        courseId: 'COURSE_PROG4',
        offerId: 0,
        status: 'CONFIRMED',
        createdAt: '2026-10-26T12:00:00Z',
        reason: undefined,
        message: undefined,
        orderKind: 'CHEST',
        chestId: 10,
        drawnPrize: {
          rewardId: 1,
          chestId: 10,
          chestName: 'Cofre Raro',
          rewardName: 'Escudo protector',
          rarity: 'RARE',
          itemType: 'SHIELD',
          itemValue: 120,
          usableInExams: false,
        },
        code: undefined,
      });
    });

    it('maps CREATED to PROCESSING and sets reason for insufficient funds', () => {
      const event = toChestOrderStatusEvent({
        orderId: '99',
        courseId: 'COURSE_1',
        coinPrice: 50,
        status: 'CREATED',
        createdAt: '2026-10-26T12:00:00Z',
      });
      expect(event.status).toBe('PROCESSING');

      const failedEvent = toChestOrderStatusEvent({
        orderId: '100',
        courseId: 'COURSE_1',
        coinPrice: 50,
        status: 'REJECTED_INSUFFICIENT_FUNDS',
        createdAt: '2026-10-26T12:00:00Z',
        failureReason: 'No tenés monedas',
      });
      expect(failedEvent.status).toBe('REJECTED_INSUFFICIENT_FUNDS');
      expect(failedEvent.reason).toBe('INSUFFICIENT_FUNDS');
      expect(failedEvent.message).toBe('No tenés monedas');
    });
  });

  describe('coins prizes (DEC-031, DEC-035 H6)', () => {
    it('isCoinsPrize is true only for COINS', () => {
      expect(isCoinsPrize({ rewardKind: 'COINS' })).toBe(true);
      expect(isCoinsPrize({ rewardKind: 'ITEM' })).toBe(false);
      expect(isCoinsPrize({ rewardKind: 'XP' })).toBe(false);
    });

    it('isCoinsPrize treats a prize without rewardKind as an item, like draws stored before coins', () => {
      expect(isCoinsPrize({})).toBe(false);
      expect(isCoinsPrize({ rewardKind: null })).toBe(false);
    });

    it('MAX_CHEST_COIN_PRIZE matches tpi-market ChestLimits.MAX_COIN_PRIZE', () => {
      expect(MAX_CHEST_COIN_PRIZE).toBe(999_999);
    });
  });

  describe('XP prizes (DEC-031, DEC-033)', () => {
    it('isXpPrize is true only for XP', () => {
      expect(isXpPrize({ rewardKind: 'XP' })).toBe(true);
      expect(isXpPrize({ rewardKind: 'COINS' })).toBe(false);
      expect(isXpPrize({ rewardKind: 'ITEM' })).toBe(false);
      expect(isXpPrize({})).toBe(false);
    });

    it('isItemPrize is true for an item and for a prize without rewardKind, never for coins or XP', () => {
      expect(isItemPrize({ rewardKind: 'ITEM' })).toBe(true);
      expect(isItemPrize({})).toBe(true);
      expect(isItemPrize({ rewardKind: null })).toBe(true);
      expect(isItemPrize({ rewardKind: 'COINS' })).toBe(false);
      expect(isItemPrize({ rewardKind: 'XP' })).toBe(false);
    });

    it('MAX_CHEST_XP_PRIZE matches tpi-market ChestLimits.MAX_XP_PRIZE', () => {
      expect(MAX_CHEST_XP_PRIZE).toBe(999_999);
    });
  });
});
