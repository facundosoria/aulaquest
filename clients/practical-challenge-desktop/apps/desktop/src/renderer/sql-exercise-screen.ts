import type { SqlGitAttemptView } from '@tpi/contracts';
import type { SqlLocalUnavailableReason, SqlTrialResult } from '../shared/ipc';
import { createCodeEditor, type CodeEditor } from './code-editor';
import { onLocaleChange, t } from './i18n';
import { showMonacoNote } from './language';
import { createRunControl } from './sql-run-control';
import { describeSqlFailure, type SqlFailure } from './sql-failure';
import { dom } from './sql-data-table';
import { createConflictCard, createDeliveryConfirmation } from './sql-dialogs';
import { createEnvironmentBanner, type EnvironmentApi } from './sql-environment-banner';
import { buildTabs, createMaterialTabs } from './sql-material-tabs';
import { createResultPanel } from './sql-result-panel';

/** Lo que la pantalla ve de la sesión de la respuesta: el resto (Git, red, token) queda en el proceso principal. */
export type SqlSaveOutcome =
  | { readonly kind: 'saved'; readonly commitSha: string }
  | { readonly kind: 'conflict'; readonly remoteText?: string }
  | { readonly kind: 'unreachable' }
  | { readonly kind: 'closed' };

export type SqlSubmitOutcome =
  | { readonly kind: 'submitted'; readonly commitSha: string; readonly alreadyFrozen: boolean }
  | {
      readonly kind: 'submitted-other-commit';
      readonly commitSha: string;
      readonly savedSha: string;
    }
  | {
      readonly kind: 'not-saved';
      readonly reason: 'conflict' | 'unreachable' | 'closed';
      readonly remoteText?: string;
    }
  | { readonly kind: 'failed' };

export interface SqlExerciseApi {
  view(attemptId: string): Promise<SqlGitAttemptView>;
  /** Prueba local con la imagen SQL de esta máquina (consultas). */
  run(attemptId: string, sql: string): Promise<SqlTrialResult>;
  /** La misma prueba en el servidor (Practical a Sandbox). */
  verify(attemptId: string, sql: string): Promise<SqlTrialResult>;
  cancel(attemptId: string): Promise<void>;
  /** El texto del archivo de la respuesta (el starter si todavía no existe). */
  open(): Promise<string>;
  /** Guarda el borrador en el árbol de trabajo, sin commit. */
  edit(text: string): Promise<void>;
  save(): Promise<SqlSaveOutcome>;
  submit(): Promise<SqlSubmitOutcome>;
  resolveConflict(
    choice: 'keep-mine' | 'take-remote',
  ): Promise<{ readonly text: string; readonly saved: SqlSaveOutcome }>;
  /** El entorno SQL local (Docker e imagen del runner): su estado y su preparación. */
  readonly environment: EnvironmentApi;
}

/** Lo que la pantalla le deja saber a quien la monta. */
export interface SqlScreenHandle {
  /** Hay texto en el editor que todavía no es un commit empujado. */
  readonly hasUnsavedChanges: () => boolean;
  /** Detiene los temporizadores de la pantalla (cuenta regresiva, sondeo del entorno) y deja de seguir el idioma. */
  readonly dispose: () => void;
  /** Vuelve a escribir la pantalla en el idioma actual sin tocar el texto del editor ni su estado. */
  readonly relabel: () => void;
}

/** Dónde se ve la corrección: el token de esta sesión se revoca al congelar, la nota se lee en la web. */
export const gradeNotice = (): string => t('sql.notice.grade');

/** Texto del aviso de deadline: la regla es una sola y se dice igual en todos lados. */
export const deadlineNotice = (): string => t('sql.notice.deadline');

/**
 * Tipos de ejercicio que se pueden probar en esta máquina. DML y DDL necesitan que el runner de Sandbox tenga un modo
 * "alumno" (hoy muestra el estado final con una consulta de verificación que el cliente no puede tener): cuando exista,
 * habilitarlos es agregar los tipos acá.
 */
const LOCAL_TRIAL_KINDS: readonly SqlGitAttemptView['kind'][] = ['QUERY'];

const noLocalTrial = (): string => t('sql.noLocalTrial');

const short = (sha: string): string => sha.slice(0, 7);
const SOON_MS = 10 * 60_000;
const TICK_MS = 30_000;

