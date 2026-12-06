import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { GenericTextarea } from '@2026-p4-fe/ui';

import { provideEnglishI18n, provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { StudentAppeal } from '../../data-access/appeal.models';

import { QuestionAppealComponent } from './question-appeal.component';

const appeal = (overrides: Partial<StudentAppeal> = {}): StudentAppeal => ({
  appealId: 'ap-1',
  itemVersionId: 4,
  status: 'PENDING',
  reason: 'Mencioné los tres conceptos',
  previousPoints: 10,
  createdAt: '2026-10-24T12:00:00Z',
  ...overrides,
});

describe('QuestionAppealComponent (HU122)', () => {
  let fixture: ComponentFixture<QuestionAppealComponent>;
  const appealed = vi.fn();

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const text = (): string => host().textContent?.replace(/\s+/g, ' ') ?? '';
  const click = (label: string): void => {
    [...host().querySelectorAll('generic-button')]
      .find(element => element.textContent?.includes(label))
      ?.dispatchEvent(new Event('click'));
    fixture.detectChanges();
  };
  const typeReason = (value: string): void => {
    (
      fixture.debugElement.query(By.directive(GenericTextarea)).componentInstance as GenericTextarea
    ).value.set(value);
    fixture.detectChanges();
  };

  const render = (inputs: Record<string, unknown>): void => {
    fixture = TestBed.createComponent(QuestionAppealComponent);
    fixture.componentRef.setInput('scale', 100);
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.componentInstance.appealed.subscribe(appealed);
    fixture.detectChanges();
  };

  beforeEach(() => {
    appealed.mockReset();
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
  });

  it('offers to appeal only when the question can be appealed', () => {
    render({ canAppeal: false });

    expect(text()).not.toContain('Apelar esta nota');
  });

  it('opens a form for the reason and sends it trimmed', () => {
    render({ canAppeal: true });

    click('Apelar esta nota');
    typeReason('  Mencioné los tres conceptos  ');
    click('Enviar apelación');

    expect(appealed).toHaveBeenCalledExactlyOnceWith('Mencioné los tres conceptos');
  });

  it('puts the ghost cancel on the left of the primary send', () => {
    render({ canAppeal: true });
    click('Apelar esta nota');

    const buttons = [...host().querySelectorAll<HTMLElement>('.actions generic-button')];
    const labels = buttons.map(button => button.textContent?.trim());

    expect(labels).toEqual(['Cancelar', 'Enviar apelación']);
    expect(buttons[0].querySelector('button')?.classList.contains('tpi-btn-ghost')).toBe(true);
    expect(buttons[1].querySelector('button')?.classList.contains('tpi-btn-primary')).toBe(true);
  });

  it('does not send an appeal without a reason and says why', () => {
    render({ canAppeal: true });

    click('Apelar esta nota');
    click('Enviar apelación');

    expect(appealed).not.toHaveBeenCalled();
    expect(text()).toContain('Escribí el motivo de la apelación.');
  });

  it('does not send a reason over 1000 characters', () => {
    render({ canAppeal: true });

    click('Apelar esta nota');
    typeReason('a'.repeat(1001));
    click('Enviar apelación');

    expect(appealed).not.toHaveBeenCalled();
    expect(text()).toContain('hasta 1000 caracteres');
  });

  it('disables the form while the appeal is on its way', () => {
    render({ canAppeal: true, busy: true });

    click('Apelar esta nota');

    expect(text()).toContain('Enviando...');
  });

  it('moves the focus to the state of the appeal just sent', () => {
    render({ canAppeal: true });
    click('Apelar esta nota');
    typeReason('Mencioné los tres conceptos');

    fixture.componentRef.setInput('appeal', appeal());
    fixture.detectChanges();
    TestBed.tick();

    const outcome = host().querySelector('[data-outcome]');
    expect(outcome).not.toBeNull();
    expect(document.activeElement).toBe(outcome);
    expect(text()).not.toContain('Enviar apelación');
  });

  it('does not take the focus for an appeal that was already there', () => {
    render({ appeal: appeal() });
    TestBed.tick();

    expect(document.activeElement).not.toBe(host().querySelector('[data-outcome]'));
  });

  it('shows why the last appeal failed, even when it can no longer be appealed', () => {
    render({ canAppeal: false, errorMessage: 'El plazo para apelar venció el 01/10/2026.' });

    expect(text()).toContain('El plazo para apelar venció el 01/10/2026.');
    expect(text()).not.toContain('Apelar esta nota');
  });

  it('says a pending appeal was sent, with the reason as text', () => {
    render({ appeal: appeal({ reason: '<b>hola</b>' }) });

    expect(text()).toContain('Apelación enviada');
    expect(text()).toContain('<b>hola</b>');
    expect(host().querySelector('b')).toBeNull();
    expect(text()).not.toContain('Apelar esta nota');
  });

  it('says the grade was kept, with the answer of the teacher', () => {
    render({
      appeal: appeal({ status: 'UPHELD', teacherResponse: 'La respuesta no cubre el punto 2' }),
    });

    expect(text()).toContain('Se mantuvo tu nota');
    expect(text()).toContain('La respuesta no cubre el punto 2');
  });

  it('says the grade changed, from and to, in the scale of the content', () => {
    render({
      scale: 10,
      appeal: appeal({
        status: 'MODIFIED',
        previousPoints: 10,
        newPoints: 20,
        teacherResponse: 'Tenías razón',
      }),
    });

    expect(text()).toContain('Se modificó tu nota');
    expect(text()).toContain('de 1,00 a 2,00');
    expect(text()).toContain('Tenías razón');
  });

  it('writes the points with the separators of the language of the interface', () => {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({ providers: [provideEnglishI18n()] });
    render({
      scale: 10,
      appeal: appeal({ status: 'MODIFIED', previousPoints: 10, newPoints: 25 }),
    });

    expect(text()).toContain('1.00');
    expect(text()).toContain('2.50');
    expect(text()).not.toContain('1,00');
  });

  it('reads a status it does not know as under review, never as resolved', () => {
    render({ appeal: appeal({ status: 'FROM_THE_FUTURE', teacherResponse: 'x' }) });

    expect(text()).toContain('Apelación en revisión');
    expect(text()).not.toContain('Se modificó tu nota');
    expect(text()).not.toContain('Se mantuvo tu nota');
  });
});
