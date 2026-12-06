import { TestBed } from '@angular/core/testing';
import { HttpContext, HttpResourceRef, HttpResourceRequest } from '@angular/common/http';
import { signal } from '@angular/core';
import { Observable, of } from 'rxjs';

import { HttpGenericService, RequestOptions } from '../../../core/http/http-generic.service';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import {
  CreateNotificationTriggerRequest,
  NotificationTrigger,
  UpdateNotificationTriggerRequest,
} from './notification-trigger.models';
import { NotificationTriggerService } from './notification-trigger.service';

class HttpGenericServiceStub {
  resourceEndpoint = '';
  resourceContext: HttpContext | undefined;
  reloadCalled = false;
  postEndpoint = '';
  postBody: unknown = null;
  postContext: HttpContext | undefined;
  patchEndpoint = '';
  patchBody: unknown = null;
  patchContext: HttpContext | undefined;

  resource<T>(
    urlOrRequestFn: () => string | HttpResourceRequest | undefined,
  ): HttpResourceRef<T | undefined> {
    const res = urlOrRequestFn();
    this.resourceEndpoint = typeof res === 'string' ? res : (res?.url ?? '');
    this.resourceContext = typeof res === 'string' ? undefined : res?.context;
    const valSignal = signal<T | undefined>(undefined);

    return {
      value: valSignal,
      isLoading: signal(false),
      error: signal(undefined),
      status: signal('idle'),
      reload: () => {
        this.reloadCalled = true;
        return true;
      },
      destroy: () => void 0,
      set: () => void 0,
      update: () => void 0,
    } as unknown as HttpResourceRef<T | undefined>;
  }

  post<T>(endpoint: string, body: unknown, options?: RequestOptions): Observable<T> {
    this.postEndpoint = endpoint;
    this.postContext = options?.context;
    this.postBody = body;
    return of(body as T);
  }

  patch<T>(endpoint: string, body: unknown, options?: RequestOptions): Observable<T> {
    this.patchEndpoint = endpoint;
    this.patchContext = options?.context;
    this.patchBody = body;
    return of(body as T);
  }
}

describe('NotificationTriggerService', () => {
  let service: NotificationTriggerService;
  let httpStub: HttpGenericServiceStub;

  beforeEach(() => {
    httpStub = new HttpGenericServiceStub();
    TestBed.configureTestingModule({
      providers: [NotificationTriggerService, { provide: HttpGenericService, useValue: httpStub }],
    });
    service = TestBed.inject(NotificationTriggerService);
  });

  it('configures resource pointing to /notifications/admin/notification-triggers', () => {
    expect(httpStub.resourceEndpoint).toBe('/notifications/admin/notification-triggers');
  });

  it('reads the catalog without a global toast, the page shows the failure', () => {
    expect(httpStub.resourceContext?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('delegates reload() to triggersResource.reload()', () => {
    service.reload();
    expect(httpStub.reloadCalled).toBe(true);
  });

  it('creates a trigger without the global error toast, because the modal shows the failure', () => {
    service.createTrigger({
      triggerId: 'NUEVO_DESAFIO',
      triggerName: 'Aviso de desafío',
      templateId: 'TPL_DESAFIO',
      reason: 'Alta de disparador',
    });

    expect(httpStub.postContext?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('updates a trigger without the global error toast, because the screens show the failure', () => {
    service.updateTrigger('CURSO_PUBLICADO', {
      status: 'INACTIVO',
      reason: 'Pausa',
    });

    expect(httpStub.patchContext?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('sends POST request to /notifications/admin/notification-triggers on createTrigger()', () => {
    const payload: CreateNotificationTriggerRequest = {
      triggerId: 'NUEVO_DESAFIO',
      triggerName: 'Aviso de desafío',
      templateId: 'TPL_DESAFIO',
      reason: 'Alta de disparador',
    };

    let result: NotificationTrigger | undefined;
    service.createTrigger(payload).subscribe(res => (result = res));

    expect(httpStub.postEndpoint).toBe('/notifications/admin/notification-triggers');
    expect(httpStub.postBody).toEqual(payload);
    expect(result?.triggerId).toBe('NUEVO_DESAFIO');
  });

  it('sends PATCH request to /notifications/admin/notification-triggers/{id} on updateTrigger()', () => {
    const payload: UpdateNotificationTriggerRequest = {
      templateId: 'TPL_DESAFIO_V2',
      status: 'ACTIVO',
      reason: 'Actualización de plantilla',
    };

    let result: NotificationTrigger | undefined;
    service.updateTrigger('NUEVO_DESAFIO', payload).subscribe(res => (result = res));

    expect(httpStub.patchEndpoint).toBe('/notifications/admin/notification-triggers/NUEVO_DESAFIO');
    expect(httpStub.patchBody).toEqual(payload);
    expect(result?.templateId).toBe('TPL_DESAFIO_V2');
  });
});
