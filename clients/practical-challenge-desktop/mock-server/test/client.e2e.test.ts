/**
 * The REAL client code (core use cases, the fetch adapter and the Ed25519 device crypto of the app)
 * against the mock server over localhost. No Docker, no Electron: only the OS keychain and the
 * timers are replaced (memory storage, fake time).
 */
import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  createNodeDeviceCrypto,
  keyIdOf,
} from '../../apps/desktop/src/main/adapters/node-device-crypto';
import { createHash } from 'node:crypto';
import { parseStack, stackFromWire } from '@tpi/contracts';
import { createSetupOrchestrator } from '@tpi/core';
import {
  createMemorySetupStore,
  createScriptedStep,
} from '../../packages/core/src/testing/setup-fakes';
import { createSessionController } from '../../apps/desktop/src/main/session-controller';
import { DEFAULT_ATTEMPT_ID } from '../src/server';
import { PRIVATE_SESSIONS, http, mockState, only, startWorld, stopAllMocks } from './support';

afterEach(stopAllMocks);

const MIN = 60_000;
/**
 * A 30 minute token is renewed at 75% of its life, 22.5 min. The app measures that life on the
 * server clock it estimated from an HTTP Date header (one second resolution), so the exact moment
 * moves by under a second: tests advance a little past it.
 */
const RENEWAL_DUE = 23 * MIN;
/** Real network I/O on a busy machine: generous, the tests return as soon as the condition holds. */
const WAIT = { timeout: 10_000 };

async function setup(options: Parameters<typeof startWorld>[0] = {}) {
  const world = await startWorld(options);
  const { mock } = world;
  const client = world.client();
  const link = () => mock.issuePairingCode(DEFAULT_ATTEMPT_ID).launchUri;
  /** Link, consent accepted, exchange: the whole pairing with the real code. */
  const pair = async () => {
    expect(client.session.flow.begin(link()).ok).toBe(true);
    return client.session.flow.accept();
  };
  const state = () => mockState(mock);
  return { mock, world, ...client, pair, link, state };
}

