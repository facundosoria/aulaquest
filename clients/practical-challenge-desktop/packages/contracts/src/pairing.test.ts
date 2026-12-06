import { describe, expect, it } from 'vitest';
import { fixtures } from '../../../mock-server/fixtures';
import {
  authorIdentityOf,
  PAIRING_CODE_ALPHABET,
  buildLaunchUri,
  consentSchema,
  devicePublicKeySchema,
  exchangePath,
  exchangeRequestSchema,
  exchangeResponseSchema,
  launchSchemeFor,
  logoutPath,
  logoutSigningText,
  normalizePairingCode,
  pairingCodeResponseSchema,
  parseLaunchUri,
  refreshPath,
  sessionHeartbeatPath,
  sessionReadyPath,
  sessionLifecycleStatusPath,
  refreshRequestSchema,
  refreshResponseSchema,
  refreshSigningText,
  VM_LAUNCH_SCHEME,
} from './pairing';
import {
  exchangeRequestFromWire,
  exchangeRequestToWire,
  exchangeResponseFromWire,
  pairingCodeResponseFromWire,
  refreshRequestFromWire,
  refreshResponseFromWire,
} from './wire';

describe('exchange request schema (shared fixtures)', () => {
  it.each(fixtures.exchangeRequest.cases)(
    '$file -> client schema valid: $clientSchemaValid',
    (c) => {
      const body = fixtures.exchangeRequest.bodies[c.file];
      expect(exchangeRequestSchema.safeParse(exchangeRequestFromWire(body)).success).toBe(
        c.clientSchemaValid,
      );
    },
  );

  it('keeps the wire field names of CON-205 and maps them to camelCase', () => {
    const parsed = exchangeRequestSchema.parse(
      exchangeRequestFromWire(fixtures.exchangeRequest.valid),
    );
    expect(Object.keys(parsed).sort()).toEqual([
      'appVersion',
      'code',
      'consent',
      'devicePublicKey',
      'installId',
      'os',
    ]);
    expect(Object.keys(parsed.consent).sort()).toEqual(['acceptedAt', 'textHash', 'version']);
    // The body that travels is snake_case (org wire convention).
    const wire = exchangeRequestToWire(parsed);
    expect(Object.keys(wire).sort()).toEqual([
      'app_version',
      'code',
      'consent',
      'device_public_key',
      'install_id',
      'os',
    ]);
  });
});

/**
 * Corte D remainder: the negative cases of the SPKI device key on the wire (CON-205). The contract
 * form is the canonical Ed25519 SPKI-DER in padded base64; every other shape is refused. These are
 * test-only and proposed (not an approved shared fixture): they pin the contract the desktop sends.
 */
