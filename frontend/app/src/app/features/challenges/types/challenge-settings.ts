import { effect, untracked, type Signal, type WritableSignal } from '@angular/core';

/**
 * Configurable behavior of a challenge version (el equipo del módulo-HU37), as the engine
 * accepts and returns it. The case converter interceptor keeps the wire
 * snake_case in sync with these camelCase names.
 */
export type ChallengeLatePolicy = 'ACCEPT' | 'ACCEPT_WITH_PENALTY' | 'REJECT';
export type ChallengeTimeLimitAction = 'SUBMIT' | 'CLOSE' | 'MARK_LATE';
export type ChallengeGradingMode = 'AUTOMATIC' | 'MANUAL' | 'MIXED';
export type ChallengeScoreRounding = 'HALF_UP' | 'DOWN' | 'NONE';
export type ChallengeCountedAttempt = 'BEST' | 'LAST' | 'FIRST_PASSED';
/**
 * Results visibility the engine accepts on write. `AFTER_CLOSE` is declared by the engine enum but
 * its write validation rejects it (400 VALIDATION_INVALID_VALUE): the agnostic catalog (HU39) has
 * no close date, so the form must only offer the values listed here.
 */
export const CHALLENGE_RESULTS_VISIBILITY_OPTIONS = ['ON_CORRECTION'] as const;
export type ChallengeResultsVisibility = (typeof CHALLENGE_RESULTS_VISIBILITY_OPTIONS)[number];
/** Value the engine may still return for a version saved before the rejection; never offered. */
export type ChallengeStoredResultsVisibility = ChallengeResultsVisibility | 'AFTER_CLOSE';

/**
 * When a student sees the correction of a theoretical attempt: once that attempt passes, for every
 * attempt once the roadmap node closes, or never (grade only). Theoretical challenges only.
 */
export const CHALLENGE_CORRECTION_RELEASE_OPTIONS = [
  'ON_PASS',
  'AFTER_NODE_CLOSE',
  'NEVER',
] as const;
export type ChallengeCorrectionRelease = (typeof CHALLENGE_CORRECTION_RELEASE_OPTIONS)[number];

/**
 * Item effects the engine accepts. The form offers the local alias; the engine also
 * accepts the Accounting wire code, so a saved one counts as the same effect.
 */
export const CHALLENGE_ITEM_EFFECTS = [
  { alias: 'SHIELD', wireCode: 'ABSORB_FAILURE' },
  { alias: 'BOOST_XP', wireCode: 'XP_MULTIPLIER' },
  { alias: 'BOOST_COINS', wireCode: 'COIN_MULTIPLIER' },
] as const;

export type ChallengeItemEffect = (typeof CHALLENGE_ITEM_EFFECTS)[number]['alias'];

/** Most items a professor may allow per attempt; null in the settings means no limit. */
export const MAX_ITEMS_PER_ATTEMPT = 3;

/** How the engine reads `xp`: a flat amount, or the most a full score earns. */
export type ChallengeXpSemantics = 'FLAT' | 'MAX_PROPORTIONAL';

/** Absolute ceiling accepted by the engine contract; product XP settings use the lower ceiling below. */
export const ENGINE_MAX_XP = 100000;

/** Product ceiling for challenge XP awards, including when the difficulty range is unavailable. */
export const MAX_XP_FOR_HARDEST_DIFFICULTY = 50000;

/**
 * The tutor type of a challenge (wire `tutor_mode`): the AI help its attempts get, and the default
 * its roadmap nodes inherit. It applies to every kind of challenge. No AI at all is `llmAllowed`
 * off, never a tutor type.
 */
export type AiTutorMode = 'SOCRATIC_TUTOR' | 'ASSISTED' | 'AGENT';

/** The tutor types a docent can choose. */
export const AI_TUTOR_MODES: readonly AiTutorMode[] = ['SOCRATIC_TUTOR', 'ASSISTED', 'AGENT'];

/** Tutor type the engine applies when none is sent; the form shows it already chosen. */
export const DEFAULT_TUTOR_MODE: AiTutorMode = 'SOCRATIC_TUTOR';

/** Narrows an untrusted value to an {@link AiTutorMode}. */
export function isAiTutorMode(value: unknown): value is AiTutorMode {
  return AI_TUTOR_MODES.some(mode => mode === value);
}

/** Value of the pill option that makes a node take the tutor type of its challenge. */
export const INHERIT_TUTOR = 'INHERIT';