describe('pairing against the mock (DSK-001, DSK-003, DSK-004)', () => {
  it('link -> consent -> exchange -> token stored: the session is active', async () => {
    const t = await setup();
    const outcome = await t.pair();

    expect(outcome.ok).toBe(true);
    expect(t.session.state.get()).toMatchObject({ kind: 'active', renewal: 'ok' });
    const stored = t.storage.snapshot();
    expect(stored.token).toMatch(/^[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+$/);
    expect(stored.session?.aiPolicy).toBe('SOCRATIC_TUTOR');
    // The server saw the public key of this device and derived the keyId the app was given.
    const server = await t.state();
    expect(server.sessions).toHaveLength(1);
    expect(only(server.sessions).keyId).toBe(keyIdOf(stored.deviceKey?.publicKey ?? ''));
    expect(only(server.sessions).keyId).toBe(stored.session?.keyId);
    expect(only(server.sessions).installId).toBe(stored.installId);
  });

  it('keeps the stack exactly as it came over the wire, and it is a valid CON-400 stack', async () => {
    // Compared with the bytes on the wire, not with a constant the mock itself imports.
    const { mock, client: newClient } = await startWorld();
    let wireStack: unknown;
    const original = globalThis.fetch;
    const spying = (async (input: string | URL | Request, init?: RequestInit) => {
      const response = await original(input, init);
      const url = typeof input === 'string' ? input : input instanceof URL ? input.href : input.url;
      if (url.endsWith('/public/assessment/sessions')) {
        wireStack = ((await response.clone().json()) as { stack: unknown }).stack;
      }
      return response;
    }) as typeof fetch;
    const client = newClient({ fetch: spying });
    client.session.flow.begin(mock.issuePairingCode().launchUri);
    await client.session.flow.accept();

    const stored = client.storage.snapshot().session?.stack;
    expect(wireStack).toBeDefined();
    // The app stores the camelCase model; the wire is snake_case.
    expect(stored).toEqual(stackFromWire(wireStack));
    expect(parseStack(stored).ok).toBe(true);
    // The delivered object itself is kept too: it is what stackHash is computed over (DSK-016).
    expect(client.storage.snapshot().session?.stackWire).toEqual(wireStack);
  });

  describe('the setup core over what the mock delivers (DSK-016, DSK-017)', () => {
    /** An independent canonical form for plain data: sorted keys, no whitespace (RFC 8785 for this input). */
    const canonical = (value: unknown): string =>
      Array.isArray(value)
        ? `[${value.map(canonical).join(',')}]`
        : typeof value === 'object' && value !== null
          ? `{${Object.keys(value)
              .sort()
              .map(
                (k) => `${JSON.stringify(k)}:${canonical((value as Record<string, unknown>)[k])}`,
              )
              .join(',')}}`
          : JSON.stringify(value);

    async function runSetup(options: Parameters<typeof setup>[0] = {}) {
      const t = await setup(options);
      const steps = {
        images: createScriptedStep(),
        workspace: createScriptedStep(),
        repository: createScriptedStep(),
        editor: createScriptedStep(),
        report: createScriptedStep(),
      };
      const store = createMemorySetupStore();
      const orchestrator = createSetupOrchestrator({
        session: t.session.state,
        paired: { load: () => t.storage.getSession() },
        checksPassed: () => true,
        steps,
        cleanup: { shutdown: () => Promise.resolve() },
        store,
        hashText: (text) => createHash('sha256').update(text, 'utf8').digest('hex'),
        now: () => Date.now(),
        schedule: () => () => undefined,
        random: () => 0.5,
        onWarning: () => undefined,
      });
      await t.pair();
      await orchestrator.whenSettled();
      return { t, steps, store, orchestrator };
    }

    it('validates the delivered stack and hashes the object exactly as it came over the wire', async () => {
      const { t, steps, store, orchestrator } = await runSetup();
      expect(orchestrator.view().state).toBe('ready');
      const context = steps.editor.calls[0];
      const wire = t.storage.snapshot().session?.stackWire;
      expect(context?.stack.toolchains[0]?.alias).toBe('maven');
      expect(context?.stackHash).toBe(
        createHash('sha256').update(canonical(wire), 'utf8').digest('hex'),
      );
      expect(store.current()?.stackHash).toBe(context?.stackHash);
      // The labels follow the session the exchange issued.
      expect(context?.sessionId).toBe(t.storage.snapshot().session?.sessionId);
    });

    it('binds the workspace to the session while the backend sends no attempt id', async () => {
      const { t, steps } = await runSetup();
      const sessionId = t.storage.snapshot().session?.sessionId;
      expect(steps.editor.calls[0]?.attempt).toMatchObject({
        key: `s-${sessionId ?? ''}`,
        source: 'session-fallback',
      });
    });

    it('binds the workspace to the attempt once the exchange delivers the attempt id', async () => {
      const { steps } = await runSetup({ deliverAttemptId: true });
      expect(steps.editor.calls[0]?.attempt).toEqual({
        key: `a-${DEFAULT_ATTEMPT_ID}`,
        source: 'exchange',
        workspaceVolume: `tpi-ws-a-${DEFAULT_ATTEMPT_ID}`,
      });
    });

    it('fails the validation, not the pairing, when the delivered image is not pinned by digest', async () => {
      const t = await setup();
      await t.pair();
      const session = await t.storage.getSession();
      if (session?.stackWire === undefined) throw new Error('the exchange stored no stack');
      const broken = JSON.parse(JSON.stringify(session.stackWire)) as {
        toolchains: { image: string }[];
      };
      const first = broken.toolchains[0];
      if (first === undefined) throw new Error('the stack has no toolchain');
      first.image = 'maven:3.9';
      expect(t.session.state.get().kind).toBe('active');
      expect(parseStack(stackFromWire(broken)).ok).toBe(false);
    });
  });

  it('records the consent the student accepted: version, time and text hash', async () => {
    const t = await setup();
    await t.pair();
    const consent = only(
      (await t.state()).events.filter((e) => e.type === 'SESSION_CONSENT_RECORDED'),
    );
    expect(consent.payload.consentVersion).toBe('2026-1');
    expect(consent.payload.textHash).toMatch(/^[0-9a-f]{64}$/);
    expect(Math.abs(Date.parse(consent.payload['acceptedAt'] ?? '') - Date.now())).toBeLessThan(
      10_000,
    );
  });

  it('DSK-004 decline: the server never hears from the app', async () => {
    const t = await setup();
    t.session.flow.begin(t.link());
    t.session.flow.decline();

    expect(t.session.state.get()).toEqual({ kind: 'unpaired' });
    expect(t.mock.requests().filter((r) => r.path.includes('/assessment/sessions'))).toEqual([]);
    expect((await t.state()).sessions).toEqual([]);
  });

  it('expired code: the student is told to request a new one', async () => {
    const t = await setup();
    t.session.flow.begin(t.link());
    await http(t.mock, 'POST', '/__mock/clock', { body: { offsetMs: 6 * MIN } });

    const outcome = await t.session.flow.accept();

    expect(outcome).toMatchObject({
      ok: false,
      failure: { type: 'pairing-code-invalid', action: 'request-new-code' },
    });
    expect(outcome.ok ? '' : outcome.failure.message).toMatch(/pedí un código nuevo/i);
    expect(t.session.state.get()).toMatchObject({ kind: 'unpaired' });
  });

  it('used code: a second pairing with the same link is refused after logout', async () => {
    const t = await setup();
    const link = t.link();
    t.session.flow.begin(link);
    await t.session.flow.accept();
    await t.session.logout.run();

    t.session.flow.begin(link);
    const again = await t.session.flow.accept();
    expect(again).toMatchObject({ ok: false, failure: { type: 'pairing-code-invalid' } });
  });

  it('wrong code: refused with the same guidance', async () => {
    const t = await setup();
    t.session.flow.begin('tpi-assessment://pair?code=ABCD-EFGH');
    const outcome = await t.session.flow.accept();
    expect(outcome).toMatchObject({ ok: false, failure: { type: 'pairing-code-invalid' } });
  });

  it('a malicious link never reaches the network', async () => {
    const t = await setup();
    const result = t.session.flow.begin(
      'tpi-assessment://pair?code=ABCD-EFGH&next=file:///etc/passwd',
    );
    expect(result.ok).toBe(false);
    expect(t.mock.requests()).toEqual([]);
  });

  it('rate limit: the student is told how long to wait and the same code works afterwards', async () => {
    const t = await setup();
    t.session.flow.begin(t.link());
    await http(t.mock, 'POST', '/__mock/mode', {
      body: { mode: 'rate-limited', retryAfterSec: 7, times: 1 },
    });

    const refused = await t.session.flow.accept();
    expect(refused).toMatchObject({
      ok: false,
      failure: { type: 'rate-limited', retryAfterSec: 7, retryable: true },
    });
    expect(t.session.state.get()).toMatchObject({ kind: 'pairing', phase: 'retry' });

    expect((await t.session.flow.accept()).ok).toBe(true);
  });

  it('a second device cannot pair while the first is active, and the code survives', async () => {
    const t = await setup();
    await t.pair();
    const other = t.world.client();
    other.session.flow.begin(t.link());

    const refused = await other.session.flow.accept();
    expect(refused).toMatchObject({ ok: false, failure: { type: 'session-not-active' } });
    // Once the first one logs out, the same code pairs the second one.
    await t.session.logout.run();
    expect((await other.session.flow.accept()).ok).toBe(true);
  });

  it('app-version-unsupported (contract only) blocks the app', async () => {
    const t = await setup();
    t.session.flow.begin(t.link());
    await http(t.mock, 'POST', '/__mock/mode', { body: { mode: 'app-version-unsupported' } });
    await t.session.flow.accept();
    expect(t.session.state.get()).toEqual({ kind: 'blocked', appVersion: '1.0.0' });
  });

  it('the install id is stable and the device key changes across logout and re-pairing', async () => {
    const t = await setup();
    await t.pair();
    const first = only((await t.state()).sessions);
    const firstKey = t.storage.snapshot().deviceKey?.publicKey;
    await t.session.logout.run();
    await t.pair();
    const { sessions } = await t.state();

    expect(sessions).toHaveLength(2);
    expect(sessions[1]?.installId).toBe(first.installId);
    expect(sessions[1]?.keyId).not.toBe(first.keyId);
    expect(t.storage.snapshot().deviceKey?.publicKey).not.toBe(firstKey);
  });
});

describe('token renewal against the mock (SES-006, DSK-006)', () => {
  it('renews on schedule with a real signature the server verifies, and stores the new token', async () => {
    const t = await setup();
    await t.pair();
    const before = t.storage.snapshot().token;

    t.time.advance(RENEWAL_DUE);
    await vi.waitFor(() => {
      expect(t.storage.snapshot().token).not.toBe(before);
    }, WAIT);

    const server = only((await t.state()).sessions);
    expect(server.lastRefreshSignedAt).not.toBeNull();
    expect(t.session.state.get()).toMatchObject({ kind: 'active', renewal: 'ok' });
    // The renewed token is the one that works now.
    const ping = await http(t.mock, 'GET', `${PRIVATE_SESSIONS}/${server.sessionId}/dev/ping`, {
      headers: { Authorization: `Bearer ${t.storage.snapshot().token ?? ''}` },
    });
    expect(ping.status).toBe(200);
  });

  it('keeps renewing across several cycles', async () => {
    const t = await setup();
    await t.pair();
    for (let i = 0; i < 3; i++) {
      const before = t.storage.snapshot().token;
      t.time.advance(RENEWAL_DUE);
      await vi.waitFor(() => {
        expect(t.storage.snapshot().token).not.toBe(before);
        // The renewal is complete only when the next one is scheduled: advancing earlier would
        // fire nothing, and the clock would then wait for a timer that was never due.
        expect(t.time.pendingDelays()).toHaveLength(1);
      }, WAIT);
    }
    expect(t.session.state.get().kind).toBe('active');
  });

  it('forced renewal shows a new expiry', async () => {
    const t = await setup();
    await t.pair();
    const first = t.session.state.get();
    t.time.advance(10 * MIN);
    const outcome = await t.session.keeper.refreshNow();
    expect(outcome.kind).toBe('renewed');
    const second = t.session.state.get();
    expect(
      first.kind === 'active' && second.kind === 'active' && second.expiresAt > first.expiresAt,
    ).toBe(true);
  });

  it('a tampered signature is rejected, the token is kept and the session stays active', async () => {
    const { mock, client: newClient } = await startWorld();
    const client = newClient();
    client.session.flow.begin(mock.issuePairingCode().launchUri);
    await client.session.flow.accept();
    // Corrupt the stored device key so every signature is made by a different key.
    const stolen = createNodeDeviceCrypto().generateKeyPair();
    const real = client.storage.snapshot().deviceKey;
    await client.storage.setDeviceKey({
      publicKey: real?.publicKey ?? '',
      privateKey: stolen.privateKey,
    });
    const before = client.storage.snapshot().token;

    const outcome = await client.session.keeper.refreshNow();

    expect(outcome.kind).toBe('retry-scheduled');
    expect(client.storage.snapshot().token).toBe(before);
    expect(client.session.state.get()).toMatchObject({ kind: 'active', renewal: 'retrying' });
  });

  it('a skewed PC clock is detected from the answer and the renewal then succeeds', async () => {
    const t = await setup();
    await t.pair();
    // The server is now 10 minutes ahead of what the app believes: signing with the PC clock is refused.
    await http(t.mock, 'POST', '/__mock/clock', { body: { offsetMs: 10 * MIN } });

    const first = await t.session.keeper.refreshNow();
    expect(first.kind).toBe('retry-scheduled');
    expect(t.session.serverClock.skewMs()).toBeGreaterThan(9 * MIN);

    // The retry signs with the server time learned from that very answer.
    t.time.advance(1_000);
    await vi.waitFor(() => {
      expect(t.session.state.get()).toMatchObject({ kind: 'active', renewal: 'ok' });
    }, WAIT);
  });

  it('a replayed renewal is rejected by the server (captured request, token of the overlap)', async () => {
    const { mock, client: newClient } = await startWorld();
    const calls: { url: string; init: RequestInit }[] = [];
    const original = globalThis.fetch;
    const capturing = ((input: string | URL | Request, init?: RequestInit) => {
      const url = typeof input === 'string' ? input : input instanceof URL ? input.href : input.url;
      calls.push({ url, init: init ?? {} });
      return original(input, init);
    }) as typeof fetch;
    const client = newClient({ fetch: capturing });
    client.session.flow.begin(mock.issuePairingCode().launchUri);
    await client.session.flow.accept();
    await client.session.keeper.refreshNow();

    const refresh = calls.find((c) => c.url.endsWith('/token/refresh'));
    expect(refresh).toBeDefined();
    const headers = refresh?.init.headers as Record<string, string>;
    const replay = await original(String(refresh?.url), {
      method: 'POST',
      headers,
      body: refresh?.init.body as string,
    });
    // The old token still lives for 60 s, but the same signedAt is not later than the last renewal.
    expect(replay.status).toBe(401);
    expect(((await replay.json()) as { type: string }).type).toMatch(/signature-invalid$/);
  });

  it('rate limit on renewal: waits at least Retry-After, then renews', async () => {
    const t = await setup();
    await t.pair();
    await http(t.mock, 'POST', '/__mock/mode', {
      body: { mode: 'rate-limited', retryAfterSec: 7, times: 1 },
    });

    const outcome = await t.session.keeper.refreshNow();
    expect(outcome).toEqual({ kind: 'retry-scheduled', delayMs: 7_000 });

    t.time.advance(7_000);
    await vi.waitFor(() => {
      expect(t.session.state.get()).toMatchObject({ kind: 'active', renewal: 'ok' });
    }, WAIT);
  });

  it('assessment-disabled (contract only) keeps the token and the renewal succeeds when it is back', async () => {
    const t = await setup();
    await t.pair();
    const token = t.storage.snapshot().token;
    await http(t.mock, 'POST', '/__mock/mode', { body: { mode: 'assessment-disabled' } });

    const outcome = await t.session.keeper.refreshNow();
    expect(outcome.kind).toBe('retry-scheduled');
    expect(t.storage.snapshot().token).toBe(token);
    expect(t.storage.snapshot().deviceKey).toBeDefined();

    await http(t.mock, 'POST', '/__mock/mode', { body: { mode: 'normal' } });
    t.time.advance(60_000);
    await vi.waitFor(() => {
      expect(t.storage.snapshot().token).not.toBe(token);
    }, WAIT);
    expect(t.session.state.get().kind).toBe('active');
  });
});

describe('losing the session against the mock (decisions B and E)', () => {
  it.each([
    ['session-revoked', 'token-invalid'],
    ['session-expired', 'token-invalid'],
  ] as const)(
    '%s on refresh: state lost(%s), token and key wiped, install id kept',
    async (mode, reason) => {
      const t = await setup();
      await t.pair();
      const installId = t.storage.snapshot().installId;
      await http(t.mock, 'POST', '/__mock/mode', { body: { mode } });

      const outcome = await t.session.keeper.refreshNow();

      expect(outcome).toEqual({ kind: 'lost', reason });
      expect(t.session.state.get()).toMatchObject({ kind: 'lost', reason });
      expect(t.storage.snapshot()).toEqual({
        deviceKey: undefined,
        token: undefined,
        session: undefined,
        installId,
      });
    },
  );

  it('refresh of a superseded session is token-invalid; refresh does not expose the revoke reason', async () => {
    const t = await setup();
    await t.pair();
    await http(t.mock, 'POST', '/__mock/supersede');
    expect((await t.session.keeper.refreshNow()).kind).toBe('lost');
    expect(t.session.state.get()).toMatchObject({ kind: 'lost', reason: 'token-invalid' });
  });
});

describe('restarting with a stored session against the mock (decision B)', () => {
  /** A second app start: a new assessment session over a copy of what the first one stored. */
  async function restart(t: Awaited<ReturnType<typeof setup>>) {
    const stored = t.storage.snapshot();
    const next = t.world.client();
    if (stored.deviceKey !== undefined) await next.storage.setDeviceKey(stored.deviceKey);
    if (stored.token !== undefined) await next.storage.setSessionToken(stored.token);
    if (stored.session !== undefined) await next.storage.setSession(stored.session);
    const controller = createSessionController({
      session: next.session,
      storage: next.storage,
      assertChecksPassed: () => undefined,
    });
    return { ...next, controller };
  }

  it('discards a stored session the backend ended, wipes it and pairs again with a new code', async () => {
    const t = await setup();
    await t.pair();
    await http(t.mock, 'POST', '/__mock/supersede');

    const next = await restart(t);
    await next.controller.start();

    expect(next.controller.view()).toEqual({ kind: 'unpaired' });
    expect(next.storage.snapshot()).toMatchObject({
      deviceKey: undefined,
      token: undefined,
      session: undefined,
    });
    expect(next.session.flow.begin(t.link()).ok).toBe(true);
    expect((await next.session.flow.accept()).ok).toBe(true);
    expect(next.controller.view().kind).toBe('active');
  });

  it('keeps a stored session the backend still honours', async () => {
    const t = await setup();
    await t.pair();

    const next = await restart(t);
    await next.controller.start();

    expect(next.controller.view().kind).toBe('active');
    expect(next.storage.snapshot().session).toBeDefined();
  });
});

describe('logout against the mock (DSK-009)', () => {
  it('revokes the session on the server and wipes the app, keeping the install id', async () => {
    const t = await setup();
    await t.pair();
    const result = await t.session.logout.run();

    expect(result).toEqual({ backendNotified: true, wiped: true });
    expect(only((await t.state()).sessions).state).toBe('REVOKED');
    expect(t.storage.snapshot().token).toBeUndefined();
    expect(t.storage.snapshot().installId).toBeDefined();
    expect(t.session.state.get()).toEqual({ kind: 'unpaired' });
  });

  it('works offline: the server is gone and the local wipe still happens', async () => {
    const t = await setup();
    await t.pair();
    await t.mock.close();

    const result = await t.session.logout.run();

    expect(result).toEqual({ backendNotified: false, wiped: true });
    expect(t.storage.snapshot().token).toBeUndefined();
    expect(t.storage.snapshot().deviceKey).toBeUndefined();
  });

  it('the old token is dead on the server after logout', async () => {
    const t = await setup();
    await t.pair();
    const token = t.storage.snapshot().token ?? '';
    const sessionId = only((await t.state()).sessions).sessionId;
    await t.session.logout.run();

    const ping = await http(t.mock, 'GET', `${PRIVATE_SESSIONS}/${sessionId}/dev/ping`, {
      headers: { Authorization: `Bearer ${token}` },
    });
    expect(ping.status).toBe(401);
  });
});

describe('secrets never reach the mock logs', () => {
  it('logs only method, path and status', async () => {
    const lines: string[] = [];
    const { mock, client: newClient } = await startWorld({ log: (line) => lines.push(line) });
    const client = newClient();
    client.session.flow.begin(mock.issuePairingCode().launchUri);
    await client.session.flow.accept();
    const token = client.storage.snapshot().token ?? '';
    const publicKey = client.storage.snapshot().deviceKey?.publicKey ?? '';

    const log = lines.join('\n');
    expect(log).toContain('POST /api/practical-challenge/public/assessment/sessions -> 201');
    expect(log).not.toContain(token);
    expect(log).not.toContain(publicKey);
    expect(log).not.toMatch(/[A-Z2-9]{4}-[A-Z2-9]{4}/);
  });
});
