import { describe, expect, it } from 'vitest';
import { setMessageLocale } from './messages/index';
import type { SessionApiError } from './ports/session-api';
import {
  SERVICE_NOT_AVAILABLE_MESSAGE,
  classifyGatewayFailure,
  classifyRefreshError,
  describeLinkRejection,
  describeLostReason,
  describePairingFailure,
} from './session-errors';

const problem = (
  slug: string | undefined,
  status: number,
  retryAfterSec?: number,
): SessionApiError => ({
  kind: 'problem',
  status,
  ...(slug === undefined ? {} : { slug }),
  ...(retryAfterSec === undefined ? {} : { retryAfterSec }),
});

describe('describePairingFailure', () => {
  it('tells the student to request a new code when the code is not valid (expired, used, replaced)', () => {
    const failure = describePairingFailure(problem('pairing-code-invalid', 401));
    expect(failure.type).toBe('pairing-code-invalid');
    expect(failure.action).toBe('request-new-code');
    expect(failure.retryable).toBe(false);
    expect(failure.message).toMatch(/vencen a los 5 minutos/);
    expect(failure.message).toMatch(/pedí un código nuevo/i);
  });

  it('writes the text in the language of the moment it is read, not the one it was built in', () => {
    const failure = describePairingFailure(problem('pairing-code-invalid', 401));
    try {
      setMessageLocale('en');
      expect(failure.message).toMatch(/expire after 5 minutes/);
      expect(failure.message).toMatch(/ask for a new code/i);
      // A copy (what the main process sends) takes the text of that moment.
      expect({ ...failure }.message).toMatch(/^This linking code/);
    } finally {
      setMessageLocale('es');
    }
    expect(failure.message).toMatch(/vencen a los 5 minutos/);
  });

  it('is retryable on a rate limit and carries Retry-After', () => {
    const failure = describePairingFailure(problem('rate-limited', 429, 12));
    expect(failure).toMatchObject({ retryable: true, action: 'retry', retryAfterSec: 12 });
    expect(failure.message).toContain('12 segundos');
  });

  it.each([
    ['unsupported-contract-version', 400],
    ['app-version-unsupported', 426],
  ])('asks to update the app on %s', (slug, status) => {
    expect(describePairingFailure(problem(slug, status))).toMatchObject({
      action: 'update-app',
      retryable: false,
    });
  });

  it.each([
    ['attempt-not-active', 409],
    ['environment-not-eligible', 409],
  ])('points to the web page on %s', (slug, status) => {
    expect(describePairingFailure(problem(slug, status))).toMatchObject({ action: 'open-web' });
  });

  it('treats a second active session as retryable: the code is not burned', () => {
    expect(describePairingFailure(problem('session-not-active', 409))).toMatchObject({
      retryable: true,
    });
  });

  it.each(['assessment-disabled', 'assessment-not-configured', 'service-overloaded'])(
    'treats %s as temporary',
    (slug) => {
      expect(describePairingFailure(problem(slug, 503))).toMatchObject({
        retryable: true,
        action: 'retry',
      });
    },
  );

  it.each([
    ['network', { kind: 'network', timedOut: false } as const],
    ['timeout', { kind: 'network', timedOut: true } as const],
    ['invalid-response', { kind: 'invalid-response' } as const],
  ])(
    'a lost or unreadable answer (%s) warns that the code may have been used and what to do',
    (_name, error) => {
      const { message, retryable } = describePairingFailure(error);
      expect(retryable).toBe(true); // recoverable: retrying either works or reports the code as used
      expect(message).toMatch(/puede que el código/i);
      expect(message).toMatch(/pedí uno nuevo/i);
      expect(message).toMatch(/página del desafío/i);
    },
  );

  it('explains an active session left by an interrupted connection', () => {
    expect(describePairingFailure(problem('session-not-active', 409)).message).toMatch(
      /interrumpió/i,
    );
  });

  it('maps network problems to retryable guidance', () => {
    expect(describePairingFailure({ kind: 'network', timedOut: false })).toMatchObject({
      type: 'network',
      retryable: true,
    });
    expect(describePairingFailure({ kind: 'network', timedOut: true }).type).toBe('timeout');
    expect(describePairingFailure({ kind: 'invalid-response' }).type).toBe('invalid-response');
  });

  it('decides by status when there is no slug, and by type when there is one', () => {
    expect(describePairingFailure(problem(undefined, 500))).toMatchObject({
      type: 'unexpected',
      retryable: true,
    });
    expect(describePairingFailure(problem('something-new', 418))).toMatchObject({
      type: 'unexpected',
      retryable: false,
    });
  });
});

