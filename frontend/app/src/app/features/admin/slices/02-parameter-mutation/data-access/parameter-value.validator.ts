import { I18nParams, I18nPort } from '../../../../../core/i18n';
import { matchesWholePattern } from '../../01-parameters-catalog/data-access/parameter-rules';

/**
 * Client-side pre-check for the new value of a global parameter.
 *
 * This mirrors `GlobalParameterServiceImpl#validateParameterValue` in the
 * backend (feature/us-01-parametros) key by key, so the admin gets instant
 * feedback instead of waiting for a round trip. The backend remains the
 * source of truth: a mismatch here never blocks a save on its own, the real
 * 400/422 response from the API is what is authoritative (handled by the
 * network-mutation task of this slice, not yet built).
 *
 * Keep this file in sync manually if the backend rules change; there is no
 * shared contract package between the two repos today.
 */

const PERCENTAGE_KEYS: ReadonlySet<string> = new Set([
  'PAR-04',
  'PAR-05',
  'PAR-10',
  'PAR-11',
  'PAR-19',
]);
const POSITIVE_INTEGER_KEYS: ReadonlySet<string> = new Set([
  'PAR-08',
  'PAR-13',
  'PAR-16',
  'PAR-17',
  'PAR-18',
]);
const LEVEL_CURVE_KEYS: ReadonlySet<string> = new Set(['PAR-09']);
const DIFFICULTY_XP_KEYS: ReadonlySet<string> = new Set(['PAR-01', 'PAR-02']);
const MAP_STRUCTURE_KEYS: ReadonlySet<string> = new Set(['PAR-14']);
const NON_BLANK_STRING_KEYS: ReadonlySet<string> = new Set(['PAR-15']);

/** Base difficulties required by the backend and consumer microservices. */
export const BASE_DIFFICULTIES: ReadonlyMap<string, readonly string[]> = new Map([
  ['PAR-01', ['easy', 'medium', 'hard']],
  ['PAR-02', ['low', 'medium', 'high']],
]);

/** Roadmap reads a curve from 1 level; an empty one is rejected before this check. */
export const MIN_LEVEL_CURVE_COUNT = 1;
/** PRD: at most 10 levels per course (RF-NIV-04); the seeded curve has the 10 predefined ones (Tabla 4). */
export const MAX_LEVEL_CURVE_COUNT = 10;
export const MAX_LEVEL_XP = 1_000_000;

export const MAX_DIFFICULTIES = 10;
export const MAX_DIFFICULTY_XP = 10_000;

/** Valid name pattern: starts with a letter, max 32 chars of letters, digits or underscores. Supports unicode letters. */
const DIFFICULTY_NAME_PATTERN = /^[\p{L}][\p{L}0-9_]{0,31}$/u;

/** Inclusive integer ranges of the candidate parameters (hours, count and minutes). */
const INTEGER_RANGES: ReadonlyMap<string, { min: number; max: number }> = new Map([
  ['PAR-20', { min: 1, max: 168 }],
  ['PAR-22', { min: 1, max: 20 }],
  ['PAR-23', { min: 1, max: 120 }],
]);

/** Upper bound of a Java `int`, the backend type of the positive-integer parameters. */
const MAX_JAVA_INT = 2_147_483_647;

/** Writes one message of the validator in the language of the app. */
function say(i18n: I18nPort, name: string, params?: I18nParams): string {
  return i18n.t(`admin.parameterValues.validation.${name}`, params);
}

/**
 * Validates the new value for a parameter key.
 *
 * @param key parameter identifier, e.g. "PAR-13"
 * @param value the typed value the admin is about to save (number, text or object)
 * @param i18n translation port: the messages follow the active language
 * @returns an error message, or an empty string when the value is valid
 */
