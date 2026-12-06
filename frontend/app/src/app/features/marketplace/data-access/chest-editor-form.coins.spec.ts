import { describe, expect, it } from 'vitest';

import {
  ChestEditorFormValue,
  ChestEditorPrize,
  MAX_CHEST_PRIZES,
  addChestEditorCoinsPrize,
  chestEditorFormFromResponse,
  chestEditorFormToRequest,
  chestPrizeValues,
  emptyChestEditorForm,
  parseChestCoinAmount,
  removeChestEditorOffer,
  resuggestChestRarities,
  validateChestPrizesStep,
} from './chest-editor-form';
import { ChestPrizeResponse, ChestResponse } from './chest.models';

/** Coins prizes in the step editor state (DEC-035 H6). */
describe('chest-editor-form: coins prizes', () => {
  // Price 100: under 100 is common, under 150 rare, under 250 epic, from 250 legendary (DEC-031).
  const form = (overrides: Partial<ChestEditorFormValue> = {}): ChestEditorFormValue => ({
    ...emptyChestEditorForm(),
    name: 'Cofre',
    coinPrice: '100',
    ...overrides,
  });
  const item = (id: number, sourceOfferId: number): ChestEditorPrize => ({
    id,
    sourceOfferId,
    rarity: 'COMMON',
    suggestedRarity: 'COMMON',
    isCustomRarity: false,
  });

  describe('parseChestCoinAmount', () => {
    it('takes a whole number from 1 to 999 999', () => {
      expect(parseChestCoinAmount('1')).toBe(1);
      expect(parseChestCoinAmount(' 999999 ')).toBe(999_999);
    });

    for (const raw of ['', '0', '1000000', '1.5', '-3', 'abc']) {
      it(`refuses "${raw}"`, () => {
        expect(parseChestCoinAmount(raw)).toBeNull();
      });
    }
  });

  describe('addChestEditorCoinsPrize', () => {
    it('adds the amount at the end with the rarity it suggests for the price', () => {
      const next = addChestEditorCoinsPrize(form({ prizes: [item(3, 1)] }), 200);

      expect(next.prizes[1]).toEqual({
        id: 4,
        kind: 'COINS',
        sourceOfferId: null,
        coinAmount: 200,
        rarity: 'EPIC',
        suggestedRarity: 'EPIC',
        isCustomRarity: false,
      });
    });

    it('lets the same amount be added twice, unlike an offer', () => {
      const once = addChestEditorCoinsPrize(form(), 50);

      expect(addChestEditorCoinsPrize(once, 50).prizes.length).toBe(2);
    });

    it('starts as common without a valid price', () => {
      const next = addChestEditorCoinsPrize(form({ coinPrice: '' }), 500);

      expect(next.prizes[0]).toMatchObject({ rarity: 'COMMON', suggestedRarity: null });
    });

    it('leaves the form as it is for an amount out of range or a full chest', () => {
      const empty = form();
      expect(addChestEditorCoinsPrize(empty, 0)).toBe(empty);
      expect(addChestEditorCoinsPrize(empty, 1_000_000)).toBe(empty);

      const full = form({
        prizes: Array.from({ length: MAX_CHEST_PRIZES }, (_, i) => item(i + 1, i + 1)),
      });
      expect(addChestEditorCoinsPrize(full, 50)).toBe(full);
    });
  });

  it('suggests a coins prize again from its amount when the price changes', () => {
    const value = addChestEditorCoinsPrize(form(), 120);

    const next = resuggestChestRarities({ ...value, coinPrice: '50' }, new Map());

    expect(next.prizes[0]).toMatchObject({ rarity: 'EPIC', suggestedRarity: 'EPIC' });
  });

  it('counts a chest with only coins prizes as one with prizes', () => {
    expect(validateChestPrizesStep(addChestEditorCoinsPrize(form(), 10))).toEqual({});
  });

  it('keeps the coins prizes when an offer is taken out', () => {
    const value = addChestEditorCoinsPrize(form({ prizes: [item(1, 7)] }), 10);

    expect(removeChestEditorOffer(value, 7).prizes.map(p => p.kind)).toEqual(['COINS']);
  });

  it('sends a coins prize with its amount and no offer, next to the item prizes', () => {
    const value = addChestEditorCoinsPrize(
      form({ prizes: [item(1, 7), { ...item(2, 0), sourceOfferId: null }] }),
      150,
    );

    expect(chestEditorFormToRequest(value).prizes).toEqual([
      { rewardKind: 'ITEM', sourceOfferId: 7, rarity: 'COMMON' },
      { rewardKind: 'COINS', coinAmount: 150, rarity: 'EPIC' },
    ]);
  });

  describe('a saved chest', () => {
    const coins: ChestPrizeResponse = {
      prizeId: 9,
      rewardKind: 'COINS',
      position: 0,
      rarity: 'LEGENDARY',
      suggestedRarity: 'EPIC',
      probability: 100,
      sourceOfferId: null as unknown as number,
      itemValue: 200,
      coinAmount: 200,
      itemType: null,
      name: '200 monedas',
    };
    const chest: ChestResponse = {
      chestId: 1,
      courseId: 'course-1',
      name: 'Cofre',
      coinPrice: 100,
      status: 'DRAFT',
      showProbabilities: true,
      rarityWeights: { common: 60, rare: 25, epic: 12, legendary: 3 },
      prizes: [coins],
      warnings: [],
      createdAt: '',
      updatedAt: '',
      version: 3,
    };

    it('loads a coins prize as one, keeping its custom rarity, and sends it back unchanged', () => {
      const value = chestEditorFormFromResponse(chest);

      expect(value.prizes[0]).toMatchObject({
        kind: 'COINS',
        sourceOfferId: null,
        coinAmount: 200,
        isCustomRarity: true,
      });
      expect(chestEditorFormToRequest(value, 3).prizes).toEqual([
        { rewardKind: 'COINS', coinAmount: 200, rarity: 'LEGENDARY' },
      ]);
    });

    it('does not key a coins prize by an offer when valuing the offers', () => {
      expect([...chestPrizeValues([coins], [{ id: 5, coinPrice: 40 }]).keys()]).toEqual([5]);
    });
  });
});
