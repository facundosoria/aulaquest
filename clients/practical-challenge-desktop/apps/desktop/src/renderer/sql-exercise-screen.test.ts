// @vitest-environment jsdom
// La pantalla SQL completa sobre jsdom. Monaco no corre en Node: se reemplaza por un editor en memoria con la
// misma interfaz; todo lo demás (DOM, botones, estados) es el código real de la pantalla.
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { SqlGitAttemptView, SqlRun } from '@tpi/contracts';
import type { SqlTrialResult } from '../shared/ipc';
import { setLocale } from './i18n';

interface FakeEditor {
  value: string;
  selection: string;
  readOnly: boolean;
  listener: () => void;
  /** Llamadas a goToError (línea, columna). */
  errors: [number, number][];
}
const editors: FakeEditor[] = [];

vi.mock('./code-editor', () => ({
  createCodeEditor: () => {
    const state: FakeEditor = {
      value: '',
      selection: '',
      readOnly: false,
      listener: () => undefined,
      errors: [],
    };
    editors.push(state);
    return {
      getValue: () => state.value,
      getSelection: () => state.selection,
      setValue: (value: string) => {
        state.value = value;
        state.listener();
      },
      onChange: (listener: () => void) => {
        state.listener = listener;
      },
      setReadOnly: (readOnly: boolean) => {
        state.readOnly = readOnly;
      },
      setAriaLabel: () => undefined,
      focus: () => undefined,
      goToError: (line: number, column: number) => {
        state.errors.push([line, column]);
      },
      clearError: () => undefined,
    };
  },
}));

const { mountSqlExerciseScreen, gradeNotice, deadlineNotice } =
  await import('./sql-exercise-screen');
type Api = Parameters<typeof mountSqlExerciseScreen>[1];

const SHA = 'a'.repeat(40);
const OTHER = 'b'.repeat(40);

const view: SqlGitAttemptView = {
  attempt_id: 'a1',
  challenge_id: 'c1',
  title: 'Employees',
  statement: 'Join them',
  kind: 'QUERY',
  schema: 'CREATE TABLE t (a INT)',
  visible_dataset: { id: 'visible', seed: 'INSERT INTO t VALUES (1)' },
  visible_tables: [
    {
      name: 'department',
      columns: [{ name: 'id', type: 'INT', primary_key: true, nullable: false, references: null }],
      rows: [[1]],
      row_count: 1,
      truncated: false,
    },
    {
      name: 'employee',
      columns: [
        { name: 'id', type: 'INT', primary_key: true, nullable: false, references: null },
        {
          name: 'department_id',
          type: 'INT',
          primary_key: false,
          nullable: true,
          references: { table: 'department', column: 'id' },
        },
      ],
      rows: [[1, 1]],
      row_count: 1,
      truncated: false,
    },
  ],
  starter: '-- starter',
  answer_path: 'solution.sql',
  answer_source: 'GIT',
  status: 'IN_PROGRESS',
  deadline: null,
  submitted_at: null,
  limits: { max_script_chars: 10000, max_run_rows: 200, run_timeout_ms: 3000, runs_per_minute: 30 },
};

const rows: SqlRun = {
  status: 'OK',
  columns: ['x'],
  rows: [[null], [2]],
  row_count: 2,
  truncated: false,
  duration_ms: 3,
};

const local: SqlTrialResult = { source: 'local', run: rows };

class Failure extends Error {
  constructor(
    readonly status: number,
    readonly retryAfterSeconds?: number,
  ) {
    super(`HTTP ${String(status)}`);
  }
}

interface Deferred<T> {
  readonly promise: Promise<T>;
  readonly resolve: (value: T) => void;
  readonly reject: (reason: unknown) => void;
}
function deferred<T>(): Deferred<T> {
  let resolve: (value: T) => void = () => undefined;
  let reject: (reason: unknown) => void = () => undefined;
  const promise = new Promise<T>((done, fail) => {
    resolve = done;
    reject = fail;
  });
  return { promise, resolve, reject };
}

const readyEnvironment = {
  status: vi.fn(() => Promise.resolve({ kind: 'ready' } as const)),
  prepare: vi.fn(() => Promise.resolve({ kind: 'ready' } as const)),
  cancel: vi.fn(() => Promise.resolve({ kind: 'ready' } as const)),
};

