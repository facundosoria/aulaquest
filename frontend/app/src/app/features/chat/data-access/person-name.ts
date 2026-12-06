import { UNNAMED_PARTICIPANT_LABEL } from '../../courses/data-access/cohort-groups.models';

const UUID_TEXT = /[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/i;
const STUDENT_PREFIX = /^estudiante(?:\s+[0-9a-f]{4,})?$/i;

/** A label built from an id, not from the person's name. */
export function isPlaceholderPersonName(value: string | null | undefined): boolean {
  const name = value?.trim() ?? '';
  if (!name) return true;
  if (UUID_TEXT.test(name)) return true;
  if (STUDENT_PREFIX.test(name)) return true;
  if (name === UNNAMED_PARTICIPANT_LABEL) return true;
  return /^(participante|un usuario|desconocido)$/i.test(name);
}

/**
 * What stays on screen when a profile cannot be read: the text already there, unless it
 * carries a raw id, and the neutral label when there is nothing to keep.
 */
export function unresolvedPersonLabel(given: string | null | undefined, neutral: string): string {
  const text = given?.trim() ?? '';
  return text && !UUID_TEXT.test(text) ? text : neutral;
}

/** First and last name, or null when the profile has no real name. */
export function joinedPersonName(
  firstNames: string | null | undefined,
  lastNames: string | null | undefined,
): string | null {
  const full = `${firstNames ?? ''} ${lastNames ?? ''}`.replace(/\s+/g, ' ').trim();
  return isPlaceholderPersonName(full) ? null : full;
}
