import { describe, expect, it, vi } from 'vitest';
import { setMessageLocale } from '@tpi/core';
import {
  exchangeResponse,
  networkDown,
  problem,
  storedSession,
  success,
} from '../../../../packages/core/src/testing/fakes';
import { CODE, LINK, createHarness } from '../../../../packages/core/src/testing/harness';
import type { SessionView } from '../shared/ipc';
import type { SessionLifecycleStatus } from '@tpi/contracts';
import { createNodeDeviceCrypto, keyIdOf } from './adapters/node-device-crypto';
import { createSessionController, toSessionView } from './session-controller';

function setup(
  options: {
    checksPassed?: boolean;
    submitted?: string[];
    closeReason?: string | null;
    sessionState?: SessionLifecycleStatus['sessionState'];
    deadlineUploadUntil?: string | null;
    submission?: SessionLifecycleStatus['submission'];
    unreachable?: boolean;
    calls?: string[];
  } = {},
) {
  const h = createHarness();
  const controller = createSessionController({
    session: h.session,
    storage: h.storage,
    assertChecksPassed: () => {
      if (options.checksPassed === false) {
        throw new Error('The requirement checks have not passed');
      }
    },
    submittedSessions: {
      isSubmitted: (sessionId) => Promise.resolve(options.submitted?.includes(sessionId) ?? false),
    },
    ...(options.closeReason === undefined
      ? {}
      : {
          lifecycle: {
            status: (credentials: { sessionId: string }) => {
              options.calls?.push(`status:${credentials.sessionId}`);
              return Promise.resolve(
                options.unreachable === true
                  ? { ok: false as const, error: { kind: 'network' as const } }
                  : {
                      ok: true as const,
                      value: {
                        closeReason: options.closeReason,
                        ...(options.sessionState === undefined
                          ? {}
                          : { sessionState: options.sessionState }),
                        ...(options.deadlineUploadUntil === undefined
                          ? {}
                          : { deadlineUploadUntil: options.deadlineUploadUntil }),
                        ...(options.submission === undefined
                          ? {}
                          : { submission: options.submission }),
                      },
                    },
              );
            },
          },
          flushTelemetry: (sessionId: string) => {
            options.calls?.push(`flush:${sessionId}`);
            return Promise.resolve(true);
          },
        }),
  });
  const views: SessionView[] = [];
  controller.onChange((view) => views.push(view));
  const notices: string[] = [];
  controller.onNotice((message) => notices.push(message));
  return { h, controller, views, notices };
}

