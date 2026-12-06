import type { TpiApi, TutorView, WorkbenchStateView } from '../../../shared/ipc';
import { t } from '../../i18n';
import { translateWorkbench as wt } from '../i18n/es';
import { renderSubmitDialog, type SubmitDialogState } from '../panels/submit-dialog';
import { deriveTutorViewModel } from './panels/tutor-view-controller';
import { VscodeOutputController } from './panels/output-controller';
import { VscodeStatusBarController } from './panels/status-bar-controller';
import { WorkbenchCommandRegistry } from './commands/workbench-commands';
import { runInTerminal, writeTerminalNotice } from '../terminal/terminal-runner';
import { saveOpenEditors } from './editor-saver';
import { ReadOnlyLockManager } from './commands/readonly-lock';
import type { WorkbenchTransport } from './workbench-transport';
import {
  type GitSyncController,
  GIT_SYNC_COMMAND_ID,
  GIT_SYNC_COMMAND_LABEL,
} from './git/git-sync';
import { GIT_SYNC_LABELS, type GitSyncStatusModel } from './git/git-sync-status';
import './workbench-chrome.css';

export interface RenderWorkbenchChromeOptions {
  readonly focusTutor?: () => void | Promise<void>;
  readonly gitSyncController?: GitSyncController;
  readonly transport?: WorkbenchTransport;
}

export interface WorkbenchChromeInstance {
  readonly transport: WorkbenchTransport;
  readonly lock: ReadOnlyLockManager;
  readonly workbenchHost: HTMLElement;
  readonly commandRegistry: WorkbenchCommandRegistry;
  readonly dispose: () => void;
}

function button(label: string, action: string): HTMLButtonElement {
  const value = document.createElement('button');
  value.type = 'button';
  value.className = 'tpi-workbench-action';
  value.dataset['workbenchAction'] = action;
  value.textContent = label;
  return value;
}

export function confirmWorkbenchClose(): boolean {
  return window.confirm(wt('workbench.actions.closeConfirm'));
}

/** A small control surface remains available after the editor has been disposed. */
export function renderStoppedWorkbench(root: HTMLElement, api: TpiApi): void {
  const panel = document.createElement('section');
  panel.className = 'tpi-workbench-chrome';
  panel.setAttribute('role', 'status');
  const title = document.createElement('strong');
  title.textContent = wt('workbench.state.stopped.title');
  const description = document.createElement('p');
  description.textContent = wt('workbench.state.stopped.description');
  const actions = document.createElement('div');
  actions.className = 'tpi-workbench-actions';
  const resume = button(wt('workbench.actions.resume'), 'ide-resume');
  const close = button(wt('workbench.actions.closeSession'), 'ide-close');
  resume.addEventListener('click', () => {
    if (resume.disabled) return;
    resume.disabled = true;
    close.disabled = true;
    void api.ide.resume().then(
      (status) => {
        if (status.state !== 'running' && status.state !== 'starting') {
          resume.disabled = false;
          close.disabled = false;
        }
      },
      () => {
        resume.disabled = false;
        close.disabled = false;
      },
    );
  });
  close.addEventListener('click', () => {
    if (close.disabled) return;
    if (!confirmWorkbenchClose()) return;
    resume.disabled = true;
    close.disabled = true;
    void api.ide.close().then(
      (status) => {
        if (status.state !== 'idle' && status.state !== 'closing') {
          resume.disabled = false;
          close.disabled = false;
        }
      },
      () => {
        resume.disabled = false;
        close.disabled = false;
      },
    );
  });
  actions.append(resume, close);
  panel.append(title, description, actions);
  root.replaceChildren(panel);
}

function statusItem(name: string, text: string): HTMLSpanElement {
  const item = document.createElement('span');
  item.className = 'tpi-workbench-status-item';
  item.dataset['workbenchStatus'] = name;
  item.textContent = text;
  return item;
}

