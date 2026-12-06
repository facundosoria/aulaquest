import { ComponentFixture, TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { elementOf, textOf } from '../../../../../testing/dom.testing';
import { LineRange } from '../../data-access/inline-attempt.models';

import { BugLineMarkerComponent } from './bug-line-marker.component';

describe('BugLineMarkerComponent', () => {
  let fixture: ComponentFixture<BugLineMarkerComponent>;
  let emitted: LineRange[][];

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [BugLineMarkerComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(BugLineMarkerComponent);
    fixture.componentRef.setInput('lines', [
      'public int suma(int a, int b) {',
      '  return a - b;',
      '}',
      '',
      'int x = 1; // listo',
    ]);
    fixture.componentRef.setInput('language', 'java');
    fixture.componentRef.setInput('label', 'Código del desafío');
    fixture.componentRef.setInput('tag', 'Tu marca');
    emitted = [];
    fixture.componentInstance.rangesChange.subscribe(ranges => {
      emitted.push(ranges);
      fixture.componentRef.setInput('ranges', ranges);
    });
    fixture.detectChanges();
  });

  const numbers = (): HTMLButtonElement[] =>
    Array.from(elementOf(fixture).querySelectorAll<HTMLButtonElement>('button[data-line]'));

  /** Lines whose row carries a class. */
  const rowsWith = (className: string): number[] =>
    Array.from(elementOf(fixture).querySelectorAll<HTMLElement>(`li.${className}`)).map(row =>
      Number(row.dataset['line']),
    );

  /**
   * Clicks a line as the browser does: `detail` counts the clicks of one burst.
   * @param line the line
   * @param detail 1 for a click, 2 for the second click of a double click
   */
  const click = (line: number, detail = 1): void => {
    numbers()[line - 1].dispatchEvent(new MouseEvent('click', { bubbles: true, detail }));
    fixture.detectChanges();
  };

  /**
   * Double clicks a line: the browser sends two clicks of one burst.
   * @param line the line
   */
  const doubleClick = (line: number): void => {
    click(line, 1);
    click(line, 2);
  };

  const pending = (): HTMLElement | null => elementOf(fixture).querySelector('.pending');

  it('shows how to mark a block or a single line before any click, and hides it when locked', () => {
    const hint = (): HTMLElement | null => elementOf(fixture).querySelector('.mouse-hint');

    expect(pending()).toBeNull();
    expect(textOf(hint()!)).toContain('hacé clic en su primera línea y después en la última');
    expect(textOf(hint()!)).toContain('hacé clic dos veces sobre ella');

    fixture.componentRef.setInput('readonly', true);
    fixture.detectChanges();
    expect(hint()).toBeNull();
  });

  it('renders one numbered button per line inside a labelled list, with colored keywords', () => {
    const list = elementOf(fixture).querySelector('ol');
    expect(list?.getAttribute('aria-label')).toBe('Código del desafío');
    expect(numbers().map(button => button.textContent?.trim())).toEqual(['1', '2', '3', '4', '5']);
    expect(numbers()[0].getAttribute('aria-label')).toBe('Línea 1');
    const tokens = (kind: string): (string | null)[] =>
      Array.from(elementOf(fixture).querySelectorAll(`.tok-${kind}`)).map(
        token => token.textContent,
      );
    expect(tokens('keyword')).toEqual(['public', 'return']);
    expect(tokens('type')).toEqual(['int', 'int', 'int', 'int']);
    expect(tokens('function')).toEqual(['suma']);
    expect(elementOf(fixture).querySelector('.tok-comment')?.textContent).toBe('// listo');
    expect(elementOf(fixture).classList).toContain('interactive');
  });

  it('opens a block with a click and marks every line up to the next line clicked', () => {
    click(1);

    expect(emitted).toEqual([]);
    expect(rowsWith('row-start')).toEqual([1]);
    expect(textOf(fixture)).toContain('Inicio del bloque');
    expect(pending()?.textContent).toContain(
      'Bloque desde la línea 1: hacé clic en su última línea.',
    );
    expect(textOf(fixture)).toContain('Empezaste un bloque en la línea 1.');

    click(3);

    expect(emitted.at(-1)).toEqual([{ from: 1, to: 3 }]);
    expect(numbers()[1].getAttribute('aria-pressed')).toBe('true');
    expect(elementOf(fixture).querySelectorAll('.tag').length).toBe(1);
    expect(textOf(fixture)).toContain('Tu marca');
    expect(textOf(fixture)).not.toContain('Inicio del bloque');
    expect(pending()).toBeNull();
    expect(textOf(fixture)).toContain('Marcaste las líneas 1 a 3.');

    click(5);
    click(4);
    expect(emitted.at(-1)).toEqual([{ from: 1, to: 5 }]);
  });

  it('marks only one line with a double click, even while a block is open', () => {
    doubleClick(2);

    expect(emitted.at(-1)).toEqual([{ from: 2, to: 2 }]);
    expect(textOf(fixture)).toContain('Marcaste la línea 2.');
    expect(pending()).toBeNull();

    click(4);
    // Its first click closes the block 4 to 5; the second one undoes that and marks only line 5.
    doubleClick(5);

    expect(emitted.at(-1)).toEqual([
      { from: 2, to: 2 },
      { from: 5, to: 5 },
    ]);
    expect(rowsWith('row-start')).toEqual([]);

    doubleClick(2);
    expect(emitted.at(-1)).toEqual([{ from: 5, to: 5 }]);
    expect(textOf(fixture)).toContain('Quitaste la marca de la línea 2.');
  });

  it('marks only one line when the same line is clicked twice, as Space twice does', () => {
    numbers()[2].click();
    fixture.detectChanges();
    expect(emitted).toEqual([]);

    numbers()[2].click();
    fixture.detectChanges();
    expect(emitted.at(-1)).toEqual([{ from: 3, to: 3 }]);
  });

  it('unmarks a block whose lines were all marked and fills one that was partly marked', () => {
    fixture.componentRef.setInput('ranges', [{ from: 2, to: 4 }]);
    fixture.detectChanges();

    click(2);
    click(4);
    expect(emitted.at(-1)).toEqual([]);
    expect(textOf(fixture)).toContain('Quitaste la marca de las líneas 2 a 4.');

    fixture.componentRef.setInput('ranges', [{ from: 3, to: 3 }]);
    fixture.detectChanges();
    click(5);
    click(2);
    expect(emitted.at(-1)).toEqual([{ from: 2, to: 5 }]);
  });

  it('previews the open block up to the line under the pointer', () => {
    click(2);
    numbers()[3].dispatchEvent(new MouseEvent('pointerenter'));
    fixture.detectChanges();

    expect(rowsWith('row-preview')).toEqual([2, 3, 4]);
    expect(rowsWith('row-start')).toEqual([2]);

    elementOf(fixture).dispatchEvent(new MouseEvent('pointerleave'));
    fixture.detectChanges();
    expect(rowsWith('row-preview')).toEqual([2]);
  });

  it('drops the open block with Escape or with «Cancelar»', () => {
    click(2);
    numbers()[1].dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    fixture.detectChanges();

    expect(pending()).toBeNull();
    expect(rowsWith('row-start')).toEqual([]);
    expect(textOf(fixture)).toContain('Cancelaste el bloque.');

    // The next click opens a new block instead of closing the dropped one.
    click(3);
    expect(emitted).toEqual([]);
    const cancel = Array.from(pending()?.querySelectorAll('button') ?? []).find(
      button => button.textContent?.trim() === 'Cancelar',
    );
    cancel?.click();
    fixture.detectChanges();

    expect(pending()).toBeNull();
    click(5);
    expect(emitted).toEqual([]);
    expect(rowsWith('row-start')).toEqual([5]);
  });

  it('is one tab stop: the arrows move between the numbers and move the end of the block', () => {
    expect(numbers().map(button => button.getAttribute('tabindex'))).toEqual([
      '0',
      '-1',
      '-1',
      '-1',
      '-1',
    ]);

    numbers()[0].dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', bubbles: true }));
    fixture.detectChanges();
    expect(numbers()[1].getAttribute('tabindex')).toBe('0');
    expect(document.activeElement).toBe(numbers()[1]);

    // Space and Enter reach a number as a click.
    numbers()[1].click();
    numbers()[1].dispatchEvent(new KeyboardEvent('keydown', { key: 'End', bubbles: true }));
    fixture.detectChanges();
    expect(document.activeElement).toBe(numbers()[4]);
    expect(rowsWith('row-preview')).toEqual([2, 3, 4, 5]);

    numbers()[4].click();
    fixture.detectChanges();
    expect(emitted.at(-1)).toEqual([{ from: 2, to: 5 }]);
  });

  it('only shows the marks when it is read only', () => {
    fixture.componentRef.setInput('ranges', [{ from: 2, to: 3 }]);
    fixture.componentRef.setInput('readonly', true);
    fixture.detectChanges();

    expect(numbers().every(button => button.disabled)).toBe(true);
    click(1);
    expect(emitted).toEqual([]);
    expect(pending()).toBeNull();
    expect(rowsWith('row-marked')).toEqual([2, 3]);
    expect(elementOf(fixture).classList).not.toContain('interactive');
  });
});
