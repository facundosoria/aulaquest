/**
 * Money helpers of the AI consumption screens.
 *
 * The llm-service (Servicio de LLM / Inteligencia Artificial) sends every amount as an exact decimal string in USD with up to four
 * decimals (`"16.7500"`) and never as a JSON number. These helpers keep that string exact when they
 * show it; only percentages turn amounts into numbers, and only to draw them, never to validate.
 */

/** An amount in USD exactly as the service sends it: a decimal string with up to four decimals. */
export type DecimalUsd = string;

/** A non-negative amount with up to four decimals, the only shape the service accepts. */
const USD_AMOUNT_PATTERN = /^\d+(\.\d{1,4})?$/;

/** An amount the service may send, including a negative remaining amount. */
const SIGNED_DECIMAL_PATTERN = /^(-?)(\d+)(?:\.(\d+))?$/;

/** Decimals an amount always shows. */
const MIN_DECIMALS = 2;

/** What a missing value shows. */
const EMPTY_VALUE = '—';

/** Highest number of decimals a percentage shows. */
const PERCENT_DECIMALS = 2;

/** Half a cent in 1/10^`USD_SCALE` dollars: below it an amount rounds to zero at two decimals. */
const HALF_CENT_UNITS = 50n;

/** Marker written before every amount. */
const USD_PREFIX = 'US$ ';

/** Most decimals the service sends in an amount; exact sums and averages keep this many. */
export const USD_SCALE = 4;

/**
 * Whether an amount typed by the admin has the shape the service accepts. The service still has
 * the last word: this only avoids a request that is bound to fail with `422 invalid_amount`.
 *
 * @param value amount as typed.
 * @returns true for a non-negative amount with up to four decimals.
 */
export function isValidUsdAmount(value: string): boolean {
  return USD_AMOUNT_PATTERN.test(value.trim());
}

/**
 * Writes an amount for the admin: the integer part is grouped with the separators of the locale.
 * By default nothing is rounded and every significant decimal is kept (at least two). With
 * `fractionDigits` the amount is rounded half up on its digits (never through a `number`) to that
 * many decimals, so a column of amounts lines up.
 *
 * @param amount amount as the service sends it.
 * @param locale locale of the active language (`I18nPort.locale()`).
 * @param fractionDigits fixed number of decimals; every significant decimal when left out.
 * @returns the amount with its USD marker, or the input untouched when it cannot be read.
 */
export function formatUsd(amount: DecimalUsd, locale: string, fractionDigits?: number): string {
  const parts = SIGNED_DECIMAL_PATTERN.exec(amount.trim());
  if (!parts) {
    return amount;
  }
  const [, sign, digits, fraction = ''] = parts;
  const [integer, decimals] =
    fractionDigits === undefined
      ? [digits, fraction.padEnd(MIN_DECIMALS, '0').replace(/0+$/, '').padEnd(MIN_DECIMALS, '0')]
      : roundDecimals(digits, fraction, fractionDigits);
  const grouped = groupingFormatOf(locale).format(BigInt(integer));
  const separator = decimals ? decimalSeparatorOf(locale) : '';
  // An amount that rounds to zero carries no sign: `-0.001` reads `US$ 0,00`, not `-US$ 0,00`.
  const shownSign = /^0+$/.test(integer + decimals) ? '' : sign;
  return `${shownSign}${USD_PREFIX}${grouped}${separator}${decimals}`;
}

/**
 * Writes an amount for a summary figure: two decimals, and "< US$ 0,01" for a cost that is not zero
 * but would round to it, so a month with usage never reads as US$ 0,00.
 *
 * @param amount amount as the service sends it.
 * @param locale locale of the active language.
 * @returns the amount, or the input untouched when it cannot be read.
 */
export function formatUsdRounded(amount: DecimalUsd, locale: string): string {
  const units = toUnits(amount);
  if (units !== null && units > 0n && units < HALF_CENT_UNITS) {
    return `< ${formatUsd('0.01', locale, 2)}`;
  }
  return formatUsd(amount, locale, 2);
}

