import { I18nPort } from '../../../../../core/i18n';

/**
 * How the value of one global parameter is presented: the i18n key of the label of each
 * property of an object value, plus the unit and sign shown next to every number. The labels
 * and units here are the defaults the platform ships, so they follow the language. Only
 * parameters whose presentation is documented in `PARAMETROS.md` appear here; any other one
 * falls back to a generic rendering. An option a user adds is not listed here, so it is shown
 * with the name its author gave it (see `entryLabelOf`).
 */
export interface ParameterValueDisplay {
  /**
   * i18n key of the label of each known property of an object value; its order is the display
   * order. Only the keys of the defaults appear: anything else is user content.
   */
  readonly entryLabelKeys?: Readonly<Record<string, string>>;
  /** Unit shown after every number when it reads the same in every language, e.g. "XP" or "%". */
  readonly unit?: string;
  /** i18n key of the unit when it has to be translated, e.g. coins. Wins over `unit`. */
  readonly unitKey?: string;
  /** Sign shown before every number, e.g. "±" for a tolerance. */
  readonly prefix?: string;
  /** List the entries from the lowest value to the highest (difficulties go by the XP they grant). */
  readonly sortByValue?: boolean;
  /** The platform names every `level_N` property ("Level 6"): only the level curve does. */
  readonly namedLevels?: boolean;
}

const ENTRY = 'admin.parameterValues.entries';
const UNIT = 'admin.parameterValues.units';

/** Presentation of the global parameters, by key. */
export const PARAMETER_VALUE_DISPLAY: Readonly<Record<string, ParameterValueDisplay>> = {
  'PAR-01': {
    entryLabelKeys: {
      easy: `${ENTRY}.PAR-01.easy`,
      medium: `${ENTRY}.PAR-01.medium`,
      hard: `${ENTRY}.PAR-01.hard`,
    },
    unit: 'XP',
    sortByValue: true,
  },
  'PAR-02': {
    entryLabelKeys: {
      low: `${ENTRY}.PAR-02.low`,
      medium: `${ENTRY}.PAR-02.medium`,
      high: `${ENTRY}.PAR-02.high`,
    },
    unit: 'XP',
    sortByValue: true,
  },
  'PAR-03': {
    entryLabelKeys: {
      mandatory: `${ENTRY}.PAR-03.mandatory`,
      optional: `${ENTRY}.PAR-03.optional`,
    },
    unitKey: `${UNIT}.coins`,
  },
  'PAR-04': { prefix: '±', unit: '%' },
  'PAR-05': { prefix: '±', unit: '%' },
  'PAR-06': { unitKey: `${UNIT}.coins` },
  'PAR-07': {
    entryLabelKeys: {
      avatarBorder: `${ENTRY}.PAR-07.avatarBorder`,
      badgeGlow: `${ENTRY}.PAR-07.badgeGlow`,
      titleColor: `${ENTRY}.PAR-07.titleColor`,
    },
    unitKey: `${UNIT}.coins`,
  },
  'PAR-08': { unit: 'XP' },
  'PAR-09': {
    entryLabelKeys: {
      level_1: `${ENTRY}.PAR-09.level_1`,
      level_2: `${ENTRY}.PAR-09.level_2`,
      level_3: `${ENTRY}.PAR-09.level_3`,
      level_4: `${ENTRY}.PAR-09.level_4`,
      level_5: `${ENTRY}.PAR-09.level_5`,
    },
    unit: 'XP',
    namedLevels: true,
  },
  'PAR-10': { unit: '%' },
  'PAR-11': { unit: '%' },
  // Backoffice V31 renamed the keys to snake_case; initialLives/maxLives stay for older history rows.
  'PAR-12': {
    entryLabelKeys: {
      initial_lives: `${ENTRY}.PAR-12.initialLives`,
      max_lives: `${ENTRY}.PAR-12.maxLives`,
      initialLives: `${ENTRY}.PAR-12.initialLives`,
      maxLives: `${ENTRY}.PAR-12.maxLives`,
    },
  },
  'PAR-13': { unitKey: `${UNIT}.attempts` },
  // Skill Hub names the average key `average`; `promedio` is the legacy name of V2.
  'PAR-14': {
    entryLabelKeys: {
      average: `${ENTRY}.PAR-14.average`,
      promedio: `${ENTRY}.PAR-14.average`,
      dimension: `${ENTRY}.PAR-14.dimension`,
    },
    prefix: '±',
  },
  'PAR-15': { unit: '' },
  'PAR-16': { unitKey: `${UNIT}.years` },
  'PAR-17': { unitKey: `${UNIT}.days` },
  'PAR-18': { unitKey: `${UNIT}.answers` },
  'PAR-19': { unit: '%' },
  'PAR-20': { unit: 'h' },
  'PAR-22': { unitKey: `${UNIT}.challengesPerDay` },
  'PAR-23': { unit: 'min' },
  'PAR-24': { unit: 'min' },
};

/**
 * Looks a key up in a record without reaching inherited members, so a key such
 * as "constructor" coming from the backend never resolves to `Object.prototype`.
 */
export function ownValue<T>(record: Readonly<Record<string, T>>, key: string): T | undefined {
  return Object.prototype.hasOwnProperty.call(record, key) ? record[key] : undefined;
}

/**
 * Turns a technical property name into a readable label: "initialLives" and
 * "initial_lives" both become "Initial lives". Used for a property the platform has no label
 * for, which is how an option added by a user is shown: it keeps the words its author typed.
 */
export function humanizeEntryKey(key: string): string {
  const words = key
    .replace(/([a-z0-9])([A-Z])/g, '$1 $2')
    .replace(/[_-]+/g, ' ')
    .trim()
    .toLowerCase();
  return words.charAt(0).toUpperCase() + words.slice(1);
}

/**
 * The label of one property of a parameter value. Only the properties the platform ships are
 * translated, matched by their exact key; the levels the curve adds after the fifth are named by
 * the platform too ("Level 6"). Anything else is the text of a user, shown as it was written.
 */
export function entryLabelOf(i18n: I18nPort, display: ParameterValueDisplay, key: string): string {
  const labelKey = display.entryLabelKeys && ownValue(display.entryLabelKeys, key);
  if (labelKey) return i18n.t(labelKey);
  const level = display.namedLevels ? /^level_(\d+)$/.exec(key) : null;
  if (level) return i18n.t('admin.parameterValues.level', { n: level[1] });
  return humanizeEntryKey(key);
}

/** The unit shown after the numbers of a parameter, in the language of the app. */
export function unitOf(i18n: I18nPort, display: ParameterValueDisplay): string | undefined {
  return display.unitKey ? i18n.t(display.unitKey) : display.unit;
}