describe('SessionController: launch links (DSK-001)', () => {
  it('starts the pairing flow with a valid link', () => {
    const { controller, views } = setup();
    controller.launch(LINK);
    expect(controller.view()).toEqual({
      kind: 'pairing',
      phase: 'consent',
      codeHint: '7K••-••XP',
    });
    expect(views).toEqual([{ kind: 'pairing', phase: 'consent', codeHint: '7K••-••XP' }]);
  });

  it.each([
    'tpi-assessment://pair?code=7KQ2-M9XP&url=https://evil.example',
    'tpi-assessment://open?file=C:\\Windows\\system32\\calc.exe',
    'tpi-assessment://pair?code=bad',
  ])('drops %j with a notice and changes nothing', (uri) => {
    const { controller, notices, h } = setup();
    controller.launch(uri);
    expect(controller.view()).toEqual({ kind: 'unpaired' });
    expect(notices).toHaveLength(1);
    expect(notices[0]).not.toContain('calc');
    expect(h.api.exchangeCalls).toHaveLength(0);
  });

  it('ignores a second link while a pairing waits for consent, with a notice, and keeps the code', async () => {
    const { controller, notices, h } = setup();
    controller.launch(LINK);
    controller.launch('tpi-assessment://pair?code=ABCD-EFGH');

    expect(controller.view()).toMatchObject({ phase: 'consent', codeHint: '7K••-••XP' });
    expect(notices).toHaveLength(1);
    expect(notices[0]).toMatch(/terminá o cancelá la actual/i);
    h.api.onExchange(success(exchangeResponse()));
    await controller.accept();
    expect(h.api.exchangeCalls.map((c) => c.code)).toEqual([CODE]);
  });

  it('holds a link that arrives while the stored session is still being restored', async () => {
    const { controller, notices, h } = setup();
    await h.storage.setDeviceKey({ publicKey: 'p', privateKey: 'k' });
    await h.storage.setSessionToken('stored-token');
    await h.storage.setSession(storedSession());
    h.api.onRefresh(RENEWED);
    let release: () => void = () => undefined;
    const readStored = h.storage.getSession.bind(h.storage);
    let firstRead = true;
    h.storage.getSession = () => {
      if (!firstRead) return readStored();
      firstRead = false;
      return new Promise((resolve) => {
        release = () => {
          resolve(storedSession());
        };
      });
    };

    const started = controller.start();
    controller.launch(LINK);
    await h.flush();
    // Not "pairing": the link waits for the restore instead of racing it.
    expect(controller.view()).toEqual({ kind: 'unpaired' });
    expect(notices).toEqual([]);

    release();
    await started;
    await h.flush();
    expect(controller.view().kind).toBe('active');
    expect(notices).toHaveLength(1);
    expect(notices[0]).toMatch(/ya hay una sesión activa/);
    expect(h.api.exchangeCalls).toHaveLength(0);
  });

  it('handles a held link normally when there was no session to restore', async () => {
    const { controller, h } = setup();
    let release: () => void = () => undefined;
    // Only the first read (the controller's check for a submitted session) is held; nothing is stored.
    let firstRead = true;
    h.storage.getSession = () => {
      if (!firstRead) return Promise.resolve(undefined);
      firstRead = false;
      return new Promise((resolve) => {
        release = () => {
          resolve(undefined);
        };
      });
    };
    const started = controller.start();
    controller.launch(LINK);
    await h.flush();
    expect(controller.view().kind).toBe('unpaired');

    release();
    await started;
    await h.flush();
    expect(controller.view()).toMatchObject({ kind: 'pairing', phase: 'consent' });
  });

  it('still opens the consent when the restore blows up', async () => {
    const { controller, h } = setup();
    h.session.restore = () => Promise.reject(new Error('boom'));
    const started = controller.start();
    controller.launch(LINK);
    await started;
    await h.flush();
    expect(controller.view()).toMatchObject({ kind: 'pairing', phase: 'consent' });
  });

  it('explains a link that arrives while a session is active', async () => {
    const { controller, notices, h } = setup();
    await h.pair();
    h.api.onRefresh(RENEWED);
    controller.launch(LINK);
    await h.flush();
    expect(controller.view().kind).toBe('active');
    expect(notices[0]).toMatch(/ya hay una sesión activa/);
  });

  it('keeps explaining a link when the renewal fails for now (offline), once it answers', async () => {
    const { controller, notices, h } = setup();
    await h.pair();
    h.api.onRefresh(networkDown);

    controller.launch(LINK);
    await h.flush();

    expect(controller.view().kind).toBe('active');
    expect(notices.filter((n) => /ya hay una sesión activa/.test(n))).toHaveLength(1);
  });

  it('pairs a link that arrives after the active session ended on the server', async () => {
    const { controller, views, notices, h } = setup();
    await h.pair();
    const before = views.length;
    h.api.onRefresh(problem('session-token-invalid', 401));

    controller.launch(LINK);
    await h.flush();

    expect(views.slice(before).map((v) => v.kind)).toEqual(['lost', 'unpaired', 'pairing']);
    expect(notices.some((n) => /ya hay una sesión activa/.test(n))).toBe(false);
    expect(controller.view()).toMatchObject({ kind: 'pairing', phase: 'consent' });
  });
});

describe('SessionController: typed pairing code (SWF-003)', () => {
  it('takes a typed code after the active session ended on the server', async () => {
    const { controller, h } = setup();
    await h.pair();
    h.api.onRefresh(problem('session-token-invalid', 401));

    await expect(controller.submitCode('7kq2-m9xp')).resolves.toEqual({ accepted: true });

    expect(controller.view()).toMatchObject({ kind: 'pairing', phase: 'consent' });
  });

  it('does not renew the stored session twice when a code arrives right after the check at start', async () => {
    const { controller, h } = setup();
    await storeSession(h);
    h.api.onRefresh(RENEWED, RENEWED);

    await controller.start();
    const refreshesAtStart = h.api.refreshCalls.length;
    await expect(controller.submitCode('7kq2-m9xp')).resolves.toMatchObject({ accepted: false });

    expect(h.api.refreshCalls).toHaveLength(refreshesAtStart);
  });

  it('keeps refusing a typed code when the renewal fails for now (offline)', async () => {
    const { controller, h } = setup();
    await h.pair();
    h.api.onRefresh(networkDown);

    await expect(controller.submitCode('7kq2-m9xp')).resolves.toMatchObject({ accepted: false });

    expect(controller.view().kind).toBe('active');
  });

  it('opens the consent for a typed code, like a link, and never echoes it', async () => {
    const { controller, h } = setup();
    const answer = await controller.submitCode('7kq2-m9xp');
    expect(answer).toEqual({ accepted: true });
    expect(controller.view()).toEqual({ kind: 'pairing', phase: 'consent', codeHint: '7K••-••XP' });
    await controller.accept();
    expect(h.api.exchangeCalls[0]?.code).toBe(CODE);
  });

  it('explains a code that is not valid, without echoing it, and changes nothing', async () => {
    const { controller } = setup();
    const answer = await controller.submitCode('SECRET-0O1I');
    expect(answer).toMatchObject({ accepted: false });
    expect(answer.accepted ? '' : answer.message).toMatch(/no es un código de vinculación válido/);
    expect(JSON.stringify(answer)).not.toContain('SECRET');
    expect(controller.view()).toEqual({ kind: 'unpaired' });
  });

  it('refuses a typed code while a session is active', async () => {
    const { controller, h } = setup();
    await h.pair();
    const answer = await controller.submitCode(CODE);
    expect(answer).toMatchObject({ accepted: false });
    expect(answer.accepted ? '' : answer.message).toMatch(/ya hay una sesión activa/);
  });

  it('waits for the stored session to be restored before taking a typed code', async () => {
    const { controller, h } = setup();
    await h.storage.setDeviceKey({ publicKey: 'p', privateKey: 'k' });
    await h.storage.setSessionToken('stored-token');
    await h.storage.setSession(storedSession());
    const started = controller.start();
    const answer = controller.submitCode(CODE);
    await started;
    await expect(answer).resolves.toMatchObject({ accepted: false });
    expect(h.api.exchangeCalls).toHaveLength(0);
  });
});

