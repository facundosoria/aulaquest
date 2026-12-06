import { I18nPort } from '../../../core/i18n';
import { chestIconOf } from './chest-icon';
import type { ItemIconColor } from './item-icon';
import { ChestEditorAction } from './chest-manage-display';
import {
  ChestLimitPeriod,
  ChestPrizeRequest,
  ChestPrizeResponse,
  ChestRarity,
  ChestRarityWeights,
  ChestRequest,
  ChestResponse,
  ChestStatus,
  DEFAULT_CHEST_RARITY_WEIGHTS,
  isCoinsPrize,
  isItemPrize,
  isXpPrize,
  suggestRarity,
} from './chest.models';
import {
  MAX_CHEST_COIN_PRIZE,
  MAX_CHEST_PURCHASE_LIMIT,
  MAX_CHEST_RARITY_WEIGHT,
  MAX_CHEST_XP_PRIZE,
} from './market-input-limits';

/**
 * Technical and PRD constraints for course chest fields (US-12002, US-14145, DEC-032).
 */
export const MAX_CHEST_NAME_LENGTH = 50;
export const MAX_CHEST_DESCRIPTION_LENGTH = 500;
export const MIN_CHEST_PRICE = 1;
export const MAX_CHEST_PRICE = 999999;
/** tpi-market `ChestLimits.MAX_PRIZES` (`@Size(max = 100)` on the request prizes). */
export const MAX_CHEST_PRIZES = 100;

/**
 * The four sequential steps of the chest editor wizard (US-14145).
 */
export const CHEST_EDITOR_STEPS = ['data', 'prizes', 'rarities', 'review'] as const;
export type ChestEditorStep = (typeof CHEST_EDITOR_STEPS)[number];

/**
 * Representation of one prize entry in the editor state. An `ITEM` prize names its offer; a
 * `COINS` prize carries `coinAmount` and no offer (DEC-035 H6); an `XP` prize carries `xpAmount`
 * and no offer (DEC-033). Coins and XP suggest their rarity from their amount, one XP judged as one
 * coin ({@link chestPrizeSuggestionValue}).
 */
export interface ChestEditorPrize {
  readonly id: number;
  /** `ITEM` when omitted. */
  readonly kind?: 'ITEM' | 'COINS' | 'XP';
  readonly sourceOfferId: number | null;
  /** Coins a `COINS` prize gives. */
  readonly coinAmount?: number | null;
  /** XP an `XP` prize gives. */
  readonly xpAmount?: number | null;
  readonly rarity: ChestRarity;
  readonly suggestedRarity?: ChestRarity | null;
  readonly isCustomRarity?: boolean;
}

/**
 * Weight of each rarity as the professor typed it, like `coinPrice`: a field can be empty or out
 * of range while it is being edited. Read with {@link chestEditorWeights}.
 */
export type ChestEditorRarityWeights = { readonly [K in keyof ChestRarityWeights]: string };

/** Keys of the weights, from Common to Legendary, as the columns of the rarities step. */
export const CHEST_WEIGHT_KEYS: Readonly<Record<ChestRarity, keyof ChestRarityWeights>> = {
  COMMON: 'common',
  RARE: 'rare',
  EPIC: 'epic',
  LEGENDARY: 'legendary',
};

/**
 * Unified editor form state holding all fields across the 4 steps (US-14145).
 */
export interface ChestEditorFormValue {
  readonly name: string;
  readonly description: string;
  readonly coinPrice: string;
  readonly showProbabilities: boolean;
  readonly limitEnabled: boolean;
  readonly limitMax: string;
  readonly limitPeriod: ChestLimitPeriod;
  readonly iconShape: number;
  readonly iconVariant: ItemIconColor;
  readonly rarityWeights: ChestEditorRarityWeights;
  readonly prizes: readonly ChestEditorPrize[];
}

/**
 * Validation errors for the "data" step.
 */
export interface ChestDataStepErrors {
  readonly name?: string;
  readonly coinPrice?: string;
  readonly description?: string;
  readonly limitMax?: string;
}

