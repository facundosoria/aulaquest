import { ComponentFixture, TestBed } from '@angular/core/testing';

import { describe, expect, it } from 'vitest';

import { provideSystemSettingsTesting } from '../../../../../core/config/system-settings/system-settings.testing';
import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import {
  RectificationPublishDecision,
  RectificationPublishModalComponent,
} from './rectification-publish-modal.component';

const render = (
  patch: Record<string, unknown> = {},
): {
  fixture: ComponentFixture<RectificationPublishModalComponent>;
  decisions: RectificationPublishDecision[];
} => {
  TestBed.configureTestingModule({
    imports: [RectificationPublishModalComponent],
    providers: [provideSystemSettingsTesting(), provideSpanishI18n()],
  });
  const fixture = TestBed.createComponent(RectificationPublishModalComponent);
  const inputs: Record<string, unknown> = { open: true, hasScoreEdits: true, ...patch };
  for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
  const decisions: RectificationPublishDecision[] = [];
  fixture.componentInstance.published.subscribe(decision => decisions.push(decision));
  fixture.detectChanges();
  return { fixture, decisions };
};

describe('RectificationPublishModalComponent', () => {
  it('demands a reason of its own when scores change', () => {
    const { fixture, decisions } = render();
    const component = fixture.componentInstance;

    expect(component.canConfirm()).toBe(false);
    component.confirm();
    expect(decisions).toHaveLength(0);
    expect(component.reasonError()).toBe('required');

    component.setReason('  Faltaba un caso de prueba  ');
    expect(component.canConfirm()).toBe(true);
    component.confirm();
    expect(decisions).toEqual([{ reason: 'Faltaba un caso de prueba', minimumsWaived: false }]);
  });

  it('asks for no reason when only explanations change', () => {
    const { fixture, decisions } = render({ hasScoreEdits: false });

    expect(document.body.textContent).not.toContain('Motivo de la rectificación');
    fixture.componentInstance.confirm();
    expect(decisions).toEqual([{ reason: '', minimumsWaived: false }]);
  });

  it('asks a destructive confirmation when the rectification leaves a minimum unmet', () => {
    const { fixture, decisions } = render({ belowMinimum: true });
    const component = fixture.componentInstance;
    component.setReason('Motivo');

    component.confirm();
    expect(component.confirming()).toBe('belowMinimum');
    expect(decisions).toHaveLength(0);

    component.onConfirmCancelled();
    expect(decisions).toHaveLength(0);

    component.confirm();
    component.onConfirmed();
    expect(decisions).toEqual([{ reason: 'Motivo', minimumsWaived: false }]);
  });

  it('offers the waiver only when the attempt failed a minimum, and confirms it instead', () => {
    const met = render({ requiredMinimumsMet: true });
    expect(met.fixture.componentInstance.minimumsFailed()).toBe(false);
    TestBed.resetTestingModule();

    const { fixture, decisions } = render({ requiredMinimumsMet: false, belowMinimum: true });
    const component = fixture.componentInstance;
    expect(document.body.textContent).toContain(
      'Aprobar aunque no cumpla los mínimos obligatorios',
    );
    component.setReason('Aprobado por excepción');
    component.waiverChecked.set(true);

    component.confirm();
    expect(component.confirming()).toBe('waiver');
    component.onConfirmed();
    expect(decisions).toEqual([{ reason: 'Aprobado por excepción', minimumsWaived: true }]);
  });

  it('does not ask the unmet-minimum confirmation when the minimums are met', () => {
    const { fixture, decisions } = render({ belowMinimum: false });
    fixture.componentInstance.setReason('Motivo');

    fixture.componentInstance.confirm();

    expect(fixture.componentInstance.confirming()).toBeNull();
    expect(decisions).toHaveLength(1);
  });

  it('warns when the explanations link draft comments, and not by default', () => {
    const { fixture } = render({ linksDraftComments: true });
    expect(document.body.textContent).toContain('todavía están en borrador');
    fixture.destroy();
    TestBed.resetTestingModule();
    render();
    expect(document.body.textContent).not.toContain('todavía están en borrador');
  });

  it('sums up what is published and says what the automatic correction gave', () => {
    render({ summary: ['Nota final: 80'], aiGrade: 70 });

    expect(document.body.textContent).toContain('Nota final: 80');
    expect(document.body.textContent).toContain('La corrección automática le puso 70');
    expect(document.body.textContent).toContain('el alumno no lo ve');
  });
});
