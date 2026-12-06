import { mkdir, mkdtemp, readdir, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { afterEach, describe, expect, it } from 'vitest';
import {
  exchangeResponse,
  problem,
  storedSession,
  success,
} from '../../../../packages/core/src/testing/fakes';
import { CODE, createHarness } from '../../../../packages/core/src/testing/harness';
import type { SessionView } from '../shared/ipc';
import { createSecretStorage } from './adapters/container-volume-storage';
import { PAIRING_CODE_ENV, takeLaunchUriFromEnv } from './protocol';
import { createSessionController } from './session-controller';

/**
 * The live scenario of 2026-10-13: a container-flavour app (unencrypted 0600 files in the data
 * volume) restarts with a fresh `TPI_PAIRING_CODE` while the volume still holds a session the
 * backend already ended by SUBMIT. The app must not resume the ended session; it must discard it and
 * pair the code of the new attempt.
 */
describe('SessionController: container launch over an ended stored session', () => {
  const dirs: string[] = [];
  afterEach(async () => {
    await Promise.all(dirs.splice(0).map((dir) => rm(dir, { recursive: true, force: true })));
  });

  async function containerVolume() {
    const dir = await mkdtemp(join(tmpdir(), 'tpi-container-volume-'));
    dirs.push(dir);
    await mkdir(dir, { recursive: true });
    // The OS safeStorage has no keyring in a container; the volume store must be chosen over it.
    const storage = createSecretStorage({
      dir,
      secretStore: 'volume',
      safeStorage: {
        isEncryptionAvailable: () => false,
        encryptString: () => {
          throw new Error('no keyring');
        },
        decryptString: () => {
          throw new Error('no keyring');
        },
        getSelectedStorageBackend: () => 'basic_text',
      },
    });
    return { dir, storage };
  }

  const secretFiles = async (dir: string) =>
    (await readdir(dir))
      .filter((name) => /^(session|session-token|device-key)\.bin$/.test(name))
      .sort();

  it('discards the ended session, then pairs the code from the environment', async () => {
    const { dir, storage } = await containerVolume();
    await storage.setDeviceKey({ publicKey: 'p', privateKey: 'k' });
    await storage.setSessionToken('old-session-token');
    await storage.setSession(storedSession({ sessionId: 'old-session' }));
    expect(await secretFiles(dir)).toEqual(['device-key.bin', 'session-token.bin', 'session.bin']);

    const h = createHarness({ storage });
    const controller = createSessionController({
      session: h.session,
      storage,
      assertChecksPassed: () => undefined,
    });
    const views: SessionView[] = [];
    controller.onChange((view) => views.push(view));
    const notices: string[] = [];
    controller.onNotice((message) => notices.push(message));
    // The backend answer for the renewal of a session ended by SUBMIT.
    h.api.onRefresh(problem('session-token-invalid', 401));

    // The launch, as the main process does it: the variable is read once, the controller starts the
    // restore and the code is handed over while the stored session is still being checked.
    const env: Record<string, string | undefined> = { [PAIRING_CODE_ENV]: CODE };
    const uri = takeLaunchUriFromEnv(env);
    expect(env[PAIRING_CODE_ENV]).toBeUndefined();
    const started = controller.start();
    controller.launch(uri ?? '');
    await started;
    await h.flush();

    expect(views.map((v) => v.kind)).toEqual(['active', 'lost', 'unpaired', 'pairing']);
    expect(notices.some((n) => /already active/.test(n))).toBe(false);
    expect(await secretFiles(dir)).toEqual([]);
    expect(h.api.refreshCalls.map((c) => c.credentials.sessionId)).toEqual(['old-session']);

    h.api.onExchange(success(exchangeResponse({ sessionToken: 'new-session-token' })));
    await controller.accept();

    expect(h.api.exchangeCalls.map((c) => c.code)).toEqual([CODE]);
    expect(controller.view().kind).toBe('active');
    expect(await storage.getSessionToken()).toBe('new-session-token');
    expect(await secretFiles(dir)).toEqual(['device-key.bin', 'session-token.bin', 'session.bin']);
  });

  it('keeps the volume session when the check cannot reach the backend and refuses the code', async () => {
    const { dir, storage } = await containerVolume();
    await storage.setDeviceKey({ publicKey: 'p', privateKey: 'k' });
    await storage.setSessionToken('old-session-token');
    await storage.setSession(storedSession());
    const h = createHarness({ storage });
    const controller = createSessionController({
      session: h.session,
      storage,
      assertChecksPassed: () => undefined,
    });
    const notices: string[] = [];
    controller.onNotice((message) => notices.push(message));
    h.api.onRefresh(problem('service-unavailable', 503));

    const started = controller.start();
    controller.launch(takeLaunchUriFromEnv({ [PAIRING_CODE_ENV]: CODE }) ?? '');
    await started;
    await h.flush();

    // Documented limit: a check that fails for now says nothing, so the session stays live and the
    // code is refused (it was read once from the environment).
    expect(controller.view().kind).toBe('active');
    expect(h.api.exchangeCalls).toHaveLength(0);
    expect(notices).toHaveLength(1);
    expect(await secretFiles(dir)).toEqual(['device-key.bin', 'session-token.bin', 'session.bin']);
  });
});
