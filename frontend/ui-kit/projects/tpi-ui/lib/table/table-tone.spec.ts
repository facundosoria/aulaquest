import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
// @ts-expect-error Node types are not part of the spec tsconfig; the specs run in Node.
import { readFileSync } from 'node:fs';
import { GenericTable, GenericTableColumn, GenericTableRow } from './table';

const columns: GenericTableColumn[] = [
  { key: 'case', header: 'Case' },
  { key: 'result', header: 'Result' },
];
const rows: GenericTableRow[] = [
  { case: 'a', result: 'ok' },
  { case: 'b', result: 'diff' },
  { case: 'c', result: 'ok' },
];

type Specificity = [number, number, number];
interface CssRule {
  selector: string;
  specificity: Specificity;
  order: number;
}

/** Specificity of the selector shapes kit.css uses for table rows (no ids, no pseudo-elements). */
function specificityOf(selector: string): Specificity {
  const total: Specificity = [0, 0, 0];
  const add = (s: Specificity) => s.forEach((n, i) => (total[i] += n));
  let rest = selector;
  // Innermost functional pseudo-classes first. An `of S` argument adds S on top of the
  // pseudo-class itself, and S has already been counted as its own `:not(...)` by then.
  const fn = /:(not|is|has|nth-child|where)\(([^()]*)\)/;
  for (let m = fn.exec(rest); m; m = fn.exec(rest)) {
    if (m[1] === 'nth-child') total[1] += 1;
    else if (m[1] !== 'where') {
      // `:where()` adds no specificity
      // `:not()` and `:is()` take the most specific argument of their list.
      const args = splitSelectorList(m[2]).map(specificityOf);
      add(args.reduce((best, arg) => (compare(arg, best) > 0 ? arg : best), [0, 0, 0]));
    }
    rest = rest.replace(m[0], '');
  }
  const attrs = rest.match(/\[[^\]]*\]/g) ?? [];
  total[1] += attrs.length;
  rest = rest.replace(/\[[^\]]*\]/g, '');
  total[1] += (rest.match(/\.[\w-]+|:[\w-]+/g) ?? []).length;
  rest = rest.replace(/\.[\w-]+|:[\w-]+/g, '');
  total[2] += (rest.match(/[a-z][\w-]*/gi) ?? []).length;
  return total;
}

function compare(a: Specificity, b: Specificity): number {
  for (let i = 0; i < 3; i++) if (a[i] !== b[i]) return a[i] - b[i];
  return 0;
}

/** Splits a selector list at its top-level commas, so `:not(.a, .b)` stays in one piece. */
function splitSelectorList(list: string): string[] {
  const parts: string[] = [];
  let depth = 0;
  let start = 0;
  for (let i = 0; i < list.length; i++) {
    if (list[i] === '(') depth++;
    else if (list[i] === ')') depth--;
    else if (list[i] === ',' && depth === 0) {
      parts.push(list.slice(start, i));
      start = i + 1;
    }
  }
  parts.push(list.slice(start));
  return parts.map(part => part.replace(/\s+/g, ' ').trim());
}

