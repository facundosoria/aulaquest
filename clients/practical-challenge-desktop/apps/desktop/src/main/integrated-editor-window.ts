import { pathToFileURL } from 'node:url';
import {
  BaseWindow,
  WebContentsView,
  ipcMain,
  session,
  type Session,
  type WebContents,
} from 'electron';
import { loginToCodeServer } from './adapters/code-server-login';
import {
  EDITOR_PERMISSIONS,
  isAllowedEditorNavigationUrl,
  isAllowedEditorUrl,
} from './editor-policy';
import {
  PREVIEW_PERMISSIONS,
  isAllowedPreviewNavigationUrl,
  isAllowedPreviewUrl,
} from './preview-policy';
import type { IdeEditor, PreviewHandle, PreviewTabInfo } from './ide-controller';
import { DEFAULT_LOCALE, localeOfIdeLanguage, type Locale } from '../shared/locale';
import {
  API_CHANNELS,
  idleApiStatus,
  noDocumentDiscovery,
  refusedApiResponse,
  type ApiShellHandlers,
  type ApiState,
} from '../shared/api';
import {
  createDevtoolsConsoleCapture,
  DEVTOOLS_CONSOLE_PATCH,
  patchInstalled,
  type DevtoolsConsoleCapture,
} from './devtools-console-capture';
import type { PreviewTelemetry } from './preview-telemetry';
import type { EditorWindowMode } from './exercise-target';
import type { DeadlineSubmissionView } from '../shared/ipc';
import { m, type Logger } from '@tpi/core';
import { componentPreviewId, type PreviewId } from './preview-id';
import { IDE_HIDDEN_EXTENSIONS_CSS, isBlockedIdeShortcut } from './ide-hardening';

export { componentPreviewId, type PreviewId };
/** Whether the preview of `id` (any preview when absent) has a tab in `state`. */
export function hasPreviewTab(
  state: Readonly<Pick<EditorShellState, 'previews'>>,
  id?: string,
): boolean {
  return state.previews?.some((tab) => id === undefined || tab.id === id) === true;
}
type PreviewStatus = 'idle' | 'starting' | 'available' | 'error';
/** One preview tab as the shell lists it. */
export interface PreviewTab extends PreviewTabInfo {
  status: PreviewStatus;
}
export interface EditorShellState {
  selected: 'ide' | 'api' | PreviewId;
  /** The selected preview's status, or the aggregate (error, starting, available, idle) on IDE and API. */
  status: PreviewStatus;
  error: string | null;
  /** Every preview tab sorted by order; absent while there is none. */
  previews?: PreviewTab[];
  /** En SQL la ventana muestra la vista SQL y no code-server: no hay tabs. Ausente en workspace. */
  sqlMode?: boolean;
}
export interface EditorToolsLayout {
  visible: boolean;
  width: number;
  min: number;
  max: number;
  dividerX: number;
  top: number;
}
export interface EditorShellSnapshot extends EditorShellState {
  tools?: EditorToolsLayout;
  /** El stack declara un backend HTTP: se ofrece la pestaña API. Ausente en snapshots antiguos. */
  apiAvailable?: boolean;
  /** The language the shell words itself in. */
  locale: Locale;
  /** The IDE was set to another language and the editor page has not been reloaded since. */
  languagePending: boolean;
  /**
   * Time left on the attempt clock when this snapshot was taken, in ms, measured against the
   * server's clock (DSK-006); zero or negative once the deadline passed. Absent when the app knows
   * no deadline for the attempt. Between snapshots the shell counts it down with its own monotonic
   * clock, so a change of the PC clock does not move it.
   */
  remainingMs?: number;
  /** The student hid the countdown (the eye button); the warnings still show. */
  countdownHidden?: boolean;
  /**
   * The attempt accepts a late delivery (MARK_LATE): once the time runs out the countdown says so
   * instead of "time over". Absent when it does not or it is unknown.
   */
  lateDelivery?: boolean;
  /**
   * The automatic submission at the academic deadline. Present from the deadline on: the shell
   * shows its notice and hides the controls that would cut the upload off.
   */
  deadlineSubmit?: DeadlineSubmissionView | undefined;
}
/** What the shell may ask of the main process; anything else is refused. */
export type EditorShellCommand =
  | 'ide'
  | 'preview'
  | 'api'
  | 'reload'
  | 'close'
  | 'reload-ide'
  | 'hide-countdown'
  | 'show-countdown';
