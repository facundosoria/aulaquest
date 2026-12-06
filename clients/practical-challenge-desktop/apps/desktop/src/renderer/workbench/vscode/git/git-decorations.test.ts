import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest';
import { URI } from '@codingame/monaco-vscode-api/vscode/vs/base/common/uri';
import { parseGitStatusOutput, GitDecorationsProvider } from './git-decorations';
import type { WorkbenchTransport } from '../workbench-transport';
import type { IDecorationsService } from '@codingame/monaco-vscode-api/vscode/vs/workbench/services/decorations/common/decorations.service';

describe('git-decorations', () => {
  describe('parseGitStatusOutput', () => {
    it('parses modified, added, and untracked lines correctly', () => {
      const output = [
        ' M src/App.java',
        'M  src/Utils.java',
        'A  src/NewFile.java',
        '?? test/Untracked.java',
        ' D src/Deleted.java',
      ].join('\n');

      const map = parseGitStatusOutput(output);
      expect(map.get('src/App.java')).toBe('M');
      expect(map.get('src/Utils.java')).toBe('M');
      expect(map.get('src/NewFile.java')).toBe('A');
      expect(map.get('test/Untracked.java')).toBe('U');
      expect(map.get('src/Deleted.java')).toBe('M');
    });

    it('ignores empty lines or lines with invalid length', () => {
      const output = '\n   \n\r\n';
      const map = parseGitStatusOutput(output);
      expect(map.size).toBe(0);
    });
  });

  describe('GitDecorationsProvider', () => {
    let mockTransport: WorkbenchTransport;
    const registerDecorationsProviderMock = vi.fn((p: unknown) => {
      registeredProvider = p;
      return { dispose: vi.fn() };
    });
    let mockDecorationsService: IDecorationsService;
    let registeredProvider: unknown = null;
    let outputListener: ((event: unknown) => void) | undefined;

    beforeEach(() => {
      vi.useFakeTimers();
      registerDecorationsProviderMock.mockClear();
      registeredProvider = null;

      mockDecorationsService = {
        _serviceBrand: undefined,
        onDidChangeDecorations: vi.fn() as never,
        registerDecorationsProvider: registerDecorationsProviderMock,
        getDecoration: vi.fn(),
      };

      mockTransport = {
        listFiles: vi.fn().mockResolvedValue([]),
        readFile: vi.fn().mockResolvedValue(''),
        writeFile: vi.fn().mockResolvedValue(undefined),
        renameFile: vi.fn().mockResolvedValue(undefined),
        deleteFile: vi.fn().mockResolvedValue(undefined),
        run: vi.fn().mockResolvedValue(undefined),
        terminalExec: vi.fn().mockImplementation(() => {
          setTimeout(() => {
            outputListener?.({
              s: 'runner',
              t: 'exec-output',
              stream: 'stdout',
              data: ' M src/App.java\n?? new.txt\n',
            });
            outputListener?.({
              s: 'runner',
              t: 'exec-done',
              exitCode: 0,
            });
          }, 10);
          return Promise.resolve({ ok: true });
        }),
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

    afterEach(() => {
      vi.useRealTimers();
    });

    it('registers with IDecorationsService on creation', () => {
      const provider = new GitDecorationsProvider({
        transport: mockTransport,
        decorationsService: mockDecorationsService,
      });

      expect(registerDecorationsProviderMock).toHaveBeenCalled();
      expect(registeredProvider).toBe(provider);
      provider.dispose();
    });

    it('queries git status and emits onDidChange with affected URIs', async () => {
      const provider = new GitDecorationsProvider({
        transport: mockTransport,
        decorationsService: mockDecorationsService,
        pollIntervalMs: 5000,
        throttleMs: 1000,
      });

      const changeSpy = vi.fn();
      provider.onDidChange(changeSpy);

      // Advance timers to complete queryGitStatus
      await vi.advanceTimersByTimeAsync(20);

      expect(mockTransport.terminalExec).toHaveBeenCalledWith('git status');
      expect(provider.getStatus('src/App.java')).toBe('M');
      expect(provider.getStatus('new.txt')).toBe('U');

      expect(changeSpy).toHaveBeenCalled();
      const uris = changeSpy.mock.calls[0]?.[0] as URI[];
      expect(uris.some((u) => u.path.includes('src/App.java'))).toBe(true);

      // Verify decoration data
      const appUri = URI.file('/workspace/src/App.java');
      const deco = provider.provideDecorations(appUri);
      expect(deco).toBeDefined();
      expect(deco?.letter).toBe('M');
      expect(deco?.tooltip).toBe('Modificado');

      const newUri = URI.file('/workspace/new.txt');
      const decoU = provider.provideDecorations(newUri);
      expect(decoU).toBeDefined();
      expect(decoU?.letter).toBe('U');
      expect(decoU?.tooltip).toBe('Sin seguimiento');

      provider.dispose();
    });

    it('refreshes periodically with polling and throttles rapid requests', async () => {
      const provider = new GitDecorationsProvider({
        transport: mockTransport,
        pollIntervalMs: 5000,
        throttleMs: 1000,
      });

      await vi.advanceTimersByTimeAsync(20);
      expect(mockTransport.terminalExec).toHaveBeenCalledTimes(1);

      // Trigger rapid manual refreshes
      provider.triggerRefresh();
      provider.triggerRefresh();
      provider.triggerRefresh();

      // Within throttleMs (1000ms), should not execute immediately
      expect(mockTransport.terminalExec).toHaveBeenCalledTimes(1);

      // After throttleMs
      await vi.advanceTimersByTimeAsync(1100);
      expect(mockTransport.terminalExec).toHaveBeenCalledTimes(2);

      // After poll interval (5000ms)
      await vi.advanceTimersByTimeAsync(5000);
      expect(mockTransport.terminalExec).toHaveBeenCalledTimes(3);

      provider.dispose();
    });

    it('does not refresh again on the end of its own git status, only on other commands', async () => {
      // Every listener gets every event, as the real transport does.
      const listeners = new Set<(event: unknown) => void>();
      const broadcast = (event: unknown): void => {
        for (const listener of [...listeners]) listener(event);
      };
      const terminalExec = vi.fn().mockImplementation(() => {
        setTimeout(() => {
          broadcast({
            s: 'runner',
            t: 'exec-output',
            execId: 'g',
            stream: 'stdout',
            data: ' M a.java\n',
          });
          broadcast({ s: 'runner', t: 'exec-done', execId: 'g', exitCode: 0 });
        }, 10);
        return Promise.resolve({ ok: true });
      });
      const provider = new GitDecorationsProvider({
        transport: {
          ...mockTransport,
          terminalExec,
          onOutput: vi.fn((listener: (event: unknown) => void) => {
            listeners.add(listener);
            return () => {
              listeners.delete(listener);
            };
          }),
        },
        pollIntervalMs: 0,
        throttleMs: 100,
      });

      await vi.advanceTimersByTimeAsync(2000);
      expect(terminalExec).toHaveBeenCalledTimes(1);

      // A command of the student ends: the files may have changed, so it refreshes once.
      broadcast({ s: 'runner', t: 'exec-done', execId: 'student', exitCode: 0 });
      await vi.advanceTimersByTimeAsync(2000);
      expect(terminalExec).toHaveBeenCalledTimes(2);

      provider.dispose();
    });

    it('refreshes when runner exec-done or run-done output events arrive', async () => {
      let captureListener: ((event: unknown) => void) | undefined;
      const customExec = vi.fn().mockImplementation(() => {
        setTimeout(() => {
          captureListener?.({
            s: 'runner',
            t: 'exec-output',
            stream: 'stdout',
            data: ' M src/App.java\n',
          });
          captureListener?.({
            s: 'runner',
            t: 'exec-done',
            exitCode: 0,
          });
        }, 10);
        return Promise.resolve({ ok: true });
      });

      const customTransport: WorkbenchTransport = {
        ...mockTransport,
        terminalExec: customExec,
        onOutput: vi.fn((listener: (output: unknown) => void) => {
          captureListener = listener;
          return () => {
            captureListener = undefined;
          };
        }),
      };

      const provider = new GitDecorationsProvider({
        transport: customTransport,
        pollIntervalMs: 0,
        throttleMs: 100,
      });

      // Advance to complete first query (10ms)
      await vi.advanceTimersByTimeAsync(50);
      expect(customExec).toHaveBeenCalledTimes(1);

      // Advance past throttleMs (100ms)
      await vi.advanceTimersByTimeAsync(200);

      // Trigger runner event directly
      provider.triggerRefresh();

      // Advance to complete second query (10ms)
      await vi.advanceTimersByTimeAsync(50);
      expect(customExec).toHaveBeenCalledTimes(2);

      provider.dispose();
    });
  });
});
