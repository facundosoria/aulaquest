import { ISCMService } from '@codingame/monaco-vscode-api/vscode/vs/workbench/contrib/scm/common/scm.service';
import { IModelService } from '@codingame/monaco-vscode-api/vscode/vs/editor/common/services/model.service';
import { ICommandService } from '@codingame/monaco-vscode-api/vscode/vs/platform/commands/common/commands.service';
import type { ISCMService as IScmService } from '@codingame/monaco-vscode-api/vscode/vs/workbench/contrib/scm/common/scm.service';
import type { IModelService as IModelServiceType } from '@codingame/monaco-vscode-api/vscode/vs/editor/common/services/model.service';
import type { ICommandService as ICommandServiceType } from '@codingame/monaco-vscode-api/vscode/vs/platform/commands/common/commands.service';
import type { IDisposable } from '@codingame/monaco-vscode-api/vscode/vs/base/common/lifecycle';
import type { WorkbenchBootstrapInstance } from '../bootstrap/workbench-bootstrap';
import { GitScmController, type GitStatusSource } from './git-scm';

/**
 * Registers the Source Control provider once the workbench services exist. Best-effort: a
 * workbench without the SCM override (tests, sandboxed env) simply skips the panel.
 */
export async function attachGitScm(
  instance: WorkbenchBootstrapInstance,
  statusSource: GitStatusSource,
): Promise<IDisposable | undefined> {
  if (typeof instance.getService !== 'function') return undefined;
  try {
    const scmService = (await instance.getService(ISCMService)) as IScmService | undefined;
    const modelService = (await instance.getService(IModelService)) as
      IModelServiceType | undefined;
    const commandService = (await instance.getService(ICommandService)) as
      ICommandServiceType | undefined;
    if (!scmService || !modelService || !commandService) return undefined;
    return new GitScmController({
      statusSource,
      scmService,
      createInputModel: () => modelService.createModel('', null),
      executeCommand: async (id, ...args) => {
        await commandService.executeCommand(id, ...args);
      },
    });
  } catch {
    return undefined;
  }
}