/** Where the shell's countdown comes from. */
export interface AttemptClock {
  /** The authoritative deadline of the attempt (ISO-8601), or `undefined` when none is known. */
  deadline(): Promise<string | undefined>;
  /** Best estimate of the server's current time, epoch ms. */
  serverNowMs(): number;
  /** Whether the attempt accepts a late delivery (MARK_LATE); unknown counts as no. */
  acceptsLateDelivery?(): Promise<boolean>;
}
export interface IntegratedEditorWindow extends IdeEditor {
  setLocale(locale: Locale): void;
  languageChanged(language: string): void;
  state(): Readonly<EditorShellState>;
  /** The status of the preview `id`, which may not have a tab yet (it is being started). */
  setStatus(status: EditorShellState['status'], error: string | undefined, id: string): void;
  showPreview(handle: PreviewHandle, activate?: boolean): Promise<void>;
  removePreview(id: string): void;
  removeAllPreviews(): void;
  select(tab: EditorShellState['selected']): void;
  /** Empuja el estado de la pestaña API al shell y actualiza la disponibilidad de la tab. */
  publishApiState(state: ApiState): void;
  /** Empuja al shell el estado del envío automático del cierre (bloqueo y resultado). */
  publishDeadlineSubmit(): void;
}
export interface ShellTarget {
  /** Navigation mode: dev server URL or packaged file. */
  kind: 'url' | 'file';
  /** Normalized URL the shell document reports once loaded; IPC sender validation pins it. */
  url: string;
}
/**
 * Single source for how the trusted shell is loaded and which URL it must report.
 * With a dev server (development affordances only, decided by the caller) the shell is served by it;
 * otherwise it is the packaged file.
 */
export function resolveShellTarget(shellFile: string, devServerUrl?: string): ShellTarget {
  if (devServerUrl !== undefined && devServerUrl !== '')
    return {
      kind: 'url',
      url: new URL('editor-shell.html', `${devServerUrl.replace(/\/+$/, '')}/`).href,
    };
  return { kind: 'file', url: pathToFileURL(shellFile).href };
}
export interface IntegratedEditorOptions {
  shellFile: string;
  /** Renderer dev server URL; pass only when development affordances are enabled. */
  devServerUrl?: string;
  shellPreload: string;
  /** The language the student chose; read when the window opens. Default Spanish. */
  locale?: () => Locale;
  /** Main owns the exact run association and cancellation; the shell supplies no target. */
  onClosePreview(id: string): void;
  onClosed?(): void;
  /**
   * Reports the preview surface (its lifecycle, the docked developer tools, a console error summary
   * and every attempt to leave the allowed origin) to the telemetry agent. Never page content.
   * A factory: it is called once per preview view, so each preview tab is its own telemetry window.
   */
  telemetry?: () => PreviewTelemetry;
  /** The attempt clock the shell counts down (DSK-006). Without it the shell shows no countdown. */
  attemptClock?: AttemptClock;
  /** Handlers estrechos de los canales `api:*`; ausentes en el sabor web y en tests sin API. */
  api?: ApiShellHandlers;
  /** La pestaña API pasó a verse (`true`) o dejó de verse (`false`). */
  onApiTab?: (visible: boolean) => void;
  /** Decide qué muestra la ventana: code-server o la vista SQL (solo `exerciseKind === 'SQL'`). */
  editorMode?: () => Promise<EditorWindowMode>;
  /** The automatic submission at the academic deadline; read on every snapshot. */
  deadlineSubmit?: () => DeadlineSubmissionView | undefined;
  /** Logger `sql-mode`: ids, el modo y la decisión; nunca tokens ni datos personales. */
  log?: Pick<Logger, 'info'>;
}
const COMMAND = 'editor-shell:command';
const STATE = 'editor-shell:state';
const READ = 'editor-shell:read';
const RESIZE_TOOLS = 'editor-shell:resize-tools';
const BAR_HEIGHT = 48;
/** Espera antes del segundo recálculo del layout tras un cambio de tamaño de la ventana. */
const SETTLE_DELAY_MS = 120;
const TOOLS_DIVIDER_WIDTH = 8;
const DEFAULT_TOOLS_WIDTH = 480;
const MIN_PANE_WIDTH = 240;
/** The IDE and API tabs come first; then the frontends, then the backends, each by composition order. */
const byTabOrder = (a: PreviewTabInfo, b: PreviewTabInfo): number =>
  Number(a.kind === 'backend') - Number(b.kind === 'backend') || a.order - b.order;
const STATUS_PRIORITY: readonly PreviewStatus[] = ['error', 'starting', 'available', 'idle'];

/** One preview: its page, its own origin and session, and its own docked developer tools. */
interface PreviewView {
  id: string;
  tab: PreviewTabInfo;
  view: WebContentsView;
  origin: string;
  revision: number;
  /** The page loaded once: the tab exists. */
  shown: boolean;
  tools: WebContentsView | null;
  toolsOpen: boolean;
  toolsFocused: boolean;
  /** The telemetry window of this preview alone; absent without a telemetry option. */
  telemetry: PreviewTelemetry | undefined;
  /** What the student types in the DevTools console of this preview; lives as long as `tools`. */
  consoleCapture: DevtoolsConsoleCapture | null;
}

