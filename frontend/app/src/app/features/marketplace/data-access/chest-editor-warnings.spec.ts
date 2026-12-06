import { describe, expect, it } from 'vitest';

import {
  ChestEditorFormValue,
  ChestEditorPrize,
  ChestPrizeValues,
  chestEditorWeightsText,
  emptyChestEditorForm,
} from './chest-editor-form';
import { ChestEditorPrizeItem } from './chest-editor-prizes';
import { chestRaritiesView } from './chest-editor-rarities';
import { chestEditorWarnings } from './chest-editor-warnings';
import { ChestRarity, ChestRarityWeights, ChestWarning } from './chest.models';

const prize = (
  id: number,
  rarity: ChestRarity,
  extra: Partial<ChestEditorPrize> = {},
): ChestEditorPrize => ({ id, kind: 'ITEM', sourceOfferId: id, rarity, ...extra });

const item = (
  prize: ChestEditorPrize,
  kind: ChestEditorPrizeItem['kind'] = 'shield',
): ChestEditorPrizeItem => ({
  id: prize.id,
  sourceOfferId: prize.sourceOfferId,
  name: `Premio ${prize.id}`,
  kind,
  icon: { shape: 1, variant: 'default' },
  rarity: prize.rarity,
});

const form = (
  prizes: readonly ChestEditorPrize[],
  coinPrice = '100',
  weights: ChestRarityWeights = { common: 60, rare: 25, epic: 12, legendary: 3 },
): ChestEditorFormValue => ({
  ...emptyChestEditorForm(),
  name: 'Cofre',
  coinPrice,
  rarityWeights: chestEditorWeightsText(weights),
  prizes,
});

/** The warnings of a form, with the summary the rarities step computes for it. */
function warningsOf(
  value: ChestEditorFormValue,
  options: {
    values?: ChestPrizeValues;
    kinds?: Partial<Record<number, ChestEditorPrizeItem['kind']>>;
    soldOut?: readonly number[];
    kept?: readonly number[];
  } = {},
): readonly ChestWarning[] {
  const values = options.values ?? new Map(value.prizes.map(p => [p.sourceOfferId ?? 0, 10]));
  const items = value.prizes.map(p => item(p, options.kinds?.[p.id]));
  return chestEditorWarnings(value, {
    items,
    summary: chestRaritiesView(value, items, values).summary,
    soldOutOfferIds: new Set(options.soldOut ?? []),
    keptOfferIds: new Set(options.kept ?? []),
  });
}

