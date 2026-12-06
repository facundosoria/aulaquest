import { URI } from '@codingame/monaco-vscode-api/vscode/vs/base/common/uri';
import { registerCustomProvider } from '@codingame/monaco-vscode-files-service-override';
import type { TpiApi } from '../../../shared/ipc';
import { t } from '../../i18n';
import { createWorkbenchTransport } from './workbench-transport';
import { TpiFileSystemProvider, DEFAULT_SCHEME, WORKSPACE_ROOT } from './fs';
import { bootstrapVscodeWorkbench } from './bootstrap';
import { renderWorkbenchChrome } from './workbench-chrome';
import { createTutorView, type TutorViewInstance } from './panels/tutor-view';
import { createTerminalView } from './panels/terminal-view';
import type { IDecorationsService } from '@codingame/monaco-vscode-api/vscode/vs/workbench/services/decorations/common/decorations.service';
import { GitSyncController } from './git/git-sync';
import { GitDiffController } from './git/git-diff';
import { GitDecorationsProvider } from './git/git-decorations';
import { attachGitScm } from './git/git-scm-attach';
import type { IDisposable } from '@codingame/monaco-vscode-api/vscode/vs/base/common/lifecycle';
import { installWorkbenchClipboardGuard, type ActiveClipboardContext } from './clipboard-guard';
import { resolveWorkspaceRelativePath } from './fs/tpi-file-system-provider';
import { registerEditorSaver } from './editor-saver';
import { observeEditorInsertion, type InsertionModel } from '../editor/insertion-capture';
import { getSharedInMemoryClipboard } from './clipboard/in-memory-clipboard';
import { IModelService } from '@codingame/monaco-vscode-api/vscode/vs/editor/common/services/model.service';

/**
 * Mounts the real VS Code workbench used by VM builds.
 *
 * The provider is registered before the workbench services are initialized so every model,
 * explorer operation, and save goes through the preload workbench bridge. No host path is exposed.
 */
