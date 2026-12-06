import { describe, expect, it } from 'vitest';
import { logoutSigningText } from '@tpi/contracts';
import { networkDown, storedSession, success } from './testing/fakes';
import { createHarness } from './testing/harness';

const MIN = 60_000;

describe('Logout (DSK-009)', () => {
  it('wipes the token and the device key, keeps the install id and ends in unpaired', async () => {
    const h = createHarness();
    h.api.onLogout(success(null));
    await h.pair();

    const result = await h.session.logout.run();

    expect(result).toEqual({ backendNotified: true, wiped: true });
    expect(h.storage.snapshot()).toEqual({
      deviceKey: undefined,
      token: undefined,
      session: undefined,
      installId: 'install-1',
    });
    expect(h.session.state.get()).toEqual({ kind: 'unpaired' });
    expect(h.time.pendingDelays()).toEqual([]);
    const logout = h.api.logoutCalls[0];
    expect(logout?.request.signedAt).toBeTruthy();
    expect(logout?.request.signature).toBe(
      `signature(private-key-1)[${logoutSigningText('5b7c2e0a-1f3d-4a6b-8c9d-0e1f2a3b4c5d', logout?.request.signedAt ?? '')}]`,
    );
    expect(h.storage.snapshot().deviceKey).toBeUndefined();
  });

  it('works offline: the local wipe happens and the backend call is just reported as not made', async () => {
    const h = createHarness();
    h.api.onLogout(networkDown);
    await h.pair();

    const result = await h.session.logout.run();

    expect(result).toEqual({ backendNotified: false, wiped: true });
    expect(h.storage.snapshot().token).toBeUndefined();
    expect(h.storage.snapshot().deviceKey).toBeUndefined();
  });

  it('works when the adapter throws', async () => {
    const h = createHarness();
    h.api.onLogout(() => Promise.reject(new Error('boom')));
    await h.pair();
    await expect(h.session.logout.run()).resolves.toMatchObject({
      backendNotified: false,
      wiped: true,
    });
  });

  it('wipes BEFORE the backend answers, so a hanging request cannot leave the token on disk', async () => {
    const h = createHarness();
    let release: () => void = () => undefined;
    h.api.onLogout(
      () =>
        new Promise((resolve) => {
          release = () => {
            resolve(success(null));
          };
        }),
    );
    await h.pair();

    const pending = h.session.logout.run();
    await h.flush();
    expect(h.storage.snapshot().token).toBeUndefined();
    expect(h.session.state.get()).toEqual({ kind: 'unpaired' });
    release();
    await pending;
  });

  it('notifies the backend with the latest renewed token', async () => {
    const h = createHarness();
    h.api.onRefresh(success({ sessionToken: 'token-2', expiresAt: '2026-10-03T12:52:30.000Z' }));
    h.api.onLogout(success(null));
    await h.pair();
    await h.session.keeper.refreshNow();

    await h.session.logout.run();
    expect(h.api.logoutCalls[0]?.sessionId).toBe('5b7c2e0a-1f3d-4a6b-8c9d-0e1f2a3b4c5d');
    expect(Date.parse(h.api.logoutCalls[0]?.request.signedAt ?? '')).toBeGreaterThan(
      Date.parse(h.api.refreshCalls[0]?.request.signedAt ?? ''),
    );
  });

  it('never persists a token after logout, even if a renewal answers late', async () => {
    const h = createHarness();
    let answer: () => void = () => undefined;
    h.api.onRefresh(
      () =>
        new Promise((resolve) => {
          answer = () => {
            resolve(success({ sessionToken: 'token-2', expiresAt: '2026-10-03T12:52:30.000Z' }));
          };
        }),
    );
    h.api.onLogout(success(null));
    await h.pair();
    h.time.advance(22.5 * MIN);
    await h.flush();

    await h.session.logout.run();
    answer();
    await h.flush();

    expect(h.storage.snapshot().token).toBeUndefined();
    expect(h.storage.writes.at(-1)).not.toBe('setSessionToken');
    const lastSet = h.storage.writes.lastIndexOf('setSessionToken');
    const lastClear = h.storage.writes.lastIndexOf('clearSessionToken');
    expect(lastClear).toBeGreaterThan(lastSet);
  });

  it('wipes what is stored even without a running session (after a restart)', async () => {
    const h = createHarness();
    h.api.onLogout(success(null));
    await h.storage.setSessionToken('stored-token');
    await h.storage.setDeviceKey({ publicKey: 'p', privateKey: 'k' });
    await h.session.logout.run();
    expect(h.storage.snapshot().token).toBeUndefined();
    expect(h.storage.snapshot().deviceKey).toBeUndefined();
  });

  it('reports when part of the local wipe failed so the student can be told', async () => {
    const h = createHarness();
    h.api.onLogout(success(null));
    await h.pair();
    h.storage.clearDeviceKey = () => Promise.reject(new Error('locked'));
    const result = await h.session.logout.run();
    expect(result.wiped).toBe(false);
    expect(h.storage.snapshot().token).toBeUndefined();
    expect(h.session.state.get()).toEqual({ kind: 'unpaired' });
  });

  it('can log out from the lost state', async () => {
    const h = createHarness();
    h.api.onRefresh({
      ok: false,
      error: { kind: 'problem', status: 401, slug: 'session-revoked' },
    });
    await h.pair();
    await h.session.keeper.refreshNow();
    expect(h.session.state.get().kind).toBe('lost');
    await h.session.logout.run();
    expect(h.session.state.get()).toEqual({ kind: 'unpaired' });
    expect(h.api.logoutCalls).toHaveLength(0);
  });

  it('still wipes the session when the device key cannot be read, and notifies nobody', async () => {
    const h = createHarness();
    h.api.onLogout(success(null));
    await h.pair();
    h.storage.getDeviceKey = () => Promise.reject(new Error('the keychain is locked'));

    const result = await h.session.logout.run();

    expect(result).toEqual({ backendNotified: false, wiped: true });
    expect(h.storage.snapshot().token).toBeUndefined();
    expect(h.storage.snapshot().deviceKey).toBeUndefined();
    expect(h.api.logoutCalls).toHaveLength(0);
  });

  it('still wipes everything when the stored session cannot be read', async () => {
    const h = createHarness();
    h.api.onLogout(success(null));
    await h.storage.setSessionToken('stored-token');
    await h.storage.setSession(storedSession({ sessionId: 'session-a' }));
    h.storage.getSession = () => Promise.reject(new Error('the keychain is locked'));

    const result = await h.session.logout.run();

    expect(result.wiped).toBe(true);
    expect(h.storage.snapshot().token).toBeUndefined();
    expect(h.session.state.get()).toEqual({ kind: 'unpaired' });
  });

  it('notifies nobody when there is no session at all', async () => {
    const h = createHarness();
    h.api.onLogout(success(null));

    const result = await h.session.logout.run();

    expect(result).toEqual({ backendNotified: false, wiped: true });
    expect(h.api.logoutCalls).toHaveLength(0);
  });
});
