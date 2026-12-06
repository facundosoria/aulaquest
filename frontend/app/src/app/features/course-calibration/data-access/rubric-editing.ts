import {
  anchorsComplete,
  DIMENSIONS,
  LEVELS,
  RubricAnchor,
  RubricAnchors,
  RubricDimension,
  weightBalance,
} from './calibration.models';
import { weightError } from './rubric-weights';

/**
 * Editing rules of an institutional rubric (five fixed dimensions), shared by the course rubric
 * editor and the admin template editor: both have the same shape and the same publish check.
 */

/** @returns an anchor with every field empty */
export const emptyAnchor = (): RubricAnchor => ({
  behavior: '',
  reference_score: null,
  example: '',
});

/** @returns the dimension with every anchor level present while editing */
export function withAllAnchors(dimension: RubricDimension): RubricDimension {
  const anchors: RubricAnchors = dimension.anchors ?? { low: null, medium: null, high: null };
  return {
    ...dimension,
    anchors: {
      low: anchors.low ?? emptyAnchor(),
      medium: anchors.medium ?? emptyAnchor(),
      high: anchors.high ?? emptyAnchor(),
    },
  };
}

/**
 * @param loaded the dimensions the backend sent (any order, some may be missing)
 * @returns the five institutional dimensions in display order, ready to edit
 */
export function institutionalDimensions(
  loaded: readonly RubricDimension[] | null | undefined,
): RubricDimension[] {
  return DIMENSIONS.map(key => {
    const found = loaded?.find(dimension => dimension.key === key);
    return withAllAnchors(
      found ?? { key, label: null, criterion: '', anchors: null, weight: null },
    );
  });
}

/**
 * @param dimension a dimension of the rubric
 * @param t translates an i18n key
 * @returns its label from the template, or the default name of the dimension
 */
export function dimensionLabel(dimension: RubricDimension, t: (key: string) => string): string {
  // An empty or blank label falls back to the default name too, so `??` would not do.
  const label = dimension.label?.trim() ?? '';
  return label.length > 0
    ? label
    : t(`courses.calibration.rubricEditor.dimensions.${dimension.key}`);
}

/**
 * @param dimension a dimension of the rubric
 * @param t translates an i18n key
 * @returns the disclosure summary: its weight and whether its anchors are complete
 */
export function dimensionSummary(dimension: RubricDimension, t: (key: string) => string): string {
  const weight =
    dimension.weight === null || dimension.weight === undefined
      ? t('courses.calibration.rubricEditor.noWeight')
      : `${dimension.weight} %`;
  return anchorsComplete(dimension.anchors)
    ? weight
    : `${weight} · ${t('courses.calibration.rubricEditor.anchorsPending')}`;
}

/** @returns the typed number, or null when the field is empty or not a number */
export function parseNumber(value: string): number | null {
  if (value.trim() === '') {
    return null;
  }
  const parsed = Number(value);
  return Number.isFinite(parsed) ? parsed : null;
}

/**
 * @param dimensions the rubric being edited
 * @returns the i18n key and parameters of its weight summary (missing, extra or complete)
 */
export function balanceMessage(dimensions: readonly Pick<RubricDimension, 'weight'>[]): {
  key: string;
  params: Record<string, number>;
} {
  const { total, missing } = weightBalance(dimensions);
  const base = 'courses.calibration.rubricEditor.balance';
  if (missing > 0) {
    return { key: `${base}.missing`, params: { total, missing } };
  }
  if (missing < 0) {
    return { key: `${base}.extra`, params: { total, extra: -missing } };
  }
  return { key: `${base}.complete`, params: { total } };
}

/**
 * The publish check of the backend, done first so the person sees where: a name, five whole
 * weights from 1 to 100 adding up to 100 (stricter than the backend, see `rubric-weights.ts`)
 * and complete increasing anchors with whole-number scores from 0 to 100.
 *
 * @param name the rubric name
 * @param dimensions the five dimensions, every anchor level present
 * @param t translates an i18n key
 * @param balanceText the weight summary, shown on the first weight when only the total is wrong
 * @returns the errors addressed as `name` or `KEY.field`, in the order the fields appear
 */
export function institutionalRubricErrors(
  name: string,
  dimensions: readonly RubricDimension[],
  t: (key: string) => string,
  balanceText: string,
): Record<string, string> {
  const errors: Record<string, string> = {};
  const key = (suffix: string): string => `courses.calibration.rubricEditor.errors.${suffix}`;
  if (!name.trim()) {
    errors['name'] = t(key('name'));
  }
  for (const dimension of dimensions) {
    if (weightError(dimension.weight)) {
      errors[`${dimension.key}.weight`] = t(key('weight'));
    }
    for (const level of LEVELS) {
      const anchor = dimension.anchors?.[level] ?? emptyAnchor();
      if (!anchor.behavior?.trim()) {
        errors[`${dimension.key}.${level}.behavior`] = t(key('behavior'));
      }
      const score = anchor.reference_score;
      if (
        score === null ||
        score === undefined ||
        !Number.isInteger(score) ||
        score < 0 ||
        score > 100
      ) {
        errors[`${dimension.key}.${level}.reference_score`] = t(key('score'));
      }
    }
    const anchorFields = LEVELS.flatMap(level => [
      `${dimension.key}.${level}.behavior`,
      `${dimension.key}.${level}.reference_score`,
    ]);
    if (!anchorFields.some(field => errors[field]) && !anchorsComplete(dimension.anchors)) {
      errors[`${dimension.key}.high.reference_score`] = t(key('increasing'));
    }
  }
  if (
    !weightBalance(dimensions).valid &&
    !Object.keys(errors).some(field => field.endsWith('.weight'))
  ) {
    errors[`${DIMENSIONS[0]}.weight`] = balanceText;
  }
  return errors;
}
