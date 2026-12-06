import { describe, expect, it, vi } from 'vitest';
import { SETUP_STEP_IDS, type SetupView } from '@tpi/core';
import type { IdeStatus } from '../shared/ipc';
import { createSetupIdeCommands } from './setup-ide-commands';

function fixture(state: SetupView['state'] = 'ready') {
  let view: SetupView & { readonly cancelling?: boolean } = {
    state,
    steps: [],
    canCancel: false,
    canRetry: false,
  };
  const status: IdeStatus = { state: 'stopped' };
  const controller = {
    status: () => status,
    stop: vi.fn((): Promise<IdeStatus> => Promise.resolve(status)),
    resume: vi.fn((): Promise<IdeStatus> =>
      Promise.resolve({
        state: 'running',
        url: 'http://localhost',
        port: 80,
      }),
    ),
    close: vi.fn((): Promise<IdeStatus> => Promise.resolve({ state: 'idle' })),
  };
  const setup = { view: () => view, release: vi.fn(() => Promise.resolve(view)) };
  let current: typeof setup | null = setup;
  return {
    controller,
    setup,
    commands: createSetupIdeCommands(controller, () => current),
    setView: (next: SetupView & { readonly cancelling?: boolean }) => {
      view = next;
    },
    setSetup: (next: typeof setup | null) => {
      current = next;
    },
  };
}

describe('setup-aware IDE commands', () => {
  it.each(['stop', 'resume', 'close'] as const)(
    'refuses %s outside READY, including every setup step',
    async (command) => {
      const f = fixture();
      for (const state of ['idle', 'failed', 'cancelled'] as const) {
        f.setView({ state, steps: [], canCancel: false, canRetry: false });
        expect(await f.commands[command]()).toEqual(f.controller.status());
      }
      for (const id of SETUP_STEP_IDS) {
        f.setView({
          state: 'running',
          steps: [{ id, status: 'active' }],
          canCancel: true,
          canRetry: false,
        });
        expect(await f.commands[command]()).toEqual(f.controller.status());
      }
      f.setView({ state: 'ready', cancelling: true, steps: [], canCancel: false, canRetry: false });
      expect(await f.commands[command]()).toEqual(f.controller.status());
      f.setSetup(null);
      expect(await f.commands[command]()).toEqual(f.controller.status());
      expect(f.controller[command]).not.toHaveBeenCalled();
      expect(f.setup.release).not.toHaveBeenCalled();
    },
  );

  it('delegates stop and resume while READY without releasing setup', async () => {
    const f = fixture();
    expect(await f.commands.stop()).toEqual({ state: 'stopped' });
    expect((await f.commands.resume()).state).toBe('running');
    expect(f.controller.stop).toHaveBeenCalledOnce();
    expect(f.controller.resume).toHaveBeenCalledOnce();
    expect(f.setup.release).not.toHaveBeenCalled();
  });

  it('releases setup only after close reaches idle', async () => {
    const f = fixture();
    f.controller.close.mockResolvedValueOnce({ state: 'error', message: 'failed' });
    expect((await f.commands.close()).state).toBe('error');
    expect(f.setup.release).not.toHaveBeenCalled();
    expect((await f.commands.close()).state).toBe('idle');
    expect(f.setup.release).toHaveBeenCalledOnce();
  });

  it('rechecks setup after a close completes instead of releasing a later run', async () => {
    const f = fixture();
    let finish!: (status: IdeStatus) => void;
    f.controller.close.mockImplementationOnce(
      () =>
        new Promise((resolve) => {
          finish = resolve;
        }),
    );
    const pending = f.commands.close();
    f.setView({ state: 'running', steps: [], canCancel: true, canRetry: false });
    finish({ state: 'idle' });
    await pending;
    expect(f.setup.release).not.toHaveBeenCalled();
  });

  it('does not release a replacement setup after a delayed close', async () => {
    const f = fixture();
    let finish!: (status: IdeStatus) => void;
    f.controller.close.mockImplementationOnce(
      () =>
        new Promise((resolve) => {
          finish = resolve;
        }),
    );
    const pending = f.commands.close();
    const replacement = { ...f.setup, release: vi.fn(() => Promise.resolve(f.setup.view())) };
    f.setSetup(replacement);
    finish({ state: 'idle' });
    await pending;
    expect(f.setup.release).not.toHaveBeenCalled();
    expect(replacement.release).not.toHaveBeenCalled();
  });

  it('propagates close rejection without releasing setup', async () => {
    const f = fixture();
    f.controller.close.mockRejectedValueOnce(new Error('close failed'));
    await expect(f.commands.close()).rejects.toThrow('close failed');
    expect(f.setup.release).not.toHaveBeenCalled();
  });
});
