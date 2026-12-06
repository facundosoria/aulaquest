import { refreshSigningText } from '@tpi/contracts';
import { describe, expect, it } from 'vitest';
import type { SessionTokenAccessor } from './ports/repository-provisioner';
import { SessionEndedError, SessionTokenUnavailableError } from './errors';
import {
  bareStatus,
  exchangeResponse,
  networkDown,
  problem,
  storedSession,
  success,
} from './testing/fakes';
import { createHarness } from './testing/harness';

const SESSION_ID = '5b7c2e0a-1f3d-4a6b-8c9d-0e1f2a3b4c5d';
const MIN = 60_000;

const renewed = (token: string, expiresAt: string) => success({ sessionToken: token, expiresAt });

describe('SessionTokenKeeper: scheduling', () => {
  it('renews at 75% of the lifetime of a 30 minute token', async () => {
    const h = createHarness();
    h.api.onRefresh(renewed('token-2', '2026-10-03T12:52:30.000Z'));
    await h.pair();

    h.time.advance(22.5 * MIN - 1);
    expect(h.api.refreshCalls).toHaveLength(0);
    h.time.advance(1);
    await h.flush();
    expect(h.api.refreshCalls).toHaveLength(1);
  });

  it('renews 5 minutes before expiry when that is earlier than 75%', async () => {
    const h = createHarness();
    await h.pair(exchangeResponse({ expiresAt: '2026-10-03T12:10:00.000Z' })); // 10 minutes
    expect(h.time.pendingDelays()).toEqual([5 * MIN]);
  });

  it('renews immediately when the token is about to expire', async () => {
    const h = createHarness();
    await h.pair(exchangeResponse({ expiresAt: '2026-10-03T12:02:00.000Z' }));
    expect(h.time.pendingDelays()).toEqual([0]);
  });

  it('schedules the next renewal after each success', async () => {
    const h = createHarness();
    h.api.onRefresh(renewed('token-2', '2026-10-03T12:52:30.000Z'));
    await h.pair();
    h.time.advance(22.5 * MIN);
    await h.flush();
    // 22.5 min in, the new token has 30 min of life: next renewal in 22.5 min again.
    expect(h.time.pendingDelays()).toEqual([22.5 * MIN]);
  });

  it('does not spin when the server cannot extend the token (attempt about to end)', async () => {
    const h = createHarness({ minRenewalIntervalMs: 30_000 });
    // The capped expiry never moves: 12:02 both times.
    h.api.onRefresh(renewed('token-2', '2026-10-03T12:02:00.000Z'));
    await h.pair(exchangeResponse({ expiresAt: '2026-10-03T12:02:00.000Z' }));
    h.time.advance(0);
    await h.flush();
    expect(h.api.refreshCalls).toHaveLength(1);
    expect(h.time.pendingDelays()[0]).toBeGreaterThanOrEqual(30_000);
  });

  it('clamps the floor to half of the remaining life: a 30 s token is renewed before it expires', async () => {
    const h = createHarness({ minRenewalIntervalMs: 30_000 });
    const now = h.time.clock.nowMs();
    const expiresAt = new Date(now + 30_000).toISOString();
    h.api.onRefresh(renewed('token-2', expiresAt));
    await h.pair(exchangeResponse({ expiresAt }));
    h.time.advance(0);
    await h.flush();

    expect(h.api.refreshCalls).toHaveLength(1);
    // Half of the 30 s of life, not the 30 s floor that would fire exactly when the token expires.
    expect(h.time.pendingDelays()).toEqual([15_000]);
  });

  it('renews a short token at most once per floor interval, even if every renewal extends it', async () => {
    const h = createHarness({ minRenewalIntervalMs: 30_000 });
    // 60 s tokens: the lead time of 5 minutes is already past, so the rule alone says "now".
    h.api.onRefresh(renewed('token-2', '2026-10-03T12:01:00.000Z'));
    await h.pair(exchangeResponse({ expiresAt: '2026-10-03T12:01:00.000Z' }));
    h.time.advance(0);
    await h.flush();
    expect(h.api.refreshCalls).toHaveLength(1);
    expect(h.time.pendingDelays()[0]).toBeGreaterThanOrEqual(30_000);
    h.time.advance(29_999);
    await h.flush();
    expect(h.api.refreshCalls).toHaveLength(1);
  });

  it('is not moved by a jump of the PC wall clock', async () => {
    const h = createHarness();
    h.api.onRefresh(renewed('token-2', '2026-10-03T12:52:30.000Z'));
    await h.pair();
    h.time.advance(10 * MIN);
    h.time.jumpWallClock(60 * MIN);
    h.time.advance(12.5 * MIN - 1);
    expect(h.api.refreshCalls).toHaveLength(0);
    h.time.advance(1);
    await h.flush();
    expect(h.api.refreshCalls).toHaveLength(1);
  });
});