function makeApi(overrides: Partial<Api> = {}) {
  const api = {
    environment: readyEnvironment,
    view: vi.fn(() => Promise.resolve(view)),
    run: vi.fn(() => Promise.resolve(local)),
    verify: vi.fn(() => Promise.resolve({ source: 'server', run: rows } as const)),
    cancel: vi.fn(() => Promise.resolve()),
    open: vi.fn(() => Promise.resolve('')),
    edit: vi.fn(() => Promise.resolve()),
    save: vi.fn(() => Promise.resolve({ kind: 'saved', commitSha: SHA } as const)),
    submit: vi.fn(() =>
      Promise.resolve({ kind: 'submitted', commitSha: SHA, alreadyFrozen: false } as const),
    ),
    resolveConflict: vi.fn(() =>
      Promise.resolve({ text: 'remote', saved: { kind: 'saved', commitSha: SHA } as const }),
    ),
    ...overrides,
  };
  return api satisfies Api;
}

let host: HTMLElement;
const flush = async (): Promise<void> => {
  for (let i = 0; i < 6; i += 1) await Promise.resolve();
};
const button = (label: string): HTMLButtonElement => {
  const found = [...host.querySelectorAll('button')].find((b) => b.textContent.includes(label));
  if (found === undefined) throw new Error(`no button "${label}"`);
  return found;
};
const click = async (label: string): Promise<void> => {
  button(label).click();
  await flush();
};
const statusText = (): string =>
  [...host.querySelectorAll('[role="status"], #sql-unsaved')].map((n) => n.textContent).join(' | ');
// Entregar abre una confirmación: la entrega ocurre recién con el segundo paso.
const deliver = async (): Promise<void> => {
  await click('Entregar');
  const yes = [...host.querySelectorAll('button')].find((b) =>
    /Confirmar entrega|Guardar y entregar/.test(b.textContent),
  );
  if (yes === undefined) throw new Error('no confirmation');
  yes.click();
  await flush();
};
const type = (text: string): void => {
  const editor = editors.at(-1);
  if (editor === undefined) throw new Error('no editor');
  editor.value = text;
  editor.listener();
};
const select = (text: string): void => {
  const editor = editors.at(-1);
  if (editor === undefined) throw new Error('no editor');
  editor.selection = text;
};

beforeEach(() => {
  editors.length = 0;
  host = document.createElement('main');
  document.body.replaceChildren(host);
});
afterEach(() => {
  vi.useRealTimers();
  setLocale('es');
});