async function storeSession(h: ReturnType<typeof setup>['h']): Promise<void> {
  await h.storage.setDeviceKey({ publicKey: 'p', privateKey: 'k' });
  await h.storage.setSessionToken('stored-token');
  await h.storage.setSession(storedSession());
}

async function storedEverything(h: ReturnType<typeof setup>['h']) {
  return {
    token: await h.storage.getSessionToken(),
    session: await h.storage.getSession(),
    key: await h.storage.getDeviceKey(),
  };
}

const RENEWED = success({ sessionToken: 'token-2', expiresAt: '2099-01-01T00:00:00Z' });

describe('SessionController: stored session at launch', () => {
  it.each([
    ['revoked', problem('session-revoked', 401)],
    ['expired', problem('session-expired', 401)],
    ['ended by a submit (token no longer valid)', problem('session-token-invalid', 401)],
    ['attempt closed', problem('attempt-not-active', 409)],
  ])(
    'discards a stored session the backend says is %s and returns to pairing',
    async (_n, answer) => {
      const { controller, views, notices, h } = setup();
      await storeSession(h);
      h.api.onRefresh(answer);

      await controller.start();

      expect(controller.view()).toEqual({ kind: 'unpaired' });
      expect(views.map((v) => v.kind)).toEqual(['active', 'lost', 'unpaired']);
      expect(await storedEverything(h)).toEqual({
        token: undefined,
        session: undefined,
        key: undefined,
      });
      expect(notices).toHaveLength(1);
      expect(notices[0]).toMatch(/ya había terminado/);
      expect(h.api.logoutCalls).toHaveLength(0);
      // The renewal timer of the dead session is gone: nothing else will ask the backend.
      expect(h.time.pendingDelays()).toEqual([]);
    },
  );

  it.each([
    ['a transient 503', problem('service-unavailable', 503)],
    ['rate limiting', problem('rate-limited', 429)],
    ['no network', networkDown],
  ])('keeps the stored session when the check fails for now (%s)', async (_n, answer) => {
    const { controller, notices, h } = setup();
    await storeSession(h);
    h.api.onRefresh(answer);

    await controller.start();

    expect(controller.view().kind).toBe('active');
    expect(notices).toEqual([]);
    expect(await storedEverything(h)).toMatchObject({ token: 'stored-token' });
  });

  it('keeps a stored session the backend confirms and renews it', async () => {
    const { controller, h } = setup();
    await storeSession(h);
    h.api.onRefresh(RENEWED);

    await controller.start();

    expect(controller.view().kind).toBe('active');
    expect(await h.storage.getSessionToken()).toBe('token-2');
  });
});