/**
 * Validation errors for the "prizes" step.
 */
export interface ChestPrizesStepErrors {
  readonly prizes?: string;
}

/**
 * Validation errors for the "rarities" step: one per weight out of range, and `draw` when every
 * weight is valid but no rarity with prizes has weight (tpi-market `ChestRules`, `rarity_weights`).
 */
export interface ChestRaritiesStepErrors {
  readonly weights?: Partial<Record<keyof ChestRarityWeights, string>>;
  readonly draw?: string;
}

/**
 * Coin value each prize offer is judged by, by offer id: what its rarity is suggested from
 * (DEC-031). Built with {@link chestPrizeValues}.
 */
export type ChestPrizeValues = ReadonlyMap<number, number>;

/**
 * Returns a blank chest editor form value with defaults (DEC-032).
 */
export function emptyChestEditorForm(): ChestEditorFormValue {
  return {
    name: '',
    description: '',
    coinPrice: '',
    showProbabilities: true,
    limitEnabled: false,
    limitMax: '',
    limitPeriod: 'DAY',
    iconShape: 1,
    iconVariant: 'default',
    rarityWeights: chestEditorWeightsText(DEFAULT_CHEST_RARITY_WEIGHTS),
    prizes: [],
  };
}

/** The weights as the fields of the rarities step show them. */
export function chestEditorWeightsText(weights: ChestRarityWeights): ChestEditorRarityWeights {
  return {
    common: String(weights.common),
    rare: String(weights.rare),
    epic: String(weights.epic),
    legendary: String(weights.legendary),
  };
}

/**
 * A typed weight when it is a whole number from 0 to `MAX_CHEST_RARITY_WEIGHT` (tpi-market
 * `ChestLimits.MAX_RARITY_WEIGHT`), or `null` otherwise: empty, negative, decimal or text.
 * @param raw what the professor typed
 * @returns the weight, or `null` when it is not a valid one
 */
export function parseChestRarityWeight(raw: string): number | null {
  const trimmed = raw.trim();
  if (!/^[0-9]+$/.test(trimmed)) return null;
  const weight = Number(trimmed);
  return weight <= MAX_CHEST_RARITY_WEIGHT ? weight : null;
}

/**
 * The weights of the form as numbers, or `null` while any of them is not a valid one.
 * @param form the editor state
 * @returns the weights, or `null`
 */
export function chestEditorWeights(form: ChestEditorFormValue): ChestRarityWeights | null {
  const common = parseChestRarityWeight(form.rarityWeights.common);
  const rare = parseChestRarityWeight(form.rarityWeights.rare);
  const epic = parseChestRarityWeight(form.rarityWeights.epic);
  const legendary = parseChestRarityWeight(form.rarityWeights.legendary);
  return common == null || rare == null || epic == null || legendary == null
    ? null
    : { common, rare, epic, legendary };
}

/**
 * Seeds the editor form from an existing ChestResponse when editing.
 */
export function chestEditorFormFromResponse(chest: ChestResponse): ChestEditorFormValue {
  const icon = chestIconOf(chest);
  return {
    name: chest.name,
    description: chest.description ?? '',
    coinPrice: String(chest.coinPrice),
    showProbabilities: chest.showProbabilities,
    limitEnabled: chest.purchaseLimit != null,
    limitMax: chest.purchaseLimit ? String(chest.purchaseLimit.maxPerStudent) : '',
    limitPeriod: chest.purchaseLimit?.period ?? 'DAY',
    iconShape: icon.shape,
    iconVariant: icon.variant,
    rarityWeights: chestEditorWeightsText(chest.rarityWeights),
    prizes: chest.prizes.map((prize, index) => {
      const kind = editorPrizeKind(prize);
      // tpi-market sends no suggestion for XP: the editor suggests it from the amount, as it does
      // when the prize is added.
      const suggestedRarity =
        prize.suggestedRarity ??
        (kind.kind === 'XP' && kind.xpAmount != null && chest.coinPrice > 0
          ? suggestRarity(kind.xpAmount, chest.coinPrice)
          : null);
      return {
        id: index + 1,
        ...kind,
        rarity: prize.rarity,
        suggestedRarity,
        isCustomRarity: suggestedRarity == null || prize.rarity !== suggestedRarity,
      };
    }),
  };
}