export function validateParameterValue(key: string, value: unknown, i18n: I18nPort): string {
  if (value === null || value === undefined) {
    return say(i18n, 'nullValue');
  }

  if (PERCENTAGE_KEYS.has(key)) {
    return validatePercentage(key, value, i18n);
  }
  if (POSITIVE_INTEGER_KEYS.has(key)) {
    return validatePositiveInteger(key, value, i18n);
  }
  if (LEVEL_CURVE_KEYS.has(key)) {
    return validateLevelCurve(key, value, i18n);
  }
  if (DIFFICULTY_XP_KEYS.has(key)) {
    return validateDifficultyXp(key, value, i18n);
  }
  if (MAP_STRUCTURE_KEYS.has(key)) {
    return validateMapStructure(key, value, i18n);
  }
  if (NON_BLANK_STRING_KEYS.has(key)) {
    return validateNonBlankString(key, value, i18n);
  }
  const range = INTEGER_RANGES.get(key);
  if (range) {
    return validateIntegerRange(key, value, range.min, range.max, i18n);
  }
  return '';
}

/** Validates a catalog-backed value; string patterns use Backoffice's whole-value match semantics. */
export function validateDynamicParameterValue(
  valueType: string,
  value: unknown,
  constraints: Record<string, unknown> | null | undefined,
): string {
  const type = valueType.toUpperCase();
  const rules = constraints ?? {};

  switch (type) {
    case 'INTEGER':
    case 'DECIMAL': {
      if (typeof value !== 'number' || !Number.isFinite(value)) {
        return 'courses.parameters.dynamicValue.errors.numberType';
      }
      if (type === 'INTEGER' && !Number.isInteger(value)) {
        return 'courses.parameters.dynamicValue.errors.integerType';
      }
      const min = readNumericConstraint(rules, 'min');
      const max = readNumericConstraint(rules, 'max');
      return (min !== undefined && value < min) || (max !== undefined && value > max)
        ? 'courses.parameters.dynamicValue.errors.numberRange'
        : '';
    }
    case 'BOOLEAN':
      return typeof value === 'boolean' ? '' : 'courses.parameters.dynamicValue.errors.booleanType';
    case 'STRING': {
      if (typeof value !== 'string') {
        return 'courses.parameters.dynamicValue.errors.stringType';
      }
      if (value.trim() === '') {
        return readConstraint(rules, 'allow_blank', 'allowBlank') === true
          ? ''
          : 'courses.parameters.dynamicValue.errors.stringBlank';
      }
      const minLength = readNumericConstraint(rules, 'min_length', 'minLength');
      const maxLength = readNumericConstraint(rules, 'max_length', 'maxLength');
      if (
        (minLength !== undefined && value.length < minLength) ||
        (maxLength !== undefined && value.length > maxLength)
      ) {
        return 'courses.parameters.dynamicValue.errors.stringLength';
      }
      const pattern = readConstraint(rules, 'pattern');
      if (typeof pattern === 'string' && pattern !== '' && !matchesWholePattern(value, pattern)) {
        return 'courses.parameters.dynamicValue.errors.stringPattern';
      }
      return '';
    }
    case 'ARRAY': {
      if (!Array.isArray(value)) {
        return 'courses.parameters.dynamicValue.errors.arrayType';
      }
      const minItems = readNumericConstraint(rules, 'min_items', 'minItems');
      const maxItems = readNumericConstraint(rules, 'max_items', 'maxItems');
      return (minItems !== undefined && value.length < minItems) ||
        (maxItems !== undefined && value.length > maxItems)
        ? 'courses.parameters.dynamicValue.errors.arrayRange'
        : '';
    }
    case 'OBJECT': {
      if (!isPlainObject(value)) {
        return 'courses.parameters.dynamicValue.errors.objectType';
      }
      const requiredKeys = readStringArrayConstraint(rules, 'required_keys', 'requiredKeys');
      if (requiredKeys.some(key => !Object.prototype.hasOwnProperty.call(value, key))) {
        return 'courses.parameters.dynamicValue.errors.objectRequiredKeys';
      }
      const minProperties = readNumericConstraint(rules, 'min_properties', 'minProperties');
      const maxProperties = readNumericConstraint(rules, 'max_properties', 'maxProperties');
      const propertyCount = Object.keys(value).length;
      if (
        (minProperties !== undefined && propertyCount < minProperties) ||
        (maxProperties !== undefined && propertyCount > maxProperties)
      ) {
        return 'courses.parameters.dynamicValue.errors.objectProperties';
      }
      const minValue = readNumericConstraint(rules, 'value_min', 'valueMin');
      const maxValue = readNumericConstraint(rules, 'value_max', 'valueMax');
      if (minValue !== undefined || maxValue !== undefined) {
        const propertyValues = Object.values(value);
        if (
          propertyValues.some(
            entry =>
              typeof entry !== 'number' ||
              !Number.isFinite(entry) ||
              (minValue !== undefined && entry < minValue) ||
              (maxValue !== undefined && entry > maxValue),
          )
        ) {
          return 'courses.parameters.dynamicValue.errors.objectValueRange';
        }
      }
      return '';
    }
    default:
      return '';
  }
}