describe('SessionController: a code at launch over a stored session', () => {
  it('ends unpaired first and only then pairs the new link, in that order', async () => {
    const { controller, views, notices, h } = setup();
    await storeSession(h);
    h.api.onRefresh(problem('session-token-invalid', 401));

    const started = controller.start();
    controller.launch(LINK);
    await started;
    await h.flush();
    h.api.onExchange(success(exchangeResponse({ sessionToken: 'fresh-token' })));
    await controller.accept();

    // The held link waited for the check: never refused as active, never paired over the dead session.
    expect(views.map((v) => v.kind)).toEqual([
      'active',
      'lost',
      'unpaired',
      'pairing',
      'pairing',
      'active',
    ]);
    expect(notices.some((n) => /ya hay una sesión activa/.test(n))).toBe(false);
    expect(h.api.exchangeCalls.map((c) => c.code)).toEqual([CODE]);
    expect(await h.storage.getSessionToken()).toBe('fresh-token');
  });

  it('ends unpaired first and only then takes a code typed before the check finished', async () => {
    const { controller, views, h } = setup();
    await storeSession(h);
    h.api.onRefresh(problem('session-revoked', 401));

    const started = controller.start();
    const answer = controller.submitCode('7kq2-m9xp');
    await started;

    await expect(answer).resolves.toEqual({ accepted: true });
    expect(views.map((v) => v.kind).slice(0, 4)).toEqual(['active', 'lost', 'unpaired', 'pairing']);
    h.api.onExchange(success(exchangeResponse({ sessionToken: 'fresh-token' })));
    await controller.accept();
    expect(controller.view().kind).toBe('active');
  });

  it('waits for a slow check: the link is not refused while the verification is pending', async () => {
    const { controller, notices, h } = setup();
    await storeSession(h);
    let answerRefresh: () => void = () => undefined;
    h.api.refresh = () =>
      new Promise((resolve) => {
        answerRefresh = () => {
          resolve(problem('session-token-invalid', 401));
        };
      });

    const started = controller.start();
    controller.launch(LINK);
    await h.flush();
    expect(controller.view().kind).toBe('active');
    expect(notices).toEqual([]);

    answerRefresh();
    await started;
    await h.flush();
    expect(controller.view()).toMatchObject({ kind: 'pairing', phase: 'consent' });
    expect(notices.some((n) => /ya hay una sesión activa/.test(n))).toBe(false);
  });

  it('still refuses a link and a typed code when the stored session is live (unchanged)', async () => {
    const { controller, notices, h } = setup();
    await storeSession(h);
    h.api.onRefresh(RENEWED);

    const started = controller.start();
    controller.launch(LINK);
    const typed = controller.submitCode('7kq2-m9xp');
    await started;
    await h.flush();

    await expect(typed).resolves.toMatchObject({ accepted: false });
    expect(controller.view().kind).toBe('active');
    expect(notices.filter((n) => /ya hay una sesión activa/.test(n))).toHaveLength(1);
    expect(h.api.exchangeCalls).toHaveLength(0);
    expect(h.api.logoutCalls).toHaveLength(0);
    expect(await storedEverything(h)).toMatchObject({ token: 'token-2' });
  });
});

describe('SessionController: consent and exchange', () => {
  it('shows the consent text and exposes nothing but version and text', async () => {
    const { controller } = setup();
    controller.launch(LINK);
    const consent = await controller.consent();
    expect(Object.keys(consent).sort()).toEqual(['text', 'version']);
    expect(consent.version).toBe('2026-1');
  });

  it('decline sends nothing and ends the flow', () => {
    const { controller, h } = setup();
    controller.launch(LINK);
    expect(controller.decline()).toEqual({ kind: 'unpaired' });
    expect(h.api.exchangeCalls).toHaveLength(0);
  });

  it('accept exchanges the code and ends active', async () => {
    const { controller, h } = setup();
    h.api.onExchange(success(exchangeResponse()));
    controller.launch(LINK);
    const view = await controller.accept();
    expect(view.kind).toBe('active');
    expect(view).toMatchObject({ branch: 'main' });
    expect(h.api.exchangeCalls[0]?.code).toBe(CODE);
  });

  it('refuses to accept before the requirement checks passed, without calling the backend', async () => {
    const { controller, h } = setup({ checksPassed: false });
    controller.launch(LINK);
    await expect(controller.accept()).rejects.toThrow(/checks/);
    expect(h.api.exchangeCalls).toHaveLength(0);
  });

  it('shows the failure of an expired code in the unpaired view', async () => {
    const { controller, h } = setup();
    h.api.onExchange(problem('pairing-code-invalid', 401));
    controller.launch(LINK);
    const view = await controller.accept();
    expect(view).toMatchObject({ kind: 'unpaired', failure: { type: 'pairing-code-invalid' } });
  });

  it('words a failure that is on screen in the language chosen after it happened', async () => {
    const { controller, h } = setup();
    h.api.onExchange(problem('pairing-code-invalid', 401));
    controller.launch(LINK);
    await controller.accept();
    try {
      setMessageLocale('en');
      const view = controller.view();
      const failure = view.kind === 'unpaired' ? view.failure : undefined;
      expect(failure?.message).toMatch(/^This linking code no longer works/);
      // Plain data, as it crosses the IPC: the text is a value, not a getter.
      expect(Object.getOwnPropertyDescriptor(failure, 'message')).toHaveProperty('value');
    } finally {
      setMessageLocale('es');
    }
  });
});

