import { describe, expect, it } from 'vitest';
import { shouldWipeSetupState, wipeSetupStateAfterLogout } from './logout-setup-wipe';

describe('wipeSetupStateAfterLogout', () => {
  it('waits for the setup to end its session, then clears the stored setup state', async () => {
    const order: string[] = [];
    await wipeSetupStateAfterLogout(
      {
        whenSessionEnded: () => {
          order.push('ended');
          return Promise.resolve();
        },
      },
      {
        clear: () => {
          order.push('cleared');
          return Promise.resolve();
        },
      },
    );
    expect(order).toEqual(['ended', 'cleared']);
  });

  it('tolerates a store that cannot be cleared', async () => {
    await expect(
      wipeSetupStateAfterLogout(
        { whenSessionEnded: () => Promise.resolve() },
        { clear: () => Promise.reject(new Error('EPERM')) },
      ),
    ).resolves.toBeUndefined();
  });

  it('still clears when there is no setup to wait for', async () => {
    let cleared = false;
    await wipeSetupStateAfterLogout(undefined, {
      clear: () => {
        cleared = true;
        return Promise.resolve();
      },
    });
    expect(cleared).toBe(true);
  });
});

describe('shouldWipeSetupState', () => {
  it.each([
    ['a logout of a session the app saw active', 's1', 'active', true],
    ['a lost session discarded straight to unpaired at launch', undefined, 'lost', true],
    ['a declined or failed pairing with no session behind it', undefined, 'pairing', false],
    ['the first unpaired view of a fresh install', undefined, undefined, false],
  ] as const)('%s', (_name, endedSessionId, previousKind, expected) => {
    expect(shouldWipeSetupState({ endedSessionId, previousKind })).toBe(expected);
  });
});
