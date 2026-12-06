import { HttpResourceRef } from '@angular/common/http';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Observable, of, throwError } from 'rxjs';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import {
  ApiError,
  ProblemDetails,
  problemSlug,
} from '../../../../core/models/problem-details.model';

import {
  NotificationTrigger,
  UpdateNotificationTriggerRequest,
} from '../../data-access/notification-trigger.models';
import { NotificationTriggerService } from '../../data-access/notification-trigger.service';
import { TriggerCatalogPageComponent } from './trigger-catalog-page.component';

class NotificationTriggerServiceStub {
  readonly triggersSignal = signal<NotificationTrigger[] | undefined>([
    {
      triggerId: 'CURSO_NUEVO',
      triggerName: 'Nuevo Curso Creado',
      templateId: 'TPL_CURSO_V2',
      status: 'ACTIVO',
      channel: 'IN_APP',
      systemRequired: false,
    },
    {
      triggerId: 'RANKING_P10_ALERTA',
      triggerName: 'Alerta Alumno P10',
      templateId: 'TPL_P10',
      status: 'INACTIVO',
      channel: 'IN_APP',
      systemRequired: true,
    },
  ]);

  readonly isLoadingSignal = signal(false);
  readonly errorSignal = signal<unknown>(undefined);
  reloadCalled = false;

  readonly triggersResource = {
    value: this.triggersSignal,
    hasValue: () => this.triggersSignal() !== undefined,
    isLoading: this.isLoadingSignal,
    error: this.errorSignal,
    status: signal('resolved'),
    reload: () => {
      this.reloadCalled = true;
      return true;
    },
    destroy: () => void 0,
    set: () => void 0,
    update: () => void 0,
  } as unknown as HttpResourceRef<NotificationTrigger[] | undefined>;

  reload(): void {
    this.reloadCalled = true;
  }

  updateCalledWithId = '';
  updatePayload: UpdateNotificationTriggerRequest | undefined;
  shouldFail = false;
  failureCode?: string;
  /** When set, thrown as is (instead of the legacy-shaped failure). */
  failureError: unknown = null;
  failureMessage?: string;
  /** When set, the failure the interceptor would hand over (an `ApiError`). */
  failure?: unknown;

  createTrigger(_payload: unknown): Observable<NotificationTrigger> {
    return of({} as NotificationTrigger);
  }