/** The kind fields of a saved prize: its offer, its coins or its XP. */
function editorPrizeKind(
  prize: ChestPrizeResponse,
): Pick<ChestEditorPrize, 'kind' | 'sourceOfferId' | 'coinAmount' | 'xpAmount'> {
  if (isCoinsPrize(prize)) {
    return { kind: 'COINS', sourceOfferId: null, coinAmount: prize.coinAmount ?? null };
  }
  if (isXpPrize(prize)) {
    return { kind: 'XP', sourceOfferId: null, xpAmount: prize.xpAmount ?? null };
  }
  return { kind: 'ITEM', sourceOfferId: prize.sourceOfferId };
}

/**
 * Serializes the editor state into a backend ChestRequest payload.
 */
export function chestEditorFormToRequest(
  form: ChestEditorFormValue,
  version?: number,
): ChestRequest {
  const parsedPrice = Number(form.coinPrice.trim());
  const purchaseLimit = form.limitEnabled
    ? {
        maxPerStudent: Number(form.limitMax.trim()),
        period: form.limitPeriod,
      }
    : undefined;

  return {
    name: form.name.trim(),
    description: form.description.trim() || undefined,
    coinPrice: parsedPrice,
    showProbabilities: form.showProbabilities,
    purchaseLimit,
    iconShape: form.iconShape,
    iconVariant: form.iconVariant,
    // The rarities step does not let an invalid weight through; one left as it is goes as typed,
    // and the backend refuses it on its field.
    rarityWeights: {
      common: Number(form.rarityWeights.common.trim()),
      rare: Number(form.rarityWeights.rare.trim()),
      epic: Number(form.rarityWeights.epic.trim()),
      legendary: Number(form.rarityWeights.legendary.trim()),
    },
    // An item prize without an offer is left out; a coins or XP prize carries its amount and no
    // offer.
    prizes: form.prizes
      .filter(p => !isChestEditorItemPrize(p) || p.sourceOfferId != null)
      .map(chestEditorPrizeRequest),
    ...(version !== undefined ? { version } : {}),
  };
}

/** The request of one prize the editor keeps. */
function chestEditorPrizeRequest(p: ChestEditorPrize): ChestPrizeRequest {
  if (isChestEditorCoinsPrize(p)) {
    return { rewardKind: 'COINS', coinAmount: p.coinAmount ?? undefined, rarity: p.rarity };
  }
  if (isChestEditorXpPrize(p)) {
    return { rewardKind: 'XP', xpAmount: p.xpAmount ?? undefined, rarity: p.rarity };
  }
  return { rewardKind: 'ITEM', sourceOfferId: p.sourceOfferId!, rarity: p.rarity };
}

/**
 * Validates the "data" step fields according to backend constraints and i18n messages.
 */