/** What the API gateway answers by itself, before the backend (problem+json or a bare proxy answer). */
const GATEWAY_AUTH_SLUGS = [
  ['not-authenticated', 401],
  ['access-denied', 403],
  ['session-closed', 401],
  ['session-superseded', 401],
] as const;

describe('gateway failures: classification', () => {
  it.each<[SessionApiError, string | undefined]>([
    [problem('too-many-attempts', 429, 5), 'throttled'],
    [problem('anything-at-all', 429), 'throttled'],
    [problem(undefined, 429), 'throttled'],
    [problem('service-unavailable', 503, 5), 'unavailable'],
    [problem(undefined, 503), 'unavailable'],
    [problem(undefined, 502), 'upstream'],
    [problem(undefined, 504), 'upstream'],
    [problem(undefined, 413), 'payload-too-large'],
    [problem('route-not-found', 404), 'route-missing'],
    [problem('method-not-allowed', 405), 'route-missing'],
    [problem('not-authenticated', 401), 'unexpected-auth'],
    [problem('unexpected-error', 500), undefined],
    [problem(undefined, 404), undefined],
    [problem('pairing-code-invalid', 401), undefined],
    [{ kind: 'network', timedOut: true }, undefined],
  ])('%j -> %s', (error, expected) => {
    expect(classifyGatewayFailure(error)).toBe(expected);
  });
});

describe('gateway failures: pairing', () => {
  it.each([
    ['too-many-attempts', 429],
    ['whatever-the-gateway-invents', 429],
    [undefined, 429],
  ])('429 (%s) is retryable and shows Retry-After', (slug, status) => {
    expect(describePairingFailure(problem(slug, status, 9))).toMatchObject({
      retryable: true,
      action: 'retry',
      retryAfterSec: 9,
    });
  });

  it.each(['service-unavailable', 'whatever-the-gateway-invents', undefined])(
    '503 (%s) is retryable and carries Retry-After',
    (slug) => {
      expect(describePairingFailure(problem(slug, 503, 4))).toMatchObject({
        type: 'service-unavailable',
        retryable: true,
        retryAfterSec: 4,
      });
    },
  );

  it('keeps the specific type of the backend 503 slugs', () => {
    expect(describePairingFailure(problem('assessment-disabled', 503, 4)).type).toBe(
      'assessment-disabled',
    );
  });

  it.each([502, 504])('%i without a problem body is retryable', (status) => {
    expect(describePairingFailure(problem(undefined, status))).toMatchObject({
      retryable: true,
      action: 'retry',
    });
  });

  it('413 without a problem body is a clear, non-retryable refusal', () => {
    expect(describePairingFailure(problem(undefined, 413))).toMatchObject({
      type: 'request-too-large',
      retryable: false,
    });
  });

  it('route-not-found says the service is not available and is not retryable', () => {
    expect(describePairingFailure(problem('route-not-found', 404))).toEqual({
      type: 'service-not-available',
      message: SERVICE_NOT_AVAILABLE_MESSAGE(),
      action: 'none',
      retryable: false,
    });
    expect(describePairingFailure(problem('method-not-allowed', 405)).type).toBe(
      'service-not-available',
    );
  });

  it.each(GATEWAY_AUTH_SLUGS)(
    '%s from the gateway is an infrastructure error, not a reason to start over',
    (slug, status) => {
      expect(describePairingFailure(problem(slug, status))).toMatchObject({
        type: 'gateway-unexpected',
        retryable: true,
        action: 'retry',
      });
    },
  );
});