  updateTrigger(
    triggerId: string,
    payload: UpdateNotificationTriggerRequest,
  ): Observable<NotificationTrigger> {
    this.updateCalledWithId = triggerId;
    this.updatePayload = payload;
    if (this.failure) {
      return throwError(() => this.failure);
    }
    if (this.shouldFail) {
      if (this.failureError) return throwError(() => this.failureError);
      return throwError(() => ({
        error: { code: this.failureCode, message: this.failureMessage },
        status: 400,
      }));
    }
    return of({
      triggerId,
      triggerName: '',
      templateId: payload.templateId ?? '',
      status: payload.status ?? 'INACTIVO',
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
    detail: 'Trigger 3fa85f64-5717-4562-b3fc-2c963f66afa6 not found',
    instance: '/api/admin/notification-triggers/CURSO_NUEVO',
    requestId: 'req-1',
    ...(code ? { code } : {}),
  };
  return new ApiError(problem, problemSlug(problem));
}

describe('TriggerCatalogPageComponent', () => {
  let component: TriggerCatalogPageComponent;
  let fixture: ComponentFixture<TriggerCatalogPageComponent>;
  let compiled: HTMLElement;
  let serviceStub: NotificationTriggerServiceStub;

  beforeEach(async () => {
    serviceStub = new NotificationTriggerServiceStub();

    await TestBed.configureTestingModule({
      imports: [TriggerCatalogPageComponent],
      providers: [
        provideSpanishI18n(),
        { provide: NotificationTriggerService, useValue: serviceStub },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(TriggerCatalogPageComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
    compiled = fixture.nativeElement as HTMLElement;
  });

  it('renders trigger items when catalog is loaded', () => {
    const rows = compiled.querySelectorAll('generic-table tbody tr');
    expect(rows.length).toBe(2);

    const firstRowText = rows[0]?.textContent ?? '';
    expect(firstRowText).toContain('Nuevo Curso Creado');
    expect(firstRowText).not.toContain('CURSO_NUEVO');
    expect(firstRowText).toContain('Asignada');
    expect(firstRowText).toContain('Activo');
    expect(firstRowText).toContain('Configurable');

    const secondRowText = rows[1]?.textContent ?? '';
    expect(secondRowText).not.toContain('RANKING_P10_ALERTA');
    expect(secondRowText).toContain('Inactivo');
    expect(secondRowText).toContain('Protegido');
  });

  it('renders a loading skeleton on the first load', () => {
    serviceStub.triggersSignal.set(undefined);
    serviceStub.isLoadingSignal.set(true);
    fixture.detectChanges();

    const loading = compiled.querySelector('.loading-state');
    expect(loading?.getAttribute('aria-busy')).toBe('true');
    expect(loading?.querySelector('generic-skeleton')).not.toBeNull();
    expect(loading?.textContent).toContain('Cargando catálogo de disparadores...');
  });

  it('does not show the technical ids of the triggers or their templates', () => {
    const text = compiled.textContent ?? '';

    expect(text).not.toContain('CURSO_NUEVO');
    expect(text).not.toContain('RANKING_P10_ALERTA');
    expect(text).not.toContain('TPL_P10');
    expect(text).toContain('Asignada');
  });

  it('keeps the table while the catalog reloads', () => {
    serviceStub.isLoadingSignal.set(true);
    fixture.detectChanges();

    expect(compiled.querySelector('.loading-state')).toBeNull();
    expect(compiled.querySelector('tbody tr')).not.toBeNull();
  });

  it('renders error callout and calls reload() on retry', () => {
    serviceStub.errorSignal.set(new Error('Network error'));
    fixture.detectChanges();

    const errorCallout = compiled.querySelector('.error-state');
    expect(errorCallout).not.toBeNull();

    component.onRetry();
    expect(serviceStub.reloadCalled).toBe(true);
  });

  it('renders empty state when catalog has no items', () => {
    serviceStub.triggersSignal.set([]);
    fixture.detectChanges();

    const emptyState = compiled.querySelector('.empty-state');
    expect(emptyState).not.toBeNull();
    expect(compiled.textContent).toContain('No hay disparadores configurados');
  });

  it('projects the create button into the empty state action slot', () => {
    serviceStub.triggersSignal.set([]);
    fixture.detectChanges();

    const createButton = compiled.querySelector(
      'generic-empty-state generic-button[aria-label="Crear el primer disparador del sistema"]',
    );
    expect(createButton).not.toBeNull();

    createButton!.querySelector<HTMLButtonElement>('button')!.click();
    expect(component.activeModal()).toBe('create');
  });

  it('sets activeModal to create when onCreateTrigger is called', () => {
    component.onCreateTrigger();
    expect(component.activeModal()).toBe('create');
  });

  it('sets activeModal to edit and records triggerId when onEditTrigger is called', () => {
    component.onEditTrigger('CURSO_NUEVO');
    expect(component.activeModal()).toBe('edit');
    expect(component.selectedTriggerId()).toBe('CURSO_NUEVO');
  });

  it('closes modal and reloads trigger catalog on onCloseModal', () => {
    component.onEditTrigger('CURSO_NUEVO');
    component.onCloseModal();

    expect(component.activeModal()).toBeNull();
    expect(component.selectedTriggerId()).toBeNull();
    expect(serviceStub.reloadCalled).toBe(true);
  });

  describe('T18 Status Transition & Quick Controls', () => {
    it('renders quick action buttons: Pausar for active and Activar for inactive triggers', () => {
      const rows = compiled.querySelectorAll('generic-table tbody tr');
      const firstRowActions = rows[0]?.querySelector('.actions-group');
      const secondRowActions = rows[1]?.querySelector('.actions-group');

      expect(firstRowActions?.textContent).toContain('Pausar');
      expect(secondRowActions?.textContent).toContain('Activar');
    });

    it('disables Pausar button when trigger is systemRequired and active', () => {
      serviceStub.triggersSignal.set([
        {
          triggerId: 'SISTEMA_OBLIGATORIO',
          triggerName: 'Trigger del Sistema',
          templateId: 'TPL_SYS',
          status: 'ACTIVO',
          channel: 'IN_APP',
          systemRequired: true,
        },
      ]);
      fixture.detectChanges();

      const pauseButton = compiled.querySelector<HTMLElement>('.actions-group generic-button');
      const innerButton = pauseButton?.querySelector<HTMLButtonElement>('button');
      const isDisabled =
        Boolean(pauseButton?.hasAttribute('disabled')) || Boolean(innerButton?.disabled);
      expect(isDisabled).toBe(true);
    });

    it('opens status dialog when onOpenStatusDialog is invoked', () => {
      const trigger = serviceStub.triggersSignal()![0];
      component.onOpenStatusDialog(trigger);

      expect(component.statusDialogTrigger()).toBe(trigger);
      expect(component.statusError()).toBeNull();
    });

    it('closes status dialog when onCloseStatusDialog is invoked', () => {
      const trigger = serviceStub.triggersSignal()![0];
      component.onOpenStatusDialog(trigger);
      component.onCloseStatusDialog();

      expect(component.statusDialogTrigger()).toBeNull();
    });

    it('updates status and reloads catalog when onConfirmStatusChange succeeds', () => {
      const trigger = serviceStub.triggersSignal()![0]; // ACTIVO

      component.onOpenStatusDialog(trigger);
      component.onConfirmStatusChange('Pausa temporal de mantenimiento');

      expect(serviceStub.updateCalledWithId).toBe('CURSO_NUEVO');
      expect(serviceStub.updatePayload).toEqual({
        status: 'INACTIVO',
        reason: 'Pausa temporal de mantenimiento',
      });
      expect(component.statusDialogTrigger()).toBeNull();
      expect(serviceStub.reloadCalled).toBe(true);
    });

    it('never shows the raw message of the backend when the status update fails', () => {
      const trigger = serviceStub.triggersSignal()![0];
      serviceStub.failure = apiError(400, 'unexpected-error');

      component.onOpenStatusDialog(trigger);
      component.onConfirmStatusChange('Intento desactivar');

      expect(component.statusError()).toBe(
        'No pudimos cambiar el estado del disparador. Actualizá la lista y volvé a intentar.',
      );
      expect(component.statusError()).not.toContain('3fa85f64');
    });

    it('keeps the dialog open with the error inside when the status update fails with NOTIFICATIONS_SYSTEM_TRIGGER_CANNOT_BE_DISABLED', () => {
      const trigger = serviceStub.triggersSignal()![0];
      serviceStub.failure = apiError(
        409,
        'conflict',
        'NOTIFICATIONS_SYSTEM_TRIGGER_CANNOT_BE_DISABLED',
      );

      component.onOpenStatusDialog(trigger);
      component.onConfirmStatusChange('Intento desactivar');

      expect(component.statusError()).toBe(
        'Este disparador es obligatorio para el funcionamiento de la plataforma y no se puede desactivar.',
      );
      // The dialog stays open, so the audit reason typed is not lost.
      expect(component.statusDialogTrigger()).toBe(trigger);
      expect(component.statusSubmitting()).toBe(false);
      expect(serviceStub.reloadCalled).toBe(true);
    });
  });

  describe('T19 Accessibility & Focus Restoration', () => {
    it('restores focus to previously active element when closing modal', async () => {
      const button = document.createElement('button');
      document.body.appendChild(button);
      button.focus();
      expect(document.activeElement).toBe(button);

      component.onCreateTrigger();
      expect(component.activeModal()).toBe('create');

      component.onCloseModal();
      expect(component.activeModal()).toBeNull();

      await new Promise(r => setTimeout(r, 50));
      expect(document.activeElement).toBe(button);
      document.body.removeChild(button);
    });

    it('restores focus to previously active element when closing status dialog', async () => {
      const button = document.createElement('button');
      document.body.appendChild(button);
      button.focus();
      expect(document.activeElement).toBe(button);

      const trigger = serviceStub.triggersSignal()![0];
      component.onOpenStatusDialog(trigger);
      expect(component.statusDialogTrigger()).toBe(trigger);

      component.onCloseStatusDialog();
      expect(component.statusDialogTrigger()).toBeNull();

      await new Promise(r => setTimeout(r, 50));
      expect(document.activeElement).toBe(button);
      document.body.removeChild(button);
    });

    it('provides accessible names on action buttons referencing trigger context', () => {
      const rows = compiled.querySelectorAll('generic-table tbody tr');
      const firstRow = rows[0];

      const editBtn = firstRow.querySelector('[aria-label^="Editar disparador"]');
      expect(editBtn).not.toBeNull();
      expect(editBtn?.getAttribute('aria-label')).toContain('Nuevo Curso Creado');

      const pauseBtn = firstRow.querySelector('[aria-label^="Pausar disparador"]');
      expect(pauseBtn).not.toBeNull();
      expect(pauseBtn?.getAttribute('aria-label')).toContain('Nuevo Curso Creado');
    });

    it('identifies system-required trigger with a visible badge in table', () => {
      const rows = compiled.querySelectorAll('generic-table tbody tr');
      const secondRow = rows[1]; // systemRequired = true

      expect(secondRow.querySelector('generic-badge')?.textContent).toContain('Protegido');
    });

    it('names the catalog table with a caption', () => {
      expect(compiled.querySelector('generic-table caption')?.textContent).toContain(
        'Disparadores de notificación',
      );
    });
  });
});
