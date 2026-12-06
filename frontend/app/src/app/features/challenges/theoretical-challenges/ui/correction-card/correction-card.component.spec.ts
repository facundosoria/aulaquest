import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { GenericInput, GenericTextarea } from '@2026-p4-fe/ui';
import { describe, expect, it, vi } from 'vitest';
import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { CorrectionCardComponent } from './correction-card.component';

describe('CorrectionCardComponent', () => {
  it('presenta la nota previa y comunica la edición sin hacer lecturas ni mutaciones', () => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    const fixture = TestBed.createComponent(CorrectionCardComponent);
    fixture.componentRef.setInput('item', {
      correctionId: 'random-id',
      contentId: 'content-1',
      statement: 'Explique',
      instructions: null,
      rubric: null,
      points: 25,
      gradeScale: 10,
      answer: 'Una respuesta',
      currentScore: 0,
    });
    const grade = vi.fn();
    const reason = vi.fn();
    const settle = vi.fn();
    const history = vi.fn();
    fixture.componentInstance.gradeChange.subscribe(grade);
    fixture.componentInstance.reasonChange.subscribe(reason);
    fixture.componentInstance.settleRequested.subscribe(settle);
    fixture.componentInstance.historyRequested.subscribe(history);
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Nota previa: 0,00');
    (
      fixture.debugElement.query(By.directive(GenericInput)).componentInstance as GenericInput
    ).value.set('2,5');
    (
      fixture.debugElement.query(By.directive(GenericTextarea)).componentInstance as GenericTextarea
    ).value.set('Motivo suficiente');
    const buttons = [...(fixture.nativeElement as HTMLElement).querySelectorAll('generic-button')];
    buttons
      .find(button => button.textContent?.includes('Asentar nota'))
      ?.dispatchEvent(new Event('click'));
    buttons
      .find(button => button.textContent?.includes('Historial'))
      ?.dispatchEvent(new Event('click'));
    expect(grade).toHaveBeenCalledWith('2,5');
    expect(reason).toHaveBeenCalledWith('Motivo suficiente');
    expect(settle).toHaveBeenCalledOnce();
    expect(history).toHaveBeenCalledOnce();
  });

  it('se marca como asentada y lo dice junto al botón mientras dura la confirmación', () => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    const fixture = TestBed.createComponent(CorrectionCardComponent);
    fixture.componentRef.setInput('item', {
      correctionId: 'random-id',
      contentId: 'content-1',
      statement: 'Explique',
      instructions: null,
      rubric: null,
      points: 25,
      gradeScale: 10,
      answer: 'Una respuesta',
      currentScore: 5,
    });
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    expect((fixture.nativeElement as HTMLElement).classList.contains('is-confirmed')).toBe(false);
    expect(host.querySelector('.confirmed')?.textContent?.trim()).toBe('');

    fixture.componentRef.setInput('confirmed', true);
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).classList.contains('is-confirmed')).toBe(true);
    expect(host.querySelector('.confirmed[role="status"]')?.textContent).toContain('Nota asentada');
  });
});