/**
 * Adds exact amounts without turning them into a `number`, so the total of many periods keeps every
 * cent the service sent.
 *
 * @param amounts amounts as the service sends them.
 * @returns the total with `USD_SCALE` decimals, e.g. `"5.0000"`, or null when an amount cannot be
 *   read: a total that skipped it would be shown as exact while it is not.
 */
export function sumUsd(amounts: readonly DecimalUsd[]): DecimalUsd | null {
  let total = 0n;
  for (const amount of amounts) {
    const units = toUnits(amount);
    if (units === null) {
      return null;
    }
    total += units;
  }
  return fromUnits(total);
}

/**
 * Difference between two exact amounts, without turning them into a `number`.
 *
 * @param minuend amount to subtract from.
 * @param subtrahend amount subtracted.
 * @returns the difference with `USD_SCALE` decimals (negative when smaller), or null when either
 *   amount cannot be read.
 */
export function subtractUsd(minuend: DecimalUsd, subtrahend: DecimalUsd): DecimalUsd | null {
  const left = toUnits(minuend);
  const right = toUnits(subtrahend);
  return left === null || right === null ? null : fromUnits(left - right);
}

/**
 * Whether two amounts are the same money, whatever zeros they are written with: `"500"`,
 * `"500.00"` and `"500.0000"` are one amount. Used to tell a funds update that changes nothing.
 *
 * @param a amount as typed or as the service sends it.
 * @param b the other amount.
 * @returns true when both can be read and are equal; false when either cannot be read.
 */
export function sameUsdAmount(a: DecimalUsd, b: DecimalUsd): boolean {
  const left = toUnits(a);
  return left !== null && left === toUnits(b);
}

/**
 * Orders two amounts exactly, on their units and never as floating point numbers, to sort a
 * column of money. An amount that cannot be read goes after every readable one.
 *
 * @param a amount as the service sends it.
 * @param b the other amount.
 * @returns a negative number when `a` is smaller, positive when larger, zero when equal.
 */
export function compareUsd(a: DecimalUsd, b: DecimalUsd): number {
  const left = toUnits(a);
  const right = toUnits(b);
  if (left === null || right === null) {
    return (left === null ? 1 : 0) - (right === null ? 1 : 0);
  }
  return left < right ? -1 : left > right ? 1 : 0;
}

/**
 * Average of an amount over a count (the cost per call), rounded half up to `USD_SCALE` decimals
 * on integers. As in `formatUsd`, half up applies to the magnitude: a negative amount rounds away
 * from zero like its positive, instead of being truncated toward zero.
 *
 * @param total amount to share out.
 * @param count how many parts.
 * @returns the average, or null when the count is not a positive whole number (zero, negative,
 *   `NaN`) or the amount cannot be read.
 */
export function averageUsd(total: DecimalUsd, count: number): DecimalUsd | null {
  const units = toUnits(total);
  // `BigInt` throws on NaN or a fraction, so only a positive whole count gets that far.
  if (units === null || !Number.isInteger(count) || count <= 0) {
    return null;
  }
  const divisor = BigInt(count);
  const magnitude = units < 0n ? -units : units;
  const average = (magnitude * 2n + divisor) / (divisor * 2n);
  return fromUnits(units < 0n ? -average : average);
}

/**
 * Change of an amount against a previous one, in percent. Like `percentOf`, the result is a
 * `number` only to show it: the amounts themselves are never summed or compared as numbers.
 *
 * @param current amount now.
 * @param previous amount it is compared with.
 * @returns the change (`25` is +25 %), or null when the previous amount is zero or unreadable. It
 *   is measured against the size of the previous amount, so going up from a negative one (a refund)
 *   is a rise, not a fall.
 */
export function percentChange(current: DecimalUsd, previous: DecimalUsd): number | null {
  const now = toUnits(current);
  const before = toUnits(previous);
  if (now === null || before === null || before === 0n) {
    return null;
  }
  const base = before < 0n ? -before : before;
  return (Number(now - before) / Number(base)) * 100;
}

