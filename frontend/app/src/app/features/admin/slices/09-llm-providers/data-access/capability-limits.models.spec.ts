import { describe, expect, it } from 'vitest';

import {
  limitsFailureKey,
  limitsState,
  limitsValid,
  validateLimits,
} from './capability-limits.models';

const REASON = 'Documentación oficial del modelo';

describe('capability limits', () => {
  it('limitsState_readsTheSourceAndTreatsAbsentAsMissing', () => {
    expect(limitsState(undefined)).toBe('missing');
    expect(limitsState(null)).toBe('missing');
    expect(limitsState({ limitsCertified: false })).toBe('missing');
    expect(limitsState({ limitsCertified: true, limitsSource: 'PROVIDER' })).toBe('provider');
    expect(limitsState({ limitsCertified: true, limitsSource: 'MANUAL' })).toBe('manual');
  });

  it('validateLimits_acceptsTheEdgesOfTheBackendRanges', () => {
    expect(limitsValid(validateLimits('1024', 'o200k_base', 'x'.repeat(10)))).toBe(true);
    expect(limitsValid(validateLimits('10000000', 'o200k_base', 'x'.repeat(500)))).toBe(true);
  });

  it.each([
    ['', 'windowRequired'],
    ['12.5', 'windowInteger'],
    ['abc', 'windowInteger'],
    ['1023', 'windowRange'],
    ['10000001', 'windowRange'],
  ])('validateLimits_rejectsTheWindow %s', (window, key) => {
    expect(validateLimits(window, 'claude', REASON).contextWindow).toBe(
      `admin.llm.providers.limits.errors.${key}`,
    );
  });

  it('validateLimits_requiresTokenizerAndReasonInTheirRange', () => {
    expect(validateLimits('2000', '', REASON).tokenizer).toContain('tokenizerRequired');
    expect(validateLimits('2000', 'claude', '   ').reason).toContain('reasonRequired');
    expect(validateLimits('2000', 'claude', 'corto').reason).toContain('reasonShort');
    expect(validateLimits('2000', 'claude', 'x'.repeat(501)).reason).toContain('reasonLong');
  });

  it('limitsFailureKey_explainsEachStatus', () => {
    expect(limitsFailureKey(409)).toContain('providerPublishes');
    expect(limitsFailureKey(400)).toContain('badRequest');
    expect(limitsFailureKey(403)).toContain('forbidden');
    expect(limitsFailureKey(404)).toContain('notFound');
    expect(limitsFailureKey(500)).toContain('failed');
  });
});