/**
 * Deprecated wire `assessment_ai_ceiling`: only read, as a fallback when `tutor_mode` is absent,
 * and never written. `NONE` meant no AI at all.
 */
export type LegacyAiCeiling = 'NONE' | AiTutorMode;

export interface ChallengeSettings {
  latePolicy: ChallengeLatePolicy;
  /** 1 to 100; only with ACCEPT_WITH_PENALTY. */
  latePenaltyPercent: number | null;
  /** 1 to 10080 minutes; null when unlimited. */
  timeLimitMinutes: number | null;
  onTimeLimit: ChallengeTimeLimitAction | null;
  /** 0 to 10080 minutes. */
  cooldownMinutes: number;
  gradingMode: ChallengeGradingMode;
  /** Top of the score scale, 1 to 1000. */
  maxScore: number;
  thresholdInclusive: boolean;
  scoreRounding: ChallengeScoreRounding;
  countedAttempt: ChallengeCountedAttempt;
  /** 0 to 100. */
  retryPenaltyPercent: number;
  /** null keeps the engine default. */
  coins: number | null;
  /** Experience points, within the product/difficulty range; null keeps the PAR-01 base. */
  xp: number | null;
  /**
   * How the engine reads `xp`. Absent on an edit keeps the rule of the loaded version; the engine
   * refuses MAX_PROPORTIONAL without an `xp`.
   */
  xpSemantics?: ChallengeXpSemantics;
  qualityVariationEnabled: boolean;
  aiAdjustmentEnabled: boolean;
  itemsAllowed: boolean;
  /** Aliases or wire codes of `CHALLENGE_ITEM_EFFECTS`; the engine requires one with items. */
  allowedItemEffects: string[];
  /** 0 to `MAX_ITEMS_PER_ATTEMPT`; null means no limit. */
  maxItemsPerAttempt: number | null;
  llmAllowed: boolean;
  /**
   * Tutor type of the challenge, and the default its nodes inherit. With `llmAllowed` the form
   * always sends one (`SOCRATIC_TUTOR` unless the docent picks another); `null` when the AI is off.
   */
  tutorMode?: AiTutorMode | null;
  /** @deprecated Read only, as a fallback for `tutorMode` (see {@link withoutRetiredAiCeiling}). */
  assessmentAiCeiling?: LegacyAiCeiling | null;
  resultsVisibility: ChallengeStoredResultsVisibility;
  /** Absent on versions saved before the setting existed; the engine reads that as `ON_PASS`. */
  correctionRelease?: ChallengeCorrectionRelease;
}

/** Engine defaults, mirrored so a new challenge can start from them. */
export const CHALLENGE_SETTINGS_DEFAULTS: ChallengeSettings = {
  latePolicy: 'ACCEPT',
  latePenaltyPercent: null,
  timeLimitMinutes: null,
  onTimeLimit: null,
  cooldownMinutes: 0,
  gradingMode: 'AUTOMATIC',
  maxScore: 100,
  thresholdInclusive: false,
  scoreRounding: 'HALF_UP',
  countedAttempt: 'BEST',
  retryPenaltyPercent: 0,
  coins: null,
  xp: null,
  // FLAT is what the engine reads for a version without the marker, so typing an XP and clearing
  // it again leaves the settings exactly as they started.
  xpSemantics: 'FLAT',
  qualityVariationEnabled: true,
  aiAdjustmentEnabled: true,
  itemsAllowed: true,
  allowedItemEffects: CHALLENGE_ITEM_EFFECTS.map(effect => effect.alias),
  maxItemsPerAttempt: null,
  llmAllowed: true,
  resultsVisibility: 'ON_CORRECTION',
  correctionRelease: 'ON_PASS',
};

/** Every effect token the engine accepts: aliases and wire codes. */
const KNOWN_ITEM_EFFECTS: ReadonlySet<string> = new Set(
  CHALLENGE_ITEM_EFFECTS.flatMap(effect => [effect.alias, effect.wireCode]),
);

/** Effect names saved before the engine restricted them, which it would refuse to save again. */
export function unknownItemEffects(effects: readonly string[]): string[] {
  return effects.filter(effect => !KNOWN_ITEM_EFFECTS.has(effect));
}

/**
 * Settings in force for a version, falling back to the engine defaults.
 *
 * The spread also keeps options the engine may add later: the form spreads the
 * loaded object on every edit, so a PUT never resets a setting this client does
 * not know about yet (the engine replaces the whole block when `settings` is sent).
 * Effect names saved before the engine restricted them are kept: dropping them could
 * leave the list empty, which the engine reads as "every effect", so the settings form
 * reports them and blocks saving until the professor chooses the effects again.
 */