export function validateChestDataStep(
  form: ChestEditorFormValue,
  i18n?: I18nPort | null,
): ChestDataStepErrors {
  const errors: Record<string, string> = {};
  const t = (key: string, params?: Record<string, string | number>): string =>
    i18n ? i18n.t(key, params) : key;

  // Name validation
  const trimmedName = form.name.trim();
  if (!trimmedName) {
    errors['name'] = t('marketplace.chests.editor.errors.nameRequired');
  } else if (form.name.length > MAX_CHEST_NAME_LENGTH) {
    errors['name'] = t('marketplace.chests.editor.errors.nameTooLong', {
      max: MAX_CHEST_NAME_LENGTH,
    });
  }

  // Price validation
  const rawPrice = form.coinPrice.trim();
  if (!rawPrice) {
    errors['coinPrice'] = t('marketplace.chests.editor.errors.priceRequired');
  } else {
    const numPrice = Number(rawPrice);
    if (
      !/^[0-9]+$/.test(rawPrice) ||
      !Number.isInteger(numPrice) ||
      numPrice < MIN_CHEST_PRICE ||
      numPrice > MAX_CHEST_PRICE
    ) {
      errors['coinPrice'] = t('marketplace.chests.editor.errors.priceRange');
    }
  }

  // Description validation
  if (form.description.length > MAX_CHEST_DESCRIPTION_LENGTH) {
    errors['description'] = t('marketplace.chests.editor.errors.descriptionTooLong', {
      max: MAX_CHEST_DESCRIPTION_LENGTH,
    });
  }

  // Purchase limit validation
  if (form.limitEnabled) {
    const rawLimit = form.limitMax.trim();
    const numLimit = Number(rawLimit);
    if (
      !rawLimit ||
      !/^[0-9]+$/.test(rawLimit) ||
      !Number.isInteger(numLimit) ||
      numLimit <= 0 ||
      numLimit > MAX_CHEST_PURCHASE_LIMIT
    ) {
      errors['limitMax'] = t('marketplace.chests.manage.form.limitMaxError');
    }
  }

  return errors;
}

/**
 * Returns whether all fields in the "data" step are valid.
 */
export function isChestDataStepValid(form: ChestEditorFormValue): boolean {
  return Object.keys(validateChestDataStep(form)).length === 0;
}

/**
 * Value of each prize offer, by offer id. A prize of the saved chest is worth its frozen copy
 * (`itemValue`), not the offer as it is today: tpi-market keeps the copy of every saved prize whose
 * offer is sent again (`ChestPrizeMerger`, DEC-032). Any other offer is worth its current price.
 * @param savedPrizes prizes of the chest being edited; empty when creating
 * @param offers course offers the professor can pick from
 * @returns the value of each offer id
 */
export function chestPrizeValues(
  savedPrizes: readonly (Pick<ChestPrizeResponse, 'sourceOfferId' | 'itemValue'> &
    Partial<Pick<ChestPrizeResponse, 'rewardKind'>>)[],
  offers: readonly { readonly id: number; readonly coinPrice: number }[],
): ChestPrizeValues {
  const values = new Map<number, number>();
  for (const offer of offers) values.set(offer.id, offer.coinPrice);
  // Coins and XP prizes have no offer, so they are not keyed here.
  for (const prize of savedPrizes) {
    if (isItemPrize(prize) && prize.itemValue != null) {
      values.set(prize.sourceOfferId, prize.itemValue);
    }
  }
  return values;
}

/** Whether an editor prize is a coins prize (DEC-035 H6). */
export function isChestEditorCoinsPrize(prize: Pick<ChestEditorPrize, 'kind'>): boolean {
  return prize.kind === 'COINS';
}

/** Whether an editor prize is an XP prize (DEC-033). */
export function isChestEditorXpPrize(prize: Pick<ChestEditorPrize, 'kind'>): boolean {
  return prize.kind === 'XP';
}

/** Whether an editor prize is an item of an offer, the default kind. */
export function isChestEditorItemPrize(prize: Pick<ChestEditorPrize, 'kind'>): boolean {
  return !isChestEditorCoinsPrize(prize) && !isChestEditorXpPrize(prize);
}

/**
 * Coins a typed amount stands for, when it is a whole number from 1 to `MAX_CHEST_COIN_PRIZE`
 * (tpi-market `ChestLimits.MAX_COIN_PRIZE`), or `null` otherwise.
 * @param raw what the professor typed
 * @returns the amount, or `null` when it is not a valid one
 */
export function parseChestCoinAmount(raw: string): number | null {
  const trimmed = raw.trim();
  if (!/^[0-9]+$/.test(trimmed)) return null;
  const amount = Number(trimmed);
  return amount >= 1 && amount <= MAX_CHEST_COIN_PRIZE ? amount : null;
}

