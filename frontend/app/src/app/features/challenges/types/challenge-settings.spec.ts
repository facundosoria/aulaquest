import { describe, expect, it } from 'vitest';

import {
  AI_TUTOR_MODES,
  isAiTutorMode,
  CHALLENGE_RESULTS_VISIBILITY_OPTIONS,
  CHALLENGE_SETTINGS_DEFAULTS,
  ChallengeSettings,
  hidesResultsUntilClose,
  resolveChallengeSettings,
  withWritableSettings,
  withoutRetiredAiCeiling,
  unknownItemEffects,
  changedSettings,
  EMPTY_SETTINGS_CONTEXT,
  allowsSingleAttempt,
  hasCustomRetryOptions,
  withoutRetryOptions,
  SettingsContext,
  isXpInRange,
  parseXpInput,
  xpValidationBounds,
  withXp,
} from './challenge-settings';

describe('resolveChallengeSettings', () => {
  it('falls back to the engine defaults when the version has no settings', () => {
    expect(resolveChallengeSettings(undefined)).toEqual(CHALLENGE_SETTINGS_DEFAULTS);
  });

  it('keeps every saved effect name, so an old restriction never turns into "every effect"', () => {
    const saved: ChallengeSettings = {
      ...CHALLENGE_SETTINGS_DEFAULTS,
      allowedItemEffects: ['SHIELD', 'XP_MULTIPLIER', 'PROTECT_LIFE', 'BOOST_COINS'],
    };

    expect(resolveChallengeSettings(saved).allowedItemEffects).toEqual([
      'SHIELD',
      'XP_MULTIPLIER',
      'PROTECT_LIFE',
      'BOOST_COINS',
    ]);
  });
});

describe('unknownItemEffects', () => {
  it('lists the names the engine no longer accepts, keeping aliases and Accounting codes out', () => {
    expect(
      unknownItemEffects(['SHIELD', 'XP_MULTIPLIER', 'PROTECT_LIFE', 'BOOST_COINS', 'DOUBLE']),
    ).toEqual(['PROTECT_LIFE', 'DOUBLE']);
    expect(unknownItemEffects([])).toEqual([]);
  });
});

describe('changedSettings', () => {
  it('reports nothing for the engine defaults', () => {
    expect(changedSettings({ ...CHALLENGE_SETTINGS_DEFAULTS })).toEqual([]);
  });

  it('reports each field that differs, and only those', () => {
    const changed = changedSettings({
      ...CHALLENGE_SETTINGS_DEFAULTS,
      coins: 10,
      llmAllowed: false,
      gradingMode: 'MANUAL',
    });

    expect(changed.sort()).toEqual(['coins', 'gradingMode', 'llmAllowed']);
  });

  it('treats a field set back to its default value as unchanged', () => {
    const edited = { ...CHALLENGE_SETTINGS_DEFAULTS, maxScore: 200 };
    expect(changedSettings(edited)).toEqual(['maxScore']);

    expect(changedSettings({ ...edited, maxScore: CHALLENGE_SETTINGS_DEFAULTS.maxScore })).toEqual(
      [],
    );
  });

  it('reports a null that replaces a value and a value that replaces a null', () => {
    expect(changedSettings({ ...CHALLENGE_SETTINGS_DEFAULTS, timeLimitMinutes: 30 })).toEqual([
      'timeLimitMinutes',
    ]);
    expect(
      changedSettings({ ...CHALLENGE_SETTINGS_DEFAULTS, qualityVariationEnabled: false }),
    ).toEqual(['qualityVariationEnabled']);
  });

  it('reports effect lists that differ from the default', () => {
    expect(changedSettings({ ...CHALLENGE_SETTINGS_DEFAULTS, allowedItemEffects: [] })).toEqual([
      'allowedItemEffects',
    ]);
    expect(
      changedSettings({ ...CHALLENGE_SETTINGS_DEFAULTS, allowedItemEffects: ['SHIELD'] }),
    ).toEqual(['allowedItemEffects']);
  });

  it('reports XP semantics when they differ from the baseline', () => {
    expect(
      changedSettings({ ...CHALLENGE_SETTINGS_DEFAULTS, xpSemantics: 'MAX_PROPORTIONAL' }),
    ).toEqual(['xpSemantics']);
  });
});

describe('withXp', () => {
  it('adds maximum proportional semantics for a value and goes back to the flat default when cleared', () => {
    const entered = withXp({ ...CHALLENGE_SETTINGS_DEFAULTS }, 300);
    expect(entered.xpSemantics).toBe('MAX_PROPORTIONAL');

    const cleared = withXp(entered, null);
    expect(cleared).toEqual(CHALLENGE_SETTINGS_DEFAULTS);
  });

  it('switches maximum proportional semantics to flat when XP is cleared', () => {
    const cleared = withXp(
      { ...CHALLENGE_SETTINGS_DEFAULTS, xpSemantics: 'MAX_PROPORTIONAL' },
      null,
    );
    expect(cleared.xp).toBeNull();
    expect(cleared.xpSemantics).toBe('FLAT');
  });

  it('keeps loaded flat semantics when the XP value is unchanged', () => {
    const flat = { ...CHALLENGE_SETTINGS_DEFAULTS, xp: 300, xpSemantics: 'FLAT' as const };

    expect(withXp(flat, 300).xpSemantics).toBe('FLAT');
    expect(withXp(flat, 301).xpSemantics).toBe('FLAT');
  });
});