describe('device public key schema negative cases (CON-205)', () => {
  it('accepts the canonical SPKI-DER form (44 bytes, 60 base64 chars, one pad)', () => {
    const spki = fixtures.refreshSigningVector.devicePublicKey;
    expect(spki).toMatch(/^MCowBQYDK2VwAyEA[A-Za-z0-9+/]{43}=$/);
    expect(devicePublicKeySchema.safeParse(spki).success).toBe(true);
  });

  it('requires the Ed25519 SPKI-DER algorithm prefix, not merely a 44-byte Base64 value', () => {
    const prefix = Uint8Array.from([
      0x30, 0x59, 0x30, 0x13, 0x06, 0x07, 0x2b, 0x65, 0x70, 0x03, 0x21, 0x00,
    ]);
    const der = new Uint8Array(prefix.length + 32);
    der.set(prefix);
    der.fill(7, prefix.length);
    const base64Alphabet = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/';
    let wrongPrefix = '';
    for (let index = 0; index < der.length; index += 3) {
      const first = der[index] ?? 0;
      const second = der[index + 1];
      const third = der[index + 2];
      wrongPrefix = `${wrongPrefix}${base64Alphabet[first >> 2] ?? ''}`;
      wrongPrefix = `${wrongPrefix}${base64Alphabet[((first & 0x03) << 4) | ((second ?? 0) >> 4)] ?? ''}`;
      wrongPrefix = `${wrongPrefix}${second === undefined ? '=' : (base64Alphabet[((second & 0x0f) << 2) | ((third ?? 0) >> 6)] ?? '')}`;
      wrongPrefix = `${wrongPrefix}${third === undefined ? '=' : (base64Alphabet[third & 0x3f] ?? '')}`;
    }
    expect(wrongPrefix).toMatch(/^[A-Za-z0-9+/]{59}=$/);
    expect(devicePublicKeySchema.safeParse(wrongPrefix).success).toBe(false);
  });

  it.each([
    // base64 of 32 bytes: the legacy raw form, refused on the wire by the new contract.
    [
      'raw 32-byte form when the new contract expects SPKI',
      'BwcHBwcHBwcHBwcHBwcHBwcHBwcHBwcHBwcHBwcHBwc=',
    ],
    ['invalid Base64', 'not base64!!'],
    // SPKI prefix + 16 bytes: 28 bytes, a truncated DER.
    ['truncated DER', 'MCowBQYDK2VwAyEABwcHBwcHBwcHBwcHBwcHBw=='],
    // SPKI prefix + 33 bytes: 45 bytes, extra bytes after the raw key.
    ['extra bytes after the DER', 'MCowBQYDK2VwAyEABwcHBwcHBwcHBwcHBwcHBwcHBwcHBwcHBwcHBwcHBwcH'],
    // An EC P-256 SPKI: the same base64 shape but another algorithm and length.
    [
      'another algorithm (EC P-256 SPKI)',
      'MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAHBwcHBwcHBwcHBwcHBwcHBwcHBwcHBwcHBwcHBwcHBwcHBwcHBwcHBwcHBwcHBwcHBwcHBwcHBwcHBwcHBwcH',
    ],
    ['empty string', ''],
  ])('rejects %s', (_name, key) => {
    expect(devicePublicKeySchema.safeParse(key).success).toBe(false);
  });
});

