import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { Observable, of, throwError } from 'rxjs';
import { vi } from 'vitest';

import { I18nPort } from '../../../../core/i18n';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import {
  ApiError,
  ProblemDetails,
  problemSlug,
  resolveErrorMessage,
} from '../../../../core/models/problem-details.model';

import {
  CreateNotificationTriggerRequest,
  NotificationTrigger,
  UpdateNotificationTriggerRequest,
} from '../../data-access/notification-trigger.models';
import { NotificationTriggerService } from '../../data-access/notification-trigger.service';
import { TriggerFormModalComponent } from './trigger-form-modal.component';

/** A coded failure as the interceptor delivers it: an ApiError with the text of `errors.byCode`. */
function codedError(code: string): ApiError {
  const problem: ProblemDetails = {
    type: 'about:blank',
    title: 'Bad request',
    status: 400,
    detail: 'internal detail',
    instance: '/',
    requestId: 'r',
    code,
  };
  return new ApiError(
    problem,
    null,
    resolveErrorMessage(TestBed.inject(I18nPort), problem, problemSlug(problem)),
  );
}

class NotificationTriggerServiceStub {
  createPayload: CreateNotificationTriggerRequest | null = null;
  updateId = '';
  updatePayload: UpdateNotificationTriggerRequest | null = null;
  shouldFail = false;
  failureMessage = 'El identificador de disparador ya existe.';
  failureCode?: string;
  failureError: unknown = null;
  /** When set, the failure the interceptor would hand over (an `ApiError`). */
  failure?: unknown;

  createTrigger(payload: CreateNotificationTriggerRequest): Observable<NotificationTrigger> {
    this.createPayload = payload;
    if (this.failure) {
      return throwError(() => this.failure);
    }
    if (this.shouldFail) {
      if (this.failureError) return throwError(() => this.failureError);
      return throwError(() => ({
        error: { message: this.failureMessage },
        status: 409,
      }));
    }
    return of({
      triggerId: payload.triggerId,
      triggerName: payload.triggerName,
      templateId: payload.templateId,
      status: 'ACTIVO',
      channel: 'IN_APP',
      systemRequired: false,
    });
  }

  updateTrigger(
    triggerId: string,
    payload: UpdateNotificationTriggerRequest,
  ): Observable<NotificationTrigger> {
    this.updateId = triggerId;
    this.updatePayload = payload;
    if (this.failure) {
      return throwError(() => this.failure);
    }
    if (this.shouldFail) {
      if (this.failureError) return throwError(() => this.failureError);
      return throwError(() => ({
        error: { message: this.failureMessage },
        status: 400,
      }));
    }
    return of({
      triggerId,
      triggerName: '',
      templateId: payload.templateId ?? '',
      status: payload.status ?? 'ACTIVO',
      channel: 'IN_APP',
      systemRequired: false,
    });
  }
}

/** The failure as the auth interceptor hands it over for a `problem+json` answer. */
function apiError(status: number, type: string, code?: string): ApiError {
  const problem: ProblemDetails = {
    type: `https://tpi.utn.edu.ar/errors/${type}`,
    title: 'Backend title',
    status,
    detail: 'Trigger 3fa85f64-5717-4562-b3fc-2c963f66afa6 failed in TriggerService',
    instance: '/api/admin/notification-triggers',
    requestId: 'req-1',
    ...(code ? { code } : {}),
  };
  return new ApiError(problem, problemSlug(problem));
}

