import { buildLaunchUri } from '@tpi/contracts';
import { afterEach, describe, expect, it } from 'vitest';
import { messageIn, setMessageLocale } from './messages';
import { maskPairingCode } from './pairing-flow';
import {
  bareStatus,
  createFakeCrypto,
  exchangeResponse,
  networkDown,
  problem,
  success,
} from './testing/fakes';
import { CODE, LINK, createHarness } from './testing/harness';

afterEach(() => {
  setMessageLocale('es');
});

describe('PairingFlow: link and consent', () => {
  it('parses the link and waits for the consent without calling the backend', () => {
    const h = createHarness();
    const result = h.session.flow.begin(LINK);
    expect(result.ok).toBe(true);
    expect(h.session.state.get()).toEqual({
      kind: 'pairing',
      phase: 'consent',
      codeHint: '7K••-••XP',
    });
    expect(h.api.exchangeCalls).toHaveLength(0);
  });

  it('shows the versioned consent text', async () => {
    const h = createHarness();
    h.session.flow.begin(LINK);
    await expect(h.session.flow.consent()).resolves.toMatchObject({ version: '2026-1' });
  });

  it.each([
    'https://example.com',
    'tpi-assessment://pair?code=7KQ2-M9XP&next=calc.exe',
    'tpi-assessment://login?code=7KQ2-M9XP',
    '',
  ])('ignores the link %j and stays where it was', (uri) => {
    const h = createHarness();
    expect(h.session.flow.begin(uri).ok).toBe(false);
    expect(h.session.state.get()).toEqual({ kind: 'unpaired' });
  });

  it('DSK-004 decline: ends the flow and attempts no exchange', async () => {
    const h = createHarness();
    h.session.flow.begin(LINK);
    h.session.flow.decline();
    expect(h.session.state.get()).toEqual({ kind: 'unpaired' });
    expect(h.api.exchangeCalls).toHaveLength(0);
    expect(h.storage.writes).toEqual([]);
    // The code was forgotten: accepting afterwards sends nothing either.
    const outcome = await h.session.flow.accept();
    expect(outcome).toMatchObject({ ok: false, failure: { type: 'no-pending-pairing' } });
    expect(h.api.exchangeCalls).toHaveLength(0);
  });

  it('refuses a new link while a session is active', async () => {
    const h = createHarness();
    await h.pair();
    expect(h.session.flow.begin(LINK)).toEqual({ ok: false, error: 'session-active' });
    expect(h.session.state.get().kind).toBe('active');
  });

  it('refuses a new link while the exchange is in flight', async () => {
    const h = createHarness();
    let release: () => void = () => undefined;
    h.api.onExchange(
      () =>
        new Promise((resolve) => {
          release = () => {
            resolve(success(exchangeResponse()));
          };
        }),
    );
    h.session.flow.begin(LINK);
    const pending = h.session.flow.accept();
    await h.flush();
    expect(h.session.flow.begin(LINK)).toEqual({ ok: false, error: 'busy' });
    release();
    await pending;
  });
});

const OTHER_LINK = buildLaunchUri('ABCD-EFGH');

describe('PairingFlow: a typed code (SWF-003)', () => {
  it('takes the code the student typed down the same path as a link', async () => {
    const h = createHarness();
    expect(h.session.flow.beginWithCode(' 7kq2 m9xp ')).toEqual({ ok: true, value: undefined });
    expect(h.session.state.get()).toEqual({
      kind: 'pairing',
      phase: 'consent',
      codeHint: '7K••-••XP',
    });
    await h.session.flow.accept();
    expect(h.api.exchangeCalls[0]?.code).toBe(CODE);
  });

  it('refuses a code that is not 8 symbols of the alphabet and stays where it was', () => {
    const h = createHarness();
    expect(h.session.flow.beginWithCode('7KQ0-M9XO')).toEqual({ ok: false, error: 'invalid-code' });
    expect(h.session.state.get()).toEqual({ kind: 'unpaired' });
  });

  it('keeps the guards of a link: no code replaces an active session', async () => {
    const h = createHarness();
    await h.pair();
    expect(h.session.flow.beginWithCode(CODE)).toEqual({ ok: false, error: 'session-active' });
  });
});

describe('maskPairingCode', () => {
  it('keeps the first and last two characters and the dash', () => {
    expect(maskPairingCode('7KQ2-M9XP')).toBe('7K••-••XP');
    expect(maskPairingCode('ABCD-EFGH')).toBe('AB••-••GH');
  });

  it('masks everything but the ends of an unexpected shape, never throwing', () => {
    expect(maskPairingCode('ABCDEF')).toBe('AB••EF');
    expect(maskPairingCode('AB')).toBe('••');
    expect(maskPairingCode('')).toBe('');
  });
});

