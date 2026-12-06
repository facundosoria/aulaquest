// @vitest-environment jsdom
import { describe, expect, it, vi } from 'vitest';
import type { SqlRun } from '@tpi/contracts';
import { createResultPanel, summarizeRun } from './sql-result-panel';

type Ok = Extract<SqlRun, { status: 'OK' }>;

const ok = (over: Partial<Ok> = {}): Ok => ({
  status: 'OK',
  columns: ['a'],
  rows: [[1], [null]],
  row_count: 2,
  truncated: false,
  duration_ms: 12,
  ...over,
});
const failed = (position?: { line: number; column: number }): SqlRun => ({
  status: 'ERROR',
  duration_ms: 1,
  error: {
    kind: 'SCRIPT_ERROR',
    code: 'SYNTAX_ERROR',
    message: 'bad syntax',
    params: {},
    ...(position === undefined ? {} : { position }),
  },
});

describe('result panel', () => {
  it('has one status line, the only live region of the panel', () => {
    const panel = createResultPanel(() => undefined);
    expect(panel.element.querySelectorAll('[role="status"], [aria-live]')).toHaveLength(1);
    expect(panel.status.getAttribute('role')).toBe('status');
  });

  it('summarises rows, time, where it ran and that it is not the grade', () => {
    expect(summarizeRun(ok(), 'local')).toBe(
      '2 filas · 12 ms · prueba local · no es la nota oficial.',
    );
    expect(summarizeRun(ok({ truncated: true, row_count: 200 }), 'server')).toBe(
      'Resultado truncado (200 filas) · 12 ms · del servidor · no es la nota oficial.',
    );
  });

  it('shows rows with NULL apart, and the empty result in words', () => {
    const panel = createResultPanel(() => undefined);

    panel.showRun(ok(), 'local');
    expect(panel.element.querySelector('.sql-null')?.textContent).toBe('NULL');

    panel.showRun(ok({ rows: [], row_count: 0 }), 'local');
    expect(panel.element.textContent).toContain('La consulta no devolvió filas.');
  });

  it('shows a skeleton while it runs, hidden from assistive technology', () => {
    const panel = createResultPanel(() => undefined);
    panel.showLoading();
    const skeleton = panel.element.querySelector('.sql-skeleton');
    expect(skeleton?.getAttribute('aria-hidden')).toBe('true');
  });

  it('turns an error into a card with the position and a button that goes to the line', () => {
    const goTo = vi.fn();
    const panel = createResultPanel(goTo);

    panel.showRun(failed({ line: 3, column: 8 }), 'local');

    const card = panel.element.querySelector('.sql-card--error');
    expect(card?.textContent).toContain('Error en tu consulta');
    expect(card?.textContent).toContain('Línea 3, columna 8');
    const go = card?.querySelector('button');
    expect(go?.textContent).toBe('Ir a la línea');
    go?.click();
    expect(goTo).toHaveBeenCalledWith({ line: 3, column: 8 });
  });

  it('has no go-to button when the error has no position', () => {
    const panel = createResultPanel(() => undefined);
    panel.showRun(failed(), 'server');
    expect(panel.element.querySelector('.sql-card--error button')).toBeNull();
  });

  it('does not repeat on screen what a card already says, but keeps announcing it', () => {
    const panel = createResultPanel(() => undefined);

    panel.showNotice(
      () => 'Sin Docker',
      () => 'Abrí Docker Desktop.',
    );
    expect(panel.status.classList.contains('sr-only')).toBe(true);
    panel.say(() => 'Abrí Docker Desktop.');
    expect(panel.status.textContent).toBe('Abrí Docker Desktop.');

    panel.showRun(ok(), 'local');
    expect(panel.status.classList.contains('sr-only')).toBe(false);
  });

  it('keeps the latest notice over an older result when the language changes', () => {
    const panel = createResultPanel(() => undefined);
    let word = 'No se pudo guardar.';
    panel.showRun(ok(), 'local');
    panel.say(() => word);
    word = 'Could not save.';
    panel.relabel();
    expect(panel.status.textContent).toBe('Could not save.');

    // A new result replaces the notice: relabelling words the result again.
    panel.showRun(ok(), 'local');
    const summary = panel.status.textContent;
    panel.relabel();
    expect(panel.status.textContent).toBe(summary);
  });
});