/** One local shell, two untrusted surfaces, and caller-owned embedded DevTools. */
export function createIntegratedEditorWindow(
  options: IntegratedEditorOptions,
): IntegratedEditorWindow {
  let window: BaseWindow | null = null;
  let shell: WebContentsView | null = null;
  let ide: WebContentsView | null = null;
  const previews = new Map<string, PreviewView>();
  const statuses = new Map<string, { status: PreviewStatus; error: string | null }>();
  let selected: EditorShellState['selected'] = 'ide';
  let sqlMode = false;
  let requestedToolsWidth = DEFAULT_TOOLS_WIDTH;
  let sessionId = '';
  let ideContainerId = '';
  let ideUrl = '';
  let generation = 0;
  let partitionSequence = 0;
  const sessions = new Set<Session>();
  const viewSessions = new Map<WebContentsView, Session>();
  let locale: Locale = options.locale?.() ?? DEFAULT_LOCALE;
  // The language the IDE is set to and the one its page was loaded in: the reload notice shows while
  // they differ, so going back to the loaded language before a reload takes the notice away.
  let ideLocale: Locale = locale;
  let loadedLocale: Locale = locale;
  let toolsLayout: EditorToolsLayout = {
    visible: false,
    width: 0,
    min: 0,
    max: 0,
    dividerX: 0,
    top: BAR_HEIGHT,
  };
  // The attempt deadline as epoch ms, read each time the editor opens.
  let attemptDeadlineMs: number | undefined;
  // Whether the attempt accepts a late delivery, read with the deadline.
  let attemptAcceptsLate = false;
  // Whether the student hid the countdown: kept for the whole run, so reopening the editor keeps it.
  let countdownHidden = false;
  // Disponibilidad de la pestaña API: la fija el controller vía `publishApiState`, no el renderer.
  let apiAvailable = false;
  // Si la pestaña API es la que se ve: se avisa sólo cuando cambia.
  let apiTabShown = false;
  function reportApiTab(shown: boolean): void {
    if (shown === apiTabShown) return;
    apiTabShown = shown;
    options.onApiTab?.(shown);
  }
  const shellTarget = resolveShellTarget(options.shellFile, options.devServerUrl);
  const expectedShellUrl = shellTarget.url;

  function statusOf(id: string): { status: PreviewStatus; error: string | null } {
    return statuses.get(id) ?? { status: 'idle', error: null };
  }
  /** The selected preview's own status; on the IDE and API tabs the aggregate of every preview. */
  function shownStatus(): { status: PreviewStatus; error: string | null } {
    if (selected !== 'ide' && selected !== 'api') return statusOf(selected);
    const all = [...statuses.values()];
    for (const status of STATUS_PRIORITY) {
      const found = all.find((entry) => entry.status === status);
      if (found !== undefined) return found;
    }
    return { status: 'idle', error: null };
  }
  function selectedPreview(): PreviewView | undefined {
    if (selected === 'ide' || selected === 'api') return undefined;
    const found = previews.get(selected);
    return found?.shown === true ? found : undefined;
  }
  function currentState(): EditorShellState {
    const tabs = [...previews.values()]
      .filter((entry) => entry.shown)
      .map((entry) => ({ ...entry.tab, status: statusOf(entry.id).status }))
      .sort(byTabOrder);
    return {
      selected,
      ...shownStatus(),
      ...(sqlMode ? { sqlMode: true } : {}),
      ...(tabs.length === 0 ? {} : { previews: tabs }),
    };
  }
  function snapshot(): EditorShellSnapshot {
    const state = currentState();
    const deadlineSubmit = deadlineSubmitOfAttempt();
    return {
      ...state,
      previews: state.previews ?? [],
      tools: { ...toolsLayout },
      apiAvailable,
      locale,
      languagePending: ideLocale !== loadedLocale,
      ...(attemptDeadlineMs === undefined || options.attemptClock === undefined
        ? {}
        : { remainingMs: Math.round(attemptDeadlineMs - options.attemptClock.serverNowMs()) }),
      countdownHidden,
      ...(attemptAcceptsLate ? { lateDelivery: true } : {}),
      ...(deadlineSubmit === undefined ? {} : { deadlineSubmit }),
    };
  }
  /** El estado del envío automático, si el llamador lo conoce: nunca uno inventado por el shell. */
  function deadlineSubmitOfAttempt(): DeadlineSubmissionView | undefined {
    try {
      return options.deadlineSubmit?.();
    } catch {
      return undefined;
    }
  }
  /** The deadline the countdown follows; a missing, unreadable or invalid one shows no countdown. */
  async function readAttemptDeadline(): Promise<number | undefined> {
    if (options.attemptClock === undefined) return undefined;
    try {
      const deadline = await options.attemptClock.deadline();
      if (deadline === undefined) return undefined;
      const ms = Date.parse(deadline);
      return Number.isFinite(ms) ? ms : undefined;
    } catch {
      return undefined;
    }
  }
  /** Whether the attempt accepts a late delivery; a missing or failing read counts as no. */
  async function readAcceptsLateDelivery(): Promise<boolean> {
    try {
      return (await options.attemptClock?.acceptsLateDelivery?.()) === true;
    } catch {
      return false;
    }
  }
  function publish(): void {
    layout();
    if (shell !== null && !shell.webContents.isDestroyed())
      shell.webContents.send(STATE, snapshot());
  }
  function layout(): void {
    if (window === null) return;
    const { width, height } = window.getContentBounds();
    shell?.setBounds({ x: 0, y: 0, width, height });
    const state = currentState();
    const chromeHeight = BAR_HEIGHT + (state.error === null ? 0 : 96);
    const bodyHeight = Math.max(0, height - chromeHeight);
    const active = selectedPreview();
    const activeApi = selected === 'api';
    reportApiTab(activeApi);
    const showPage = active !== undefined && state.status !== 'error';
    const showTools = showPage && active.toolsOpen;
    const availableWidth = Math.max(0, width - TOOLS_DIVIDER_WIDTH);
    const minimumWidth = Math.min(MIN_PANE_WIDTH, Math.floor(availableWidth / 2));
    const maximumWidth = Math.max(minimumWidth, availableWidth - minimumWidth);
    const toolsWidth = showTools
      ? Math.min(maximumWidth, Math.max(minimumWidth, requestedToolsWidth))
      : 0;
    const dividerX = showTools ? width - toolsWidth - TOOLS_DIVIDER_WIDTH : width;
    toolsLayout = {
      visible: showTools,
      width: toolsWidth,
      min: minimumWidth,
      max: maximumWidth,
      dividerX,
      top: chromeHeight,
    };
    ide?.setBounds({ x: 0, y: chromeHeight, width, height: bodyHeight });
    // Con la API seleccionada se ocultan IDE y preview: el panel vive en el DOM del shell confiable.
    ide?.setVisible(active === undefined && !activeApi);
    for (const entry of previews.values()) {
      const mine = entry === active;
      entry.view.setBounds({
        x: 0,
        y: chromeHeight,
        width: mine && showTools ? dividerX : width,
        height: bodyHeight,
      });
      entry.view.setVisible(mine && showPage);
      entry.tools?.setBounds({
        x: mine && showTools ? dividerX + TOOLS_DIVIDER_WIDTH : width,
        y: chromeHeight,
        width: mine ? toolsWidth : 0,
        height: bodyHeight,
      });
      entry.tools?.setVisible(mine && showTools);
    }
  }
  function select(tab: EditorShellState['selected']): void {
    if (tab !== 'ide' && tab !== 'api' && previews.get(tab)?.shown !== true) return;
    if (tab === 'api' && !apiAvailable) return;
    selected = tab;
    publish();
    const entry = selectedPreview();
    if (tab === 'ide') ide?.webContents.focus();
    else if (tab === 'api') shell?.webContents.focus();
    else if (entry === undefined) return;
    else if (shownStatus().status === 'error') shell?.webContents.focus();
    else if (entry.toolsOpen && entry.toolsFocused) entry.tools?.webContents.focus();
    else entry.view.webContents.focus();
  }
  function destroy(view: WebContentsView | null): void {
    if (view === null) return;
    window?.contentView.removeChildView(view);
    if (!view.webContents.isDestroyed()) view.webContents.close({ waitForBeforeUnload: false });
    const owned = viewSessions.get(view);
    if (owned !== undefined) {
      sessions.delete(owned);
      viewSessions.delete(view);
      void owned.clearStorageData().catch(() => undefined);
    }
  }
  function discard(entry: PreviewView): void {
    entry.revision++;
    // What is still waiting for its result goes out before the window is reported closed.
    entry.consoleCapture?.dispose();
    entry.consoleCapture = null;
    entry.telemetry?.windowClosed();
    if (!entry.view.webContents.isDestroyed()) entry.view.webContents.closeDevTools();
    destroy(entry.tools);
    destroy(entry.view);
    previews.delete(entry.id);
  }
  function removePreview(id: string): void {
    const entry = previews.get(id);
    if (entry !== undefined) discard(entry);
    statuses.delete(id);
    if (selected !== id) {
      publish();
      return;
    }
    selected = 'ide';
    publish();
    ide?.webContents.focus();
  }
  function removeAllPreviews(): void {
    for (const entry of [...previews.values()]) discard(entry);
    statuses.clear();
    const wasPreview = selected !== 'ide' && selected !== 'api';
    if (wasPreview) selected = 'ide';
    publish();
    if (wasPreview) ide?.webContents.focus();
  }
  let settleTimer: ReturnType<typeof setTimeout> | undefined;
  /** Recalcula ahora y de nuevo al asentarse el tamaño; el segundo pase lee las medidas finales. */
  function settle(): void {
    publish();
    if (settleTimer !== undefined) clearTimeout(settleTimer);
    settleTimer = setTimeout(() => {
      settleTimer = undefined;
      if (window !== null) publish();
    }, SETTLE_DELAY_MS);
  }
  function dispose(): void {
    reportApiTab(false);
    if (settleTimer !== undefined) clearTimeout(settleTimer);
    settleTimer = undefined;
    ipcMain.removeHandler(COMMAND);
    ipcMain.removeHandler(READ);
    ipcMain.removeHandler(RESIZE_TOOLS);
    for (const channel of [
      API_CHANNELS.status,
      API_CHANNELS.endpoints,
      API_CHANNELS.send,
      API_CHANNELS.cancel,
      API_CHANNELS.choose,
      API_CHANNELS.select,
    ])
      ipcMain.removeHandler(channel);
    loadedLocale = ideLocale;
    selected = 'ide';
    removeAllPreviews();
    destroy(ide);
    destroy(shell);
    ide = null;
    shell = null;
    for (const ses of sessions) void ses.clearStorageData().catch(() => undefined);
    sessions.clear();
    sessionId = '';
    ideContainerId = '';
    ideUrl = '';
    attemptDeadlineMs = undefined;
    attemptAcceptsLate = false;
  }
  function close(): void {
    generation++;
    const old = window;
    dispose();
    window = null;
    if (old !== null && !old.isDestroyed()) old.destroy();
  }
  function privateSession(role: string): Session {
    const ses = session.fromPartition(
      `${role}-${sessionId}-${String(generation)}-${String(++partitionSequence)}`,
    );
    sessions.add(ses);
    return ses;
  }
  function secure(
    view: WebContentsView,
    ses: Session,
    role: 'ide' | 'preview',
    origin: () => string,
    reported?: PreviewTelemetry,
  ): void {
    const permissions = role === 'ide' ? EDITOR_PERMISSIONS : PREVIEW_PERMISSIONS;
    const requestAllowed = role === 'ide' ? isAllowedEditorUrl : isAllowedPreviewUrl;
    const navigationAllowed =
      role === 'ide' ? isAllowedEditorNavigationUrl : isAllowedPreviewNavigationUrl;
    ses.setPermissionRequestHandler((_contents, permission, callback) => {
      callback(permissions.has(permission));
    });
    ses.setPermissionCheckHandler((_contents, permission) => permissions.has(permission));
    // Only a preview is reported: the IDE has its own egress proxy and evidence.
    ses.webRequest.onBeforeRequest((details, callback) => {
      const allowed = requestAllowed(details.url, origin());
      if (!allowed) reported?.blocked(details.url);
      callback({ cancel: !allowed });
    });
    view.webContents.setWindowOpenHandler((details) => {
      reported?.blocked(details.url);
      return { action: 'deny' };
    });
    const guard = (event: { preventDefault(): void }, url: string): void => {
      if (!navigationAllowed(url, origin())) {
        reported?.blocked(url);
        event.preventDefault();
      }
    };
    view.webContents.on('will-navigate', guard);
    view.webContents.on('will-redirect', guard);
    view.webContents.on('will-attach-webview', (event) => {
      event.preventDefault();
    });
  }
  function content(ses: Session, preload?: string): WebContentsView {
    const view = new WebContentsView({
      webPreferences: {
        session: ses,
        contextIsolation: true,
        nodeIntegration: false,
        sandbox: true,
        webSecurity: true,
        allowRunningInsecureContent: false,
        spellcheck: false,
        ...(preload === undefined ? {} : { preload }),
      },
    });
    viewSessions.set(view, ses);
    return view;
  }
  function toggleTools(): void {
    const entry = selectedPreview();
    if (entry === undefined || shownStatus().status !== 'available') return;
    const page = entry.view;
    if (entry.toolsOpen) {
      page.webContents.closeDevTools();
      entry.toolsOpen = false;
      publish();
      page.webContents.focus();
      return;
    }
    if (entry.tools === null) {
      const toolsSession = privateSession('frontend-tools');
      toolsSession.setPermissionRequestHandler((_contents, _permission, callback) => {
        callback(false);
      });
      toolsSession.setPermissionCheckHandler(() => false);
      const tools = content(toolsSession);
      entry.tools = tools;
      tools.webContents.setWindowOpenHandler(() => ({ action: 'deny' }));
      window?.contentView.addChildView(tools);
      // Never navigate these contents before assignment; Electron owns their DevTools document.
      page.webContents.setDevToolsWebContents(tools.webContents);
      if (entry.telemetry !== undefined)
        entry.consoleCapture = hookConsole(tools.webContents, entry.telemetry);
      keyboard(tools.webContents);
      tools.webContents.on('focus', () => {
        entry.toolsFocused = true;
      });
    }
    entry.toolsOpen = true;
    publish();
    page.webContents.openDevTools({ mode: 'detach', activate: true });
  }
  /**
   * Reports what the student types in the console of the DevTools. Every load of the DevTools document gets
   * the patch; if it cannot be installed the DevTools keep working and only a log line is written. Which
   * of the expressions are reported (consent 7) is decided by the telemetry.
   */
  function hookConsole(contents: WebContents, reported: PreviewTelemetry): DevtoolsConsoleCapture {
    const capture = createDevtoolsConsoleCapture({
      emit: (command) => {
        reported.devtoolsConsoleCommand(command);
      },
    });
    contents.on('console-message', (event) => {
      capture.handleMessage(event.message);
    });
    contents.on('did-finish-load', () => {
      capture.reset(); // the request ids start over with a new DevTools document
      contents
        .executeJavaScript(DEVTOOLS_CONSOLE_PATCH)
        .then((outcome: unknown) => {
          if (!patchInstalled(outcome)) {
            reported.devtoolsHookUnavailable(typeof outcome === 'string' ? outcome : 'unexpected');
          }
        })
        .catch(() => {
          reported.devtoolsHookUnavailable('script-failed');
        });
    });
    return capture;
  }
  /**
   * Hides the Extensions view of the IDE and swallows its shortcut, so the student does not reach the
   * buttons that disable an extension (see `ide-hardening.ts`). The CSS goes in again on every document
   * the editor loads; a failure to insert it never blocks the editor.
   */
  function hardenIde(contents: WebContents): void {
    contents.on('dom-ready', () => {
      contents.insertCSS(IDE_HIDDEN_EXTENSIONS_CSS, { cssOrigin: 'user' }).catch(() => undefined);
    });
    contents.on('before-input-event', (event, input) => {
      if (isBlockedIdeShortcut(input)) event.preventDefault();
    });
  }
  function keyboard(contents: WebContents): void {
    contents.on('before-input-event', (event, input) => {
      if (input.type === 'keyDown' && input.key === 'F12' && selectedPreview() !== undefined) {
        event.preventDefault();
        toggleTools();
      }
    });
  }
  /** The preview an opaque id names; an id main never listed is refused. */
  function knownPreview(id: unknown): PreviewView {
    const entry = typeof id === 'string' ? previews.get(id) : undefined;
    if (entry === undefined) throw new Error('Unknown preview');
    return entry;
  }
  function validate(event: { sender: WebContents; senderFrame: unknown }): void {
    if (
      shell === null ||
      event.sender !== shell.webContents ||
      event.senderFrame !== shell.webContents.mainFrame ||
      shell.webContents.getURL() !== expectedShellUrl
    )
      throw new Error('Untrusted editor shell sender');
  }
  return {
    close,
    select,
    removePreview,
    removeAllPreviews,
    publishApiState(apiState) {
      const next = apiState.status.available;
      const changed = next !== apiAvailable;
      apiAvailable = next;
      if (!next && selected === 'api') selected = 'ide';
      if (shell !== null && !shell.webContents.isDestroyed())
        shell.webContents.send(API_CHANNELS.state, apiState);
      if (changed) publish();
    },
    state: () => currentState(),
    publishDeadlineSubmit: () => {
      publish();
    },
    setLocale(next) {
      if (next === locale) return;
      locale = next;
      publish();
    },
    languageChanged(language) {
      ideLocale = localeOfIdeLanguage(language) ?? ideLocale;
      publish();
    },
    setStatus(status, error, id) {
      const entry = previews.get(id);
      if (status === 'error' && entry !== undefined) {
        entry.revision++;
        if (!entry.shown) {
          entry.telemetry?.windowClosed();
          destroy(entry.view);
          previews.delete(id);
        }
      }
      statuses.set(id, {
        status,
        error:
          status === 'error'
            ? (error ?? m('integratedEditorWindow.la-vista-previa-se-detuvo'))
            : null,
      });
      publish();
    },
    async open(handle) {
      if (
        window !== null &&
        sessionId === handle.sessionId &&
        ideContainerId === handle.containerId &&
        ideUrl === handle.url
      ) {
        attemptDeadlineMs = await readAttemptDeadline();
        attemptAcceptsLate = await readAcceptsLateDelivery();
        publish();
        window.show();
        window.focus();
        return;
      }
      close();
      const current = generation;
      // La única condición que cambia la cara de la ventana es exerciseKind === 'SQL'.
      const mode = (await options.editorMode?.()) ?? 'code-server';
      if (current !== generation) return;
      sqlMode = mode === 'sql';
      options.log?.info('editor window mode', { sessionId: handle.sessionId, mode });
      // En SQL no se autentica ni se carga code-server: la vista SQL ocupa toda el área.
      const cookie = sqlMode ? undefined : await loginToCodeServer(handle.url, handle.secret);
      if (current !== generation) return;
      const deadline = await readAttemptDeadline();
      const acceptsLate = await readAcceptsLateDelivery();
      if (current !== generation) return;
      attemptDeadlineMs = deadline;
      attemptAcceptsLate = acceptsLate;
      // A new IDE page loads in the language its container is set to (the app's, if it does not say).
      ideLocale = localeOfIdeLanguage(handle.language) ?? locale;
      loadedLocale = ideLocale;
      sessionId = handle.sessionId;
      ideContainerId = handle.containerId;
      ideUrl = handle.url;
      const origin = new URL(handle.url).origin;
      const shellSession = privateSession('editor-shell');
      const editorSession = sqlMode ? undefined : privateSession('integrated-ide');
      if (editorSession !== undefined && cookie !== undefined) {
        await editorSession.cookies.set({
          url: origin,
          name: cookie.name,
          value: cookie.value,
          path: '/',
          httpOnly: true,
          sameSite: 'lax',
        });
        if (current !== generation) return;
      }
      const host = new BaseWindow({
        width: 1440,
        height: 900,
        minWidth: 360,
        minHeight: 240,
        title: 'TPI Assessment: editor',
        autoHideMenuBar: true,
      });
      window = host;
      shell = content(shellSession, options.shellPreload);
      shellSession.setPermissionRequestHandler((_contents, _permission, callback) => {
        callback(false);
      });
      shellSession.setPermissionCheckHandler(() => false);
      shell.webContents.setWindowOpenHandler(() => ({ action: 'deny' }));
      shell.webContents.on('will-navigate', (event) => {
        event.preventDefault();
      });
      shell.webContents.on('will-redirect', (event) => {
        event.preventDefault();
      });
      shell.webContents.on('will-attach-webview', (event) => {
        event.preventDefault();
      });
      host.contentView.addChildView(shell);
      if (!sqlMode && editorSession !== undefined) {
        ide = content(editorSession);
        secure(ide, editorSession, 'ide', () => origin);
        hardenIde(ide.webContents);
        host.contentView.addChildView(ide);
      }
      selected = 'ide';
      statuses.clear();
      // En Windows `resize` puede llegar antes de que las medidas del contenido estén al día, y al
      // maximizar, restaurar o salir de pantalla completa no hay un `resize` final: el shell se quedaba
      // con el tamaño anterior y dejaba ver lo que hay detrás. Se recalcula con cada evento que cambia el
      // tamaño y una vez más cuando se asienta.
      host.on('resize', settle);
      host.on('resized', settle);
      host.on('maximize', settle);
      host.on('unmaximize', settle);
      host.on('restore', settle);
      host.on('enter-full-screen', settle);
      host.on('leave-full-screen', settle);
      host.on('closed', () => {
        if (window === host) {
          generation++;
          window = null;
          dispose();
          options.onClosed?.();
        }
      });
      ipcMain.handle(READ, (event) => {
        validate(event);
        layout();
        return snapshot();
      });
      ipcMain.handle(RESIZE_TOOLS, (event, width: unknown) => {
        validate(event);
        if (typeof width !== 'number' || !Number.isFinite(width))
          throw new Error('Invalid tools width');
        requestedToolsWidth = Math.round(width);
        publish();
      });
      ipcMain.handle(COMMAND, (event, action: unknown, id?: unknown) => {
        validate(event);
        // An explicit id must name a preview main listed; without one the selected preview is meant.
        const target = (): string | undefined =>
          id === undefined ? selectedPreview()?.id : knownPreview(id).id;
        if (action === 'ide' || action === 'api') select(action);
        else if (action === 'preview') {
          const chosen = target();
          if (chosen !== undefined) select(chosen as PreviewId);
        } else if (action === 'close') {
          const chosen = target();
          if (chosen !== undefined) options.onClosePreview(chosen);
        } else if (action === 'reload-ide') {
          if (ide !== null && !ide.webContents.isDestroyed()) ide.webContents.reload();
          loadedLocale = ideLocale;
          publish();
        } else if (action === 'reload') {
          const entry = id === undefined ? selectedPreview() : knownPreview(id);
          if (entry !== undefined && statusOf(entry.id).status === 'available')
            entry.view.webContents.reload();
        } else if (action === 'hide-countdown' || action === 'show-countdown') {
          countdownHidden = action === 'hide-countdown';
          publish();
        } else throw new Error('Unknown editor shell command');
      });
      // Canales estrechos de la pestaña API: misma validación de sender, frame y URL del shell.
      // El contenido del request lo valida el controller con la política, nunca el shell.
      ipcMain.handle(API_CHANNELS.status, (event) => {
        validate(event);
        return options.api?.status() ?? Promise.resolve(idleApiStatus());
      });
      ipcMain.handle(API_CHANNELS.endpoints, (event) => {
        validate(event);
        return options.api?.endpoints() ?? Promise.resolve(noDocumentDiscovery());
      });
      ipcMain.handle(API_CHANNELS.send, (event, request: unknown) => {
        validate(event);
        return options.api?.send(request) ?? Promise.resolve(refusedApiResponse('unavailable'));
      });
      ipcMain.handle(API_CHANNELS.cancel, (event) => {
        validate(event);
        return options.api?.cancel() ?? Promise.resolve();
      });
      // El renderer sólo devuelve el id opaco de un listener que main le ofreció: nunca host ni puerto.
      ipcMain.handle(API_CHANNELS.choose, (event, id: unknown) => {
        validate(event);
        return options.api?.choose(id) ?? Promise.resolve();
      });
      // Igual para el backend: sólo el alias de un componente del desafío, validado de nuevo en main.
      ipcMain.handle(API_CHANNELS.select, (event, id: unknown) => {
        validate(event);
        return options.api?.select(id) ?? Promise.resolve();
      });
      publish();
      try {
        if (shellTarget.kind === 'url') await shell.webContents.loadURL(shellTarget.url);
        else await shell.webContents.loadFile(options.shellFile);
        if (current !== generation) return;
        if (!sqlMode && ide !== null) {
          await ide.webContents.loadURL(`${origin}/`);
          if (current === generation) select('ide');
        }
      } catch (error) {
        if (current === generation) close();
        throw error;
      }
    },
    async showPreview(handle, activate = true) {
      // En SQL no hay vista previa: una view de preview se superpondría a la vista SQL.
      if (sqlMode) return;
      if (window === null || handle.sessionId !== sessionId)
        throw new Error('Preview session mismatch');
      const tab = handle.tab;
      const id = componentPreviewId(tab.alias);
      if (tab.id !== id) throw new Error('Invalid preview id');
      const url = new URL(handle.url);
      if (
        url.protocol !== 'http:' ||
        !['localhost', '127.0.0.1', '[::1]'].includes(url.hostname) ||
        url.username ||
        url.password
      )
        throw new Error('Invalid preview origin');
      const route = handle.path ?? '/';
      // Relative to the origin only: a declared route can never move the page to another host.
      if (!/^\/\S*$/.test(route)) throw new Error('Invalid preview path');
      const current = generation;
      let entry = previews.get(id);
      if (entry === undefined) {
        const ses = privateSession('integrated-preview');
        const view = content(ses);
        const reported = options.telemetry?.();
        const created: PreviewView = {
          id,
          tab,
          view,
          origin: url.origin,
          revision: 0,
          shown: false,
          tools: null,
          toolsOpen: false,
          toolsFocused: false,
          telemetry: reported,
          consoleCapture: null,
        };
        entry = created;
        previews.set(id, created);
        secure(view, ses, 'preview', () => created.origin, reported);
        keyboard(view.webContents);
        view.webContents.on('focus', () => {
          created.toolsFocused = false;
        });
        view.setVisible(false);
        view.webContents.on('devtools-opened', () => {
          reported?.devtoolsOpened();
        });
        view.webContents.on('devtools-closed', () => {
          created.toolsOpen = false;
          reported?.devtoolsClosed();
          publish();
        });
        if (reported !== undefined) {
          view.webContents.on('console-message', (event) => {
            reported.consoleMessage(event.level, event.message, event.sourceId, event.lineNumber);
          });
        }
        window.contentView.addChildView(view);
        // Reported before the page loads so the requests it makes while loading are not missed.
        reported?.windowOpened(handle.serverPort ?? handle.port);
      }
      const page = entry;
      const revision = ++page.revision;
      page.origin = url.origin;
      page.tab = tab;
      try {
        await page.view.webContents.loadURL(`${url.origin}${route}`);
      } catch (error) {
        if (current === generation && revision === page.revision && previews.get(id) === page) {
          if (!page.shown) {
            page.telemetry?.windowClosed();
            destroy(page.view);
            previews.delete(id);
          }
          statuses.set(id, {
            status: 'error',
            error: m('integratedEditorWindow.no-se-pudo-cargar-la'),
          });
          publish();
        }
        throw error;
      }
      if (current !== generation || revision !== page.revision || previews.get(id) !== page) return;
      page.shown = true;
      statuses.set(id, { status: 'available', error: null });
      if (activate) select(id);
      else publish();
    },
  };
}
