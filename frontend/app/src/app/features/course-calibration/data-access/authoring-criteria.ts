import { adjustLlmWeights } from '../../challenges/practical-challenges/data-access/plan-items';
import { AUTHORING_LIMITS, AuthoringDimensionInput } from './rubric-authoring.models';

/** A criterion as the teacher writes it. The technical key is derived from the name. */
export interface Criterion {
  name: string;
  weight: number;
  description: string;
}

/** The weights of every rubric add up to this. */
export const WEIGHT_TOTAL = 100;

const KEY_MAX = 40;
const FALLBACK_KEY = 'criterio';

/**
 * @param name the name of a criterion
 * @returns its key: lowercase, without accents, every run of other characters as `_`, at most 40
 */
export function criterionKey(name: string): string {
  const key = name
    .toLowerCase()
    .normalize('NFD')
    .replace(/[̀-ͯ]/g, '')
    .replace(/[^a-z0-9]+/g, '_')
    .replace(/^_+|_+$/g, '')
    .slice(0, KEY_MAX)
    .replace(/_+$/g, '');
  return key || FALLBACK_KEY;
}

/**
 * @param names the names of the criteria, in order
 * @returns one unique key per criterion; a repeated key gets `_2`, `_3`... and stays within 40
 */
export function criterionKeys(names: readonly string[]): string[] {
  const used = new Set<string>();
  return names.map(name => {
    const base = criterionKey(name);
    let key = base;
    for (let n = 2; used.has(key); n++) {
      const suffix = `_${n}`;
      key = base.slice(0, KEY_MAX - suffix.length) + suffix;
    }
    used.add(key);
    return key;
  });
}

/** @returns the sum of the weights, rounded to the two decimals the weights carry */
export function weightTotal(criteria: readonly Criterion[]): number {
  const sum = criteria.reduce((total, item) => total + (Number(item.weight) || 0), 0);
  return Math.round(sum * 100) / 100;
}

/**
 * Scales the weights proportionally so they add up to exactly 100, with two decimals: the same
 * "Ajustar a 100 %" as the rubric of a practical challenge (`adjustLlmWeights`). While every
 * weight is 0 they stay as they are.
 */
export function adjustToTotal(criteria: readonly Criterion[]): Criterion[] {
  const adjusted = adjustLlmWeights(
    criteria.map((item, index) => ({
      criterionId: String(index),
      label: item.name,
      description: item.description,
      weight: String(Number(item.weight) || 0),
    })),
  );
  return criteria.map((item, index) => ({ ...item, weight: Number(adjusted[index].weight) }));
}

/** @returns the criteria as the authoring endpoints take them */
export function toDimensionInputs(criteria: readonly Criterion[]): AuthoringDimensionInput[] {
  const keys = criterionKeys(criteria.map(item => item.name));
  return criteria.map((item, index) => ({
    key: keys[index],
    name: item.name.trim(),
    weight: Number(item.weight) || 0,
    description: item.description.trim(),
  }));
}

const normalize = (text: string): string =>
  text.trim().toLowerCase().normalize('NFD').replace(/[̀-ͯ]/g, '').replace(/\s+/g, ' ');

/**
 * @returns a fingerprint of the criteria (name, description and weight, order ignored): two
 *   rubrics with the same fingerprint evaluate the same thing
 */
export function criteriaSignature(criteria: readonly Criterion[]): string {
  return JSON.stringify(
    criteria
      .map(item => [normalize(item.name), normalize(item.description), Number(item.weight) || 0])
      .sort(),
  );
}

/**
 * @returns a fingerprint of the structure of the criteria (name and description, in order) that a
 *   draft of levels and cases depends on. The draft is aligned by position with the criteria, so
 *   moving one criterion up swaps its levels with the neighbor's: the same set of criteria in
 *   another order is not the criteria the draft was made for. Weights are left out on purpose:
 *   changing only a weight keeps the levels and the cases.
 */
export function criteriaOrderSignature(criteria: readonly Criterion[]): string {
  return JSON.stringify(criteria.map(item => [normalize(item.name), normalize(item.description)]));
}