describe('exchange response schema (shared fixtures)', () => {
  it('accepts the body of the backend', () => {
    const parsed = exchangeResponseSchema.parse(
      exchangeResponseFromWire(fixtures.exchangeResponse.valid),
    );
    expect(parsed.limits.maxEventsPerBatch).toBe(500);
    expect(parsed.repo.branch).toBe('main');
    expect(parsed.sessionToken).toBe('a.b.c');
    expect(parsed.aiPolicy).toBe('SOCRATIC_TUTOR');
  });

  it('accepts an exchange response with ai_policy NONE', () => {
    const parsed = exchangeResponseSchema.parse(
      exchangeResponseFromWire(fixtures.exchangeResponse.noneAiPolicy),
    );
    expect(parsed.aiPolicy).toBe('NONE');
  });

  it('keeps the stack untouched for the preparation unit to validate', () => {
    const parsed = exchangeResponseSchema.parse(
      exchangeResponseFromWire(fixtures.exchangeResponse.valid),
    );
    expect(parsed.stack).toMatchObject({
      schemaVersion: 1,
      toolchains: [{ alias: 'maven', limits: { memoryMb: 1536, timeoutSec: 600 } }],
      network: { egress: 'ALLOWLIST', hosts: [] },
    });
  });

  it('keeps the stack exactly as delivered (snake_case, unknown keys, absent keys) as stackWire', () => {
    const delivered = (fixtures.exchangeResponse.valid as { stack: Record<string, unknown> }).stack;
    const body = {
      ...(fixtures.exchangeResponse.valid as Record<string, unknown>),
      stack: { ...delivered, x_future_field: { b: 1, a: [true] } },
    };
    const parsed = exchangeResponseSchema.parse(exchangeResponseFromWire(body));
    expect(parsed.stackWire).toEqual({ ...delivered, x_future_field: { b: 1, a: [true] } });
    // The parsed model is lossy by design: it has no way to hash the delivered object.
    expect(parsed.stack).not.toHaveProperty('x_future_field');
    expect(parsed.stackWire).not.toHaveProperty('services');
    expect(parsed.stackWire).toHaveProperty('schema_version', 1);
  });

  it('accepts the attempt id when the backend delivers it and does not require it', () => {
    const base = fixtures.exchangeResponse.valid as Record<string, unknown>;
    expect(exchangeResponseSchema.parse(exchangeResponseFromWire(base)).attemptId).toBeUndefined();
    const withAttempt = exchangeResponseSchema.parse(
      exchangeResponseFromWire({ ...base, attempt_id: 'att-42' }),
    );
    expect(withAttempt.attemptId).toBe('att-42');
    expect(
      exchangeResponseSchema.safeParse(exchangeResponseFromWire({ ...base, attempt_id: '' }))
        .success,
    ).toBe(false);
  });

  it('accepts the attempt deadline when the backend delivers it and does not require it', () => {
    const base = fixtures.exchangeResponse.valid as Record<string, unknown>;
    const parse = (extra: Record<string, unknown>) =>
      exchangeResponseSchema.safeParse(exchangeResponseFromWire({ ...base, ...extra }));
    const absent = exchangeResponseSchema.parse(exchangeResponseFromWire(base));
    expect(absent.attemptDeadline).toBeUndefined();
    const present = parse({ attempt_deadline: '2026-10-03T14:00:00Z' });
    expect(present.success && present.data.attemptDeadline).toBe('2026-10-03T14:00:00Z');
    // The token expiry is a different instant and stays untouched.
    expect(present.success && present.data.expiresAt).toBe(absent.expiresAt);
    // Pending activation sends null: there is no academic deadline yet, and that is valid.
    const pending = parse({ attempt_deadline: null });
    expect(pending.success && pending.data.attemptDeadline).toBeUndefined();
  });

  it.each([
    ['empty', ''],
    ['not an instant', 'tomorrow'],
    ['a date without time', '2026-10-03'],
    ['a number', 1_790_000_000],
  ])('rejects an attempt deadline that is %s', (_name, value) => {
    const base = fixtures.exchangeResponse.valid as Record<string, unknown>;
    expect(
      exchangeResponseSchema.safeParse(
        exchangeResponseFromWire({ ...base, attempt_deadline: value }),
      ).success,
    ).toBe(false);
  });

  it.each([
    ['missing token', fixtures.exchangeResponse.missingToken],
    ['malformed key id', fixtures.exchangeResponse.badKeyId],
  ])('rejects %s', (_name, body) => {
    expect(exchangeResponseSchema.safeParse(exchangeResponseFromWire(body)).success).toBe(false);
  });
});

describe('refresh schemas (shared fixtures)', () => {
  it('accepts a well formed request and response', () => {
    expect(
      refreshRequestSchema.safeParse(refreshRequestFromWire(fixtures.refreshRequest.valid)).success,
    ).toBe(true);
    const response = refreshResponseSchema.parse(
      refreshResponseFromWire(fixtures.refreshResponse.valid),
    );
    expect(response.sessionToken).toBe('a.b.c');
  });

  it.each([
    ['signature that is not base64 of 64 bytes', fixtures.refreshRequest.badSignature],
    ['signedAt that is not an instant', fixtures.refreshRequest.badSignedAt],
  ])('rejects a request with a %s', (_name, body) => {
    expect(refreshRequestSchema.safeParse(refreshRequestFromWire(body)).success).toBe(false);
  });

  it('builds the exact text the backend verifies', () => {
    const v = fixtures.refreshSigningVector;
    expect(refreshSigningText(v.sessionId, v.signedAt)).toBe(v.signingText);
    expect(v.signingText.startsWith('tpi-assessment-refresh\n')).toBe(true);
  });
});