/** Finds the rule that lists a selector ending in `tail`, with its source position. */
function ruleFor(css: string, tail: string): CssRule {
  const clean = css.replace(/\/\*[\s\S]*?\*\//g, '');
  const rules = clean.matchAll(/([^{}]+)\{[^{}]*\}/g);
  for (const rule of rules) {
    const selector = splitSelectorList(rule[1]).find(
      s => s.startsWith('table.tpi-data') && s.endsWith(tail),
    );
    if (selector) {
      return { selector, specificity: specificityOf(selector), order: rule.index ?? 0 };
    }
  }
  throw new Error(`No kit.css rule for ${tail}`);
}

/** True when `a` beats `b` in the cascade: higher specificity, or equal and declared later. */
function outranks(a: CssRule, b: CssRule): boolean {
  const diff = compare(a.specificity, b.specificity);
  return diff > 0 || (diff === 0 && a.order > b.order);
}

describe('GenericTable rowTone', () => {
  function render(inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericTable);
    fixture.componentRef.setInput('searchable', false);
    fixture.componentRef.setInput('columns', columns);
    fixture.componentRef.setInput('rows', rows);
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }
  const differs = (row: GenericTableRow) => (row['result'] === 'diff' ? 'danger' : null);

  it('leaves rows untouched without rowTone', () => {
    const el = render();
    expect(el.querySelector('tbody tr.tpi-row-tone')).toBeNull();
    expect(el.querySelector('tbody .tpi-sr-only')).toBeNull();
  });

  it('tones only the rows the function returns a tone for', () => {
    const el = render({ rowTone: differs });
    const trs = el.querySelectorAll('tbody tr');
    expect(trs[0].hasAttribute('data-row-tone')).toBe(false);
    expect(trs[1].getAttribute('data-row-tone')).toBe('danger');
    expect(trs[1].classList).toContain('tpi-row-tone');
    expect(trs[2].classList).not.toContain('tpi-row-tone');
  });

  it("treats the explicit 'neutral' tone like null: no class, attribute or marker", () => {
    const el = render({
      rowTone: (row: GenericTableRow) => (row['result'] === 'diff' ? 'danger' : 'neutral'),
    });
    const trs = el.querySelectorAll('tbody tr');
    expect(trs[0].classList).not.toContain('tpi-row-tone');
    expect(trs[0].hasAttribute('data-row-tone')).toBe(false);
    expect(trs[1].getAttribute('data-row-tone')).toBe('danger');
    expect(el.querySelectorAll('tbody .tpi-sr-only').length).toBe(1);
  });

  it('adds a visually hidden text marker so tone is not the only signal', () => {
    const el = render({ rowTone: differs });
    const marker = el.querySelectorAll('tbody tr')[1].querySelector('td .tpi-sr-only');
    expect(marker?.textContent).toBe('Con error: ');
    expect(el.querySelectorAll('tbody .tpi-sr-only').length).toBe(1);
  });

  it('lets the consumer override the marker text', () => {
    const el = render({ rowTone: differs, rowToneLabels: { danger: 'Differs from expected' } });
    expect(el.querySelector('tbody .tpi-sr-only')?.textContent).toBe('Differs from expected: ');
  });

  it('works with striped and sticky headers', () => {
    const el = render({
      rowTone: differs,
      striped: true,
      maxHeight: '10rem',
      stickyHeader: true,
    });
    expect(el.querySelector('table.tpi-table-striped tbody tr.tpi-row-tone')).toBeTruthy();
    expect(el.querySelector('.has-sticky-header')).toBeTruthy();
  });

  it('paints the tint from theme tokens and beats stripes and hover, but not selection', () => {
    const kit = readFileSync('projects/tpi-ui/lib/styles/kit.css', 'utf8') as string;
    for (const tone of ['primary', 'secondary', 'gold', 'success', 'danger']) {
      const token = tone === 'gold' ? 'accent-gold-semantic-fill' : `accent-${tone}-fill`;
      expect(kit).toContain(`--row-tone: var(--${token});`);
    }
    const tone = ruleFor(kit, 'tr.tpi-row-tone[data-row-tone]:nth-child(n):hover');
    const stripedHover = ruleFor(kit, 'tr:nth-child(even of :not(.tpi-table-detail-row)):hover');
    const selected = ruleFor(kit, 'tr.tpi-row-selected.tpi-row-selected:nth-child(n):hover');
    expect(outranks(tone, stripedHover)).toBe(true);
    expect(outranks(selected, tone)).toBe(true);
  });

  it('keeps selection at least as specific as a tone and declared after it (ties go to order)', () => {
    const kit = readFileSync('projects/tpi-ui/lib/styles/kit.css', 'utf8') as string;
    for (const state of [':nth-child(n)', ':nth-child(n):hover']) {
      const tone = ruleFor(kit, `tr.tpi-row-tone[data-row-tone]${state}`);
      const selected = ruleFor(kit, `tr.tpi-row-selected.tpi-row-selected${state}`);
      // Never below the tone: a lower specificity would lose whatever the order.
      expect(compare(selected.specificity, tone.specificity), state).toBeGreaterThanOrEqual(0);
      // Equal today, so the order decides: this fails if the selected rules move before the tone.
      expect(selected.order, state).toBeGreaterThan(tone.order);
      expect(outranks(selected, tone), state).toBe(true);
    }
  });

  it('uses secondary text on toned rows and a real bar in forced colors', () => {
    const kit = readFileSync('projects/tpi-ui/lib/styles/kit.css', 'utf8') as string;
    expect(kit).toContain('tr.tpi-row-tone .tpi-cell-sub');
    const fc = kit.slice(kit.indexOf('@media (forced-colors: active)'));
    expect(fc).toContain('tr.tpi-row-tone > td:first-child');
    expect(fc).toContain('border-left: 3px solid CanvasText');
  });
});
