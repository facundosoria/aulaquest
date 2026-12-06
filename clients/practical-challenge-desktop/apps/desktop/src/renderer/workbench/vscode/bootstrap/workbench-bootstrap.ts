import { URI } from '@codingame/monaco-vscode-api/vscode/vs/base/common/uri';
import { Event } from '@codingame/monaco-vscode-api/vscode/vs/base/common/event';
import { IWorkbenchLayoutService } from '@codingame/monaco-vscode-api/services';
import { Parts } from '@codingame/monaco-vscode-api/vscode/vs/workbench/services/layout/browser/layoutService';
import { clearPersistedWorkbenchState } from './persisted-state';
import { IWorkspacesService } from '@codingame/monaco-vscode-api/vscode/vs/platform/workspaces/common/workspaces.service';
import { IClipboardService } from '@codingame/monaco-vscode-api/vscode/vs/platform/clipboard/common/clipboardService.service';
import type { IWorkbenchConstructionOptions } from '@codingame/monaco-vscode-api/vscode/vs/workbench/browser/web.api';
import { ColorScheme } from '@codingame/monaco-vscode-api/vscode/vs/workbench/browser/web.api';

import type { WorkbenchTransport } from '../workbench-transport';
import { setupLocalWorkers } from './workers';
import { resolveTokenTheme, buildTokenColorRules, buildWorkbenchColorMap } from './theme';
import {
  getProhibitedServiceOverrides,
  PROHIBITED_SERVICES_CONFIG_DEFAULTS,
} from './prohibited-services';
import { observeWorkbenchLayout } from './workbench-layout';
import { installWorkbenchActivityBarPolicy } from './workbench-policy';
import { getSharedInMemoryClipboard } from '../clipboard/in-memory-clipboard';

export interface VscodeBootstrapOptions {
  container: HTMLElement;
  transport: WorkbenchTransport;
  workspaceUri?: URI;
  additionalOverrides?: Record<string, unknown>;
  onInitialized?: () => void;
}

export interface WorkbenchBootstrapInstance {
  readonly container: HTMLElement;
  readonly workspaceUri: URI;
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  readonly getService?: (identifier: any) => Promise<any>;
  readonly dispose: () => void;
}

/**
 * Builds the strict, closed IWorkbenchConstructionOptions for the assessment workbench.
 */
export function buildWorkbenchConstructionOptions(
  workspaceUri: URI,
): IWorkbenchConstructionOptions {
  const tokenTheme = resolveTokenTheme();
  const colorMap = buildWorkbenchColorMap(tokenTheme);

  return {
    // Single local workspace root
    workspaceProvider: {
      workspace: { folderUri: workspaceUri },
      trusted: true,
      open: () => Promise.resolve(false),
    },
    // The Explorer is the only student-facing sidebar. Force it on every fresh/reloaded
    // workbench so persisted VS Code layout state cannot leave the sidebar at 0x0.
    defaultLayout: {
      force: true,
      views: [{ id: 'workbench.view.explorer' }],
    },
    // Only extensions statically imported by this bundle are registered. The gallery and
    // extension-management surface stay disabled below; disabling every extension here
    // would also prevent the packaged language grammars from activating.
    additionalBuiltinExtensions: [],
    // Closed trusted domains
    additionalTrustedDomains: [],
    enableWorkspaceTrust: false,
    // Theme derived entirely from UI tokens
    initialColorTheme: {
      // The assessment UI is intentionally dark; token extraction supplies all actual colors.
      themeType: ColorScheme.DARK,
      colors: colorMap,
    },
    // Hardened defaults disabling telemetry, updates, terminal, remote, experiments
    configurationDefaults: {
      ...PROHIBITED_SERVICES_CONFIG_DEFAULTS,
      'workbench.layoutControl.enabled': false,
      'workbench.statusBar.visible': false,
      'window.commandCenter': false,
      // What the student sees is what is built, run, committed and submitted: save shortly after typing.
      'files.autoSave': 'afterDelay',
      'files.autoSaveDelay': 1000,
      'workbench.colorCustomizations': colorMap,
      // Grammar colors are derived from the same UI tokens as the workbench chrome.
      'editor.tokenColorCustomizations': {
        semanticHighlighting: false,
        textMateRules: buildTokenColorRules(tokenTheme),
      },
    },
  };
}

/**
 * Asynchronously loads the required monaco-vscode service overrides and services.
 * Using dynamic import allows tests running in Node/jsdom without CSS loader to test
 * options, themes, and configuration without loading stylesheets at import time.
 */