describe('SQL exercise screen', () => {
  it('mounts with the statement, the tables, the relations and the deadline rule', async () => {
    await mountSqlExerciseScreen(host, makeApi(), '');

    expect(host.textContent).toContain('Employees');
    expect(host.textContent).toContain('department');
    expect(host.textContent).toContain('employee');
    expect(host.textContent).toContain('employee.department_id → department.id');
    expect(host.querySelector('svg[role="img"]')).not.toBeNull();
    expect(host.textContent).toContain(deadlineNotice());
    expect(editors.at(-1)?.value).toBe('-- starter');
  });

  it('shows the note about the language of the editor only while the editor is on screen', async () => {
    const box = document.createElement('span');
    box.id = 'language-info-box';
    box.hidden = true;
    document.body.append(box);

    const handle = await mountSqlExerciseScreen(host, makeApi(), '');
    expect(box.hidden).toBe(false);
    handle.dispose();
    expect(box.hidden).toBe(true);
  });

  it('keeps the note hidden when the exercise cannot be opened', async () => {
    const box = document.createElement('span');
    box.id = 'language-info-box';
    box.hidden = true;
    document.body.append(box);

    await mountSqlExerciseScreen(
      host,
      makeApi({ view: vi.fn(() => Promise.reject(new Failure(503, 5))) }),
      '',
    );
    expect(box.hidden).toBe(true);
  });

  it('opens with the saved text when the file already has some', async () => {
    await mountSqlExerciseScreen(
      host,
      makeApi({ open: vi.fn(() => Promise.resolve('SELECT 9')) }),
      '',
    );
    expect(editors.at(-1)?.value).toBe('SELECT 9');
  });

  it('says so when the exercise cannot be opened', async () => {
    const api = makeApi({ view: vi.fn(() => Promise.reject(new Failure(503, 5))) });
    await mountSqlExerciseScreen(host, api, '');
    expect(host.textContent).toContain('no se perdió');
    expect(button('Reintentar')).toBeDefined();
  });

  it('runs the text of the editor and shows NULL and the order of the rows', async () => {
    const api = makeApi();
    await mountSqlExerciseScreen(host, api, '');
    type('SELECT x');

    await click('Probar');

    expect(api.run).toHaveBeenCalledWith('', 'SELECT x');
    const cells = [...host.querySelectorAll('.sql-result td')].map((c) => c.textContent);
    expect(cells).toEqual(['NULL', '2']);
    expect(statusText()).toContain('prueba local');
    expect(statusText()).toContain('no es la nota oficial');
  });

  it('runs only the selected text when there is a selection', async () => {
    const api = makeApi();
    await mountSqlExerciseScreen(host, api, '');
    type('SELECT 1; SELECT 2;');
    select('SELECT 2');

    await click('Probar');

    expect(api.run).toHaveBeenCalledWith('', 'SELECT 2');
  });

  it('runs the whole file when nothing is selected', async () => {
    const api = makeApi();
    await mountSqlExerciseScreen(host, api, '');
    type('SELECT 1; SELECT 2;');
    select('');

    await click('Probar');

    expect(api.run).toHaveBeenCalledWith('', 'SELECT 1; SELECT 2;');
  });

  it('verifies the whole file on the server even when part of it is selected', async () => {
    const api = makeApi({ view: vi.fn(() => Promise.resolve({ ...view, kind: 'DML' as const })) });
    await mountSqlExerciseScreen(host, api, '');
    type('INSERT INTO t VALUES (1); SELECT * FROM t;');
    select('SELECT * FROM t');

    await click('Verificar en el servidor');

    expect(api.verify).toHaveBeenCalledWith('', 'INSERT INTO t VALUES (1); SELECT * FROM t;');
  });

  it('Ctrl+Enter also runs the selection, not the whole file', async () => {
    const api = makeApi();
    await mountSqlExerciseScreen(host, api, '');
    type('SELECT 1; SELECT 2;');
    select('SELECT 1');

    host.dispatchEvent(
      new KeyboardEvent('keydown', {
        key: 'Enter',
        ctrlKey: true,
        bubbles: true,
        cancelable: true,
      }),
    );
    await flush();

    expect(api.run).toHaveBeenCalledWith('', 'SELECT 1');
  });

  it('a failed Stop does not leave the screen busy once the original run ends (review of #88)', async () => {
    const trial = deferred<SqlTrialResult>();
    const api = makeApi({
      run: vi.fn(() => trial.promise),
      cancel: vi.fn(() => Promise.reject(new Failure(503))),
    });
    await mountSqlExerciseScreen(host, api, '');

    await click('Probar');
    expect(button('Probar').disabled).toBe(true);
    await click('Detener');
    expect(statusText()).toContain('No se pudo confirmar la cancelación');
    expect(button('Probar').disabled).toBe(true);

    trial.resolve(local);
    await flush();

    expect(button('Probar').disabled).toBe(false);
    expect(button('Entregar').disabled).toBe(false);
    expect(editors.at(-1)?.readOnly).toBe(false);
  });

  it('does not start another trial until the Stop is confirmed', async () => {
    const stop = deferred<undefined>();
    const api = makeApi({
      run: vi.fn(() => new Promise<SqlTrialResult>(() => undefined)),
      cancel: vi.fn(() => stop.promise),
    });
    await mountSqlExerciseScreen(host, api, '');
    await click('Probar');
    await click('Detener');

    expect(button('Probar').disabled).toBe(true);
    stop.resolve(undefined);
    await flush();

    expect(button('Probar').disabled).toBe(false);
    expect(statusText()).toContain('Prueba detenida');
  });

  it.each([
    [429, 12, 'demasiadas pruebas'],
    [503, 5, 'no se perdió'],
    [0, undefined, 'No hay conexión'],
  ])('shows what to do on a %s and keeps the text in the editor', async (status, retry, text) => {
    const api = makeApi({ run: vi.fn(() => Promise.reject(new Failure(status, retry))) });
    await mountSqlExerciseScreen(host, api, '');
    type('SELECT keep');

    await click('Probar');

    expect(statusText()).toContain(text);
    expect(editors.at(-1)?.value).toBe('SELECT keep');
    expect(button('Probar').disabled).toBe(false);
  });

  it('a 409 on a trial closes the attempt', async () => {
    const api = makeApi({ run: vi.fn(() => Promise.reject(new Failure(409))) });
    await mountSqlExerciseScreen(host, api, '');

    await click('Probar');

    expect(statusText()).toContain('ya no acepta cambios');
    expect(button('Guardar').disabled).toBe(true);
    expect(editors.at(-1)?.readOnly).toBe(true);
  });

  it('saves: flushes the draft first, then commits and pushes, and clears the unsaved mark', async () => {
    const api = makeApi();
    const handle = await mountSqlExerciseScreen(host, api, '');
    type('SELECT 1');
    expect(handle.hasUnsavedChanges()).toBe(true);
    expect(statusText()).toContain('Cambios sin guardar');

    await click('Guardar');

    expect(api.edit).toHaveBeenCalledWith('SELECT 1');
    expect(api.save).toHaveBeenCalledTimes(1);
    expect(handle.hasUnsavedChanges()).toBe(false);
    expect(host.textContent).toContain(`Guardado · commit ${SHA.slice(0, 7)}`);
  });

  it('on a conflict it overwrites nothing and lets the student choose', async () => {
    const api = makeApi({ save: vi.fn(() => Promise.resolve({ kind: 'conflict' } as const)) });
    const handle = await mountSqlExerciseScreen(host, api, '');
    type('SELECT mine');
    await click('Guardar');

    expect(host.textContent).toContain('elegí cómo seguir');
    expect(api.resolveConflict).not.toHaveBeenCalled();
    expect(handle.hasUnsavedChanges()).toBe(true);

    await click('Usar la del servidor');

    expect(api.resolveConflict).toHaveBeenCalledWith('take-remote');
    expect(editors.at(-1)?.value).toBe('remote');
    expect(handle.hasUnsavedChanges()).toBe(false);
  });

  it('keep-mine resolves in the other direction without touching the editor', async () => {
    const api = makeApi({
      save: vi.fn(() => Promise.resolve({ kind: 'conflict' } as const)),
      resolveConflict: vi.fn(() =>
        Promise.resolve({ text: 'mine', saved: { kind: 'saved', commitSha: OTHER } as const }),
      ),
    });
    await mountSqlExerciseScreen(host, api, '');
    type('mine');
    await click('Guardar');

    await click('Mantener la mía');

    expect(api.resolveConflict).toHaveBeenCalledWith('keep-mine');
    expect(editors.at(-1)?.value).toBe('mine');
  });

  it('delivers: shows the pinned commit and where to see the grade, and closes the screen', async () => {
    const api = makeApi();
    await mountSqlExerciseScreen(host, api, '');
    type('SELECT 1');

    await deliver();

    expect(api.submit).toHaveBeenCalledTimes(1);
    expect(host.textContent).toContain(`Commit fijado para la corrección: ${SHA.slice(0, 7)}`);
    expect(host.textContent).toContain(gradeNotice());
    expect(button('Guardar').disabled).toBe(true);
    expect(button('Entregar').disabled).toBe(true);
    expect(editors.at(-1)?.readOnly).toBe(true);
  });

  it('reports a delivery whose pinned commit is not the saved one', async () => {
    const api = makeApi({
      submit: vi.fn(() =>
        Promise.resolve({
          kind: 'submitted-other-commit',
          commitSha: OTHER,
          savedSha: SHA,
        } as const),
      ),
    });
    await mountSqlExerciseScreen(host, api, '');

    await deliver();

    expect(statusText()).toContain(OTHER.slice(0, 7));
    expect(statusText()).toContain(SHA.slice(0, 7));
  });

  it('keeps everything and allows another try when the delivery did not freeze', async () => {
    const api = makeApi({ submit: vi.fn(() => Promise.resolve({ kind: 'failed' } as const)) });
    await mountSqlExerciseScreen(host, api, '');
    type('SELECT 1');

    await deliver();

    expect(statusText()).toContain('sigue intacta');
    expect(button('Entregar').disabled).toBe(false);
    expect(editors.at(-1)?.value).toBe('SELECT 1');
  });

  it('does not deliver when the save before it did not go through', async () => {
    const api = makeApi({
      submit: vi.fn(() => Promise.resolve({ kind: 'not-saved', reason: 'unreachable' } as const)),
    });
    await mountSqlExerciseScreen(host, api, '');

    await deliver();

    expect(statusText()).toContain('No se entregó nada');
    expect(button('Entregar').disabled).toBe(false);
  });

  it('opens an already closed attempt read-only', async () => {
    const closed = { ...view, status: 'SUBMITTED' as const };
    await mountSqlExerciseScreen(host, makeApi({ view: vi.fn(() => Promise.resolve(closed)) }), '');

    expect(button('Guardar').disabled).toBe(true);
    expect(button('Probar').disabled).toBe(true);
    expect(button('Entregar').disabled).toBe(true);
    expect(editors.at(-1)?.readOnly).toBe(true);
  });

  it('closes when the deadline passes', async () => {
    const soon = { ...view, deadline: new Date(Date.now() + 60_000).toISOString() };
    await mountSqlExerciseScreen(host, makeApi({ view: vi.fn(() => Promise.resolve(soon)) }), '');
    expect(button('Guardar').disabled).toBe(false);

    vi.useFakeTimers();
    vi.setSystemTime(Date.now() + 120_000);
    type('SELECT 1');
    await flush();

    expect(button('Guardar').disabled).toBe(true);
  });

  it('restores the starter only in the editor, after a second tap, and does not save', async () => {
    const api = makeApi();
    await mountSqlExerciseScreen(host, api, '');
    type('SELECT mine');

    await click('Restaurar starter');
    expect(editors.at(-1)?.value).toBe('SELECT mine');
    await click('Confirmar');

    expect(editors.at(-1)?.value).toBe('-- starter');
    expect(api.save).not.toHaveBeenCalled();
    expect(statusText()).toContain('no cambia hasta que guardes');
  });

  it('writes the draft to the working tree shortly after typing', async () => {
    vi.useFakeTimers();
    const api = makeApi();
    await mountSqlExerciseScreen(host, api, '');
    type('SELECT draft');

    await vi.advanceTimersByTimeAsync(800);

    expect(api.edit).toHaveBeenCalledWith('SELECT draft');
  });

  // Regresión del review de #93: lo que se escribe mientras se guarda no se da por guardado.
  it('keeps showing unsaved changes when the student typed while the save was pending', async () => {
    const pending = deferred<{ kind: 'saved'; commitSha: string }>();
    const api = makeApi({ save: vi.fn(() => pending.promise) });
    const handle = await mountSqlExerciseScreen(host, api, '');
    type('SELECT 1');
    button('Guardar').click();
    await flush();

    type('SELECT 2');
    pending.resolve({ kind: 'saved', commitSha: SHA });
    await flush();

    expect(handle.hasUnsavedChanges()).toBe(true);
    expect(statusText()).toContain('Cambios sin guardar');
    expect(statusText()).not.toContain('Todo lo escrito está guardado');
  });

  it('disables the conflict choices once the attempt is closed', async () => {
    const api = makeApi({
      save: vi.fn(() => Promise.resolve({ kind: 'conflict' } as const)),
      run: vi.fn(() => Promise.reject(new Failure(409))),
    });
    await mountSqlExerciseScreen(host, api, '');
    type('SELECT mine');
    await click('Guardar');
    expect(button('Usar la del servidor').disabled).toBe(false);

    await click('Probar');

    expect(button('Usar la del servidor').disabled).toBe(true);
    expect(button('Mantener la mía').disabled).toBe(true);
    button('Usar la del servidor').click();
    await flush();
    expect(api.resolveConflict).not.toHaveBeenCalled();
  });

  it('has no server verification for a query: the local trial is the only way to try it', async () => {
    await mountSqlExerciseScreen(host, makeApi(), '');
    expect(host.textContent).not.toContain('Verificar en el servidor');
  });

  it('verifies on the server only when asked, and labels where the result came from', async () => {
    const api = makeApi({ view: vi.fn(() => Promise.resolve({ ...view, kind: 'DML' as const })) });
    await mountSqlExerciseScreen(host, api, '');
    type('SELECT x');

    await click('Verificar en el servidor');

    expect(api.verify).toHaveBeenCalledWith('', 'SELECT x');
    expect(api.run).not.toHaveBeenCalled();
    expect(statusText()).toContain('del servidor');
  });

  it.each([
    ['docker-missing', 'Docker no está disponible'],
    ['image-missing', 'Falta la imagen SQL local'],
    ['engine-mismatch', 'no es la versión del motor'],
    ['unsupported-kind', 'solo existe para consultas'],
  ] as const)(
    'when the local trial is unavailable (%s) it says so, with no silent fallback',
    async (reason, text) => {
      const api = makeApi({
        run: vi.fn(() => Promise.resolve({ source: 'local', unavailable: reason } as const)),
      });
      await mountSqlExerciseScreen(host, api, '');
      type('SELECT x');

      await click('Probar');

      expect(statusText()).toContain(text);
      // Solo el aviso de «sin prueba local» (DML) manda al servidor; en una consulta no existe ese botón.
      if (reason === 'unsupported-kind') expect(statusText()).toContain('Verificar en el servidor');
      else expect(statusText()).not.toContain('Verificar en el servidor');
      expect(api.verify).not.toHaveBeenCalled();
      expect(button('Probar').disabled).toBe(false);
    },
  );

  it('shows the Docker inspect error detail instead of hiding it', async () => {
    const api = makeApi({
      run: vi.fn(() =>
        Promise.resolve({
          source: 'local',
          unavailable: 'docker-error',
          detail: 'permission denied while connecting to Docker',
        } as const),
      ),
    });
    await mountSqlExerciseScreen(host, api, '');
    type('SELECT 1');

    await click('Probar');

    expect(statusText()).toContain('permission denied while connecting to Docker');
  });

  it('asks for confirmation before delivering and says what will be graded', async () => {
    const api = makeApi();
    await mountSqlExerciseScreen(host, api, '');
    await click('Guardar');

    await click('Entregar');

    expect(api.submit).not.toHaveBeenCalled();
    expect(host.textContent).toContain('Confirmar la entrega');
    expect(host.textContent).toContain(deadlineNotice());
    expect(host.textContent).toContain(`Guardado hasta el commit ${SHA.slice(0, 7)}`);
  });

  it('cancelling the confirmation delivers nothing and returns the focus to Entregar', async () => {
    const api = makeApi();
    await mountSqlExerciseScreen(host, api, '');
    await click('Entregar');

    await click('Cancelar');

    expect(api.submit).not.toHaveBeenCalled();
    expect(document.activeElement).toBe(button('Entregar'));
  });

  it('offers to save and deliver when there are unsaved changes', async () => {
    const api = makeApi();
    await mountSqlExerciseScreen(host, api, '');
    type('SELECT 1');

    await click('Entregar');

    expect(host.textContent).toContain('Hay cambios sin guardar');
    expect(button('Guardar y entregar')).toBeDefined();
    button('Guardar y entregar').click();
    await flush();
    expect(api.submit).toHaveBeenCalledTimes(1);
  });

  it('has a single live region, as the quality bar requires', async () => {
    await mountSqlExerciseScreen(host, makeApi(), '');
    expect(host.querySelectorAll('[role="status"], [aria-live]')).toHaveLength(1);
  });
});