describe('pairing code response', () => {
  it('matches CON-205 and carries a launch link for the same code', () => {
    const parsed = pairingCodeResponseSchema.parse(
      pairingCodeResponseFromWire(fixtures.pairingCodeResponse.valid),
    );
    expect(parsed.launchUri).toBe(buildLaunchUri(parsed.code));
    expect(parseLaunchUri(parsed.launchUri)).toEqual({ ok: true, value: { code: parsed.code } });
  });

  it('uses an alphabet without look-alike symbols', () => {
    for (const forbidden of ['0', '1', 'I', 'O']) {
      expect(PAIRING_CODE_ALPHABET).not.toContain(forbidden);
    }
    expect(PAIRING_CODE_ALPHABET).toHaveLength(32);
  });
});

describe('consent schema', () => {
  const valid = {
    version: '2026-1',
    acceptedAt: '2026-10-03T11:59:00Z',
    textHash: 'a'.repeat(64),
  };

  it('accepts a complete consent', () => {
    expect(consentSchema.safeParse(valid).success).toBe(true);
  });

  it.each([
    { ...valid, textHash: 'A'.repeat(64) },
    { ...valid, textHash: 'abc' },
    { ...valid, version: '' },
    { ...valid, acceptedAt: 'today' },
  ])('rejects %j', (body) => {
    expect(consentSchema.safeParse(body).success).toBe(false);
  });
});

describe('launch URI parser (shared fixtures)', () => {
  it.each(fixtures.launchUris.valid)('accepts $uri', ({ uri, code }) => {
    expect(parseLaunchUri(uri)).toEqual({ ok: true, value: { code } });
  });

  it.each(fixtures.launchUris.invalid)('rejects ($why) %j', ({ uri }) => {
    expect(parseLaunchUri(uri).ok).toBe(false);
  });

  it('never echoes the input in the error', () => {
    const result = parseLaunchUri('tpi-assessment://pair?code=SECRET-CODE&x=1');
    expect(result).toEqual({ ok: false, error: { reason: 'not-a-pairing-link' } });
  });

  it('refuses oversized input without scanning it', () => {
    const result = parseLaunchUri(`tpi-assessment://pair?code=${'A'.repeat(10_000)}`);
    expect(result).toEqual({ ok: false, error: { reason: 'too-long' } });
  });
});

describe('typed pairing code', () => {
  it.each([
    ['7KQ2-M9XP', '7KQ2-M9XP'],
    ['7kq2-m9xp', '7KQ2-M9XP'],
    ['7KQ2M9XP', '7KQ2-M9XP'],
    ['  7KQ2 M9XP \t', '7KQ2-M9XP'],
    ['7K-Q2-M9-XP', '7KQ2-M9XP'],
  ])('normalizes %j to the canonical code', (typed, code) => {
    expect(normalizePairingCode(typed)).toBe(code);
    expect(parseLaunchUri(buildLaunchUri(code))).toEqual({ ok: true, value: { code } });
  });

  it.each([
    ['too short', '7KQ2-M9X'],
    ['too long', '7KQ2-M9XPQ'],
    ['look-alike symbols', '7KQ0-M9XO'],
    ['punctuation', '7KQ2/M9XP'],
    ['an injected link', '7KQ2&x=1'],
    ['empty', ''],
    ['oversized', 'A'.repeat(1000)],
  ])('refuses %s', (_why, typed) => {
    expect(normalizePairingCode(typed)).toBeUndefined();
  });
});

describe('routes', () => {
  it('builds the CON-200 public routes', () => {
    expect(exchangePath()).toBe('/api/practical-challenge/public/assessment/sessions');
    expect(refreshPath('abc')).toBe(
      '/api/practical-challenge/public/assessment/sessions/abc/token/refresh',
    );
    expect(logoutPath('abc')).toBe(
      '/api/practical-challenge/public/assessment/sessions/abc/logout',
    );
    expect(sessionHeartbeatPath('abc')).toBe(
      '/api/practical-challenge/assessment/sessions/abc/heartbeat',
    );
    expect(sessionLifecycleStatusPath('abc')).toBe(
      '/api/practical-challenge/assessment/sessions/abc/status',
    );
    expect(sessionReadyPath('abc')).toBe('/api/practical-challenge/assessment/sessions/abc/ready');
    expect(sessionReadyPath('../x')).not.toContain('/../');
  });

  it('encodes ids so a hostile id cannot add path segments', () => {
    expect(refreshPath('../x')).not.toContain('/../');
  });
});