describe('chestEditorWarnings', () => {
  it('has no warnings for a balanced chest', () => {
    const value = form([
      prize(1, 'COMMON'),
      prize(2, 'RARE'),
      prize(3, 'EPIC'),
      prize(4, 'LEGENDARY'),
    ]);
    expect(warningsOf(value)).toEqual([]);
  });

  it('warns about each prize worth more than the chest, by its index', () => {
    const value = form([prize(1, 'COMMON'), prize(2, 'RARE')], '50');
    const warnings = warningsOf(value, {
      values: new Map([
        [1, 10],
        [2, 80],
      ]),
    });
    expect(warnings).toContainEqual(
      expect.objectContaining({ code: 'PRIZE_WORTH_MORE_THAN_CHEST', prizePosition: 1 }),
    );
    expect(warnings.filter(w => w.code === 'PRIZE_WORTH_MORE_THAN_CHEST')).toHaveLength(1);
  });

  it('does not warn about a prize worth exactly the price', () => {
    const value = form([prize(1, 'COMMON')], '50', { common: 1, rare: 0, epic: 0, legendary: 0 });
    expect(warningsOf(value, { values: new Map([[1, 50]]) })).toEqual([]);
  });

  it('warns about a life prize', () => {
    const value = form([prize(1, 'COMMON')], '100', { common: 1, rare: 0, epic: 0, legendary: 0 });
    expect(warningsOf(value, { kinds: { 1: 'heart' } })).toEqual([
      expect.objectContaining({ code: 'LIFE_PRIZE_AT_CAP', prizePosition: 0 }),
    ]);
  });

  it('warns about a prize in a rarity with weight 0 and a rarity with weight and no prizes', () => {
    const value = form([prize(1, 'COMMON'), prize(2, 'LEGENDARY')], '100', {
      common: 10,
      rare: 5,
      epic: 0,
      legendary: 0,
    });
    expect(warningsOf(value)).toEqual([
      expect.objectContaining({
        code: 'PRIZE_CANNOT_BE_DRAWN',
        prizePosition: 1,
        rarity: 'LEGENDARY',
      }),
      expect.objectContaining({ code: 'EMPTY_RARITY_WITH_WEIGHT', rarity: 'RARE' }),
    ]);
  });

  it('warns when a draw returns more than the price on average', () => {
    const value = form([prize(1, 'COMMON')], '5', { common: 1, rare: 0, epic: 0, legendary: 0 });
    const codes = warningsOf(value).map(w => w.code);
    expect(codes).toEqual(['PRIZE_WORTH_MORE_THAN_CHEST', 'AVERAGE_RETURN_ABOVE_PRICE']);
  });

  it('keeps the order of ChestEvaluator and adds a sold-out offer last', () => {
    const value = form([prize(1, 'COMMON'), prize(2, 'EPIC')], '5', {
      common: 10,
      rare: 5,
      epic: 0,
      legendary: 0,
    });
    const codes = warningsOf(value, { kinds: { 1: 'heart' }, soldOut: [1] }).map(w => w.code);
    expect(codes).toEqual([
      'PRIZE_WORTH_MORE_THAN_CHEST',
      'PRIZE_WORTH_MORE_THAN_CHEST',
      'LIFE_PRIZE_AT_CAP',
      'PRIZE_CANNOT_BE_DRAWN',
      'EMPTY_RARITY_WITH_WEIGHT',
      'AVERAGE_RETURN_ABOVE_PRICE',
      'OFFER_SOLD_OUT',
    ]);
  });

  it('does not warn about a sold-out offer whose saved prize keeps its copy', () => {
    const value = form([prize(1, 'COMMON')], '100', { common: 1, rare: 0, epic: 0, legendary: 0 });
    expect(warningsOf(value, { soldOut: [1], kept: [1] })).toEqual([]);
  });

  it('never warns about a coins prize being sold out', () => {
    const coins = prize(1, 'COMMON', { kind: 'COINS', sourceOfferId: null, coinAmount: 10 });
    const value = form([coins], '100', { common: 1, rare: 0, epic: 0, legendary: 0 });
    expect(warningsOf(value, { soldOut: [1] })).toEqual([]);
  });

  it('judges a coins prize by its amount', () => {
    const coins = prize(1, 'COMMON', { kind: 'COINS', sourceOfferId: null, coinAmount: 500 });
    const value = form([coins], '100', { common: 1, rare: 0, epic: 0, legendary: 0 });
    expect(warningsOf(value).map(w => w.code)).toEqual([
      'PRIZE_WORTH_MORE_THAN_CHEST',
      'AVERAGE_RETURN_ABOVE_PRICE',
    ]);
  });

  it('evaluates nothing while there is no draw, as tpi-market', () => {
    const value = form([prize(1, 'COMMON')], '5', { common: 0, rare: 0, epic: 0, legendary: 0 });
    expect(warningsOf(value)).toEqual([]);
    const invalid = {
      ...form([prize(1, 'COMMON')], '5'),
      rarityWeights: { ...form([]).rarityWeights, rare: 'x' },
    };
    expect(warningsOf(invalid)).toEqual([]);
    expect(warningsOf(form([], '5'))).toEqual([]);
  });

  it('never writes a message: the screen has its own texts', () => {
    const value = form([prize(1, 'COMMON')], '5', { common: 1, rare: 0, epic: 0, legendary: 0 });
    expect(warningsOf(value).every(w => w.message === '')).toBe(true);
  });
});
