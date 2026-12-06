/**
 * The REAL client (core use cases + fetch adapter + Ed25519 key) against the gateway failure modes
 * of the mock, over localhost. Timers run on a fake clock; the HTTP I/O is real.
 */
import { afterEach, describe, expect, it, vi } from 'vitest';
import { DEFAULT_ATTEMPT_ID } from '../src/server';
import { PRIVATE_SESSIONS, http, mockState, only, startWorld, stopAllMocks } from './support';

afterEach(stopAllMocks);

const MIN = 60_000;
const WAIT = { timeout: 10_000 };

async function setup(options: Parameters<typeof startWorld>[0] = {}, timeoutMs?: number) {
  const world = await startWorld(options);
  const client = world.client(timeoutMs === undefined ? {} : { timeoutMs });
  const mode = (body: unknown) => http(world.mock, 'POST', '/__mock/mode', { body });
  const link = () => world.mock.issuePairingCode(DEFAULT_ATTEMPT_ID).launchUri;
  const pair = async () => {
    expect(client.session.flow.begin(link()).ok).toBe(true);
    const outcome = await client.session.flow.accept();
    expect(outcome.ok).toBe(true);
  };
  const refreshCalls = () =>
    world.mock.requests().filter((r) => r.path.endsWith('/token/refresh')).length;
  return { ...world, ...client, mode, link, pair, refreshCalls };
}

describe('exchange behind a failing gateway', () => {
  it('429 too-many-attempts: tells the student how long to wait, then the same code works', async () => {
    const t = await setup();
    t.session.flow.begin(t.link());
    await t.mode({ mode: 'gateway-429', retryAfterSec: 4, times: 1 });

    const refused = await t.session.flow.accept();
    expect(refused).toMatchObject({
      ok: false,
      failure: { type: 'rate-limited', retryable: true, retryAfterSec: 4 },
    });
    expect(t.session.state.get()).toMatchObject({ kind: 'pairing', phase: 'retry' });
    expect(t.storage.snapshot().token).toBeUndefined();

    expect((await t.session.flow.accept()).ok).toBe(true);
    expect(t.session.state.get()).toMatchObject({ kind: 'active' });
  });

  it('503 service-unavailable: retryable with Retry-After, and the code survives', async () => {
    const t = await setup();
    t.session.flow.begin(t.link());
    await t.mode({ mode: 'gateway-503', retryAfterSec: 2, times: 2 });

    for (let i = 0; i < 2; i++) {
      expect(await t.session.flow.accept()).toMatchObject({
        ok: false,
        failure: { type: 'service-unavailable', retryable: true, retryAfterSec: 2 },
      });
    }
    expect((await t.session.flow.accept()).ok).toBe(true);
  });

  it('404 route-not-found: "service not available", not retryable', async () => {
    const t = await setup();
    t.session.flow.begin(t.link());
    await t.mode({ mode: 'gateway-404' });

    const outcome = await t.session.flow.accept();

    expect(outcome).toMatchObject({
      ok: false,
      failure: { type: 'service-not-available', retryable: false },
    });
    expect(outcome.ok ? '' : outcome.failure.message).toMatch(/no está disponible/i);
    expect(t.session.state.get()).toMatchObject({ kind: 'unpaired' });
  });

  it('413 with an HTML body does not crash the client', async () => {
    const t = await setup();
    t.session.flow.begin(t.link());
    await t.mode({ mode: 'nginx-413' });

    expect(await t.session.flow.accept()).toMatchObject({
      ok: false,
      failure: { type: 'request-too-large', retryable: false },
    });
  });

  it('502 with an HTML body is retryable', async () => {
    const t = await setup();
    t.session.flow.begin(t.link());
    await t.mode({ mode: 'gateway-502-html', times: 1 });

    expect(await t.session.flow.accept()).toMatchObject({
      ok: false,
      failure: { type: 'service-unavailable', retryable: true },
    });
    expect((await t.session.flow.accept()).ok).toBe(true);
  });

  it('a held request times out in the client, and the unspent code works afterwards', async () => {
    const t = await setup({}, 150);
    t.session.flow.begin(t.link());
    await t.mode({ mode: 'gateway-timeout', holdMs: 3_000, times: 1 });

    expect(await t.session.flow.accept()).toMatchObject({
      ok: false,
      failure: { type: 'timeout', retryable: true },
    });
    expect((await t.session.flow.accept()).ok).toBe(true);
  });
});