/** Por qué no se pudo probar acá, con la acción que corresponde: nunca se cae a otro motor. */
function unavailableNotice(reason: SqlLocalUnavailableReason, detail?: string): string {
  switch (reason) {
    case 'docker-missing':
      return t('sql.unavailable.docker');
    case 'docker-error': {
      const cause = detail?.trim() ?? '';
      return cause === ''
        ? t('sql.unavailable.other')
        : t('sql.unavailable.docker-error', { detail: cause });
    }
    case 'image-missing':
      return t('sql.unavailable.image');
    case 'engine-mismatch':
      return t('sql.unavailable.engine');
    case 'unsupported-kind':
      return noLocalTrial();
    case 'cancelled':
      return t('sql.unavailable.cancelled');
    default:
      return t('sql.unavailable.other');
  }
}

/** Una falla de red/HTTP llega como un objeto con `status`; cualquier otra cosa es "sin conexión". */
function failureOf(error: unknown): SqlFailure {
  if (typeof error === 'object' && error !== null && 'status' in error) {
    const { status, retryAfterSeconds } = error as { status: unknown; retryAfterSeconds?: unknown };
    if (typeof status === 'number') {
      return {
        status,
        ...(typeof retryAfterSeconds === 'number' ? { retryAfterSeconds } : {}),
      };
    }
  }
  return { status: 0 };
}

function remaining(deadline: string | null, now: number): { label: string; state: string } {
  if (deadline === null) return { label: t('sql.deadline.none'), state: 'open' };
  const left = Date.parse(deadline) - now;
  if (left <= 0) return { label: t('sql.deadline.closed'), state: 'closed' };
  const minutes = Math.ceil(left / 60_000);
  const label =
    minutes >= 60
      ? t('sql.deadline.left.hours', { h: Math.floor(minutes / 60), m: minutes % 60 })
      : t('sql.deadline.left.minutes', { m: minutes });
  return { label, state: left <= SOON_MS ? 'soon' : 'open' };
}

function loadingScreen(host: HTMLElement): void {
  host.className = 'sql-exercise sql-exercise--loading';
  host.setAttribute('aria-busy', 'true');
  const skeleton = dom('div', undefined, 'sql-skeleton sql-skeleton--screen');
  skeleton.setAttribute('aria-hidden', 'true');
  for (let line = 0; line < 6; line += 1) skeleton.append(dom('span'));
  host.replaceChildren(dom('p', t('sql.loading'), 'sql-muted'), skeleton);
}

function openFailure(host: HTMLElement, error: unknown, retry: () => void): void {
  host.className = 'sql-exercise sql-exercise--loading';
  host.removeAttribute('aria-busy');
  const card = dom('section', undefined, 'sql-card sql-card--error');
  const again = dom('button', t('action.retry'), 'btn btn--primary');
  again.type = 'button';
  again.addEventListener('click', retry);
  card.append(
    dom('h3', t('sql.openFailed.title')),
    dom('p', describeSqlFailure(failureOf(error)).message),
    dom('p', t('sql.openFailed.hint'), 'sql-muted'),
    again,
  );
  host.replaceChildren(card);
  again.focus();
}

/**
 * La respuesta SQL es un archivo del repositorio. Esta pantalla no ejecuta SQL ni toca Git: pide las pruebas a
 * Practical o a la imagen local y le delega guardar y entregar al proceso principal.
 */
export async function mountSqlExerciseScreen(
  host: HTMLElement,
  api: SqlExerciseApi,
  attemptId: string,
): Promise<SqlScreenHandle> {
  let inner: SqlScreenHandle | undefined;
  // Qué se está mostrando mientras no hay pantalla armada: al cambiar de idioma se vuelve a escribir tal cual.
  let waiting: (() => void) | undefined;
  const stopFollowingLanguage = onLocaleChange(() => {
    if (inner === undefined) waiting?.();
    else inner.relabel();
  });
  const handle: SqlScreenHandle = {
    hasUnsavedChanges: () => inner?.hasUnsavedChanges() ?? false,
    dispose: () => {
      stopFollowingLanguage();
      inner?.dispose();
    },
    relabel: () => {
      inner?.relabel();
    },
  };
  const open = async (): Promise<void> => {
    waiting = () => {
      loadingScreen(host);
    };
    waiting();
    let view: SqlGitAttemptView;
    let initialText: string;
    try {
      view = await api.view(attemptId);
      initialText = await api.open();
    } catch (error) {
      waiting = () => {
        openFailure(host, error, () => {
          void open();
        });
      };
      waiting();
      return;
    }
    inner?.dispose();
    inner = buildScreen(host, api, attemptId, view, initialText);
    waiting = undefined;
  };
  await open();
  return handle;
}