describe('classifyRefreshError', () => {
  it.each([
    ['session-revoked', 'revoked'],
    ['session-expired', 'expired'],
    ['session-token-invalid', 'token-invalid'],
    ['attempt-not-active', 'attempt-not-active'],
  ])('ends the session on %s', (slug, reason) => {
    expect(classifyRefreshError(problem(slug, 401))).toEqual({ kind: 'lost', reason });
  });

  it.each([
    ['SUPERSEDED', 'superseded'],
    ['ADMIN', 'revoked-by-admin'],
    ['LOGOUT', 'revoked'],
    [undefined, 'revoked'],
  ] as const)('tells a revocation for %s apart (decision E)', (revocationReason, reason) => {
    const error = {
      kind: 'problem',
      status: 401,
      slug: 'session-revoked',
      ...(revocationReason === undefined ? {} : { revocationReason }),
    } as const;
    expect(classifyRefreshError(error)).toEqual({ kind: 'lost', reason });
  });

  it('explains a supersession and an administrative revocation in their own words', () => {
    expect(describeLostReason('superseded')).toMatch(/se vinculó de nuevo/);
    expect(describeLostReason('superseded')).toMatch(/pedí un código nuevo/);
    expect(describeLostReason('revoked-by-admin')).toMatch(/administrador del curso cerró/);
  });

  it('never ends the session on assessment-disabled (SES-012)', () => {
    expect(classifyRefreshError(problem('assessment-disabled', 503))).toEqual({ kind: 'retry' });
    expect(classifyRefreshError(problem('assessment-disabled', 404))).toEqual({ kind: 'retry' });
  });

  it('retries on rate limits honoring Retry-After', () => {
    expect(classifyRefreshError(problem('rate-limited', 429, 30))).toEqual({
      kind: 'retry',
      retryAfterSec: 30,
    });
  });

  it.each([
    [problem('too-many-attempts', 429, 30), { kind: 'retry', retryAfterSec: 30 }],
    [problem('service-unavailable', 503, 8), { kind: 'retry', retryAfterSec: 8 }],
    [problem(undefined, 503, 8), { kind: 'retry', retryAfterSec: 8 }],
    [problem(undefined, 502), { kind: 'retry' }],
    [problem(undefined, 504), { kind: 'retry' }],
    [problem(undefined, 413), { kind: 'retry' }],
    [problem('unexpected-error', 500), { kind: 'retry' }],
  ])('retries a gateway answer: %j', (error, expected) => {
    expect(classifyRefreshError(error)).toEqual(expected);
  });

  it.each(GATEWAY_AUTH_SLUGS)(
    'never ends the session on %s from the gateway (anonymous route)',
    (slug, status) => {
      expect(classifyRefreshError(problem(slug, status))).toEqual({ kind: 'retry' });
    },
  );

  it('reports a missing route as service not available, without ending the session', () => {
    expect(classifyRefreshError(problem('route-not-found', 404))).toEqual({
      kind: 'service-not-available',
    });
    expect(classifyRefreshError(problem('method-not-allowed', 405))).toEqual({
      kind: 'service-not-available',
    });
  });

  it('treats signature-invalid as a clock problem', () => {
    expect(classifyRefreshError(problem('signature-invalid', 401))).toEqual({
      kind: 'retry-after-clock-sync',
    });
  });

  it('blocks on an unsupported app version or contract', () => {
    expect(classifyRefreshError(problem('app-version-unsupported', 426))).toEqual({
      kind: 'blocked',
    });
    expect(classifyRefreshError(problem('unsupported-contract-version', 400))).toEqual({
      kind: 'blocked',
    });
  });

  it('retries on anything it does not know instead of dropping the session', () => {
    expect(classifyRefreshError(problem('not-authenticated', 401))).toEqual({ kind: 'retry' });
    expect(classifyRefreshError(problem(undefined, 500))).toEqual({ kind: 'retry' });
    expect(classifyRefreshError({ kind: 'network', timedOut: true })).toEqual({ kind: 'retry' });
    expect(classifyRefreshError({ kind: 'invalid-response' })).toEqual({ kind: 'retry' });
  });
});

describe('student texts', () => {
  it('always tells a lost session where to go next and that the workspace is intact', () => {
    for (const reason of ['revoked', 'expired', 'token-invalid'] as const) {
      expect(describeLostReason(reason)).toMatch(/[Aa]brí la página del desafío/);
      expect(describeLostReason(reason)).toMatch(/espacio de trabajo local está intacto/);
    }
    expect(describeLostReason('attempt-not-active')).toMatch(/página del desafío/);
  });

  it('explains every refused link', () => {
    for (const reason of [
      'too-long',
      'not-a-pairing-link',
      'session-active',
      'busy',
      'blocked',
      'pairing-pending',
    ] as const) {
      expect(describeLinkRejection(reason).length).toBeGreaterThan(20);
    }
  });

  it('tells the student to finish or cancel the current pairing first', () => {
    expect(describeLinkRejection('pairing-pending')).toMatch(/terminá o cancelá la actual/i);
  });
});
