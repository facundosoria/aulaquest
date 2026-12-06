import { Criterion, toDimensionInputs } from './authoring-criteria';

/*
 * The request to the platform AI is one text the teacher edits whole. It names every criterion
 * with its weight, as the server suggests it; these helpers tell whether those weights are still
 * the ones of the rubric, so the screen can warn before sending contradictory numbers.
 */

const WEIGHT_MENTION = /\(clave ([^\s,)]+), peso ([\d.]+) %\)/g;

/**
 * @returns whether the prompt tells a weight, by criterion key, that is not the one of these
 *   criteria (names a criterion they no longer have, or leaves one of them out): it was made for other weights. The words
 *   around the weights do not matter, and a prompt that names none says nothing about them.
 */
export function hasStaleWeights(text: string, criteria: readonly Criterion[]): boolean {
  const current = new Map(toDimensionInputs(criteria).map(item => [item.key, item.weight]));
  const mentions = [...text.matchAll(WEIGHT_MENTION)];
  if (!mentions.length) return false;
  const named = new Set(mentions.map(([, key]) => key));
  return (
    mentions.some(([, key, weight]) => current.get(key) !== Number(weight)) ||
    [...current.keys()].some(key => !named.has(key))
  );
}