/** What changed in a criterion between the version being changed and the new one. */
export type CriteriaChange =
  | { kind: 'removed'; name: string }
  | { kind: 'added'; name: string }
  | { kind: 'weight'; name: string; from: number; to: number }
  | { kind: 'description'; name: string };

/**
 * @param before the criteria of the version being changed
 * @param after the criteria as they are now
 * @returns the changes, matched by name (a renamed criterion reads as removed and added)
 */
export function criteriaChanges(
  before: readonly Criterion[],
  after: readonly Criterion[],
): CriteriaChange[] {
  if (criteriaSignature(before) === criteriaSignature(after)) return [];
  const find = (list: readonly Criterion[], name: string) =>
    list.find(item => normalize(item.name) === normalize(name));
  const changes: CriteriaChange[] = [];
  for (const old of before) {
    const now = find(after, old.name);
    if (!now) {
      changes.push({ kind: 'removed', name: old.name });
      continue;
    }
    const from = Number(old.weight) || 0;
    const to = Number(now.weight) || 0;
    if (from !== to) changes.push({ kind: 'weight', name: old.name, from, to });
    if (normalize(old.description) !== normalize(now.description)) {
      changes.push({ kind: 'description', name: old.name });
    }
  }
  for (const item of after) {
    if (!find(before, item.name)) changes.push({ kind: 'added', name: item.name.trim() });
  }
  return changes;
}

/** @returns whether the description is too short to tell the AI what to look at */
export const isShortDescription = (criterion: Criterion): boolean =>
  criterion.description.trim().length < AUTHORING_LIMITS.descriptionMin;

/** @returns whether the criterion has something to fix before moving on */
export const criterionHasIssues = (criterion: Criterion): boolean =>
  !criterion.name.trim() || isShortDescription(criterion);

/** Why the criteria step cannot move on yet, the first reason only. */
export type CriteriaBlock =
  | 'name'
  | 'weights'
  | 'criterionName'
  | 'shortDescription'
  | 'repeatedName'
  | 'templateUnchanged'
  | 'duplicate';

/**
 * @returns the first reason the criteria cannot move on, or null when they can. A new rubric equal
 *   to a course rubric loaded as template, or to another rubric of the course, is blocked; the
 *   platform template may be used as it is, and changing an existing rubric is never blocked for
 *   being equal (decisions of 2026-10-31).
 */
export function criteriaBlock(state: {
  nameReady: boolean;
  criteria: readonly Criterion[];
  templateUnchanged: boolean;
  duplicateOf: string | null;
}): CriteriaBlock | null {
  if (!state.nameReady) return 'name';
  if (weightTotal(state.criteria) !== WEIGHT_TOTAL) return 'weights';
  if (state.criteria.some(item => !item.name.trim())) return 'criterionName';
  const names = state.criteria.map(item => normalize(item.name));
  if (new Set(names).size !== names.length) return 'repeatedName';
  if (state.criteria.some(isShortDescription)) return 'shortDescription';
  if (state.templateUnchanged) return 'templateUnchanged';
  if (state.duplicateOf) return 'duplicate';
  return null;
}

/**
 * @param name the rubric name typed by the teacher
 * @param taken names of the rubrics of the course (the one being changed excluded)
 * @returns why the name cannot be confirmed, or null
 */
export function rubricNameProblem(
  name: string,
  taken: readonly string[],
): 'empty' | 'taken' | 'tooLong' | null {
  const value = name.trim();
  if (!value) return 'empty';
  if (value.length > AUTHORING_LIMITS.rubricNameMax) return 'tooLong';
  return isNameTaken(value, taken) ? 'taken' : null;
}

/**
 * The one comparison for "this name is already used" (same as the server): it ignores case,
 * accents and repeated spaces. Every place where a rubric or golden set name is typed uses it.
 *
 * @param name the name typed by the teacher
 * @param taken the names that already exist (the one being renamed excluded)
 * @returns whether another item already has that name
 */
export function isNameTaken(name: string, taken: readonly string[]): boolean {
  const key = normalize(name);
  return taken.some(item => normalize(item) === key);
}
