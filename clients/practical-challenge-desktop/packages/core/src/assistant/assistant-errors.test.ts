import { describe, expect, it } from 'vitest';
import {
  ASSISTANT_FAILURE_STATUS,
  AssistantError,
  assistantFailureFromProblem,
  type AssistantErrorCode,
} from './assistant-errors';

describe('assistantFailureFromProblem: clave propia del alumno (424 ai-student-key)', () => {
  it.each([
    ['STUDENT_KEY_REQUIRED', 'student-key-required'],
    ['STUDENT_KEY_INVALID', 'student-key-invalid'],
    ['STUDENT_KEY_QUOTA', 'student-key-quota'],
    ['STUDENT_KEY_FAILED', 'student-key-failed'],
  ])('mapea el motivo %s a %s', (reason, code) => {
    expect(assistantFailureFromProblem(424, 'ai-student-key', reason)).toBe(code);
  });

  it('un motivo desconocido cae en student-key-failed', () => {
    expect(assistantFailureFromProblem(424, 'ai-student-key', 'ALGO_NUEVO')).toBe(
      'student-key-failed',
    );
  });

  it('sin motivo cae en student-key-failed', () => {
    expect(assistantFailureFromProblem(424, 'ai-student-key')).toBe('student-key-failed');
  });

  it('un 424 sin code conocido es una falla upstream', () => {
    expect(assistantFailureFromProblem(424, undefined)).toBe('upstream');
    expect(assistantFailureFromProblem(424, 'otro-codigo')).toBe('upstream');
  });

  it.each([
    ['STUDENT_KEY_CHANGED', 'student-key-changed'],
    ['STUDENT_KEY_SUSPENDED', 'student-key-suspended'],
  ])('mapea el motivo %s a %s', (reason, code) => {
    expect(assistantFailureFromProblem(424, 'ai-student-key', reason)).toBe(code);
  });

  it('TURN_CAP y ai-quota-exceeded no cambian', () => {
    expect(assistantFailureFromProblem(403, 'ai-policy-denied', 'TURN_CAP')).toBe('turn-limit');
    expect(assistantFailureFromProblem(429, 'ai-quota-exceeded')).toBe('quota-exceeded');
  });
});

describe('assistantFailureFromProblem: attempt budget (403 ai-policy-denied)', () => {
  it('maps TURN_BUDGET to its own failure', () => {
    expect(assistantFailureFromProblem(403, 'ai-policy-denied', 'TURN_BUDGET')).toBe('turn-budget');
    expect(ASSISTANT_FAILURE_STATUS['turn-budget']).toBe(403);
  });

  it('keeps the generic denial for unknown reasons and TURN_CAP unchanged', () => {
    expect(assistantFailureFromProblem(403, 'ai-policy-denied', 'SOMETHING_NEW')).toBe(
      'policy-denied',
    );
    expect(assistantFailureFromProblem(403, 'ai-policy-denied')).toBe('policy-denied');
    expect(assistantFailureFromProblem(403, 'ai-policy-denied', 'TURN_CAP')).toBe('turn-limit');
    // A reason an older backend used to send: it falls to the generic denial, harmlessly.
    expect(assistantFailureFromProblem(403, 'ai-policy-denied', 'STEP_BUDGET')).toBe(
      'policy-denied',
    );
  });

  it('ignores the budget reason under any other problem code', () => {
    expect(assistantFailureFromProblem(403, 'other-code', 'TURN_BUDGET')).toBe('policy-denied');
  });
});

describe('assistantFailureFromProblem: tope, función y key sin resolver', () => {
  it('el tope del desafío es propio y nunca conflict', () => {
    expect(assistantFailureFromProblem(409, 'ai-token-cap-reached')).toBe('token-cap-reached');
    expect(ASSISTANT_FAILURE_STATUS['token-cap-reached']).toBe(409);
  });

  it.each([
    ['FUNCTION_DISABLED', 'function-disabled'],
    ['FUNCTION_TEACHER_KEY_ONLY', 'function-teacher-key-only'],
    ['MODERATOR_UNAVAILABLE', 'function-moderator-unavailable'],
    ['ASSISTANT_CLASSIFIER_UNAVAILABLE', 'classifier-unavailable'],
    ['ALGO_NUEVO', 'function-disabled'],
    [undefined, 'function-disabled'],
  ])('ai-function-unavailable con reason %s es %s', (reason, code) => {
    expect(assistantFailureFromProblem(409, 'ai-function-unavailable', reason)).toBe(code);
    expect(ASSISTANT_FAILURE_STATUS[code as AssistantErrorCode]).toBe(409);
  });

  it('ai-student-key-unresolved es reintentable con 503', () => {
    expect(assistantFailureFromProblem(503, 'ai-student-key-unresolved')).toBe(
      'student-key-unresolved',
    );
    expect(ASSISTANT_FAILURE_STATUS['student-key-unresolved']).toBe(503);
  });

  it('un 409 sin código conocido sigue siendo conflict', () => {
    expect(assistantFailureFromProblem(409, undefined)).toBe('conflict');
  });

  it('un 429 es cuota de plataforma', () => {
    expect(assistantFailureFromProblem(429, undefined)).toBe('quota-exceeded');
  });
});

describe('AssistantError', () => {
  it('guarda el detalle y el retry-after', () => {
    const detail = {
      nextTurnSource: 'STUDENT_BACKUP',
      usedTokens: 10,
      capTokens: 20,
      assistance: 'AGENT',
    } as const;
    const error = new AssistantError('student-key-quota', 30, detail);
    expect(error.code).toBe('student-key-quota');
    expect(error.retryAfterSec).toBe(30);
    expect(error.detail).toEqual(detail);
  });

  it('sin detalle queda indefinido', () => {
    expect(new AssistantError('upstream').detail).toBeUndefined();
  });
});
