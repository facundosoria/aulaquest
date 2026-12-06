import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { GenericButton, GenericCallout } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { EvaluatorChangeNotice } from '../../data-access/evaluator-change-notice-api';
import { EvaluatorChangeNoticeComponent } from './evaluator-change-notice.component';

const NOTICE: EvaluatorChangeNotice = {
  kept_deployment_id: 'd4',
  kept_model: 'claude-sonnet-5-5',
  offered_deployment_id: 'd5',
  offered_model: 'gpt-4.1',
  created_at: '2026-11-06T12:00:00Z',
};

describe('EvaluatorChangeNoticeComponent', () => {
  let fixture: ComponentFixture<EvaluatorChangeNoticeComponent>;
  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const text = (): string => (host().textContent ?? '').replace(/\s+/g, ' ');
  const buttons = (): GenericButton[] =>
    fixture.debugElement
      .queryAll(By.directive(GenericButton))
      .map(button => button.componentInstance as GenericButton);
  const buttonHosts = (): HTMLElement[] =>
    fixture.debugElement
      .queryAll(By.directive(GenericButton))
      .map(button => button.nativeElement as HTMLElement);

  function render(inputs: Record<string, unknown> = {}): void {
    TestBed.configureTestingModule({
      imports: [EvaluatorChangeNoticeComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(EvaluatorChangeNoticeComponent);
    fixture.componentRef.setInput('notice', NOTICE);
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
  }

  describe('for a teacher who can decide', () => {
    beforeEach(() => render({ canDecide: true }));

    it('says which model the admin set and which one the course keeps, in bold', () => {
      expect(text()).toContain('El administrador cambió el modelo evaluador. Se ofrece:');
      expect(text()).toContain('Tu curso sigue con:');
      const bold = Array.from(host().querySelectorAll('strong')).map(item => item.textContent);
      expect(bold).toEqual(['Evaluador nuevo.', 'Evaluador actual.']);
    });

    it('is an informative callout, not an alert', () => {
      const callout = fixture.debugElement.query(By.directive(GenericCallout))
        .componentInstance as GenericCallout;
      expect(callout.tone()).toBe('info');
    });

    it('offers to keep the current model or to switch and calibrate', () => {
      const labels = buttonHosts().map(button => button.textContent?.trim());
      expect(labels).toEqual(['Mantener Evaluador actual', 'Pasar a Evaluador nuevo y calibrar']);
      expect(text()).toContain(
        'el curso sigue corrigiendo con Evaluador actual hasta que actives la calibración nueva',
      );
    });

    it('ties the switch button to the sentence about the model in use until activation', () => {
      const hint = host().querySelector('.hint');
      expect(hint?.id).toBeTruthy();
      expect(buttons()[1].ariaDescribedBy()).toBe(hint?.id);
    });

    it('emits the decision of each button', () => {
      const keep = vi.fn();
      const switchModel = vi.fn();
      fixture.componentInstance.keep.subscribe(keep);
      fixture.componentInstance.switchModel.subscribe(switchModel);
      const [keepButton, switchButton] = host().querySelectorAll('generic-button button');

      (keepButton as HTMLButtonElement).click();
      (switchButton as HTMLButtonElement).click();

      expect(keep).toHaveBeenCalledTimes(1);
      expect(switchModel).toHaveBeenCalledTimes(1);
    });
  });

  it('disables both buttons while a decision is saved and says so on the one pressed', () => {
    render({ canDecide: true, busy: 'SWITCH' });
    expect(buttons().every(button => button.disabled())).toBe(true);
    expect(buttonHosts()[1].textContent?.trim()).toBe('Guardando…');
    expect(buttonHosts()[0].textContent?.trim()).toBe('Mantener Evaluador actual');
  });

  it('shows a refused decision as an error next to the notice', () => {
    render({ canDecide: true, error: 'calibrationFlow.notice.errors.forbidden' });
    const callouts = fixture.debugElement
      .queryAll(By.directive(GenericCallout))
      .map(item => item.componentInstance as GenericCallout);
    expect(callouts.map(callout => callout.tone())).toEqual(['info', 'danger']);
    expect(text()).toContain('No tenés permiso para cambiar el modelo evaluador de este curso.');
  });

  it('only informs a read-only teacher: no buttons', () => {
    render({ canDecide: false });
    expect(buttons()).toHaveLength(0);
    expect(text()).toContain('Tu curso sigue con:');
    expect(text()).toContain('Solo un profesor que puede editar el curso elige');
  });
});
