import { URI } from '@codingame/monaco-vscode-api/vscode/vs/base/common/uri';
import { Emitter, type Event } from '@codingame/monaco-vscode-api/vscode/vs/base/common/event';
import type { IDisposable } from '@codingame/monaco-vscode-api/vscode/vs/base/common/lifecycle';
import { ThemeIcon } from '@codingame/monaco-vscode-api/vscode/vs/base/common/themables';
import { ResourceTree } from '@codingame/monaco-vscode-api/vscode/vs/base/common/resourceTree';
import { constObservable } from '@codingame/monaco-vscode-api/vscode/vs/base/common/observableInternal/observables/constObservable';
import { observableValue } from '@codingame/monaco-vscode-api/vscode/vs/base/common/observableInternal/observables/observableValue';
import type { ITextModel } from '@codingame/monaco-vscode-api/vscode/vs/editor/common/model';
import type {
  ISCMProvider,
  ISCMResource,
  ISCMResourceGroup,
} from '@codingame/monaco-vscode-api/vscode/vs/workbench/contrib/scm/common/scm';
import type { ISCMService } from '@codingame/monaco-vscode-api/vscode/vs/workbench/contrib/scm/common/scm.service';
import { WORKSPACE_ROOT, DEFAULT_SCHEME } from '../fs/index';
import { GIT_SYNC_COMMAND_ID, GIT_SYNC_COMMAND_LABEL } from './git-sync';
import { GIT_VIEW_CHANGES_COMMAND_ID } from './git-diff';
import type { GitFileStatus } from './git-decorations';

export const GIT_SCM_PROVIDER_ID = 'tpi-git';
export const GIT_SCM_GROUP_ID = 'changes';

const STATUS_ICON: Record<GitFileStatus, string> = {
  M: 'diff-modified',
  A: 'diff-added',
  U: 'diff-added',
};
const STATUS_TOOLTIP: Record<GitFileStatus, string> = {
  M: 'Modificado',
  A: 'Agregado',
  U: 'Sin seguimiento',
};

/** Source of `git status` results; GitDecorationsProvider satisfies it. */
export interface GitStatusSource {
  readonly onDidRefresh: Event<void>;
  getStatuses(): ReadonlyMap<string, GitFileStatus>;
  triggerRefresh(): void;
}

export interface GitScmOptions {
  readonly statusSource: GitStatusSource;
  readonly scmService: ISCMService;
  /** Creates the (unused) commit input box model; the platform fixes the commit message. */
  readonly createInputModel: () => ITextModel;
  readonly executeCommand: (id: string, ...args: unknown[]) => Promise<void>;
  readonly scheme?: string | undefined;
  readonly rootPath?: string | undefined;
}

/**
 * Feeds the VS Code Source Control view from the guest `git status`. The student cannot type a
 * commit message: the single action button runs the platform sync (commit + push).
 */
export class GitScmController implements IDisposable {
  private readonly _onDidChangeResources = new Emitter<void>();
  private readonly _onDidChangeResourceGroups = new Emitter<void>();
  private readonly count = observableValue<number | undefined>('tpiGitCount', 0);
  private readonly group: ISCMResourceGroup;
  private resources: ISCMResource[] = [];
  private readonly subscriptions: IDisposable[] = [];
  private readonly repository: { dispose(): void };
  private readonly scheme: string;
  private readonly rootPath: string;

  constructor(private readonly options: GitScmOptions) {
    this.scheme = options.scheme ?? DEFAULT_SCHEME;
    this.rootPath = options.rootPath ?? WORKSPACE_ROOT;

    const onDidChangeGroup = new Emitter<void>();
    const group = {
      id: GIT_SCM_GROUP_ID,
      label: 'Cambios',
      contextValue: undefined as string | undefined,
      hideWhenEmpty: false,
      multiDiffEditorEnableViewChanges: false,
      onDidChange: onDidChangeGroup.event,
      onDidChangeResources: this._onDidChangeResources.event,
      get resources(): readonly ISCMResource[] {
        return self.resources;
      },
      resourceTree: undefined as unknown as ResourceTree<ISCMResource, ISCMResourceGroup>,
      provider: undefined as unknown as ISCMProvider,
    };
    // eslint-disable-next-line @typescript-eslint/no-this-alias -- getter above reads live resources
    const self = this;
    this.group = group;
    group.resourceTree = new ResourceTree<ISCMResource, ISCMResourceGroup>(
      this.group,
      URI.from({ scheme: this.scheme, path: this.rootPath }),
    );

    const provider: ISCMProvider = {
      id: GIT_SCM_PROVIDER_ID,
      providerId: GIT_SCM_PROVIDER_ID,
      label: 'Cambios del reto',
      name: 'Git',
      rootUri: URI.from({ scheme: this.scheme, path: this.rootPath }),
      groups: [this.group],
      onDidChangeResourceGroups: this._onDidChangeResourceGroups.event,
      onDidChangeResources: this._onDidChangeResources.event,
      inputBoxTextModel: options.createInputModel(),
      contextValue: constObservable('tpi-git'),
      count: this.count,
      commitTemplate: constObservable(''),
      artifactProvider: constObservable(undefined),
      historyProvider: constObservable(undefined),
      actionButton: constObservable({
        command: { id: GIT_SYNC_COMMAND_ID, title: GIT_SYNC_COMMAND_LABEL },
        enabled: true,
      }),
      statusBarCommands: constObservable(undefined),
      acceptInputCommand: { id: GIT_SYNC_COMMAND_ID, title: GIT_SYNC_COMMAND_LABEL },
      getOriginalResource: () => Promise.resolve(null),
      dispose: () => {
        // nothing to release
      },
    };
    group.provider = provider;

    this.repository = options.scmService.registerSCMProvider(provider);
    this.subscriptions.push(
      options.statusSource.onDidRefresh(() => {
        this.rebuild();
      }),
    );
    this.rebuild();
    options.statusSource.triggerRefresh();
  }

  private rebuild(): void {
    const tree = this.group.resourceTree;
    tree.clear();
    this.resources = [];
    for (const [relPath, status] of this.options.statusSource.getStatuses()) {
      const sourceUri = URI.from({
        scheme: this.scheme,
        path: `${this.rootPath}/${relPath}`.replace(/\/+/g, '/'),
      });
      const icon = ThemeIcon.fromId(STATUS_ICON[status]);
      const resource: ISCMResource = {
        resourceGroup: this.group,
        sourceUri,
        decorations: { icon, iconDark: icon, tooltip: STATUS_TOOLTIP[status] },
        contextValue: status,
        command: { id: GIT_VIEW_CHANGES_COMMAND_ID, title: 'Ver cambios', arguments: [sourceUri] },
        multiDiffEditorOriginalUri: undefined,
        multiDiffEditorModifiedUri: undefined,
        open: async () => {
          await this.options.executeCommand(GIT_VIEW_CHANGES_COMMAND_ID, sourceUri);
        },
      };
      this.resources.push(resource);
      tree.add(sourceUri, resource);
    }
    this.count.set(this.resources.length, undefined);
    this._onDidChangeResources.fire();
  }

  dispose(): void {
    for (const s of this.subscriptions) s.dispose();
    this.subscriptions.length = 0;
    this.repository.dispose();
    this._onDidChangeResources.dispose();
    this._onDidChangeResourceGroups.dispose();
  }
}
