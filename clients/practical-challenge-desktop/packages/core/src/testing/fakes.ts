/**
 * Fakes for the session use cases: a controllable clock and scheduler, in-memory secure storage, a
 * scripted session API and a deterministic device crypto. Used by the unit tests of the core and by
 * the headless pairing demo. Not part of the production build.
 */
import {
  exchangeResponseFromWire,
  exchangeResponseSchema,
  type ExchangeRequest,
  type ExchangeResponse,
  type RefreshRequest,
  type RefreshResponse,
} from '@tpi/contracts';
import { fixtures } from '../../../../mock-server/fixtures';
import type { Clock } from '../ports/clock';
import type { ConsentDocument, ConsentTextPort } from '../ports/consent-text';
import type { DeviceCryptoPort } from '../ports/device-crypto';
import type { Schedule } from '../ports/scheduler';
import type { DeviceKeyPair, SecureStoragePort, StoredSession } from '../ports/secure-storage';
import type { SessionApiPort, SessionApiResult, SessionCredentials } from '../ports/session-api';

export interface FakeTime {
  readonly clock: Clock;
  readonly schedule: Schedule;
  /** Moves both clocks forward, firing the timers that fall due, in order. */
  advance(ms: number): void;
  /** Moves only the wall clock, like a student changing the PC clock. */
  jumpWallClock(ms: number): void;
  /** Delays of the timers still waiting, sorted. */
  pendingDelays(): number[];
}

export function createFakeTime(startWallMs = Date.UTC(2026, 9, 3, 12, 0, 0)): FakeTime {
  let wall = startWallMs;
  let mono = 1_000;
  let nextId = 0;
  const timers = new Map<number, { due: number; callback: () => void }>();

  const nextDue = (limit: number): [number, { due: number; callback: () => void }] | undefined => {
    let best: [number, { due: number; callback: () => void }] | undefined;
    for (const entry of timers) {
      if (entry[1].due <= limit && (best === undefined || entry[1].due < best[1].due)) {
        best = entry;
      }
    }
    return best;
  };

  return {
    clock: { nowMs: () => wall, monotonicMs: () => mono },
    schedule: (callback, delayMs) => {
      const id = nextId++;
      timers.set(id, { due: mono + Math.max(0, delayMs), callback });
      return () => {
        timers.delete(id);
      };
    },
    advance(ms) {
      const target = mono + ms;
      for (let due = nextDue(target); due !== undefined; due = nextDue(target)) {
        const [id, timer] = due;
        timers.delete(id);
        wall += timer.due - mono;
        mono = timer.due;
        timer.callback();
      }
      wall += target - mono;
      mono = target;
    },
    jumpWallClock(ms) {
      wall += ms;
    },
    pendingDelays: () => [...timers.values()].map((t) => t.due - mono).sort((a, b) => a - b),
  };
}

/** Lets every pending promise continuation run (the fakes resolve immediately). */
export async function flushPromises(): Promise<void> {
  for (let i = 0; i < 20; i++) {
    await Promise.resolve();
  }
}

export interface MemoryStorage extends SecureStoragePort {
  /** What is currently stored, for assertions. */
  readonly snapshot: () => {
    deviceKey: DeviceKeyPair | undefined;
    token: string | undefined;
    session: StoredSession | undefined;
    installId: string | undefined;
  };
  /** Makes every write fail, like a keychain that is not available. */
  failWrites: boolean;
  /** Names of the write operations received, in order. */
  readonly writes: string[];
}

export function createMemoryStorage(initial: { installId?: string } = {}): MemoryStorage {
  let deviceKey: DeviceKeyPair | undefined;
  let token: string | undefined;
  let session: StoredSession | undefined;
  let installId: string | undefined = initial.installId;
  const writes: string[] = [];
  const storage: MemoryStorage = {
    failWrites: false,
    writes,
    snapshot: () => ({ deviceKey, token, session, installId }),
    getDeviceKey: () => Promise.resolve(deviceKey),
    setDeviceKey: (key) => write('setDeviceKey', () => (deviceKey = key)),
    clearDeviceKey: () => write('clearDeviceKey', () => (deviceKey = undefined), true),
    getSessionToken: () => Promise.resolve(token),
    setSessionToken: (value) => write('setSessionToken', () => (token = value)),
    clearSessionToken: () => write('clearSessionToken', () => (token = undefined), true),
    getSession: () => Promise.resolve(session),
    setSession: (value) => write('setSession', () => (session = value)),
    clearSession: () => write('clearSession', () => (session = undefined), true),
    getInstallId: () => Promise.resolve(installId),
    setInstallId: (value) => write('setInstallId', () => (installId = value)),
  };

  function write(name: string, apply: () => unknown, isWipe = false): Promise<void> {
    if (storage.failWrites && !isWipe) {
      return Promise.reject(new Error('secure storage unavailable'));
    }
    writes.push(name);
    apply();
    return Promise.resolve();
  }
  return storage;
}