describe('xpValidationBounds', () => {
  const productFallback = { min: 0, max: 50000 };

  it('uses a difficulty range after an XP edit and engine bounds for an untouched load', () => {
    const range = { min: 202, max: 500 };

    expect(xpValidationBounds(150, range, range, true, productFallback)).toEqual(range);
    expect(xpValidationBounds(75000, null, null, false, productFallback)).toEqual(productFallback);
    expect(xpValidationBounds(100001, null, null, false, productFallback)).toEqual(productFallback);
    expect(xpValidationBounds(75000, null, null, true, productFallback)).toEqual(productFallback);
    expect(xpValidationBounds(75000, { min: 500, max: 202 }, null, true, productFallback)).toEqual(
      productFallback,
    );
  });
});

describe('XP input and ranges', () => {
  it('accepts empty and non-negative integer input only', () => {
    expect(parseXpInput('')).toBeNull();
    expect(parseXpInput(' 350 ')).toBe(350);
    expect(parseXpInput(0)).toBe(0);
    for (const invalid of ['150.5', '-10', '1e3', '10xp', 150.5, Number.MAX_SAFE_INTEGER + 1]) {
      expect(parseXpInput(invalid)).toBeUndefined();
    }
  });

  it('rejects inverted and out-of-ceiling ranges', () => {
    expect(isXpInRange(300, { min: 500, max: 202 })).toBe(false);
    expect(isXpInRange(50000, null)).toBe(true);
    expect(isXpInRange(50001, null)).toBe(false);
    expect(isXpInRange(100001, null)).toBe(false);
  });
});

describe('options that need a second attempt', () => {
  const context = (retries: number | null): SettingsContext => ({
    ...EMPTY_SETTINGS_CONTEXT,
    retries,
  });

  it('only retries 0 allow a single attempt', () => {
    expect(allowsSingleAttempt(context(0))).toBe(true);
    expect(allowsSingleAttempt(context(1))).toBe(false);
    expect(allowsSingleAttempt(context(null))).toBe(false);
  });

  it('detects each retry-only option that is not on its standard', () => {
    expect(hasCustomRetryOptions({ ...CHALLENGE_SETTINGS_DEFAULTS })).toBe(false);
    expect(hasCustomRetryOptions({ ...CHALLENGE_SETTINGS_DEFAULTS, cooldownMinutes: 5 })).toBe(
      true,
    );
    expect(hasCustomRetryOptions({ ...CHALLENGE_SETTINGS_DEFAULTS, retryPenaltyPercent: 5 })).toBe(
      true,
    );
    expect(hasCustomRetryOptions({ ...CHALLENGE_SETTINGS_DEFAULTS, countedAttempt: 'LAST' })).toBe(
      true,
    );
  });

  it('ignores options that do not depend on retries', () => {
    expect(hasCustomRetryOptions({ ...CHALLENGE_SETTINGS_DEFAULTS, maxScore: 500, coins: 3 })).toBe(
      false,
    );
  });

  it('puts only those options back on standard and returns a new object', () => {
    const edited = {
      ...CHALLENGE_SETTINGS_DEFAULTS,
      cooldownMinutes: 30,
      retryPenaltyPercent: 20,
      countedAttempt: 'LAST' as const,
      maxScore: 200,
    };

    const result = withoutRetryOptions(edited);

    expect(result).not.toBe(edited);
    expect(result.cooldownMinutes).toBe(0);
    expect(result.retryPenaltyPercent).toBe(0);
    expect(result.countedAttempt).toBe('BEST');
    expect(result.maxScore).toBe(200);
    expect(edited.cooldownMinutes).toBe(30);
  });
});

describe('results visibility options', () => {
  it('offers only the value the engine accepts on write', () => {
    expect([...CHALLENGE_RESULTS_VISIBILITY_OPTIONS]).toEqual(['ON_CORRECTION']);
  });

  it('defaults to an offered value', () => {
    expect(CHALLENGE_RESULTS_VISIBILITY_OPTIONS).toContain(
      CHALLENGE_SETTINGS_DEFAULTS.resultsVisibility,
    );
  });
});