/**
 * XP a typed amount stands for, when it is a whole number from 1 to `MAX_CHEST_XP_PRIZE`
 * (tpi-market `ChestLimits.MAX_XP_PRIZE`), or `null` otherwise.
 * @param raw what the professor typed
 * @returns the amount, or `null` when it is not a valid one
 */
export function parseChestXpAmount(raw: string): number | null {
  const trimmed = raw.trim();
  if (!/^[0-9]+$/.test(trimmed)) return null;
  const amount = Number(trimmed);
  return amount >= 1 && amount <= MAX_CHEST_XP_PRIZE ? amount : null;
}

/** The chest price when it is a valid one, or `null` while the professor is typing it. */
function validChestPrice(form: ChestEditorFormValue): number | null {
  const raw = form.coinPrice.trim();
  if (!/^[0-9]+$/.test(raw)) return null;
  const price = Number(raw);
  return price >= MIN_CHEST_PRICE && price <= MAX_CHEST_PRICE ? price : null;
}

/**
 * Adds a prize of the given offer, at the end, in the rarity its value suggests for the current
 * price (DEC-031). An offer already in the chest, or a chest that already has
 * {@link MAX_CHEST_PRIZES}, leaves the form as it is.
 * @param form the editor state
 * @param offerId the offer to add
 * @param values value of each offer, from {@link chestPrizeValues}
 * @returns the new editor state
 */
export function addChestEditorPrize(
  form: ChestEditorFormValue,
  offerId: number,
  values: ChestPrizeValues,
): ChestEditorFormValue {
  if (form.prizes.length >= MAX_CHEST_PRIZES) return form;
  if (form.prizes.some(prize => prize.sourceOfferId === offerId)) return form;
  const price = validChestPrice(form);
  const value = values.get(offerId);
  const suggested = price != null && value != null ? suggestRarity(value, price) : null;
  const id = form.prizes.reduce((max, prize) => Math.max(max, prize.id), 0) + 1;
  return {
    ...form,
    prizes: [
      ...form.prizes,
      {
        id,
        sourceOfferId: offerId,
        rarity: suggested ?? 'COMMON',
        suggestedRarity: suggested,
        isCustomRarity: false,
      },
    ],
  };
}

/**
 * Adds a coins prize, at the end, in the rarity its amount suggests for the current price, as an
 * offer of that price would (DEC-031, DEC-035 H6). Unlike an offer, the same amount can be added
 * more than once. An amount out of range, or a chest that already has {@link MAX_CHEST_PRIZES},
 * leaves the form as it is.
 * @param form the editor state
 * @param amount coins the prize gives, 1 to `MAX_CHEST_COIN_PRIZE`
 * @returns the new editor state
 */
export function addChestEditorCoinsPrize(
  form: ChestEditorFormValue,
  amount: number,
): ChestEditorFormValue {
  if (form.prizes.length >= MAX_CHEST_PRIZES) return form;
  if (parseChestCoinAmount(String(amount)) == null) return form;
  const price = validChestPrice(form);
  const suggested = price != null ? suggestRarity(amount, price) : null;
  const id = form.prizes.reduce((max, prize) => Math.max(max, prize.id), 0) + 1;
  return {
    ...form,
    prizes: [
      ...form.prizes,
      {
        id,
        kind: 'COINS',
        sourceOfferId: null,
        coinAmount: amount,
        rarity: suggested ?? 'COMMON',
        suggestedRarity: suggested,
        isCustomRarity: false,
      },
    ],
  };
}

/**
 * Adds an XP prize, at the end, in the rarity its amount suggests for the current price, one XP
 * judged as one coin, as a coins prize does (DEC-031, DEC-033). The suggestion only places the
 * prize: XP still counts as 0 coins in the average return. The same amount can be added more than
 * once. An amount out of range, or a chest that already has {@link MAX_CHEST_PRIZES}, leaves the
 * form as it is.
 * @param form the editor state
 * @param amount XP the prize gives, 1 to `MAX_CHEST_XP_PRIZE`
 * @returns the new editor state
 */
