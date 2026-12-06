import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { IntegrityResolutionAction } from '../../data-access/integrity-resolution.models';

import { IntegrityFlagActionsComponent } from './integrity-flag-actions.component';

describe('IntegrityFlagActionsComponent (HU116)', () => {
  let fixture: ComponentFixture<IntegrityFlagActionsComponent>;
  let emitted: { action: IntegrityResolutionAction; reason: string | null }[];

  const REASON = 'El alumno pegó el enunciado completo';

  const render = (status: 'OPEN' | 'CONTACTED' | 'CONFIRMED' = 'OPEN'): HTMLElement => {
    fixture = TestBed.createComponent(IntegrityFlagActionsComponent);
    fixture.componentRef.setInput('flag', { flagId: 'flag-9', status });
    emitted = [];
    fixture.componentInstance.resolveRequested.subscribe(decision => emitted.push(decision));
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  };

  const buttonWith = (host: HTMLElement, text: string): HTMLButtonElement =>
    Array.from(host.querySelectorAll('button')).find(candidate =>
      candidate.textContent?.trim().includes(text),
    )!;

  const dialog = (host: HTMLElement): HTMLElement | null =>
    host.querySelector('[role="alertdialog"]');

  // Two renders: the modal closes on confirm, and a refused annulment reopens it after the next render.
  const confirmDialog = (host: HTMLElement): void => {
    buttonWith(dialog(host)!, 'Confirmar').click();
    fixture.detectChanges();
    fixture.detectChanges();
  };

  // What the page does while a decision is on its way: it flips `busy` and, on failure, sets `errorKey`.
  const page = (busy: boolean, errorKey: string | null = null): void => {
    fixture.componentRef.setInput('busy', busy);
    fixture.componentRef.setInput('errorKey', errorKey);
    fixture.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
  });

  it('offers the three decisions in a labelled group while the alert is open', () => {
    const host = render();

    const group = host.querySelector('[role="group"]')!;
    expect(group.getAttribute('aria-label')).toBe('Resolver la alerta de integridad');
    expect(buttonWith(host, 'Descartar')).toBeTruthy();
    expect(buttonWith(host, 'Anular pregunta')).toBeTruthy();
    expect(buttonWith(host, 'Anular intento')).toBeTruthy();
  });

  it('shows only the decisions the host asks for, named after their subject', () => {
    fixture = TestBed.createComponent(IntegrityFlagActionsComponent);
    fixture.componentRef.setInput('flag', { flagId: 'flag-9', status: 'OPEN' });
    fixture.componentRef.setInput('decisions', ['DISMISS']);
    fixture.componentRef.setInput('subject', 'Pegado desde afuera');
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;

    const buttons = host.querySelectorAll('button');
    expect(buttons.length).toBe(1);
    expect(buttons[0].getAttribute('aria-label')).toBe('Descartar: Pegado desde afuera');
  });

  it('offers the decisions while the alert is contacted too', () => {
    const host = render('CONTACTED');

    expect(buttonWith(host, 'Descartar')).toBeTruthy();
  });

  it('shows no decision once the alert is already resolved (409 avoided in the UI)', () => {
    const host = render('CONFIRMED');

    expect(host.querySelector('button')).toBeNull();
    expect(host.textContent).toContain('Esta alerta ya fue resuelta.');
  });

  it('dismissing confirms first and emits the decision with no reason when none is typed', () => {
    const host = render();

    buttonWith(host, 'Descartar').click();
    fixture.detectChanges();
    expect(dialog(host)?.textContent).toContain('¿Descartar esta alerta?');
    expect(dialog(host)?.textContent).toContain('La nota no cambia.');
    confirmDialog(host);

    expect(emitted).toEqual([{ action: 'DISMISS', reason: null }]);
  });

  it('annulling asks for a reason and emits nothing without one', () => {
    const host = render();

    buttonWith(host, 'Anular pregunta').click();
    fixture.detectChanges();
    expect(dialog(host)?.textContent).toContain('¿Anular la pregunta?');
    confirmDialog(host);

    expect(emitted).toEqual([]);
    expect(dialog(host)?.textContent).toContain(
      'Para anular, escribí un motivo de al menos 10 caracteres.',
    );
  });

  it('annulling with a reason under 10 characters is refused, as the back does', () => {
    const host = render();
    buttonWith(host, 'Anular intento').click();
    fixture.detectChanges();
    fixture.componentInstance.reason.set('   corto   ');

    confirmDialog(host);

    expect(emitted).toEqual([]);
  });

  it('clears the reason error once the typed reason is valid (H-58)', () => {
    const host = render();
    buttonWith(host, 'Anular pregunta').click();
    fixture.detectChanges();
    confirmDialog(host);
    expect(dialog(host)?.textContent).toContain(
      'Para anular, escribí un motivo de al menos 10 caracteres.',
    );

    fixture.componentInstance.onReasonChange('x'.repeat(66));
    fixture.detectChanges();

    expect(dialog(host)?.textContent).not.toContain(
      'Para anular, escribí un motivo de al menos 10 caracteres.',
    );
  });

  it('annulling a question emits the trimmed reason', () => {
    const host = render();
    buttonWith(host, 'Anular pregunta').click();
    fixture.detectChanges();
    fixture.componentInstance.reason.set(`   ${REASON}   `);

    confirmDialog(host);

    expect(emitted).toEqual([{ action: 'ANNUL_ITEM', reason: REASON }]);
  });

  it('annulling the whole attempt emits ANNUL_ATTEMPT with the reason', () => {
    const host = render();
    buttonWith(host, 'Anular intento').click();
    fixture.detectChanges();
    fixture.componentInstance.reason.set(REASON);

    confirmDialog(host);

    expect(emitted).toEqual([{ action: 'ANNUL_ATTEMPT', reason: REASON }]);
  });

  it('cancelling the dialog emits nothing and keeps the decisions', () => {
    const host = render();
    buttonWith(host, 'Anular pregunta').click();
    fixture.detectChanges();

    buttonWith(dialog(host)!, 'Cancelar').click();
    fixture.detectChanges();

    expect(emitted).toEqual([]);
    expect(buttonWith(host, 'Descartar')).toBeTruthy();
  });

  it('disables the decisions while the page sends one', () => {
    const host = render();

    page(true);

    expect(buttonWith(host, 'Descartar').disabled).toBe(true);
    expect(buttonWith(host, 'Anular pregunta').disabled).toBe(true);
    expect(buttonWith(host, 'Anular intento').disabled).toBe(true);
  });

  it('closes the dialog when the page finishes the decision without an error', () => {
    const host = render();
    buttonWith(host, 'Descartar').click();
    fixture.detectChanges();
    confirmDialog(host);
    page(true);

    page(false);

    expect(fixture.componentInstance.open()).toBe(false);
    expect(host.querySelector('.integrity-failure')).toBeNull();
  });

  it('shows the message the page gives for a failure and keeps the dialog closed', () => {
    const host = render();
    buttonWith(host, 'Descartar').click();
    fixture.detectChanges();
    confirmDialog(host);
    page(true);

    page(false, 'integrityResolution.errors.conflict');

    expect(host.querySelector('.integrity-failure')?.textContent).toContain(
      'La alerta no se puede resolver en este estado.',
    );
    expect(fixture.componentInstance.open()).toBe(false);
  });

  it('preserves the reason when the same failed decision is opened again and associates its error', () => {
    const host = render();
    buttonWith(host, 'Anular pregunta').click();
    fixture.detectChanges();
    fixture.componentInstance.reason.set(REASON);
    confirmDialog(host);
    page(true);
    page(false, 'integrityResolution.errors.invalid');
    buttonWith(host, 'Anular pregunta').click();
    fixture.detectChanges();
    expect(fixture.componentInstance.reason()).toBe(REASON);
    const textarea = host.querySelector('textarea');
    expect(textarea?.value).toBe(REASON);
    expect(textarea?.getAttribute('aria-invalid')).toBe('true');
    expect(textarea?.getAttribute('aria-describedby')).toBeTruthy();
  });
});