describe('authorIdentityOf', () => {
  it('returns the identity when login and email are valid', () => {
    const identity = authorIdentityOf({ authorLogin: 'user-1', authorEmail: 'a@b.co' });
    expect(identity).toEqual({ login: 'user-1', email: 'a@b.co' });
  });

  it('trims whitespace from login and email', () => {
    const identity = authorIdentityOf({ authorLogin: '  user-1  ', authorEmail: '  a@b.co  ' });
    expect(identity).toEqual({ login: 'user-1', email: 'a@b.co' });
  });

  it('returns undefined when login is missing', () => {
    expect(authorIdentityOf({ authorEmail: 'a@b.co' })).toBeUndefined();
  });

  it('returns undefined when email is missing', () => {
    expect(authorIdentityOf({ authorLogin: 'user-1' })).toBeUndefined();
  });

  it('returns undefined when login is empty after trim', () => {
    expect(authorIdentityOf({ authorLogin: '   ', authorEmail: 'a@b.co' })).toBeUndefined();
  });

  it('returns undefined when email is empty after trim', () => {
    expect(authorIdentityOf({ authorLogin: 'user-1', authorEmail: '   ' })).toBeUndefined();
  });

  it('returns undefined when login has invalid characters', () => {
    expect(authorIdentityOf({ authorLogin: 'user@name', authorEmail: 'a@b.co' })).toBeUndefined();
  });

  it('returns undefined when login is too long', () => {
    const longLogin = 'a'.repeat(40);
    expect(authorIdentityOf({ authorLogin: longLogin, authorEmail: 'a@b.co' })).toBeUndefined();
  });

  it('returns undefined when email has spaces', () => {
    expect(authorIdentityOf({ authorLogin: 'user-1', authorEmail: 'a b@c.co' })).toBeUndefined();
  });

  it('returns undefined when email has angle brackets', () => {
    expect(authorIdentityOf({ authorLogin: 'user-1', authorEmail: '<a@b.co>' })).toBeUndefined();
  });

  it('returns undefined when email has no dot after @', () => {
    expect(authorIdentityOf({ authorLogin: 'user-1', authorEmail: 'a@bco' })).toBeUndefined();
  });

  it('accepts login with interior hyphen', () => {
    const identity = authorIdentityOf({ authorLogin: 'user-name', authorEmail: 'a@b.co' });
    expect(identity).toEqual({ login: 'user-name', email: 'a@b.co' });
  });

  it('accepts login with digits', () => {
    const identity = authorIdentityOf({ authorLogin: 'user123', authorEmail: 'a@b.co' });
    expect(identity).toEqual({ login: 'user123', email: 'a@b.co' });
  });

  it('accepts login at max length (39 chars)', () => {
    const login = 'a' + 'b'.repeat(37) + 'c';
    expect(login).toHaveLength(39);
    const identity = authorIdentityOf({ authorLogin: login, authorEmail: 'a@b.co' });
    expect(identity).toEqual({ login, email: 'a@b.co' });
  });
});

describe('logoutSigningText', () => {
  it('builds the exact text the backend verifies', () => {
    expect(logoutSigningText('sess-1', '2024-01-01T00:00:00Z')).toBe(
      'tpi-assessment-logout\nsess-1\n2024-01-01T00:00:00Z',
    );
  });

  it('starts with the logout prefix', () => {
    expect(logoutSigningText('abc', '2024-01-01').startsWith('tpi-assessment-logout\n')).toBe(true);
  });

  it('contains the sessionId and signedAt', () => {
    const text = logoutSigningText('my-session', '2024-06-15T10:30:00Z');
    expect(text).toContain('my-session');
    expect(text).toContain('2024-06-15T10:30:00Z');
  });
});