describe('SessionController: session', () => {
  it('maps a lost session to a view with the student text and keeps the token away', async () => {
    const { controller, h } = setup();
    await h.pair();
    h.api.onRefresh(problem('session-revoked', 401));
    await h.session.keeper.refreshNow();
    const view = controller.view();
    expect(view).toMatchObject({ kind: 'lost', reason: 'revoked' });
    expect(view.kind === 'lost' ? view.message : '').toMatch(/[Aa]brí la página del desafío/);
    expect(JSON.stringify(view)).not.toContain('token-1');
  });

  it('logs out through the core and returns what happened', async () => {
    const { controller, h } = setup();
    h.api.onLogout(success(null));
    await h.pair();
    await expect(controller.logout()).resolves.toEqual({ backendNotified: true, wiped: true });
    expect(controller.view()).toEqual({ kind: 'unpaired' });
  });

  it('reattaches to a stored session at start', async () => {
    const { controller, h } = setup();
    await h.storage.setDeviceKey({ publicKey: 'p', privateKey: 'k' });
    await h.storage.setSessionToken('stored-token');
    await h.storage.setSession(storedSession());
    await controller.start();
    expect(controller.view().kind).toBe('active');
    expect(await controller.pairedSession()).toMatchObject({ aiPolicy: 'SOCRATIC_TUTOR' });
  });

  it('hands the repository provisioner a token accessor that renews and ends with the session (DSK-018)', async () => {
    const { controller, h } = setup();
    await h.pair();
    await expect(controller.tokens.token(1_000)).resolves.toBe('token-1');
    h.api.onLogout(success(null));
    await controller.logout();
    await expect(controller.tokens.token(1_000)).rejects.toThrow(/session has ended/i);
  });

  it('verifies the session against the server: standing, lost and gone', async () => {
    const standing = setup();
    await standing.h.pair();
    standing.h.api.onRefresh(
      success({ sessionToken: 'token-2', expiresAt: '2099-01-01T00:00:00Z' }),
    );
    await expect(standing.controller.verifySession()).resolves.toBe('active');

    const lost = setup();
    await lost.h.pair();
    lost.h.api.onRefresh(problem('session-revoked', 401));
    await expect(lost.controller.verifySession()).resolves.toBe('ended');

    const gone = setup();
    await expect(gone.controller.verifySession()).resolves.toBe('ended');
  });

  it('ends the session as lost when the repository provisioner learned it is over (M3, DSK-018)', async () => {
    const { controller, h } = setup();
    await h.pair();
    expect(controller.view().kind).toBe('active');
    await controller.markSessionLost();
    const view = controller.view();
    expect(view).toMatchObject({ kind: 'lost', reason: 'token-invalid' });
    // The student is offered to open the web, with the lost-session text and no secret.
    expect(view.kind === 'lost' ? view.message : '').toMatch(/[Aa]brí la página del desafío/);
    expect(JSON.stringify(view)).not.toContain('token-1');
    await expect(controller.tokens.token(1_000)).rejects.toThrow(/session has ended/i);
  });

  it('maps every non lost state to itself', () => {
    expect(toSessionView({ kind: 'unpaired' })).toEqual({ kind: 'unpaired' });
    expect(toSessionView({ kind: 'blocked', appVersion: '1.0.0' })).toEqual({
      kind: 'blocked',
      appVersion: '1.0.0',
    });
  });
});

describe('consent requirements gate', () => {
  it('refuses direct consent access before successful requirement checks', async () => {
    const { controller, h } = setup({ checksPassed: false });
    controller.launch(LINK);
    await expect(controller.consent()).rejects.toThrow(/requirement checks/i);
    expect(h.api.exchangeCalls).toEqual([]);
  });
});

describe('SessionController: device proof of a submit (S3-HU16)', () => {
  it('signs the submit with the device key of the paired session', async () => {
    const { controller, h } = setup();
    await h.pair();
    const key = await h.storage.getDeviceKey();
    const sessionId = (await h.storage.getSession())?.sessionId ?? '';

    const proof = await controller.signSubmit(sessionId);

    expect(proof?.sessionId).toBe(sessionId);
    expect(proof?.signature).toBe(
      `signature(${key?.privateKey ?? ''})[tpi-assessment-submit\n${sessionId}\n${proof?.signedAt ?? ''}]`,
    );
  });

  it('gives no proof once the device key is gone', async () => {
    const { controller } = setup();

    await expect(controller.signSubmit('session-a')).resolves.toBeUndefined();
  });

  it('gives no proof for a session other than the paired one', async () => {
    const { controller, h } = setup();
    await h.pair();

    await expect(controller.signSubmit('another-session')).resolves.toBeUndefined();
  });

  it('signs with the server time a refused proof taught it', async () => {
    const { controller, h } = setup();
    await h.pair();
    const sessionId = (await h.storage.getSession())?.sessionId ?? '';
    // The server is 10 minutes ahead of this computer.
    const serverDateMs = h.session.serverClock.nowMs() + 10 * 60_000;

    controller.observeServerTime(serverDateMs);
    const proof = await controller.signSubmit(sessionId);

    expect(Date.parse(proof?.signedAt ?? '')).toBeGreaterThanOrEqual(serverDateMs);
  });
});

