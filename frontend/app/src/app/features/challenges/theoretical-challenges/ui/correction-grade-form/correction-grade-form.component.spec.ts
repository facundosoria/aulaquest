import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { CorrectionGradeFormComponent } from './correction-grade-form.component';

describe('CorrectionGradeFormComponent', () => {
  let fixture: ComponentFixture<CorrectionGradeFormComponent>;
  let typed: string[];
  let settled: number;

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const buttonWith = (text: string): HTMLButtonElement | undefined =>
    Array.from(host().querySelectorAll('button')).find(button =>
      button.textContent?.trim().includes(text),
    );

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    fixture = TestBed.createComponent(CorrectionGradeFormComponent);
    fixture.componentRef.setInput('max', '40,00');
    fixture.componentRef.setInput('maxFeedbackLength', 2000);
    typed = [];
    settled = 0;
    fixture.componentInstance.gradeChange.subscribe(value => typed.push(value));
    fixture.componentInstance.settle.subscribe(() => settled++);
    fixture.detectChanges();
  });

  it('shows the maximum next to the grade field', () => {
    expect(host().querySelector('.grade-row')?.textContent).toContain('/ 40,00');
  });

  it('sends the grade the professor types', () => {
    const input = host().querySelector<HTMLInputElement>('.grade-field input')!;
    input.value = '35,50';
    input.dispatchEvent(new Event('input', { bubbles: true }));

    expect(typed).toEqual(['35,50']);
  });

  it('offers no grade shortcuts: the professor types the grade', () => {
    expect(buttonWith('Mitad')).toBeUndefined();
    expect(buttonWith('Máximo')).toBeUndefined();
    expect(host().querySelector('.grade-row button')).toBeNull();
  });

  it('settles when the grade field is submitted with Enter', () => {
    host()
      .querySelector('form')!
      .dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }));

    expect(settled).toBe(1);
  });

  it('does not settle on submit while another grade is on its way', () => {
    fixture.componentRef.setInput('busy', true);
    fixture.detectChanges();

    host()
      .querySelector('form')!
      .dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }));

    expect(settled).toBe(0);
  });

  it('labels the grade field visibly, with its maximum beside the value', () => {
    const label = host().querySelector('.grade-field label')!;

    expect(label.textContent).toContain('Nota');
    expect(host().querySelector('.grade-field')?.textContent).toContain('/ 40,00');
  });

  it('titles the card and says the student reads the feedback', () => {
    expect(host().querySelector('.form-title')?.textContent).toContain('Tu corrección');
    expect(host().querySelector('.feedback-seen')?.textContent).toContain('La ve el alumno');
    expect(host().textContent).not.toContain('Ctrl + Enter');
  });

  it('puts the grade first, then the feedback, the reason and the save button', () => {
    fixture.componentRef.setInput('settled', true);
    fixture.componentRef.setInput('historyAvailable', true);
    fixture.detectChanges();
    const follows = (a: string, b: string): boolean =>
      !!(
        host().querySelector(a)!.compareDocumentPosition(host().querySelector(b)!) &
        Node.DOCUMENT_POSITION_FOLLOWING
      );

    expect(follows('.grade-field input', '.feedback-row textarea')).toBe(true);
    expect(follows('.feedback-row textarea', '.reason-row textarea')).toBe(true);
    expect(follows('.reason-row textarea', '.save-button')).toBe(true);
    expect(follows('.save-button', '.history-button')).toBe(true);
  });

  it('saves with the primary button, full width, and offers the history as a ghost one', () => {
    fixture.componentRef.setInput('historyAvailable', true);
    fixture.detectChanges();

    const save = host().querySelector('.save-button button')!;
    const history = host().querySelector('.history-button button')!;

    expect(save.classList.contains('tpi-btn-primary')).toBe(true);
    expect(save.classList.contains('tpi-btn-block')).toBe(true);
    expect(history.classList.contains('tpi-btn-ghost')).toBe(true);
  });

  it('asks for a reason only when the answer already has a grade', () => {
    expect(host().textContent).not.toContain('Motivo');

    fixture.componentRef.setInput('settled', true);
    fixture.detectChanges();

    expect(host().querySelectorAll('textarea').length).toBe(2);
  });
});