export function resolveChallengeSettings(
  settings: ChallengeSettings | undefined,
): ChallengeSettings {
  const resolved = { ...CHALLENGE_SETTINGS_DEFAULTS, ...settings };
  return { ...resolved, allowedItemEffects: resolved.allowedItemEffects ?? [] };
}

/**
 * Whether the settings still hold the retired `AFTER_CLOSE`, which hides the score and the verdict
 * until the due date (forever without one). The next save turns it into `ON_CORRECTION`, so the
 * settings surfaces warn the professor while it is loaded.
 */
export function hidesResultsUntilClose(
  settings: Pick<ChallengeSettings, 'resultsVisibility'> | null | undefined,
): boolean {
  return settings?.resultsVisibility === 'AFTER_CLOSE';
}

/**
 * The payload with its settings as the engine accepts them on write. The engine refuses any write
 * that carries `AFTER_CLOSE`, even one that leaves it unchanged, so a version stored with it is
 * sent as `ON_CORRECTION`. It also refuses a tutor type on a challenge without AI, so it is cleared
 * when the AI is off, and the deprecated ceiling is never written. A payload without settings is
 * returned as it is.
 */
export function withWritableSettings<Payload extends { settings?: ChallengeSettings }>(
  payload: Payload,
): Payload {
  const settings = payload.settings;
  if (!settings) return payload;
  let writable = settings;
  if (hidesResultsUntilClose(writable)) {
    const [resultsVisibility] = CHALLENGE_RESULTS_VISIBILITY_OPTIONS;
    writable = { ...writable, resultsVisibility };
  }
  if (!writable.llmAllowed && writable.tutorMode) {
    writable = { ...writable, tutorMode: null };
  }
  if ('assessmentAiCeiling' in writable) {
    const { assessmentAiCeiling: _retired, ...current } = writable;
    writable = current;
  }
  return writable === settings ? payload : { ...payload, settings: writable };
}

/**
 * Loaded settings as the form shows them. A payload from before `tutor_mode` carries its tutor in
 * the deprecated ceiling: that is read as the tutor type, and `NONE` (no AI) loads with the AI off.
 * The next save stores it with `tutor_mode` only.
 */
export function withoutRetiredAiCeiling(settings: ChallengeSettings): ChallengeSettings {
  if (!('assessmentAiCeiling' in settings)) return settings;
  const { assessmentAiCeiling: legacy, ...current } = settings;
  if (!settings.llmAllowed) return { ...current, tutorMode: null };
  if (legacy === 'NONE') return { ...current, llmAllowed: false, tutorMode: null };
  if (settings.tutorMode === undefined && isAiTutorMode(legacy)) {
    return { ...current, tutorMode: legacy };
  }
  return current;
}

/**
 * Settings that differ from the engine defaults (or from `baseline`), so a form can say what changed.
 * The effect list is compared as a set: the order the professor ticked them in is not a change.
 */
export function changedSettings(
  settings: ChallengeSettings,
  baseline: ChallengeSettings = CHALLENGE_SETTINGS_DEFAULTS,
): (keyof ChallengeSettings)[] {
  const keys = Object.keys(baseline) as (keyof ChallengeSettings)[];
  return keys.filter(key => {
    const current = settings[key];
    const standard = baseline[key];
    if (Array.isArray(current) && Array.isArray(standard)) {
      return current.length !== standard.length || current.some(item => !standard.includes(item));
    }
    return current !== standard;
  });
}

/** What the basic part of the form says and some advanced options depend on. */
export interface SettingsContext {
  /** Retries typed, or null while the field holds no whole number. */
  retries: number | null;
  /** Approval threshold typed, or null while the field holds no whole number. */
  approvalThreshold: number | null;
  /** Experience Backoffice gives for the chosen difficulty (PAR-01), or null when it is not known. */
  baseXp: number | null;
  /** Experience a professor may set for the chosen difficulty, or null when it is not known. */
  xpRange: XpRange | null;
}

/** Inclusive bounds of the experience a challenge may give. */
export interface XpRange {
  min: number;
  max: number;
}

/** Whether two difficulty windows have the same inclusive bounds. */
export function sameXpRange(left: XpRange | null, right: XpRange | null): boolean {
  return left?.min === right?.min && left?.max === right?.max;
}

