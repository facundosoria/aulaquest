/**
 * The course credits the ADMIN types, in credits, against the USD total llm-service still stores
 * (`PUT …/ai-budget` takes `total_usd`). 1 USD = 100 000 credits (`CREDITS_V1`), and a USD total
 * keeps up to four decimals, so 10 credits (0,0001 USD) is the smallest step: every whole number of
 * credits that is a multiple of ten converts exactly, both ways, with no rounding.
 */

/** Credits in 0,0001 USD. */
const CREDITS_PER_USD_UNIT = 10n;
/** 0,0001 USD units in 1 USD. */
const UNITS_PER_USD = 10_000n;
/** Longest total the contract takes (13 digits, like the credit commands). */
const MAX_DIGITS = 13;

/** Why a typed course total is refused: not a whole multiple of ten, or below the minimum. */
export type CourseCreditsTotalError = 'invalid' | 'belowMinimum';

/**
 * A typed total of credits as digits only, or null when it is not a whole number. Thousands may be
 * grouped with a consistent separator: dots, commas or spaces (`200.000`); anything else, such as a decimal, is refused.
 */
export function parseCreditsTotal(value: string): string | null {
  const text = value.trim();
  if (!/^\d{1,3}([., ])\d{3}(?:\1\d{3})*$/.test(text) && !/^\d+$/.test(text)) return null;
  const digits = text.replace(/[., ]/g, '');
  const normalized = digits.replace(/^0+(?=\d)/, '');
  return normalized.length <= MAX_DIGITS ? normalized : null;
}

/**
 * Exact USD of a total of credits, as `total_usd` takes it.
 *
 * @param credits whole credits, a multiple of ten.
 * @returns the USD with four decimals (`"2.0000"` for 200 000), or null when it does not convert.
 */
export function creditsToUsd(credits: string): string | null {
  if (!/^\d+$/.test(credits)) return null;
  const amount = BigInt(credits);
  if (amount % CREDITS_PER_USD_UNIT !== 0n) return null;
  const units = amount / CREDITS_PER_USD_UNIT;
  const integer = units / UNITS_PER_USD;
  const fraction = (units % UNITS_PER_USD).toString().padStart(4, '0');
  return `${integer}.${fraction}`;
}

/**
 * Credits of a USD total as llm-service stores it (up to four decimals).
 *
 * @param usd exact USD with a dot decimal, e.g. `"2.5000"`.
 * @returns whole credits as text, or null when it is not a USD amount.
 */
export function usdToCredits(usd: string): string | null {
  const match = /^(\d+)(?:\.(\d{1,4}))?$/.exec(usd.trim());
  if (!match) return null;
  const [, integer, fraction = ''] = match;
  const units = BigInt(integer) * UNITS_PER_USD + BigInt(fraction.padEnd(4, '0'));
  return (units * CREDITS_PER_USD_UNIT).toString();
}

/**
 * What is wrong with a typed total, or null when it can be reviewed.
 *
 * @param value the total as typed.
 * @param minimum credits the course already committed (given out plus in Market); null when
 *   unknown, which never blocks.
 */
export function courseCreditsTotalError(
  value: string,
  minimum: string | null,
): CourseCreditsTotalError | null {
  const credits = parseCreditsTotal(value);
  if (credits === null || creditsToUsd(credits) === null) return 'invalid';
  if (minimum !== null && /^\d+$/.test(minimum) && BigInt(credits) < BigInt(minimum))
    return 'belowMinimum';
  return null;
}

/**
 * The least the course total can be: what is given out to students plus what Market pools commit.
 * When the pools could not be read, only what is given out counts, so an unknown never blocks.
 *
 * @returns the minimum as text, or null when what is given out is unknown too.
 */
export function minimumCourseCredits(
  allocated: string | null,
  market: string | null,
): string | null {
  if (allocated === null || !/^\d+$/.test(allocated)) return null;
  const inMarket = market !== null && /^\d+$/.test(market) ? BigInt(market) : 0n;
  return (BigInt(allocated) + inMarket).toString();
}
