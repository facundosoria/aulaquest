import { ComponentFixture, TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { elementOf, textOf } from '../../../../../testing/dom.testing';
import { CodeSpan } from '../../data-access/inline-answer-key';

import { BlankAuthoringViewComponent } from './blank-authoring-view.component';

const SOURCE = 'int total = sumar(8, 3);\nreturn /*@blank id=blank-1@*/;\n';

describe('BlankAuthoringViewComponent', () => {
  let fixture: ComponentFixture<BlankAuthoringViewComponent>;
  let configured: string[];
  let marked: CodeSpan[];

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [BlankAuthoringViewComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(BlankAuthoringViewComponent);
    fixture.componentRef.setInput('source', SOURCE);
    fixture.componentRef.setInput('language', 'java');
    fixture.componentRef.setInput('label', 'Código del desafío');
    fixture.componentRef.setInput('blanks', [
      { id: 'blank-1', options: ['a + b', 'a - b'], correct: 'a + b', accepted: [] },
    ]);
    configured = [];
    marked = [];
    fixture.componentInstance.configure.subscribe(id => configured.push(id));
    fixture.componentInstance.markFragment.subscribe(span => marked.push(span));
    document.body.appendChild(elementOf(fixture));
    fixture.detectChanges();
  });

  const pieces = (): HTMLElement[] =>
    Array.from(elementOf(fixture).querySelectorAll<HTMLElement>('.piece'));

  it('shows each blank as a button with its correct answer and number', () => {
    const blank = elementOf(fixture).querySelector<HTMLButtonElement>('button.blank');

    expect(blank?.textContent).toContain('a + b');
    expect(blank?.textContent).toContain('1');
    expect(blank?.getAttribute('aria-label')).toBe('Configurar el hueco 1: a + b');
    expect(textOf(fixture)).not.toContain('@blank');
    blank?.click();
    expect(configured).toEqual(['blank-1']);
  });

  it('keeps the text of the code exact, so a selection maps back to the source', () => {
    expect(pieces().map(piece => piece.textContent)).toEqual([
      'int total = sumar(8, 3);',
      'return ',
      ';',
    ]);
    expect(pieces().map(piece => piece.dataset['start'])).toEqual(['0', '25', '54']);
  });

  it('offers to mark a selected fragment and reports its offsets in the source', () => {
    const code = pieces()[0];
    const text = code.querySelectorAll('span');
    // «sumar(8, 3)» spans several colored pieces: from the identifier to the closing parenthesis.
    const range = document.createRange();
    const first = Array.from(text).find(span => span.textContent?.includes('sumar'));
    if (!first?.firstChild) throw new Error('No identifier piece');
    range.setStart(first.firstChild, first.textContent?.indexOf('sumar') ?? 0);
    const last = Array.from(text)
      .reverse()
      .find(span => span.textContent?.includes(')'));
    if (!last?.firstChild) throw new Error('No closing piece');
    range.setEnd(last.firstChild, (last.textContent?.indexOf(')') ?? 0) + 1);
    document.getSelection()?.removeAllRanges();
    document.getSelection()?.addRange(range);

    fixture.componentInstance.readSelection();
    fixture.detectChanges();
    const action = elementOf(fixture).querySelector('generic-button.mark');
    expect(action?.textContent).toContain('Marcar fragmento');
    action?.querySelector('button')?.click();

    expect(marked).toEqual([{ start: 12, end: 23 }]);
    expect(SOURCE.slice(12, 23)).toBe('sumar(8, 3)');
    expect(fixture.componentInstance.pending()).toBeNull();
  });

  it('does not offer to mark a selection that spans lines', () => {
    const range = document.createRange();
    const [first, second] = pieces();
    if (!first.firstChild?.firstChild || !second.firstChild?.firstChild) {
      throw new Error('No code text');
    }
    range.setStart(first.firstChild.firstChild, 0);
    range.setEnd(second.firstChild.firstChild, 3);
    document.getSelection()?.removeAllRanges();
    document.getSelection()?.addRange(range);

    fixture.componentInstance.readSelection();
    fixture.detectChanges();

    expect(elementOf(fixture).querySelector('generic-button.mark')).toBeNull();
  });

  it('neither configures nor marks while read only', () => {
    fixture.componentRef.setInput('readonly', true);
    fixture.detectChanges();

    expect(elementOf(fixture).querySelector<HTMLButtonElement>('button.blank')?.disabled).toBe(
      true,
    );
    fixture.componentInstance.readSelection();
    expect(fixture.componentInstance.pending()).toBeNull();
  });
});
