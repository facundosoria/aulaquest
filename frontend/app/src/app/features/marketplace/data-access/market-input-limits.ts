import { MAX_OFFER_COIN_PRICE } from './offer-price';

/**
 * Upper limits of the Market creation forms. tpi-market does not enforce the item mechanics,
 * auction amounts or chest purchase limit caps yet, so these are decisions of this front end,
 * not a mirror of the back end. Saved values above them are shown as they are and only have to
 * be corrected when the form sends them again.
 */
export const MAX_ITEM_CHARGES = 99;
export const MAX_ITEM_LIVES = 10;
export const MAX_ITEM_ATTEMPTS = 99;
/** tpi-market sells AI credits in packages of a multiple of 10 (`ValidOfferConfigurationValidator`). */
export const AI_CREDITS_STEP = 10;
/** Front-end ceiling of one AI credits package; LLM still checks it against the pool's package. */
export const MAX_AI_CREDITS_PACKAGE = 10000;

/** The credits typed for one package when they are a valid amount, else `null`. */
export function aiCreditsPackageOf(text: string): number | null {
  const value = Number(text.trim() || NaN);
  return Number.isInteger(value) &&
    value > 0 &&
    value % AI_CREDITS_STEP === 0 &&
    value <= MAX_AI_CREDITS_PACKAGE
    ? value
    : null;
}
/** Same ceiling as an auction: 14 days. */
export const MAX_BOOST_DURATION_MINUTES = 20160;
export const MAX_BOOST_MULTIPLIER = 10;
export const MAX_AUCTION_AMOUNT = MAX_OFFER_COIN_PRICE;
export const MAX_CHEST_PURCHASE_LIMIT = 999;
/** Mirrors tpi-market: `ChestLimits.MAX_RARITY_WEIGHT`. */
export const MAX_CHEST_RARITY_WEIGHT = 1000;
/** Mirrors tpi-market: `ChestLimits.MAX_COIN_PRIZE`, the most coins one coins prize gives (DEC-035 H6). */
export const MAX_CHEST_COIN_PRIZE = 999_999;
/** Mirrors tpi-market: `ChestLimits.MAX_XP_PRIZE`, the most XP one XP prize gives (DEC-033). */
export const MAX_CHEST_XP_PRIZE = 999_999;

/** One character of a whole number, for `appCodeField`. */
export const DIGIT_CHAR = /[0-9]/;
/** One character of a decimal number with either mark, for `appCodeField`. */
export const DECIMAL_CHAR = /[0-9.,]/;

/** Native `maxlength` of each numeric field: it stops typing and cuts what is pasted. */
export const MARKET_FIELD_LENGTH = {
  charges: String(MAX_ITEM_CHARGES).length,
  lives: String(MAX_ITEM_LIVES).length,
  aiCredits: String(MAX_AI_CREDITS_PACKAGE).length,
  attempts: String(MAX_ITEM_ATTEMPTS).length,
  boostDuration: String(MAX_BOOST_DURATION_MINUTES).length,
  /** `10.00` */
  multiplier: 5,
  auctionAmount: String(MAX_AUCTION_AMOUNT).length,
  finalPhase: String(MAX_BOOST_DURATION_MINUTES).length,
  /** Whole digits of the tpi-market `NUMERIC(19,2)` bid column. */
  bid: 17,
  /** Whole digits of the tpi-market `NUMERIC(12,2)` goal columns. */
  goalAmount: 10,
  chestPrice: String(MAX_OFFER_COIN_PRICE).length,
  chestPurchaseLimit: String(MAX_CHEST_PURCHASE_LIMIT).length,
  chestWeight: String(MAX_CHEST_RARITY_WEIGHT).length,
  chestCoinPrize: String(MAX_CHEST_COIN_PRIZE).length,
  chestXpPrize: String(MAX_CHEST_XP_PRIZE).length,
} as const;

/** Whether a multiplier stays under the cap with at most two decimals (float-safe). */
export function isBoostMultiplierWithinCap(multiplier: number): boolean {
  return (
    multiplier <= MAX_BOOST_MULTIPLIER &&
    Math.abs(multiplier * 100 - Math.round(multiplier * 100)) < 1e-9
  );
}