/**
 * Share of a whole, to draw a bar or a percentage. Never use it to compare or validate amounts.
 *
 * @param part amount consumed.
 * @param whole amount it is measured against.
 * @returns the percentage, or null when the whole is not positive or an amount cannot be read.
 */
export function percentOf(part: DecimalUsd, whole: DecimalUsd): number | null {
  const partValue = Number(part);
  const wholeValue = Number(whole);
  if (!Number.isFinite(partValue) || !Number.isFinite(wholeValue) || wholeValue <= 0) {
    return null;
  }
  return (partValue / wholeValue) * 100;
}

/**
 * Writes a percentage with at most two decimals in the locale.
 *
 * @param value percentage as the service sends it (`"25.00"`) or as `percentOf` computes it.
 * @param locale locale of the active language.
 * @returns the percentage followed by ` %`, or a dash when there is none.
 */
export function formatPercent(value: string | number | null, locale: string): string {
  const numeric = typeof value === 'string' ? Number(value) : value;
  if (numeric === null || !Number.isFinite(numeric)) {
    return EMPTY_VALUE;
  }
  const text = new Intl.NumberFormat(locale, { maximumFractionDigits: PERCENT_DECIMALS }).format(
    numeric,
  );
  return `${text} %`;
}

/**
 * Rounds the digits of an amount half up to `digits` decimals, on the text, with `BigInt`.
 *
 * @returns the integer digits and the decimals, padded to `digits`.
 */
function roundDecimals(integer: string, fraction: string, digits: number): [string, string] {
  if (fraction.length <= digits) {
    return [integer, fraction.padEnd(digits, '0')];
  }
  const roundUp = Number(fraction[digits]) >= 5 ? 1n : 0n;
  const scaled = (BigInt(integer + fraction.slice(0, digits)) + roundUp)
    .toString()
    .padStart(digits + 1, '0');
  return [scaled.slice(0, scaled.length - digits), scaled.slice(scaled.length - digits)];
}

/** An amount as a whole number of 1/10^`USD_SCALE` dollars, or null when it cannot be read. */
function toUnits(amount: DecimalUsd): bigint | null {
  const parts = SIGNED_DECIMAL_PATTERN.exec(amount.trim());
  if (!parts) {
    return null;
  }
  const [, sign, integer, fraction = ''] = parts;
  const units = BigInt(integer + fraction.slice(0, USD_SCALE).padEnd(USD_SCALE, '0'));
  return sign ? -units : units;
}

/** Writes a whole number of 1/10^`USD_SCALE` dollars back as an amount. */
function fromUnits(units: bigint): DecimalUsd {
  const sign = units < 0n ? '-' : '';
  const digits = (units < 0n ? -units : units).toString().padStart(USD_SCALE + 1, '0');
  return `${sign}${digits.slice(0, -USD_SCALE)}.${digits.slice(-USD_SCALE)}`;
}

/** Grouping formatters by locale: a screen formats hundreds of amounts with the same one. */
const GROUPING_FORMATS = new Map<string, Intl.NumberFormat>();

/** Decimal separators by locale, read once from `Intl`. */
const DECIMAL_SEPARATORS = new Map<string, string>();

/** Formatter that groups the integer part of an amount in the locale, created once per locale. */
function groupingFormatOf(locale: string): Intl.NumberFormat {
  let format = GROUPING_FORMATS.get(locale);
  if (!format) {
    format = new Intl.NumberFormat(locale, { useGrouping: true });
    GROUPING_FORMATS.set(locale, format);
  }
  return format;
}

/**
 * Decimal separator of a locale.
 *
 * @param locale locale to ask.
 * @returns the separator, a dot when the locale does not report one.
 */
function decimalSeparatorOf(locale: string): string {
  let separator = DECIMAL_SEPARATORS.get(locale);
  if (separator === undefined) {
    separator =
      new Intl.NumberFormat(locale).formatToParts(1.1).find(part => part.type === 'decimal')
        ?.value ?? '.';
    DECIMAL_SEPARATORS.set(locale, separator);
  }
  return separator;
}
