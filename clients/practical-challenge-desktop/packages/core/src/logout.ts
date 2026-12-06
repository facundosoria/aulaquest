import type { SecureStoragePort } from './ports/secure-storage';
import type { SessionApiPort } from './ports/session-api';
import type { SessionStateStore } from './session-state';
import type { SessionTokenKeeper } from './session-token-keeper';
import type { DeviceCryptoPort } from './ports/device-crypto';
import type { ServerClock } from './server-clock';
import { logoutSigningText, type RefreshRequest } from '@tpi/contracts';

export interface LogoutDeps {
  readonly api: SessionApiPort;
  readonly storage: SecureStoragePort;
  readonly keeper: SessionTokenKeeper;
  readonly state: SessionStateStore;
  readonly crypto: DeviceCryptoPort;
  readonly serverClock: ServerClock;
  readonly onWarning?: (message: string) => void;
}

export interface LogoutResult {
  /** True when the backend confirmed the logout. False when signing or notification failed. */
  readonly backendNotified: boolean;
  /** False when part of the local wipe failed: the student must be told, the data may remain. */
  readonly wiped: boolean;
}

export interface Logout {
  run(): Promise<LogoutResult>;
}

/**
 * Logout (DSK-009, SES-010): wipes the session token and the device key, KEEPS the `installId`
 * (DSK-003), and notifies the backend when possible.
 *
 * The local wipe comes FIRST and does not wait for the network, so logging out offline works and a
 * hanging request can never leave the token on disk. The signed backend call is best effort; the
 * local session remains ended even when the notification fails.
 *
 * Stopping containers and networks (DSK-009) belongs to the environment units, not to this one.
 */
export function createLogout(deps: LogoutDeps): Logout {
  const warn = deps.onWarning ?? (() => undefined);

  async function sessionToNotify(): Promise<{ sessionId: string; signedAtMs: number } | undefined> {
    // Stop renewal and retain its replay floor before removing the device key.
    const held = await deps.keeper.stop();
    if (held !== undefined) {
      return { sessionId: held.sessionId, signedAtMs: held.signedAtMs };
    }
    try {
      const session = await deps.storage.getSession();
      return session === undefined ? undefined : { sessionId: session.sessionId, signedAtMs: 0 };
    } catch {
      return undefined;
    }
  }

  return {
    async run() {
      const session = await sessionToNotify();
      let request: RefreshRequest | undefined;
      if (session !== undefined) {
        try {
          const key = await deps.storage.getDeviceKey();
          if (key !== undefined) {
            const signedAt = new Date(
              Math.max(deps.serverClock.nowMs(), session.signedAtMs + 1),
            ).toISOString();
            request = {
              signedAt,
              signature: deps.crypto.sign(
                key.privateKey,
                logoutSigningText(session.sessionId, signedAt),
              ),
            };
          }
        } catch {
          request = undefined;
        }
      }

      let wiped = true;
      for (const wipe of [
        () => deps.storage.clearSessionToken(),
        () => deps.storage.clearSession(),
        () => deps.storage.clearDeviceKey(),
      ]) {
        try {
          await wipe();
        } catch {
          wiped = false;
          warn('Part of the local session data could not be wiped.');
        }
      }
      deps.state.set({ kind: 'unpaired' });

      let backendNotified = false;
      if (session !== undefined && request !== undefined) {
        try {
          backendNotified = (await deps.api.logout(session.sessionId, request)).ok;
        } catch {
          backendNotified = false;
        }
      }
      return { backendNotified, wiped };
    },
  };
}
