import { SystemSettingsService } from '../../../../core/config/system-settings';
import { createSystemSettingsStub } from '../../../../core/config/system-settings/system-settings.testing';
import { I18nPort } from '../../../../core/i18n';
import {
  provideEnglishI18n,
  provideSpanishI18n,
  switchableI18n,
} from '../../../../core/i18n/i18n-testing';
import { HttpErrorResponse, HttpResourceRef, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Provider, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { Router, provideRouter } from '@angular/router';
import { Observable, Subject, of, throwError } from 'rxjs';
import { vi } from 'vitest';

import { Role } from '../../../../core/models/auth.model';
import {
  ApiError,
  ProblemDetails,
  problemTypeSlug,
} from '../../../../core/models/problem-details.model';
import { ToastService } from '../../../../core/services/toast.service';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { courseMarketContextDoubleWithEndDate as courseMarketContextDouble } from '../../data-access/course-market-context.testing';
import { meWithRole } from '../../../../testing/me-with-role.testing';
import { elementOf, textOf } from '../../../../testing/dom.testing';
import {
  AiCreditsPublishSubmit,
  BaseTemplate,
  CatalogOfferPublishRequest,
} from '../../data-access/catalog-manage.models';
import { AI_CREDITS_MOCK_ENABLED } from '../../data-access/ai-credits-mock.flag';
import {
  AiCreditsPublishError,
  AiCreditsPublishService,
} from '../../data-access/ai-credits-publish.service';
import { CourseAiCreditsService } from '../../../courses/data-access/course-ai-credits.service';
import { CatalogManageService } from '../../data-access/catalog-manage.service';
import { OfferFormComponent } from '../../ui/offer-form/offer-form.component';
import { PublishOfferPageComponent } from './publish-offer-page.component';

/** Builds the ApiError that authInterceptor throws for a tpi-market problem+json response. */
function apiError(
  slug: string,
  status: number,
  detail: string,
  errors?: { field: string; message: string }[],
): ApiError {
  const problem = {
    type: `https://tpi.utn.frc/errors/${slug}`,
    title: 'Bad Request',
    status,
    detail,
    instance: '/api/market/courses/COURSE_PROG4_2026/catalog/manage',
    requestId: 'request-1',
    errors,
  } as ProblemDetails;
  return new ApiError(problem, problemTypeSlug(problem));
}

const AI_SUBMIT: AiCreditsPublishSubmit = {
  request: {
    templateId: 'tpl-ai-credits',
    itemType: 'AI_CREDITS',
    customName: 'Créditos x5000',
    coinPrice: 250,
    totalStock: null,
    configuration: { itemType: 'AI_CREDITS', creditsQuantity: 5000 },
  },
  packages: 40,
};

const PAYLOAD: CatalogOfferPublishRequest = {
  templateId: 'tpl-boost-xp',
  itemType: 'BOOST_XP',
  customName: 'Boost de XP',
  coinPrice: 200,
  configuration: { itemType: 'BOOST_XP', multiplier: 0, boostMode: 'PER_EXAM', attempts: 1 },
};

/** Stub of the templates resource. Like the real one, `value()` throws while in error state. */
class CatalogManageServiceStub {
  publishResult: Observable<unknown> = throwError(() => new Error('not set'));
  publishCalls = 0;
  lastPublishPayload?: CatalogOfferPublishRequest;
  updateResult: Observable<unknown> = of({});
  updateCalls: unknown[][] = [];
  readonly templatesValue = signal<BaseTemplate[]>([]);
  readonly templatesLoading = signal(false);
  readonly templatesError = signal<unknown>(undefined);
  reloadCalls = 0;

  templatesResource(_enabled?: () => boolean): HttpResourceRef<BaseTemplate[] | undefined> {
    return {
      value: () => {
        if (this.templatesError() !== undefined) {
          throw new Error('Cannot read the value of a resource in error state.');
        }
        return this.templatesValue();
      },
      isLoading: this.templatesLoading,
      error: this.templatesError,
      reload: () => {
        this.reloadCalls++;
        return true;
      },
    } as unknown as HttpResourceRef<BaseTemplate[] | undefined>;
  }

  update(...args: unknown[]): Observable<unknown> {
    this.updateCalls.push(args);
    return this.updateResult;
  }

  publish(_courseId: string, payload: CatalogOfferPublishRequest): Observable<unknown> {
    this.lastPublishPayload = payload;
    this.publishCalls++;
    return this.publishResult;
  }
}

/** The course pool read: `pool` is what `GET .../ai-budget/credits` answered, once it did. */
class CourseAiCreditsServiceStub {
  readonly pool = signal<unknown>(undefined);

  poolResource(): HttpResourceRef<unknown> {
    return {
      hasValue: () => this.pool() !== undefined,
      value: () => this.pool(),
    } as unknown as HttpResourceRef<unknown>;
  }
}

/** The three-step publication of an AI credits package, answered by the test. */
class AiCreditsPublishServiceStub {
  publishResult: Observable<unknown> = throwError(() => new Error('not set'));
  resumeResult: Observable<unknown> = throwError(() => new Error('not set'));
  publishCalls: unknown[][] = [];
  resumeCalls: unknown[][] = [];

  publish(...args: unknown[]): Observable<unknown> {
    this.publishCalls.push(args);
    return this.publishResult;
  }

  resume(...args: unknown[]): Observable<unknown> {
    this.resumeCalls.push(args);
    return this.resumeResult;
  }
}

describe('PublishOfferPageComponent', () => {
  let fixture: ComponentFixture<PublishOfferPageComponent>;
  let host: HTMLElement;
  let service: CatalogManageServiceStub;
  const courseClosed = signal(false);

  beforeEach(async () => {
    courseClosed.set(false);
    service = new CatalogManageServiceStub();
    await TestBed.configureTestingModule({
      imports: [PublishOfferPageComponent],
      providers: [
        provideSpanishI18n(),
        { provide: SystemSettingsService, useValue: createSystemSettingsStub() },
        provideRouter([]),
        { provide: CatalogManageService, useValue: service },
        { provide: CourseAiCreditsService, useValue: new CourseAiCreditsServiceStub() },
        { provide: AiCreditsPublishService, useValue: new AiCreditsPublishServiceStub() },
        courseMarketContextDouble(courseClosed),
      ],
    }).compileComponents();

    TestBed.inject(TokenStoreService).setFromMe(meWithRole('PROFESSOR'));

    fixture = TestBed.createComponent(PublishOfferPageComponent);
    fixture.componentRef.setInput('courseId', 'COURSE_PROG4_2026');
    host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
  });

  function submit(): void {
    fixture.componentInstance.onSubmit(PAYLOAD);
    fixture.detectChanges();
  }

  function text(): string {
    return textOf(fixture);
  }

  it('replaces the form with the closed notice when Courses archived the course', () => {
    expect((fixture.nativeElement as HTMLElement).querySelector('app-offer-form')).not.toBeNull();

    courseClosed.set(true);
    fixture.detectChanges();

    expect(text()).toContain('Curso cerrado');
    expect(text()).toContain('no se pueden publicar ni editar ofertas');
    expect((fixture.nativeElement as HTMLElement).querySelector('app-offer-form')).toBeNull();
  });

  it('shows the closed notice, not the raw detail, when tpi-market answers course-closed', () => {
    service.publishResult = throwError(() =>
      apiError('course-closed', 403, 'El curso 3f2a-uuid está cerrado: no admite cambios.'),
    );

    submit();

    expect(text()).toContain('Curso cerrado');
    expect(text()).not.toContain('3f2a-uuid');
    expect(fixture.componentInstance.forbidden()).toBe(false);
    expect(host.querySelector('app-offer-form')).toBeNull();
  });

  it('shows the problem detail and marks the invalid fields on a 400 from tpi-market', () => {
    service.publishResult = throwError(() =>
      apiError('validation-error', 400, 'La solicitud contiene campos inválidos.', [
        { field: 'templateId', message: 'La plantilla no existe.' },
        { field: 'configuration.multiplier', message: 'Debe ser al menos 1.10.' },
      ]),
    );

    submit();

    expect(text()).toContain('La solicitud contiene campos inválidos.');
    // The form opens on the template step, so that field error is on screen.
    expect(text()).toContain('La plantilla no existe.');
    expect(fixture.componentInstance.fieldErrors()).toEqual({
      templateId: 'La plantilla no existe.',
      multiplier: 'Debe ser al menos 1.10.',
    });
    expect(fixture.componentInstance.isSubmitting()).toBe(false);
  });

  it('shows the real status when the failure is not problem+json', () => {
    service.publishResult = throwError(() => new HttpErrorResponse({ status: 504 }));

    submit();

    expect(text()).toContain('La solicitud falló (estado 504).');
    expect(text()).not.toContain('undefined');
    expect(fixture.componentInstance.fieldErrors()).toEqual({});
  });

  describe('base templates loading and error (US-3684 T04)', () => {
    function findButton(label: string): HTMLButtonElement | undefined {
      return Array.from(host.querySelectorAll('button')).find(button =>
        button.textContent?.trim().startsWith(label),
      );
    }

    it('shows a skeleton instead of the form while the templates load', () => {
      service.templatesLoading.set(true);
      fixture.detectChanges();

      expect(host.querySelector('generic-skeleton')).not.toBeNull();
      expect(host.querySelector('[role="status"]')?.textContent?.trim()).toBe(
        'Cargando plantillas...',
      );
      expect(host.querySelector('app-offer-form')).toBeNull();
    });

    it('shows why the templates failed to load, without the form', () => {
      // A 403 gets its own forbidden state instead (professor-catalog-entry ext. 1),
      // so this exercises the generic callout with a different status.
      service.templatesError.set(
        apiError('service-unavailable', 503, 'La tienda no está disponible en este momento.'),
      );
      fixture.detectChanges();

      expect(text()).toContain('No pudimos cargar las plantillas');
      expect(text()).toContain('La tienda no está disponible en este momento.');
      expect(host.querySelector('app-offer-form')).toBeNull();
    });

    it('asks for the templates again from the retry button', () => {
      service.templatesError.set(new HttpErrorResponse({ status: 504 }));
      fixture.detectChanges();

      expect(text()).toContain('La solicitud falló (estado 504).');

      findButton('Reintentar')?.click();

      expect(service.reloadCalls).toBe(1);
    });

    it('shows the form once the templates are loaded', () => {
      expect(host.querySelector('app-offer-form')).not.toBeNull();
      expect(text()).not.toContain('No pudimos cargar las plantillas');
    });
  });
});

const TEMPLATES_URL = '/api/market/templates';

describe('PublishOfferPageComponent · forbidden state (professor-catalog-entry ext. 1)', () => {
  let fixture: ComponentFixture<PublishOfferPageComponent>;
  let http: HttpTestingController;

  function text(): string {
    return textOf(fixture);
  }

  /** Answers the course pool reads the page makes for a professor. */
  function answerPool(): void {
    http
      .match(request => request.url.endsWith('/ai-budget/credits'))
      .filter(request => !request.cancelled)
      .forEach(request => request.flush({ distributable_credits: '0' }));
  }

  async function renderAs(role: Role): Promise<void> {
    await TestBed.configureTestingModule({
      imports: [PublishOfferPageComponent],
      providers: [
        provideSpanishI18n(),
        { provide: SystemSettingsService, useValue: createSystemSettingsStub() },
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        courseMarketContextDouble(),
      ],
    }).compileComponents();

    TestBed.inject(TokenStoreService).setFromMe(meWithRole(role));
    http = TestBed.inject(HttpTestingController);

    fixture = TestBed.createComponent(PublishOfferPageComponent);
    fixture.componentRef.setInput('courseId', 'C1');
    fixture.detectChanges();
  }

  afterEach(() => {
    try {
      // The page also reads the course credit pool for a professor; these specs are about the rest.
      http.match(request => request.url.endsWith('/ai-budget/credits'));
      http.verify();
    } finally {
      TestBed.resetTestingModule();
    }
  });

  it('shows the forbidden state and makes no request for a STUDENT', async () => {
    await renderAs('STUDENT');

    expect(text()).toContain('No tenés permisos para gestionar esta vitrina');
    http.expectNone(() => true);
  });

  it('shows the forbidden state instead of the generic callout when templates answer 403', async () => {
    await renderAs('PROFESSOR');

    http
      .expectOne(TEMPLATES_URL)
      .flush(
        { status: 403, detail: 'No estás asignado a esta cohorte.' },
        { status: 403, statusText: 'Forbidden' },
      );
    answerPool();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(text()).toContain('No tenés permisos para gestionar esta vitrina');
    expect(text()).not.toContain('No pudimos cargar las plantillas');
  });

  it('loads the templates for a GESTOR', async () => {
    await renderAs('GESTOR');

    http.expectOne(TEMPLATES_URL).flush([]);
    fixture.detectChanges();

    expect(text()).not.toContain('No tenés permisos para gestionar esta vitrina');
  });

  it('shows the forbidden state when the publish submission answers 403', async () => {
    await renderAs('PROFESSOR');

    http.expectOne(TEMPLATES_URL).flush([]);
    fixture.detectChanges();

    fixture.componentInstance.onSubmit(PAYLOAD);
    http
      .expectOne('/api/market/courses/C1/catalog/manage')
      .flush(
        { status: 403, detail: 'No estás asignado a esta cohorte.' },
        { status: 403, statusText: 'Forbidden' },
      );
    fixture.detectChanges();

    expect(text()).toContain('No tenés permisos para gestionar esta vitrina');
    expect(text()).not.toContain('No pudimos publicar la oferta');
  });

  it('resets the forbidden state when the route navigates to a different course', async () => {
    await renderAs('PROFESSOR');

    http.expectOne(TEMPLATES_URL).flush([]);
    fixture.detectChanges();

    fixture.componentInstance.onSubmit(PAYLOAD);
    http
      .expectOne('/api/market/courses/C1/catalog/manage')
      .flush(
        { status: 403, detail: 'No estás asignado a esta cohorte.' },
        { status: 403, statusText: 'Forbidden' },
      );
    fixture.detectChanges();

    expect(text()).toContain('No tenés permisos para gestionar esta vitrina');

    // The templates resource is keyed only by `canEdit()`, not by `courseId()`, so no
    // new request is made here — this navigation alone must reset the forbidden state.
    fixture.componentRef.setInput('courseId', 'c-2');
    fixture.detectChanges();
    answerPool();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(text()).not.toContain('No tenés permisos para gestionar esta vitrina');
    expect(elementOf(fixture).querySelector('app-offer-form')).not.toBeNull();
  });
});

describe('PublishOfferPageComponent · redesigned editor shell', () => {
  let fixture: ComponentFixture<PublishOfferPageComponent>;
  let service: CatalogManageServiceStub;
  let aiCredits: CourseAiCreditsServiceStub;
  let aiPublish: AiCreditsPublishServiceStub;
  let router: Router;
  let toast: ToastService;
  const closed = signal(false);
  const readOnly = signal(false);
  const resolved = signal(true);
  const failed = signal(false);
  let retried = 0;
  const name = signal<string | null>('Cohorte 2026');

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const text = (): string => textOf(fixture);

  beforeEach(async () => {
    closed.set(false);
    readOnly.set(false);
    resolved.set(true);
    failed.set(false);
    retried = 0;
    name.set('Cohorte 2026');
    service = new CatalogManageServiceStub();
    aiCredits = new CourseAiCreditsServiceStub();
    aiPublish = new AiCreditsPublishServiceStub();
    await TestBed.configureTestingModule({
      imports: [PublishOfferPageComponent],
      providers: [
        provideSpanishI18n(),
        { provide: SystemSettingsService, useValue: createSystemSettingsStub() },
        provideRouter([]),
        { provide: CatalogManageService, useValue: service },
        { provide: CourseAiCreditsService, useValue: aiCredits },
        { provide: AiCreditsPublishService, useValue: aiPublish },
        courseMarketContextDouble(closed, {
          name,
          readOnly,
          resolved,
          failed,
          retry: () => retried++,
        }),
      ],
    }).compileComponents();
    TestBed.inject(TokenStoreService).setFromMe(meWithRole('PROFESSOR'));
    router = TestBed.inject(Router);
    toast = TestBed.inject(ToastService);
    vi.spyOn(router, 'navigate').mockResolvedValue(true);
    vi.spyOn(toast, 'success');
    vi.spyOn(toast, 'error');

    fixture = TestBed.createComponent(PublishOfferPageComponent);
    fixture.componentRef.setInput('courseId', 'COURSE_PROG4_2026');
    fixture.detectChanges();
  });

  it('opens in the side panel of the catalog: the panel carries the title and the way out, only a line for assistive technology stays', () => {
    expect(host().querySelector('app-back-link')).toBeNull();
    expect(host().querySelector('h1')).toBeNull();
    expect(text()).toContain('Sumá una oferta nueva a la vitrina de Cohorte 2026.');
  });

  it('goes back to the catalog when the form is cancelled', () => {
    host().querySelector<HTMLButtonElement>('.offer-actions button')?.click();

    expect(router.navigate).toHaveBeenCalledWith(['/courses', 'COURSE_PROG4_2026', 'market']);
  });

  it('goes back to the catalog with a toast instead of an inline callout once published', () => {
    service.publishResult = of({ id: 9, customName: 'Escudo Rúnico' });

    fixture.componentInstance.onSubmit(PAYLOAD);
    fixture.detectChanges();

    expect(toast.success).toHaveBeenCalledWith(
      '"Escudo Rúnico" ya está en la vitrina de Cohorte 2026.',
    );
    expect(router.navigate).toHaveBeenCalledWith(['/courses', 'COURSE_PROG4_2026', 'market']);
    expect(text()).not.toContain('Oferta publicada');
  });

  it('keeps the form and does not announce anything when the publication fails', () => {
    service.publishResult = throwError(() => new HttpErrorResponse({ status: 504 }));

    fixture.componentInstance.onSubmit(PAYLOAD);
    fixture.detectChanges();

    expect(toast.success).not.toHaveBeenCalled();
    expect(router.navigate).not.toHaveBeenCalled();
    expect(host().querySelector('app-offer-form')).not.toBeNull();
  });

  describe('save failure notice', () => {
    beforeEach(() => vi.useFakeTimers());
    afterEach(() => vi.useRealTimers());

    function failSave(): void {
      service.publishResult = throwError(() => new HttpErrorResponse({ status: 504 }));
      fixture.componentInstance.onSubmit(PAYLOAD);
      fixture.detectChanges();
    }

    const callout = (): HTMLElement =>
      host().querySelector<HTMLElement>('generic-callout.publish-error')!;
    const noticeButton = (index: number): HTMLButtonElement =>
      callout().querySelectorAll<HTMLButtonElement>('button')[index];

    it('stays while the focus is on Retry, even after the pointer enters and leaves', () => {
      failSave();
      noticeButton(0).dispatchEvent(new FocusEvent('focusin', { bubbles: true }));
      callout().dispatchEvent(new MouseEvent('mouseenter'));
      callout().dispatchEvent(new MouseEvent('mouseleave'));
      fixture.detectChanges();

      vi.advanceTimersByTime(10_000);
      fixture.detectChanges();

      expect(callout()).not.toBeNull();
    });

    it('closes after the wait once nothing holds it', () => {
      failSave();

      vi.advanceTimersByTime(10_000);
      fixture.detectChanges();

      expect(host().querySelector('generic-callout.publish-error')).toBeNull();
    });

    it('moves the focus to the form heading when Close removes the notice', () => {
      failSave();
      noticeButton(1).focus();

      noticeButton(1).click();
      fixture.detectChanges();

      expect(host().querySelector('generic-callout.publish-error')).toBeNull();
      expect(document.activeElement).toBe(
        host().querySelector('app-offer-editor-head p[tabindex]'),
      );
    });

    it('moves the focus to the form heading when Retry removes the notice', () => {
      failSave();
      service.publishResult = new Subject<unknown>();
      noticeButton(0).focus();

      noticeButton(0).click();
      fixture.detectChanges();

      expect(host().querySelector('generic-callout.publish-error')).toBeNull();
      expect(document.activeElement).toBe(
        host().querySelector('app-offer-editor-head p[tabindex]'),
      );
    });
  });

  it('forgets the failure, its field errors and its retry when the course changes', () => {
    service.publishResult = throwError(() =>
      apiError('validation-error', 400, 'Campos inválidos.', [
        { field: 'templateId', message: 'La plantilla no existe.' },
      ]),
    );
    fixture.componentInstance.onSubmit(PAYLOAD);
    fixture.detectChanges();
    expect(host().querySelector('generic-callout.publish-error')).not.toBeNull();
    const callsInA = service.publishCalls;

    fixture.componentRef.setInput('courseId', 'COURSE_B');
    fixture.detectChanges();

    expect(host().querySelector('generic-callout.publish-error')).toBeNull();
    expect(fixture.componentInstance.fieldErrors()).toEqual({});
    fixture.componentInstance.retry();
    expect(service.publishCalls).toBe(callsInA);
  });

  it('shows a read-only professor why there is no form, and sends nothing', () => {
    readOnly.set(true);
    fixture.detectChanges();

    expect(host().querySelector('app-offer-form')).toBeNull();
    expect(text()).toContain('solo lectura');

    fixture.componentInstance.onSubmit(PAYLOAD);
    expect(toast.success).not.toHaveBeenCalled();
    expect(service.publishCalls).toBe(0);
  });

  it('offers no form until the cohort context has resolved', () => {
    resolved.set(false);
    fixture.detectChanges();

    expect(host().querySelector('app-offer-form')).toBeNull();

    fixture.componentInstance.onSubmit(PAYLOAD);
    expect(service.publishCalls).toBe(0);
  });

  describe('when the cohort lookup fails', () => {
    beforeEach(() => {
      resolved.set(false);
      failed.set(true);
      fixture.detectChanges();
    });

    it('says so instead of spinning forever, and offers no form', () => {
      expect(text()).toContain('No pudimos cargar el curso');
      expect(host().querySelector('generic-skeleton')).toBeNull();
      expect(host().querySelector('app-offer-form')).toBeNull();
    });

    it('asks the context again from Reintentar', () => {
      Array.from(host().querySelectorAll('button'))
        .find(b => b.textContent?.trim() === 'Reintentar')
        ?.click();

      expect(retried).toBe(1);
    });
  });

  describe('when the course changes while a publication is in flight', () => {
    function startInA(): Subject<unknown> {
      const pending = new Subject<unknown>();
      service.publishResult = pending;
      fixture.componentInstance.onSubmit(PAYLOAD);
      fixture.componentRef.setInput('courseId', 'COURSE_B');
      name.set('Cohorte B');
      fixture.detectChanges();
      return pending;
    }

    it('toasts the cohort it was sent for and leaves the form and the route of the new course alone', () => {
      const form = fixture.debugElement.query(By.directive(OfferFormComponent))
        .componentInstance as OfferFormComponent;
      const markSaved = vi.spyOn(form, 'markSaved');
      const pending = startInA();

      pending.next({ id: 9, customName: 'Escudo Rúnico' });
      fixture.detectChanges();

      expect(toast.success).toHaveBeenCalledWith(
        '"Escudo Rúnico" ya está en la vitrina de Cohorte 2026.',
      );
      expect(markSaved).not.toHaveBeenCalled();
      expect(router.navigate).not.toHaveBeenCalled();
      expect(fixture.componentInstance.isSubmitting()).toBe(false);
    });

    it('does not write the failure into the form of the new course', () => {
      const pending = startInA();

      pending.error(new HttpErrorResponse({ status: 504 }));
      fixture.detectChanges();

      expect(fixture.componentInstance.errorDetail()).toBeUndefined();
      expect(fixture.componentInstance.fieldErrors()).toEqual({});
      expect(toast.error).toHaveBeenCalled();
      expect(fixture.componentInstance.isSubmitting()).toBe(false);
    });

    it('names the cohort it was sent for when an AI credits package is published meanwhile', () => {
      const pending = new Subject<unknown>();
      aiPublish.publishResult = pending;
      fixture.componentInstance.onAiCreditsPublish(AI_SUBMIT);
      fixture.componentRef.setInput('courseId', 'COURSE_B');
      name.set('Cohorte B');
      fixture.detectChanges();

      pending.next({ id: 123, customName: 'Créditos x5000' });

      expect(toast.success).toHaveBeenCalledWith(
        '"Créditos x5000" ya está en la vitrina de Cohorte 2026.',
      );
      expect(router.navigate).not.toHaveBeenCalled();
    });

    it('still acts on the course it was sent for when nothing changed', () => {
      service.publishResult = of({ id: 9, customName: 'Escudo Rúnico' });

      fixture.componentInstance.onSubmit(PAYLOAD);

      expect(router.navigate).toHaveBeenCalledWith(['/courses', 'COURSE_PROG4_2026', 'market']);
    });
  });

  describe('publishing inactive in one request', () => {
    it('sends active false and duration in one POST with no pause PATCH', () => {
      service.publishResult = of({ id: 9, customName: 'Escudo Rúnico' });
      fixture.componentInstance.onSubmit({
        ...PAYLOAD,
        active: false,
        publicationDurationMinutes: 90,
      });
      expect(service.publishCalls).toBe(1);
      expect(service.lastPublishPayload?.active).toBe(false);
      expect(service.lastPublishPayload?.publicationDurationMinutes).toBe(90);
      expect(service.updateCalls).toEqual([]);
      expect(toast.success).toHaveBeenCalledWith(
        '"Escudo Rúnico" quedó guardada en la vitrina de Cohorte 2026, sin publicar.',
      );
      expect(router.navigate).toHaveBeenCalled();
    });
  });

  describe('while a publication is in flight', () => {
    const CREATED = { id: 9, customName: 'Escudo Rúnico', coinPrice: 350 };

    it('ignores a second submit while the first one is pending', () => {
      service.publishResult = new Subject<unknown>();

      fixture.componentInstance.onSubmit(PAYLOAD);
      fixture.componentInstance.onSubmit(PAYLOAD);

      expect(service.publishCalls).toBe(1);
    });

    it('retries the same inactive publish request without a pause', () => {
      service.publishResult = throwError(() => new HttpErrorResponse({ status: 504 }));
      fixture.componentInstance.onSubmit({
        ...PAYLOAD,
        active: false,
        publicationDurationMinutes: 90,
      });
      service.publishResult = of(CREATED);
      fixture.componentInstance.retry();
      expect(service.publishCalls).toBe(2);
      expect(service.lastPublishPayload?.active).toBe(false);
      expect(service.lastPublishPayload?.publicationDurationMinutes).toBe(90);
      expect(service.updateCalls).toEqual([]);
    });
  });

  describe('publishing an AI credits package', () => {
    function form(): OfferFormComponent {
      return fixture.debugElement.query(By.directive(OfferFormComponent))
        .componentInstance as OfferFormComponent;
    }

    it('gives the form what the course pool says, and nothing while it is not known', () => {
      expect(fixture.componentInstance.aiCreditsPool()).toEqual({
        distributable: null,
        salesEnabled: undefined,
      });

      aiCredits.pool.set({ distributableCredits: '500000', marketSalesEnabled: true });
      fixture.detectChanges();

      expect(form().aiCreditsPool()).toEqual({ distributable: 500000, salesEnabled: true });

      aiCredits.pool.set({ distributableCredits: '500000', marketSalesEnabled: false });
      fixture.detectChanges();

      expect(form().aiCreditsPool()?.salesEnabled).toBe(false);
    });

    it('publishes through the three steps, not through the usual publish', () => {
      aiPublish.publishResult = of({ id: 123, customName: 'Créditos x5000' });

      form().aiCreditsPublish.emit(AI_SUBMIT);

      expect(aiPublish.publishCalls).toEqual([['COURSE_PROG4_2026', AI_SUBMIT.request, 40]]);
      expect(service.publishCalls).toBe(0);
      expect(toast.success).toHaveBeenCalledWith(
        '"Créditos x5000" ya está en la vitrina de Cohorte 2026.',
      );
      expect(router.navigate).toHaveBeenCalledWith(['/courses', 'COURSE_PROG4_2026', 'market']);
    });

    it('says the quota could not be reserved, keeps the form, and says the offer stays paused', () => {
      aiPublish.publishResult = throwError(
        () =>
          new AiCreditsPublishError(
            'reserve',
            new HttpErrorResponse({ status: 409, error: { code: 'credit_state_conflict' } }),
            123,
          ),
      );

      fixture.componentInstance.onAiCreditsPublish(AI_SUBMIT);
      fixture.detectChanges();

      expect(text()).toContain(
        'No se pudo reservar el cupo. Revisá que el curso tenga créditos disponibles y la venta habilitada.',
      );
      expect(text()).toContain('La oferta quedó guardada, pausada.');
      expect(router.navigate).not.toHaveBeenCalled();
      expect(host().querySelector('app-offer-form')).not.toBeNull();
    });

    it('retries by finishing the saved offer, never by publishing a second one', () => {
      aiPublish.publishResult = throwError(
        () =>
          new AiCreditsPublishError(
            'reserve',
            new HttpErrorResponse({ status: 503, error: { code: 'credit_store_unavailable' } }),
            123,
          ),
      );
      fixture.componentInstance.onAiCreditsPublish(AI_SUBMIT);
      aiPublish.resumeResult = of({ id: 123, customName: 'Créditos x5000' });

      fixture.componentInstance.retry();

      expect(aiPublish.publishCalls.length).toBe(1);
      expect(aiPublish.resumeCalls).toEqual([
        ['COURSE_PROG4_2026', { offerId: 123, packageCredits: 5000, packages: 40 }],
      ]);
      expect(router.navigate).toHaveBeenCalledWith(['/courses', 'COURSE_PROG4_2026', 'market']);
    });

    it('finishes the saved offer even if the form is sent again, with another size', () => {
      aiPublish.publishResult = throwError(
        () => new AiCreditsPublishError('activate', new HttpErrorResponse({ status: 500 }), 123),
      );
      fixture.componentInstance.onAiCreditsPublish(AI_SUBMIT);
      aiPublish.resumeResult = of({ id: 123, customName: 'Créditos x5000' });

      fixture.componentInstance.onAiCreditsPublish({ ...AI_SUBMIT, packages: 99 });

      expect(aiPublish.publishCalls.length).toBe(1);
      expect(aiPublish.resumeCalls[0][1]).toEqual({
        offerId: 123,
        packageCredits: 5000,
        packages: 40,
      });
    });

    it('treats a refusal of the offer itself like any other publication', () => {
      aiPublish.publishResult = throwError(
        () => new AiCreditsPublishError('create', new HttpErrorResponse({ status: 504 })),
      );

      fixture.componentInstance.onAiCreditsPublish(AI_SUBMIT);
      aiPublish.publishResult = of({ id: 123, customName: 'Créditos x5000' });
      fixture.componentInstance.retry();

      expect(fixture.componentInstance.errorDetail()).toBeUndefined();
      expect(aiPublish.publishCalls.length).toBe(2);
      expect(aiPublish.resumeCalls).toEqual([]);
    });

    it('forgets the package in progress when the course changes', () => {
      aiPublish.publishResult = throwError(
        () => new AiCreditsPublishError('reserve', new HttpErrorResponse({ status: 500 }), 123),
      );
      fixture.componentInstance.onAiCreditsPublish(AI_SUBMIT);

      fixture.componentRef.setInput('courseId', 'COURSE_B');
      fixture.detectChanges();
      fixture.componentInstance.retry();

      expect(aiPublish.resumeCalls).toEqual([]);
    });
  });

  describe('browser prompt and history while leaving (US-11556)', () => {
    function makeDirty(): void {
      const form = fixture.debugElement.query(By.directive(OfferFormComponent));
      (form.componentInstance as OfferFormComponent).customName.set('Oferta a medias');
      fixture.detectChanges();
    }

    function probeBeforeUnload(): boolean {
      const event = new Event('beforeunload', { cancelable: true });
      window.dispatchEvent(event);
      return event.defaultPrevented;
    }

    it('arms the browser prompt only while there are unsaved changes', () => {
      TestBed.tick();
      expect(probeBeforeUnload()).toBe(false);

      makeDirty();
      TestBed.tick();
      expect(probeBeforeUnload()).toBe(true);
    });

    it('stops arming the browser prompt once the page is destroyed', () => {
      makeDirty();
      TestBed.tick();
      expect(probeBeforeUnload()).toBe(true);

      fixture.destroy();
      expect(probeBeforeUnload()).toBe(false);
    });

    it('navigates normally when a Back leave is confirmed and the browser reports no positions', async () => {
      const router = TestBed.inject(Router);
      Object.defineProperty(router, 'currentNavigation', {
        value: () => ({ trigger: 'popstate' }),
      });
      const navigate = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
      makeDirty();

      expect(fixture.componentInstance.canLeave('/courses/COURSE_PROG4_2026/market')).toBe(false);
      fixture.componentInstance.leave.confirm();
      await Promise.resolve();

      expect(navigate).toHaveBeenCalledWith('/courses/COURSE_PROG4_2026/market', {
        replaceUrl: false,
      });
    });

    it('keeps a later leave from the page as a normal push after the user stayed', async () => {
      const router = TestBed.inject(Router);
      Object.defineProperty(router, 'currentNavigation', {
        value: () => ({ trigger: 'popstate' }),
      });
      const navigate = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
      makeDirty();
      fixture.componentInstance.canLeave('/courses/COURSE_PROG4_2026/market');
      fixture.componentInstance.leave.stay();

      Object.defineProperty(router, 'currentNavigation', {
        value: () => ({ trigger: 'imperative' }),
      });
      fixture.componentInstance.canLeave('/courses/COURSE_PROG4_2026/market');
      fixture.componentInstance.leave.confirm();
      await Promise.resolve();

      expect(navigate).toHaveBeenCalledWith('/courses/COURSE_PROG4_2026/market', {
        replaceUrl: false,
      });
    });
  });

  describe('unsaved changes (US-11556)', () => {
    const COURSE_URL = '/courses/COURSE_PROG4_2026/market';

    function makeDirty(): void {
      const form = fixture.debugElement.query(By.directive(OfferFormComponent));
      (form.componentInstance as OfferFormComponent).customName.set('Oferta a medias');
      fixture.detectChanges();
    }

    function modal(): HTMLElement | null {
      return (fixture.nativeElement as HTMLElement).querySelector('generic-confirm-modal');
    }

    it('leaves without asking while the form is untouched', () => {
      expect(fixture.componentInstance.canLeave(COURSE_URL)).toBe(true);
      expect(modal()).toBeNull();
    });

    it('asks before leaving with changes and shows the destructive confirmation', () => {
      makeDirty();

      expect(fixture.componentInstance.canLeave(COURSE_URL)).toBe(false);
      fixture.detectChanges();

      expect(modal()).not.toBeNull();
      expect(text()).toContain('Tenés cambios sin guardar. ¿Salir igual?');
      expect(text()).toContain('Seguir editando');
      expect(text()).toContain('Salir igual');
    });

    it('stays on the page with the form untouched when the user keeps editing', () => {
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
      makeDirty();
      fixture.componentInstance.canLeave(COURSE_URL);
      fixture.detectChanges();

      fixture.componentInstance.leave.stay();
      fixture.detectChanges();

      expect(modal()).toBeNull();
      expect(navigate).not.toHaveBeenCalled();
      expect((fixture.nativeElement as HTMLElement).querySelector('app-offer-form')).not.toBeNull();
    });

    it('resumes the held navigation when the user confirms', async () => {
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
      makeDirty();
      fixture.componentInstance.canLeave(COURSE_URL);

      fixture.componentInstance.leave.confirm();
      await Promise.resolve();
      fixture.detectChanges();

      expect(navigate).toHaveBeenCalledWith(COURSE_URL, { replaceUrl: false });
      expect(modal()).toBeNull();
    });

    it('sends the form Back/Cancel action through the router, so the guard can ask', () => {
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      makeDirty();

      fixture.debugElement.query(By.directive(OfferFormComponent)).triggerEventHandler('cancelled');

      expect(navigate).toHaveBeenCalledWith(['/courses', 'COURSE_PROG4_2026', 'market']);
    });

    it('leaves without asking after a successful save, even if the form still holds its values', async () => {
      const router = TestBed.inject(Router);
      makeDirty();
      const navigate = vi.spyOn(router, 'navigate').mockImplementation(() => {
        expect(fixture.componentInstance.canLeave(COURSE_URL)).toBe(true);
        return Promise.resolve(true);
      });
      service.publishResult = of({ customName: 'x' });
      fixture.componentInstance.onSubmit(PAYLOAD);
      await Promise.resolve();

      expect(navigate).toHaveBeenCalledWith(['/courses', 'COURSE_PROG4_2026', 'market']);
      expect(modal()).toBeNull();
    });
  });
});

describe('PublishOfferPageComponent · mock AI credits template', () => {
  const CREDITS_PAYLOAD: CatalogOfferPublishRequest = {
    templateId: 'tpl-ai-credits',
    itemType: 'AI_CREDITS',
    customName: 'Créditos x50',
    coinPrice: 250,
    configuration: { itemType: 'AI_CREDITS', creditsQuantity: 50 },
  };
  const REAL_CREDITS: BaseTemplate = {
    templateId: 'tpl-ai-credits',
    itemType: 'AI_CREDITS',
    name: 'From tpi-market',
    defaultCoinPrice: 250,
    parameters: [],
    defaultConfiguration: { creditsQuantity: 50 },
  };
  let fixture: ComponentFixture<PublishOfferPageComponent>;
  let service: CatalogManageServiceStub;
  let router: Router;
  let toast: ToastService;

  async function render(i18n: Provider, templates: BaseTemplate[] = []): Promise<void> {
    service = new CatalogManageServiceStub();
    service.templatesValue.set(templates);
    await TestBed.configureTestingModule({
      imports: [PublishOfferPageComponent],
      providers: [
        i18n,
        { provide: SystemSettingsService, useValue: createSystemSettingsStub() },
        provideRouter([]),
        { provide: CatalogManageService, useValue: service },
        { provide: AI_CREDITS_MOCK_ENABLED, useValue: true },
        courseMarketContextDouble(signal(false)),
      ],
    }).compileComponents();
    TestBed.inject(TokenStoreService).setFromMe(meWithRole('PROFESSOR'));
    router = TestBed.inject(Router);
    toast = TestBed.inject(ToastService);
    vi.spyOn(router, 'navigate').mockResolvedValue(true);
    vi.spyOn(toast, 'info');
    fixture = TestBed.createComponent(PublishOfferPageComponent);
    fixture.componentRef.setInput('courseId', 'COURSE_PROG4_2026');
    fixture.detectChanges();
  }

  const form = (): OfferFormComponent =>
    fixture.debugElement.query(By.directive(OfferFormComponent))
      .componentInstance as OfferFormComponent;

  it('offers the mock named in Spanish for a Spanish session', async () => {
    await render(provideSpanishI18n());

    expect(
      form()
        .templates()
        .map(template => template.name),
    ).toEqual(['Paquete de Créditos de IA']);
    expect(form().aiCreditsSimulated()).toBe(true);
  });

  it('offers the mock named in English for an English session', async () => {
    await render(provideEnglishI18n());

    expect(
      form()
        .templates()
        .map(template => template.name),
    ).toEqual(['AI Credits Package']);
  });

  it('renames the mock when the language changes on the same page', async () => {
    const i18n = switchableI18n();
    await render({ provide: I18nPort, useValue: i18n });
    expect(form().templates()[0].name).toBe('Paquete de Créditos de IA');

    await i18n.setLang('en');
    fixture.detectChanges();

    expect(form().templates()[0].name).toBe('AI Credits Package');
  });

  it('simulates the save: no request, a toast and back to the catalog', async () => {
    await render(provideSpanishI18n());

    fixture.componentInstance.onSubmit(CREDITS_PAYLOAD);

    expect(service.publishCalls).toBe(0);
    expect(toast.info).toHaveBeenCalled();
    expect(router.navigate).toHaveBeenCalledWith(['/courses', 'COURSE_PROG4_2026', 'market']);
  });

  it('publishes for real, with no simulation notice, when tpi-market lists tpl-ai-credits', async () => {
    await render(provideSpanishI18n(), [REAL_CREDITS]);
    service.publishResult = of({ id: 9, customName: 'Créditos x50' });

    fixture.componentInstance.onSubmit(CREDITS_PAYLOAD);

    expect(form().aiCreditsSimulated()).toBe(false);
    expect(
      form()
        .templates()
        .map(template => template.name),
    ).toEqual(['From tpi-market']);
    expect(service.publishCalls).toBe(1);
    expect(toast.info).not.toHaveBeenCalled();
  });
});