export function addChestEditorXpPrize(
  form: ChestEditorFormValue,
  amount: number,
): ChestEditorFormValue {
  if (form.prizes.length >= MAX_CHEST_PRIZES) return form;
  if (parseChestXpAmount(String(amount)) == null) return form;
  const price = validChestPrice(form);
  const suggested = price != null ? suggestRarity(amount, price) : null;
  const id = form.prizes.reduce((max, prize) => Math.max(max, prize.id), 0) + 1;
  return {
    ...form,
    prizes: [
      ...form.prizes,
      {
        id,
        kind: 'XP',
        sourceOfferId: null,
        xpAmount: amount,
        rarity: suggested ?? 'COMMON',
        suggestedRarity: suggested,
        isCustomRarity: false,
      },
    ],
  };
}

/**
 * Removes one prize, by its editor id.
 * @param form the editor state
 * @param prizeId editor id of the prize
 * @returns the new editor state
 */
export function removeChestEditorPrize(
  form: ChestEditorFormValue,
  prizeId: number,
): ChestEditorFormValue {
  return { ...form, prizes: form.prizes.filter(prize => prize.id !== prizeId) };
}

/**
 * Removes every prize of an offer. A draft saved before the editor could hold the same offer more
 * than once; taking the offer out of the chest takes all of them.
 * @param form the editor state
 * @param offerId the offer to take out
 * @returns the new editor state
 */
export function removeChestEditorOffer(
  form: ChestEditorFormValue,
  offerId: number,
): ChestEditorFormValue {
  return { ...form, prizes: form.prizes.filter(prize => prize.sourceOfferId !== offerId) };
}

/**
 * Value a prize suggests its rarity from (DEC-031): the amount of a coins prize, the XP of an XP
 * prize (one XP judged as one coin) or the value of the offer of an item prize.
 * @param prize the editor prize
 * @param values value of each offer, from {@link chestPrizeValues}
 * @returns the value, or `undefined` when there is none to judge by
 */
export function chestPrizeSuggestionValue(
  prize: ChestEditorPrize,
  values: ChestPrizeValues,
): number | undefined {
  if (isChestEditorCoinsPrize(prize)) return prize.coinAmount ?? undefined;
  if (isChestEditorXpPrize(prize)) return prize.xpAmount ?? undefined;
  return prize.sourceOfferId == null ? undefined : values.get(prize.sourceOfferId);
}

/**
 * Suggests again the rarity of every prize for the current price (DEC-031); a coins or XP prize is
 * judged by its amount ({@link chestPrizeSuggestionValue}). A prize that follows
 * its suggestion moves with it; one whose rarity the professor picked keeps it and only updates
 * the suggestion. While the price is not a valid one, nothing changes.
 * @param form the editor state
 * @param values value of each offer, from {@link chestPrizeValues}
 * @returns the new editor state, or the same one when no prize changed
 */
export function resuggestChestRarities(
  form: ChestEditorFormValue,
  values: ChestPrizeValues,
): ChestEditorFormValue {
  const price = validChestPrice(form);
  if (price == null) return form;
  let changed = false;
  const prizes = form.prizes.map(prize => {
    const value = chestPrizeSuggestionValue(prize, values);
    if (value == null) return prize;
    const suggested = suggestRarity(value, price);
    const rarity = prize.isCustomRarity ? prize.rarity : suggested;
    if (suggested === prize.suggestedRarity && rarity === prize.rarity) return prize;
    changed = true;
    return { ...prize, rarity, suggestedRarity: suggested };
  });
  return changed ? { ...form, prizes } : form;
}

/**
 * Validates the "prizes" step: at least one prize and at most {@link MAX_CHEST_PRIZES}. Any offer
 * tpi-market lists can be a prize, timed boosts included.
 * @param form the editor state
 * @param i18n translation port; without it the keys are returned
 * @returns the step errors
 */