describe('SessionTokenKeeper: a renewal', () => {
  it('signs the exact CON-205/SES-006 text with the device key and sends the current token', async () => {
    const h = createHarness();
    h.api.onRefresh(renewed('token-2', '2026-10-03T12:52:30.000Z'));
    await h.pair();
    h.time.advance(22.5 * MIN);
    await h.flush();

    const [call] = h.api.refreshCalls;
    expect(call?.credentials).toEqual({ sessionId: SESSION_ID, token: 'token-1' });
    expect(call?.request.signedAt).toBe('2026-10-03T12:22:30.000Z');
    expect(call?.request.signature).toBe(
      `signature(private-key-1)[${refreshSigningText(SESSION_ID, '2026-10-03T12:22:30.000Z')}]`,
    );
  });

  it('stores the new token and expiry and publishes it in the state', async () => {
    const h = createHarness();
    h.api.onRefresh(renewed('token-2', '2026-10-03T12:52:30.000Z'));
    await h.pair();
    h.time.advance(22.5 * MIN);
    await h.flush();

    expect(h.storage.snapshot().token).toBe('token-2');
    expect(h.storage.snapshot().session?.expiresAt).toBe('2026-10-03T12:52:30.000Z');
    expect(h.session.state.get()).toMatchObject({
      kind: 'active',
      expiresAt: '2026-10-03T12:52:30.000Z',
      renewal: 'ok',
    });
  });

  it('signs strictly later each time, even within the same millisecond', async () => {
    const h = createHarness();
    h.api.onRefresh(renewed('token-2', '2026-10-03T12:52:30.000Z'));
    await h.pair();
    await h.session.keeper.refreshNow();
    h.api.onRefresh(renewed('token-3', '2026-10-03T12:52:31.000Z'));
    await h.session.keeper.refreshNow();
    const [first, second] = h.api.refreshCalls.map((c) => Date.parse(c.request.signedAt));
    expect(second).toBeGreaterThan(first ?? Number.POSITIVE_INFINITY);
  });

  it('does not carry the "strictly later" floor over to the next session', async () => {
    const h = createHarness();
    h.api.onRefresh(renewed('token-2', '2026-10-03T12:52:30.000Z'));
    h.api.onLogout(success(null));
    await h.pair();
    await h.session.keeper.refreshNow();
    await h.session.logout.run();
    await h.pair();
    await h.session.keeper.refreshNow();
    const [first, second] = h.api.refreshCalls.map((c) => c.request.signedAt);
    // Same instant: the replay rule is per session on the server, so the new one starts empty.
    expect(second).toBe(first);
  });

  it('shares one request between concurrent renewals', async () => {
    const h = createHarness();
    h.api.onRefresh(renewed('token-2', '2026-10-03T12:52:30.000Z'));
    await h.pair();
    await Promise.all([h.session.keeper.refreshNow(), h.session.keeper.refreshNow()]);
    expect(h.api.refreshCalls).toHaveLength(1);
  });

  it('uses the server time learned from the answer, not the PC clock', async () => {
    const h = createHarness();
    const serverAhead = h.time.clock.nowMs() + 90_000; // PC is 90 s behind the server
    h.api.onExchange(success(exchangeResponse(), serverAhead));
    h.api.onRefresh(renewed('token-2', '2026-10-03T12:52:30.000Z'));
    h.session.flow.begin('tpi-assessment://pair?code=7KQ2-M9XP');
    await h.session.flow.accept();
    await h.session.keeper.refreshNow();

    const signed = Date.parse(h.api.refreshCalls[0]?.request.signedAt ?? '');
    expect(signed - h.time.clock.nowMs()).toBeGreaterThanOrEqual(90_000);
  });
});