function readConstraint(constraints: Record<string, unknown>, ...keys: string[]): unknown {
  for (const key of keys) {
    if (Object.prototype.hasOwnProperty.call(constraints, key)) {
      return constraints[key];
    }
  }
  return undefined;
}

function readNumericConstraint(
  constraints: Record<string, unknown>,
  ...keys: string[]
): number | undefined {
  const value = readConstraint(constraints, ...keys);
  return typeof value === 'number' && Number.isFinite(value) ? value : undefined;
}

function readStringArrayConstraint(
  constraints: Record<string, unknown>,
  ...keys: string[]
): readonly string[] {
  const value = readConstraint(constraints, ...keys);
  return Array.isArray(value) && value.every(entry => typeof entry === 'string') ? value : [];
}

function validatePercentage(key: string, value: unknown, i18n: I18nPort): string {
  const num = requireNumeric(key, value, i18n);
  if (typeof num !== 'number') {
    return num;
  }
  return num < 0 || num > 100 || !Number.isInteger(num) ? say(i18n, 'percentage', { key }) : '';
}

function validatePositiveInteger(key: string, value: unknown, i18n: I18nPort): string {
  const num = requireNumeric(key, value, i18n);
  if (typeof num !== 'number') {
    return num;
  }
  return num <= 0 || num > MAX_JAVA_INT || !Number.isInteger(num)
    ? say(i18n, 'positiveInteger', { key })
    : '';
}

function validateIntegerRange(
  key: string,
  value: unknown,
  min: number,
  max: number,
  i18n: I18nPort,
): string {
  const num = requireNumeric(key, value, i18n);
  if (typeof num !== 'number') {
    return num;
  }
  return num < min || num > max || !Number.isInteger(num)
    ? say(i18n, 'integerRange', { key, min, max })
    : '';
}

function validateNonBlankString(key: string, value: unknown, i18n: I18nPort): string {
  return typeof value === 'string' && value.trim() !== '' ? '' : say(i18n, 'nonBlankText', { key });
}

function validateDifficultyXp(key: string, value: unknown, i18n: I18nPort): string {
  if (!isPlainObject(value)) {
    return say(i18n, 'mapFormat', { key });
  }
  const entries = Object.entries(value);
  if (entries.length === 0) {
    return say(i18n, 'emptyStructure', { key });
  }
  if (entries.length > MAX_DIFFICULTIES) {
    return say(i18n, 'maxDifficulties', { key, max: MAX_DIFFICULTIES });
  }

  const baseDiffs = BASE_DIFFICULTIES.get(key) ?? [];
  const existingKeysLower = new Set(entries.map(([k]) => k.toLowerCase()));
  for (const base of baseDiffs) {
    if (!existingKeysLower.has(base.toLowerCase())) {
      return say(i18n, 'baseDifficulties', { key, list: baseDiffs.join(', ') });
    }
  }

  const seenXp = new Set<number>();
  for (const [diffKey, diffVal] of entries) {
    if (!DIFFICULTY_NAME_PATTERN.test(diffKey)) {
      return say(i18n, 'difficultyName', { name: diffKey, key });
    }
    if (
      typeof diffVal !== 'number' ||
      !Number.isInteger(diffVal) ||
      diffVal < 0 ||
      diffVal > MAX_DIFFICULTY_XP
    ) {
      return say(i18n, 'difficultyXpRange', {
        key,
        max: MAX_DIFFICULTY_XP.toLocaleString(i18n.locale()),
      });
    }
    if (seenXp.has(diffVal)) {
      return say(i18n, 'distinctXp', { key });
    }
    seenXp.add(diffVal);
  }

  // Check that base difficulties have growing XP
  for (let i = 1; i < baseDiffs.length; i++) {
    const prevKey = Object.keys(value).find(
      k => k.toLowerCase() === baseDiffs[i - 1].toLowerCase(),
    );
    const currKey = Object.keys(value).find(k => k.toLowerCase() === baseDiffs[i].toLowerCase());
    if (prevKey && currKey) {
      const prevXp = value[prevKey];
      const currXp = value[currKey];
      if (typeof prevXp === 'number' && typeof currXp === 'number' && currXp <= prevXp) {
        return say(i18n, 'baseGrowing', { key, order: baseDiffs.join(' < ') });
      }
    }
  }

  return '';
}