describe('SessionController: the signing identity of the telemetry agent', () => {
  it('hands the agent the identity of the paired session, and never the session token', async () => {
    const { controller, h } = setup();
    const key = createNodeDeviceCrypto().generateKeyPair();
    const keyId = keyIdOf(key.publicKey);
    await h.storage.setDeviceKey(key);
    await h.storage.setSessionToken('stored-token');
    await h.storage.setSession(storedSession({ sessionId: 'session-a', keyId }));

    const credentials = await controller.telemetryCredentials();

    expect(credentials).toMatchObject({
      sessionId: 'session-a',
      keyId,
      privateKeyPkcs8Base64: key.privateKey,
    });
    expect(credentials?.heartbeatIntervalSec).toBe(storedSession().heartbeatIntervalSec);
    expect(JSON.stringify(credentials)).not.toContain('stored-token');
  });

  it('hands the agent the consent version of the session so it can gate what the consent discloses', async () => {
    const { controller, h } = setup();
    const key = createNodeDeviceCrypto().generateKeyPair();
    const keyId = keyIdOf(key.publicKey);
    await h.storage.setDeviceKey(key);
    await h.storage.setSession(
      storedSession({ sessionId: 'session-a', keyId, consentVersion: '4' }),
    );

    expect((await controller.telemetryCredentials())?.consentVersion).toBe('4');
  });

  it('leaves the consent version out when the paired build did not keep it', async () => {
    const { controller, h } = setup();
    const key = createNodeDeviceCrypto().generateKeyPair();
    const keyId = keyIdOf(key.publicKey);
    await h.storage.setDeviceKey(key);
    await h.storage.setSession(storedSession({ sessionId: 'session-a', keyId }));

    expect(await controller.telemetryCredentials()).not.toHaveProperty('consentVersion');
  });

  it('gives no identity when the device key is gone', async () => {
    const { controller, h } = setup();
    await h.storage.setSession(storedSession({ sessionId: 'session-a' }));

    await expect(controller.telemetryCredentials()).resolves.toBeUndefined();
  });

  it('gives no identity when there is no stored session', async () => {
    const { controller, h } = setup();
    const key = createNodeDeviceCrypto().generateKeyPair();
    await h.storage.setDeviceKey(key);

    await expect(controller.telemetryCredentials()).resolves.toBeUndefined();
  });

  it('refuses a key that does not match the paired session', async () => {
    const { controller, h } = setup();
    const key = createNodeDeviceCrypto().generateKeyPair();
    await h.storage.setDeviceKey(key);
    await h.storage.setSession(storedSession({ sessionId: 'session-a', keyId: 'f'.repeat(64) }));

    await expect(controller.telemetryCredentials()).rejects.toThrow(
      /does not match the paired session/,
    );
  });

  it('reads the session token for the telemetry transport', async () => {
    const { controller, h } = setup();
    await h.storage.setSessionToken('stored-token');

    await expect(controller.sessionToken()).resolves.toBe('stored-token');
  });
});

describe('SessionController: notices', () => {
  it('stops notifying a listener that unsubscribed', () => {
    const { controller } = setup();
    const heard: string[] = [];
    const off = controller.onNotice((message) => heard.push(message));

    controller.launch('tpi-assessment://pair?code=bad');
    expect(heard).toHaveLength(1);

    off();
    controller.launch('tpi-assessment://pair?code=bad');

    expect(heard).toHaveLength(1);
  });
});

describe('toSessionView', () => {
  it('maps a lost session without a session id to a view without one', () => {
    const view = toSessionView({ kind: 'lost', reason: 'revoked' });

    expect(view).toMatchObject({ kind: 'lost', reason: 'revoked' });
    expect('sessionId' in view).toBe(false);
  });

  it('keeps the session id of a lost session that still has one', () => {
    const view = toSessionView({ kind: 'lost', reason: 'revoked', sessionId: 'session-a' });

    expect(view).toMatchObject({ kind: 'lost', reason: 'revoked', sessionId: 'session-a' });
  });
});