describe('TriggerFormModalComponent', () => {
  let component: TriggerFormModalComponent;
  let fixture: ComponentFixture<TriggerFormModalComponent>;
  let compiled: HTMLElement;
  let serviceStub: NotificationTriggerServiceStub;

  beforeEach(async () => {
    serviceStub = new NotificationTriggerServiceStub();

    await TestBed.configureTestingModule({
      imports: [TriggerFormModalComponent],
      providers: [
        provideSpanishI18n(),
        { provide: NotificationTriggerService, useValue: serviceStub },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(TriggerFormModalComponent);
    component = fixture.componentInstance;
  });

  describe('CREATE mode', () => {
    beforeEach(() => {
      fixture.componentRef.setInput('mode', 'create');
      fixture.componentRef.setInput('trigger', null);
      fixture.detectChanges();
      compiled = fixture.nativeElement as HTMLElement;
    });

    it('initializes form with enabled triggerId and default status/channel', () => {
      expect(component.form.controls.triggerId.enabled).toBe(true);
      expect(component.form.controls.status.value).toBe('ACTIVO');
      expect(component.form.controls.channel.value).toBe('IN_APP');
    });

    it('ties the save button to the form as its submit button, so Enter submits', () => {
      const form = compiled.querySelector<HTMLFormElement>('form#trigger-form');
      const save = compiled.querySelector<HTMLButtonElement>('button[type="submit"]');

      expect(form).not.toBeNull();
      expect(save?.getAttribute('form')).toBe('trigger-form');
      expect(save?.form).toBe(form);

      const submitted = vi.spyOn(component, 'onSubmit');
      form!.dispatchEvent(new Event('submit', { cancelable: true }));
      expect(submitted).toHaveBeenCalled();
    });

    it('blocks submission when mandatory fields are missing and marks them as touched', () => {
      component.onSubmit();

      expect(component.form.invalid).toBe(true);
      expect(component.form.controls.triggerId.touched).toBe(true);
      expect(component.form.controls.triggerName.touched).toBe(true);
      expect(component.form.controls.modificationReason.touched).toBe(true);
      expect(serviceStub.createPayload).toBeNull();
    });

    it('rejects triggerId that does not comply with UPPER_SNAKE_CASE', () => {
      component.form.controls.triggerId.setValue('desafio nuevo');
      expect(component.form.controls.triggerId.hasError('pattern')).toBe(true);

      component.form.controls.triggerId.setValue('DESAFIO-NUEVO');
      expect(component.form.controls.triggerId.hasError('pattern')).toBe(true);

      component.form.controls.triggerId.setValue('DESAFIO_RECORDATORIO_24H');
      expect(component.form.controls.triggerId.hasError('pattern')).toBe(false);
    });

    it('rejects whitespace-only values in name, template and reason', () => {
      component.form.controls.triggerName.setValue('   ');
      component.form.controls.templateId.setValue('   ');
      component.form.controls.modificationReason.setValue('   ');

      expect(component.form.controls.triggerName.hasError('pattern')).toBe(true);
      expect(component.form.controls.templateId.hasError('pattern')).toBe(true);
      expect(component.form.controls.modificationReason.hasError('pattern')).toBe(true);
    });

    it('does not offer status or channel, because Notifications creates every trigger ACTIVO on IN_APP', () => {
      expect(compiled.querySelector('.field-status')).toBeNull();
      expect(compiled.querySelector('.field-channel')).toBeNull();
      expect(compiled.querySelector('.create-defaults-hint')?.textContent).toContain(
        'se crea activo',
      );
    });

    it('submits valid CREATE form with the contract fields only, trims strings, and emits saved output', () => {
      let savedEmitted = false;
      component.saved.subscribe(() => (savedEmitted = true));

      component.form.setValue({
        triggerId: 'DESAFIO_EXPIRADO',
        triggerName: ' Aviso de vencimiento ',
        templateId: ' TPL_EXPIRA ',
        status: 'ACTIVO',
        channel: 'IN_APP',
        modificationReason: ' Alta inicial institucional ',
      });

      component.onSubmit();

      // Notifications reads the audit text as `reason` and ignores status and channel on create.
      expect(serviceStub.createPayload).toEqual({
        triggerId: 'DESAFIO_EXPIRADO',
        triggerName: 'Aviso de vencimiento',
        templateId: 'TPL_EXPIRA',
        reason: 'Alta inicial institucional',
      });
      expect(savedEmitted).toBe(true);
    });

    it('never shows the raw message of the backend when the creation fails', () => {
      serviceStub.shouldFail = true;
      serviceStub.failureMessage = 'Duplicate key 3fa85f64-5717-4562-b3fc-2c963f66afa6';

      component.form.setValue({
        triggerId: 'DESAFIO_EXPIRADO',
        triggerName: 'Desafío expirado',
        templateId: 'TPL_EXP',
        status: 'ACTIVO',
        channel: 'IN_APP',
        modificationReason: 'Motivo prueba',
      });
      component.onSubmit();

      expect(component.errorMessage()).not.toContain('3fa85f64');
    });

    it('shows the dictionary text of NOTIFICATIONS_TRIGGER_ALREADY_EXISTS when creating', () => {
      serviceStub.shouldFail = true;
      serviceStub.failureError = codedError('NOTIFICATIONS_TRIGGER_ALREADY_EXISTS');

      component.form.setValue({
        triggerId: 'DUPLICATE_TRIGGER',
        triggerName: 'Trigger Duplicado',
        templateId: 'TPL_DUP',
        status: 'ACTIVO',
        channel: 'IN_APP',
        modificationReason: 'Motivo prueba',
      });
      component.onSubmit();

      expect(component.errorMessage()).toBe(
        'Ya existe un disparador con ese identificador. Usá otro identificador o editá el existente.',
      );
    });

    it('handles backend error gracefully without clearing form inputs', () => {
      serviceStub.shouldFail = true;

      component.form.setValue({
        triggerId: 'DUPLICATE_TRIGGER',
        triggerName: 'Trigger Duplicado',
        templateId: 'TPL_DUP',
        status: 'ACTIVO',
        channel: 'IN_APP',
        modificationReason: 'Motivo prueba',
      });

      component.onSubmit();

      expect(component.errorMessage()).toBe(
        'No pudimos dar de alta el disparador. Revisá los datos ingresados y volvé a intentar.',
      );
      expect(component.isSubmitting()).toBe(false);
      // Ensure form values are preserved
      expect(component.form.controls.triggerName.value).toBe('Trigger Duplicado');
    });
  });

  describe('CREATE mode error messages', () => {
    beforeEach(() => {
      fixture.componentRef.setInput('mode', 'create');
      fixture.componentRef.setInput('trigger', null);
      fixture.detectChanges();
      component.form.setValue({
        triggerId: 'DESAFIO_EXPIRADO',
        triggerName: 'Desafío expirado',
        templateId: 'TPL_EXP',
        status: 'ACTIVO',
        channel: 'IN_APP',
        modificationReason: 'Motivo prueba',
      });
    });

    it('shows the screen text for a generic failure and never the backend detail', () => {
      serviceStub.failure = apiError(500, 'unexpected-error');

      component.onSubmit();

      expect(component.errorMessage()).toBe(
        'No pudimos dar de alta el disparador. Revisá los datos ingresados y volvé a intentar.',
      );
      expect(component.errorMessage()).not.toContain('3fa85f64');
    });

    it('shows the dictionary text of a known contract code', () => {
      serviceStub.failure = apiError(409, 'conflict', 'NOTIFICATIONS_TRIGGER_ALREADY_EXISTS');

      component.onSubmit();

      expect(component.errorMessage()).toBe(
        'Ya existe un disparador con ese identificador. Usá otro identificador o editá el existente.',
      );
    });

    it('shows the agreed text of an agreed error type', () => {
      serviceStub.failure = apiError(403, 'access-denied');

      component.onSubmit();

      expect(component.errorMessage()).toBe('No tenés permisos para realizar esta acción.');
    });
  });

  describe('EDIT mode', () => {
    const existingTrigger: NotificationTrigger = {
      triggerId: 'CURSO_PUBLICADO',
      triggerName: 'Nuevo Curso Disponible',
      templateId: 'TPL_CURSO_V1',
      status: 'ACTIVO',
      channel: 'IN_APP',
      systemRequired: false,
    };

    beforeEach(() => {
      fixture.componentRef.setInput('mode', 'edit');
      fixture.componentRef.setInput('trigger', existingTrigger);
      fixture.detectChanges();
      compiled = fixture.nativeElement as HTMLElement;
    });

    it('initializes form with existing values and disables triggerId', () => {
      expect(component.form.controls.triggerId.disabled).toBe(true);
      expect(component.form.controls.triggerId.value).toBe('CURSO_PUBLICADO');
      expect(component.form.controls.triggerName.value).toBe('Nuevo Curso Disponible');
      expect(component.form.controls.templateId.value).toBe('TPL_CURSO_V1');
      expect(component.form.controls.status.value).toBe('ACTIVO');
    });

    it('submits valid PATCH request without mutating triggerId and emits saved', () => {
      let savedEmitted = false;
      component.saved.subscribe(() => (savedEmitted = true));

      component.form.controls.templateId.setValue('TPL_CURSO_V2');
      component.form.controls.modificationReason.setValue('Cambio de plantilla para versión 2');

      component.onSubmit();

      expect(serviceStub.updateId).toBe('CURSO_PUBLICADO');
      expect(serviceStub.updatePayload).toEqual({
        templateId: 'TPL_CURSO_V2',
        status: 'ACTIVO',
        reason: 'Cambio de plantilla para versión 2',
      });
      expect(savedEmitted).toBe(true);
    });

    it('sends a status change in the PATCH, the only field besides the template that Notifications updates', () => {
      component.form.controls.status.setValue('INACTIVO');
      component.form.controls.modificationReason.setValue('Pausa por mantenimiento');

      component.onSubmit();

      expect(serviceStub.updatePayload).toEqual({
        templateId: 'TPL_CURSO_V1',
        status: 'INACTIVO',
        reason: 'Pausa por mantenimiento',
      });
    });

    it('locks name and channel, which Notifications never updates, instead of silently dropping them', () => {
      expect(component.form.controls.triggerName.disabled).toBe(true);
      expect(compiled.querySelector<HTMLInputElement>('.field-trigger-name input')?.disabled).toBe(
        true,
      );
      expect(compiled.querySelector<HTMLSelectElement>('.field-channel select')?.disabled).toBe(
        true,
      );
      expect(compiled.querySelector('.field-trigger-name')?.textContent).toContain(
        'El nombre no puede modificarse',
      );
    });

    it('enables the name again when the same modal switches back to create', () => {
      fixture.componentRef.setInput('mode', 'create');
      fixture.componentRef.setInput('trigger', null);
      fixture.detectChanges();

      expect(component.form.controls.triggerName.enabled).toBe(true);
    });

    it('emits cancelled output on cancel click', () => {
      let cancelledEmitted = false;
      component.cancelled.subscribe(() => (cancelledEmitted = true));

      component.onCancel();
      expect(cancelledEmitted).toBe(true);
    });

    it('displays template reassignment label and current template indicator', () => {
      const templateLabel = compiled.querySelector('.field-template-id label')?.textContent;
      expect(templateLabel).toContain('Reasignar Plantilla (Template ID)');

      const currentTemplateBox = compiled.querySelector('.current-template-box');
      expect(currentTemplateBox).not.toBeNull();
      expect(currentTemplateBox?.textContent).toContain('Plantilla actual:');
      expect(currentTemplateBox?.textContent).not.toContain('TPL_CURSO_V1');
    });

    it('protects mandatory trigger (systemRequired = true) from deactivation', () => {
      fixture.componentRef.setInput('trigger', {
        ...existingTrigger,
        systemRequired: true,
      });
      fixture.detectChanges();

      const statusField = compiled.querySelector('.field-status');
      expect(statusField?.textContent).toContain('Disparador obligatorio del sistema');
      const paused = Array.from(statusField?.querySelectorAll('option') ?? []).find(
        option => option.value === 'INACTIVO',
      );
      expect(paused?.disabled).toBe(true);

      // Attempt to force INACTIVO and submit
      component.form.controls.status.setValue('INACTIVO');
      component.form.controls.modificationReason.setValue('Intento deshabilitar');
      component.onSubmit();

      expect(component.errorMessage()).toContain(
        'obligatorio para el funcionamiento de la plataforma',
      );
      expect(serviceStub.updatePayload).toBeNull();
    });

    it('shows the dictionary text of NOTIFICATIONS_SYSTEM_TRIGGER_CANNOT_BE_DISABLED and resets the status to ACTIVO', () => {
      serviceStub.failure = apiError(
        409,
        'conflict',
        'NOTIFICATIONS_SYSTEM_TRIGGER_CANNOT_BE_DISABLED',
      );

      component.form.controls.status.setValue('INACTIVO');
      component.form.controls.modificationReason.setValue('Motivo auditoría');
      component.onSubmit();

      expect(component.errorMessage()).toBe(
        'Este disparador es obligatorio para el funcionamiento de la plataforma y no se puede desactivar.',
      );
      expect(component.form.controls.status.value).toBe('ACTIVO');
    });

    it('shows the dictionary text of a template code', () => {
      serviceStub.failure = apiError(404, 'not-found', 'NOTIFICATIONS_TEMPLATE_NOT_FOUND');

      component.form.controls.modificationReason.setValue('Motivo auditoría');
      component.onSubmit();

      expect(component.errorMessage()).toBe(
        'No encontramos esa plantilla. Puede haber sido eliminada; actualizá la lista.',
      );
      expect(component.errorMessage()).not.toContain('3fa85f64');
    });

    it('shows the screen text for a generic failure and keeps the chosen status', () => {
      serviceStub.failure = apiError(500, 'unexpected-error');

      component.form.controls.status.setValue('INACTIVO');
      component.form.controls.modificationReason.setValue('Motivo auditoría');
      component.onSubmit();

      expect(component.errorMessage()).toBe(
        'No pudimos guardar los cambios del disparador. Revisá los valores ingresados y volvé a intentar.',
      );
      expect(component.errorMessage()).not.toContain('3fa85f64');
      expect(component.form.controls.status.value).toBe('INACTIVO');
    });
  });

  describe('T19 Accessibility & Keyboard Navigation', () => {
    beforeEach(() => {
      fixture.componentRef.setInput('mode', 'create');
      fixture.componentRef.setInput('trigger', null);
      fixture.detectChanges();
      compiled = fixture.nativeElement as HTMLElement;
    });

    it('exposes dialog semantics named by its title', () => {
      const dialog = compiled.querySelector('generic-modal [role="dialog"]');
      expect(dialog).not.toBeNull();
      expect(dialog?.getAttribute('aria-modal')).toBe('true');
      expect(dialog?.getAttribute('aria-label')).toBe('Nuevo Disparador de Notificación');
    });

    it('marks every mandatory kit field as required', () => {
      const controls = Array.from(
        compiled.querySelectorAll<HTMLInputElement | HTMLSelectElement | HTMLTextAreaElement>(
          '.trigger-form input, .trigger-form select, .trigger-form textarea',
        ),
      );
      // id, name, template and reason: create does not ask for status or channel.
      expect(controls.length).toBe(4);
      expect(controls.every(control => control.required)).toBe(true);
    });

    it('associates invalid field with aria-invalid="true" and its error message', () => {
      const input = compiled.querySelector<HTMLInputElement>('.field-trigger-name input')!;
      fixture.debugElement
        .query(By.css('.field-trigger-name'))
        .triggerEventHandler('valueChange', '   ');
      fixture.detectChanges();

      expect(input.getAttribute('aria-invalid')).toBe('true');
      const errorId = input.getAttribute('aria-describedby');
      expect(compiled.querySelector(`#${errorId}`)?.textContent).toContain(
        'El nombre del disparador es obligatorio.',
      );
    });

    it('writes what is typed in a kit field into the form', () => {
      fixture.debugElement
        .query(By.css('.field-trigger-id'))
        .triggerEventHandler('valueChange', 'NUEVO_DESAFIO');

      expect(component.form.controls.triggerId.value).toBe('NUEVO_DESAFIO');
      expect(component.form.controls.triggerId.dirty).toBe(true);
    });

    it('shows the backend error in a danger callout', () => {
      component.errorSource.set(() => 'Error en el servidor');
      fixture.detectChanges();

      const banner = compiled.querySelector('generic-callout#form-server-error');
      expect(banner?.textContent).toContain('Error en el servidor');
    });

    it('closes modal when the kit modal closes (Escape, close button or backdrop)', () => {
      let cancelledEmitted = false;
      component.cancelled.subscribe(() => (cancelledEmitted = true));

      fixture.debugElement.query(By.css('generic-modal')).triggerEventHandler('closed');

      expect(cancelledEmitted).toBe(true);
    });
  });
});
