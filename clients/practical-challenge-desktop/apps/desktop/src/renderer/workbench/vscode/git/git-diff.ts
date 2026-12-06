import { URI } from '@codingame/monaco-vscode-api/vscode/vs/base/common/uri';
import { CommandsRegistry } from '@codingame/monaco-vscode-api/vscode/vs/platform/commands/common/commands';
import {
  MenuRegistry,
  MenuId,
} from '@codingame/monaco-vscode-api/vscode/vs/platform/actions/common/actions';
import { ContextKeyExpr } from '@codingame/monaco-vscode-api/vscode/vs/platform/contextkey/common/contextkey';
import type { ICommandService } from '@codingame/monaco-vscode-api/vscode/vs/platform/commands/common/commands.service';
import type { IEditorService } from '@codingame/monaco-vscode-api/vscode/vs/workbench/services/editor/common/editorService.service';
import type { IFileService } from '@codingame/monaco-vscode-api/vscode/vs/platform/files/common/files.service';
import type { IDisposable } from '@codingame/monaco-vscode-api/vscode/vs/base/common/lifecycle';
import type { WorkbenchTransport } from '../workbench-transport';
import { resolveWorkspaceRelativePath, WORKSPACE_ROOT, DEFAULT_SCHEME } from '../fs/index';

export const GIT_VIEW_CHANGES_COMMAND_ID = 'tpi.git.viewChanges';
export const GIT_VIEW_CHANGES_LABEL = 'Ver cambios';
export const GIT_DIFF_SCHEME = 'git-diff-base';

export interface GitDiffOptions {
  readonly transport: WorkbenchTransport;
  readonly commandService?: ICommandService | undefined;
  readonly editorService?: IEditorService | undefined;
  readonly fileService?: IFileService | undefined;
  readonly scheme?: string | undefined;
  readonly rootPath?: string | undefined;
}

/**
 * Reconstructs the original (HEAD) text of a file from its current text and unified diff.
 * Returns null if diff parsing fails or no changes apply to this file.
 */
export function reconstructOriginalFromDiff(currentText: string, diffText: string): string | null {
  if (!diffText.trim()) {
    return currentText;
  }

  // Parse unified diff hunks
  // Each hunk starts with @@ -oldStart,oldCount +newStart,newCount @@
  const currentLines = currentText.split('\n');
  const hunks: {
    newStart: number;
    newCount: number;
    oldLines: string[];
    newLines: string[];
  }[] = [];

  const diffLines = diffText.split('\n');
  let currentHunk: {
    newStart: number;
    newCount: number;
    oldLines: string[];
    newLines: string[];
  } | null = null;

  for (const line of diffLines) {
    if (line.startsWith('@@ ')) {
      const match = /^@@ -(\d+)(?:,(\d+))? \+(\d+)(?:,(\d+))? @@/.exec(line);
      if (match) {
        const newStart = parseInt(match[3] ?? '1', 10);
        const newCount = match[4] !== undefined ? parseInt(match[4], 10) : 1;
        currentHunk = {
          newStart,
          newCount,
          oldLines: [],
          newLines: [],
        };
        hunks.push(currentHunk);
      }
      continue;
    }

    if (!currentHunk) continue;

    if (line.startsWith('-')) {
      currentHunk.oldLines.push(line.slice(1));
    } else if (line.startsWith('+')) {
      currentHunk.newLines.push(line.slice(1));
    } else if (line.startsWith(' ') || line === '') {
      currentHunk.oldLines.push(line.slice(1));
      currentHunk.newLines.push(line.slice(1));
    }
  }

  if (hunks.length === 0) {
    return currentText;
  }

  // Apply reverse diff to currentLines
  // Sort hunks descending by newStart to apply without offset invalidation
  const sortedHunks = [...hunks].sort((a, b) => b.newStart - a.newStart);
  const resultLines = [...currentLines];

  for (const hunk of sortedHunks) {
    const startIndex = Math.max(0, hunk.newStart - 1);
    resultLines.splice(startIndex, hunk.newCount, ...hunk.oldLines);
  }

  return resultLines.join('\n');
}

/**
 * Controller and command registration for 'Ver cambios' (tpi.git.viewChanges).
 * Opens the VS Code diff editor comparing HEAD vs Working Tree using 'git diff --path'.
 */
export class GitDiffController implements IDisposable {
  private readonly transport: WorkbenchTransport;
  private readonly commandService: ICommandService | undefined;
  private readonly editorService: IEditorService | undefined;
  private readonly fileService: IFileService | undefined;
  private readonly scheme: string;
  private readonly rootPath: string;

  private disposables: IDisposable[] = [];
  private baseCache = new Map<string, string>();

  constructor(options: GitDiffOptions) {
    this.transport = options.transport;
    this.commandService = options.commandService;
    this.editorService = options.editorService;
    this.fileService = options.fileService;
    this.scheme = options.scheme ?? DEFAULT_SCHEME;
    this.rootPath = options.rootPath ?? WORKSPACE_ROOT;

    this.registerCommandsAndMenus();
  }

