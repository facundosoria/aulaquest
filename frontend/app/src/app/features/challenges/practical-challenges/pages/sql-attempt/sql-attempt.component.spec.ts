import { Component, input, model, output } from '@angular/core';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { AuthService } from '../../../../../core/auth/auth.service';
import { authInterceptor } from '../../../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../../../core/interceptors/case-converter.interceptor';
import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { ToastService } from '../../../../../core/services/toast.service';
import { elementOf, textOf } from '../../../../../testing/dom.testing';
import { SqlAttemptViewWire } from '../../data-access/sql-attempt.models';
import { MonacoEditorComponent } from '../../ui/monaco/monaco-editor.component';

import { SQL_AUTOSAVE_DELAY_MS, SqlAttemptComponent } from './sql-attempt.component';

const ATTEMPT = 'sql-1';
const BASE = `/api/practical-challenge/attempts/${ATTEMPT}`;

/** Monaco does not run in the test DOM: this stands in with the same inputs and outputs. */
@Component({ selector: 'app-monaco-editor', template: '' })
class EditorStub {
  readonly value = model('');
  readonly language = input('plaintext');
  readonly readOnly = input(false);
  readonly ariaLabel = input('');
  readonly autoHeight = input<unknown>(null);
  readonly errorMarker = input<unknown>(null);
  readonly escapeLeaves = input(false);
  readonly runOnCtrlEnter = input(false);
  readonly escapePressed = output<void>();
  readonly runShortcut = output<void>();
  readonly historyChange = output<{ canUndo: boolean; canRedo: boolean }>();
  readonly undo = vi.fn();
  readonly redo = vi.fn();
}

const view = (overrides: Partial<SqlAttemptViewWire> = {}): SqlAttemptViewWire => ({
  attempt_id: ATTEMPT,
  challenge_id: 'c-1',
  title: 'Empleados',
  statement: 'Devolvé los empleados',
  kind: 'QUERY',
  schema: 'CREATE TABLE employee (id INT);',
  visible_dataset: { id: 'visible', seed: 'INSERT INTO employee VALUES (1);' },
  starter: '-- Escribí tu consulta\nSELECT\n',
  visible_tables: [
    {
      name: 'employee',
      columns: [
        { name: 'id', type: 'INT', primary_key: true, nullable: false, references: null },
        {
          name: 'name',
          type: 'NVARCHAR(60)',
          primary_key: false,
          nullable: false,
          references: null,
        },
      ],
      rows: [[1, 'Ana']],
      row_count: 1,
      truncated: false,
    },
  ],
  sql: 'SELECT 1',
  revision: 1,
  saved_at: '2026-10-22T10:00:00Z',
  status: 'IN_PROGRESS',
  deadline: null,
  submitted_at: null,
  limits: { max_script_chars: 40, max_run_rows: 200, run_timeout_ms: 3000, runs_per_minute: 30 },
  ...overrides,
});

const problem = (slug: string, status: number, extra: Record<string, unknown> = {}): object => ({
  type: `https://tpi.utn.frc/errors/${slug}`,
  status,
  title: slug,
  ...extra,
});

const graded = {
  attempt_id: ATTEMPT,
  status: 'GRADED',
  quality: 33.33,
  submitted_at: '2026-10-22T14:03:10Z',
  items: [
    {
      item_id: 'visible',
      correct: false,
      feedback: {
        verdict: 'DIFFERS',
        message: 'the number of rows differs',
        expected: { columns: ['e'], rows: [['Carla']], total_rows: 1, truncated: false },
        actual: {
          columns: ['e'],
          rows: [['Carla'], ['Diego']],
          total_rows: 2,
          truncated: false,
        },
      },
    },
    { item_id: 'hidden-1', correct: false, feedback: { verdict: 'DIFFERS' } },
    { item_id: 'hidden-2', correct: true, feedback: { verdict: 'MATCH' } },
  ],
};