function languageLabelForFile(fileName: string): string {
  const extension = fileName.toLowerCase().split('.').pop() ?? '';
  const labels: Record<string, string> = {
    c: 'C',
    cc: 'C++',
    cpp: 'C++',
    cs: 'C#',
    css: 'CSS',
    go: 'Go',
    html: 'HTML',
    java: 'Java',
    js: 'JavaScript',
    json: 'JSON',
    md: 'Markdown',
    mjs: 'JavaScript',
    py: 'Python',
    rs: 'Rust',
    sh: 'Shell',
    sql: 'SQL',
    ts: 'TypeScript',
    xml: 'XML',
    yaml: 'YAML',
    yml: 'YAML',
  };
  return labels[extension] ?? 'Texto plano';
}

function submitFailureMessage(error: unknown): string {
  const details = [
    error instanceof Error ? error.message : '',
    typeof error === 'object' && error !== null && 'message' in error ? String(error.message) : '',
    typeof error === 'object' && error !== null && 'reason' in error ? String(error.reason) : '',
    typeof error === 'object' && error !== null && 'status' in error ? String(error.status) : '',
  ]
    .join(' ')
    .toLowerCase();

  if (
    /(pending|pendiente).*(git|evidence|evidencia)|(git|evidence|evidencia).*(pending|pendiente)/.test(
      details,
    )
  ) {
    return t('workbench.submit.failurePendingGitEvidence');
  }
  if (/(already[ -]?(submitted|frozen)|ya.*entregad)/.test(details)) {
    return t('workbench.submit.failureAlreadySubmitted');
  }
  if (details.includes('409') || details.includes('conflict')) {
    return t('workbench.submit.failureConflict');
  }
  return t('workbench.submit.failureGeneric');
}

function observeActiveEditorLanguage(
  container: HTMLElement,
  setLanguage: (language: string) => void,
): () => void {
  if (typeof MutationObserver === 'undefined') return () => {};

  const refresh = (): void => {
    const activeTab = container.querySelector<HTMLElement>(
      '.tab.active .label-name, .tab.active .tab-label, [role="tab"][aria-selected="true"] .label-name',
    );
    if (activeTab === null) return;
    const fileName = activeTab.textContent.trim();
    if (fileName !== '') setLanguage(languageLabelForFile(fileName));
  };
  const observer = new MutationObserver(refresh);
  observer.observe(container, { childList: true, subtree: true, attributes: true });
  refresh();
  return () => {
    observer.disconnect();
  };
}