describe('SessionTokenKeeper: temporary failures (IDE-019)', () => {
  it('keeps the token, reports retrying and backs off with jitter', async () => {
    const h = createHarness();
    h.setRandom(0.5);
    h.api.onRefresh(
      problem('unexpected-error', 500),
      renewed('token-2', '2026-10-03T12:52:30.000Z'),
    );
    await h.pair();
    const outcome = await h.session.keeper.refreshNow();

    expect(outcome).toEqual({ kind: 'retry-scheduled', delayMs: 500 });
    expect(h.storage.snapshot().token).toBe('token-1');
    expect(h.session.state.get()).toMatchObject({ kind: 'active', renewal: 'retrying' });

    h.time.advance(500);
    await h.flush();
    expect(h.storage.snapshot().token).toBe('token-2');
    expect(h.session.state.get()).toMatchObject({ kind: 'active', renewal: 'ok' });
  });

  it('grows the jitter window exponentially, capped', async () => {
    const h = createHarness({ backoff: { baseMs: 1000, capMs: 8000, maxRetryAfterMs: 60_000 } });
    h.setRandom(0.999);
    h.api.onRefresh(problem('unexpected-error', 500));
    await h.pair();
    const delays: number[] = [];
    for (let i = 0; i < 6; i++) {
      const outcome = await h.session.keeper.refreshNow();
      if (outcome.kind === 'retry-scheduled') delays.push(outcome.delayMs);
    }
    expect(delays[0]).toBeLessThan(1000);
    expect(delays[1]).toBeLessThan(2000);
    expect(delays[2]).toBeLessThan(4000);
    for (const delay of delays.slice(3)) {
      expect(delay).toBeLessThan(8000);
    }
    expect(Math.max(...delays)).toBeGreaterThan(delays[0] ?? 0);
  });

  it('honors Retry-After: waits at least that long plus jitter', async () => {
    const h = createHarness();
    h.setRandom(0);
    h.api.onRefresh(problem('rate-limited', 429, { retryAfterSec: 30 }));
    await h.pair();
    const outcome = await h.session.keeper.refreshNow();
    expect(outcome).toEqual({ kind: 'retry-scheduled', delayMs: 30_000 });
  });

  it('adds jitter on top of Retry-After', async () => {
    const h = createHarness();
    h.setRandom(0.9);
    h.api.onRefresh(problem('service-overloaded', 503, { retryAfterSec: 30 }));
    await h.pair();
    const outcome = await h.session.keeper.refreshNow();
    expect(outcome.kind).toBe('retry-scheduled');
    expect(outcome.kind === 'retry-scheduled' ? outcome.delayMs : 0).toBeGreaterThan(30_000);
  });

  it('SES-012 / DSK-006: assessment-disabled keeps the token and retries later', async () => {
    const h = createHarness();
    h.api.onRefresh(
      problem('assessment-disabled', 503),
      renewed('token-2', '2026-10-03T12:52:30.000Z'),
    );
    await h.pair();
    const outcome = await h.session.keeper.refreshNow();

    expect(outcome.kind).toBe('retry-scheduled');
    expect(h.storage.snapshot()).toMatchObject({ token: 'token-1' });
    expect(h.storage.snapshot().deviceKey).toBeDefined();
    expect(h.storage.writes).not.toContain('clearSessionToken');
    expect(h.session.state.get().kind).toBe('active');

    h.time.advance(1_000);
    await h.flush();
    expect(h.storage.snapshot().token).toBe('token-2');
  });

  it('retries a signature-invalid with the clock corrected by that very answer', async () => {
    const h = createHarness();
    const serverAhead = h.time.clock.nowMs() + 10 * MIN; // beyond the +-2 min window
    h.api.onRefresh(
      problem('signature-invalid', 401, { serverDateMs: serverAhead }),
      renewed('token-2', '2026-10-03T12:52:30.000Z'),
    );
    await h.pair();
    const first = await h.session.keeper.refreshNow();
    expect(first.kind).toBe('retry-scheduled');
    h.time.advance(1_000);
    await h.flush();

    const [bad, good] = h.api.refreshCalls.map((c) => Date.parse(c.request.signedAt));
    expect((good ?? 0) - (bad ?? 0)).toBeGreaterThanOrEqual(10 * MIN);
    expect(h.session.state.get().kind).toBe('active');
  });

  it('does not take the server time from a gateway or proxy error (the Date is not evidence)', async () => {
    const h = createHarness();
    const bogus = h.time.clock.nowMs() + 10 * MIN;
    h.api.onRefresh(
      problem('service-unavailable', 503, { serverDateMs: bogus }),
      renewed('token-2', '2026-10-03T12:52:30.000Z'),
    );
    await h.pair();
    await h.session.keeper.refreshNow();
    expect(h.session.serverClock.skewMs()).toBe(0);
  });

  it('does not take the server time from a signature-invalid with an absurd Date', async () => {
    const h = createHarness();
    const bogus = h.time.clock.nowMs() + 3 * 24 * 60 * MIN;
    h.api.onRefresh(problem('signature-invalid', 401, { serverDateMs: bogus }));
    await h.pair();
    await h.session.keeper.refreshNow();
    expect(h.session.serverClock.skewMs()).toBe(0);
  });

  it('takes the server time from a successful renewal', async () => {
    const h = createHarness();
    const ahead = h.time.clock.nowMs() + 30_000;
    h.api.onRefresh(
      success({ sessionToken: 'token-2', expiresAt: '2026-10-03T12:52:30.000Z' }, ahead),
    );
    await h.pair();
    await h.session.keeper.refreshNow();
    expect(h.session.serverClock.skewMs()).toBeGreaterThanOrEqual(30_000);
  });

  it('recovers when the PC clock is AHEAD of the server: the future signedAt is not a floor forever', async () => {
    const h = createHarness();
    const serverNow = h.time.clock.nowMs() - 60 * MIN; // the PC is one hour ahead
    // A restart: the stored session is restored and there is no server time estimate yet.
    await h.storage.setDeviceKey({ publicKey: 'p', privateKey: 'k' });
    await h.storage.setSessionToken('stored-token');
    await h.storage.setSession(storedSession({ expiresAt: '2026-10-03T12:10:00.000Z' }));
    h.api.onRefresh(
      problem('signature-invalid', 401, { serverDateMs: serverNow }),
      renewed('token-2', '2026-10-03T12:52:30.000Z'),
    );
    await h.session.restore();

    expect((await h.session.keeper.refreshNow()).kind).toBe('retry-scheduled');
    h.time.advance(1_000);
    await h.flush();

    const [bad, good] = h.api.refreshCalls.map((c) => Date.parse(c.request.signedAt));
    expect((bad ?? 0) - (good ?? 0)).toBeGreaterThan(55 * MIN);
    expect(Math.abs((good ?? 0) - serverNow - 1_000)).toBeLessThan(5_000);
    expect(h.storage.snapshot().token).toBe('token-2');
    expect(h.session.state.get()).toMatchObject({ kind: 'active', renewal: 'ok' });
  });

  it('keeps the floor while the signed time is inside the server window (lost answer, then retry)', async () => {
    const h = createHarness();
    h.api.onRefresh(networkDown, renewed('token-2', '2026-10-03T12:52:30.000Z'));
    await h.pair();
    await h.session.keeper.refreshNow();
    await h.session.keeper.refreshNow(); // same millisecond: the floor forces a later signedAt
    const [first, second] = h.api.refreshCalls.map((c) => Date.parse(c.request.signedAt));
    expect(second).toBeGreaterThan(first ?? Number.POSITIVE_INFINITY);
  });

  it('never wipes anything on an unknown answer', async () => {
    const h = createHarness();
    h.api.onRefresh(problem('not-authenticated', 401));
    await h.pair();
    await h.session.keeper.refreshNow();
    expect(h.storage.snapshot().token).toBe('token-1');
    expect(h.session.state.get().kind).toBe('active');
  });
});