describe('SessionController: a stored session that already submitted its attempt', () => {
  it('unlinks it at launch even though the backend still renews it, with a clear notice', async () => {
    const stored = storedSession();
    const { controller, notices, h } = setup({ submitted: [stored.sessionId] });
    await storeSession(h);
    h.api.onRefresh(RENEWED);

    await controller.start();

    expect(controller.view()).toEqual({ kind: 'unpaired' });
    expect(notices).toHaveLength(1);
    expect(notices[0]).toMatch(/ya fue entregado/);
    expect(await storedEverything(h)).toEqual({
      token: undefined,
      session: undefined,
      key: undefined,
    });
  });

  it('never emits an active view nor renews the token for a submitted session', async () => {
    const { controller, views, h } = setup({ submitted: [storedSession().sessionId] });
    await storeSession(h);
    h.api.onRefresh(RENEWED);
    const states: string[] = [];
    controller.state.subscribe((state) => states.push(state.kind));

    await controller.start();

    // The setup orchestrator observes the state: `active` would start preparing a closed attempt.
    expect(views.map((v) => v.kind)).not.toContain('active');
    expect(states).not.toContain('active');
    // No network refresh: the check happens before the renewal that would rotate the token.
    expect(h.api.refreshCalls).toHaveLength(0);
    expect(controller.view()).toEqual({ kind: 'unpaired' });
  });

  it('redeems a new link instead of resuming the submitted session', async () => {
    const { controller, views, notices, h } = setup({ submitted: [storedSession().sessionId] });
    await storeSession(h);
    h.api.onRefresh(RENEWED);

    const started = controller.start();
    controller.launch(LINK);
    await started;
    await h.flush();
    h.api.onExchange(success(exchangeResponse({ sessionToken: 'fresh-token' })));
    await controller.accept();

    expect(views.map((v) => v.kind)).toContain('unpaired');
    expect(notices.some((n) => /ya hay una sesión activa/.test(n))).toBe(false);
    expect(h.api.exchangeCalls.map((c) => c.code)).toEqual([CODE]);
    expect(await h.storage.getSessionToken()).toBe('fresh-token');
  });

  it('discards it when a code is typed after the app was already running', async () => {
    const submitted: string[] = [];
    const { controller, h } = setup({ submitted });
    await storeSession(h);
    h.api.onRefresh(RENEWED);
    await controller.start();
    expect(controller.view().kind).toBe('active');

    // The attempt is submitted while the app stays open, and the student pastes a new code.
    submitted.push(storedSession().sessionId);
    await expect(controller.submitCode('7kq2-m9xp')).resolves.toEqual({ accepted: true });
    expect(controller.view().kind).toBe('pairing');
  });

  it('after "Cerrar sesión" of a submitted session the next code is redeemed and nothing is resumed', async () => {
    const { controller, views, h } = setup({ submitted: [storedSession().sessionId] });
    await storeSession(h);
    h.api.onRefresh(RENEWED);
    h.api.onLogout(success(null));

    await controller.logout();
    expect(controller.view()).toEqual({ kind: 'unpaired' });
    expect(await storedEverything(h)).toEqual({
      token: undefined,
      session: undefined,
      key: undefined,
    });

    // A relaunch finds nothing to restore, and the new code pairs.
    await controller.start();
    controller.launch(LINK);
    await h.flush();
    h.api.onExchange(success(exchangeResponse({ sessionToken: 'fresh-token' })));
    await controller.accept();
    expect(controller.view().kind).toBe('active');
    expect(views.map((v) => v.kind)).not.toContain('lost');
    expect(h.api.exchangeCalls.map((c) => c.code)).toEqual([CODE]);
  });

  it('keeps a session that did not submit', async () => {
    const { controller, notices, h } = setup({ submitted: ['another-session'] });
    await storeSession(h);
    h.api.onRefresh(RENEWED);

    await controller.start();

    expect(controller.view().kind).toBe('active');
    expect(notices).toEqual([]);
  });
});

describe('SessionController: a new code after the attempt closed on the server (D-01)', () => {
  it('aNewCodeReplacesTheSessionOfASubmittedAttempt', async () => {
    const calls: string[] = [];
    const { controller, notices, h } = setup({ closeReason: 'SUBMIT', calls });
    await storeSession(h);
    h.api.onRefresh(RENEWED);
    h.api.onLogout(success(null));
    await controller.start();
    expect(controller.view().kind).toBe('active');

    await expect(controller.submitCode('7kq2-m9xp')).resolves.toEqual({ accepted: true });

    expect(controller.view().kind).toBe('pairing');
    expect(calls).toEqual([
      `status:${storedSession().sessionId}`,
      `flush:${storedSession().sessionId}`,
    ]);
    expect(notices.some((n) => /ya hay una sesión activa/.test(n))).toBe(false);
    h.api.onExchange(success(exchangeResponse({ sessionToken: 'fresh-token' })));
    await controller.accept();
    expect(h.api.exchangeCalls.map((c) => c.code)).toEqual([CODE]);
    expect(await h.storage.getSessionToken()).toBe('fresh-token');
  });

  it('a TIMEOUT close also frees the session for a link', async () => {
    const { controller, h } = setup({ closeReason: 'TIMEOUT' });
    await storeSession(h);
    h.api.onRefresh(RENEWED);
    h.api.onLogout(success(null));
    await controller.start();

    controller.launch(LINK);
    await vi.waitFor(() => {
      expect(controller.view().kind).toBe('pairing');
    });
  });

  it('aNewCodeWhileTheAttemptIsInProgressIsStillRefused', async () => {
    for (const unreachable of [false, true]) {
      const calls: string[] = [];
      const { controller, h } = setup({ closeReason: null, unreachable, calls });
      await storeSession(h);
      h.api.onRefresh(RENEWED);
      await controller.start();

      const result = await controller.submitCode('7kq2-m9xp');

      expect(result.accepted).toBe(false);
      expect(controller.view().kind).toBe('active');
      expect(calls.some((c) => c.startsWith('flush:'))).toBe(false);
    }
  });
});

