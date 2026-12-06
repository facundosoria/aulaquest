import { describe, expect, it } from 'vitest';

import { spanishI18n } from '../../../core/i18n/i18n-testing';
import {
  ChestEditorFormValue,
  ChestEditorPrize,
  chestEditorFormToRequest,
  chestEditorWeights,
  emptyChestEditorForm,
  hasCustomChestRarities,
  moveChestEditorPrize,
  parseChestRarityWeight,
  resetAllChestPrizeRarities,
  resetChestPrizeRarity,
  resetChestRarityWeights,
  resuggestChestRarities,
  validateChestRaritiesStep,
} from './chest-editor-form';

describe('chest editor: rarities step', () => {
  const prize = (overrides: Partial<ChestEditorPrize> & { id: number }): ChestEditorPrize => ({
    sourceOfferId: overrides.id * 10,
    rarity: 'COMMON',
    suggestedRarity: 'COMMON',
    isCustomRarity: false,
    ...overrides,
  });
  const form = (overrides: Partial<ChestEditorFormValue> = {}): ChestEditorFormValue => ({
    ...emptyChestEditorForm(),
    coinPrice: '100',
    ...overrides,
  });
  const weights = (
    common: string,
    rare: string,
    epic: string,
    legendary: string,
  ): ChestEditorFormValue['rarityWeights'] => ({
    common,
    rare,
    epic,
    legendary,
  });

  describe('moveChestEditorPrize', () => {
    it('moves a prize out of its suggestion and marks it as picked, keeping its place', () => {
      const start = form({ prizes: [prize({ id: 1 }), prize({ id: 2 })] });

      const moved = moveChestEditorPrize(start, 1, 'EPIC');

      expect(moved.prizes.map(p => p.id)).toEqual([1, 2]);
      expect(moved.prizes[0]).toMatchObject({ rarity: 'EPIC', isCustomRarity: true });
      expect(moved.prizes[1]).toBe(start.prizes[1]);
    });

    it('follows the price again when moved back to its suggestion', () => {
      const start = form({
        prizes: [prize({ id: 1, rarity: 'EPIC', isCustomRarity: true })],
      });

      const back = moveChestEditorPrize(start, 1, 'COMMON');

      expect(back.prizes[0]).toMatchObject({ rarity: 'COMMON', isCustomRarity: false });
    });

    it('keeps a prize without a suggestion as picked', () => {
      const start = form({ prizes: [prize({ id: 1, suggestedRarity: null })] });

      expect(moveChestEditorPrize(start, 1, 'RARE').prizes[0]).toMatchObject({
        rarity: 'RARE',
        isCustomRarity: true,
      });
    });

    it('moves a coins prize like an item prize', () => {
      const coins = prize({ id: 1, kind: 'COINS', sourceOfferId: null, coinAmount: 50 });
      const moved = moveChestEditorPrize(form({ prizes: [coins] }), 1, 'LEGENDARY');

      expect(moved.prizes[0]).toMatchObject({
        kind: 'COINS',
        coinAmount: 50,
        rarity: 'LEGENDARY',
        isCustomRarity: true,
      });
    });

    it('returns the same form when nothing changes', () => {
      const start = form({ prizes: [prize({ id: 1 })] });

      expect(moveChestEditorPrize(start, 1, 'COMMON')).toBe(start);
      expect(moveChestEditorPrize(start, 99, 'EPIC')).toBe(start);
    });

    it('keeps a picked rarity when the price changes, and moves the others with it', () => {
      const values = new Map([
        [10, 50],
        [20, 50],
      ]);
      const start = moveChestEditorPrize(
        form({ prizes: [prize({ id: 1 }), prize({ id: 2 })] }),
        1,
        'LEGENDARY',
      );

      // At 20 coins a 50-coin prize is suggested Legendary (2.5 times the price).
      const repriced = resuggestChestRarities({ ...start, coinPrice: '20' }, values);

      expect(repriced.prizes[0]).toMatchObject({
        rarity: 'LEGENDARY',
        suggestedRarity: 'LEGENDARY',
        isCustomRarity: true,
      });
      expect(repriced.prizes[1]).toMatchObject({ rarity: 'LEGENDARY', isCustomRarity: false });
    });
  });

  describe('going back to the suggestion', () => {
    const start = form({
      prizes: [
        prize({ id: 1, rarity: 'EPIC', isCustomRarity: true }),
        prize({ id: 2, rarity: 'RARE', suggestedRarity: 'RARE' }),
        prize({ id: 3, rarity: 'LEGENDARY', suggestedRarity: null, isCustomRarity: true }),
      ],
    });

    it('puts one prize back in its suggested rarity', () => {
      const reset = resetChestPrizeRarity(start, 1);

      expect(reset.prizes[0]).toMatchObject({ rarity: 'COMMON', isCustomRarity: false });
      expect(reset.prizes[1]).toBe(start.prizes[1]);
    });

    it('puts every prize with a suggestion back, and leaves the ones without one', () => {
      const reset = resetAllChestPrizeRarities(start);

      expect(reset.prizes.map(p => p.rarity)).toEqual(['COMMON', 'RARE', 'LEGENDARY']);
      expect(reset.prizes[2]).toBe(start.prizes[2]);
      expect(hasCustomChestRarities(reset)).toBe(false);
    });

    it('tells whether any prize can go back', () => {
      expect(hasCustomChestRarities(start)).toBe(true);
      expect(hasCustomChestRarities(form({ prizes: [prize({ id: 1 })] }))).toBe(false);
    });
  });

  describe('weights', () => {
    it.each([
      ['0', 0],
      ['1', 1],
      ['1000', 1000],
      [' 25 ', 25],
      ['0007', 7],
    ])('reads %j as %d', (raw, expected) => {
      expect(parseChestRarityWeight(raw)).toBe(expected);
    });

    it.each(['', '   ', '1001', '-1', '1.5', '1e3', '1,5', 'diez', '+5'])('refuses %j', raw => {
      expect(parseChestRarityWeight(raw)).toBeNull();
    });

    it('reads the four weights, or none while one is not valid', () => {
      expect(chestEditorWeights(form({ rarityWeights: weights('1', '0', '1000', '3') }))).toEqual({
        common: 1,
        rare: 0,
        epic: 1000,
        legendary: 3,
      });
      expect(chestEditorWeights(form({ rarityWeights: weights('1', '', '3', '3') }))).toBeNull();
    });

    it('sets the weights back to 60/25/12/3 and leaves the prizes where they are', () => {
      const start = form({
        rarityWeights: weights('0', '0', '1000', '1'),
        prizes: [prize({ id: 1, rarity: 'EPIC', isCustomRarity: true })],
      });

      const reset = resetChestRarityWeights(start);

      expect(reset.rarityWeights).toEqual(weights('60', '25', '12', '3'));
      expect(reset.prizes).toBe(start.prizes);
    });

    it('sends the weights as numbers', () => {
      const request = chestEditorFormToRequest(
        form({ name: 'Cofre', rarityWeights: weights('10', '0', '1000', '007') }),
      );

      expect(request.rarityWeights).toEqual({ common: 10, rare: 0, epic: 1000, legendary: 7 });
    });
  });

  describe('validateChestRaritiesStep', () => {
    it('accepts the defaults with prizes', () => {
      expect(validateChestRaritiesStep(form({ prizes: [prize({ id: 1 })] }))).toEqual({});
    });

    it('marks every weight out of range, in the language of the screen', () => {
      const errors = validateChestRaritiesStep(
        form({ rarityWeights: weights('', '1001', '1.5', '3') }),
        spanishI18n(),
      );

      expect(Object.keys(errors.weights ?? {})).toEqual(['common', 'rare', 'epic']);
      expect(errors.weights?.common).toBe('Ingresá un número entero de 0 a 1000.');
      expect(errors.draw).toBeUndefined();
    });

    it('refuses a chest where no rarity with prizes has weight', () => {
      const errors = validateChestRaritiesStep(
        form({
          rarityWeights: weights('0', '25', '12', '3'),
          prizes: [prize({ id: 1 }), prize({ id: 2 })],
        }),
        spanishI18n(),
      );

      expect(errors.draw).toBe(
        'Ninguna rareza con premios tiene peso: el cofre no se puede sortear. Dale peso a una rareza con premios o mové un premio a una rareza con peso.',
      );
    });

    it('accepts a rarity with prizes and weight 0 when another one with prizes has weight', () => {
      expect(
        validateChestRaritiesStep(
          form({
            rarityWeights: weights('0', '1', '0', '0'),
            prizes: [prize({ id: 1 }), prize({ id: 2, rarity: 'RARE', suggestedRarity: 'RARE' })],
          }),
        ),
      ).toEqual({});
    });

    it('accepts every weight in 0 while the chest has no prizes: the prizes step asks for them', () => {
      expect(
        validateChestRaritiesStep(form({ rarityWeights: weights('0', '0', '0', '0') })),
      ).toEqual({});
    });
  });
});