describe('SessionTokenKeeper: a lost answer (network error or timeout)', () => {
  const timedOut = { ok: false, error: { kind: 'network', timedOut: true } } as const;

  it('retries quickly, with 1-5 s of jitter, while the old token is still accepted (60 s overlap)', async () => {
    const h = createHarness();
    h.setRandom(0.999);
    h.api.onRefresh(networkDown, timedOut, networkDown, networkDown);
    await h.pair();
    const delays: number[] = [];
    for (let i = 0; i < 4; i++) {
      const outcome = await h.session.keeper.refreshNow();
      if (outcome.kind === 'retry-scheduled') delays.push(outcome.delayMs);
    }
    // Three quick attempts, each in [1 s, 5 s)...
    for (const delay of delays.slice(0, 3)) {
      expect(delay).toBeGreaterThanOrEqual(1_000);
      expect(delay).toBeLessThan(5_000);
    }
    // ...then the normal capped exponential backoff takes over (first window: under 1 s).
    expect(delays[3]).toBeLessThan(1_000);
  });

  it('retry quickly with the SAME token and a strictly later signedAt, then adopts the new token', async () => {
    const h = createHarness();
    h.setRandom(0);
    h.api.onRefresh(networkDown, renewed('token-2', '2026-10-03T12:52:30.000Z'));
    await h.pair();
    const first = await h.session.keeper.refreshNow();
    expect(first).toEqual({ kind: 'retry-scheduled', delayMs: 1_000 });

    h.time.advance(1_000);
    await h.flush();

    const [lost, retry] = h.api.refreshCalls;
    expect(retry?.credentials.token).toBe('token-1'); // the answer was lost: the old token is all it has
    expect(Date.parse(retry?.request.signedAt ?? '')).toBeGreaterThan(
      Date.parse(lost?.request.signedAt ?? ''),
    );
    expect(h.storage.snapshot().token).toBe('token-2');
    expect(h.session.state.get()).toMatchObject({ kind: 'active', renewal: 'ok' });
  });

  it('starts the quick attempts over after a success', async () => {
    const h = createHarness();
    h.setRandom(0.999);
    h.api.onRefresh(
      networkDown,
      networkDown,
      networkDown,
      renewed('token-2', '2026-10-03T12:52:30.000Z'),
      networkDown,
    );
    await h.pair();
    for (let i = 0; i < 4; i++) {
      await h.session.keeper.refreshNow();
    }
    const after = await h.session.keeper.refreshNow();
    expect(after.kind === 'retry-scheduled' ? after.delayMs : 0).toBeGreaterThanOrEqual(1_000);
  });

  it('does not use the quick policy for answers that are not network errors', async () => {
    const h = createHarness();
    h.setRandom(0.999);
    h.api.onRefresh(problem('unexpected-error', 500));
    await h.pair();
    const outcome = await h.session.keeper.refreshNow();
    expect(outcome.kind === 'retry-scheduled' ? outcome.delayMs : -1).toBeLessThan(1_000);
  });
});