/** Track the difficulty window an XP value arrived with until the professor edits that field. */
export function trackLoadedXpRange(
  settings: Signal<ChallengeSettings>,
  context: Signal<SettingsContext>,
  xpEdited: WritableSignal<boolean>,
  loadedXpRange: WritableSignal<XpRange | null>,
  challengeKey?: Signal<string | number | null>,
  resetDraft?: () => void,
): void {
  let lastXp: number | null | undefined;
  let lastChallengeKey: string | number | null | undefined;
  effect(() => {
    const xp = settings().xp;
    const range = context().xpRange;
    const key = challengeKey?.();
    untracked(() => {
      if (challengeKey && key !== lastChallengeKey) {
        lastChallengeKey = key;
        if (lastChallengeKey !== undefined) {
          xpEdited.set(false);
          loadedXpRange.set(null);
          resetDraft?.();
        }
      }
      if (xpEdited()) return;
      if (xp !== lastXp || loadedXpRange() === null) {
        lastXp = xp;
        loadedXpRange.set(range);
      }
    });
  });
}

/** Bounds to report when XP is invalid under the current edit state. */
export function xpValidationBounds(
  xp: number | null,
  currentRange: XpRange | null,
  loadedRange: XpRange | null,
  xpEdited: boolean,
  productFallback: XpRange,
): XpRange | null {
  const enforceDifficultyRange = xpEdited || !sameXpRange(loadedRange, currentRange);
  const hasUsableRange =
    currentRange !== null &&
    Number.isInteger(currentRange.min) &&
    Number.isInteger(currentRange.max) &&
    currentRange.min >= 0 &&
    currentRange.min <= currentRange.max &&
    currentRange.max <= productFallback.max;
  const rangeToValidate = enforceDifficultyRange
    ? hasUsableRange
      ? currentRange
      : productFallback
    : null;
  if (xp === null || isXpInRange(xp, rangeToValidate)) return null;
  return rangeToValidate ?? productFallback;
}

export const EMPTY_SETTINGS_CONTEXT: SettingsContext = {
  retries: null,
  approvalThreshold: null,
  baseXp: null,
  xpRange: null,
};

/**
 * The settings with the chosen experience: a number is the most a full score earns, and null goes
 * back to the flat PAR-01 base (the engine refuses MAX_PROPORTIONAL without an `xp`).
 */
export function withXp(settings: ChallengeSettings, xp: number | null): ChallengeSettings {
  const xpSemantics =
    xp === null
      ? 'FLAT'
      : settings.xp === null
        ? 'MAX_PROPORTIONAL'
        : (settings.xpSemantics ?? 'FLAT');
  return { ...settings, xp, xpSemantics };
}

/** Whether `xp` is a whole number inside `range`, or inside the product range when there is none. */
export function isXpInRange(xp: number, range: XpRange | null): boolean {
  const { min, max } = range ?? { min: 0, max: MAX_XP_FOR_HARDEST_DIFFICULTY };
  return Number.isInteger(xp) && min <= max && xp >= min && xp <= max;
}

/** Parse a non-negative whole XP amount; invalid text stays rejected instead of being rewritten. */
export function parseXpInput(value: unknown): number | null | undefined {
  if (value === null) return null;
  if (typeof value === 'number') {
    return Number.isSafeInteger(value) && value >= 0 ? value : undefined;
  }
  if (typeof value !== 'string') return undefined;
  const text = value.trim();
  if (text === '') return null;
  if (!/^\d+$/.test(text)) return undefined;
  const parsed = Number(text);
  return Number.isSafeInteger(parsed) ? parsed : undefined;
}

/** Retries 0 means one attempt only: nothing is waited for, penalized or chosen between. */
export function allowsSingleAttempt(context: SettingsContext): boolean {
  return context.retries === 0;
}

/** Whether an option that only means something with a second attempt is not on its standard. */
export function hasCustomRetryOptions(settings: ChallengeSettings): boolean {
  const standard = CHALLENGE_SETTINGS_DEFAULTS;
  return (
    settings.cooldownMinutes !== standard.cooldownMinutes ||
    settings.retryPenaltyPercent !== standard.retryPenaltyPercent ||
    settings.countedAttempt !== standard.countedAttempt
  );
}

/** The settings with the options that need a second attempt back on their standard value. */
export function withoutRetryOptions(settings: ChallengeSettings): ChallengeSettings {
  const standard = CHALLENGE_SETTINGS_DEFAULTS;
  return {
    ...settings,
    cooldownMinutes: standard.cooldownMinutes,
    retryPenaltyPercent: standard.retryPenaltyPercent,
    countedAttempt: standard.countedAttempt,
  };
}