function validateLevelCurve(key: string, value: unknown, i18n: I18nPort): string {
  let xpList: number[];
  const levelXpRange = (): string =>
    say(i18n, 'levelXpRange', { key, max: MAX_LEVEL_XP.toLocaleString(i18n.locale()) });

  if (Array.isArray(value)) {
    if (value.length === 0) {
      return say(i18n, 'curveEmpty', { key });
    }
    xpList = [];
    const arrayValue: readonly unknown[] = value;
    for (const item of arrayValue) {
      let xp: unknown = item;
      if (isPlainObject(item) && 'xp' in item) {
        xp = item['xp'];
      }
      if (typeof xp !== 'number' || !Number.isInteger(xp) || xp < 0 || xp > MAX_LEVEL_XP) {
        return levelXpRange();
      }
      xpList.push(xp);
    }
  } else if (isPlainObject(value)) {
    const entries = Object.entries(value);
    if (entries.length === 0) {
      return say(i18n, 'curveEmpty', { key });
    }

    const indexedEntries: { levelNum: number; xp: number }[] = [];
    for (const [lvlKey, lvlVal] of entries) {
      const numMatch = /(\d+)$/.exec(lvlKey);
      const levelNum = numMatch ? Number(numMatch[1]) : 0;
      if (
        typeof lvlVal !== 'number' ||
        !Number.isInteger(lvlVal) ||
        lvlVal < 0 ||
        lvlVal > MAX_LEVEL_XP
      ) {
        return levelXpRange();
      }
      indexedEntries.push({ levelNum, xp: lvlVal });
    }

    indexedEntries.sort((a, b) => a.levelNum - b.levelNum);
    // Roadmap reads the level from its number and rejects a curve with gaps.
    if (indexedEntries.some((entry, index) => entry.levelNum !== index + 1)) {
      return say(i18n, 'levelNumbering', { key });
    }
    xpList = indexedEntries.map(e => e.xp);
  } else {
    return say(i18n, 'curveFormat', { key });
  }

  if (xpList.length < MIN_LEVEL_CURVE_COUNT) {
    return say(i18n, 'curveMin', { key, min: MIN_LEVEL_CURVE_COUNT });
  }
  if (xpList.length > MAX_LEVEL_CURVE_COUNT) {
    return say(i18n, 'curveMax', { key, max: MAX_LEVEL_CURVE_COUNT });
  }

  // Roadmap treats a curve that does not start at 0 as unavailable.
  if (xpList[0] !== 0) {
    return say(i18n, 'curveStart', { key });
  }

  for (let i = 1; i < xpList.length; i++) {
    if (xpList[i] <= xpList[i - 1]) {
      return say(i18n, 'curveGrowing', { key });
    }
  }

  return '';
}

function validateMapStructure(key: string, value: unknown, i18n: I18nPort): string {
  if (!isPlainObject(value)) {
    return say(i18n, 'mapFormat', { key });
  }
  return Object.keys(value).length === 0 ? say(i18n, 'emptyStructure', { key }) : '';
}

/** Returns the numeric value, or an error message when it is not a number. */
function requireNumeric(key: string, value: unknown, i18n: I18nPort): number | string {
  return typeof value === 'number' && Number.isFinite(value)
    ? value
    : say(i18n, 'numericType', { key });
}

function isPlainObject(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}