describe('SessionTokenKeeper: gateway failures (IDE-019)', () => {
  it.each([
    ['429 too-many-attempts', problem('too-many-attempts', 429, { retryAfterSec: 20 }), 20_000],
    ['503 service-unavailable', problem('service-unavailable', 503, { retryAfterSec: 20 }), 20_000],
    ['503 without a body', bareStatus(503, { retryAfterSec: 20 }), 20_000],
    ['502 html', bareStatus(502), 0],
    ['504 html', bareStatus(504), 0],
    ['413 html', bareStatus(413), 0],
    ['401 not-authenticated', problem('not-authenticated', 401), 0],
    ['403 access-denied', problem('access-denied', 403), 0],
    ['401 session-closed', problem('session-closed', 401), 0],
    ['401 session-superseded', problem('session-superseded', 401), 0],
    ['500 unexpected-error', problem('unexpected-error', 500), 0],
  ])('%s: keeps the token, retries and honors Retry-After', async (_name, reply, minDelayMs) => {
    const h = createHarness();
    h.setRandom(0);
    h.api.onRefresh(reply, renewed('token-2', '2026-10-03T12:52:30.000Z'));
    await h.pair();

    const outcome = await h.session.keeper.refreshNow();

    expect(outcome).toEqual({ kind: 'retry-scheduled', delayMs: minDelayMs });
    expect(h.storage.snapshot().token).toBe('token-1');
    expect(h.storage.snapshot().deviceKey).toBeDefined();
    expect(h.storage.writes).not.toContain('clearSessionToken');
    expect(h.storage.writes).not.toContain('clearDeviceKey');
    expect(h.session.state.get()).toMatchObject({ kind: 'active', renewal: 'retrying' });

    h.time.advance(minDelayMs);
    await h.flush();
    expect(h.storage.snapshot().token).toBe('token-2');
    expect(h.session.state.get()).toMatchObject({ kind: 'active', renewal: 'ok' });
  });

  it('adds jitter on top of the gateway Retry-After and caps an absurd one', async () => {
    const h = createHarness({ backoff: { baseMs: 1000, capMs: 8000, maxRetryAfterMs: 60_000 } });
    h.setRandom(0.5);
    h.api.onRefresh(problem('service-unavailable', 503, { retryAfterSec: 3600 }));
    await h.pair();
    const outcome = await h.session.keeper.refreshNow();
    // 60 s cap + half of the first window (500 ms).
    expect(outcome).toEqual({ kind: 'retry-scheduled', delayMs: 60_500 });
  });

  it('backs off exponentially while the gateway keeps answering 503', async () => {
    const h = createHarness();
    h.setRandom(0.999);
    h.api.onRefresh(problem('service-unavailable', 503));
    await h.pair();
    const delays: number[] = [];
    for (let i = 0; i < 3; i++) {
      const outcome = await h.session.keeper.refreshNow();
      if (outcome.kind === 'retry-scheduled') delays.push(outcome.delayMs);
    }
    expect(delays[0]).toBeLessThan(1000);
    expect(delays[1]).toBeGreaterThanOrEqual(1000);
    expect(delays[2]).toBeGreaterThanOrEqual(2000);
  });

  it('route-not-found: reports service not available, keeps the token and probes at the cap', async () => {
    const h = createHarness();
    h.api.onRefresh(
      problem('route-not-found', 404),
      renewed('token-2', '2026-10-03T12:52:30.000Z'),
    );
    await h.pair();

    const outcome = await h.session.keeper.refreshNow();

    expect(outcome).toEqual({ kind: 'service-not-available', delayMs: 5 * MIN });
    expect(h.warnings.join(' ')).toMatch(/not available/);
    expect(h.storage.snapshot().token).toBe('token-1');
    expect(h.storage.snapshot().deviceKey).toBeDefined();
    expect(h.storage.writes).not.toContain('clearSessionToken');
    expect(h.session.state.get()).toMatchObject({ kind: 'active', renewal: 'retrying' });
    expect(h.api.refreshCalls).toHaveLength(1);

    // No fast retry; once the route is deployed the slow probe renews.
    h.time.advance(MIN);
    await h.flush();
    expect(h.api.refreshCalls).toHaveLength(1);
    h.time.advance(4 * MIN);
    await h.flush();
    expect(h.storage.snapshot().token).toBe('token-2');
    expect(h.session.state.get()).toMatchObject({ kind: 'active', renewal: 'ok' });
  });

  it('a missing route does not count as a failure for the exponential backoff', async () => {
    const h = createHarness();
    h.setRandom(0.5);
    h.api.onRefresh(problem('route-not-found', 404), problem('unexpected-error', 500));
    await h.pair();
    await h.session.keeper.refreshNow();
    const next = await h.session.keeper.refreshNow();
    expect(next).toEqual({ kind: 'retry-scheduled', delayMs: 500 });
  });
});

