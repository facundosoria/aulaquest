import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';

import { NotificationTrigger } from '../../data-access/notification-trigger.models';
import { TriggerStatusDialogComponent } from './trigger-status-dialog.component';

describe('TriggerStatusDialogComponent', () => {
  let component: TriggerStatusDialogComponent;
  let fixture: ComponentFixture<TriggerStatusDialogComponent>;
  let compiled: HTMLElement;

  const normalActiveTrigger: NotificationTrigger = {
    triggerId: 'DESAFIO_VENCIDO',
    triggerName: 'Aviso de Desafío Vencido',
    templateId: 'TPL_DESAFIO',
    status: 'ACTIVO',
    channel: 'IN_APP',
    systemRequired: false,
  };

  const mandatoryActiveTrigger: NotificationTrigger = {
    triggerId: 'VENCIMIENTO_CONSERVACION',
    triggerName: 'Vencimiento Legal y Conservación',
    templateId: 'TPL_LEGAL',
    status: 'ACTIVO',
    channel: 'IN_APP',
    systemRequired: true,
  };

  const normalInactiveTrigger: NotificationTrigger = {
    triggerId: 'RANKING_ALERTA',
    triggerName: 'Alerta Ranking',
    templateId: 'TPL_RANKING',
    status: 'INACTIVO',
    channel: 'IN_APP',
    systemRequired: false,
  };

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [TriggerStatusDialogComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(TriggerStatusDialogComponent);
    component = fixture.componentInstance;
  });

  describe('Normal active trigger deactivation', () => {
    beforeEach(() => {
      fixture.componentRef.setInput('trigger', normalActiveTrigger);
      fixture.detectChanges();
      compiled = fixture.nativeElement as HTMLElement;
    });

    it('displays deactivation title and target status INACTIVO', () => {
      expect(component.isDeactivating()).toBe(true);
      expect(component.targetStatus()).toBe('INACTIVO');
      expect(compiled.querySelector('generic-modal h2')?.textContent).toContain(
        '¿Pausar el disparador?',
      );
    });

    it('blocks submission when modificationReason is empty or whitespace', () => {
      let confirmedEmitted = false;
      component.confirmed.subscribe(() => (confirmedEmitted = true));

      component.form.controls.modificationReason.setValue('   ');
      component.onConfirm();

      expect(component.form.invalid).toBe(true);
      expect(confirmedEmitted).toBe(false);
    });

    it('emits confirmed with trimmed reason on valid submission', () => {
      let emittedReason = '';
      component.confirmed.subscribe(reason => (emittedReason = reason));

      component.form.controls.modificationReason.setValue(' Revisión pedagógica del aviso ');
      component.onConfirm();

      expect(emittedReason).toBe('Revisión pedagógica del aviso');
    });

    it('emits cancelled on cancel click', () => {
      let cancelledEmitted = false;
      component.cancelled.subscribe(() => (cancelledEmitted = true));

      component.onCancel();
      expect(cancelledEmitted).toBe(true);
    });

    it('confirms from the footer button with the reason typed in the kit textarea', () => {
      let emittedReason = '';
      component.confirmed.subscribe(reason => (emittedReason = reason));

      fixture.debugElement
        .query(By.css('generic-textarea'))
        .triggerEventHandler('valueChange', 'Pausa por mantenimiento');
      Array.from(compiled.querySelectorAll<HTMLButtonElement>('generic-modal footer button'))
        .find(button => button.textContent?.includes('Confirmar desactivación'))
        ?.click();

      expect(emittedReason).toBe('Pausa por mantenimiento');
    });
  });

  describe('Mandatory trigger protection (systemRequired = true)', () => {
    beforeEach(() => {
      fixture.componentRef.setInput('trigger', mandatoryActiveTrigger);
      fixture.detectChanges();
      compiled = fixture.nativeElement as HTMLElement;
    });

    it('identifies systemRequired deactivation as blocked', () => {
      expect(component.isBlockedBySystem()).toBe(true);
      const callout = compiled.querySelector('.warning-callout');
      expect(callout).not.toBeNull();
      expect(callout?.textContent).toContain('obligatorio por política del sistema');
    });

    it('prevents confirmation emission when blocked by system', () => {
      let confirmedEmitted = false;
      component.confirmed.subscribe(() => (confirmedEmitted = true));

      component.form.controls.modificationReason.setValue('Intento de desactivar');
      component.onConfirm();

      expect(confirmedEmitted).toBe(false);
    });
  });

  describe('Inactive trigger activation', () => {
    beforeEach(() => {
      fixture.componentRef.setInput('trigger', normalInactiveTrigger);
      fixture.detectChanges();
      compiled = fixture.nativeElement as HTMLElement;
    });

    it('displays activation title and target status ACTIVO', () => {
      expect(component.isDeactivating()).toBe(false);
      expect(component.targetStatus()).toBe('ACTIVO');
      expect(compiled.querySelector('generic-modal h2')?.textContent).toContain(
        '¿Activar el disparador?',
      );
    });
  });

  describe('T19 Accessibility & Keyboard Navigation', () => {
    beforeEach(() => {
      fixture.componentRef.setInput('trigger', normalActiveTrigger);
      fixture.detectChanges();
      compiled = fixture.nativeElement as HTMLElement;
    });

    it('exposes correct dialog semantics and ARIA attributes', () => {
      const dialog = compiled.querySelector('generic-modal [role="dialog"]');
      expect(dialog).not.toBeNull();
      expect(dialog?.getAttribute('aria-modal')).toBe('true');
      expect(dialog?.getAttribute('aria-label')).toBe('¿Pausar el disparador?');
    });

    it('associates textarea with required and aria-invalid upon error', () => {
      const textarea = compiled.querySelector<HTMLTextAreaElement>('generic-textarea textarea')!;
      expect(textarea.required).toBe(true);

      // Confirming with no reason shows the error on the field
      Array.from(compiled.querySelectorAll<HTMLButtonElement>('generic-modal footer button'))
        .find(button => button.textContent?.includes('Confirmar desactivación'))
        ?.click();
      fixture.detectChanges();

      expect(textarea.getAttribute('aria-invalid')).toBe('true');
      const errorId = textarea.getAttribute('aria-describedby');
      expect(compiled.querySelector(`#${errorId}`)?.textContent).toContain(
        'El motivo del cambio de estado es obligatorio para auditoría.',
      );
    });

    it('shows a failed change inside, keeping the reason typed, and blocks closing while sending', () => {
      component.onReasonChange('Pausa temporal');
      fixture.componentRef.setInput('submitting', true);
      fixture.detectChanges();
      let cancelledEmitted = false;
      component.cancelled.subscribe(() => (cancelledEmitted = true));
      component.onCancel();
      expect(cancelledEmitted).toBe(false);

      fixture.componentRef.setInput('submitting', false);
      fixture.componentRef.setInput('error', 'No pudimos cambiar el estado del disparador.');
      fixture.detectChanges();

      expect(compiled.querySelector('generic-callout')?.textContent).toContain(
        'No pudimos cambiar el estado del disparador.',
      );
      expect(component.form.controls.modificationReason.value).toBe('Pausa temporal');
    });

    it('cancels dialog when the modal closes (Escape, close button or backdrop)', () => {
      let cancelledEmitted = false;
      component.cancelled.subscribe(() => (cancelledEmitted = true));

      fixture.debugElement.query(By.css('generic-modal')).triggerEventHandler('closed');

      expect(cancelledEmitted).toBe(true);
    });
  });
});
