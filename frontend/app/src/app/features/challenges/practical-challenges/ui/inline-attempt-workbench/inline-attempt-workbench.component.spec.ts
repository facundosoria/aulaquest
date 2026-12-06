import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { elementOf, textOf } from '../../../../../testing/dom.testing';
import { EMPTY_ANSWER, InlineAnswer } from '../../data-access/inline-attempt.models';
import { ChallengeType } from '../../data-access/practical-challenges.models';

import { InlineAttemptWorkbenchComponent } from './inline-attempt-workbench.component';

const SOURCE =
  'public class Main {\n  static int suma(int a, int b) {\n    return a - b;\n  }\n}\n';

describe('InlineAttemptWorkbenchComponent', () => {
  let fixture: ComponentFixture<InlineAttemptWorkbenchComponent>;
  let answers: InlineAnswer[];
  let submitted: number;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [InlineAttemptWorkbenchComponent],
      providers: [provideSpanishI18n(), provideRouter([])],
    });
    fixture = TestBed.createComponent(InlineAttemptWorkbenchComponent);
    fixture.componentRef.setInput('type', ChallengeType.BugHunting);
    fixture.componentRef.setInput('challengeTitle', 'Cuando las cuentas no cierran');
    fixture.componentRef.setInput('statement', 'El método **suma** resta.');
    fixture.componentRef.setInput('source', SOURCE);
    fixture.componentRef.setInput('answer', EMPTY_ANSWER);
    answers = [];
    submitted = 0;
    fixture.componentInstance.answerChange.subscribe(answer => {
      answers.push(answer);
      fixture.componentRef.setInput('answer', answer);
    });
    fixture.componentInstance.submitRequest.subscribe(() => submitted++);
    fixture.detectChanges();
  });

  const buttonWithText = (text: string): HTMLButtonElement => {
    const button = Array.from(elementOf(fixture).querySelectorAll('button')).find(candidate =>
      candidate.textContent?.includes(text),
    );
    if (!button) throw new Error(`No button with text ${text}`);
    return button;
  };

  const lineButtons = (): HTMLButtonElement[] =>
    Array.from(elementOf(fixture).querySelectorAll<HTMLButtonElement>('button[data-line]'));

  /** Double clicks a line number: the browser sends two clicks of one burst. */
  const doubleClick = (button: HTMLElement): void => {
    button.dispatchEvent(new MouseEvent('click', { bubbles: true, detail: 1 }));
    button.dispatchEvent(new MouseEvent('click', { bubbles: true, detail: 2 }));
  };

  it('shows the steps, the status and the statement beside the code', () => {
    const text = textOf(fixture);

    expect(text).toContain('Encontrar el bug · Resolución');
    expect(text).toContain('Cuando las cuentas no cierran');
    expect(text).toContain('Leé la consigna');
    expect(text).toContain('Respondé');
    expect(text).toContain('Entregá');
    expect(text).toContain('En curso');
    expect(elementOf(fixture).querySelector('app-markdown-viewer')).not.toBeNull();
    expect(lineButtons().length).toBe(5);
    expect(text).toContain(
      'Para marcar un bloque, hacé clic en su primera línea y después en la última. ' +
        'Para marcar una sola línea, hacé doble clic sobre ella.',
    );
  });

  it('opens the comfortable reading mode from the first step', () => {
    buttonWithText('Leé la consigna').click();
    fixture.detectChanges();

    expect(elementOf(fixture).querySelector('.layout-reading')).not.toBeNull();
    expect(textOf(fixture)).toContain('Volver al editor');
  });

  it('lists the marked blocks in its panel and removes one', () => {
    lineButtons()[2].click();
    lineButtons()[3].click();
    fixture.detectChanges();
    buttonWithText('Tus marcas').click();
    fixture.detectChanges();

    expect(buttonWithText('Líneas 3–4')).toBeTruthy();
    expect(textOf(fixture)).toContain('Líneas marcadas: 2');
    const remove = elementOf(fixture).querySelector<HTMLButtonElement>(
      'button[aria-label="Quitar la marca: Líneas 3–4"]',
    );
    remove?.click();
    fixture.detectChanges();

    expect(answers.at(-1)?.bugRanges).toEqual([]);
    expect(textOf(fixture)).toContain('Todavía no marcaste líneas.');
  });

  it('clears every mark and brings them back with undo', () => {
    doubleClick(lineButtons()[2]);
    fixture.detectChanges();

    buttonWithText('Limpiar marcas').click();
    fixture.detectChanges();
    expect(answers.at(-1)?.bugRanges).toEqual([]);
    expect(textOf(fixture)).toContain('Quitaste todas las marcas.');

    buttonWithText('Deshacer').click();
    fixture.detectChanges();
    expect(answers.at(-1)?.bugRanges).toEqual([{ from: 3, to: 3 }]);
    expect(textOf(fixture)).not.toContain('Quitaste todas las marcas.');
  });

  it('asks for a mark before the review, then reviews and asks to submit', () => {
    buttonWithText('Revisar y entregar').click();
    fixture.detectChanges();
    expect(textOf(fixture)).toContain('Marcá al menos una línea antes de entregar.');
    expect(fixture.componentInstance.reviewing()).toBe(false);

    doubleClick(lineButtons()[2]);
    fixture.detectChanges();
    buttonWithText('Revisar y entregar').click();
    fixture.detectChanges();
    expect(textOf(fixture)).toContain('Revisá tu respuesta');
    expect(textOf(fixture)).toContain('Líneas marcadas (1): 3.');

    buttonWithText('Sí, entregar').click();
    expect(submitted).toBe(1);
    fixture.componentRef.setInput('submitting', true);
    fixture.detectChanges();
    fixture.componentRef.setInput('submitting', false);
    fixture.detectChanges();
    expect(fixture.componentInstance.reviewing()).toBe(false);
  });

  it('shows the grade, freezes the code and offers the way back', () => {
    fixture.componentRef.setInput('answer', { ...EMPTY_ANSWER, bugRanges: [{ from: 3, to: 3 }] });
    fixture.componentRef.setInput('submitted', true);
    fixture.componentRef.setInput('locked', true);
    fixture.componentRef.setInput('backLink', ['/roadmap/play', 'c-1', 's-1']);
    fixture.componentRef.setInput('result', {
      attemptId: 'a-1',
      status: 'GRADED',
      quality: 100,
      submittedAt: '2026-11-03T10:00:00Z',
      items: [{ itemId: 'bugs', correct: true }],
    });
    fixture.detectChanges();

    const text = textOf(fixture);
    expect(text).toContain('Respuesta entregada: 100/100');
    expect(text).toContain('Encontraste exactamente los bugs.');
    expect(text).toContain('Entregado');
    expect(lineButtons().every(button => button.disabled)).toBe(true);
    expect(
      elementOf(fixture).querySelector('a[href="/roadmap/play/c-1/s-1"]')?.textContent,
    ).toContain('Volver a la unidad');
  });

  it('once graded, leads on to the summary of the attempt and leaves the way back second', () => {
    fixture.componentRef.setInput('submitted', true);
    fixture.componentRef.setInput('locked', true);
    fixture.componentRef.setInput('backLink', ['/roadmap/play', 'c-1', 's-1']);
    fixture.componentRef.setInput('summaryLink', ['/attempts', 'a-1', 'review']);
    fixture.detectChanges();

    // Before the grade there is nothing to summarize.
    expect(elementOf(fixture).querySelector('a[href="/attempts/a-1/review"]')).toBeNull();

    fixture.componentRef.setInput('result', {
      attemptId: 'a-1',
      status: 'GRADED',
      quality: 100,
      submittedAt: '2026-11-03T10:00:00Z',
      items: [{ itemId: 'bugs', correct: true }],
    });
    fixture.detectChanges();

    const summary = elementOf(fixture).querySelector('a[href="/attempts/a-1/review"]');
    const back = elementOf(fixture).querySelector('a[href="/roadmap/play/c-1/s-1"]');
    expect(summary).not.toBeNull();
    expect(summary?.className).toContain('primary');
    expect(back?.className).toContain('secondary');
  });

  it('counts the blanks of a code completion and grades each one', () => {
    fixture.componentRef.setInput('type', ChallengeType.CodeCompletion);
    fixture.componentRef.setInput('source', 'int t = [[1]](8, 3);\nSystem.out.[[2]](t);');
    fixture.componentRef.setInput('blanks', [
      { blankId: 'call', number: 1, kind: 'OPTIONS', options: ['restar', 'sumar'] },
      { blankId: 'print', number: 2, kind: 'OPTIONS', options: ['print', 'println'] },
    ]);
    fixture.componentRef.setInput('answer', { bugRanges: [], blanks: { call: 'sumar' } });
    fixture.detectChanges();

    expect(textOf(fixture)).toContain('1 de 2 huecos');
    buttonWithText('Revisar y entregar').click();
    fixture.detectChanges();
    expect(textOf(fixture)).toContain('Huecos sin responder: 1.');

    fixture.componentRef.setInput('answer', {
      bugRanges: [],
      blanks: { call: 'sumar', print: 'print' },
    });
    fixture.componentRef.setInput('result', {
      attemptId: 'a-1',
      status: 'GRADED',
      quality: 50,
      submittedAt: null,
      items: [
        { itemId: 'call', correct: true },
        { itemId: 'print', correct: false },
      ],
    });
    fixture.componentRef.setInput('submitted', true);
    fixture.detectChanges();

    expect(textOf(fixture)).toContain('Respuesta entregada: 50/100');
    expect(textOf(fixture)).toContain('Acertaste 1 de 2 huecos.');
    expect(textOf(fixture)).toContain('Correcto');
    expect(textOf(fixture)).toContain('Incorrecto');
  });
});