async function loadWorkbenchDependencies() {
  /* eslint-disable @typescript-eslint/no-deprecated -- service override packages expose default APIs */
  const [
    { initialize: initServices, getService },
    { default: getWorkbenchServiceOverride },
    { default: getFileServiceOverride },
    { default: getEnvironmentServiceOverride },
    { default: getHostServiceOverride },
    { default: getLayoutServiceOverride },
    { default: getQuickAccessServiceOverride },
    { default: getKeybindingsServiceOverride },
    { default: getConfigurationServiceOverride },
    { default: getModelServiceOverride },
    { default: getMarkersServiceOverride },
    { default: getOutputServiceOverride },
    { default: getSearchServiceOverride },
    { default: getStorageServiceOverride },
    { default: getLifecycleServiceOverride },
    { default: getExplorerServiceOverride },
    { default: getScmServiceOverride },
    { default: getThemeServiceOverride },
    { default: getTextMateServiceOverride },
    { default: getLanguagesServiceOverride },
    markdown,
    java,
    python,
    json,
    xml,
    yaml,
    seti,
  ] = await Promise.all([
    import('@codingame/monaco-vscode-api/services'),
    import('@codingame/monaco-vscode-workbench-service-override'),
    import('@codingame/monaco-vscode-files-service-override'),
    import('@codingame/monaco-vscode-environment-service-override'),
    import('@codingame/monaco-vscode-host-service-override'),
    import('@codingame/monaco-vscode-layout-service-override'),
    import('@codingame/monaco-vscode-quickaccess-service-override'),
    import('@codingame/monaco-vscode-keybindings-service-override'),
    import('@codingame/monaco-vscode-configuration-service-override'),
    import('@codingame/monaco-vscode-model-service-override'),
    import('@codingame/monaco-vscode-markers-service-override'),
    import('@codingame/monaco-vscode-output-service-override'),
    import('@codingame/monaco-vscode-search-service-override'),
    import('@codingame/monaco-vscode-storage-service-override'),
    import('@codingame/monaco-vscode-lifecycle-service-override'),
    import('@codingame/monaco-vscode-explorer-service-override'),
    import('@codingame/monaco-vscode-scm-service-override'),
    import('@codingame/monaco-vscode-theme-service-override'),
    import('@codingame/monaco-vscode-textmate-service-override'),
    import('@codingame/monaco-vscode-languages-service-override'),
    import('@codingame/monaco-vscode-markdown-basics-default-extension'),
    import('@codingame/monaco-vscode-java-default-extension'),
    import('@codingame/monaco-vscode-python-default-extension'),
    import('@codingame/monaco-vscode-json-default-extension'),
    import('@codingame/monaco-vscode-xml-default-extension'),
    import('@codingame/monaco-vscode-yaml-default-extension'),
    import('@codingame/monaco-vscode-typescript-basics-default-extension'),
    import('@codingame/monaco-vscode-typescript-language-features-default-extension'),
    import('@codingame/monaco-vscode-html-default-extension'),
    import('@codingame/monaco-vscode-css-default-extension'),
    import('@codingame/monaco-vscode-theme-seti-default-extension'),
  ]);
  /* eslint-enable @typescript-eslint/no-deprecated */

  return {
    initServices,
    getService,
    getWorkbenchServiceOverride,
    getFileServiceOverride,
    getEnvironmentServiceOverride,
    getHostServiceOverride,
    getLayoutServiceOverride,
    getQuickAccessServiceOverride,
    getKeybindingsServiceOverride,
    getConfigurationServiceOverride,
    getModelServiceOverride,
    getMarkersServiceOverride,
    getOutputServiceOverride,
    getSearchServiceOverride,
    getStorageServiceOverride,
    getLifecycleServiceOverride,
    getExplorerServiceOverride,
    getScmServiceOverride,
    getThemeServiceOverride,
    getTextMateServiceOverride,
    getLanguagesServiceOverride,
    markdown,
    java,
    python,
    json,
    xml,
    yaml,
    seti,
  };
}

/**
 * Workspaces are deliberately single-folder and non-persistent in the assessment app.
 * The stock API fallback throws for recent-workspace queries during title/menu startup;
 * returning an empty immutable history keeps those UI paths safe and closed.
 */
