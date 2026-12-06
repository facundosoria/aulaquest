/**
 * The REAL client (core use cases + fetch adapter + Ed25519 key) against the `drop-after-effect`
 * mode of the mock: the request reaches the server and changes its state, but the answer never
 * arrives. Timers run on a fake clock shared with the mock; the HTTP I/O is real.
 *
 * Two cases that look alike behave very differently:
 * - a RENEWAL is recoverable: the previous token stays valid for 60 s after a rotation, so a quick
 *   retry with a later `signedAt` gets through;
 * - an EXCHANGE is not: the single-use code is spent and the session it opened exists on the
 *   server, but nobody holds its token. The student is told so, and has to request a new code.
 *
 * The proper fix for both is server-side idempotency (see "Known divergences" in the README).
 */
import { afterEach, describe, expect, it, vi } from 'vitest';
import { DEFAULT_ATTEMPT_ID } from '../src/server';
import {
  PRIVATE_SESSIONS,
  http,
  mockState,
  only,
  slugOf,
  startWorld,
  stopAllMocks,
} from './support';

afterEach(stopAllMocks);

const WAIT = { timeout: 10_000 };
/** The 60 s overlap of the previous token, as the backend implements it. */
const OVERLAP_MS = 60_000;

async function setup(timeoutMs?: number) {
  const world = await startWorld();
  // random 0.5: the quick retry waits 1 s + half of the 4 s jitter window = 3 s.
  const client = world.client({
    random: () => 0.5,
    ...(timeoutMs === undefined ? {} : { timeoutMs }),
  });
  const mode = (body: unknown) => http(world.mock, 'POST', '/__mock/mode', { body });
  const link = () => world.mock.issuePairingCode(DEFAULT_ATTEMPT_ID).launchUri;
  const pair = async () => {
    expect(client.session.flow.begin(link()).ok).toBe(true);
    expect((await client.session.flow.accept()).ok).toBe(true);
  };
  const statuses = (suffix: string) =>
    world.mock
      .requests()
      .filter((r) => r.path.endsWith(suffix))
      .map((r) => r.status);
  return { ...world, ...client, mode, link, pair, statuses };
}

describe('a renewal whose answer is lost (recoverable inside the 60 s overlap)', () => {
  it('connection closed after the server rotated the token: a quick retry recovers', async () => {
    const t = await setup();
    await t.pair();
    const before = t.storage.snapshot().token;
    await t.mode({ mode: 'drop-after-effect', times: 1 });

    const outcome = await t.session.keeper.refreshNow();

    // The server rotated the token; the client never saw the new one and still holds the old one.
    expect(outcome.kind).toBe('retry-scheduled');
    const delayMs = outcome.kind === 'retry-scheduled' ? outcome.delayMs : Number.NaN;
    expect(delayMs).toBeGreaterThanOrEqual(1_000);
    expect(delayMs).toBeLessThan(5_000);
    expect(delayMs).toBeLessThan(OVERLAP_MS);
    expect(only((await mockState(t.mock)).sessions).lastRefreshSignedAt).not.toBeNull();
    expect(t.storage.snapshot().token).toBe(before);
    expect(t.session.state.get()).toMatchObject({ kind: 'active', renewal: 'retrying' });

    // The retry goes out with the OLD token (inside the overlap) and a later signedAt.
    t.time.advance(delayMs);
    await vi.waitFor(() => {
      expect(t.session.state.get()).toMatchObject({ kind: 'active', renewal: 'ok' });
    }, WAIT);
    expect(t.storage.snapshot().token).not.toBe(before);
    expect(t.statuses('/token/refresh')).toEqual([0, 200]);

    // And the token the client now holds is the one that works on the server.
    const { sessionId } = only((await mockState(t.mock)).sessions);
    const ping = await http(t.mock, 'GET', `${PRIVATE_SESSIONS}/${sessionId}/dev/ping`, {
      headers: { Authorization: `Bearer ${t.storage.snapshot().token ?? ''}` },
    });
    expect(ping.status).toBe(200);
  });

  it('answer held past the client timeout: same recovery', async () => {
    const t = await setup(150);
    await t.pair();
    const before = t.storage.snapshot().token;
    await t.mode({ mode: 'drop-after-effect', drop: 'delay', holdMs: 3_000, times: 1 });

    const outcome = await t.session.keeper.refreshNow();

    expect(outcome.kind).toBe('retry-scheduled');
    expect(t.storage.snapshot().token).toBe(before);
    t.time.advance(outcome.kind === 'retry-scheduled' ? outcome.delayMs : 0);
    await vi.waitFor(() => {
      expect(t.session.state.get()).toMatchObject({ kind: 'active', renewal: 'ok' });
    }, WAIT);
    expect(t.storage.snapshot().token).not.toBe(before);
  });

  it('recovers after consecutive lost answers with a later signed refresh request', async () => {
    const t = await setup();
    await t.pair();
    const before = t.storage.snapshot().token;
    await t.mode({ mode: 'drop-after-effect', times: 2 });

    // 1st lost answer: token A -> B on the server, the client still holds A (valid for 60 s).
    expect(await t.session.keeper.refreshNow()).toMatchObject({ kind: 'retry-scheduled' });
    // 2nd lost answer rotates the token again; refresh itself is authenticated by the device key.
    expect(await t.session.keeper.refreshNow()).toMatchObject({ kind: 'retry-scheduled' });
    const recovered = await t.session.keeper.refreshNow();
    expect(recovered.kind).toBe('renewed');
    expect(t.storage.snapshot().token).not.toBe(before);
    expect(t.session.state.get()).toMatchObject({ kind: 'active', renewal: 'ok' });
  });

  it('why the quick retry matters: after the overlap the old token is dead and the session is lost', async () => {
    const t = await setup();
    await t.pair();
    const { sessionId } = only((await mockState(t.mock)).sessions);
    await t.mode({ mode: 'drop-after-effect', times: 1 });
    await t.session.keeper.refreshNow();

    // A retry that comes too late (the app was asleep, the network stayed down for a minute).
    const held = await t.session.keeper.stop();
    t.time.advance(OVERLAP_MS + 1_000);
    const late = await http(t.mock, 'GET', `${PRIVATE_SESSIONS}/${sessionId}/dev/ping`, {
      headers: { Authorization: `Bearer ${held?.token ?? ''}` },
    });
    expect(late.status).toBe(401);
    expect(slugOf(late)).toBe('session-token-invalid');
  });
});