describe('a stored AFTER_CLOSE', () => {
  const stored: ChallengeSettings = {
    ...CHALLENGE_SETTINGS_DEFAULTS,
    resultsVisibility: 'AFTER_CLOSE',
  };

  it('is kept on read, so the settings can warn about it', () => {
    expect(resolveChallengeSettings(stored).resultsVisibility).toBe('AFTER_CLOSE');
    expect(hidesResultsUntilClose(stored)).toBe(true);
    expect(hidesResultsUntilClose(CHALLENGE_SETTINGS_DEFAULTS)).toBe(false);
    expect(hidesResultsUntilClose(undefined)).toBe(false);
  });

  it('is written as ON_CORRECTION, the only value the engine accepts', () => {
    const payload = { title: 'T', settings: stored };
    const written = withWritableSettings(payload);
    expect(written.settings?.resultsVisibility).toBe('ON_CORRECTION');
    expect(written.settings).toEqual({ ...stored, resultsVisibility: 'ON_CORRECTION' });
    expect(payload.settings.resultsVisibility).toBe('AFTER_CLOSE');
  });

  it('leaves a payload without the retired value, or without settings, as it is', () => {
    const accepted = { title: 'T', settings: CHALLENGE_SETTINGS_DEFAULTS };
    const bare: { title: string; settings?: ChallengeSettings } = { title: 'T' };
    expect(withWritableSettings(accepted)).toBe(accepted);
    expect(withWritableSettings(bare)).toBe(bare);
  });
});

describe('challenge tutor type', () => {
  const withAi = (
    llmAllowed: boolean,
    tutorMode: ChallengeSettings['tutorMode'],
  ): ChallengeSettings => ({ ...CHALLENGE_SETTINGS_DEFAULTS, llmAllowed, tutorMode });
  const legacy = (
    llmAllowed: boolean,
    assessmentAiCeiling: ChallengeSettings['assessmentAiCeiling'],
    tutorMode?: ChallengeSettings['tutorMode'],
  ): ChallengeSettings => ({
    ...CHALLENGE_SETTINGS_DEFAULTS,
    llmAllowed,
    assessmentAiCeiling,
    ...(tutorMode === undefined ? {} : { tutorMode }),
  });

  it('offers three tutor types to choose, never "no AI"', () => {
    expect(AI_TUTOR_MODES).toEqual(['SOCRATIC_TUTOR', 'ASSISTED', 'AGENT']);
    expect(isAiTutorMode('ASSISTED')).toBe(true);
    expect(isAiTutorMode('NONE')).toBe(false);
  });

  it('reads the tutor type from a payload that carries it, whatever the challenge kind', () => {
    const assisted = withAi(true, 'ASSISTED');
    const off = withAi(false, null);

    expect(withoutRetiredAiCeiling(assisted)).toBe(assisted);
    expect(withoutRetiredAiCeiling(off)).toBe(off);
    expect(withoutRetiredAiCeiling(CHALLENGE_SETTINGS_DEFAULTS)).toBe(CHALLENGE_SETTINGS_DEFAULTS);
  });

  it('falls back to the deprecated ceiling when tutor_mode is absent', () => {
    const loaded = withoutRetiredAiCeiling(legacy(true, 'AGENT'));

    expect(loaded.tutorMode).toBe('AGENT');
    expect('assessmentAiCeiling' in loaded).toBe(false);
  });

  it('prefers tutor_mode over the deprecated ceiling when both arrive', () => {
    const loaded = withoutRetiredAiCeiling(legacy(true, 'AGENT', 'ASSISTED'));

    expect(loaded.tutorMode).toBe('ASSISTED');
    expect('assessmentAiCeiling' in loaded).toBe(false);
  });

  it('reads a saved "no AI" ceiling as a challenge without AI', () => {
    const loaded = withoutRetiredAiCeiling(legacy(true, 'NONE'));

    expect(loaded.llmAllowed).toBe(false);
    expect(loaded.tutorMode).toBeNull();
  });

  it('round-trips: a legacy payload is written back with tutor_mode only', () => {
    const loaded = withoutRetiredAiCeiling(legacy(true, 'SOCRATIC_TUTOR'));
    const written = withWritableSettings({ title: 'T', settings: loaded });

    expect(written.settings?.tutorMode).toBe('SOCRATIC_TUTOR');
    expect('assessmentAiCeiling' in (written.settings ?? {})).toBe(false);
  });

  it('never writes the deprecated ceiling, even if a payload still carries it', () => {
    const written = withWritableSettings({ title: 'T', settings: legacy(true, 'AGENT', 'AGENT') });

    expect(written.settings?.tutorMode).toBe('AGENT');
    expect('assessmentAiCeiling' in (written.settings ?? {})).toBe(false);
  });

  it('is never written with the AI off, which the engine refuses', () => {
    const written = withWritableSettings({ title: 'T', settings: withAi(false, 'ASSISTED') });

    expect(written.settings?.llmAllowed).toBe(false);
    expect(written.settings?.tutorMode).toBeNull();
  });

  it('is written as chosen with the AI on', () => {
    const payload = { title: 'T', settings: withAi(true, 'AGENT') };

    expect(withWritableSettings(payload)).toBe(payload);
  });
});
