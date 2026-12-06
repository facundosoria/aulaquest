import { FieldEntry, flattenFreeObject } from '../../../data-access/calibration-facade';

/** One line of the calibration profile as the ADMIN reads it: a field and its value as text. */
export type ProfileEntry = FieldEntry;

/** Fields shown first, in this order, each under the spellings T07 may use. */
const FIRST_FIELDS: readonly (readonly string[])[] = [
  ['goldenSetVersionId', 'golden_set_version_id'],
  ['rubricVersionId', 'rubric_version_id'],
];

/** i18n keys of the fields llm-service sends; any other field keeps its own name. */
const FIELD_LABEL_KEYS: Readonly<Record<string, string>> = {
  goldenSetVersionId: 'admin.calibration.profile.fields.goldenSetVersion',
  golden_set_version_id: 'admin.calibration.profile.fields.goldenSetVersion',
  rubricVersionId: 'admin.calibration.profile.fields.rubricVersion',
  rubric_version_id: 'admin.calibration.profile.fields.rubricVersion',
  configuredAt: 'admin.calibration.profile.fields.configuredAt',
  configured_at: 'admin.calibration.profile.fields.configuredAt',
};

/**
 * Turns the institutional calibration profile into the lines to show. Every field
 * llm-service sends is shown (see `flattenFreeObject`), with the golden set and the
 * rubric first.
 *
 * @param profile the answer of the facade, untouched.
 * @returns the lines, empty when the answer is not an object or has no fields.
 */
export function toProfileEntries(profile: unknown): ProfileEntry[] {
  return flattenFreeObject(profile).sort((a, b) => rankOf(a.key) - rankOf(b.key));
}

/**
 * i18n key of the name of a profile field.
 *
 * @param key the field as T07 sends it.
 * @returns the i18n key, or null when the field is not known (it shows its own name).
 */
export function profileLabelKeyOf(key: string): string | null {
  return FIELD_LABEL_KEYS[key] ?? null;
}

/**
 * Position of a field among the lines: the golden set, the rubric, then the rest.
 *
 * @param key the field name or path.
 * @returns the rank; the lower, the earlier.
 */
function rankOf(key: string): number {
  const index = FIRST_FIELDS.findIndex(spellings => spellings.includes(key));
  return index === -1 ? FIRST_FIELDS.length : index;
}