describe('SQL exercise screen: work bench', () => {
  const press = (target: Element, init: KeyboardEventInit): KeyboardEvent => {
    const event = new KeyboardEvent('keydown', { bubbles: true, cancelable: true, ...init });
    target.dispatchEvent(event);
    return event;
  };

  it('runs the local trial with Ctrl+Enter and saves with Ctrl+S, also from inside the editor', async () => {
    const api = makeApi();
    await mountSqlExerciseScreen(host, api, '');
    const inEditor = host.querySelector('.sql-editor') as Element;

    const run = press(inEditor, { key: 'Enter', ctrlKey: true });
    await flush();
    const save = press(inEditor, { key: 's', metaKey: true });
    await flush();

    expect(run.defaultPrevented).toBe(true);
    expect(api.run).toHaveBeenCalledTimes(1);
    expect(save.defaultPrevented).toBe(true);
    expect(api.save).toHaveBeenCalledTimes(1);
  });

  it('ignores the shortcut with another modifier and while the attempt is closed', async () => {
    const api = makeApi({
      view: vi.fn(() => Promise.resolve({ ...view, status: 'SUBMITTED' as const })),
    });
    await mountSqlExerciseScreen(host, api, '');
    const inEditor = host.querySelector('.sql-editor') as Element;

    press(inEditor, { key: 'Enter', ctrlKey: true });
    press(inEditor, { key: 's', ctrlKey: true, shiftKey: true });
    await flush();

    expect(api.run).not.toHaveBeenCalled();
    expect(api.save).not.toHaveBeenCalled();
  });

  it('declares the shortcuts for assistive technology and in the tooltips', async () => {
    await mountSqlExerciseScreen(host, makeApi(), '');
    expect(button('Probar').getAttribute('aria-keyshortcuts')).toBe('Control+Enter Meta+Enter');
    expect(button('Probar').title).toContain('Ctrl/Cmd+Enter');
    expect(button('Guardar').getAttribute('aria-keyshortcuts')).toBe('Control+S Meta+S');
  });

  it('is honest about DML: no local trial, the server one is the main action', async () => {
    const api = makeApi({ view: vi.fn(() => Promise.resolve({ ...view, kind: 'DML' as const })) });
    await mountSqlExerciseScreen(host, api, '');

    expect(button('Probar').disabled).toBe(true);
    expect(button('Verificar en el servidor').className).toContain('btn--primary');
    expect(host.textContent).toContain('La prueba local solo existe para consultas');

    press(host.querySelector('.sql-editor') as Element, { key: 'Enter', ctrlKey: true });
    await flush();
    expect(api.run).not.toHaveBeenCalled();
    expect(api.verify).toHaveBeenCalledTimes(1);
  });

  it('keeps the local trial as the main action for a query', async () => {
    await mountSqlExerciseScreen(host, makeApi(), '');
    expect(button('Probar').className).toContain('btn--primary');
    expect((host.querySelector('.sql-local-note') as HTMLElement).hidden).toBe(true);
  });

  it('puts the error in the editor when the student asks for the line', async () => {
    const failure: SqlTrialResult = {
      source: 'local',
      run: {
        status: 'ERROR',
        duration_ms: 1,
        error: {
          kind: 'SCRIPT_ERROR',
          code: 'SYNTAX_ERROR',
          message: 'bad',
          params: {},
          position: { line: 3, column: 8 },
        },
      },
    };
    await mountSqlExerciseScreen(host, makeApi({ run: vi.fn(() => Promise.resolve(failure)) }), '');
    await click('Probar');

    await click('Ir a la línea');

    expect(editors.at(-1)?.errors).toEqual([[3, 8]]);
  });

  it('shows both texts side by side on a conflict, and the way to choose', async () => {
    const api = makeApi({
      save: vi.fn(() => Promise.resolve({ kind: 'conflict', remoteText: 'REMOTE TEXT' } as const)),
    });
    await mountSqlExerciseScreen(host, api, '');
    type('MY TEXT');
    await click('Guardar');

    const sides = [...host.querySelectorAll('.sql-conflict-side')];
    expect(sides).toHaveLength(2);
    expect(sides[0]?.textContent).toContain('MY TEXT');
    expect(sides[1]?.textContent).toContain('REMOTE TEXT');
    expect(host.querySelector('#sql-unsaved')?.textContent).toBe('Conflicto');
    expect(button('Mantener la mía')).toBeDefined();
  });

  it('says the server text cannot be shown yet when the conflict does not carry it', async () => {
    const api = makeApi({ save: vi.fn(() => Promise.resolve({ kind: 'conflict' } as const)) });
    await mountSqlExerciseScreen(host, api, '');
    await click('Guardar');

    expect(host.querySelector('.sql-conflict')?.textContent).toContain(
      'Todavía no se puede mostrar el texto de tu repositorio',
    );
  });

  it('has one save indicator that goes through saved, unsaved, saving and saved again', async () => {
    const save = deferred<{ kind: 'saved'; commitSha: string }>();
    const api = makeApi({ save: vi.fn(() => save.promise) });
    await mountSqlExerciseScreen(host, api, '');
    const indicator = (): string => host.querySelector('#sql-unsaved')?.textContent ?? '';
    expect(host.querySelectorAll('#sql-unsaved')).toHaveLength(1);
    expect(indicator()).toBe('Guardado');

    type('SELECT 2');
    expect(indicator()).toBe('Cambios sin guardar');
    button('Guardar').click();
    await flush();
    expect(indicator()).toBe('Guardando…');
    save.resolve({ kind: 'saved', commitSha: SHA });
    await flush();
    expect(indicator()).toBe(`Guardado · commit ${SHA.slice(0, 7)}`);
  });

  it('opens a closed attempt read-only with a band that says where the grade is', async () => {
    const api = makeApi({
      view: vi.fn(() => Promise.resolve({ ...view, status: 'SUBMITTED' as const })),
    });
    await mountSqlExerciseScreen(host, api, '');

    const band = host.querySelector('.sql-closed') as HTMLElement;
    expect(band.hidden).toBe(false);
    expect(band.textContent).toContain('solo lectura');
    expect(band.textContent).toContain(gradeNotice());
    expect(host.querySelector('#sql-unsaved')?.textContent).toBe('Intento cerrado');
    expect(editors.at(-1)?.readOnly).toBe(true);
  });

  it('moves the focus to the closed band after delivering', async () => {
    document.body.append(host);
    await mountSqlExerciseScreen(host, makeApi(), '');
    await click('Guardar');

    await deliver();
    await flush();

    expect(document.activeElement).toBe(host.querySelector('.sql-closed'));
  });

  it('Escape closes the delivery confirmation without delivering and gives the focus back', async () => {
    const api = makeApi();
    document.body.append(host);
    await mountSqlExerciseScreen(host, api, '');
    await click('Entregar');

    host
      .querySelector('.sql-confirm')
      ?.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));

    expect(api.submit).not.toHaveBeenCalled();
    expect((host.querySelector('.sql-confirm') as HTMLElement).hidden).toBe(true);
    expect(document.activeElement).toBe(button('Entregar'));
  });

  it('offers Retry when the exercise cannot be opened, and opens it when it works', async () => {
    const opening = vi.fn().mockRejectedValueOnce(new Failure(503, 5)).mockResolvedValue(view);
    const handle = await mountSqlExerciseScreen(host, makeApi({ view: opening }), '');
    expect(host.textContent).toContain('No se pudo abrir el ejercicio SQL');

    await click('Reintentar');

    expect(host.textContent).toContain('Employees');
    expect(handle.hasUnsavedChanges()).toBe(false);
    type('SELECT 3');
    expect(handle.hasUnsavedChanges()).toBe(true);
  });

  it('keeps the text and says the session is not authorised when the token expired (401)', async () => {
    const api = makeApi({ run: vi.fn(() => Promise.reject(new Failure(401))) });
    await mountSqlExerciseScreen(host, api, '');
    type('SELECT keep');

    await click('Probar');

    expect(host.textContent).toContain('no está autorizada');
    expect(editors.at(-1)?.value).toBe('SELECT keep');
    expect(button('Probar').disabled).toBe(false);
  });

  it('offers server verification when the image cannot be prepared in this build', async () => {
    const environment = {
      ...readyEnvironment,
      status: vi.fn(() =>
        Promise.resolve({
          kind: 'image-missing',
          canPrepare: false,
          source: 'not published',
        } as const),
      ),
    };
    const api = makeApi({ environment });
    await mountSqlExerciseScreen(host, api, '');
    await flush();

    expect(host.querySelector('.sql-env')?.textContent).toContain('no está incluida');
    expect(host.querySelector('.sql-env')?.textContent).not.toContain('Preparar entorno SQL');
    await click('Verificar en el servidor');

    expect(api.verify).toHaveBeenCalled();
    expect(api.run).not.toHaveBeenCalled();
  });

  it('shows the environment bar and measures it again after a trial that could not run', async () => {
    const environment = {
      ...readyEnvironment,
      status: vi.fn(() => Promise.resolve({ kind: 'docker-missing' } as const)),
    };
    const api = makeApi({
      environment,
      run: vi.fn(() =>
        Promise.resolve({ source: 'local', unavailable: 'docker-missing' } as const),
      ),
    });
    await mountSqlExerciseScreen(host, api, '');
    await flush();
    expect(host.querySelector('.sql-env')?.textContent).toContain('Docker no está disponible');
    const before = environment.status.mock.calls.length;

    await click('Probar');

    expect(environment.status.mock.calls.length).toBeGreaterThan(before);
    expect(host.querySelector('.sql-result .sql-card')?.textContent).toContain(
      'Docker no está disponible',
    );
  });

  it('shows the deadline in the top bar and turns it to "soon" in the last minutes', async () => {
    const soon = new Date(Date.now() + 5 * 60_000).toISOString();
    const api = makeApi({ view: vi.fn(() => Promise.resolve({ ...view, deadline: soon })) });
    await mountSqlExerciseScreen(host, api, '');

    const countdown = host.querySelector('.sql-deadline') as HTMLElement;
    expect(countdown.textContent).toMatch(/Quedan \d+ min/);
    expect(countdown.dataset['state']).toBe('soon');
    expect(host.querySelector('.sql-kind')?.textContent).toBe('QUERY');
  });
});