describe('SessionController: the attempt inside the deadline-only upload window', () => {
  // The harness clock starts at 2026-10-03T12:00:00Z: one window is still ahead, the other closed.
  const OPEN_UNTIL = '2026-10-03T12:05:00.000Z';
  const CLOSED_UNTIL = '2026-10-03T11:55:00.000Z';

  async function startWith(
    options: Parameters<typeof setup>[0],
  ): Promise<ReturnType<typeof setup>> {
    const harness = setup(options);
    await storeSession(harness.h);
    harness.h.api.onRefresh(RENEWED);
    harness.h.api.onLogout(success(null));
    await harness.controller.start();
    return harness;
  }

  it.each([
    ['a TIMEOUT close', { closeReason: 'TIMEOUT' }],
    ['an EXPIRED session', { closeReason: null, sessionState: 'EXPIRED' }],
  ] as const)(
    'keeps the stored session on %s while the window is still open and no receipt exists',
    async (_name, status) => {
      const calls: string[] = [];
      const { controller, h } = await startWith({
        ...status,
        deadlineUploadUntil: OPEN_UNTIL,
        calls,
      });

      controller.launch(LINK);
      await vi.waitFor(() => {
        expect(calls).toContain(`status:${storedSession().sessionId}`);
      });

      expect(controller.view().kind).toBe('active');
      expect(calls.some((c) => c.startsWith('flush:'))).toBe(false);
      expect(h.api.logoutCalls).toEqual([]);
    },
  );

  it('keeps legacy EXPIRED handling when no deadline upload window was negotiated', async () => {
    const calls: string[] = [];
    const { controller, h } = await startWith({
      closeReason: null,
      sessionState: 'EXPIRED',
      calls,
    });

    controller.launch(LINK);
    await vi.waitFor(() => {
      expect(calls).toContain(`status:${storedSession().sessionId}`);
    });

    expect(controller.view().kind).toBe('active');
    expect(h.api.logoutCalls).toEqual([]);
  });

  it('discards the session after the receipt wait has ended', async () => {
    const { controller, notices, h } = await startWith({
      closeReason: 'TIMEOUT',
      deadlineUploadUntil: CLOSED_UNTIL,
    });

    controller.launch(LINK);
    await vi.waitFor(() => {
      expect(controller.view().kind).toBe('pairing');
    });
    expect(notices.some((n) => /intento anterior/i.test(n))).toBe(true);
    expect(h.api.logoutCalls).toHaveLength(1);
  });

  it('discards the session when a receipt already exists', async () => {
    const { controller, h } = await startWith({
      closeReason: 'TIMEOUT',
      deadlineUploadUntil: OPEN_UNTIL,
      submission: { mode: 'AUTO_DEADLINE', submittedSha: 'a'.repeat(40) },
    });

    controller.launch(LINK);
    await vi.waitFor(() => {
      expect(controller.view().kind).toBe('pairing');
    });
    expect(h.api.logoutCalls).toHaveLength(1);
  });

  it('still frees the session on a manual SUBMIT inside the window', async () => {
    const { controller, h } = await startWith({
      closeReason: 'SUBMIT',
      deadlineUploadUntil: OPEN_UNTIL,
    });

    controller.launch(LINK);
    await vi.waitFor(() => {
      expect(controller.view().kind).toBe('pairing');
    });
    expect(h.api.logoutCalls).toHaveLength(1);
  });
});

describe('SessionController: device proof of the deadline-only upload', () => {
  it('signs the attempt, the paired session and the sealed commit with the device key', async () => {
    const { controller, h } = setup();
    await h.pair();
    const key = await h.storage.getDeviceKey();
    const stored = await h.storage.getSession();
    const sealed = {
      attemptId: 'attempt-a',
      sessionId: stored?.sessionId ?? '',
      commitSha: 'a'.repeat(40),
    };

    const proof = await controller.signDeadlineUpload(sealed);

    expect(proof?.sessionId).toBe(sealed.sessionId);
    expect(proof?.commitSha).toBe(sealed.commitSha);
    expect(proof?.signature).toBe(
      `signature(${key?.privateKey ?? ''})[tpi-assessment-deadline-upload\n${sealed.attemptId}\n${sealed.sessionId}\n${sealed.commitSha}\n${proof?.signedAt ?? ''}]`,
    );
  });

  it('gives no proof for a replaced session or without a key', async () => {
    const { controller, h } = setup();
    await h.pair();
    const stored = await h.storage.getSession();

    await expect(
      controller.signDeadlineUpload({
        attemptId: 'attempt-a',
        sessionId: 'another-session',
        commitSha: 'b'.repeat(40),
      }),
    ).resolves.toBeUndefined();

    await h.storage.clearDeviceKey();
    await expect(
      controller.signDeadlineUpload({
        attemptId: 'attempt-a',
        sessionId: stored?.sessionId ?? '',
        commitSha: 'b'.repeat(40),
      }),
    ).resolves.toBeUndefined();
  });
});
