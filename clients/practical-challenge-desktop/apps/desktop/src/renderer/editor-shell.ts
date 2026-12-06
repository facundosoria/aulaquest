import './styles.css';
import './styles/flow.css';
import './styles/sql-exercise.css';
import './editor-shell.css';
import { setLocale, t } from './i18n';
import { createAttemptCountdown } from './attempt-countdown';
import {
  describeDeadlineSubmission,
  isDeadlineSealing,
  type DeadlineScreen,
} from './deadline-submit-status';
import { mountApiClientView } from './api-client-view';
import { createSqlMount } from './sql-mount';
import type { EditorShellApi, EditorShellApiClient } from '../preload/editor-shell';
import type { TpiApi } from '../shared/ipc';
import type {
  EditorShellCommand,
  EditorShellSnapshot,
  EditorToolsLayout,
  PreviewTab,
} from '../main/integrated-editor-window';

/** El puente SQL lo inyecta el preload del shell; ausente en tests y en modo code-server. */
export type SqlBridge = TpiApi['sql'];

export function mountEditorShell(
  root: Document,
  api: EditorShellApi,
  sqlBridge?: SqlBridge,
  apiClient?: EditorShellApiClient,
): () => void {
  const element = (id: string): HTMLElement => {
    const found = root.getElementById(id);
    if (found === null) throw new Error(`Missing shell control: ${id}`);
    return found;
  };
  const ide = element('ide-tab') as HTMLButtonElement;
  const previewTabs = element('preview-tabs');
  const reload = element('reload') as HTMLButtonElement;
  const status = element('status');
  const tabs = element('view-tabs');
  const notice = element('language-notice');
  const noticeText = element('language-notice-text');
  const noticeReload = element('language-reload') as HTMLButtonElement;
  const deadlineNotice = element('deadline-submit-notice');
  const deadlineNoticeText = element('deadline-submit-notice-text');
  const deadlineStatus = element('deadline-submit-status');
  const deadlineAlert = element('deadline-submit-alert');
  const error = element('error');
  const panel = element('content-panel');
  const divider = element('tools-divider');
  // La pestaña API es opcional: sin backend HTTP (o en tests sin el DOM) todo sigue igual.
  // `?? null` normaliza los documentos de prueba que devuelven `undefined` en lugar de `null`.
  const optional = (id: string): HTMLElement | null => root.getElementById(id) ?? null;
  const apiTab = optional('api-tab');
  const apiPanel = optional('api-panel');
  const apiView = mountApiClientView(root, apiClient);
  const chrome = element('editor-chrome');
  const sqlHost = element('screen-sql');
  // El beforeunload de la ventana bloquearía el cierre en Electron; el borrador ya se guarda solo.
  const noUnloadGuard = {
    addEventListener: () => undefined,
  } as unknown as Pick<Window, 'addEventListener'>;
  let sqlStarted = false;
  // Si la vista SQL no puede montar se vuelve a mostrar el chrome con el error: nunca queda un área vacía.
  let sqlFailed = false;
  const countdown = createAttemptCountdown(
    {
      root: element('attempt-countdown'),
      label: element('attempt-countdown-label'),
      time: element('attempt-countdown-time'),
      warning: element('deadline-warning'),
      warningText: element('deadline-warning-text'),
      dismiss: element('deadline-warning-dismiss') as HTMLButtonElement,
      toggle: element('attempt-countdown-toggle') as HTMLButtonElement,
      showIcon: element('attempt-countdown-show'),
      hideIcon: element('attempt-countdown-hide'),
    },
    {
      // Monotonic: a change of the PC clock does not move the countdown (DSK-006).
      now: () => performance.now(),
      every: (callback, delayMs) => setInterval(callback, delayMs),
      cancel: (handle) => {
        clearInterval(handle as ReturnType<typeof setInterval>);
      },
      // The main process keeps the choice, so reopening the editor keeps the countdown hidden.
      onConceal: (hidden) => {
        command(hidden ? 'hide-countdown' : 'show-countdown');
      },
    },
  );
  let latest: EditorShellSnapshot = {
    selected: 'ide',
    previews: [],
    status: 'idle',
    error: null,
    locale: 'es',
    languagePending: false,
  };
  let received = false;
  let disposed = false;
  /** Words the fixed texts of the shell in the language of the snapshot. */
  function labels(state: EditorShellSnapshot): void {
    setLocale(state.locale);
    root.documentElement.lang = state.locale;
    tabs.setAttribute('aria-label', t('shell.views'));
    ide.textContent = t('shell.ide');
    if (apiTab !== null) apiTab.textContent = t('api.tab');
    reload.textContent = t('shell.reload');
    reload.setAttribute('aria-label', t('shell.reload.label'));
    divider.setAttribute('aria-label', t('shell.divider'));
    noticeText.textContent = t('shell.language.notice');
    noticeReload.textContent = t('shell.language.reload');
    notice.hidden = !state.languagePending;
    sqlHost.setAttribute('aria-label', t('shell.sql.label'));
    countdown.relabel();
  }
  /** Monta la vista SQL una sola vez; si no hay puente, no es SQL o falla, se avisa en vez de dejar el hueco. */
  function startSql(): void {
    const failed = (): void => {
      sqlFailed = true;
      render(latest);
    };
    if (sqlBridge === undefined) {
      failed();
      return;
    }
    createSqlMount(sqlBridge, { flow: chrome, host: sqlHost }, noUnloadGuard)().then((mounted) => {
      if (!mounted) failed();
    }, failed);
  }
  /** One tab and its close button per preview; the nodes are kept across snapshots, keyed by id. */
  const previewNodes = new Map<
    string,
    { item: HTMLElement; tab: HTMLElement; close: HTMLElement }
  >();
  const previewLabel = (tab: PreviewTab): string =>
    tab.kind === 'frontend'
      ? t('shell.preview.frontend', { component: tab.alias })
      : t('shell.preview.backend', {
          component: tab.alias,
          page: tab.swagger ? t('shell.preview.swagger') : t('shell.preview'),
        });
  function createPreviewNode(id: string): {
    item: HTMLElement;
    tab: HTMLElement;
    close: HTMLElement;
  } {
    const item = root.createElement('span');
    item.setAttribute('role', 'presentation');
    const tab = root.createElement('button');
    tab.setAttribute('role', 'tab');
    tab.setAttribute('type', 'button');
    tab.setAttribute('aria-controls', 'content-panel');
    const close = root.createElement('button');
    close.className = 'tab-close';
    close.setAttribute('type', 'button');
    close.setAttribute('tabindex', '-1');
    close.textContent = '×';
    item.append(tab, close);
    listen(tab, 'click', () => {
      command('preview', id);
    });
    listen(tab, 'keydown', (event) => {
      if ((event as KeyboardEvent).key !== 'Delete') return;
      event.preventDefault();
      command('close', id);
    });
    listen(close, 'click', () => {
      command('close', id);
    });
    return { item, tab, close };
  }
  function renderPreviewTabs(tabs: readonly PreviewTab[], selected: string): void {
    const ids = new Set(tabs.map((tab) => tab.id));
    const focused = root.activeElement ?? null;
    let lostFocus = false;
    for (const [id, node] of previewNodes) {
      if (ids.has(id)) continue;
      lostFocus ||= focused !== null && node.item.contains(focused);
      node.item.remove();
      previewNodes.delete(id);
    }
    tabs.forEach((info, index) => {
      const node = previewNodes.get(info.id) ?? createPreviewNode(info.id);
      previewNodes.set(info.id, node);
      // Only move a node that is out of place, so a focused tab never loses focus to a re-append.
      if (previewTabs.children[index] !== node.item)
        previewTabs.insertBefore(node.item, previewTabs.children[index] ?? null);
      const label = previewLabel(info);
      const stateWord =
        info.status === 'starting'
          ? t('shell.tab.starting')
          : info.status === 'error'
            ? t('shell.tab.error')
            : null;
      node.tab.id = `preview-tab-${String(index)}`;
      node.tab.textContent = label;
      node.tab.title = label;
      if (stateWord === null) node.tab.removeAttribute('aria-label');
      else node.tab.setAttribute('aria-label', `${label}, ${stateWord}`);
      node.tab.setAttribute('aria-selected', String(info.id === selected));
      (node.tab as HTMLButtonElement).tabIndex = info.id === selected ? 0 : -1;
      node.item.dataset['selected'] = String(info.id === selected);
      const closeLabel =
        info.kind === 'frontend'
          ? t('shell.close.frontend.label', { component: info.alias })
          : t('shell.close.backend.label', { component: info.alias });
      node.close.setAttribute('aria-label', closeLabel);
      node.close.title = closeLabel;
    });
    if (lostFocus) previewNodes.get(selected)?.tab.focus();
  }
  /** The lock notice or the receipt of the automatic submission, in place of the ordinary clock. */
  function renderDeadline(screen: DeadlineScreen | undefined): void {
    deadlineNotice.hidden = screen === undefined;
    const sentence = screen === undefined ? '' : `${screen.title} ${screen.detail}`.trim();
    deadlineNoticeText.textContent = sentence;
    deadlineNoticeText.title = sentence;
    const announcement = screen?.live === 'alert' ? deadlineAlert : deadlineStatus;
    const inactive = announcement === deadlineAlert ? deadlineStatus : deadlineAlert;
    if (inactive.textContent !== '') inactive.textContent = '';
    if (announcement.textContent !== sentence) announcement.textContent = sentence;
    if (screen === undefined) {
      delete deadlineNotice.dataset['tone'];
    } else {
      deadlineNotice.dataset['tone'] = screen.tone;
    }
  }
  function render(state: EditorShellSnapshot): void {
    if (disposed) return;
    latest = state;
    labels(state);
    // Past the deadline the notice replaces the countdown: they are different states.
    const locked = state.deadlineSubmit?.locked === true;
    const sealing = isDeadlineSealing(state.deadlineSubmit);
    countdown.update(
      locked ? undefined : state.remainingMs,
      state.countdownHidden === true,
      state.lateDelivery === true,
    );
    renderDeadline(describeDeadlineSubmission(state.deadlineSubmit));
    // En SQL la vista ocupa toda el área: se ocultan las tabs IDE/Vista previa y todo el chrome.
    const sql = state.sqlMode === true;
    if (sql && !sqlStarted) {
      sqlStarted = true;
      startSql();
    }
    chrome.hidden = sql && !sqlFailed;
    sqlHost.hidden = !sql || sqlFailed;
    const tabsOfPreviews = state.previews ?? [];
    const selectedTab = tabsOfPreviews.find((tab) => tab.id === state.selected);
    renderPreviewTabs(tabsOfPreviews, state.selected);
    // While the snapshot is sealed, sent or awaited no page reload may interrupt the upload.
    reload.hidden = sealing || tabsOfPreviews.length === 0;
    notice.hidden = sealing || !state.languagePending;
    reload.disabled = selectedTab?.status !== 'available';
    ide.setAttribute('aria-selected', String(state.selected === 'ide'));
    ide.tabIndex = state.selected === 'ide' ? 0 : -1;
    if (apiTab !== null) {
      apiTab.hidden = !state.apiAvailable;
      apiTab.setAttribute('aria-selected', String(state.selected === 'api'));
      apiTab.tabIndex = state.selected === 'api' ? 0 : -1;
    }
    if (apiPanel !== null) apiPanel.hidden = state.selected !== 'api';
    panel.setAttribute(
      'aria-labelledby',
      state.selected === 'api'
        ? 'api-tab'
        : (previewNodes.get(state.selected)?.tab.id ?? 'ide-tab'),
    );
    status.textContent = {
      idle: '',
      starting: t('shell.status.starting'),
      available: t('shell.status.available'),
      error: t('shell.status.error'),
    }[state.status];
    status.dataset['state'] = state.status;
    const message = state.error ?? (sqlFailed ? t('shell.sql.unavailable') : null);
    error.hidden = message === null;
    error.textContent = message;
    const tools = state.tools;
    divider.hidden = tools?.visible !== true;
    if (tools !== undefined) {
      divider.style.left = `${String(tools.dividerX)}px`;
      divider.style.top = `${String(tools.top)}px`;
      divider.style.height = `calc(100vh - ${String(tools.top)}px)`;
      divider.setAttribute('aria-valuemin', String(tools.min));
      divider.setAttribute('aria-valuemax', String(tools.max));
      divider.setAttribute('aria-valuenow', String(tools.width));
    }
  }
  const listeners: (() => void)[] = [];
  const listen = (target: HTMLElement, type: string, listener: EventListener): void => {
    target.addEventListener(type, listener);
    listeners.push(() => {
      target.removeEventListener(type, listener);
    });
  };
  const command = (action: EditorShellCommand, id?: string): void => {
    void (id === undefined ? api.command(action) : api.command(action, id)).catch(() => {
      status.textContent = t('shell.status.error');
    });
  };
  listen(noticeReload, 'click', () => {
    command('reload-ide');
  });
  listen(ide, 'click', () => {
    command('ide');
  });
  if (apiTab !== null)
    listen(apiTab, 'click', () => {
      command('api');
    });
  listen(reload, 'click', () => {
    const target = latest.previews?.find((tab) => tab.id === latest.selected);
    if (target !== undefined) command('reload', target.id);
  });
  let drag: { pointerId: number; clientX: number; width: number } | null = null;
  let queuedWidth: number | null = null;
  let frame: number | null = null;
  const resize = (width: number): void => {
    queuedWidth = width;
    if (frame !== null) return;
    frame = -1;
    const requestedFrame = requestAnimationFrame(() => {
      frame = null;
      const next = queuedWidth;
      queuedWidth = null;
      if (next !== null)
        void api.resizeTools(next).catch(() => {
          status.textContent = t('shell.status.error');
        });
    });
    if (frame === -1) frame = requestedFrame;
  };
  listen(divider, 'pointerdown', (event) => {
    const pointer = event as PointerEvent;
    if (pointer.button !== 0 || latest.tools?.visible !== true) return;
    event.preventDefault();
    drag = { pointerId: pointer.pointerId, clientX: pointer.clientX, width: latest.tools.width };
    divider.setPointerCapture(pointer.pointerId);
  });
  listen(divider, 'pointermove', (event) => {
    const pointer = event as PointerEvent;
    if (drag === null || pointer.pointerId !== drag.pointerId) return;
    event.preventDefault();
    resize(drag.width + drag.clientX - pointer.clientX);
  });
  const finishDrag = (event: Event): void => {
    const pointer = event as PointerEvent;
    if (drag === null || pointer.pointerId !== drag.pointerId) return;
    if (event.type === 'pointerup') resize(drag.width + drag.clientX - pointer.clientX);
    const pointerId = drag.pointerId;
    drag = null;
    divider.releasePointerCapture(pointerId);
  };
  listen(divider, 'pointerup', finishDrag);
  listen(divider, 'pointercancel', finishDrag);
  listen(divider, 'keydown', (event) => {
    const keyboard = event as KeyboardEvent;
    const tools: EditorToolsLayout | undefined = latest.tools;
    if (
      tools?.visible !== true ||
      !['ArrowLeft', 'ArrowRight', 'Home', 'End'].includes(keyboard.key)
    )
      return;
    event.preventDefault();
    const width =
      keyboard.key === 'Home'
        ? tools.min
        : keyboard.key === 'End'
          ? tools.max
          : tools.width + (keyboard.key === 'ArrowLeft' ? 16 : -16);
    resize(width);
  });
  /** Every visible tab in display order: IDE, API, then one per preview. */
  interface NavTab {
    node: HTMLElement;
    go: () => void;
  }
  const navTabs = (): NavTab[] => [
    {
      node: ide,
      go: () => {
        command('ide');
      },
    },
    ...(apiTab !== null && latest.apiAvailable === true
      ? [
          {
            node: apiTab,
            go: () => {
              command('api');
            },
          },
        ]
      : []),
    ...(latest.previews ?? []).flatMap((info) => {
      const node = previewNodes.get(info.id)?.tab;
      return node === undefined
        ? []
        : [
            {
              node,
              go: () => {
                command('preview', info.id);
              },
            },
          ];
    }),
  ];
  const navigate = (from: HTMLElement, event: Event): void => {
    const key = (event as KeyboardEvent).key;
    if (!['ArrowLeft', 'ArrowRight', 'Home', 'End'].includes(key)) return;
    event.preventDefault();
    const nav = navTabs();
    const index = Math.max(
      0,
      nav.findIndex((entry) => entry.node === from),
    );
    const next =
      key === 'Home'
        ? nav[0]
        : key === 'End'
          ? nav[nav.length - 1]
          : key === 'ArrowRight'
            ? nav[(index + 1) % nav.length]
            : nav[(index - 1 + nav.length) % nav.length];
    if (next === undefined) return;
    next.go();
    next.node.focus();
  };
  for (const tab of [ide, ...(apiTab !== null ? [apiTab] : [])])
    listen(tab, 'keydown', (event) => {
      navigate(tab, event);
    });
  // Arrow navigation of the dynamic tabs; the Delete handler of each tab ignores every other key.
  listen(previewTabs, 'keydown', (event) => {
    const target = event.target as HTMLElement | null;
    if (target?.getAttribute('role') === 'tab') navigate(target, event);
  });
  const unsubscribe = api.subscribe((state) => {
    received = true;
    render(state);
  });
  void api
    .read()
    .then((state) => {
      if (!received) render(state);
    })
    .catch(() => {
      if (!disposed) status.textContent = t('shell.status.error');
    });
  return () => {
    disposed = true;
    countdown.dispose();
    apiView.dispose();
    if (frame !== null && frame >= 0) cancelAnimationFrame(frame);
    unsubscribe();
    for (const remove of listeners) remove();
  };
}
if (typeof window !== 'undefined' && 'editorShell' in window) {
  const globals = window as unknown as {
    editorShell: EditorShellApi;
    editorShellApi?: EditorShellApiClient;
    sql?: SqlBridge;
  };
  const dispose = mountEditorShell(
    document,
    globals.editorShell,
    globals.sql,
    globals.editorShellApi,
  );
  window.addEventListener('unload', dispose, { once: true });
}
