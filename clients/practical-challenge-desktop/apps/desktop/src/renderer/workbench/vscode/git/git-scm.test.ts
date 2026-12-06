import { describe, expect, it, vi } from 'vitest';
import { Emitter } from '@codingame/monaco-vscode-api/vscode/vs/base/common/event';
import type {
  ISCMProvider,
  ISCMResource,
  ISCMResourceGroup,
} from '@codingame/monaco-vscode-api/vscode/vs/workbench/contrib/scm/common/scm';
import type { ISCMService } from '@codingame/monaco-vscode-api/vscode/vs/workbench/contrib/scm/common/scm.service';
import type { ITextModel } from '@codingame/monaco-vscode-api/vscode/vs/editor/common/model';
import { GitScmController, GIT_SCM_PROVIDER_ID, type GitStatusSource } from './git-scm';
import { GIT_SYNC_COMMAND_ID } from './git-sync';
import { GIT_VIEW_CHANGES_COMMAND_ID } from './git-diff';
import type { GitFileStatus } from './git-decorations';

function setup(initial: Record<string, GitFileStatus>) {
  const refresh = new Emitter<void>();
  let statuses = new Map(Object.entries(initial));
  const statusSource: GitStatusSource = {
    onDidRefresh: refresh.event,
    getStatuses: () => statuses,
    triggerRefresh: vi.fn(),
  };
  let registered: ISCMProvider | undefined;
  const repoDispose = vi.fn();
  const scmService = {
    registerSCMProvider: (provider: ISCMProvider) => {
      registered = provider;
      return { dispose: repoDispose };
    },
  } as unknown as ISCMService;
  const executeCommand = vi.fn(() => Promise.resolve());
  const controller = new GitScmController({
    statusSource,
    scmService,
    createInputModel: () => ({}) as ITextModel,
    executeCommand,
  });
  return {
    controller,
    provider: () => registered as ISCMProvider,
    executeCommand,
    repoDispose,
    update: (next: Record<string, GitFileStatus>) => {
      statuses = new Map(Object.entries(next));
      refresh.fire();
    },
  };
}

describe('GitScmController', () => {
  it('registers a provider whose only action is the platform sync', () => {
    const { provider } = setup({});
    const p = provider();
    expect(p.id).toBe(GIT_SCM_PROVIDER_ID);
    expect(p.acceptInputCommand?.id).toBe(GIT_SYNC_COMMAND_ID);
    expect(p.actionButton.get()?.command.id).toBe(GIT_SYNC_COMMAND_ID);
  });

  it('lists changed files from git status and keeps the count in sync', () => {
    const { provider, update } = setup({ 'src/A.java': 'M', 'notes.md': 'U' });
    const group = provider().groups[0] as ISCMResourceGroup;
    expect(group.resources.map((r) => r.sourceUri.path).sort()).toEqual([
      '/workspace/notes.md',
      '/workspace/src/A.java',
    ]);
    expect(provider().count.get()).toBe(2);

    update({ 'src/A.java': 'M' });
    expect(group.resources).toHaveLength(1);
    expect(provider().count.get()).toBe(1);
  });

  it('opens a resource through the read-only diff command', async () => {
    const { provider, executeCommand } = setup({ 'src/A.java': 'M' });
    const resource = provider().groups[0]?.resources[0] as ISCMResource;
    await resource.open(false);
    expect(executeCommand).toHaveBeenCalledWith(GIT_VIEW_CHANGES_COMMAND_ID, resource.sourceUri);
  });

  it('releases the repository on dispose', () => {
    const { controller, repoDispose } = setup({});
    controller.dispose();
    expect(repoDispose).toHaveBeenCalled();
  });
});