describe('renewal behind a failing gateway', () => {
  it('503 with Retry-After: waits at least that long, then renews', async () => {
    const t = await setup();
    await t.pair();
    const token = t.storage.snapshot().token;
    await t.mode({ mode: 'gateway-503', retryAfterSec: 3, times: 1 });

    const outcome = await t.session.keeper.refreshNow();

    // Random is 0 in these tests: exactly the Retry-After, no jitter on top.
    expect(outcome).toEqual({ kind: 'retry-scheduled', delayMs: 3_000 });
    expect(t.storage.snapshot().token).toBe(token);
    expect(t.session.state.get()).toMatchObject({ kind: 'active', renewal: 'retrying' });
    expect(t.refreshCalls()).toBe(1);

    // One millisecond early: nothing is sent.
    t.time.advance(2_999);
    await new Promise((resolve) => setTimeout(resolve, 100));
    expect(t.refreshCalls()).toBe(1);

    t.time.advance(1);
    await vi.waitFor(() => {
      expect(t.storage.snapshot().token).not.toBe(token);
    }, WAIT);
    expect(t.refreshCalls()).toBe(2);
    expect(t.session.state.get()).toMatchObject({ kind: 'active', renewal: 'ok' });
  });

  it('429 too-many-attempts: honors Retry-After and keeps the token', async () => {
    const t = await setup();
    await t.pair();
    const token = t.storage.snapshot().token;
    await t.mode({ mode: 'gateway-429', retryAfterSec: 7, times: 1 });

    expect(await t.session.keeper.refreshNow()).toEqual({
      kind: 'retry-scheduled',
      delayMs: 7_000,
    });
    expect(t.storage.snapshot().token).toBe(token);

    t.time.advance(7_000);
    await vi.waitFor(() => {
      expect(t.session.state.get()).toMatchObject({ kind: 'active', renewal: 'ok' });
    }, WAIT);
  });

  it('404 route-not-found does not wipe the token: service not available, probed slowly', async () => {
    const t = await setup();
    await t.pair();
    const before = t.storage.snapshot();
    await t.mode({ mode: 'gateway-404' });

    const outcome = await t.session.keeper.refreshNow();

    expect(outcome).toEqual({ kind: 'service-not-available', delayMs: 5 * MIN });
    expect(t.storage.snapshot()).toEqual(before);
    expect(t.session.state.get()).toMatchObject({ kind: 'active', renewal: 'retrying' });
    expect(t.warnings.join(' ')).toMatch(/not available/i);
    // The server still considers the session alive.
    expect(only((await mockState(t.mock)).sessions).state).toBe('ACTIVE');

    // The route comes back: the slow probe renews using the token it kept.
    await t.mode({ mode: 'normal' });
    t.time.advance(5 * MIN);
    await vi.waitFor(() => {
      expect(t.storage.snapshot().token).not.toBe(before.token);
    }, WAIT);
    expect(t.session.state.get()).toMatchObject({ kind: 'active', renewal: 'ok' });
  });

  it.each(['nginx-413', 'gateway-502-html'] as const)(
    '%s with an HTML body does not crash and does not end the session',
    async (gatewayMode) => {
      const t = await setup();
      await t.pair();
      const before = t.storage.snapshot();
      await t.mode({ mode: gatewayMode, times: 1 });

      const outcome = await t.session.keeper.refreshNow();

      expect(outcome.kind).toBe('retry-scheduled');
      expect(t.storage.snapshot()).toEqual(before);
      expect(t.session.state.get()).toMatchObject({ kind: 'active', renewal: 'retrying' });
    },
  );

  it('a held request times out, the token is kept and the next attempt renews', async () => {
    const t = await setup({}, 150);
    await t.pair();
    const token = t.storage.snapshot().token;
    await t.mode({ mode: 'gateway-timeout', holdMs: 3_000, times: 1 });

    expect((await t.session.keeper.refreshNow()).kind).toBe('retry-scheduled');
    expect(t.storage.snapshot().token).toBe(token);

    t.time.advance(1_000);
    await vi.waitFor(() => {
      expect(t.session.state.get()).toMatchObject({ kind: 'active', renewal: 'ok' });
    }, WAIT);
  });

  it('the old token still works on the backend after a gateway failure (nothing was spent)', async () => {
    const t = await setup();
    await t.pair();
    const token = t.storage.snapshot().token ?? '';
    const { sessionId } = only((await mockState(t.mock)).sessions);
    await t.mode({ mode: 'gateway-503', times: 1 });
    await t.session.keeper.refreshNow();

    const ping = await http(t.mock, 'GET', `${PRIVATE_SESSIONS}/${sessionId}/dev/ping`, {
      headers: { Authorization: `Bearer ${token}` },
    });
    expect(ping.status).toBe(200);
  });
});
