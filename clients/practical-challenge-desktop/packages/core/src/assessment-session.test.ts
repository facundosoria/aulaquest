import { describe, expect, it } from 'vitest';
import { exchangeResponse, networkDown, storedSession, success } from './testing/fakes';
import { createHarness, LINK } from './testing/harness';

const SESSION_ID = '5b7c2e0a-1f3d-4a6b-8c9d-0e1f2a3b4c5d';

describe('createAssessmentSession (assembly)', () => {
  it('exposes the state machine, the server clock, the pairing flow, the keeper and logout', () => {
    const h = createHarness();
    expect(h.session.state.get()).toEqual({ kind: 'unpaired' });
    expect(typeof h.session.flow.begin).toBe('function');
    expect(typeof h.session.serverClock.nowMs).toBe('function');
    expect(typeof h.session.keeper.start).toBe('function');
    expect(typeof h.session.logout.run).toBe('function');
  });

  it('shares ONE state machine across the flow, the keeper and logout', async () => {
    const h = createHarness();
    h.api.onExchange(success(exchangeResponse()));
    h.session.flow.begin(LINK);
    expect(h.session.state.get()).toMatchObject({ kind: 'pairing', phase: 'consent' });
    const outcome = await h.session.flow.accept();
    expect(outcome.ok).toBe(true);
    expect(h.session.state.get()).toMatchObject({ kind: 'active', sessionId: SESSION_ID });
  });

  it('completes the pairing happy path and persists the session with its device key', async () => {
    const h = createHarness();
    const outcome = await h.pair();
    expect(outcome.ok).toBe(true);
    expect(h.storage.snapshot()).toMatchObject({
      token: 'token-1',
      installId: 'install-1',
      deviceKey: { publicKey: 'public-key-1', privateKey: 'private-key-1' },
    });
    expect(h.storage.snapshot().session?.sessionId).toBe(SESSION_ID);
    expect(h.session.state.get()).toMatchObject({ kind: 'active', renewal: 'ok' });
  });

  it('reports an unavailable API as a retryable pairing failure and stores nothing', async () => {
    const h = createHarness();
    h.api.onExchange(networkDown);
    h.session.flow.begin(LINK);
    const outcome = await h.session.flow.accept();
    expect(outcome.ok).toBe(false);
    if (!outcome.ok) {
      expect(outcome.failure.retryable).toBe(true);
      expect(outcome.failure.action).toBe('retry');
    }
    expect(h.session.state.get()).toMatchObject({ kind: 'pairing', phase: 'retry' });
    expect(h.storage.snapshot().token).toBeUndefined();
    expect(h.storage.snapshot().session).toBeUndefined();
    expect(h.storage.snapshot().deviceKey).toBeUndefined();
  });

  it('the keeper renews the session on schedule and stores the new token', async () => {
    const h = createHarness();
    h.api.onRefresh(success({ sessionToken: 'token-2', expiresAt: '2026-10-03T12:52:30.000Z' }));
    await h.pair();
    expect(h.api.refreshCalls).toHaveLength(0);
    h.time.advance(22.5 * 60_000);
    await h.flush();
    expect(h.api.refreshCalls).toHaveLength(1);
    expect(h.storage.snapshot().token).toBe('token-2');
    expect(h.session.state.get()).toMatchObject({ kind: 'active', renewal: 'ok' });
  });

  it('logout clears the local session and returns the state to unpaired', async () => {
    const h = createHarness();
    h.api.onLogout(success(null));
    await h.pair();
    const result = await h.session.logout.run();
    expect(result).toMatchObject({ backendNotified: true, wiped: true });
    expect(h.session.state.get()).toEqual({ kind: 'unpaired' });
    expect(h.storage.snapshot().token).toBeUndefined();
    expect(h.storage.snapshot().deviceKey).toBeUndefined();
    // The install id is never wiped (DSK-003).
    expect(h.storage.snapshot().installId).toBe('install-1');
  });

  it('the shared server clock learns the time from a successful exchange', async () => {
    const h = createHarness();
    const serverNow = h.time.clock.nowMs() + 5_000;
    h.api.onExchange(success(exchangeResponse(), serverNow));
    h.session.flow.begin(LINK);
    await h.session.flow.accept();
    expect(h.session.serverClock.nowMs()).toBe(serverNow + 500);
    expect(h.session.serverClock.skewMs()).toBe(5_500);
  });

  it('ignores a server clock more than a day away and says so', async () => {
    const h = createHarness();
    const far = h.time.clock.nowMs() + 25 * 60 * 60_000;
    h.api.onExchange(success(exchangeResponse(), far));
    h.session.flow.begin(LINK);
    await h.session.flow.accept();
    expect(h.session.serverClock.skewMs()).toBe(0);
    expect(h.warnings.some((message) => /differs too much/i.test(message))).toBe(true);
  });

  it('restore() reattaches a stored session at startup', async () => {
    const h = createHarness();
    await h.storage.setSessionToken('stored-token');
    await h.storage.setSession(storedSession({ expiresAt: '2026-10-03T12:30:00.000Z' }));
    await h.storage.setDeviceKey({ publicKey: 'p', privateKey: 'k' });
    expect(await h.session.restore()).toEqual({ restored: true });
    expect(h.session.state.get()).toMatchObject({ kind: 'active', sessionId: SESSION_ID });
  });

  it('restore() reports nothing to restore when storage is empty', async () => {
    const h = createHarness();
    expect(await h.session.restore()).toEqual({ restored: false });
    expect(h.session.state.get()).toEqual({ kind: 'unpaired' });
  });
});