function buildScreen(
  host: HTMLElement,
  api: SqlExerciseApi,
  attemptId: string,
  view: SqlGitAttemptView,
  initialText: string,
): SqlScreenHandle {
  host.className = 'sql-exercise';
  host.removeAttribute('aria-busy');

  // ---- Barra superior: título, tipo, cuenta regresiva e indicador de guardado -----------------------------------
  const title = dom('h2', view.title);
  const kindBadge = dom('span', view.kind, 'sql-kind');
  kindBadge.title = t('sql.kind', { kind: view.kind });
  const countdown = dom('span', undefined, 'sql-deadline');
  // El único indicador de guardado. No es una región aria-live: lo que cambia se anuncia por `result.status`.
  const saveState = dom('span', undefined, 'sql-save-state');
  saveState.id = 'sql-unsaved';
  const bar = dom('header', undefined, 'sql-bar');
  bar.append(title, kindBadge, countdown, saveState);

  // ---- Material (izquierda) ---------------------------------------------------------------------------------------
  let tabs = createMaterialTabs(buildTabs(view));
  const material = dom('section', undefined, 'sql-material');
  material.setAttribute('aria-label', t('sql.material.label'));
  material.append(tabs.element);

  // ---- Trabajo (derecha): editor, acciones, tarjetas y resultado ----------------------------------------------------
  const editorHost = dom('div', undefined, 'sql-editor');
  const editor: CodeEditor = createCodeEditor(editorHost, {
    ariaLabel: t('sql.editor.label', { path: view.answer_path }),
    language: 'sql',
  });
  editor.setValue(initialText === '' ? view.starter : initialText);
  showMonacoNote(true);

  const result = createResultPanel((position) => {
    editor.goToError(position.line, position.column, t('sql.editor.errorTitle'));
  });
  const banner = createEnvironmentBanner(api.environment, result.say, () => {
    startTrial('server');
  });

  const button = (className: string): HTMLButtonElement => {
    const node = dom('button', undefined, className);
    node.type = 'button';
    return node;
  };
  const save = button('btn btn--ghost');
  save.setAttribute('aria-keyshortcuts', 'Control+S Meta+S');
  const run = button('btn btn--primary');
  run.setAttribute('aria-keyshortcuts', 'Control+Enter Meta+Enter');
  const verify = button('btn btn--ghost');
  const stop = button('btn btn--ghost');
  const reset = button('btn btn--ghost');
  const submit = button('btn btn--submit');
  const keepMine = button('btn btn--ghost');
  const takeRemote = button('btn btn--ghost');

  const localTrial = LOCAL_TRIAL_KINDS.includes(view.kind);
  const localNote = dom('p', undefined, 'sql-muted sql-local-note');
  localNote.hidden = localTrial;
  const actions = dom('div', undefined, 'sql-actions');
  actions.setAttribute('role', 'toolbar');
  actions.setAttribute('aria-label', t('sql.actions.label'));
  // En una consulta (QUERY) la prueba local alcanza: «Verificar en el servidor» solo existe en DML/DDL.
  actions.append(
    ...(localTrial ? [run] : [run, verify]),
    stop,
    save,
    reset,
    dom('span', undefined, 'sql-spacer'),
    submit,
  );
  // En DML/DDL la acción principal es verificar en el servidor, la única que existe.
  if (!localTrial) {
    run.className = 'btn btn--ghost';
    verify.className = 'btn btn--primary';
  }

  const conflict = createConflictCard(keepMine, takeRemote);
  const closedBand = dom('section', undefined, 'sql-card sql-closed');
  closedBand.hidden = true;
  closedBand.tabIndex = -1;

  let busy = false;
  let saving = false;
  let confirmReset = false;
  let dirty = false;
  let inConflict = false;
  let lastSavedSha: string | undefined;
  let pinnedSha: string | undefined;
  // Cada edición sube la revisión: un guardado solo limpia "sin guardar" si el alumno no siguió escribiendo.
  let editRevision = 0;
  let draftTimer: ReturnType<typeof setTimeout> | undefined;
  let closed =
    view.status !== 'IN_PROGRESS' ||
    (view.deadline !== null && Date.now() >= Date.parse(view.deadline));

  /** Los rótulos fijos de los botones y de la pantalla, en el idioma actual. */
  function labelControls(): void {
    save.textContent = t('sql.save');
    save.title = t('sql.save.hint');
    run.textContent = t('sql.run');
    run.title = t('sql.run.hint');
    verify.textContent = t('sql.verify');
    verify.title = t('sql.verify.hint');
    stop.textContent = t('sql.stop');
    reset.textContent = t('sql.reset');
    submit.textContent = t('sql.submit');
    submit.title = t('sql.submit.hint');
    keepMine.textContent = t('sql.keepMine');
    takeRemote.textContent = t('sql.takeRemote');
    localNote.textContent = localTrial ? '' : noLocalTrial();
    kindBadge.title = t('sql.kind', { kind: view.kind });
    actions.setAttribute('aria-label', t('sql.actions.label'));
    work.setAttribute('aria-label', t('sql.work.label'));
    material.setAttribute('aria-label', t('sql.material.label'));
    editor.setAriaLabel(t('sql.editor.label', { path: view.answer_path }));
  }

  function renderSaveState(): void {
    const [text, state] = closed
      ? [t('sql.state.closed'), 'closed']
      : saving
        ? [t('sql.state.saving'), 'saving']
        : inConflict
          ? [t('sql.state.conflict'), 'conflict']
          : dirty
            ? [t('sql.state.dirty'), 'dirty']
            : lastSavedSha === undefined
              ? [t('sql.state.saved'), 'saved']
              : [t('sql.state.savedCommit', { sha: short(lastSavedSha) }), 'saved'];
    saveState.textContent = text;
    saveState.dataset['state'] = state;
  }

  function renderDeadline(): void {
    const left = remaining(view.deadline, Date.now());
    if (left.state === 'closed') closed = true;
    countdown.textContent =
      closed && left.state !== 'closed' ? t('sql.deadline.closed') : left.label;
    countdown.dataset['state'] = closed ? 'closed' : left.state;
  }

  function renderClosedBand(): void {
    closedBand.hidden = !closed;
    if (!closed) return;
    closedBand.replaceChildren(
      dom('h3', t('sql.closed.title')),
      ...(pinnedSha === undefined
        ? []
        : [dom('p', t('sql.closed.pinned', { sha: short(pinnedSha) }))]),
      dom('p', gradeNotice(), 'sql-muted'),
    );
  }

  function refresh(): void {
    renderDeadline();
    const locked = closed || busy;
    editor.setReadOnly(closed);
    save.disabled = locked || saving;
    run.disabled = locked || !localTrial || trial.running() || trial.cancelling();
    verify.disabled = locked || trial.running() || trial.cancelling();
    stop.disabled = !trial.running() || trial.cancelling();
    stop.hidden = !trial.running();
    reset.disabled = locked;
    reset.textContent = confirmReset ? t('sql.reset.confirm') : t('sql.reset');
    submit.disabled = locked || saving;
    // Un intento cerrado (o una acción en curso) no admite resolver el conflicto.
    keepMine.disabled = locked;
    takeRemote.disabled = locked;
    renderSaveState();
    renderClosedBand();
  }

  function scheduleDraft(): void {
    if (draftTimer !== undefined) clearTimeout(draftTimer);
    draftTimer = setTimeout(() => {
      draftTimer = undefined;
      void api.edit(editor.getValue()).catch(() => {
        result.say(() => t('sql.say.draftFailed'));
      });
    }, 700);
  }

  // El borrador del editor llega al árbol de trabajo antes de guardar, para que commit y editor coincidan.
  async function flushDraft(): Promise<void> {
    if (draftTimer !== undefined) {
      clearTimeout(draftTimer);
      draftTimer = undefined;
    }
    await api.edit(editor.getValue());
  }

  function showConflict(remoteText?: string): void {
    inConflict = true;
    conflict.show(editor.getValue(), remoteText);
    result.say(() => t('sql.say.conflict'));
  }

  function explainSave(outcome: SqlSaveOutcome, savedRevision: number): void {
    if (outcome.kind === 'saved') {
      if (editRevision === savedRevision) dirty = false;
      inConflict = false;
      conflict.hide();
      lastSavedSha = outcome.commitSha;
      result.say(() => t('sql.say.saved'));
    } else if (outcome.kind === 'conflict') {
      showConflict(outcome.remoteText);
    } else if (outcome.kind === 'unreachable') {
      result.say(() => t('sql.say.saveUnconfirmed'));
    } else {
      closed = true;
      result.say(() => t('sql.say.attemptClosed'));
    }
  }

  async function guarded(action: () => Promise<void>): Promise<void> {
    if (busy) return;
    busy = true;
    refresh();
    try {
      await action();
    } finally {
      busy = false;
      refresh();
    }
  }

  editor.onChange(() => {
    editRevision += 1;
    dirty = true;
    confirmReset = false;
    scheduleDraft();
    refresh();
  });

  function doSave(): void {
    void guarded(async () => {
      saving = true;
      refresh();
      try {
        const savedRevision = editRevision;
        await flushDraft();
        explainSave(await api.save(), savedRevision);
      } catch {
        result.say(() => t('sql.say.saveFailed'));
      } finally {
        saving = false;
      }
    });
  }
  save.addEventListener('click', doSave);

  // Qué prueba corre: la local (por defecto) o la del servidor. Nunca una sustituye en silencio a la otra.
  let mode: 'local' | 'server' = 'local';
  const trial = createRunControl<SqlTrialResult>({
    run: (sql) => (mode === 'server' ? api.verify(attemptId, sql) : api.run(attemptId, sql)),
    cancel: () => api.cancel(attemptId),
    onResult: (outcome) => {
      if ('unavailable' in outcome) {
        const reason = outcome.unavailable;
        const detail = 'detail' in outcome ? outcome.detail : undefined;
        result.showNotice(
          () => t('sql.notice.localFailedTitle'),
          () => unavailableNotice(reason, detail),
        );
        result.say(() => unavailableNotice(reason, detail));
        void banner.refresh();
        return;
      }
      result.showRun(outcome.run, outcome.source);
    },
    onFailure: (error) => {
      const notice = describeSqlFailure(failureOf(error));
      if (notice.closesAttempt) closed = true;
      const failure = failureOf(error);
      result.showNotice(
        () => t('sql.notice.trialFailedTitle'),
        () => describeSqlFailure(failure).message,
      );
      result.say(() => describeSqlFailure(failure).message);
    },
    onCancel: (outcome) => {
      result.say(() =>
        t(outcome === 'confirmed' ? 'sql.say.cancelled' : 'sql.say.cancelUnconfirmed'),
      );
    },
    onChange: refresh,
  });

  function startTrial(next: 'local' | 'server'): void {
    if (closed) return;
    if (next === 'local' && !localTrial) return;
    mode = next;
    editor.clearError();
    result.showLoading();
    const said =
      next === 'server' ? 'sql.say.verifying' : dirty ? 'sql.say.trialDirty' : 'sql.say.trial';
    result.say(() => t(said));
    // Ejecutar (prueba local) corre la selección si la hay; la verificación del servidor y un archivo sin
    // selección mandan siempre el archivo entero: un script parcial daría un resultado engañoso.
    const selected = next === 'local' ? editor.getSelection() : '';
    trial.start(selected === '' ? editor.getValue() : selected);
  }
  run.addEventListener('click', () => {
    startTrial('local');
  });
  verify.addEventListener('click', () => {
    startTrial('server');
  });

  stop.addEventListener('click', () => {
    if (trial.stop()) result.say(() => t('sql.say.stopping'));
  });

  // Restaurar solo cambia el editor: no hay sesión SQL persistente y nada se guarda hasta que se guarde.
  reset.addEventListener('click', () => {
    if (!confirmReset) {
      confirmReset = true;
      result.say(() => t('sql.say.resetAsk'));
      refresh();
      return;
    }
    confirmReset = false;
    editor.setValue(view.starter);
    result.say(() => t('sql.say.resetDone'));
  });

  // ---- Entrega en dos pasos ---------------------------------------------------------------------------------------
  const confirmation = createDeliveryConfirmation(deadlineNotice, confirmDelivery, () => {
    submit.focus();
  });

  submit.addEventListener('click', () => {
    if (closed) return;
    const saved = lastSavedSha;
    const unsaved = dirty;
    confirmation.open(
      () =>
        unsaved
          ? t('sql.confirm.dirty')
          : saved === undefined
            ? t('sql.confirm.saved')
            : t('sql.confirm.savedCommit', { sha: short(saved) }),
      () => t(unsaved ? 'sql.confirm.saveAndSubmit' : 'sql.confirm.submit'),
    );
  });

  function afterSubmitted(outcome: Extract<SqlSubmitOutcome, { commitSha: string }>): void {
    closed = true;
    dirty = false;
    inConflict = false;
    conflict.hide();
    pinnedSha = outcome.commitSha;
    result.say(() =>
      outcome.kind === 'submitted'
        ? t('sql.say.submitted')
        : t('sql.say.submittedOther', {
            sha: short(outcome.commitSha),
            saved: short(outcome.savedSha),
          }),
    );
  }

  function explainNotSaved(outcome: Extract<SqlSubmitOutcome, { kind: 'not-saved' }>): void {
    if (outcome.reason === 'conflict') {
      showConflict(outcome.remoteText);
    } else {
      result.say(() =>
        t(outcome.reason === 'closed' ? 'sql.say.attemptClosed' : 'sql.say.notSaved'),
      );
    }
  }

  function confirmDelivery(): void {
    void guarded(async () => {
      saving = true;
      refresh();
      try {
        await flushDraft();
        const outcome = await api.submit();
        if (outcome.kind === 'submitted' || outcome.kind === 'submitted-other-commit') {
          afterSubmitted(outcome);
        } else if (outcome.kind === 'not-saved') {
          explainNotSaved(outcome);
        } else {
          result.say(() => t('sql.say.submitFailed'));
        }
      } catch {
        result.say(() => t('sql.say.submitFailed'));
      } finally {
        saving = false;
      }
    }).then(() => {
      if (closed) closedBand.focus();
    });
  }

  function resolveWith(choice: 'keep-mine' | 'take-remote'): void {
    void guarded(async () => {
      try {
        let savedRevision = editRevision;
        const resolved = await api.resolveConflict(choice);
        if (choice === 'take-remote') {
          editor.setValue(resolved.text);
          // Reemplazar el texto por el del remoto no es una edición del alumno.
          savedRevision = editRevision;
        }
        explainSave(resolved.saved, savedRevision);
      } catch {
        result.say(() => t('sql.say.resolveFailed'));
      }
    });
  }
  keepMine.addEventListener('click', () => {
    resolveWith('keep-mine');
  });
  takeRemote.addEventListener('click', () => {
    resolveWith('take-remote');
  });

  // Ctrl/Cmd+Enter prueba y Ctrl/Cmd+S guarda, también con el foco dentro del editor. Se captura antes que Monaco: acá
  // Ctrl+Enter reemplaza a "insertar línea debajo", como en las herramientas SQL.
  host.addEventListener(
    'keydown',
    (event) => {
      if (!(event.ctrlKey || event.metaKey) || event.altKey || event.shiftKey) return;
      const key = event.key.toLowerCase();
      if (key !== 'enter' && key !== 's') return;
      event.preventDefault();
      event.stopPropagation();
      if (key === 's') {
        if (!save.disabled) doSave();
      } else if (!run.disabled) {
        startTrial('local');
      } else if (!localTrial && !verify.disabled) {
        startTrial('server');
      }
    },
    true,
  );

  const work = dom('section', undefined, 'sql-work');
  work.setAttribute('aria-label', t('sql.work.label'));
  const cards = dom('div', undefined, 'sql-cards');
  cards.append(confirmation.element, conflict.element, closedBand);
  work.append(banner.element, actions, localNote, cards, editorHost, result.element);

  const body = dom('div', undefined, 'sql-body');
  body.append(material, work);
  const main = dom('div', undefined, 'sql-main');
  main.append(bar, body);
  host.replaceChildren(main);

  const ticker = setInterval(refresh, TICK_MS);
  labelControls();
  refresh();
  void banner.refresh();
  return {
    hasUnsavedChanges: () => dirty,
    relabel: () => {
      labelControls();
      // El material se arma de nuevo (sus textos fijos cambian) y conserva la pestaña activa.
      const selected = tabs.selected();
      tabs = createMaterialTabs(buildTabs(view));
      tabs.select(selected);
      material.replaceChildren(tabs.element);
      confirmation.relabel();
      conflict.relabel();
      result.relabel();
      banner.relabel();
      refresh();
    },
    dispose: () => {
      showMonacoNote(false);
      clearInterval(ticker);
      banner.dispose();
      if (draftTimer !== undefined) clearTimeout(draftTimer);
    },
  };
}
