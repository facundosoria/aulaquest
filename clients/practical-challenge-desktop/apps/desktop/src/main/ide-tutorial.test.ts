import { describe, expect, it } from 'vitest';

import { createIdeTutorialResolver, devIdeTutorialOn, DEV_IDE_TUTORIAL_ENV } from './ide-tutorial';

const paired = (ideTutorial?: boolean) => ({
  pairedSession: () => Promise.resolve({ ...(ideTutorial === undefined ? {} : { ideTutorial }) }),
});

describe('createIdeTutorialResolver', () => {
  it('is true only when the paired exchange carries ide_tutorial', async () => {
    const on = createIdeTutorialResolver({ session: paired(true), env: {}, nodeEnv: 'production' });
    expect(await on()).toBe(true);
  });

  it('is false for a normal attempt (flag absent or false)', async () => {
    for (const flag of [undefined, false]) {
      const resolve = createIdeTutorialResolver({
        session: paired(flag),
        env: {},
        nodeEnv: 'production',
      });
      expect(await resolve()).toBe(false);
    }
  });

  it('is false without a paired session', async () => {
    const resolve = createIdeTutorialResolver({
      session: { pairedSession: () => Promise.resolve(undefined) },
      env: {},
      nodeEnv: 'production',
    });
    expect(await resolve()).toBe(false);
  });

  it('is false, never an error, when the session cannot be read', async () => {
    const resolve = createIdeTutorialResolver({
      session: { pairedSession: () => Promise.reject(new Error('storage')) },
      env: {},
      nodeEnv: 'production',
    });
    expect(await resolve()).toBe(false);
  });

  it('the dev switch forces the wizard on any attempt outside production', async () => {
    const env = { [DEV_IDE_TUTORIAL_ENV]: '1' };
    const resolve = createIdeTutorialResolver({
      session: paired(undefined),
      env,
      nodeEnv: 'development',
    });
    expect(await resolve()).toBe(true);
  });

  it('the dev switch is ignored in production', async () => {
    const env = { [DEV_IDE_TUTORIAL_ENV]: '1' };
    expect(devIdeTutorialOn(env, 'production')).toBe(false);
    const resolve = createIdeTutorialResolver({
      session: paired(undefined),
      env,
      nodeEnv: 'production',
    });
    expect(await resolve()).toBe(false);
  });

  it('only the exact value 1 turns the dev switch on', () => {
    for (const value of ['0', 'true', '', undefined]) {
      expect(devIdeTutorialOn({ [DEV_IDE_TUTORIAL_ENV]: value }, 'development')).toBe(false);
    }
  });
});