describe('PairingFlow: a second link while one is pending', () => {
  it('does not replace the code waiting for consent and tells the student why', async () => {
    const h = createHarness();
    h.session.flow.begin(LINK);

    expect(h.session.flow.begin(OTHER_LINK)).toEqual({ ok: false, error: 'pairing-pending' });
    expect(h.session.state.get()).toEqual({
      kind: 'pairing',
      phase: 'consent',
      codeHint: '7K••-••XP',
    });
    h.api.onExchange(success(exchangeResponse()));
    await h.session.flow.accept();
    expect(h.api.exchangeCalls.map((c) => c.code)).toEqual([CODE]);
  });

  it('does not replace the code of a retryable failure either', async () => {
    const h = createHarness();
    h.api.onExchange(networkDown, success(exchangeResponse()));
    h.session.flow.begin(LINK);
    await h.session.flow.accept();

    expect(h.session.flow.begin(OTHER_LINK)).toEqual({ ok: false, error: 'pairing-pending' });
    expect(h.session.state.get()).toMatchObject({ phase: 'retry', codeHint: '7K••-••XP' });
    await h.session.flow.accept();
    expect(h.api.exchangeCalls.map((c) => c.code)).toEqual([CODE, CODE]);
  });

  it('accepts a new link once the pending pairing was declined', () => {
    const h = createHarness();
    h.session.flow.begin(LINK);
    h.session.flow.decline();
    expect(h.session.flow.begin(OTHER_LINK).ok).toBe(true);
    expect(h.session.state.get()).toMatchObject({ codeHint: 'AB••-••GH' });
  });

  it('keeps the hint while exchanging, and never exposes the whole code in any state', async () => {
    const h = createHarness();
    let release: () => void = () => undefined;
    h.api.onExchange(
      () =>
        new Promise((resolve) => {
          release = () => {
            resolve(success(exchangeResponse()));
          };
        }),
    );
    h.session.flow.begin(LINK);
    const pending = h.session.flow.accept();
    await h.flush();
    expect(h.session.state.get()).toMatchObject({ phase: 'exchanging', codeHint: '7K••-••XP' });
    expect(JSON.stringify(h.session.state.get())).not.toContain(CODE);
    release();
    await pending;
  });
});