export function createFakeCrypto(): DeviceCryptoPort & { readonly generated: () => number } {
  let count = 0;
  return {
    generated: () => count,
    generateKeyPair: () => {
      count += 1;
      return { publicKey: `public-key-${count}`, privateKey: `private-key-${count}` };
    },
    sign: (privateKey, message) => `signature(${privateKey})[${message}]`,
  };
}

export function createFakeConsentText(overrides: Partial<ConsentDocument> = {}): ConsentTextPort {
  const document: ConsentDocument = {
    version: '2026-1',
    text: 'Consent text for tests.',
    textHash: 'c'.repeat(64),
    ...overrides,
  };
  return { current: () => Promise.resolve(document) };
}

type Reply<T> = SessionApiResult<T> | (() => Promise<SessionApiResult<T>>);

export interface ScriptedSessionApi extends SessionApiPort {
  readonly exchangeCalls: ExchangeRequest[];
  readonly refreshCalls: { credentials: SessionCredentials; request: RefreshRequest }[];
  readonly logoutCalls: { sessionId: string; request: RefreshRequest }[];
  /** Replies are consumed in order; the last one repeats. */
  onExchange(...replies: Reply<ExchangeResponse>[]): void;
  onRefresh(...replies: Reply<RefreshResponse>[]): void;
  onLogout(...replies: Reply<null>[]): void;
}

export function createScriptedSessionApi(): ScriptedSessionApi {
  const queues = {
    exchange: [] as Reply<ExchangeResponse>[],
    refresh: [] as Reply<RefreshResponse>[],
    logout: [] as Reply<null>[],
  };

  const next = async <T>(queue: Reply<T>[], name: string): Promise<SessionApiResult<T>> => {
    const reply = queue.length > 1 ? queue.shift() : queue[0];
    if (reply === undefined) {
      throw new Error(`No scripted reply for ${name}`);
    }
    return typeof reply === 'function' ? reply() : reply;
  };

  const api: ScriptedSessionApi = {
    exchangeCalls: [],
    refreshCalls: [],
    logoutCalls: [],
    onExchange: (...replies) => {
      queues.exchange = replies;
    },
    onRefresh: (...replies) => {
      queues.refresh = replies;
    },
    onLogout: (...replies) => {
      queues.logout = replies;
    },
    exchange: (request) => {
      api.exchangeCalls.push(request);
      return next(queues.exchange, 'exchange');
    },
    refresh: (credentials, request) => {
      api.refreshCalls.push({ credentials, request });
      return next(queues.refresh, 'refresh');
    },
    logout: (sessionId, request) => {
      api.logoutCalls.push({ sessionId, request });
      return next(queues.logout, 'logout');
    },
  };
  return api;
}

/**
 * The shared WIRE fixture (`mock-server/fixtures/exchange-response.valid.json`, snake_case), mapped
 * to the camelCase model with the contract schema, so the unit tests of the core run on the same
 * body as the contracts, the HTTP adapter and the mock server tests.
 */
const SHARED_EXCHANGE_RESPONSE = exchangeResponseSchema.parse(
  exchangeResponseFromWire(fixtures.exchangeResponse.valid),
);

/**
 * A valid exchange response: the shared fixture with the two values the tests of the core steer by,
 * the first session token and an expiry of 30 minutes after the fake clock's start, written as an
 * ISO instant with milliseconds (the form the app stores and shows).
 */
export function exchangeResponse(overrides: Partial<ExchangeResponse> = {}): ExchangeResponse {
  return {
    ...SHARED_EXCHANGE_RESPONSE,
    sessionToken: 'token-1',
    expiresAt: new Date(SHARED_EXCHANGE_RESPONSE.expiresAt).toISOString(),
    ...overrides,
  };
}

/** What is kept of an exchange: the response without its token. */
export function storedSession(overrides: Partial<StoredSession> = {}): StoredSession {
  const full: Partial<ExchangeResponse> = exchangeResponse();
  delete full.sessionToken;
  return { ...(full as StoredSession), ...overrides };
}

export const problem = (
  slug: string,
  status: number,
  extra: { retryAfterSec?: number; serverDateMs?: number } = {},
): SessionApiResult<never> => ({
  ok: false,
  error: {
    kind: 'problem',
    status,
    slug,
    ...(extra.retryAfterSec === undefined ? {} : { retryAfterSec: extra.retryAfterSec }),
  },
  ...(extra.serverDateMs === undefined ? {} : { serverDateMs: extra.serverDateMs }),
});

/** An error answered by nginx or a proxy: a status and maybe `Retry-After`, but no problem+json body. */
export const bareStatus = (
  status: number,
  extra: { retryAfterSec?: number } = {},
): SessionApiResult<never> => ({
  ok: false,
  error: {
    kind: 'problem',
    status,
    ...(extra.retryAfterSec === undefined ? {} : { retryAfterSec: extra.retryAfterSec }),
  },
});

export const networkDown: SessionApiResult<never> = {
  ok: false,
  error: { kind: 'network', timedOut: false },
};

export const success = <T>(value: T, serverDateMs?: number): SessionApiResult<T> => ({
  ok: true,
  value,
  ...(serverDateMs === undefined ? {} : { serverDateMs }),
});