describe('exchange response ide_tutorial (the guided IDE tutorial)', () => {
  const base = fixtures.exchangeResponse.valid as Record<string, unknown>;
  const parse = (extra: Record<string, unknown>) =>
    exchangeResponseSchema.parse(exchangeResponseFromWire({ ...base, ...extra }));

  it('is absent on a normal exchange (no tutorial)', () => {
    expect(parse({}).ideTutorial).toBeUndefined();
  });
  it('reads ide_tutorial true and keeps the exercise kind untouched', () => {
    const parsed = parse({ ide_tutorial: true });
    expect(parsed.ideTutorial).toBe(true);
    expect(parsed.exerciseKind).toBeUndefined();
    expect(parse({ ide_tutorial: true, exercise_kind: 'WORKSPACE' }).exerciseKind).toBe(
      'WORKSPACE',
    );
  });
  it('drops a malformed value instead of failing the pairing (no tutorial)', () => {
    expect(parse({ ide_tutorial: 'yes' }).ideTutorial).toBeUndefined();
    expect(parse({ ide_tutorial: 1 }).ideTutorial).toBeUndefined();
  });
});

describe('exchange response exercise kind (SQL answered in Git)', () => {
  const base = fixtures.exchangeResponse.valid as Record<string, unknown>;
  const parse = (extra: Record<string, unknown>) =>
    exchangeResponseSchema.safeParse(exchangeResponseFromWire({ ...base, ...extra }));

  it('reads an exchange without exercise_kind as a workspace attempt', () => {
    const parsed = exchangeResponseSchema.parse(exchangeResponseFromWire(base));
    expect(parsed.exerciseKind).toBeUndefined();
    expect(parsed.answerPath).toBeUndefined();
  });
  it('reads an SQL exchange with its answer path', () => {
    const result = parse({ exercise_kind: 'SQL', answer_path: 'queries/solution.sql' });
    expect(result.success && result.data.exerciseKind).toBe('SQL');
    expect(result.success && result.data.answerPath).toBe('queries/solution.sql');
  });
  it('refuses an SQL exchange without an answer path', () => {
    expect(parse({ exercise_kind: 'SQL' }).success).toBe(false);
  });
  it('refuses an answer path on a workspace exchange', () => {
    expect(parse({ exercise_kind: 'WORKSPACE', answer_path: 'solution.sql' }).success).toBe(false);
    expect(parse({ answer_path: 'solution.sql' }).success).toBe(false);
  });
  it('fails closed on a kind this app does not know', () => {
    expect(parse({ exercise_kind: 'NOTEBOOK' }).success).toBe(false);
  });
  it.each([
    '../solution.sql',
    '/solution.sql',
    'a/../solution.sql',
    'solution.txt',
    'a b.sql',
    '.sql',
    './a.sql',
  ])('refuses the answer path %s', (answerPath) => {
    expect(parse({ exercise_kind: 'SQL', answer_path: answerPath }).success).toBe(false);
  });
});

describe('the microVM launch scheme', () => {
  it('has its own scheme so both apps can be installed on one machine', () => {
    expect(launchSchemeFor('docker')).toBe('tpi-assessment');
    expect(launchSchemeFor('vm')).toBe('tpi-assessment-vm');
  });
  it('builds and parses a link of the microVM scheme', () => {
    const uri = buildLaunchUri('7KQ2-M9XP', VM_LAUNCH_SCHEME);
    expect(uri).toBe('tpi-assessment-vm://pair?code=7KQ2-M9XP');
    expect(parseLaunchUri(uri)).toEqual({ ok: true, value: { code: '7KQ2-M9XP' } });
  });
  it('still builds the container link by default', () => {
    expect(buildLaunchUri('7KQ2-M9XP')).toBe('tpi-assessment://pair?code=7KQ2-M9XP');
  });
  it('refuses any other scheme that merely starts like ours', () => {
    expect(parseLaunchUri('tpi-assessment-evil://pair?code=7KQ2-M9XP').ok).toBe(false);
    expect(parseLaunchUri('tpi-assessment-vm2://pair?code=7KQ2-M9XP').ok).toBe(false);
  });
});