describe('changing the language with the screen open', () => {
  it('rewrites the labels and keeps the text of the editor and the unsaved state', async () => {
    const api = makeApi();
    await mountSqlExerciseScreen(host, api, 'a1');
    type('SELECT 1');
    expect(statusText()).toContain('Cambios sin guardar');

    setLocale('en');

    expect(button('Save')).toBeDefined();
    expect(host.textContent).not.toContain('Verify on the server');
    expect(statusText()).toContain('Unsaved changes');
    expect(host.textContent).not.toContain('Guardar');
    expect(editors.at(-1)?.value).toBe('SELECT 1');
    expect(api.save).not.toHaveBeenCalled();
  });

  it('keeps the tab that was open and writes the material in the new language', async () => {
    await mountSqlExerciseScreen(host, makeApi(), 'a1');
    const tabs = (): HTMLButtonElement[] => [
      ...host.querySelectorAll<HTMLButtonElement>('[role="tab"]'),
    ];
    tabs()[2]?.click();

    setLocale('pt');

    expect(tabs().map((tab) => tab.textContent)).toEqual([
      'Enunciado',
      'Tabelas',
      'Relações',
      'Esquema',
    ]);
    expect(tabs()[2]?.getAttribute('aria-selected')).toBe('true');
  });

  it('writes an open delivery confirmation again, with the same decision pending', async () => {
    await mountSqlExerciseScreen(host, makeApi(), 'a1');
    type('SELECT 2');
    await click('Entregar');
    expect(host.textContent).toContain('Guardar y entregar');

    setLocale('en');

    expect(host.textContent).toContain('Save and submit');
    expect(host.textContent).toContain('There are unsaved changes');
    expect(host.textContent).not.toContain('Guardar y entregar');
  });

  it('writes the last result again in the new language', async () => {
    await mountSqlExerciseScreen(host, makeApi(), 'a1');
    await click('Probar (local)');
    expect(statusText()).toContain('2 filas · 3 ms · prueba local');

    setLocale('en');

    expect(statusText()).toContain('2 rows · 3 ms · local test');
  });

  it('stops following the language once the screen is disposed', async () => {
    const handle = await mountSqlExerciseScreen(host, makeApi(), 'a1');
    handle.dispose();

    setLocale('en');

    expect(host.textContent).toContain('Guardar');
  });
});
