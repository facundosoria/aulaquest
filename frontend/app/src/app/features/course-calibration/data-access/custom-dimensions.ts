import { Level, LEVELS, RubricAnchor, RubricAnchors } from './calibration.models';
import { PackDimension } from './catalogs.models';
import { weightError, weightTotal } from './rubric-weights';

/**
 * Editing rules of the free dimensions of a modular rubric (an overlay of a challenge), shared by
 * its editor and its tests. A field that failed is addressed as `index.field` (`0.weight`,
 * `1.low.behavior`), the name as `name` and the whole list as `dimensions`.
 */

/** @returns an anchor with every field empty */
export const emptyAnchor = (): RubricAnchor => ({
  behavior: '',
  reference_score: null,
  example: '',
});

/** @returns the three anchor levels, all empty */
export const emptyAnchors = (): RubricAnchors => ({
  low: emptyAnchor(),
  medium: emptyAnchor(),
  high: emptyAnchor(),
});

/** @returns the dimension with every anchor level present while editing */
export function withEveryAnchor(dimension: PackDimension): PackDimension {
  const anchors = dimension.anchors ?? emptyAnchors();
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
 * @param dimensions the dimensions already in the rubric
 * @returns a new dimension with a key no other one uses and nothing else filled in
 */
export function newDimension(dimensions: readonly PackDimension[]): PackDimension {
  const taken = new Set(dimensions.map(dimension => dimension.key.trim()));
  let n = taken.size + 1;
  while (taken.has(`dimension_${n}`)) {
    n += 1;
  }
  return { key: `dimension_${n}`, label: '', criterion: '', anchors: emptyAnchors(), weight: null };
}

/** @param dimension a dimension @param level an anchor level @returns the anchor, never null */
export function anchorOf(dimension: PackDimension, level: Level): RubricAnchor {
  return dimension.anchors[level] ?? emptyAnchor();
}

/** @returns the typed number, or null when the field is empty or not a number */
export function parseNumber(value: string): number | null {
  if (value.trim() === '') {
    return null;
  }
  const parsed = Number(value);
  return Number.isFinite(parsed) ? parsed : null;
}

/** Translations the checks need, so the rules stay free of the i18n service. */
export interface DimensionMessages {
  required: string;
  duplicateKey: string;
  weight: string;
  score: string;
  noDimensions: string;
  /** @param total what the weights add up to */
  weights(total: number): string;
}

/**
 * The backend's checks, done first so the teacher sees where. A draft already needs every field
 * of every dimension; publishing also needs one dimension at least and weights adding up to 100.
 *
 * @param name the overlay name
 * @param dimensions the dimensions being edited
 * @param messages the texts of the errors
 * @param toPublish whether the list must also be publishable
 * @returns the errors by field, empty when it passes
 */
export function customDimensionErrors(
  name: string,
  dimensions: readonly PackDimension[],
  messages: DimensionMessages,
  toPublish: boolean,
): Record<string, string> {
  const errors: Record<string, string> = {};
  if (!name.trim()) {
    errors['name'] = messages.required;
  }
  const keys = new Set<string>();
  dimensions.forEach((dimension, i) => {
    const key = dimension.key.trim();
    if (!key) {
      errors[`${i}.key`] = messages.required;
    } else if (keys.has(key)) {
      errors[`${i}.key`] = messages.duplicateKey;
    }
    keys.add(key);
    if (!dimension.label.trim()) {
      errors[`${i}.label`] = messages.required;
    }
    if (!dimension.criterion.trim()) {
      errors[`${i}.criterion`] = messages.required;
    }
    if (weightError(dimension.weight)) {
      errors[`${i}.weight`] = messages.weight;
    }
    for (const level of LEVELS) {
      const anchor = anchorOf(dimension, level);
      if (!anchor.behavior?.trim()) {
        errors[`${i}.${level}.behavior`] = messages.required;
      }
      if (!anchor.example?.trim()) {
        errors[`${i}.${level}.example`] = messages.required;
      }
      const score = anchor.reference_score;
      if (score === null || !Number.isInteger(score) || score < 0 || score > 100) {
        errors[`${i}.${level}.reference_score`] = messages.score;
      }
    }
  });
  if (toPublish) {
    const { total } = weightTotal(dimensions);
    if (dimensions.length === 0) {
      errors['dimensions'] = messages.noDimensions;
    } else if (total !== 100) {
      errors['dimensions'] = messages.weights(total);
    }
  }
  return errors;
}