describe('SessionTokenKeeper: the session ended', () => {
  it.each([
    ['session-revoked', 'revoked'],
    ['session-expired', 'expired'],
    ['session-token-invalid', 'token-invalid'],
  ] as const)(
    '%s: stops, wipes token and key, keeps the install id, state lost(%s)',
    async (slug, reason) => {
      const h = createHarness();
      h.api.onRefresh(problem(slug, 401));
      await h.pair();
      const outcome = await h.session.keeper.refreshNow();

      expect(outcome).toEqual({ kind: 'lost', reason });
      expect(h.session.state.get()).toEqual({
        kind: 'lost',
        reason,
        sessionId: SESSION_ID,
      });
      expect(h.storage.snapshot()).toEqual({
        deviceKey: undefined,
        token: undefined,
        session: undefined,
        installId: 'install-1',
      });
      // Nothing is scheduled anymore: no automatic reconnection (decision B).
      expect(h.time.pendingDelays()).toEqual([]);
    },
  );

  it('blocks and stops renewing when the app version is refused', async () => {
    const h = createHarness();
    h.api.onRefresh(problem('app-version-unsupported', 426));
    await h.pair();
    const outcome = await h.session.keeper.refreshNow();
    expect(outcome).toEqual({ kind: 'blocked' });
    expect(h.session.state.get()).toEqual({ kind: 'blocked', appVersion: '1.0.0' });
    expect(h.time.pendingDelays()).toEqual([]);
    expect(h.storage.snapshot().token).toBe('token-1');
  });

  it('ends the session when the device key is missing from storage', async () => {
    const h = createHarness();
    await h.pair();
    await h.storage.clearDeviceKey();
    const outcome = await h.session.keeper.refreshNow();
    expect(outcome).toEqual({ kind: 'lost', reason: 'token-invalid' });
    expect(h.api.refreshCalls).toHaveLength(0);
  });

  it('survives an adapter that throws instead of returning a result', async () => {
    const h = createHarness();
    h.api.onRefresh(() => Promise.reject(new Error('adapter bug')));
    await h.pair();
    const outcome = await h.session.keeper.refreshNow();
    expect(outcome.kind).toBe('retry-scheduled');
    expect(h.warnings.length).toBeGreaterThan(0);
  });
});

describe('SessionTokenKeeper: stop while a renewal is pending', () => {
  /** Makes the FIRST read of the device key wait until `release` is called. */
  function holdDeviceKey(h: ReturnType<typeof createHarness>) {
    const read = h.storage.getDeviceKey.bind(h.storage);
    let release: (key: Awaited<ReturnType<typeof read>>) => void = () => undefined;
    let held = false;
    h.storage.getDeviceKey = () => {
      if (held) {
        return read();
      }
      held = true;
      return new Promise((resolve) => {
        release = resolve;
      });
    };
    return (key: Awaited<ReturnType<typeof read>>) => {
      release(key);
    };
  }

  it('does nothing when the keeper is stopped while the device key is being read', async () => {
    const h = createHarness();
    await h.pair();
    const release = holdDeviceKey(h);
    const pending = h.session.keeper.refreshNow();
    await h.flush();

    await h.session.keeper.stop();
    // The key reads as missing (a logout wipes it): it must NOT be mistaken for a broken session.
    release(undefined);

    await expect(pending).resolves.toEqual({ kind: 'stopped' });
    expect(h.api.refreshCalls).toHaveLength(0);
    expect(h.session.state.get().kind).toBe('active');
    expect(h.storage.writes).not.toContain('clearSessionToken');
    expect(h.time.pendingDelays()).toEqual([]);
  });

  it('does not send the request when the key arrives after a stop', async () => {
    const h = createHarness();
    await h.pair();
    const release = holdDeviceKey(h);
    const pending = h.session.keeper.refreshNow();
    await h.flush();

    await h.session.keeper.stop();
    release({ publicKey: 'p', privateKey: 'k' });

    await expect(pending).resolves.toEqual({ kind: 'stopped' });
    expect(h.api.refreshCalls).toHaveLength(0);
  });

  it('a renewal in flight during logout never wipes the session paired right after', async () => {
    const h = createHarness();
    h.api.onLogout(success(null));
    await h.pair();
    const release = holdDeviceKey(h);
    const pending = h.session.keeper.refreshNow();
    await h.flush();

    await h.session.logout.run();
    await h.pair(exchangeResponse({ sessionToken: 'token-B' }));
    release(undefined); // the old renewal wakes up and finds the key of the logout missing

    await expect(pending).resolves.toEqual({ kind: 'stopped' });
    expect(h.session.state.get()).toMatchObject({ kind: 'active', renewal: 'ok' });
    expect(h.storage.snapshot().token).toBe('token-B');
    expect(h.storage.snapshot().deviceKey).toBeDefined();
    // The fixture pairing delivers no author identity, which is warned about by design; any other
    // warning here would be a regression.
    expect(h.warnings.filter((warning) => !warning.includes('author identity'))).toEqual([]);
  });
});

