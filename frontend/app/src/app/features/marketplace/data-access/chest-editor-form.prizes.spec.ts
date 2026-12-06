import { describe, expect, it } from 'vitest';

import { spanishI18n } from '../../../core/i18n/i18n-testing';
import {
  ChestEditorFormValue,
  ChestEditorPrize,
  MAX_CHEST_PRIZES,
  addChestEditorPrize,
  chestPrizeValues,
  emptyChestEditorForm,
  removeChestEditorOffer,
  removeChestEditorPrize,
  resuggestChestRarities,
  validateChestPrizesStep,
} from './chest-editor-form';

describe('chest-editor-form: prizes step (US-14145, #14154)', () => {
  // Price 100: under 100 is common, under 150 rare, under 250 epic, from 250 legendary (DEC-031).
  const form = (overrides: Partial<ChestEditorFormValue> = {}): ChestEditorFormValue => ({
    ...emptyChestEditorForm(),
    name: 'Cofre',
    coinPrice: '100',
    ...overrides,
  });
  const values = new Map([
    [1, 50],
    [2, 120],
    [3, 200],
    [4, 300],
  ]);
  const prize = (overrides: Partial<ChestEditorPrize> & { id: number }): ChestEditorPrize => ({
    sourceOfferId: overrides.id,
    rarity: 'COMMON',
    suggestedRarity: 'COMMON',
    isCustomRarity: false,
    ...overrides,
  });

  describe('chestPrizeValues', () => {
    it('values a saved prize by its frozen copy and any other offer by its current price', () => {
      const result = chestPrizeValues(
        [{ sourceOfferId: 1, itemValue: 80 }],
        [
          { id: 1, coinPrice: 500 },
          { id: 2, coinPrice: 120 },
        ],
      );

      expect(result.get(1)).toBe(80);
      expect(result.get(2)).toBe(120);
    });

    it('keeps the value of a saved prize whose offer left the catalog', () => {
      expect(chestPrizeValues([{ sourceOfferId: 9, itemValue: 40 }], []).get(9)).toBe(40);
    });
  });

  describe('addChestEditorPrize', () => {
    it('adds the offer at the end in the rarity its value suggests for the price', () => {
      const once = addChestEditorPrize(form(), 3, values);
      const twice = addChestEditorPrize(once, 1, values);

      expect(twice.prizes).toEqual([
        { id: 1, sourceOfferId: 3, rarity: 'EPIC', suggestedRarity: 'EPIC', isCustomRarity: false },
        {
          id: 2,
          sourceOfferId: 1,
          rarity: 'COMMON',
          suggestedRarity: 'COMMON',
          isCustomRarity: false,
        },
      ]);
    });

    it('gives a new prize an id no other prize has, also after a removal', () => {
      const start = form({ prizes: [prize({ id: 1 }), prize({ id: 5, sourceOfferId: 2 })] });

      const added = addChestEditorPrize(removeChestEditorPrize(start, 1), 3, values);

      expect(added.prizes.map(p => p.id)).toEqual([5, 6]);
    });

    it('does not add an offer that is already a prize', () => {
      const start = addChestEditorPrize(form(), 2, values);

      expect(addChestEditorPrize(start, 2, values)).toBe(start);
    });

    it(`does not add a prize past ${MAX_CHEST_PRIZES}`, () => {
      const full = form({
        prizes: Array.from({ length: MAX_CHEST_PRIZES }, (_, i) => prize({ id: i + 100 })),
      });
      const almost = form({ prizes: full.prizes.slice(1) });

      expect(addChestEditorPrize(full, 1, values)).toBe(full);
      expect(addChestEditorPrize(almost, 1, values).prizes).toHaveLength(MAX_CHEST_PRIZES);
    });

    it('adds the prize as common, without a suggestion, while the price is not valid', () => {
      const added = addChestEditorPrize(form({ coinPrice: '' }), 4, values);

      expect(added.prizes[0]).toMatchObject({ rarity: 'COMMON', suggestedRarity: null });
    });
  });

  describe('removing prizes', () => {
    it('removes one prize by its editor id', () => {
      const start = form({ prizes: [prize({ id: 1 }), prize({ id: 2 })] });

      expect(removeChestEditorPrize(start, 1).prizes.map(p => p.id)).toEqual([2]);
    });

    it('removes every prize of an offer, as a draft saved with repeated offers can have', () => {
      const start = form({
        prizes: [
          prize({ id: 1, sourceOfferId: 7 }),
          prize({ id: 2 }),
          prize({ id: 3, sourceOfferId: 7 }),
        ],
      });

      expect(removeChestEditorOffer(start, 7).prizes.map(p => p.id)).toEqual([2]);
    });
  });

  describe('resuggestChestRarities', () => {
    it('moves the prizes that follow the suggestion and keeps the ones picked by hand', () => {
      const start = form({
        coinPrice: '100',
        prizes: [
          prize({ id: 2, rarity: 'RARE', suggestedRarity: 'RARE' }),
          prize({ id: 4, rarity: 'COMMON', suggestedRarity: 'LEGENDARY', isCustomRarity: true }),
        ],
      });

      // Price 200: 120 is common, 300 is epic.
      const result = resuggestChestRarities({ ...start, coinPrice: '200' }, values);

      expect(result.prizes).toEqual([
        {
          id: 2,
          sourceOfferId: 2,
          rarity: 'COMMON',
          suggestedRarity: 'COMMON',
          isCustomRarity: false,
        },
        {
          id: 4,
          sourceOfferId: 4,
          rarity: 'COMMON',
          suggestedRarity: 'EPIC',
          isCustomRarity: true,
        },
      ]);
    });

    it('changes nothing while the price is empty or out of range', () => {
      const start = form({ prizes: [prize({ id: 4 })] });

      for (const coinPrice of ['', '0', '1000000', '12a']) {
        const typing = { ...start, coinPrice };
        expect(resuggestChestRarities(typing, values)).toBe(typing);
      }
    });

    it('returns the same state when no prize changed', () => {
      const start = form({ prizes: [prize({ id: 1 })] });

      expect(resuggestChestRarities(start, values)).toBe(start);
    });

    it('leaves a prize alone when its value is unknown', () => {
      const start = form({ coinPrice: '1', prizes: [prize({ id: 99 })] });

      expect(resuggestChestRarities(start, values)).toBe(start);
    });
  });

  describe('validateChestPrizesStep', () => {
    const i18n = spanishI18n;

    it('asks for at least one prize', () => {
      expect(validateChestPrizesStep(form(), i18n())).toEqual({
        prizes: 'Elegí al menos un premio para el cofre.',
      });
    });

    it(`refuses more than ${MAX_CHEST_PRIZES} prizes`, () => {
      const prizes = Array.from({ length: MAX_CHEST_PRIZES + 1 }, (_, i) => prize({ id: i + 1 }));

      expect(validateChestPrizesStep(form({ prizes }), i18n()).prizes).toBe(
        'Un cofre puede tener hasta 100 premios.',
      );
    });

    it('accepts from one to the maximum', () => {
      const max = Array.from({ length: MAX_CHEST_PRIZES }, (_, i) => prize({ id: i + 1 }));

      expect(validateChestPrizesStep(form({ prizes: [prize({ id: 1 })] }))).toEqual({});
      expect(validateChestPrizesStep(form({ prizes: max }))).toEqual({});
    });
  });
});
