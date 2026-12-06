import { DecimalUsd, formatUsd } from './decimal-usd';
import { abbreviateUuid as abbreviate, isNotApplicableAmount } from './ai-consumption-users-format';

/**
 * Shared presentation helpers of the AI consumption screens.
 *
 * The number-splitting rules of these screens live once here so every widget reads money, ids and
 * course labels the same way: the locale comes from `I18nPort.locale()` (the same source the
 * shared state uses), a UUID is always abbreviated with the same head length, and the professor
 * sentinel is honored by a single predicate. A widget that needs a different width still calls
 * `abbreviateUuid` directly; a widget that needs a verb ("No aplica") reads the i18n key.
 */

/** How many characters of a UUID the consumption screens show before abbreviating it. */
export const CONSUMPTION_UUID_VISIBLE = 8;

/** Whether a money value is the sentinel a professor brings ("no allocation"). */
export const isProfessorSentinel = isNotApplicableAmount;

/** Abbreviated id of a UUID, the same shape the table and the pools use. */
export function abbreviateUuid(uuid: string, visible: number = CONSUMPTION_UUID_VISIBLE): string {
  return abbreviate(uuid, visible);
}

/**
 * Money of the consumption screens, printed with the separators of the given locale. The amount
 * stays an exact string (never floats); only the grouping and the decimal separator change.
 *
 * @param amount amount the service sent.
 * @param locale locale of the active language.
 * @returns the formatted amount.
 */
export function moneyOf(amount: DecimalUsd, locale: string): string {
  return formatUsd(amount, locale);
}

/**
 * Label of a course: its resolved name, or the caller's "unnamed course" text. The id is never
 * shown, not even abbreviated: a UUID means nothing to the admin reading the screen.
 *
 * @param id course id.
 * @param names resolved names by id, when the caller has them.
 * @param unnamed text to show while the name is on its way or when it cannot be read.
 * @returns the label to show; empty when there is no course.
 */
export function courseLabelOf(
  id: string,
  names: ReadonlyMap<string, string> | undefined,
  unnamed: string,
): string {
  const trimmed = id?.trim() ?? '';
  if (trimmed === '') {
    return '';
  }
  return names?.get(trimmed) ?? unnamed;
}
