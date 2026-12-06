import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericDataDiff } from './data-diff';

describe('GenericDataDiff unified viewer', () => {
  function setup(inputs: Record<string, unknown>) {
    const fixture = TestBed.createComponent(GenericDataDiff);
    fixture.componentRef.setInput('caption', 'Changes');
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
    return { fixture, el: fixture.nativeElement as HTMLElement };
  }

  const TEXT = { kind: 'text', before: 'a\nb\nc', after: 'a\nx\nc' };

  it('renders an inline text diff with signs, line numbers and hidden names', () => {
    const { el } = setup(TEXT);
    const rows = el.querySelectorAll('.tpi-text-unified tbody tr');
    expect(rows.length).toBe(4);
    expect(el.querySelector('caption')?.textContent).toContain('Changes');
    const removed = el.querySelector('tr[data-type=removed]') as HTMLElement;
    expect(removed.querySelector('.tpi-text-sign')?.textContent).toBe('-');
    expect(removed.querySelector('.tpi-sr-only')?.textContent).toContain('Eliminado');
    expect(removed.querySelector('.tpi-text-num')?.textContent).toBe('2');
    expect(el.querySelector('tr[data-type=added] .tpi-sr-only')?.textContent).toContain('Agregado');
  });

  it('renders side-by-side columns facing a removed and an added line', () => {
    const { el } = setup({ ...TEXT, mode: 'split' });
    const rows = el.querySelectorAll('.tpi-text-split tbody tr');
    expect(rows.length).toBe(3);
    const changed = rows[1].querySelectorAll('.tpi-text-line');
    expect(changed[0].textContent).toContain('b');
    expect(changed[1].textContent).toContain('x');
    expect(el.querySelectorAll('.tpi-text-split th[scope=col]').length).toBe(4);
  });

  it('keeps only the changes and their context with onlyDifferences', () => {
    const before = Array.from({ length: 10 }, (_, i) => `l${i}`).join('\n');
    const after = before.replace('l5', 'changed');
    const { el } = setup({ kind: 'text', before, after, onlyDifferences: true, context: 1 });
    expect(el.querySelectorAll('.tpi-text-unified tbody tr').length).toBe(5);
  });

  it('shows a visible separator naming the hidden unchanged lines', () => {
    const before = Array.from({ length: 12 }, (_, i) => `l${i}`).join('\n');
    const after = before.replace('l1\n', 'one\n').replace('l10', 'ten');
    const { el } = setup({ kind: 'text', before, after, onlyDifferences: true, context: 1 });
    const gaps = Array.from(el.querySelectorAll('.tpi-text-gap'));
    expect(gaps.length).toBe(1);
    expect(gaps[0].textContent).toContain('6');
    expect(gaps[0].textContent).toContain('sin cambios');
  });

  it('does not announce a creation while a row set is still loading', () => {
    const { el } = setup({ kind: 'rows', before: undefined, after: undefined });
    expect(el.querySelector('.tpi-diff-note')).toBeNull();
  });

  it('announces when the texts are identical', () => {
    const { el } = setup({ kind: 'text', before: 'same', after: 'same' });
    expect(el.querySelector('[role=status]')?.textContent).toContain('Sin cambios');
  });

  it('diffs row sets by key into one row per changed cell or whole row', () => {
    const { el } = setup({
      kind: 'rows',
      rowKey: 'id',
      before: [
        { id: 1, name: 'A' },
        { id: 2, name: 'B' },
      ],
      after: [
        { id: 1, name: 'Z' },
        { id: 3, name: 'C' },
      ],
    });
    const body = el.querySelectorAll('tbody tr');
    expect(body.length).toBe(3);
    expect(body[0].getAttribute('data-status')).toBe('modified');
    expect(body[0].textContent).toContain('1 · name');
    expect(el.textContent).toContain('Eliminado');
    expect(el.textContent).toContain('Agregado');
  });

  it('works in split and inline modes for rows', () => {
    const { el } = setup({
      kind: 'rows',
      mode: 'inline',
      before: [{ a: 1 }],
      after: [{ a: 2 }],
    });
    expect(el.querySelectorAll('.tpi-inline-card').length).toBe(1);
  });

  it('keeps the default data behaviour untouched', () => {
    const { el } = setup({ before: { a: 1 }, after: { a: 2 } });
    expect(el.querySelector('.tpi-text-diff')).toBeNull();
    expect(el.querySelectorAll('tbody tr').length).toBe(1);
  });
});