export function validateChestPrizesStep(
  form: ChestEditorFormValue,
  i18n?: I18nPort | null,
): ChestPrizesStepErrors {
  const t = (key: string, params?: Record<string, string | number>): string =>
    i18n ? i18n.t(key, params) : key;
  if (form.prizes.length === 0) {
    return { prizes: t('marketplace.chests.editor.errors.prizesRequired') };
  }
  if (form.prizes.length > MAX_CHEST_PRIZES) {
    return {
      prizes: t('marketplace.chests.editor.errors.prizesTooMany', { max: MAX_CHEST_PRIZES }),
    };
  }
  return {};
}

/**
 * Moves one prize to a rarity the professor picks. Picking its suggestion makes it follow the
 * price again; any other rarity stays when the price changes (`resuggestChestRarities`). A prize
 * without a suggestion yet (no valid price) keeps the rarity as picked. Its place in the list,
 * which is the order tpi-market saves, does not change.
 * @param form the editor state
 * @param prizeId editor id of the prize
 * @param rarity the rarity to move it to
 * @returns the new editor state, or the same one when nothing changed
 */
export function moveChestEditorPrize(
  form: ChestEditorFormValue,
  prizeId: number,
  rarity: ChestRarity,
): ChestEditorFormValue {
  const isCustomRarity = (prize: ChestEditorPrize): boolean =>
    prize.suggestedRarity == null || rarity !== prize.suggestedRarity;
  return withPrizes(form, prize =>
    prize.id === prizeId &&
    (prize.rarity !== rarity || prize.isCustomRarity !== isCustomRarity(prize))
      ? { ...prize, rarity, isCustomRarity: isCustomRarity(prize) }
      : prize,
  );
}

/**
 * Puts one prize back in its suggested rarity, so it follows the price again. A prize without a
 * suggestion yet stays where it is.
 * @param form the editor state
 * @param prizeId editor id of the prize
 * @returns the new editor state, or the same one when nothing changed
 */
export function resetChestPrizeRarity(
  form: ChestEditorFormValue,
  prizeId: number,
): ChestEditorFormValue {
  return withPrizes(form, prize => (prize.id === prizeId ? suggestedPrize(prize) : prize));
}

/**
 * Puts every prize back in its suggested rarity.
 * @param form the editor state
 * @returns the new editor state, or the same one when nothing changed
 */
export function resetAllChestPrizeRarities(form: ChestEditorFormValue): ChestEditorFormValue {
  return withPrizes(form, suggestedPrize);
}

/** Whether any prize is out of its suggested rarity, so "Volver a lo sugerido" has work to do. */
export function hasCustomChestRarities(form: ChestEditorFormValue): boolean {
  return form.prizes.some(prize => suggestedPrize(prize) !== prize);
}

/**
 * Sets the weights back to the defaults of DEC-032 (60/25/12/3). The prizes stay where they are.
 * @param form the editor state
 * @returns the new editor state
 */
export function resetChestRarityWeights(form: ChestEditorFormValue): ChestEditorFormValue {
  return { ...form, rarityWeights: chestEditorWeightsText(DEFAULT_CHEST_RARITY_WEIGHTS) };
}

/**
 * Validates the "rarities" step: every weight a whole number from 0 to `MAX_CHEST_RARITY_WEIGHT`,
 * and some rarity with prizes with weight, or there is nothing to draw and tpi-market refuses the
 * chest (`ChestRules.validate`, `rarity_weights` / `VALIDATION_INVALID_VALUE`).
 * @param form the editor state
 * @param i18n translation port; without it the keys are returned
 * @returns the step errors
 */
export function validateChestRaritiesStep(
  form: ChestEditorFormValue,
  i18n?: I18nPort | null,
): ChestRaritiesStepErrors {
  const t = (key: string, params?: Record<string, string | number>): string =>
    i18n ? i18n.t(key, params) : key;
  const weights: Partial<Record<keyof ChestRarityWeights, string>> = {};
  for (const key of Object.values(CHEST_WEIGHT_KEYS)) {
    if (parseChestRarityWeight(form.rarityWeights[key]) == null) {
      weights[key] = t('marketplace.chests.editor.rarities.weightError', {
        max: MAX_CHEST_RARITY_WEIGHT,
      });
    }
  }
  if (Object.keys(weights).length > 0) return { weights };
  const parsed = chestEditorWeights(form)!;
  const drawable = form.prizes.some(prize => parsed[CHEST_WEIGHT_KEYS[prize.rarity]] > 0);
  return form.prizes.length > 0 && !drawable
    ? { draw: t('marketplace.chests.editor.rarities.nothingToDraw') }
    : {};
}

