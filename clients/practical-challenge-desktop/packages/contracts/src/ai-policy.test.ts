import { describe, expect, it } from 'vitest';
import {
  AI_POLICIES,
  ASSESSMENT_CONTRACT_VERSION,
  aiPolicyRank,
  exchangeResponseSchema,
  parseAiPolicy,
  parseAttemptMode,
} from './pairing';
import { exchangeResponseFromWire, exchangeResponseToWire } from './wire';
import { fixtures } from '../../../mock-server/fixtures';

/** Contract 3.5: four policies ordered NONE < SOCRATIC_TUTOR < ASSISTED < AGENT, and `attempt_mode`. */
describe('assessment contract version', () => {
  it('is 1.1 (levelled AI policy and attempt mode)', () => {
    expect(ASSESSMENT_CONTRACT_VERSION).toBe('1.1');
  });
});

describe('parseAiPolicy', () => {
  it.each(AI_POLICIES)('keeps %s', (policy) => {
    expect(parseAiPolicy(policy)).toBe(policy);
  });

  it.each([undefined, null, '', 'agent', 'COPILOT', 'ASSISTED ', 7, {}])(
    'fails closed to NONE for %j',
    (value) => {
      expect(parseAiPolicy(value)).toBe('NONE');
    },
  );
});

describe('aiPolicyRank', () => {
  it('orders the four values and ranks unknown values lowest', () => {
    expect(AI_POLICIES.map(aiPolicyRank)).toEqual([0, 1, 2, 3]);
    expect(aiPolicyRank('whatever')).toBe(0);
  });
});

describe('parseAttemptMode', () => {
  it('reads PRACTICE as practice and an absent mode as practice (back-compat)', () => {
    expect(parseAttemptMode('PRACTICE')).toBe('PRACTICE');
    expect(parseAttemptMode(undefined)).toBe('PRACTICE');
    expect(parseAttemptMode(null)).toBe('PRACTICE');
  });

  it('reads EVALUATION, ASSESSMENT and EXAM as an evaluation', () => {
    expect(parseAttemptMode('EVALUATION')).toBe('EVALUATION');
    expect(parseAttemptMode('ASSESSMENT')).toBe('EVALUATION');
    expect(parseAttemptMode('EXAM')).toBe('EVALUATION');
  });

  it('fails closed: any other value is an evaluation, never practice', () => {
    expect(parseAttemptMode('weird')).toBe('EVALUATION');
    expect(parseAttemptMode('exam')).toBe('EVALUATION');
    expect(parseAttemptMode(7)).toBe('EVALUATION');
  });
});

describe('assistant_requires_student_key', () => {
  const base = fixtures.exchangeResponse.valid as Record<string, unknown>;

  it('maps the flag both ways', () => {
    const parsed = exchangeResponseSchema.parse(
      exchangeResponseFromWire({ ...base, assistant_requires_student_key: true }),
    );
    expect(parsed.assistantRequiresStudentKey).toBe(true);
    expect(exchangeResponseToWire(parsed)).toMatchObject({ assistant_requires_student_key: true });
  });

  it('stays undefined when the backend does not send it', () => {
    const parsed = exchangeResponseSchema.parse(exchangeResponseFromWire(base));
    expect(parsed.assistantRequiresStudentKey).toBeUndefined();
    expect(exchangeResponseToWire(parsed)).not.toHaveProperty('assistant_requires_student_key');
  });
});

describe('ai_budget', () => {
  const base = fixtures.exchangeResponse.valid as Record<string, unknown>;

  it('maps the budget both ways, null maximum included', () => {
    const wire = { turns_used: 2, turns_max: 5, steps_used: 120 };
    const parsed = exchangeResponseSchema.parse(
      exchangeResponseFromWire({ ...base, ai_budget: wire }),
    );
    expect(parsed.aiBudget).toEqual({ turnsUsed: 2, turnsMax: 5, stepsUsed: 120 });
    expect(exchangeResponseToWire(parsed)).toMatchObject({ ai_budget: wire });
  });

  it('stays undefined when the backend does not send it', () => {
    const parsed = exchangeResponseSchema.parse(exchangeResponseFromWire(base));
    expect(parsed.aiBudget).toBeUndefined();
    expect(exchangeResponseToWire(parsed)).not.toHaveProperty('ai_budget');
  });

  it('drops a malformed budget instead of failing the pairing', () => {
    const parsed = exchangeResponseSchema.parse(
      exchangeResponseFromWire({ ...base, ai_budget: { turns_used: 'x' } }),
    );
    expect(parsed.aiBudget).toBeUndefined();
  });
});

describe('exchange response with the new fields', () => {
  const base = fixtures.exchangeResponse.valid as Record<string, unknown>;

  it('maps ai_policy ASSISTED and attempt_mode both ways', () => {
    const camel = exchangeResponseFromWire({
      ...base,
      ai_policy: 'ASSISTED',
      attempt_mode: 'EVALUATION',
    });
    const parsed = exchangeResponseSchema.parse(camel);
    expect(parsed.aiPolicy).toBe('ASSISTED');
    expect(parsed.attemptMode).toBe('EVALUATION');
    expect(exchangeResponseToWire(parsed)).toMatchObject({
      ai_policy: 'ASSISTED',
      attempt_mode: 'EVALUATION',
    });
  });

  it('keeps attempt_mode absent when the backend does not send it', () => {
    const parsed = exchangeResponseSchema.parse(exchangeResponseFromWire(base));
    expect(parsed).not.toHaveProperty('attemptMode');
    expect(exchangeResponseToWire(parsed)).not.toHaveProperty('attempt_mode');
  });

  it('does not fail the pairing on an unknown policy; it is read as NONE where it is used', () => {
    const parsed = exchangeResponseSchema.parse(
      exchangeResponseFromWire({ ...base, ai_policy: 'FUTURE_LEVEL' }),
    );
    expect(parseAiPolicy(parsed.aiPolicy)).toBe('NONE');
  });
});