describe('SessionTokenKeeper: stop', () => {
  it('logout waits for a renewal that is already writing, so its token cannot reappear', async () => {
    const h = createHarness();
    h.api.onRefresh(renewed('token-2', '2026-10-03T12:52:30.000Z'));
    h.api.onLogout(success(null));
    await h.pair();

    const write = h.storage.setSessionToken.bind(h.storage);
    let finishWrite: () => void = () => undefined;
    h.storage.setSessionToken = (token) =>
      new Promise((resolve) => {
        finishWrite = () => {
          resolve(write(token));
        };
      });
    const renewal = h.session.keeper.refreshNow();
    await h.flush();

    let loggedOut = false;
    const logout = h.session.logout.run().then(() => {
      loggedOut = true;
    });
    await h.flush();
    expect(loggedOut).toBe(false); // waiting for the write that is in progress

    finishWrite();
    await logout;
    await renewal;
    expect(h.storage.snapshot().token).toBeUndefined();
    expect(h.storage.snapshot().session).toBeUndefined();
    expect(h.session.state.get()).toEqual({ kind: 'unpaired' });
  });

  it('discards a renewal that answers after it was stopped', async () => {
    const h = createHarness();
    let answer: () => void = () => undefined;
    h.api.onRefresh(
      () =>
        new Promise((resolve) => {
          answer = () => {
            resolve(renewed('token-2', '2026-10-03T12:52:30.000Z'));
          };
        }),
    );
    await h.pair();
    const pending = h.session.keeper.refreshNow();
    await h.flush();

    const held = await h.session.keeper.stop();
    expect(held).toEqual({
      sessionId: SESSION_ID,
      token: 'token-1',
      signedAtMs: Date.parse(h.api.refreshCalls[0]?.request.signedAt ?? ''),
    });
    answer();
    await expect(pending).resolves.toEqual({ kind: 'stopped' });
    expect(h.storage.snapshot().token).toBe('token-1');
    expect(h.time.pendingDelays()).toEqual([]);
  });

  it('has nothing to renew when it was never started', async () => {
    const h = createHarness();
    await expect(h.session.keeper.refreshNow()).resolves.toEqual({ kind: 'stopped' });
    await expect(h.session.keeper.stop()).resolves.toBeUndefined();
  });
});

describe('SessionTokenKeeper: restore (DSK-012)', () => {
  it('reattaches to a stored session and keeps renewing it', async () => {
    const restarted = createHarness();
    await restarted.storage.setDeviceKey({ publicKey: 'p', privateKey: 'k' });
    await restarted.storage.setSessionToken('stored-token');
    await restarted.storage.setSession(storedSession({ expiresAt: '2026-10-03T12:10:00.000Z' }));

    await expect(restarted.session.restore()).resolves.toEqual({ restored: true });
    expect(restarted.session.state.get()).toMatchObject({ kind: 'active', sessionId: SESSION_ID });
    expect(restarted.time.pendingDelays()).toEqual([5 * MIN]);
  });

  it('starts fresh when nothing is stored', async () => {
    const h = createHarness();
    await expect(h.session.restore()).resolves.toEqual({ restored: false });
    expect(h.session.state.get()).toEqual({ kind: 'unpaired' });
  });

  it('wipes half a session instead of trying to renew it', async () => {
    const h = createHarness();
    await h.storage.setSessionToken('orphan-token');
    await expect(h.session.restore()).resolves.toEqual({ restored: false });
    expect(h.storage.snapshot().token).toBeUndefined();
  });

  it('reports no session when storage cannot be read', async () => {
    const h = createHarness();
    h.storage.getSessionToken = () => Promise.reject(new Error('locked'));
    await expect(h.session.restore()).resolves.toEqual({ restored: false });
    expect(h.warnings.length).toBeGreaterThan(0);
  });
});

describe('SessionTokenKeeper: the token accessor (DSK-018, P6)', () => {
  it('hands out the current token without a renewal while it has enough validity left', async () => {
    const h = createHarness();
    await h.pair(); // token-1, 30 minutes
    const accessor: SessionTokenAccessor = h.session.keeper; // the keeper IS the port's accessor
    expect(await accessor.token(10 * MIN)).toBe('token-1');
    expect(h.api.refreshCalls).toHaveLength(0);
  });

  it('renews first when the token expires within the asked validity', async () => {
    const h = createHarness();
    h.api.onRefresh(renewed('token-2', '2026-10-03T12:55:00.000Z'));
    await h.pair(exchangeResponse({ expiresAt: '2026-10-03T12:08:00.000Z' })); // 8 minutes left

    expect(await h.session.keeper.token(10 * MIN)).toBe('token-2');
    expect(h.api.refreshCalls).toHaveLength(1);
    expect(h.api.refreshCalls[0]?.credentials.token).toBe('token-1');
  });

  it('shares the renewal with a concurrent one instead of sending two requests', async () => {
    const h = createHarness();
    h.api.onRefresh(renewed('token-2', '2026-10-03T12:55:00.000Z'));
    await h.pair(exchangeResponse({ expiresAt: '2026-10-03T12:08:00.000Z' }));

    const [a, b] = await Promise.all([
      h.session.keeper.token(10 * MIN),
      h.session.keeper.token(10 * MIN),
    ]);
    expect([a, b]).toEqual(['token-2', 'token-2']);
    expect(h.api.refreshCalls).toHaveLength(1);
  });

  it('rejects with SessionEndedError before anything was paired and after a logout', async () => {
    const h = createHarness();
    await expect(h.session.keeper.token(MIN)).rejects.toBeInstanceOf(SessionEndedError);
    await h.pair();
    await h.session.logout.run();
    await expect(h.session.keeper.token(MIN)).rejects.toBeInstanceOf(SessionEndedError);
  });

  it('rejects with SessionEndedError when the renewal ends the session', async () => {
    const h = createHarness();
    h.api.onRefresh(problem('session-revoked', 401));
    await h.pair(exchangeResponse({ expiresAt: '2026-10-03T12:05:00.000Z' }));
    await expect(h.session.keeper.token(10 * MIN)).rejects.toBeInstanceOf(SessionEndedError);
    expect(h.session.state.get().kind).toBe('lost');
  });

  it('rejects with SessionTokenUnavailableError, not SessionEndedError, when the renewal only failed for now', async () => {
    const h = createHarness();
    h.api.onRefresh(problem('service-unavailable', 503));
    await h.pair(exchangeResponse({ expiresAt: '2026-10-03T12:05:00.000Z' }));
    const rejection = h.session.keeper.token(10 * MIN);
    await expect(rejection).rejects.toBeInstanceOf(SessionTokenUnavailableError);
    // The session is still active and the token was kept.
    expect(h.session.state.get().kind).toBe('active');
  });

  it('rejects when even the renewed token cannot be valid long enough (attempt about to end)', async () => {
    const h = createHarness();
    h.api.onRefresh(renewed('token-2', '2026-10-03T12:06:00.000Z'));
    await h.pair(exchangeResponse({ expiresAt: '2026-10-03T12:05:00.000Z' }));
    await expect(h.session.keeper.token(10 * MIN)).rejects.toBeInstanceOf(
      SessionTokenUnavailableError,
    );
  });

  it('measures the validity on the server clock, not on the PC clock', async () => {
    const h = createHarness();
    await h.pair(); // 30 minutes of life
    // The server clock is anchored to the monotonic clock once a response was seen (see ServerClock).
    h.session.serverClock.observe(h.time.clock.nowMs());
    h.time.jumpWallClock(60 * MIN); // the student moves the PC clock forward an hour
    expect(await h.session.keeper.token(10 * MIN)).toBe('token-1');
    expect(h.api.refreshCalls).toHaveLength(0);
  });
});

