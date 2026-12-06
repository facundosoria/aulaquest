import { randomUUID } from 'node:crypto';
import {
  exchangeRequestToWire,
  exchangeResponseFromWire,
  refreshSigningText,
  submitRequestToWire,
  submitSigningText,
} from '@tpi/contracts';
import { createAssessmentSession } from '@tpi/core';
import {
  createFakeTime,
  createMemoryStorage,
  type FakeTime,
} from '../../packages/core/src/testing/fakes';
import { createNodeDeviceCrypto } from '../../apps/desktop/src/main/adapters/node-device-crypto';
import { createHttpSessionApi } from '../../apps/desktop/src/main/adapters/session-api-http';
import { createConsentText } from '../../apps/desktop/src/main/consent-text';
import { createMockServer, type MockServer, type MockServerOptions } from '../src/server';

const running: MockServer[] = [];

/** Starts a mock on a free port; `stopAllMocks` closes every one a test started. */
export async function startMock(options: MockServerOptions = {}): Promise<MockServer> {
  const mock = createMockServer({ port: 0, ...options });
  await mock.listen();
  running.push(mock);
  return mock;
}

export async function stopAllMocks(): Promise<void> {
  await Promise.all(running.splice(0).map((mock) => mock.close()));
}

export interface RawResponse {
  readonly status: number;
  readonly headers: Headers;
  readonly json: Record<string, unknown> | undefined;
  readonly text: string;
}

/** A raw HTTP call to the mock, with the contract header unless told otherwise. */
export async function http(
  mock: MockServer,
  method: string,
  path: string,
  options: { body?: unknown; rawBody?: string; headers?: Record<string, string> } = {},
): Promise<RawResponse> {
  const body =
    options.rawBody ?? (options.body === undefined ? undefined : JSON.stringify(options.body));
  const response = await fetch(`${mock.baseUrl()}${path}`, {
    method,
    headers: {
      ...(body === undefined ? {} : { 'Content-Type': 'application/json' }),
      'X-Assessment-Contract': '1.0',
      ...options.headers,
    },
    ...(body === undefined ? {} : { body }),
  });
  const text = await response.text();
  let json: Record<string, unknown> | undefined;
  try {
    json = JSON.parse(text) as Record<string, unknown>;
  } catch {
    json = undefined;
  }
  return { status: response.status, headers: response.headers, json, text };
}

/** What `GET /__mock/state` returns: no token, no hash, no key. */
export interface MockStateView {
  readonly mode: string;
  readonly clockOffsetMs: number;
  readonly serverTime: string;
  readonly sessions: readonly {
    readonly sessionId: string;
    readonly attemptId: string;
    readonly state: string;
    readonly keyId: string;
    readonly installId: string;
    readonly tokenExpiresAt: string;
    readonly lastRefreshSignedAt: string | null;
  }[];
  readonly events: readonly {
    readonly sessionId: string;
    readonly type: string;
    readonly payload: Record<string, string>;
  }[];
}

export async function mockState(mock: MockServer): Promise<MockStateView> {
  return (await http(mock, 'GET', '/__mock/state')).json as unknown as MockStateView;
}

/** The 201 body of an exchange, as far as the tests look at it. */
export interface ExchangeBodyView {
  readonly sessionId: string;
  readonly sessionToken: string;
  readonly expiresAt: string;
  readonly keyId: string;
  readonly heartbeatIntervalSec: number;
  readonly repo: { readonly url: string; readonly branch: string };
  readonly stack: { readonly toolchains: readonly { readonly alias: string }[] };
  readonly aiPolicy: string;
  readonly limits: Record<string, number>;
}

/** The only element of a list the test expects to have at least one element. */
export function only<T>(items: readonly T[]): T {
  const [item] = items;
  if (item === undefined) {
    throw new Error('Expected at least one element');
  }
  return item;
}

/** Maps a raw exchange body (snake wire) to the camelCase view the tests read. */
export function exchangeView(response: RawResponse): ExchangeBodyView | undefined {
  return response.json === undefined
    ? undefined
    : (exchangeResponseFromWire(response.json) as ExchangeBodyView);
}

export const slugOf = (response: RawResponse): string | undefined =>
  typeof response.json?.['type'] === 'string'
    ? response.json['type'].replace('https://tpi.utn.frc/errors/', '')
    : undefined;

export const BASE = '/api/practical-challenge';
export const SESSIONS = `${BASE}/public/assessment/sessions`;
export const PRIVATE_SESSIONS = `${BASE}/assessment/sessions`;

const crypto = createNodeDeviceCrypto();

