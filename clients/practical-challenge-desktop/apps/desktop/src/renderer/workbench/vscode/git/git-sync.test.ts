import { describe, it, expect, vi, beforeEach } from 'vitest';
import { CommandsRegistry } from '@codingame/monaco-vscode-api/vscode/vs/platform/commands/common/commands';
import { GitSyncController, GIT_SYNC_COMMAND_ID, formatGitCommitError } from './git-sync';
import { GitSyncStatusController } from './git-sync-status';
import type { WorkbenchTransport } from '../workbench-transport';

describe('git-sync and git-sync-status', () => {
  let mockTransport: WorkbenchTransport;
  let outputListener: ((event: unknown) => void) | undefined;
  let pushRelayFn: ReturnType<typeof vi.fn<() => Promise<boolean>>>;
  let pushRelayMock: () => Promise<boolean>;

  beforeEach(() => {
    outputListener = undefined;
    pushRelayFn = vi.fn<() => Promise<boolean>>().mockResolvedValue(true);
    pushRelayMock = pushRelayFn;

    mockTransport = {
      listFiles: vi.fn().mockResolvedValue([]),
      readFile: vi.fn().mockResolvedValue(''),
      writeFile: vi.fn().mockResolvedValue(undefined),
      renameFile: vi.fn().mockResolvedValue(undefined),
      deleteFile: vi.fn().mockResolvedValue(undefined),
      run: vi.fn().mockResolvedValue(undefined),
      terminalExec: vi.fn().mockResolvedValue({ ok: true }),
      lsp: vi.fn().mockResolvedValue(undefined),
      capture: vi.fn().mockResolvedValue(undefined),
      onRun: vi.fn().mockReturnValue(() => {}),
      onOutput: vi.fn((listener: (output: unknown) => void) => {
        outputListener = listener;
        return () => {
          outputListener = undefined;
        };
      }),
      state: vi.fn().mockResolvedValue({ state: 'ready' }),
      onState: vi.fn().mockReturnValue(() => {}),
    };
  });

  describe('formatGitCommitError', () => {
    it('translates sin-cambios without jargon to Spanish', () => {
      expect(formatGitCommitError('sin-cambios\n')).toBe('No hay cambios para guardar.');
      expect(formatGitCommitError('sin-cambios')).toBe('No hay cambios para guardar.');
    });

    it('translates rama-no-permitida without jargon to Spanish', () => {
      expect(formatGitCommitError('rama-no-permitida\n')).toBe(
        'No está permitido realizar cambios en esta rama.',
      );
    });

    it('translates error-git to Spanish message', () => {
      expect(formatGitCommitError('error-git\n')).toBe(
        'Ocurrió un error al guardar los cambios locales.',
      );
    });
  });

  describe('GitSyncStatusController', () => {
    it('initializes with default status synced', () => {
      const controller = new GitSyncStatusController();
      expect(controller.getState()).toBe('synced');
      expect(controller.getModel().label).toBe('Sincronizado');
    });

    it('updates state and notifies subscribers', () => {
      const controller = new GitSyncStatusController('dirty');
      expect(controller.getState()).toBe('dirty');
      expect(controller.getModel().label).toBe('Cambios sin commit');

      const subscriber = vi.fn();
      const unsub = controller.subscribe(subscriber);

      expect(subscriber).toHaveBeenCalledWith(
        expect.objectContaining({ state: 'dirty', label: 'Cambios sin commit' }),
      );

      controller.setState('pending_push', { error: 'Push failed' });
      expect(controller.getState()).toBe('pending_push');
      expect(controller.getModel().label).toBe('Pendiente de push');
      expect(controller.getModel().error).toBe('Push failed');

      unsub();
      controller.setState('synced');
      expect(subscriber).toHaveBeenCalledTimes(2);
    });
  });

  describe('GitSyncController integration', () => {
    it('registers tpi.git.sync command in CommandsRegistry', () => {
      const syncController = new GitSyncController({
        transport: mockTransport,
        pushRelay: pushRelayMock,
      });

      const cmd = CommandsRegistry.getCommand(GIT_SYNC_COMMAND_ID);
      expect(cmd).toBeDefined();
      syncController.dispose();
    });

    it('runs commit ok and push ok -> transitions to synced', async () => {
      const statusController = new GitSyncStatusController('dirty');
      const syncController = new GitSyncController({
        transport: mockTransport,
        pushRelay: pushRelayMock,
        statusController,
      });

      // Mock terminalExec emitting success commit
      const execMock = vi.fn().mockImplementation(() => {
        queueMicrotask(() => {
          outputListener?.({
            s: 'runner',
            t: 'exec-output',
            stream: 'stdout',
            data: 'c0ffee1234567890abcdef1234567890abcdef12\n',
          });
          outputListener?.({
            s: 'runner',
            t: 'exec-done',
            exitCode: 0,
          });
        });
        return Promise.resolve({ ok: true });
      });
      mockTransport = {
        ...mockTransport,
        terminalExec: execMock,
      };
      const controllerWithCustomExec = new GitSyncController({
        transport: mockTransport,
        pushRelay: pushRelayMock,
        statusController,
      });

      const result = await controllerWithCustomExec.sync();

      expect(result.ok).toBe(true);
      expect(result.commitOid).toBe('c0ffee1234567890abcdef1234567890abcdef12');
      expect(pushRelayFn).toHaveBeenCalledOnce();
      expect(statusController.getState()).toBe('synced');

      syncController.dispose();
      controllerWithCustomExec.dispose();
    });

    it('retries a busy terminal commit and then pushes the commit', async () => {
      const statusController = new GitSyncStatusController('dirty');
      const terminalExec = vi
        .fn()
        .mockRejectedValueOnce(new Error('Terminal is busy: comando ocupado.'));
      terminalExec.mockImplementationOnce(() => {
        queueMicrotask(() => {
          outputListener?.({ s: 'runner', t: 'exec-output', stream: 'stdout', data: 'abc123\n' });
          outputListener?.({ s: 'runner', t: 'exec-done', exitCode: 0 });
        });
        return Promise.resolve({ ok: true });
      });
      const controller = new GitSyncController({
        transport: { ...mockTransport, terminalExec },
        pushRelay: pushRelayMock,
        statusController,
      });

      const result = await controller.sync();

      expect(terminalExec).toHaveBeenCalledTimes(2);
      expect(result).toMatchObject({ ok: true, commitOid: 'abc123' });
      expect(pushRelayFn).toHaveBeenCalledOnce();
      controller.dispose();
    });

    it('handles sin-cambios error from guest commit without pushing', async () => {
      const statusController = new GitSyncStatusController('synced');
      const execMock = vi.fn().mockImplementation(() => {
        queueMicrotask(() => {
          outputListener?.({
            s: 'runner',
            t: 'exec-output',
            stream: 'stderr',
            data: 'sin-cambios\n',
          });
          outputListener?.({
            s: 'runner',
            t: 'exec-done',
            exitCode: 1,
          });
        });
        return Promise.resolve({ ok: true });
      });
      mockTransport = {
        ...mockTransport,
        terminalExec: execMock,
      };
      const syncController = new GitSyncController({
        transport: mockTransport,
        pushRelay: pushRelayMock,
        statusController,
      });

      const result = await syncController.sync();

      expect(result).toEqual({ ok: true, step: 'idle' });
      expect(pushRelayFn).not.toHaveBeenCalled();
      expect(statusController.getState()).toBe('synced');

      syncController.dispose();
    });

    it('handles rama-no-permitida error from guest commit without pushing', async () => {
      const statusController = new GitSyncStatusController('dirty');
      const execMock = vi.fn().mockImplementation(() => {
        queueMicrotask(() => {
          outputListener?.({
            s: 'runner',
            t: 'exec-output',
            stream: 'stderr',
            data: 'rama-no-permitida\n',
          });
          outputListener?.({
            s: 'runner',
            t: 'exec-done',
            exitCode: 1,
          });
        });
        return Promise.resolve({ ok: true });
      });
      mockTransport = {
        ...mockTransport,
        terminalExec: execMock,
      };
      const syncController = new GitSyncController({
        transport: mockTransport,
        pushRelay: pushRelayMock,
        statusController,
      });

      const result = await syncController.sync();

      expect(result.ok).toBe(false);
      expect(result.step).toBe('commit');
      expect(result.error).toBe('No está permitido realizar cambios en esta rama.');
      expect(pushRelayFn).not.toHaveBeenCalled();
      expect(statusController.getState()).toBe('dirty');

      syncController.dispose();
    });

    it('when commit succeeds but push fails: commit remains local, state transitions to pending_push, and retry re-executes only push', async () => {
      const statusController = new GitSyncStatusController('dirty');
      pushRelayFn.mockResolvedValueOnce(false); // First push fails

      let execCallCount = 0;
      const execMock = vi.fn().mockImplementation(() => {
        execCallCount++;
        queueMicrotask(() => {
          outputListener?.({
            s: 'runner',
            t: 'exec-output',
            stream: 'stdout',
            data: 'deadbeef1234567890abcdef1234567890abcdef\n',
          });
          outputListener?.({
            s: 'runner',
            t: 'exec-done',
            exitCode: 0,
          });
        });
        return Promise.resolve({ ok: true });
      });
      mockTransport = {
        ...mockTransport,
        terminalExec: execMock,
      };

      const syncController = new GitSyncController({
        transport: mockTransport,
        pushRelay: pushRelayMock,
        statusController,
      });

      // 1. Initial sync (commit ok, push fails)
      const firstResult = await syncController.sync();

      expect(firstResult.ok).toBe(false);
      expect(firstResult.step).toBe('push');
      expect(firstResult.commitOid).toBe('deadbeef1234567890abcdef1234567890abcdef');
      expect(statusController.getState()).toBe('pending_push');
      expect(statusController.getModel().label).toBe('Pendiente de push');
      expect(execCallCount).toBe(1);
      expect(pushRelayFn).toHaveBeenCalledOnce();

      // 2. Retry: now pushRelay succeeds, and git commit is NOT called again
      pushRelayFn.mockResolvedValueOnce(true);

      const retryResult = await syncController.sync();

      expect(retryResult.ok).toBe(true);
      expect(retryResult.step).toBe('push');
      expect(execCallCount).toBe(1); // was NOT incremented on retry!
      expect(pushRelayFn).toHaveBeenCalledTimes(2);
      expect(statusController.getState()).toBe('synced');
      expect(statusController.getModel().label).toBe('Sincronizado');

      syncController.dispose();
    });
  });
});