/** The prize in its suggested rarity, or the same prize when it already is or has none yet. */
function suggestedPrize(prize: ChestEditorPrize): ChestEditorPrize {
  const suggested = prize.suggestedRarity;
  if (suggested == null) return prize;
  return prize.rarity === suggested && !prize.isCustomRarity
    ? prize
    : { ...prize, rarity: suggested, isCustomRarity: false };
}

/** Maps the prizes and keeps the same form when none changed. */
function withPrizes(
  form: ChestEditorFormValue,
  map: (prize: ChestEditorPrize) => ChestEditorPrize,
): ChestEditorFormValue {
  const prizes = form.prizes.map(map);
  return prizes.some((prize, index) => prize !== form.prizes[index]) ? { ...form, prizes } : form;
}

/**
 * Compares two form values to determine if any user changes exist.
 */
export function isChestEditorDirty(
  current: ChestEditorFormValue,
  pristine: ChestEditorFormValue,
): boolean {
  return JSON.stringify(current) !== JSON.stringify(pristine);
}

/**
 * Step that holds a field the editor marks from a tpi-market refusal (`chestEditorFieldErrors`):
 * the prizes on Premios, the weights on Rarezas, everything else on Datos.
 * @param field the editor key of the field
 * @returns the index of its step
 */
export function chestEditorFieldStep(field: string): number {
  if (field === 'prizes') return CHEST_EDITOR_STEPS.indexOf('prizes');
  if (field === 'rarityWeights') return CHEST_EDITOR_STEPS.indexOf('rarities');
  return CHEST_EDITOR_STEPS.indexOf('data');
}

/** The two buttons of the review step: the main one on the right and the other beside it. */
export interface ChestEditorActions {
  readonly primary: ChestEditorAction;
  readonly secondary: ChestEditorAction;
}

/**
 * Actions of the review step by the status of the chest (Taiga #14156): a new chest or a draft is
 * saved or published; a published one keeps its changes and can be deactivated; a deactivated one
 * keeps its changes and can be reactivated.
 * @param status the status of the saved chest, `null` while it is new
 * @returns the two actions
 */
export function chestEditorActions(status: ChestStatus | null): ChestEditorActions {
  switch (status) {
    case 'PUBLISHED':
      return { primary: 'saveChanges', secondary: 'deactivate' };
    case 'DEACTIVATED':
      return { primary: 'saveChanges', secondary: 'reactivate' };
    default:
      return { primary: 'publish', secondary: 'saveDraft' };
  }
}

/**
 * Editor keys (`chestEditorFieldErrors`) of the fields that differ between two states, so the
 * error tpi-market gave a field goes away once the professor changes it.
 * @param before the state before the change
 * @param after the state after it
 * @returns the keys of the changed fields
 */
export function chestEditorChangedFields(
  before: ChestEditorFormValue,
  after: ChestEditorFormValue,
): readonly string[] {
  const same = (a: unknown, b: unknown): boolean => JSON.stringify(a) === JSON.stringify(b);
  const changed: string[] = [];
  if (before.name !== after.name) changed.push('name');
  if (before.description !== after.description) changed.push('description');
  if (before.coinPrice !== after.coinPrice) changed.push('coinPrice');
  if (
    before.limitEnabled !== after.limitEnabled ||
    before.limitMax !== after.limitMax ||
    before.limitPeriod !== after.limitPeriod
  ) {
    changed.push('limitMax');
  }
  if (!same(before.rarityWeights, after.rarityWeights)) changed.push('rarityWeights');
  if (!same(before.prizes, after.prizes)) changed.push('prizes');
  return changed;
}
