import type { DeadlineUploadRequestBody, SubmitRequestBody } from '@tpi/contracts';
import type { Clock } from './ports/clock';
import type { ConsentTextPort } from './ports/consent-text';
import type { DeviceCryptoPort } from './ports/device-crypto';
import type { Schedule } from './ports/scheduler';
import type { SecureStoragePort } from './ports/secure-storage';
import type { SessionApiPort } from './ports/session-api';
import type { BackoffPolicy } from './backoff';
import { createLogout, type Logout } from './logout';
import { createPairingFlow, type PairingFlow } from './pairing-flow';
import { createServerClock, type ServerClock } from './server-clock';
import { createSessionStateStore, type SessionStateStore } from './session-state';
import { createSessionTokenKeeper, type SessionTokenKeeper } from './session-token-keeper';
import { createSubmitSigner } from './submit';
import { createDeadlineUploadSigner, type SealedDeadlineCommit } from './deadline-upload';

export interface AssessmentSessionDeps {
  readonly api: SessionApiPort;
  readonly storage: SecureStoragePort;
  readonly crypto: DeviceCryptoPort;
  readonly consentText: ConsentTextPort;
  readonly clock: Clock;
  readonly schedule: Schedule;
  readonly random: () => number;
  readonly newInstallId: () => string;
  readonly appVersion: string;
  readonly os: string;
  readonly backoff?: BackoffPolicy;
  readonly minRenewalIntervalMs?: number;
  readonly onWarning?: (message: string) => void;
}

export interface AssessmentSession {
  readonly state: SessionStateStore;
  readonly serverClock: ServerClock;
  readonly flow: PairingFlow;
  readonly keeper: SessionTokenKeeper;
  readonly logout: Logout;
  /** Signs a submit with the device key of the session (S3-HU16); `undefined` once the key is gone. */
  signSubmit(sessionId: string): Promise<SubmitRequestBody | undefined>;
  /**
   * Signs the deadline-only upload of one sealed commit with the device key of the session (the same
   * rules as the submit proof); `undefined` once the key or that exact session is gone.
   */
  signDeadlineUpload(sealed: SealedDeadlineCommit): Promise<DeadlineUploadRequestBody | undefined>;
  /** Reattaches to a stored session at startup; the state becomes `active` when there is one. */
  restore(): Promise<{ readonly restored: boolean }>;
}

/**
 * Wires the pairing flow, the token keeper and logout around one state machine and one server
 * clock, so the Electron app and the headless demo share exactly the same assembly.
 */
export function createAssessmentSession(deps: AssessmentSessionDeps): AssessmentSession {
  const state = createSessionStateStore();
  const serverClock = createServerClock(deps.clock);
  const warning = deps.onWarning === undefined ? {} : { onWarning: deps.onWarning };
  const keeper = createSessionTokenKeeper({
    api: deps.api,
    storage: deps.storage,
    crypto: deps.crypto,
    serverClock,
    state,
    schedule: deps.schedule,
    random: deps.random,
    appVersion: deps.appVersion,
    ...(deps.backoff === undefined ? {} : { backoff: deps.backoff }),
    ...(deps.minRenewalIntervalMs === undefined
      ? {}
      : { minRenewalIntervalMs: deps.minRenewalIntervalMs }),
    ...warning,
  });
  const flow = createPairingFlow({
    api: deps.api,
    storage: deps.storage,
    crypto: deps.crypto,
    consentText: deps.consentText,
    serverClock,
    state,
    keeper,
    newInstallId: deps.newInstallId,
    appVersion: deps.appVersion,
    os: deps.os,
    ...warning,
  });
  const logout = createLogout({
    api: deps.api,
    storage: deps.storage,
    keeper,
    state,
    crypto: deps.crypto,
    serverClock,
    ...warning,
  });
  return {
    state,
    serverClock,
    flow,
    keeper,
    logout,
    signSubmit: createSubmitSigner({ storage: deps.storage, crypto: deps.crypto, serverClock }),
    signDeadlineUpload: createDeadlineUploadSigner({
      storage: deps.storage,
      crypto: deps.crypto,
      serverClock,
    }),
    restore: () => keeper.restore(),
  };
}