describe('PairingFlow: exchange', () => {
  it('DSK-003 pairing: sends the CON-205 body and stores the session securely', async () => {
    const h = createHarness();
    const outcome = await h.pair();

    expect(outcome.ok).toBe(true);
    expect(h.api.exchangeCalls).toEqual([
      {
        code: CODE,
        devicePublicKey: 'public-key-1',
        installId: 'install-1',
        consent: {
          version: '2026-1',
          acceptedAt: '2026-10-03T12:00:00.000Z',
          textHash: 'c'.repeat(64),
        },
        appVersion: '1.0.0',
        os: 'Test OS',
      },
    ]);
    expect(h.storage.snapshot()).toMatchObject({
      token: 'token-1',
      deviceKey: { publicKey: 'public-key-1', privateKey: 'private-key-1' },
      installId: 'install-1',
      session: {
        sessionId: '5b7c2e0a-1f3d-4a6b-8c9d-0e1f2a3b4c5d',
        aiPolicy: 'SOCRATIC_TUTOR',
        // What the student accepted is kept with the session: later features that need a newer text
        // (the preview window events) read it to know whether they may report.
        consentVersion: '2026-1',
      },
    });
    expect(h.session.state.get()).toEqual({
      kind: 'active',
      sessionId: '5b7c2e0a-1f3d-4a6b-8c9d-0e1f2a3b4c5d',
      expiresAt: '2026-10-03T12:30:00.000Z',
      renewal: 'ok',
      branch: 'main',
    });
  });

  it('keeps the token out of the stored session record and out of the outcome', async () => {
    const h = createHarness();
    const outcome = await h.pair();
    expect(JSON.stringify(h.storage.snapshot().session)).not.toContain('token-1');
    expect(JSON.stringify(outcome)).not.toContain('token-1');
  });

  it('carries the delivered author identity into the stored session', async () => {
    const h = createHarness();
    await h.pair(
      exchangeResponse({
        repo: {
          url: 'https://api.example.org/repo.git',
          branch: 'main',
          authorLogin: 'student-gh',
          authorEmail: 's@example.com',
        },
      }),
    );
    expect(h.storage.snapshot().session?.repo).toMatchObject({
      authorLogin: 'student-gh',
      authorEmail: 's@example.com',
    });
  });

  it('warns but keeps the session when the pairing delivers no author identity', async () => {
    const h = createHarness();
    const outcome = await h.pair();
    expect(outcome.ok).toBe(true);
    expect(h.warnings.join('\n')).toContain('author identity');
  });

  it('stores the stack exactly as delivered next to the parsed one (DSK-016)', async () => {
    const delivered = { schema_version: 1, x_future: { b: 2, a: 1 }, network: { egress: 'NONE' } };
    const h = createHarness();
    await h.pair(exchangeResponse({ stackWire: delivered }));
    expect(h.storage.snapshot().session?.stackWire).toEqual(delivered);
    expect(h.storage.snapshot().session?.stack).toBeDefined();
  });

  it('keeps the attempt id and the attempt deadline apart from the token expiry', async () => {
    const h = createHarness();
    const outcome = await h.pair(
      exchangeResponse({ attemptId: 'att-42', attemptDeadline: '2026-10-03T14:00:00.000Z' }),
    );
    expect(outcome.ok && outcome.session).toMatchObject({
      attemptId: 'att-42',
      attemptDeadline: '2026-10-03T14:00:00.000Z',
      expiresAt: '2026-10-03T12:30:00.000Z',
    });
    expect(h.storage.snapshot().session).toMatchObject({
      attemptId: 'att-42',
      attemptDeadline: '2026-10-03T14:00:00.000Z',
    });
    // The session view counts down the TOKEN, never the attempt deadline.
    expect(h.session.state.get()).toMatchObject({ expiresAt: '2026-10-03T12:30:00.000Z' });
  });

  it('pairs without the attempt fields while the backend does not deliver them', async () => {
    const h = createHarness();
    await h.pair();
    const stored = h.storage.snapshot().session;
    expect(stored).not.toHaveProperty('attemptId');
    expect(stored).not.toHaveProperty('attemptDeadline');
  });

  it('sends only the public key to the backend', async () => {
    const h = createHarness();
    await h.pair();
    expect(JSON.stringify(h.api.exchangeCalls)).not.toContain('private-key');
  });

  it('starts renewing the token once the session is stored', async () => {
    const h = createHarness();
    await h.pair();
    // 30 min token: renewal at 75% of the lifetime.
    expect(h.time.pendingDelays()).toEqual([22.5 * 60_000]);
  });

  it('DSK-003 stable install id: the same id and a new key across logout and re-pairing', async () => {
    const h = createHarness();
    await h.pair();
    await h.session.logout.run();
    await h.pair();

    const [first, second] = h.api.exchangeCalls;
    expect(second?.installId).toBe(first?.installId);
    expect(second?.devicePublicKey).not.toBe(first?.devicePublicKey);
    expect(h.storage.snapshot().installId).toBe('install-1');
  });

  it('generates the install id only once, at first run', async () => {
    const h = createHarness();
    await h.pair();
    await h.session.logout.run();
    await h.pair();
    expect(h.storage.writes.filter((w) => w === 'setInstallId')).toHaveLength(1);
  });

  it('DSK-003 expired code: tells the student to request a new one and forgets the code', async () => {
    const h = createHarness();
    h.api.onExchange(problem('pairing-code-invalid', 401));
    h.session.flow.begin(LINK);
    const outcome = await h.session.flow.accept();

    expect(outcome).toMatchObject({
      ok: false,
      failure: { type: 'pairing-code-invalid', action: 'request-new-code' },
    });
    expect(outcome.ok ? '' : outcome.failure.message).toMatch(/pedí un código nuevo/i);
    expect(h.session.state.get()).toMatchObject({
      kind: 'unpaired',
      failure: { type: 'pairing-code-invalid' },
    });
    // A single-use code is not retried behind the student's back.
    await h.session.flow.accept();
    expect(h.api.exchangeCalls).toHaveLength(1);
    expect(h.storage.snapshot().token).toBeUndefined();
    expect(h.storage.snapshot().deviceKey).toBeUndefined();
  });

  it('keeps the code on a rate limit so the student can retry once Retry-After passed', async () => {
    const h = createHarness();
    h.api.onExchange(
      problem('rate-limited', 429, { retryAfterSec: 12 }),
      success(exchangeResponse()),
    );
    h.session.flow.begin(LINK);

    const first = await h.session.flow.accept();
    expect(first).toMatchObject({
      ok: false,
      failure: { type: 'rate-limited', retryAfterSec: 12 },
    });
    expect(h.session.state.get()).toMatchObject({ kind: 'pairing', phase: 'retry' });

    const second = await h.session.flow.accept();
    expect(second.ok).toBe(true);
    expect(h.api.exchangeCalls.map((c) => c.code)).toEqual([CODE, CODE]);
  });

  it.each([
    [
      '429 too-many-attempts',
      problem('too-many-attempts', 429, { retryAfterSec: 6 }),
      'rate-limited',
    ],
    [
      '503 service-unavailable',
      problem('service-unavailable', 503, { retryAfterSec: 6 }),
      'service-unavailable',
    ],
    ['502 html', bareStatus(502, { retryAfterSec: 6 }), 'service-unavailable'],
    ['504 html', bareStatus(504, { retryAfterSec: 6 }), 'service-unavailable'],
    ['401 not-authenticated', problem('not-authenticated', 401), 'gateway-unexpected'],
    ['403 access-denied', problem('access-denied', 403), 'gateway-unexpected'],
  ])('%s from the gateway keeps the code and lets the student retry', async (_n, reply, type) => {
    const h = createHarness();
    h.api.onExchange(reply, success(exchangeResponse()));
    h.session.flow.begin(LINK);

    const first = await h.session.flow.accept();
    expect(first).toMatchObject({ ok: false, failure: { type, retryable: true, action: 'retry' } });
    expect(h.session.state.get()).toMatchObject({ kind: 'pairing', phase: 'retry' });
    expect(h.storage.snapshot().token).toBeUndefined();

    expect((await h.session.flow.accept()).ok).toBe(true);
    expect(h.api.exchangeCalls.map((c) => c.code)).toEqual([CODE, CODE]);
  });

  it('route-not-found: service not available, not retryable, nothing stored', async () => {
    const h = createHarness();
    h.api.onExchange(problem('route-not-found', 404));
    h.session.flow.begin(LINK);
    const outcome = await h.session.flow.accept();
    expect(outcome).toMatchObject({
      ok: false,
      failure: { type: 'service-not-available', retryable: false },
    });
    expect(h.session.state.get()).toMatchObject({ kind: 'unpaired' });
    expect(h.storage.snapshot().token).toBeUndefined();
  });

  it('a 413 without a problem body is reported without crashing', async () => {
    const h = createHarness();
    h.api.onExchange(bareStatus(413));
    h.session.flow.begin(LINK);
    const outcome = await h.session.flow.accept();
    expect(outcome).toMatchObject({
      ok: false,
      failure: { type: 'request-too-large', retryable: false },
    });
  });

  it('keeps the code when the network is down', async () => {
    const h = createHarness();
    h.api.onExchange(networkDown);
    h.session.flow.begin(LINK);
    const outcome = await h.session.flow.accept();
    expect(outcome).toMatchObject({ ok: false, failure: { type: 'network', retryable: true } });
    expect(h.session.state.get()).toMatchObject({ kind: 'pairing', phase: 'retry' });
  });

  it('blocks the app when the backend refuses its version (DSK-010)', async () => {
    const h = createHarness();
    h.api.onExchange(problem('app-version-unsupported', 426));
    h.session.flow.begin(LINK);
    await h.session.flow.accept();
    expect(h.session.state.get()).toEqual({ kind: 'blocked', appVersion: '1.0.0' });
    expect(h.session.flow.begin(LINK)).toEqual({ ok: false, error: 'blocked' });
  });

  it('stamps the consent with the server time learned from a refused attempt', async () => {
    const h = createHarness();
    const serverAhead = h.time.clock.nowMs() + 10 * 60_000; // the PC clock is 10 minutes behind
    h.api.onExchange(
      problem('consent-required', 422, { serverDateMs: serverAhead }),
      success(exchangeResponse()),
    );
    h.session.flow.begin(LINK);
    await h.session.flow.accept();
    await h.session.flow.accept();

    const [first, second] = h.api.exchangeCalls;
    const firstAt = Date.parse(first?.consent.acceptedAt ?? '');
    const secondAt = Date.parse(second?.consent.acceptedAt ?? '');
    expect(secondAt - firstAt).toBeGreaterThanOrEqual(10 * 60_000);
  });

  it('does not take the server time from a gateway or proxy error', async () => {
    const h = createHarness();
    const bogus = h.time.clock.nowMs() + 10 * 60_000;
    h.api.onExchange(problem('service-unavailable', 503, { serverDateMs: bogus }));
    h.session.flow.begin(LINK);
    await h.session.flow.accept();
    expect(h.session.serverClock.skewMs()).toBe(0);
  });

  it('does not start a session when it cannot be stored, and closes the one the server opened', async () => {
    const h = createHarness();
    await h.storage.setInstallId('install-existing');
    h.storage.failWrites = true;
    h.api.onExchange(success(exchangeResponse()));
    h.api.onLogout(success(null));
    h.session.flow.begin(LINK);
    const outcome = await h.session.flow.accept();
    await h.flush();

    expect(outcome).toMatchObject({ ok: false, failure: { type: 'storage-unavailable' } });
    expect(h.session.state.get()).toMatchObject({ kind: 'unpaired' });
    expect(h.storage.snapshot().token).toBeUndefined();
    expect(h.time.pendingDelays()).toEqual([]);
    expect(h.api.logoutCalls[0]?.sessionId).toBe('5b7c2e0a-1f3d-4a6b-8c9d-0e1f2a3b4c5d');
    expect(h.api.logoutCalls[0]?.request.signature).toContain('tpi-assessment-logout');
  });

  it('a key generation that throws ends in a failure the student can retry, never stuck exchanging', async () => {
    let broken = true;
    const real = createFakeCrypto();
    const h = createHarness({
      crypto: {
        ...real,
        generateKeyPair: () => {
          if (broken) {
            throw new Error('entropy source unavailable');
          }
          return real.generateKeyPair();
        },
      },
    });
    h.api.onExchange(success(exchangeResponse()));
    h.session.flow.begin(LINK);

    const outcome = await h.session.flow.accept();

    expect(outcome).toMatchObject({
      ok: false,
      failure: { type: 'unexpected', retryable: true },
    });
    expect(outcome.ok ? '' : outcome.failure.message).toMatch(/reiniciá la app/i);
    expect(h.session.state.get()).toMatchObject({ kind: 'pairing', phase: 'retry' });
    // The banner on screen follows a change of language.
    setMessageLocale('en');
    expect(outcome.ok ? '' : outcome.failure.message).toBe(
      messageIn('en', 'pairingFlow.la-app-no-pudo-crear'),
    );
    setMessageLocale('es');
    expect(h.api.exchangeCalls).toHaveLength(0);

    broken = false;
    expect((await h.session.flow.accept()).ok).toBe(true);
    expect(h.api.exchangeCalls.map((c) => c.code)).toEqual([CODE]);
  });

  it('an exchange that throws ends in a failure and leaves the flow usable for a new link', async () => {
    const h = createHarness();
    h.api.onExchange(() => Promise.reject(new Error('adapter bug')));
    h.session.flow.begin(LINK);

    const outcome = await h.session.flow.accept();

    expect(outcome).toMatchObject({
      ok: false,
      failure: { type: 'unexpected', action: 'request-new-code', retryable: false },
    });
    expect(outcome.ok ? '' : outcome.failure.message).toMatch(/puede que el código/i);
    setMessageLocale('pt');
    const state = h.session.state.get();
    expect(state.kind === 'unpaired' ? state.failure?.message : '').toBe(
      messageIn('pt', 'pairingFlow.algo-salio-mal-al-conectar'),
    );
    setMessageLocale('es');
    expect(h.session.state.get()).toMatchObject({
      kind: 'unpaired',
      failure: { type: 'unexpected' },
    });
    expect(h.warnings.length).toBeGreaterThan(0);
    expect(JSON.stringify(h.warnings)).not.toContain(CODE);

    h.api.onExchange(success(exchangeResponse()));
    expect(h.session.flow.begin(LINK).ok).toBe(true);
    expect((await h.session.flow.accept()).ok).toBe(true);
  });

  it('refuses to accept when there is no pending link', async () => {
    const h = createHarness();
    await expect(h.session.flow.accept()).resolves.toMatchObject({
      ok: false,
      failure: { type: 'no-pending-pairing' },
    });
    expect(h.api.exchangeCalls).toHaveLength(0);
  });

  it('reports a consent or storage read failure without calling the backend', async () => {
    const h = createHarness({
      consentText: { current: () => Promise.reject(new Error('missing file')) },
    });
    h.session.flow.begin(LINK);
    const outcome = await h.session.flow.accept();
    expect(outcome).toMatchObject({ ok: false, failure: { type: 'storage-unavailable' } });
    expect(h.api.exchangeCalls).toHaveLength(0);
  });
});