describe('SqlAttemptComponent', () => {
  let fixture: ComponentFixture<SqlAttemptComponent>;
  let http: HttpTestingController;
  const toast = { error: vi.fn(), success: vi.fn(), warning: vi.fn() };

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [SqlAttemptComponent],
      providers: [
        provideHttpClient(withInterceptors([authInterceptor, caseConverterInterceptor])),
        provideHttpClientTesting(),
        provideSpanishI18n(),
        { provide: AuthService, useValue: { clearLocalSession: vi.fn() } },
        { provide: ToastService, useValue: toast },
      ],
    });
    TestBed.overrideComponent(SqlAttemptComponent, {
      remove: { imports: [MonacoEditorComponent] },
      add: { imports: [EditorStub] },
    });
    http = TestBed.inject(HttpTestingController);
    toast.error.mockClear();
    toast.success.mockClear();
    toast.warning.mockClear();
    fixture = TestBed.createComponent(SqlAttemptComponent);
    fixture.componentRef.setInput('attemptId', ATTEMPT);
  });

  afterEach(() => {
    fixture.destroy();
    vi.useRealTimers();
    http.verify();
  });

  const settle = async (): Promise<void> => {
    for (let round = 0; round < 4; round++) {
      fixture.detectChanges();
      await Promise.resolve();
    }
    fixture.detectChanges();
  };

  const load = async (wire: SqlAttemptViewWire = view()): Promise<void> => {
    fixture.detectChanges();
    http.expectOne(`${BASE}/sql`).flush(wire);
    await settle();
  };

  const editor = (): EditorStub =>
    fixture.debugElement.query(By.directive(EditorStub)).componentInstance as EditorStub;

  const buttonWithText = (text: string): HTMLButtonElement => {
    const button = Array.from(
      elementOf(fixture).querySelectorAll<HTMLButtonElement>('button'),
    ).find(element => element.textContent?.includes(text));
    if (!button) throw new Error(`No button with text ${text}`);
    return button;
  };

  const ok = {
    status: 'OK',
    columns: ['employee', 'department'],
    rows: [
      ['Carla', 'HR'],
      ['Ana', null],
    ],
    row_count: 2,
    truncated: false,
    duration_ms: 14,
  };

  it('opens the editor with the saved script, or with the starter when none was saved', async () => {
    await load(view({ sql: null, saved_at: null, revision: 0 }));

    expect(editor().value()).toBe('-- Escribí tu consulta\nSELECT\n');
    expect(editor().language()).toBe('sql');
    expect(textOf(fixture)).toContain('Datos de referencia');
    expect(textOf(fixture)).toContain('Tablas disponibles');
    expect(textOf(fixture)).toContain('Devolvé los empleados');
  });

  it('runs the script, shows the rows with their count and time, and frees the button', async () => {
    await load();

    buttonWithText('Probar').click();
    await settle();
    expect(buttonWithText('Probando').disabled).toBe(true);
    const run = http.expectOne(`${BASE}/sql/run`);
    expect(run.request.body).toEqual({ sql: 'SELECT 1' });
    run.flush(ok);
    await settle();

    expect(textOf(fixture)).toContain('2 filas · 14 ms');
    expect(textOf(fixture)).toContain('Resultado de tu consulta');
    expect(textOf(fixture)).toContain('Carla');
    expect(textOf(fixture)).toContain('NULL');
    expect(buttonWithText('Probar').disabled).toBe(false);
  });

  it('labels the result of a data or definition script as the state it leaves', async () => {
    await load(view({ kind: 'DML' }));

    expect(textOf(fixture)).toContain('Estado que deja tu script');
  });

  it('warns that the result was cut', async () => {
    await load();

    buttonWithText('Probar').click();
    http.expectOne(`${BASE}/sql/run`).flush({ ...ok, truncated: true });
    await settle();

    expect(textOf(fixture)).toContain('Resultado recortado');
  });

  it.each([
    ['REJECTED', 'El script no está permitido'],
    ['SCRIPT_ERROR', 'El script tiene un error'],
    ['TIMEOUT', 'El script tardó demasiado'],
    ['MEMORY', 'El script usó demasiada memoria'],
  ])('explains a %s run and keeps the message of the server', async (kind, title) => {
    await load();

    buttonWithText('Probar').click();
    http.expectOne(`${BASE}/sql/run`).flush({
      status: 'ERROR',
      duration_ms: 6,
      error: { kind, message: 'Table "nowhere" not found' },
    });
    await settle();

    expect(textOf(fixture)).toContain(title);
    expect(textOf(fixture)).toContain('Detalle técnico');
    expect(textOf(fixture)).toContain('Table "nowhere" not found');
  });

  it('counts down a rate limit, keeps the button off and announces when it ends', async () => {
    await load();
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'setInterval', 'clearInterval'] });

    buttonWithText('Probar').click();
    http
      .expectOne(`${BASE}/sql/run`)
      .flush(problem('sql-rate-limited', 429, { retry_after_seconds: 3 }), {
        status: 429,
        statusText: 'Too Many Requests',
      });
    fixture.detectChanges();

    expect(textOf(fixture)).toContain('Probaste demasiadas veces');
    expect(textOf(fixture)).toContain('en 3 segundos');
    expect(buttonWithText('Probar').disabled).toBe(true);

    vi.advanceTimersByTime(1000);
    fixture.detectChanges();
    expect(textOf(fixture)).toContain('en 2 segundos');

    vi.advanceTimersByTime(2000);
    fixture.detectChanges();
    expect(buttonWithText('Probar').disabled).toBe(false);
    expect(textOf(fixture)).toContain('Ya podés volver a probar tu script.');
  });

  it('says the service is busy, that nothing ran, and offers to retry', async () => {
    await load();

    buttonWithText('Probar').click();
    http
      .expectOne(`${BASE}/sql/run`)
      .flush(problem('sql-busy', 503), { status: 503, statusText: 'Service Unavailable' });
    await settle();

    expect(textOf(fixture)).toContain('El servicio está ocupado');
    expect(textOf(fixture)).toContain('No se ejecutó nada');

    buttonWithText('Reintentar').click();
    http.expectOne(`${BASE}/sql/run`).flush(ok);
    await settle();
    expect(textOf(fixture)).toContain('2 filas');
  });

  it('says a script with nothing but comments cannot run, without calling the server', async () => {
    await load(view({ sql: '-- nada todavía' }));

    buttonWithText('Probar').click();
    await settle();

    expect(toast.warning).toHaveBeenCalledWith('Escribí una consulta para probarla.');
    http.expectNone(`${BASE}/sql/run`);
  });

  it('says an empty script cannot be submitted instead of asking to confirm it', async () => {
    await load(view({ sql: '-- nada todavía' }));

    buttonWithText('Entregar').click();
    await settle();

    expect(toast.warning).toHaveBeenCalledWith('Escribí tu consulta antes de entregar.');
    expect(fixture.componentInstance.confirmOpen()).toBe(false);
  });

  it('stops run and submit when the script is longer than the server accepts', async () => {
    await load(view({ sql: 'SELECT '.repeat(10) }));

    expect(textOf(fixture)).toContain('te pasaste del máximo');
    buttonWithText('Probar').click();
    buttonWithText('Entregar').click();
    await settle();

    expect(toast.warning).toHaveBeenCalledTimes(2);
    expect(toast.warning).toHaveBeenCalledWith(
      'Tu script supera los 40 caracteres: acortalo para probarlo o entregarlo.',
    );
    expect(fixture.componentInstance.confirmOpen()).toBe(false);
    http.expectNone(`${BASE}/sql/run`);
  });

  it('undoes and redoes in the editor, and turns the buttons on with its history', async () => {
    await load();
    const history = (name: string): HTMLButtonElement =>
      elementOf(fixture).querySelector<HTMLButtonElement>(`.history button[aria-label="${name}"]`)!;

    expect(history('Deshacer').disabled).toBe(true);
    expect(history('Rehacer').disabled).toBe(true);
    editor().historyChange.emit({ canUndo: true, canRedo: false });
    fixture.detectChanges();
    expect(history('Deshacer').disabled).toBe(false);

    history('Deshacer').click();
    expect(editor().undo).toHaveBeenCalledTimes(1);
    editor().historyChange.emit({ canUndo: false, canRedo: true });
    fixture.detectChanges();
    history('Rehacer').click();
    expect(editor().redo).toHaveBeenCalledTimes(1);
  });

  it('says the query changed after the last run until it runs again', async () => {
    await load();

    buttonWithText('Probar').click();
    http.expectOne(`${BASE}/sql/run`).flush(ok);
    await settle();
    expect(textOf(fixture)).toContain('Prueba · 2 filas · 14 ms');

    editor().value.set('SELECT 2');
    fixture.detectChanges();
    expect(textOf(fixture)).toContain('Consulta modificada · volvé a probar');
  });

  it('warns on submit when the current version was not tried', async () => {
    await load();

    buttonWithText('Entregar').click();
    await settle();
    expect(textOf(fixture)).toContain('Todavía no probaste esta versión.');
  });

  it('confirms the submission of a tried version without the warning', async () => {
    await load();

    buttonWithText('Probar').click();
    http.expectOne(`${BASE}/sql/run`).flush(ok);
    await settle();
    buttonWithText('Entregar').click();
    await settle();

    expect(textOf(fixture)).toContain('Se enviará la versión actual de tu consulta');
    expect(textOf(fixture)).not.toContain('Todavía no probaste esta versión.');
  });

  it('goes back to the starter text once the student confirms it', async () => {
    await load();

    buttonWithText('Volver al texto inicial').click();
    await settle();
    expect(textOf(fixture)).toContain('¿Volvés al texto inicial?');
    const confirm = Array.from(
      elementOf(fixture).querySelectorAll<HTMLButtonElement>('generic-confirm-modal button'),
    ).filter(button => button.textContent?.includes('Volver al texto inicial'));
    confirm.at(-1)?.click();
    await settle();

    expect(editor().value()).toBe('-- Escribí tu consulta\nSELECT\n');
  });

  it('offers no way back to the starter when the script already is the starter', async () => {
    await load(view({ sql: '-- Escribí tu consulta\nSELECT\n' }));

    expect(textOf(fixture)).not.toContain('Volver al texto inicial');
  });

  it('autosaves the script with its revision, in the answer endpoint', async () => {
    await load();
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });

    editor().value.set('SELECT 2');
    fixture.detectChanges();
    expect(textOf(fixture)).toContain('Cambios sin guardar');
    vi.advanceTimersByTime(SQL_AUTOSAVE_DELAY_MS);

    const save = http.expectOne(`${BASE}/answer`);
    expect(save.request.method).toBe('PUT');
    expect(save.request.body).toEqual({ revision: 1, sql: 'SELECT 2' });
    save.flush({ revision: 2, saved_at: '2026-10-22T10:01:00Z' });
    fixture.detectChanges();

    expect(textOf(fixture)).toContain('Consulta guardada.');
  });

  it('saves the pending script before letting the student leave', async () => {
    await load();
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
    const leave = vi.fn();

    editor().value.set('SELECT 2');
    fixture.detectChanges();
    fixture.componentInstance.saveThen(leave);
    const save = http.expectOne(`${BASE}/answer`);
    expect(save.request.body).toEqual({ revision: 1, sql: 'SELECT 2' });
    expect(leave).not.toHaveBeenCalled();
    save.flush({ revision: 2, saved_at: '2026-10-22T10:01:00Z' });

    expect(leave).toHaveBeenCalledOnce();
  });

  it('keeps the student on the attempt when the pending script cannot be saved', async () => {
    await load();
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
    const leave = vi.fn();

    editor().value.set('SELECT 2');
    fixture.detectChanges();
    fixture.componentInstance.saveThen(leave);
    http
      .expectOne(`${BASE}/answer`)
      .flush(problem('server-error', 500), { status: 500, statusText: 'Server Error' });
    fixture.detectChanges();

    expect(leave).not.toHaveBeenCalled();
  });

  it('sends a single save when leaving is asked twice', async () => {
    await load();
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
    const leave = vi.fn();

    editor().value.set('SELECT 2');
    fixture.detectChanges();
    fixture.componentInstance.saveThen(leave);
    fixture.componentInstance.saveThen(leave);
    http.expectOne(`${BASE}/answer`).flush({ revision: 2, saved_at: '2026-10-22T10:01:00Z' });

    http.expectNone(`${BASE}/answer`);
    expect(leave).toHaveBeenCalledOnce();
  });

  it('leaves at once when there is nothing left to save', async () => {
    await load();
    const leave = vi.fn();

    fixture.componentInstance.saveThen(leave);

    expect(leave).toHaveBeenCalledOnce();
    http.expectNone(`${BASE}/answer`);
  });

  it('reports a save made from another tab and locks the editor', async () => {
    await load();
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });

    editor().value.set('SELECT 2');
    vi.advanceTimersByTime(SQL_AUTOSAVE_DELAY_MS);
    http
      .expectOne(`${BASE}/answer`)
      .flush(problem('stale-answer', 409), { status: 409, statusText: 'Conflict' });
    fixture.detectChanges();

    expect(textOf(fixture)).toContain('Hay una versión más nueva');
    expect(editor().readOnly()).toBe(true);
  });

  it('asks for confirmation, submits and shows the grade with a verdict per dataset', async () => {
    await load();

    buttonWithText('Entregar').click();
    await settle();
    expect(textOf(fixture)).toContain('¿Entregás esta consulta?');
    buttonWithText('Confirmar entrega').click();
    await settle();
    http.expectOne(`${BASE}/answer/submit`).flush(graded);
    await settle();

    const text = textOf(fixture);
    // One message for the success: the toast, with no callout repeating it.
    expect(toast.success).toHaveBeenCalledWith('Entrega completada');
    expect(elementOf(fixture).querySelector('generic-callout[tone="success"]')).toBeNull();
    expect(text).toContain('Nota: 33.33 de 100');
    expect(text).toContain('Datos de ejemplo');
    expect(text).toContain('Esperado');
    expect(text).toContain('Obtenido');
    expect(text).toContain('Sobra en tu resultado');
    expect(text).toContain('Datos ocultos 1');
    expect(text).toContain('Datos ocultos 2');
    expect(editor().readOnly()).toBe(true);
    expect(buttonWithText('Probar').disabled).toBe(true);
  });

  it('shows hidden datasets with the verdict alone, with no table or server detail', async () => {
    await load(view({ status: 'SUBMITTED', submitted_at: '2026-10-22T14:03:10Z' }));
    http.expectOne(`${BASE}/inline/result`).flush(graded);
    await settle();

    expect(
      elementOf(fixture).querySelectorAll('app-sql-verdict-panel app-sql-result-table').length,
    ).toBe(2);
    expect(textOf(fixture)).not.toContain('differs on a hidden dataset');
  });

  it('shows a failed result read only in its callout, without a toast', async () => {
    await load(view({ status: 'SUBMITTED', submitted_at: '2026-10-22T14:03:10Z' }));
    http
      .expectOne(`${BASE}/inline/result`)
      .flush(problem('internal-error', 500), { status: 500, statusText: 'Server Error' });
    await settle();

    expect(textOf(fixture)).toContain('No se pudo cargar el resultado');
    expect(toast.error).not.toHaveBeenCalled();
  });

  it('opens a submitted attempt read only and reads its result', async () => {
    await load(view({ status: 'SUBMITTED', submitted_at: '2026-10-22T14:03:10Z' }));

    expect(editor().readOnly()).toBe(true);
    expect(buttonWithText('Probar').disabled).toBe(true);
    expect(buttonWithText('Entregar').disabled).toBe(true);
    expect(textOf(fixture)).toContain(
      'El intento ya no acepta cambios, así que no se puede probar.',
    );

    http.expectOne(`${BASE}/inline/result`).flush(graded);
    await settle();
    expect(textOf(fixture)).toContain('Nota: 33.33 de 100');
  });

  it('says the submit failed because the service is busy and keeps the attempt open', async () => {
    await load();

    buttonWithText('Entregar').click();
    await settle();
    buttonWithText('Confirmar entrega').click();
    await settle();
    http
      .expectOne(`${BASE}/answer/submit`)
      .flush(problem('sql-busy', 503), { status: 503, statusText: 'Service Unavailable' });
    await settle();

    expect(textOf(fixture)).toContain('No se pudo entregar');
    expect(textOf(fixture)).toContain('tu intento sigue abierto');
    expect(buttonWithText('Entregar').disabled).toBe(false);
  });

  it('explains a coded error in three parts, with the original message as a technical detail', async () => {
    await load();

    buttonWithText('Probar').click();
    http.expectOne(`${BASE}/sql/run`).flush({
      status: 'ERROR',
      duration_ms: 5,
      error: {
        kind: 'SCRIPT_ERROR',
        code: 'COLUMN_NOT_FOUND',
        message: 'Column "SALRY" not found',
        params: { name: 'salry', suggestion: 'salary' },
        position: { line: 1, column: 8 },
      },
    });
    await settle();

    const text = textOf(fixture);
    expect(text).toContain('No existe la columna');
    expect(text).toContain('¿Quisiste decir «salary»?');
    expect(text).toContain('Tablas disponibles');
    expect(text).toContain('Detalle técnico');
    expect(text).not.toContain('{');
  });

  it('marks the place of the error in the editor and clears it with the next edit', async () => {
    await load();

    buttonWithText('Probar').click();
    http.expectOne(`${BASE}/sql/run`).flush({
      status: 'ERROR',
      error: {
        kind: 'SCRIPT_ERROR',
        code: 'SYNTAX_ERROR',
        message: 'm',
        params: { near: 'FORM' },
        position: { line: 2, column: 10 },
      },
    });
    await settle();
    expect(fixture.componentInstance.errorMarker()).toMatchObject({ line: 2, column: 10 });

    editor().value.set('SELECT 2');
    expect(fixture.componentInstance.errorMarker()).toBeNull();
  });

  it('shows the generic text of the kind and the message when the service sends no code', async () => {
    await load();

    buttonWithText('Probar').click();
    http.expectOne(`${BASE}/sql/run`).flush({
      status: 'ERROR',
      error: { kind: 'SCRIPT_ERROR', message: 'Something failed' },
    });
    await settle();

    expect(textOf(fixture)).toContain('El script tiene un error');
    expect(textOf(fixture)).toContain('Something failed');
  });

  it('hides the diagram and the table tabs, but keeps the SQL, when the back sends no tables', async () => {
    await load(view({ visible_tables: undefined }));

    expect(textOf(fixture)).not.toContain('Tablas disponibles');
    expect(textOf(fixture)).not.toContain('Datos de prueba');
    expect(elementOf(fixture).querySelectorAll('app-sql-reference generic-code-block').length).toBe(
      2,
    );
    expect(buttonWithText('Probar').disabled).toBe(false);
  });

  it('shows days and hours while more than a day is left and the clock below that', async () => {
    const ahead = (hours: number): string => new Date(Date.now() + hours * 3600_000).toISOString();

    await load(view({ deadline: ahead(72) }));
    expect(fixture.componentInstance.timerFormat()).toBe('compact');
    expect(elementOf(fixture).querySelector('generic-countdown-timer')).not.toBeNull();
  });

  it('uses the clock below a day and shows no timer without a deadline', async () => {
    const soon = new Date(Date.now() + 5 * 3600_000).toISOString();

    await load(view({ deadline: soon }));
    expect(fixture.componentInstance.timerFormat()).toBe('clock');
  });

  it('shows no timer at all when the attempt has no deadline', async () => {
    await load(view({ deadline: null }));

    expect(elementOf(fixture).querySelector('generic-countdown-timer')).toBeNull();
    expect(textOf(fixture)).not.toContain('Tiempo para entregar');
  });

  it('lets the page be the only scroll: no block has an overflow or a max-height of its own', async () => {
    await load();

    const blocks = elementOf(fixture).querySelectorAll<HTMLElement>(
      '.sql, .heading, .workspace, .left, .right, .panel, .reference, .editor, .result',
    );
    expect(blocks.length).toBeGreaterThan(5);
    for (const block of Array.from(blocks)) {
      const style = getComputedStyle(block);
      expect(style.overflowY, block.className).not.toMatch(/auto|scroll/);
      expect(style.maxHeight, block.className).not.toMatch(/d/);
    }
  });

  it('wraps the header so the time left never overflows it', async () => {
    await load(view({ deadline: new Date(Date.now() + 3600_000).toISOString() }));

    const head = elementOf(fixture).querySelector<HTMLElement>('.heading');
    expect(elementOf(fixture).querySelector('.deadline')?.textContent).toContain(
      'Tiempo para entregar',
    );
    expect(getComputedStyle(head!).flexWrap).toBe('wrap');
    expect(getComputedStyle(head!).minWidth).not.toBe('');
  });

  it('shows the first 10 rows of a result and grows it in place by 20 more', async () => {
    await load();
    const many = {
      status: 'OK',
      columns: ['n'],
      rows: Array.from({ length: 45 }, (_, index) => [index + 1]),
      row_count: 45,
      truncated: false,
      duration_ms: 3,
    };

    buttonWithText('Probar').click();
    http.expectOne(`${BASE}/sql/run`).flush(many);
    await settle();
    const resultRows = (): number =>
      elementOf(fixture).querySelectorAll('.result app-sql-result-table tbody tr').length;
    expect(resultRows()).toBe(10);

    buttonWithText('Mostrar 20 más').click();
    fixture.detectChanges();
    expect(resultRows()).toBe(30);
  });

  it('shows a DECIMAL result column with the scale of the table of the same name', async () => {
    await load(
      view({
        visible_tables: [
          {
            name: 'employee',
            columns: [
              { name: 'salary', type: 'DECIMAL(10,2)', primary_key: false, nullable: true },
            ],
            rows: [],
            row_count: 0,
            truncated: false,
          },
        ],
      }),
    );

    buttonWithText('Probar').click();
    http.expectOne(`${BASE}/sql/run`).flush({
      status: 'OK',
      columns: ['salary', 'other'],
      rows: [[2300.5, 7.5]],
      row_count: 1,
      truncated: false,
      duration_ms: 3,
    });
    await settle();

    expect(textOf(fixture)).toContain('2300.50');
    expect(textOf(fixture)).toContain('7.5');
    expect(textOf(fixture)).not.toContain('7.50');
  });

  it('takes the focus to the heading of the result when a run ends', async () => {
    await load();

    buttonWithText('Probar').click();
    http.expectOne(`${BASE}/sql/run`).flush(ok);
    await settle();
    await settle();

    expect(document.activeElement?.id).toBe('sql-run-title');
  });

  it('explains that SQL challenges are switched off', async () => {
    fixture.detectChanges();
    http
      .expectOne(`${BASE}/sql`)
      .flush(problem('unsupported-language', 422), { status: 422, statusText: 'Unprocessable' });
    await settle();

    expect(textOf(fixture)).toContain('Los desafíos SQL no están habilitados');
  });
});
