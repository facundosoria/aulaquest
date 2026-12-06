import { describe, it, expect, vi, beforeEach } from 'vitest';
import { URI } from '@codingame/monaco-vscode-api/vscode/vs/base/common/uri';
import {
  reconstructOriginalFromDiff,
  GitDiffController,
  GIT_VIEW_CHANGES_COMMAND_ID,
  GIT_DIFF_SCHEME,
} from './git-diff';
import type { WorkbenchTransport } from '../workbench-transport';
import { CommandsRegistry } from '@codingame/monaco-vscode-api/vscode/vs/platform/commands/common/commands';

describe('git-diff', () => {
  describe('reconstructOriginalFromDiff', () => {
    it('returns current text if diff is empty', () => {
      const current = 'line 1\nline 2\nline 3';
      expect(reconstructOriginalFromDiff(current, '')).toBe(current);
    });

    it('reconstructs original text for single hunk modifications', () => {
      // Original was:
      // line 1
      // old line 2
      // line 3
      // Modified is:
      // line 1
      // new line 2
      // line 3
      const current = 'line 1\nnew line 2\nline 3';
      const diff = [
        '--- a/test.txt',
        '+++ b/test.txt',
        '@@ -1,3 +1,3 @@',
        ' line 1',
        '-old line 2',
        '+new line 2',
        ' line 3',
      ].join('\n');

      const original = reconstructOriginalFromDiff(current, diff);
      expect(original).toBe('line 1\nold line 2\nline 3');
    });

    it('reconstructs original text with additions and deletions', () => {
      const current = 'line 1\nadded line\nline 3';
      const diff = [
        '--- a/test.txt',
        '+++ b/test.txt',
        '@@ -1,2 +1,3 @@',
        ' line 1',
        '+added line',
        ' line 3',
      ].join('\n');

      const original = reconstructOriginalFromDiff(current, diff);
      expect(original).toBe('line 1\nline 3');
    });
  });

  describe('GitDiffController', () => {
    let mockTransport: WorkbenchTransport;
    let mockCommandService: { executeCommand: ReturnType<typeof vi.fn> };
    let outputListener: ((event: unknown) => void) | undefined;

    beforeEach(() => {
      mockCommandService = {
        executeCommand: vi.fn().mockResolvedValue(undefined),
      };

      mockTransport = {
        listFiles: vi.fn().mockResolvedValue(['src/App.java']),
        readFile: vi.fn().mockResolvedValue('public class App {\n  // new code\n}'),
        writeFile: vi.fn().mockResolvedValue(undefined),
        renameFile: vi.fn().mockResolvedValue(undefined),
        deleteFile: vi.fn().mockResolvedValue(undefined),
        run: vi.fn().mockResolvedValue(undefined),
        terminalExec: vi.fn().mockImplementation((cmd: string) => {
          setTimeout(() => {
            if (cmd.startsWith('git diff')) {
              outputListener?.({
                s: 'runner',
                t: 'exec-output',
                stream: 'stdout',
                data: '--- a/src/App.java\n+++ b/src/App.java\n@@ -1,3 +1,3 @@\n public class App {\n-  // old code\n+  // new code\n }\n',
              });
              outputListener?.({
                s: 'runner',
                t: 'exec-done',
                exitCode: 0,
              });
            }
          }, 5);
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

    it('registers tpi.git.viewChanges command in CommandsRegistry', () => {
      const controller = new GitDiffController({
        transport: mockTransport,
        commandService: mockCommandService as never,
      });

      expect(CommandsRegistry.getCommand(GIT_VIEW_CHANGES_COMMAND_ID)).toBeDefined();
      controller.dispose();
    });

    it('fetches diff via terminalExec and opens vscode.diff via CommandService', async () => {
      const controller = new GitDiffController({
        transport: mockTransport,
        commandService: mockCommandService as never,
      });

      const fileUri = URI.file('/workspace/src/App.java');
      await controller.openDiffForResource(fileUri);

      expect(mockTransport.terminalExec).toHaveBeenCalledWith('git diff src/App.java');
      expect(mockCommandService.executeCommand).toHaveBeenCalledWith(
        'vscode.diff',
        expect.objectContaining({ scheme: GIT_DIFF_SCHEME }),
        fileUri,
        expect.stringContaining('App.java'),
      );

      // Verify cached base text
      const cached = controller.getCachedBase('src/App.java');
      expect(cached?.trim()).toBe('public class App {\n  // old code\n}');

      controller.dispose();
    });

    it('falls back to EditorService if CommandService is unavailable', async () => {
      const openEditorMock = vi.fn().mockResolvedValue(undefined);
      const customEditorService = {
        openEditor: openEditorMock,
      };

      const controller = new GitDiffController({
        transport: mockTransport,
        editorService: customEditorService as never,
      });

      const fileUri = URI.file('/workspace/src/App.java');
      await controller.openDiffForResource(fileUri);

      expect(openEditorMock).toHaveBeenCalled();
      const callArg = openEditorMock.mock.calls[0]?.[0] as {
        original?: { resource?: URI };
        modified?: { resource?: URI };
      };
      expect(callArg.original?.resource?.scheme).toBe(GIT_DIFF_SCHEME);
      expect(callArg.modified?.resource).toBe(fileUri);

      controller.dispose();
    });
  });
});
