import { BASE_DIFFICULTIES } from './parameter-value.validator';

/** XP of one base difficulty (easy, medium, hard for PAR-01; low, medium, high for PAR-02). */
export interface BaseDifficultyXp {
  /** Key of the base difficulty. */
  readonly key: string;
  /** XP it grants. */
  readonly xp: number;
}

/** A custom difficulty that grants less XP than at least one of the base difficulties. */
export interface LowXpDifficulty {
  /** Key of the custom difficulty, as it will be saved. */
  readonly key: string;
  /** XP of the custom difficulty. */
  readonly xp: number;
  /** The base difficulties that grant more XP than it, from the easiest. */
  readonly lowerThan: readonly BaseDifficultyXp[];
}

/**
 * Finds the custom difficulties of PAR-01 / PAR-02 that grant less XP than some base difficulty,
 * and says which ones. The backend accepts them, so this is a warning for the admin, not an
 * error: a difficulty between two base ones can be on purpose, but it is often a typing mistake.
 *
 * A custom difficulty already saved with the same XP is not reported again, so an admin who
 * edits something else is not asked about it on every save.
 *
 * @param parameterKey Key of the parameter, e.g. `PAR-01`.
 * @param current Value saved today.
 * @param next Value about to be saved.
 * @returns The custom difficulties below a base one, in the order they come.
 */
export function findDifficultiesBelowBase(
  parameterKey: string,
  current: unknown,
  next: unknown,
): LowXpDifficulty[] {
  const baseKeys = BASE_DIFFICULTIES.get(parameterKey);
  if (!baseKeys || !isRecord(next)) {
    return [];
  }
  const bases = baseDifficultiesIn(baseKeys, next);
  if (bases.length === 0) {
    return [];
  }
  const saved = isRecord(current) ? current : {};
  const found: LowXpDifficulty[] = [];
  for (const [key, xp] of Object.entries(next)) {
    if (baseKeys.includes(key) || typeof xp !== 'number' || !Number.isFinite(xp)) {
      continue;
    }
    const lowerThan = bases.filter(base => xp < base.xp);
    if (lowerThan.length > 0 && saved[key] !== xp) {
      found.push({ key, xp, lowerThan });
    }
  }
  return found;
}

/**
 * Tells whether closing the edit panel would lose something the admin did: a changed value or
 * a reason already typed. Only the reason a user typed counts, not surrounding spaces.
 *
 * @param current Value saved today.
 * @param next Value in the form, with the options added or removed.
 * @param reason Reason typed so far.
 */
export function hasUnsavedChanges(current: unknown, next: unknown, reason: string): boolean {
  return reason.trim().length > 0 || !isSameValue(current, next);
}

/** The base difficulties that are in the value with a number of XP, in base order. */
function baseDifficultiesIn(
  baseKeys: readonly string[],
  value: Record<string, unknown>,
): BaseDifficultyXp[] {
  const found: BaseDifficultyXp[] = [];
  for (const key of baseKeys) {
    const xp = value[key];
    if (typeof xp === 'number' && Number.isFinite(xp)) {
      found.push({ key, xp });
    }
  }
  return found;
}

/**
 * Deep equality of JSON-like values; the order of the keys of an object does not matter, the
 * order of the items of an array does (a level curve can be saved as a list). The values come
 * from a JSON body or the edit form, so they never hold cycles or sparse arrays.
 */
function isSameValue(a: unknown, b: unknown): boolean {
  if (Array.isArray(a) && Array.isArray(b)) {
    return a.length === b.length && a.every((item, index) => isSameValue(item, b[index]));
  }
  if (isRecord(a) && isRecord(b)) {
    const keys = Object.keys(a);
    return (
      keys.length === Object.keys(b).length &&
      keys.every(key => key in b && isSameValue(a[key], b[key]))
    );
  }
  return a === b;
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}
