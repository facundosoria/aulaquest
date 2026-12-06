import { formatPlatformNumber } from '../../../../core/format';
/**
 * The scale a professor loads points and students read grades in (HU71).
 *
 * It is presentation only (D15): the backend stores, grades and publishes
 * everything on 100, and returns it on 100 along with the scale. This front
 * multiplies by 10 what the professor types on a scale of 10 and divides by 10
 * what it shows, so the contract with the engine never changes.
 */
export type GradeScale = 10 | 100;

/** The scale of every content composed before HU71, and of any without one. */
export const DEFAULT_GRADE_SCALE: GradeScale = 100;

/** The scales the professor can choose from, the default first. */
export const GRADE_SCALES: readonly GradeScale[] = [100, 10];

/**
 * Reads the scale of a content. Anything but 10 is the default, so a content
 * read before the backend sends the field still shows on 100.
 * @param value the `gradeScale` the backend sent, if any
 * @returns 10 or 100
 */
export const gradeScaleOf = (value: number | null | undefined): GradeScale =>
  value === 10 ? 10 : DEFAULT_GRADE_SCALE;

/**
 * How many times bigger a value on 100 is than the same value on the scale.
 * @param scale the scale of the content
 * @returns 10 for a scale of 10, 1 for a scale of 100
 */
const storedPerShown = (scale: GradeScale): number => 100 / scale;

/**
 * Converts a value the backend sent on 100 into cents of the content's scale.
 *
 * Works on whole cents, rounding half away from zero: 87,55 on a scale of 10
 * is 8,755 and shows as 8,76, where `(87.55 / 10).toFixed(2)` would give
 * "8.75" from floating-point drift. Negative points (a penalty, HU69) round the
 * same way, so -87,55 shows as -8,76.
 * @param valueOn100 a grade or points, on 100 and with up to two decimals
 * @param scale the scale of the content
 * @returns the value in cents of the scale, e.g. 876 for 8,76
 */
export const toScaleCents = (valueOn100: number, scale: GradeScale): number => {
  const centsOn100 = Math.round(Math.abs(valueOn100) * 100);
  const centsOnScale = Math.round(centsOn100 / storedPerShown(scale));
  // A value that rounds to zero is 0, never -0 ("-0,00" is not a grade).
  return centsOnScale === 0 ? 0 : Math.sign(valueOn100) * centsOnScale;
};

/** Locale a grade is written in when the caller does not say: the Argentine one, as before. */
const DEFAULT_GRADE_LOCALE = 'es-AR';

/**
 * Formats cents with two decimals, with the decimal separator of the language.
 * @param cents the amount in cents
 * @param locale the locale of the active language
 * @returns the amount, e.g. "8,76" in `es-AR` and "8.76" in `en`
 */
export const formatCents = (cents: number, locale = DEFAULT_GRADE_LOCALE): string =>
  formatPlatformNumber(cents === 0 ? 0 : cents / 100, '1.2-2', locale);

/**
 * Formats a grade or points the backend sent on 100 in the content's scale.
 * @param valueOn100 a grade or points, on 100
 * @param scale the scale of the content
 * @param locale the locale of the active language
 * @returns the value on the scale, e.g. "8,76" for 87,55 on a scale of 10 (`es-AR`)
 */
export const formatInScale = (
  valueOn100: number,
  scale: GradeScale,
  locale = DEFAULT_GRADE_LOCALE,
): string => formatCents(toScaleCents(valueOn100, scale), locale);

/**
 * Converts cents the professor typed on the content's scale into cents on 100,
 * which is what the backend validates and stores. Exact: two decimals times 10
 * never need rounding.
 * @param centsOnScale the amount in cents of the scale
 * @param scale the scale of the content
 * @returns the amount in cents on 100, e.g. 3330 for 3,33 on a scale of 10
 */
export const toStoredCents = (centsOnScale: number, scale: GradeScale): number =>
  centsOnScale * storedPerShown(scale);

/**
 * Moves an amount typed on one scale to another, for a professor who changes
 * the scale before saving: 50,00 on 100 is 5,00 on 10. Going up is exact;
 * going down rounds half away from zero, so 33,33 becomes 3,33.
 * @param cents the amount in cents of the scale it was typed in
 * @param from the scale it was typed in
 * @param to the scale to move it to
 * @returns the amount in cents of the new scale
 */
export const convertScaleCents = (cents: number, from: GradeScale, to: GradeScale): number =>
  toScaleCents(toStoredCents(cents, from) / 100, to);

/**
 * The total the points of a content add up to, in cents of its scale: 10,00
 * on a scale of 10 and 100,00 on a scale of 100. Stored, it is always 100,00.
 * @param scale the scale of the content
 * @returns 1000 or 10000
 */
export const fullScoreCents = (scale: GradeScale): number => scale * 100;