describe('an exchange whose answer is lost (the code is spent and the session is orphaned)', () => {
  it('tells the student the code may have been used and what to do, and stays recoverable', async () => {
    const t = await setup();
    const firstLink = t.link();
    t.session.flow.begin(firstLink);
    await t.mode({ mode: 'drop-after-effect', times: 1 });

    // 1. The server created the session and spent the code; the answer is lost.
    const lost = await t.session.flow.accept();
    expect(lost).toMatchObject({ ok: false, failure: { type: 'network', retryable: true } });
    const message = lost.ok ? '' : lost.failure.message;
    expect(message).toMatch(/puede que el código/i);
    expect(message).toMatch(/pedí uno nuevo/i);
    expect(message).toMatch(/página del desafío/i);
    const pending = t.session.state.get();
    expect(pending).toMatchObject({ kind: 'pairing', phase: 'retry' });
    expect(pending.kind === 'pairing' ? pending.codeHint : undefined).toMatch(/^..••-••..$/);
    expect(t.storage.snapshot().token).toBeUndefined();
    const orphan = only((await mockState(t.mock)).sessions);
    expect(orphan.state).toBe('ACTIVE'); // exists on the server, nobody holds its token
    expect(t.statuses('/assessment/sessions')).toEqual([0]);

    // 2. Trying again with the same code: it was used, and now the student is told to ask for another.
    const again = await t.session.flow.accept();
    expect(again).toMatchObject({
      ok: false,
      failure: { type: 'pairing-code-invalid', action: 'request-new-code' },
    });
    expect(t.session.state.get()).toMatchObject({ kind: 'unpaired' });

    // 3. A new code is refused while the orphan is alive; the text explains the interrupted session.
    t.session.flow.begin(t.link());
    const blocked = await t.session.flow.accept();
    expect(blocked).toMatchObject({ ok: false, failure: { type: 'session-not-active' } });
    expect(blocked.ok ? '' : blocked.failure.message).toMatch(/interrumpió/i);
    expect(t.session.state.get()).toMatchObject({ kind: 'pairing', phase: 'retry' });

    // 4. The orphan ends (supersession HU-04 or expiry; the mock needs a push) and the same new
    //    code, which was never spent, pairs.
    expect(
      ((await http(t.mock, 'POST', '/__mock/supersede')).json as { superseded: number }).superseded,
    ).toBe(1);
    expect((await t.session.flow.accept()).ok).toBe(true);
    expect(t.session.state.get()).toMatchObject({ kind: 'active' });
    expect((await mockState(t.mock)).sessions.map((s) => s.state)).toEqual(['REVOKED', 'ACTIVE']);
  });

  it('a timeout (answer held) is reported the same way', async () => {
    const t = await setup(150);
    t.session.flow.begin(t.link());
    await t.mode({ mode: 'drop-after-effect', drop: 'delay', holdMs: 3_000, times: 1 });

    const lost = await t.session.flow.accept();

    expect(lost).toMatchObject({ ok: false, failure: { type: 'timeout', retryable: true } });
    expect(lost.ok ? '' : lost.failure.message).toMatch(/puede que el código/i);
    expect(only((await mockState(t.mock)).sessions).state).toBe('ACTIVE');
  });
});