export interface RawDevice {
  readonly publicKey: string;
  readonly installId: string;
  /** Signs a renewal exactly like the app does. */
  signRefresh(sessionId: string, signedAt: string): string;
  /** Signs a logout exactly like the app does. */
  signLogout(sessionId: string, signedAt: string): string;
  /** Signs a submit exactly like the app does (S3-HU16). */
  signSubmit(sessionId: string, signedAt: string): string;
  /** The wire body of a submit signed now (S3-HU16), as the app sends it. */
  submitBody(sessionId: string, signedAt?: string): Record<string, unknown>;
  /** The body of a valid exchange for `code`. */
  exchangeBody(code: string): Record<string, unknown>;
}

/** A device that talks to the mock without the app: a real Ed25519 key and a valid exchange body. */
export function newRawDevice(): RawDevice {
  const key = crypto.generateKeyPair();
  const installId = randomUUID();
  return {
    publicKey: key.publicKey,
    installId,
    signRefresh: (sessionId, signedAt) =>
      crypto.sign(key.privateKey, refreshSigningText(sessionId, signedAt)),
    signLogout: (sessionId, signedAt) =>
      crypto.sign(key.privateKey, `tpi-assessment-logout\n${sessionId}\n${signedAt}`),
    signSubmit: (sessionId, signedAt) =>
      crypto.sign(key.privateKey, submitSigningText(sessionId, signedAt)),
    submitBody: (sessionId, signedAt = new Date().toISOString()) =>
      submitRequestToWire({
        sessionId,
        signedAt,
        signature: crypto.sign(key.privateKey, submitSigningText(sessionId, signedAt)),
      }),
    // The raw device speaks the WIRE: snake_case, as the org convention requires.
    exchangeBody: (code) =>
      exchangeRequestToWire({
        code,
        devicePublicKey: key.publicKey,
        installId,
        consent: {
          version: '2026-1',
          acceptedAt: new Date().toISOString(),
          textHash: 'a'.repeat(64),
        },
        appVersion: '1.0.0',
        os: 'Test OS',
      }),
  };
}

export interface RawSession {
  readonly sessionId: string;
  readonly token: string;
  readonly expiresAt: string;
  readonly device: RawDevice;
}

/** Issues a code and exchanges it with a fresh raw device. */
export async function pairRaw(mock: MockServer, attemptId?: string): Promise<RawSession> {
  const device = newRawDevice();
  const { code } = mock.issuePairingCode(attemptId);
  const response = await http(mock, 'POST', SESSIONS, { body: device.exchangeBody(code) });
  if (response.status !== 201 || response.json === undefined) {
    throw new Error(`exchange failed with ${response.status}`);
  }
  const view = exchangeResponseFromWire(response.json) as Record<string, unknown>;
  return {
    sessionId: view['sessionId'] as string,
    token: view['sessionToken'] as string,
    expiresAt: view['expiresAt'] as string,
    device,
  };
}

export interface ClientOptions {
  readonly random?: () => number;
  /** Replaces `fetch` in the HTTP adapter, e.g. to capture the requests. */
  readonly fetch?: typeof fetch;
  /** Request timeout of the HTTP adapter; short values make a held request time out quickly. */
  readonly timeoutMs?: number;
  /** The keychain of an earlier client: the app restarted on the same computer. */
  readonly storage?: ReturnType<typeof createMemoryStorage>;
}

/**
 * The real app logic (core + adapters + real crypto) pointed at the mock. Timers and clocks are
 * driven by `time`; pass the SAME `time` to the mock (see `startWorld`) so that advancing it moves
 * both sides together, as it would in real life.
 */
export function newClient(
  mock: MockServer,
  time: FakeTime = createFakeTime(Date.now()),
  options: ClientOptions = {},
) {
  const storage = options.storage ?? createMemoryStorage();
  const warnings: string[] = [];
  const session = createAssessmentSession({
    api: createHttpSessionApi({
      baseUrl: mock.baseUrl(),
      ...(options.fetch === undefined ? {} : { fetch: options.fetch }),
      ...(options.timeoutMs === undefined ? {} : { timeoutMs: options.timeoutMs }),
    }),
    storage,
    crypto,
    consentText: createConsentText({ version: '2026-1', text: 'Consent text of the mock tests.' }),
    clock: time.clock,
    schedule: time.schedule,
    random: options.random ?? (() => 0),
    newInstallId: () => randomUUID(),
    appVersion: '1.0.0',
    os: 'Test OS',
    onWarning: (message) => warnings.push(message),
  });
  return { session, storage, time, warnings };
}

/** A mock and clients that share one controllable clock. */
export async function startWorld(options: MockServerOptions = {}) {
  const time = createFakeTime(Date.now());
  const mock = await startMock({ clock: () => time.clock.nowMs(), ...options });
  return {
    mock,
    time,
    client: (clientOptions: ClientOptions = {}) => newClient(mock, time, clientOptions),
  };
}
