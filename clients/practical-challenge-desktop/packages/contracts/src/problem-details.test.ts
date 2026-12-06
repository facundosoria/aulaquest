import { describe, expect, it } from 'vitest';
import {
  ERROR_TYPE_PREFIX,
  IMPLEMENTATION_ERROR_SLUGS,
  KNOWN_ERROR_SLUGS,
  errorSlug,
  isKnownErrorSlug,
  isUnauthenticatedSlug,
  problemSlugOf,
  revocationReasonOf,
} from './problem-details';

describe('errorSlug', () => {
  it('extracts the slug from a CON-600 type', () => {
    expect(errorSlug('https://tpi.utn.frc/errors/session-revoked')).toBe('session-revoked');
  });

  it('tolerates unknown slugs', () => {
    const slug = errorSlug(`${ERROR_TYPE_PREFIX}brand-new-error`);
    expect(slug).toBe('brand-new-error');
    expect(isKnownErrorSlug(slug ?? '')).toBe(false);
  });

  it.each([
    '',
    'about:blank',
    'https://other.example/errors/session-revoked',
    ERROR_TYPE_PREFIX,
    `${ERROR_TYPE_PREFIX}Bad_Slug`,
    `${ERROR_TYPE_PREFIX}a/b`,
  ])('returns undefined for %j', (type) => {
    expect(errorSlug(type)).toBeUndefined();
  });

  it('recognises every CON-600 slug as known', () => {
    for (const slug of KNOWN_ERROR_SLUGS) {
      expect(isKnownErrorSlug(slug)).toBe(true);
      expect(errorSlug(`${ERROR_TYPE_PREFIX}${slug}`)).toBe(slug);
    }
  });

  it('lists the slugs the ingestion boundary really emits (the de facto contract)', () => {
    for (const slug of [
      'malformed',
      'chain-break',
      'idempotency-conflict',
      'event-id-conflict',
      'batch-too-large',
      'session-not-active',
    ]) {
      expect(isKnownErrorSlug(slug)).toBe(true);
    }
    // CON-600 named these, but the backend answers `malformed` (bad batch or bad hash) and
    // `chain-break` (replays); they are tolerated as unknown slugs, never classified with them.
    expect(isKnownErrorSlug('batch-malformed')).toBe(false);
    expect(isKnownErrorSlug('batch-replay')).toBe(false);
  });
});

describe('problemSlugOf', () => {
  it('reads the slug of a problem+json body of the session API', () => {
    expect(problemSlugOf({ type: `${ERROR_TYPE_PREFIX}rate-limited`, status: 429 })).toBe(
      'rate-limited',
    );
  });

  it.each([null, 'text', 42, {}, { type: 7 }, { type: 'about:blank' }])(
    'returns undefined for %j',
    (body) => {
      expect(problemSlugOf(body)).toBeUndefined();
    },
  );

  it('knows the slugs PR #77 emits beyond the CON-600 table', () => {
    for (const slug of IMPLEMENTATION_ERROR_SLUGS) {
      expect(errorSlug(`${ERROR_TYPE_PREFIX}${slug}`)).toBe(slug);
      expect(isKnownErrorSlug(slug)).toBe(false);
    }
  });
});

describe('isUnauthenticatedSlug', () => {
  it('treats the micro and gateway slugs as the same condition', () => {
    expect(isUnauthenticatedSlug('unauthenticated')).toBe(true);
    expect(isUnauthenticatedSlug('not-authenticated')).toBe(true);
    expect(isUnauthenticatedSlug('session-revoked')).toBe(false);
  });
});

describe('revocationReasonOf (CON-600, contracts 1.2-draft)', () => {
  it.each(['SUPERSEDED', 'LOGOUT', 'ADMIN', 'TECHNICAL_ABORT'])('reads %s', (reason) => {
    expect(revocationReasonOf({ type: 'x', revocation_reason: reason })).toBe(reason);
  });

  it.each([
    ['an older backend without the member', { type: 'x' }],
    ['an unknown value', { revocation_reason: 'STOLEN' }],
    ['another casing', { revocationReason: 'SUPERSEDED' }],
    ['not an object', 'SUPERSEDED'],
    ['null', null],
  ])('ignores %s', (_why, body) => {
    expect(revocationReasonOf(body)).toBeUndefined();
  });
});