  private registerCommandsAndMenus(): void {
    const cmdDisposable = CommandsRegistry.registerCommand({
      id: GIT_VIEW_CHANGES_COMMAND_ID,
      handler: (accessor, ...args: unknown[]) => {
        let targetUri: URI | undefined;

        // Contextual menu in Explorer passes either a URI or an ExplorerItem with resourceUri
        const firstArg = args[0] as { resourceUri?: URI } | URI | undefined;
        if (firstArg instanceof URI) {
          targetUri = firstArg;
        } else if (
          firstArg &&
          typeof firstArg === 'object' &&
          'resourceUri' in firstArg &&
          firstArg.resourceUri instanceof URI
        ) {
          targetUri = firstArg.resourceUri;
        }

        const editorService =
          this.editorService ??
          (typeof accessor.get === 'function'
            ? accessor.get<IEditorService>('IEditorService' as never)
            : undefined);
        const commandService =
          this.commandService ??
          (typeof accessor.get === 'function'
            ? accessor.get<ICommandService>('ICommandService' as never)
            : undefined);

        void this.openDiffForResource(targetUri, { editorService, commandService });
      },
    });
    this.disposables.push(cmdDisposable);

    // Explorer Context Menu item
    const whenCondition = ContextKeyExpr.deserialize(
      '!explorerResourceIsFolder && resourceHasProvider',
    );
    const menuDisposable = MenuRegistry.appendMenuItem(MenuId.ExplorerContext, {
      group: 'navigation',
      order: 15,
      command: {
        id: GIT_VIEW_CHANGES_COMMAND_ID,
        title: GIT_VIEW_CHANGES_LABEL,
      },
      ...(whenCondition !== undefined ? { when: whenCondition } : {}),
    });
    this.disposables.push(menuDisposable);
  }

  public async fetchGitDiff(relPath: string): Promise<string> {
    const terminalExec = this.transport.terminalExec;
    if (!terminalExec) {
      return '';
    }

    return new Promise<string>((resolve) => {
      let buffer = '';
      let activeExecId: string | null = null;

      const cleanup = (): void => {
        clearTimeout(timeout);
        unsub();
      };

      const timeout = setTimeout(() => {
        cleanup();
        resolve(buffer);
      }, 10_000);

      const unsub = this.transport.onOutput((event: unknown) => {
        const ev = event as
          | { s?: string; t?: string; stream?: string; data?: string; execId?: string }
          | null
          | undefined;
        if (ev?.s === 'runner') {
          if (ev.t === 'exec-output') {
            if (activeExecId === null && typeof ev.execId === 'string') {
              activeExecId = ev.execId;
            }
            if (activeExecId && ev.execId && ev.execId !== activeExecId) {
              return;
            }
            if (ev.stream === 'stdout' && typeof ev.data === 'string') {
              buffer += ev.data;
            }
          } else if (ev.t === 'exec-done') {
            if (activeExecId && ev.execId && ev.execId !== activeExecId) {
              return;
            }
            cleanup();
            resolve(buffer);
          }
        }
      });

      terminalExec(`git diff ${relPath}`).catch(() => {
        cleanup();
        resolve(buffer);
      });
    });
  }

  public async openDiffForResource(
    resource?: URI,
    services?: {
      readonly editorService?: unknown;
      readonly commandService?: unknown;
    },
  ): Promise<void> {
    if (!resource) return;

    let relPath: string;
    try {
      relPath = resolveWorkspaceRelativePath(resource, this.rootPath);
    } catch {
      return;
    }

    // 1. Read current text from workspace
    const currentText = await this.transport.readFile(relPath).catch(() => '');

    // 2. Fetch diff from guest via 'git diff <path>'
    const diffText = await this.fetchGitDiff(relPath);

    // 3. Reconstruct base text
    const originalText = reconstructOriginalFromDiff(currentText, diffText) ?? '';

    // Cache the base version
    this.baseCache.set(relPath, originalText);

    const baseUri = URI.from({
      scheme: GIT_DIFF_SCHEME,
      path: `/${relPath}`,
      query: 'HEAD',
    });

    const title = `${relPath.split('/').pop() ?? relPath} (Trabajando ↔ HEAD)`;

    const commandService = (services?.commandService ?? this.commandService) as
      { executeCommand: (id: string, ...args: unknown[]) => Promise<unknown> } | undefined;

    if (commandService && typeof commandService.executeCommand === 'function') {
      await commandService.executeCommand('vscode.diff', baseUri, resource, title);
      return;
    }

    const editorService = (services?.editorService ?? this.editorService) as
      { openEditor: (desc: unknown) => Promise<unknown> } | undefined;

    if (editorService && typeof editorService.openEditor === 'function') {
      await editorService.openEditor({
        original: { resource: baseUri },
        modified: { resource },
        label: title,
        options: { pinned: true },
      });
    }
  }

  public getCachedBase(relPath: string): string | undefined {
    return this.baseCache.get(relPath);
  }

  dispose(): void {
    for (const d of this.disposables) {
      d.dispose();
    }
    this.disposables = [];
    this.baseCache.clear();
  }
}
