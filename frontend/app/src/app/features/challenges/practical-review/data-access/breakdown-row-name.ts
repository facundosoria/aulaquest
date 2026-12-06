import type { I18nPort } from '../../../../core/i18n/i18n.port';
import type { BreakdownRow } from './attempt-feedback.rules';

/** Engine dimensions the dictionary names; a plan item can carry one of them as its id. */
const DIMENSION_IDS: ReadonlySet<string> = new Set([
  'CORRECTNESS',
  'PERFORMANCE',
  'COMPLEXITY',
  'STYLE',
]);

/** `short_functions` as `Short functions`: the id said in words, for a row nobody gave a name. */
export function humanizeCriterionId(id: string): string {
  const words = id.replace(/[_-]+/g, ' ').trim();
  return words.charAt(0).toUpperCase() + words.slice(1);
}

/** The dictionary lookups that name a row; build them once with {@link rowNamers}. */
export interface RowNamers {
  /** Translates an engine dimension, such as `CORRECTNESS`. */
  readonly dimensionName: (dimension: string) => string;
  /** Translates a built-in catalog criterion id, or returns null when the id is not one. */
  readonly criterionName: (id: string) => string | null;
}

/** Dictionary key prefixes owned by the row naming. */
const DIMENSION_KEY = 'practicalReview.dimension.';
const CRITERION_KEY = 'practicalReview.criterion.';

/** `Short-Functions` as `short_functions`: the form the catalog and the dictionary use. */
function normalizeCriterionId(id: string): string {
  return id.toLowerCase().replace(/-/g, '_');
}

/** The dictionary lookups of the breakdown rows, in the language the student reads. */
export function rowNamers(i18n: I18nPort): RowNamers {
  return {
    dimensionName: dimension => i18n.t(`${DIMENSION_KEY}${dimension}`),
    criterionName: (id): string | null => {
      const key = `${CRITERION_KEY}${normalizeCriterionId(id)}`;
      return i18n.has(key) ? i18n.t(key) : null;
    },
  };
}

/**
 * The name for a bare id: an engine dimension or a built-in criterion through the dictionary, the
 * id said in words otherwise (a criterion the teacher defined).
 */
export function criterionIdName(id: string, namers: RowNamers): string {
  const dimension = id.toUpperCase();
  if (DIMENSION_IDS.has(dimension)) return namers.dimensionName(dimension);
  return namers.criterionName(id) ?? humanizeCriterionId(id);
}

/**
 * The name the student reads for a row of the breakdown. A name the teacher or the correction gave
 * wins. A row whose label is only its own id (the back sends none for the items of a grading plan)
 * is named through the dictionary when it is an engine dimension or a built-in catalog criterion,
 * and said in words otherwise, so the screen never shows a bare identifier such as `short_functions`.
 * @param row the row to name
 * @param namers the dictionary lookups, from {@link rowNamers}
 */
export function breakdownRowName(row: BreakdownRow, namers: RowNamers): string {
  if (row.label === null) return namers.dimensionName(row.dimension ?? '');
  if (row.label !== row.id) return row.label;
  return criterionIdName(row.id, namers);
}