/** Student-facing chrome around the embedded VS Code workbench. */
export function renderWorkbenchChrome(
  root: HTMLElement,
  api: TpiApi,
  chromeOptions?: RenderWorkbenchChromeOptions,
): WorkbenchChromeInstance {
  root.className = `${root.className} tpi-workbench-root`.trim();
  const transport: WorkbenchTransport = chromeOptions?.transport ?? {
    listFiles: () => api.workbench.listFiles(),
    readFile: (path: string) => api.workbench.readFile(path),
    writeFile: (path: string, content: string) => api.workbench.writeFile(path, content),
    renameFile: (oldPath: string, newPath: string) => api.workbench.renameFile(oldPath, newPath),
    deleteFile: (path: string) => api.workbench.deleteFile(path),
    run: (command?: unknown) => api.workbench.run(command),
    terminalExec: (line: string) => api.workbench.terminal.exec(line),
    lsp: (message: unknown) => api.workbench.lsp(message),
    capture: (event: unknown) => api.workbench.capture(event),
    onRun: (listener: (run: unknown) => void) => api.workbench.onRun(listener),
    onOutput: (listener: (output: unknown) => void) => api.workbench.onOutput(listener),
    state: () => api.workbench.state(),
    onState: (listener: (state: WorkbenchStateView) => void) => api.workbench.onState(listener),
  };
  const lock = new ReadOnlyLockManager();
  const output = document.createElement('pre');
  output.className = 'tpi-workbench-output';
  output.setAttribute('aria-label', t('workbench.output.title'));
  const outputController = new VscodeOutputController({
    transport,
    onUpdate: (text) => {
      output.textContent = text;
    },
  });
  outputController.start();

  const status = document.createElement('footer');
  status.className = 'tpi-workbench-statusbar';
  status.setAttribute('aria-label', wt('workbench.a11y.statusBar'));
  const statusController = new VscodeStatusBarController({
    transport,
    defaultLanguage: '',
    onStatusChange: (model) => {
      language.textContent = model.currentLanguage;
      connection.textContent =
        model.lspStatus === 'error'
          ? t('workbench.statusbar.connectionOffline')
          : t('workbench.statusbar.connectionOk');
      deliveredLocked = model.isReadOnly;
      renderEvidence();
      submission.textContent = model.isReadOnly
        ? t('workbench.statusbar.deliveryReadOnly')
        : t('workbench.statusbar.deliveryOpen');
      if (model.gitSyncStatus !== undefined) {
        gitSync.textContent = model.gitSyncStatus.label;
        if (model.gitSyncStatus.state === 'pending_push') {
          gitSync.style.cursor = 'pointer';
          gitSync.title = 'Haz clic para reintentar subir los cambios';
        } else {
          gitSync.style.cursor = '';
          if (typeof gitSync.removeAttribute === 'function') {
            gitSync.removeAttribute('title');
          } else {
            gitSync.title = '';
          }
        }
      }
    },
  });
  const branch = statusItem('branch', '');
  const cursor = statusItem('cursor', t('workbench.statusbar.position', { line: 1, column: 1 }));
  const language = statusItem('language', t('workbench.statusbar.language'));
  const connection = statusItem('connection', t('workbench.statusbar.connectionOk'));
  const evidence = statusItem('evidence', t('workbench.statusbar.evidenceOk'));
  const gitSync = statusItem('git-sync', GIT_SYNC_LABELS.synced);
  // After the delivery the telemetry agent stops on purpose: that is "done", not "pending".
  let telemetryState = 'online';
  let deliveredLocked = false;
  function renderEvidence(): void {
    evidence.textContent =
      telemetryState === 'online'
        ? t('workbench.statusbar.evidenceOk')
        : deliveredLocked && telemetryState === 'stopped'
          ? t('evidence.done')
          : t('workbench.statusbar.evidencePending');
  }
  const submission = statusItem('submission', t('workbench.statusbar.deliveryOpen'));
  const tutor = statusItem('tutor', t('workbench.tutor.status.ready'));
  status.append(branch, cursor, language, connection, evidence, tutor, submission, gitSync);

  // Subscribe to GitSyncStatusController if provided
  let unsubscribeGitSync: (() => void) | undefined;
  if (chromeOptions?.gitSyncController !== undefined) {
    statusController.setGitSyncStatus(chromeOptions.gitSyncController.statusController.getModel());
    unsubscribeGitSync = chromeOptions.gitSyncController.statusController.subscribe(
      (gitModel: GitSyncStatusModel) => {
        statusController.setGitSyncStatus(gitModel);
      },
    );
  }

  gitSync.addEventListener('click', () => {
    const currentState = statusController.getModel().gitSyncStatus?.state;
    if (currentState === 'pending_push') {
      if (chromeOptions?.gitSyncController !== undefined) {
        void chromeOptions.gitSyncController.sync();
      } else {
        void execute(GIT_SYNC_COMMAND_ID);
      }
    }
  });
  const unsubscribeTelemetry = api.telemetry.onStatus((telemetry) => {
    telemetryState = telemetry.state;
    renderEvidence();
  });
  const unsubscribeTutor =
    typeof api.workbench.onTutor === 'function'
      ? api.workbench.onTutor((view: TutorView) => {
          const vm = deriveTutorViewModel(view, '');
          tutor.textContent = t(vm.statusBarKey);
          statusController.setTutorStatusKey(vm.statusBarKey);
        })
      : undefined;
  statusController.start();

  const dialog = document.createElement('div');
  const workbenchHost = document.createElement('div');
  workbenchHost.className = 'tpi-workbench-vscode-host';
  const header = document.createElement('header');
  header.className = 'tpi-workbench-chrome';
  const title = document.createElement('strong');
  title.textContent = wt('workbench.header.challengeDefault');
  const sessionInfo = document.createElement('span');
  sessionInfo.className = 'tpi-workbench-session';
  sessionInfo.dataset['workbenchSession'] = 'true';
  sessionInfo.textContent = wt('workbench.header.attemptDefault');
  header.append(title, sessionInfo);
  const actions = document.createElement('div');
  actions.className = 'tpi-workbench-actions';
  const build = button(wt('workbench.actions.compile'), 'tpi.run.build');
  const test = button(wt('workbench.actions.test'), 'tpi.run.test');
  const run = button(wt('workbench.actions.run'), 'tpi.run.run');
  const sync = button(GIT_SYNC_COMMAND_LABEL, GIT_SYNC_COMMAND_ID);
  const submit = button(wt('workbench.actions.submit'), 'tpi.session.submit');
  const stop = button(wt('workbench.actions.stop'), 'ide-stop');
  const resume = button(wt('workbench.actions.resume'), 'ide-resume');
  resume.disabled = true;
  const close = button(wt('workbench.actions.closeSession'), 'ide-close');
  const logout = button(t('action.logout'), 'session.logout');
  actions.append(build, test, run, sync, submit, stop, resume, close, logout);
  header.append(actions);
  root.replaceChildren(header, workbenchHost, output, status, dialog);
  const unsubscribeActiveEditor = observeActiveEditorLanguage(workbenchHost, (languageName) => {
    statusController.setLanguage(languageName);
  });

  const updateSessionInfo = (view: unknown): void => {
    if (typeof view !== 'object' || view === null) return;
    const session = view as {
      readonly kind?: unknown;
      readonly sessionId?: unknown;
      readonly branch?: unknown;
    };
    sessionInfo.textContent =
      session.kind === 'active' && typeof session.sessionId === 'string'
        ? wt('workbench.header.session')
        : wt('workbench.header.attemptDefault');
    branch.textContent =
      session.kind === 'active' && typeof session.branch === 'string' && session.branch !== ''
        ? wt('workbench.status.branch', { branch: session.branch })
        : '';
  };
  const unsubscribeSession = api.session.onState(updateSessionInfo) as unknown as
    (() => void) | undefined;
  void Promise.resolve(api.session.state()).then(updateSessionInfo, () => undefined);

  let submitState: SubmitDialogState = { kind: 'idle' };
  let submitSummary = { filesCount: 0, dirty: false };
  const redrawDialog = (): void => {
    renderSubmitDialog(dialog, submitState, submitSummary, {
      onCancel: () => {
        submitState = { kind: 'idle' };
        redrawDialog();
      },
      onClose: () => {
        submitState = { kind: 'idle' };
        redrawDialog();
      },
      onConfirm: () => {
        void registry.execute('tpi.session.submit');
      },
      onRetry: () => {
        void registry.execute('tpi.session.submit');
      },
    });
  };
  const refreshSubmitSummary = async (): Promise<void> => {
    try {
      const paths = await transport.listFiles();
      submitSummary = { ...submitSummary, filesCount: paths.length };
      if (submitState.kind === 'confirming') redrawDialog();
    } catch {
      // A failing summary must not prevent a student from submitting their attempt.
    }
  };
  const registry = new WorkbenchCommandRegistry({
    transport,
    runInTerminal,
    submitAttempt: async () => {
      submitState = { kind: 'submitting' };
      redrawDialog();
      try {
        // The submission pushes what is on the guest disk: write the editors' unsaved changes first.
        await saveOpenEditors();
        const result = await api.session.submit();
        if (result.kind === 'failed') {
          throw new Error(result.message);
        }
        lock.lockAfterSubmit();
        submitState = {
          kind: 'done',
          ...(result.submission.submittedSha === undefined
            ? {}
            : { sha: result.submission.submittedSha }),
          submittedAt: result.submission.frozenAt ?? new Date().toISOString(),
          alreadyFrozen: result.submission.alreadyFrozen,
        };
        redrawDialog();
        return result;
      } catch (error) {
        submitState = {
          kind: 'failed',
          message: submitFailureMessage(error),
        };
        redrawDialog();
        throw error;
      }
    },
    isReadOnly: () => lock.isLocked(),
    onLockRequested: () => {
      statusController.setReadOnly(true, 'submitted');
    },
    ...(chromeOptions?.focusTutor !== undefined ? { focusTutor: chromeOptions.focusTutor } : {}),
  });
  const execute = async (action: string): Promise<void> => {
    if (action === 'ide-stop' || action === 'ide-resume' || action === 'ide-close') {
      if (action === 'ide-close' && !confirmWorkbenchClose()) return;
      stop.disabled = true;
      resume.disabled = true;
      close.disabled = true;
      try {
        const status = await (action === 'ide-stop'
          ? api.ide.stop()
          : action === 'ide-resume'
            ? api.ide.resume()
            : api.ide.close());
        if (status.state === 'running') {
          stop.disabled = false;
          close.disabled = false;
        } else if (status.state === 'stopped' || status.state === 'error') {
          resume.disabled = false;
          close.disabled = false;
        }
      } catch {
        stop.disabled = false;
        close.disabled = false;
        writeTerminalNotice(`✗ ${t('workbench.toolbar.executeFailed')}`);
      }
      return;
    }
    if (action === 'session.logout') {
      await api.session.logout();
      return;
    }
    if (action === 'tpi.session.submit') {
      if (lock.isLocked()) return;
      await refreshSubmitSummary();
      submitState = { kind: 'confirming' };
      redrawDialog();
      return;
    }
    if (action === GIT_SYNC_COMMAND_ID) {
      if (chromeOptions?.gitSyncController !== undefined) {
        try {
          const result = await chromeOptions.gitSyncController.sync();
          if (!result.ok) {
            const safeErrors = new Set([
              'Hay un comando en curso. Esperá a que termine y probá de nuevo.',
              'No se pudieron subir los cambios al servidor. Se vuelven a intentar solos cada minuto.',
              'No hay cambios para guardar.',
              'No está permitido realizar cambios en esta rama.',
              'Ocurrió un error al guardar los cambios locales.',
            ]);
            writeTerminalNotice(
              `✗ ${result.error && safeErrors.has(result.error) ? result.error : t('workbench.gitSync.failed')}`,
            );
          } else if (result.step === 'idle')
            writeTerminalNotice(`✓ ${t('workbench.gitSync.noChanges')}`);
          else
            writeTerminalNotice(
              result.commitOid
                ? `✓ ${t('workbench.gitSync.savedAndPushed', { oid: result.commitOid.slice(0, 7) })}`
                : `✓ ${t('workbench.gitSync.pushed')}`,
            );
        } catch {
          writeTerminalNotice(`✗ ${t('workbench.gitSync.failed')}`);
        }
        return;
      }
    }
    try {
      const result = await registry.execute(action);
      if (!result.ok) writeTerminalNotice(`✗ ${t('workbench.toolbar.executeFailed')}`);
    } catch {
      writeTerminalNotice(`✗ ${t('workbench.toolbar.executeFailed')}`);
    }
  };
  for (const action of [build, test, run, sync, submit, stop, resume, close, logout])
    action.addEventListener('click', () => {
      if (action.disabled) return;
      void execute(action.dataset['workbenchAction'] ?? '');
    });

  return {
    transport,
    lock,
    workbenchHost,
    commandRegistry: registry,
    dispose: () => {
      outputController.stop();
      statusController.stop();
      unsubscribeGitSync?.();
      unsubscribeTelemetry();
      unsubscribeSession?.();
      unsubscribeActiveEditor();
      unsubscribeTutor?.();
      root.className = root.className
        .split(/\s+/)
        .filter((name) => name !== 'tpi-workbench-root')
        .join(' ');
      root.replaceChildren();
    },
  };
}
