import { roundWeight } from './llm-grading-rubric.models';
import { percentFormatter } from './percent-format';

/** What a number field of the grading plan accepts, as the backend validates it. */
export interface NumericFieldRule {
  readonly min: number;
  /** Largest value; null when there is none (the priority). */
  readonly max: number | null;
  /** Decimals allowed after the separator; 0 for whole numbers. */
  readonly decimals: number;
}

/** A weight: above 0, up to 100, two decimals. */
export const WEIGHT_FIELD: NumericFieldRule = { min: 0.01, max: 100, decimals: 2 };
/** The passing threshold and a minimum: 0 to 100, two decimals. */
export const PERCENT_FIELD: NumericFieldRule = { min: 0, max: 100, decimals: 2 };
/** Largest priority: the backend reads it as a Java `Integer`. */
export const PRIORITY_MAX = 2_147_483_647;
/** The priority: a whole number from 1 up to what the backend can read. */
export const PRIORITY_FIELD: NumericFieldRule = { min: 1, max: PRIORITY_MAX, decimals: 0 };

/**
 * Whether a text is a number on its way to be typed: digits, and one `.` or `,` when the field
 * takes decimals. Empty counts, so the field can be cleared.
 */
export function acceptsNumericText(text: string, rule: NumericFieldRule): boolean {
  const pattern = rule.decimals > 0 ? /^\d*([.,]\d*)?$/ : /^\d*$/;
  return pattern.test(text);
}

/**
 * Whether a key may be typed in a number field. Keys that do not write a character (arrows,
 * Backspace, Tab...) always pass; a letter or a second separator does not.
 * @param key `KeyboardEvent.key`
 * @param rest the text of the field without the selection the key would replace
 * @param rule what the field accepts
 */
export function acceptsNumericKey(key: string, rest: string, rule: NumericFieldRule): boolean {
  if (key.length !== 1) return true;
  if (/\d/.test(key)) return true;
  if (key === '.' || key === ',') return rule.decimals > 0 && !/[.,]/.test(rest);
  return false;
}

/** Rounds to the decimals of the rule, with the weight rounding the backend compares. */
function roundTo(value: number, decimals: number): number {
  if (decimals === 2) return roundWeight(value);
  const factor = 10 ** decimals;
  return Math.round(value * factor) / factor;
}

/**
 * Reads what was typed once the field is left: comma or dot as the separator, leading zeros gone,
 * rounded to the decimals of the rule and clamped to its range.
 * @returns the number, or null when the field is empty or holds no number
 */
export function parseNumericText(text: string, rule: NumericFieldRule): number | null {
  const trimmed = text.trim().replace(',', '.');
  if (trimmed === '' || trimmed === '.') return null;
  const value = Number(trimmed);
  if (!Number.isFinite(value)) return null;
  const clamped = Math.max(rule.min, rule.max === null ? value : Math.min(rule.max, value));
  const rounded = roundTo(clamped, rule.decimals);
  // Rounding may land under the minimum (0.004 with a minimum of 0.01): the minimum wins.
  return rounded < rule.min ? rule.min : rounded;
}

/**
 * The text a number field shows for a value; empty for none.
 * @param separator decimal separator of the screen language (`,` in Spanish), see
 *   {@link decimalSeparator}; the fields read both, so this is only what is shown
 */
export function numericText(value: number | null | undefined, separator = '.'): string {
  return value === null || value === undefined || Number.isNaN(value)
    ? ''
    : String(value).replace('.', separator);
}

/** The decimal separator of a locale, as the rest of the screen writes numbers. */
export function decimalSeparator(locale?: string | null): string {
  return percentFormatter(locale)(1.5).replace(/\d/g, '') || '.';
}