describe('SessionTokenKeeper: ended by the repository provisioner (DSK-018, M3)', () => {
  it('moves an active session to lost, wipes it and stops renewing', async () => {
    const h = createHarness();
    await h.pair();
    await h.session.keeper.markLost('token-invalid');
    expect(h.session.state.get()).toEqual({
      kind: 'lost',
      reason: 'token-invalid',
      sessionId: SESSION_ID,
    });
    expect(h.storage.snapshot()).toMatchObject({ token: undefined, session: undefined });
    await expect(h.session.keeper.token(MIN)).rejects.toBeInstanceOf(SessionEndedError);
  });

  it('does nothing when there is no session to end', async () => {
    const h = createHarness();
    await h.session.keeper.markLost('token-invalid');
    expect(h.session.state.get().kind).toBe('unpaired');
  });
});

describe('SessionTokenKeeper: when the renewal cannot be completed', () => {
  it('keeps the token and retries when the renewal cannot be signed', async () => {
    const h = createHarness();
    await h.pair();
    h.crypto.sign = () => {
      throw new Error('the keychain is locked');
    };

    const outcome = await h.session.keeper.refreshNow();

    expect(outcome.kind).toBe('retry-scheduled');
    expect(h.storage.snapshot().token).toBe('token-1');
    expect(h.warnings.some((w) => w.includes('could not be signed'))).toBe(true);
    expect(h.api.refreshCalls).toHaveLength(0);
  });

  it('keeps the renewed token in memory when secure storage refuses to save it', async () => {
    const h = createHarness();
    h.api.onRefresh(renewed('token-2', '2026-10-03T12:52:30.000Z'));
    await h.pair();
    h.storage.failWrites = true;

    const outcome = await h.session.keeper.refreshNow();

    expect(outcome).toEqual({ kind: 'renewed', expiresAt: '2026-10-03T12:52:30.000Z' });
    expect(h.session.state.get()).toMatchObject({ kind: 'active', renewal: 'ok' });
    expect(h.warnings.some((w) => w.includes('could not be saved'))).toBe(true);
  });

  it('warns and keeps wiping when one part of the session cannot be cleared', async () => {
    const h = createHarness();
    await h.pair();
    h.storage.clearSessionToken = () => Promise.reject(new Error('the keychain is locked'));

    await h.session.keeper.markLost('revoked');

    expect(h.storage.snapshot().session).toBeUndefined();
    expect(h.storage.snapshot().deviceKey).toBeUndefined();
    expect(h.warnings.some((w) => w.includes('Could not wipe'))).toBe(true);
  });
});

describe('SessionTokenKeeper: restoring a stored session', () => {
  it('wipes a stored session whose expiry is not a date instead of reactivating it', async () => {
    const h = createHarness();
    await h.storage.setSessionToken('token-1');
    await h.storage.setSession(storedSession({ expiresAt: 'not-a-date' }));
    await h.storage.setDeviceKey({ publicKey: 'p', privateKey: 'k' });

    const result = await h.session.restore();

    expect(result).toEqual({ restored: false });
    expect(h.storage.snapshot().token).toBeUndefined();
    expect(h.storage.snapshot().session).toBeUndefined();
    expect(h.time.pendingDelays()).toEqual([]);
  });
});
