import { describe, expect, it } from 'vitest';

import { FunctionPolicy } from '../../data-access/function-models.models';

import {
  cardBadge,
  PolicySummary,
  PolicyTranslate,
  shortDate,
  summarizePolicy,
} from './llm-function-policy-summary';

/** Echoes the key and its parameters, so each assert pins both. */
const t: PolicyTranslate = (key, params) => (params ? `${key}${JSON.stringify(params)}` : key);

const policy = (overrides: Partial<FunctionPolicy> = {}): FunctionPolicy => ({
  function: 'TUTOR',
  mode: 'TEACHER_KEY_ONLY',
  fallbackToOrganization: false,
  aiHoldHours: 0,
  version: 3,
  updatedAt: '2026-11-10T12:00:00',
  isDefault: false,
  ...overrides,
});

const summary = (overrides: Partial<PolicySummary> = {}): PolicySummary => ({
  mode: 'ORGANIZATION',
  fallback: true,
  cap: null,
  pending: null,
  ...overrides,
});

describe('shortDate', () => {
  it('padsDayAndMonthToTwoDigits', () => {
    expect(shortDate('2026-03-05T10:00:00')).toBe('05/03');
    expect(shortDate('2026-11-18T10:00:00')).toBe('18/11');
  });
});

describe('summarizePolicy', () => {
  it('readsAMissingPolicyAsTheDefault', () => {
    expect(summarizePolicy(null)).toEqual(summary());
  });

  it('ignoresAPolicyWithoutARowOfItsOwn_evenIfItCarriesValues', () => {
    const versionZero = policy({
      version: 0,
      mode: 'OFF',
      fallbackToOrganization: false,
      fallbackCapUsd: 5,
      fallbackCapPeriod: 'MONTH',
    });
    expect(summarizePolicy(versionZero)).toEqual(summary());
  });

  it('keepsTheSavedModeFallbackCapAndScheduledChange', () => {
    const saved = policy({
      fallbackToOrganization: true,
      fallbackCapUsd: 12.5,
      fallbackCapPeriod: 'WEEK',
      pendingMode: 'OFF',
      pendingEffectiveAt: '2026-11-18T00:00:00',
    });
    expect(summarizePolicy(saved)).toEqual({
      mode: 'TEACHER_KEY_ONLY',
      fallback: true,
      cap: { amount: 12.5, period: 'WEEK' },
      pending: { mode: 'OFF', date: '18/11' },
    });
  });

  it('fallsBackToOrganizationWhenTheSavedModeIsNull', () => {
    expect(summarizePolicy(policy({ mode: null })).mode).toBe('ORGANIZATION');
  });

  it('dropsACapWithoutItsPeriodOrWithoutAnAmount', () => {
    expect(summarizePolicy(policy({ fallbackCapUsd: 10, fallbackCapPeriod: null })).cap).toBeNull();
    expect(
      summarizePolicy(policy({ fallbackCapUsd: null, fallbackCapPeriod: 'MONTH' })).cap,
    ).toBeNull();
    expect(
      summarizePolicy(policy({ fallbackCapUsd: 0, fallbackCapPeriod: 'MONTH' })).cap,
    ).toBeNull();
  });

  it('dropsAScheduledChangeWithoutItsDateOrWithoutItsMode', () => {
    expect(
      summarizePolicy(policy({ pendingMode: 'OFF', pendingEffectiveAt: null })).pending,
    ).toBeNull();
    expect(
      summarizePolicy(policy({ pendingMode: null, pendingEffectiveAt: '2026-11-18T00:00:00' }))
        .pending,
    ).toBeNull();
  });
});

describe('cardBadge', () => {
  it('showsTheOrganizationKeyQuietlyWhenNothingIsScheduled', () => {
    expect(cardBadge(summary(), t)).toEqual({
      tone: 'primary',
      icon: 'info',
      text: 'admin.llm.policy.short.ORGANIZATION',
      dimmed: false,
      pendingChip: null,
      quiet: true,
    });
  });

  it('stopsBeingQuietWhenTheOrganizationModeHasAScheduledChange', () => {
    const badge = cardBadge(summary({ pending: { mode: 'OFF', date: '18/11' } }), t);
    expect(badge.quiet).toBe(false);
    expect(badge.pendingChip).toBe(
      'admin.llm.policy.status.pendingChip{"mode":"admin.llm.policy.short.OFF","date":"18/11"}',
    );
  });

  it('dimsTheCardWhenTheFunctionIsOff', () => {
    expect(cardBadge(summary({ mode: 'OFF' }), t)).toEqual({
      tone: 'neutral',
      icon: 'neutral',
      text: 'admin.llm.policy.short.OFF',
      dimmed: true,
      pendingChip: null,
      quiet: false,
    });
  });

  it('keepsTheChipOfAScheduledChangeOnAnOffFunction', () => {
    const badge = cardBadge(
      summary({ mode: 'OFF', pending: { mode: 'ORGANIZATION', date: '01/12' } }),
      t,
    );
    expect(badge.pendingChip).toBe(
      'admin.llm.policy.status.pendingChip{"mode":"admin.llm.policy.short.ORGANIZATION","date":"01/12"}',
    );
  });

  it('saysTheTeacherKeyWithoutFallbackAndWithoutCap', () => {
    const badge = cardBadge(summary({ mode: 'TEACHER_KEY_ONLY', fallback: false }), t);
    expect(badge).toMatchObject({ tone: 'secondary', icon: 'info', dimmed: false, quiet: false });
    expect(badge.text).toBe(
      'admin.llm.policy.short.TEACHER_KEY_ONLY · admin.llm.policy.status.cardNoFallback',
    );
  });

  it('saysTheTeacherKeyWithTheOrganizationFallbackAndItsCap', () => {
    const badge = cardBadge(
      summary({ mode: 'TEACHER_KEY_ONLY', fallback: true, cap: { amount: 20, period: 'COURSE' } }),
      t,
    );
    expect(badge.text).toBe(
      'admin.llm.policy.short.TEACHER_KEY_ONLY · admin.llm.policy.status.cardFallbackOrg · ' +
        'admin.llm.policy.status.cap{"amount":20,"period":"admin.llm.policy.periodShort.COURSE"}',
    );
  });
});