export function mountVscodeWorkbench(root: HTMLElement, api: TpiApi = window.tpi): () => void {
  // Keep headless DOM tests independent of the browser-only chrome primitives. `ownerDocument`
  // is inherited by real DOM elements, so use the same structural check as the bootstrap rather
  // than `hasOwnProperty`, which incorrectly selected this branch in the packaged app.
  if (!Reflect.has(root, 'ownerDocument')) {
    const container = document.createElement('div');
    container.className = 'vscode-workbench-container';
    container.style.height = '100%';
    container.style.flex = '1 1 auto';
    container.style.minHeight = '0';
    container.style.width = '100%';
    root.replaceChildren(container);
    const transport = createWorkbenchTransport(api);
    const gitSync = new GitSyncController({
      transport,
      pushRelay: () =>
        typeof api.workbench.push === 'function' ? api.workbench.push() : Promise.resolve(false),
    });
    const gitDiff = new GitDiffController({ transport });
    let gitDecorations: GitDecorationsProvider | undefined;
    let gitScm: IDisposable | undefined;
    const provider = new TpiFileSystemProvider(transport, {
      scheme: DEFAULT_SCHEME,
      onDirty: () => {
        gitSync.markDirty();
      },
    });
    registerCustomProvider(DEFAULT_SCHEME, provider);
    const workspaceUri = URI.from({ scheme: DEFAULT_SCHEME, path: WORKSPACE_ROOT });
    let disposed = false;
    let bootstrapDispose: (() => void) | undefined;
    void bootstrapVscodeWorkbench({ container, transport, workspaceUri }).then(
      async (instance) => {
        bootstrapDispose = instance.dispose;
        if (typeof instance.getService === 'function') {
          try {
            const decorationsModule =
              (await import('@codingame/monaco-vscode-api/vscode/vs/workbench/services/decorations/common/decorations.service')) as {
                IDecorationsService?: unknown;
              };
            const idSymbol = decorationsModule.IDecorationsService;
            if (idSymbol) {
              const decorationsService = (await instance.getService(
                idSymbol,
              )) as IDecorationsService;
              gitDecorations = new GitDecorationsProvider({ transport, decorationsService });
              gitScm = await attachGitScm(instance, gitDecorations);
            }
          } catch {
            // Decorations service not available in test/sandboxed env
          }
        }
        if (disposed) {
          gitScm?.dispose();
          gitDecorations?.dispose();
          instance.dispose();
        }
      },
      () => {
        // Ignored
      },
    );
    return () => {
      disposed = true;
      bootstrapDispose?.();
      gitScm?.dispose();
      gitDecorations?.dispose();
      gitDiff.dispose();
      gitSync.dispose();
      root.replaceChildren();
    };
  }
  let activeTutorView: TutorViewInstance | undefined;
  const transport = createWorkbenchTransport(api);
  const gitSync = new GitSyncController({
    transport,
    pushRelay: () =>
      typeof api.workbench.push === 'function' ? api.workbench.push() : Promise.resolve(false),
  });
  const gitDiff = new GitDiffController({ transport });
  let gitDecorations: GitDecorationsProvider | undefined;
  let gitScm: IDisposable | undefined;
  let disposeInsertionCapture: (() => void) | undefined;

  const chrome = renderWorkbenchChrome(root, api, {
    transport,
    gitSyncController: gitSync,
    focusTutor: async () => {
      try {
        const { setPartVisibility, Parts } =
          await import('@codingame/monaco-vscode-workbench-service-override/common');
        setPartVisibility(Parts.AUXILIARYBAR_PART, true);
      } catch {
        // monaco common not available (e.g. headless/test environment)
      }
      activeTutorView?.focusInput();
    },
  });
  const container = chrome.workbenchHost;
  let activeEditorService:
    | {
        activeTextEditorControl?: unknown;
        activeEditor?: { resource?: URI };
        saveAll?: () => Promise<unknown>;
      }
    | undefined;
  const unregisterEditorSaver = registerEditorSaver(async () => {
    await activeEditorService?.saveAll?.();
  });

  const getActiveContext = (): ActiveClipboardContext | undefined => {
    if (!activeEditorService) return undefined;
    try {
      const editorControl = activeEditorService.activeTextEditorControl as
        | {
            getSelection?: () => {
              startLineNumber: number;
              startColumn: number;
              endLineNumber: number;
              endColumn: number;
            };
            getModel?: () => { uri?: URI };
            getModifiedEditor?: () => {
              getSelection?: () => {
                startLineNumber: number;
                startColumn: number;
                endLineNumber: number;
                endColumn: number;
              };
              getModel?: () => { uri?: URI };
            };
          }
        | undefined;

      let codeEditor = editorControl;
      if (editorControl && typeof editorControl.getModifiedEditor === 'function') {
        codeEditor = editorControl.getModifiedEditor();
      }

      const activeInput = activeEditorService.activeEditor;
      const model = codeEditor?.getModel?.();
      const resourceUri = model?.uri ?? activeInput?.resource;
      if (!resourceUri) return undefined;

      const relPath = resolveWorkspaceRelativePath(resourceUri, WORKSPACE_ROOT);
      if (!relPath) return undefined;

      const sel = codeEditor?.getSelection?.();
      return {
        file: relPath,
        range: {
          startLine: sel && sel.startLineNumber >= 1 ? sel.startLineNumber : 1,
          startColumn: sel && sel.startColumn >= 1 ? sel.startColumn : 1,
          endLine: sel && sel.endLineNumber >= 1 ? sel.endLineNumber : 1,
          endColumn: sel && sel.endColumn >= 1 ? sel.endColumn : 1,
        },
      };
    } catch {
      return undefined;
    }
  };

  const disposeClipboardGuard = installWorkbenchClipboardGuard({
    container: root,
    transport,
    getActiveContext,
  });
  container.className = 'vscode-workbench-container tpi-workbench-vscode-host';
  container.style.height = '100%';
  container.style.flex = '1 1 auto';
  container.style.minHeight = '0';
  container.style.width = '100%';
  const provider = new TpiFileSystemProvider(transport, {
    scheme: DEFAULT_SCHEME,
    canModify: () => chrome.lock.checkCanModify(),
    onDirty: () => {
      gitSync.markDirty();
    },
  });
  registerCustomProvider(DEFAULT_SCHEME, provider);
  const workspaceUri = URI.from({ scheme: DEFAULT_SCHEME, path: WORKSPACE_ROOT });

  let tutorCustomViewDisposable: { dispose: () => void } | undefined;
  if (typeof api.workbench.tutor === 'function' && typeof api.workbench.onTutor === 'function') {
    void import('@codingame/monaco-vscode-workbench-service-override/common')
      .then(({ registerCustomView, ViewContainerLocation }) => {
        if (disposed) return;
        tutorCustomViewDisposable = registerCustomView({
          id: 'tpi.tutor.view',
          name: t('workbench.tutor.title'),
          location: ViewContainerLocation.AuxiliaryBar,
          renderBody: (bodyContainer: HTMLElement) => {
            fillViewBody(bodyContainer);
            const view = createTutorView({
              api: {
                tutor: (cmd) => api.workbench.tutor(cmd),
                onTutor: (listener) => api.workbench.onTutor(listener),
              },
              t,
            });
            activeTutorView = view;
            bodyContainer.appendChild(view.element);
            return {
              dispose: () => {
                if (activeTutorView === view) activeTutorView = undefined;
                view.dispose();
              },
            };
          },
        });
      })
      .catch(() => {
        // In headless or sandboxed environments where monaco common cannot be loaded
      });
  }

  let terminalCustomViewDisposable: { dispose: () => void } | undefined;
  if (typeof api.workbench.terminal.exec === 'function') {
    void import('@codingame/monaco-vscode-workbench-service-override/common')
      .then(({ registerCustomView, ViewContainerLocation }) => {
        if (disposed) return;
        terminalCustomViewDisposable = registerCustomView({
          id: 'tpi.terminal.view',
          name: t('workbench.terminal.title'),
          location: ViewContainerLocation.Panel,
          renderBody: (bodyContainer: HTMLElement) => {
            fillViewBody(bodyContainer);
            const view = createTerminalView({ api });
            bodyContainer.appendChild(view.element);
            view.mount();
            return {
              dispose: () => {
                view.dispose();
              },
            };
          },
        });
      })
      .catch(() => {
        // In headless or sandboxed environments where monaco common cannot be loaded
      });
  }

  let disposed = false;
  let bootstrapDispose: (() => void) | undefined;
  void bootstrapVscodeWorkbench({
    container,
    transport,
    workspaceUri,
  }).then(
    async (instance) => {
      bootstrapDispose = instance.dispose;
      if (typeof instance.getService === 'function') {
        try {
          const models = (await instance.getService(IModelService)) as {
            getModels(): InsertionModel[];
            onModelAdded(listener: (model: InsertionModel) => void): IDisposable;
            onModelRemoved(listener: (model: InsertionModel) => void): IDisposable;
          };
          const tracked = new Map<InsertionModel, () => void>();
          const track = (model: InsertionModel): void => {
            if (tracked.has(model)) return;
            tracked.set(
              model,
              observeEditorInsertion(model, {
                relativeFile: (candidate) => {
                  if (candidate.uri.scheme !== DEFAULT_SCHEME) return undefined;
                  try {
                    return (
                      resolveWorkspaceRelativePath(candidate.uri.path, WORKSPACE_ROOT) || undefined
                    );
                  } catch {
                    return undefined;
                  }
                },
                clipboardText: () => getSharedInMemoryClipboard().readText(),
                capture: (frame) => transport.capture(frame),
              }),
            );
          };
          const untrack = (model: InsertionModel): void => {
            tracked.get(model)?.();
            tracked.delete(model);
          };
          models.getModels().forEach(track);
          const added = models.onModelAdded(track);
          const removed = models.onModelRemoved(untrack);
          disposeInsertionCapture = () => {
            added.dispose();
            removed.dispose();
            tracked.forEach((dispose) => {
              dispose();
            });
            tracked.clear();
          };
        } catch {
          // Model service is unavailable in the headless workbench.
        }
        try {
          const decorationsModule =
            (await import('@codingame/monaco-vscode-api/vscode/vs/workbench/services/decorations/common/decorations.service')) as {
              IDecorationsService?: unknown;
            };
          const idSymbol = decorationsModule.IDecorationsService;
          if (idSymbol) {
            const decorationsService = (await instance.getService(idSymbol)) as IDecorationsService;
            gitDecorations = new GitDecorationsProvider({ transport, decorationsService });
            gitScm = await attachGitScm(instance, gitDecorations);
          }
        } catch {
          // Decorations service not available in test/sandboxed env
        }

        try {
          const editorModule =
            (await import('@codingame/monaco-vscode-api/vscode/vs/workbench/services/editor/common/editorService.service')) as {
              IEditorService?: unknown;
            };
          const editorSymbol = editorModule.IEditorService;
          if (editorSymbol) {
            activeEditorService = (await instance.getService(
              editorSymbol,
            )) as typeof activeEditorService;
          }
        } catch {
          // Editor service not available in test/sandboxed env
        }
      }
      if (disposed) {
        disposeInsertionCapture?.();
        gitScm?.dispose();
        gitDecorations?.dispose();
        instance.dispose();
        return;
      }
      void revealStudentParts();
    },
    () => {
      // The workbench owns its error UI; avoid an unhandled promise rejection in the renderer.
    },
  );

  return () => {
    disposed = true;
    disposeInsertionCapture?.();
    bootstrapDispose?.();
    gitScm?.dispose();
    gitDecorations?.dispose();
    gitDiff.dispose();
    gitSync.dispose();
    unregisterEditorSaver();
    disposeClipboardGuard();
    tutorCustomViewDisposable?.dispose();
    terminalCustomViewDisposable?.dispose();
    chrome.dispose();
  };
}

/**
 * VS Code wraps the body of a custom view in a flex container with no height of its own (only its
 * parent has one), so a view sized with `height: 100%` collapses to its content. Giving the
 * container the full height lets the view fill the panel and scroll inside.
 */
function fillViewBody(bodyContainer: HTMLElement): void {
  bodyContainer.style.height = '100%';
  bodyContainer.style.minHeight = '0';
  bodyContainer.style.minWidth = '0';
}

/**
 * The bootstrap hides the bottom panel with the title and status bars; the terminal lives there and
 * the tutor in the side bar, so both are shown once the workbench is up.
 */
async function revealStudentParts(): Promise<void> {
  try {
    const { setPartVisibility, Parts } =
      await import('@codingame/monaco-vscode-workbench-service-override/common');
    setPartVisibility(Parts.PANEL_PART, true);
    setPartVisibility(Parts.AUXILIARYBAR_PART, true);
  } catch {
    // monaco common not available (e.g. headless/test environment)
  }
}