function getSafeWorkspacesServiceOverride(): Record<string, unknown> {
  return {
    [IWorkspacesService.toString()]: {
      _serviceBrand: undefined,
      onDidChangeRecentlyOpened: Event.None,
      enterWorkspace: () => Promise.resolve(undefined),
      createUntitledWorkspace: () => Promise.reject(new Error('Untitled workspaces are disabled')),
      deleteUntitledWorkspace: () => Promise.resolve(),
      getWorkspaceIdentifier: (workspaceUri: URI) => Promise.resolve({ uri: workspaceUri }),
      addRecentlyOpened: () => Promise.resolve(),
      removeRecentlyOpened: () => Promise.resolve(),
      clearRecentlyOpened: () => Promise.resolve(),
      getRecentlyOpened: () => Promise.resolve({ workspaces: [], files: [] }),
      getDirtyWorkspaces: () => Promise.resolve([]),
    },
  };
}

/**
 * Bootstraps the real VS Code workbench inside the specified container.
 */
export async function bootstrapVscodeWorkbench(
  options: VscodeBootstrapOptions,
): Promise<WorkbenchBootstrapInstance> {
  // 1. Setup local workers
  setupLocalWorkers();

  // 2. Resolve workspace URI (default: file:///workspace)
  const workspaceUri = options.workspaceUri ?? URI.file('/workspace');

  // 3. Collect service overrides and configuration
  const constructionOptions = buildWorkbenchConstructionOptions(workspaceUri);
  const prohibitedOverrides = getProhibitedServiceOverrides();

  // In headless/Node unit tests without real DOM layout, skip live Monaco workbench initialization
  if (typeof window !== 'undefined' && 'ownerDocument' in options.container) {
    await clearPersistedWorkbenchState();
    const {
      initServices,
      getService,
      getWorkbenchServiceOverride,
      getFileServiceOverride,
      getEnvironmentServiceOverride,
      getHostServiceOverride,
      getLayoutServiceOverride,
      getQuickAccessServiceOverride,
      getKeybindingsServiceOverride,
      getConfigurationServiceOverride,
      getModelServiceOverride,
      getMarkersServiceOverride,
      getOutputServiceOverride,
      getSearchServiceOverride,
      getStorageServiceOverride,
      getLifecycleServiceOverride,
      getExplorerServiceOverride,
      getScmServiceOverride,
      getThemeServiceOverride,
      getTextMateServiceOverride,
      getLanguagesServiceOverride,
      markdown,
      java,
      python,
      json,
      xml,
      yaml,
      seti,
    } = await loadWorkbenchDependencies();

    const serviceOverrides: Record<string, unknown> = {
      ...getEnvironmentServiceOverride(),
      ...getHostServiceOverride(),
      ...getLayoutServiceOverride(),
      ...getQuickAccessServiceOverride(),
      ...getKeybindingsServiceOverride(),
      ...getConfigurationServiceOverride(),
      ...getModelServiceOverride(),
      ...getMarkersServiceOverride(),
      ...getOutputServiceOverride(),
      ...getSearchServiceOverride(),
      ...getStorageServiceOverride(),
      ...getLifecycleServiceOverride(),
      ...getExplorerServiceOverride(),
      ...getScmServiceOverride(),
      ...getThemeServiceOverride(),
      ...getTextMateServiceOverride(),
      ...getLanguagesServiceOverride(),
      ...getWorkbenchServiceOverride(),
      ...getFileServiceOverride(),
      ...getSafeWorkspacesServiceOverride(),
      [IClipboardService.toString()]: getSharedInMemoryClipboard(),
      ...prohibitedOverrides,
      ...(options.additionalOverrides ?? {}),
    };

    await initServices(serviceOverrides, options.container, constructionOptions);
    await Promise.all([
      markdown.whenReady(),
      java.whenReady(),
      python.whenReady(),
      json.whenReady(),
      xml.whenReady(),
      yaml.whenReady(),
      seti.whenReady(),
    ]);

    // The service registry loses the concrete service type across the dynamic import.
    const layoutService = (await getService(IWorkbenchLayoutService)) as {
      layout: () => void;
      setPartHidden: (hidden: boolean, part: Parts) => void;
    };
    layoutService.setPartHidden(true, Parts.TITLEBAR_PART);
    layoutService.setPartHidden(true, Parts.PANEL_PART);
    layoutService.setPartHidden(true, Parts.STATUSBAR_PART);
    const removeRestrictedActions = installWorkbenchActivityBarPolicy(options.container);
    const disposeLayoutObserver = observeWorkbenchLayout(options.container, () => {
      layoutService.layout();
    });

    options.onInitialized?.();

    return {
      container: options.container,
      workspaceUri,
      getService,
      dispose: () => {
        disposeLayoutObserver();
        removeRestrictedActions();
      },
    };
  }

  options.onInitialized?.();

  return {
    container: options.container,
    workspaceUri,
    dispose: () => {
      // Cleanup hook
    },
  };
}
