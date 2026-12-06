import { SystemSettingsService } from '../../../../core/config/system-settings';
import { createSystemSettingsStub } from '../../../../core/config/system-settings/system-settings.testing';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { HttpErrorResponse, HttpResourceRef, provideHttpClient } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { computed, signal } from '@angular/core';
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
import { textOf } from '../../../../testing/dom.testing';
import { CatalogManageService } from '../../data-access/catalog-manage.service';
import { OfferFormComponent } from '../../ui/offer-form/offer-form.component';
import { EditOfferPageComponent } from './edit-offer-page.component';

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
    instance: '/api/market/courses/COURSE_PROG4_2026/catalog/manage/7',
    requestId: 'request-1',
    errors,
  } as ProblemDetails;
  return new ApiError(problem, problemTypeSlug(problem));
}

/** Raw tpi-market manage offer, as the catalog resource returns it. */
const RAW_OFFER = {
  id: 7,
  courseId: 'COURSE_PROG4_2026',
  templateId: 'tpl-shield-base',
  itemType: 'SHIELD',
  name: 'Escudo Rúnico',
  description: 'Te protege cuando un desafío te sale mal.',
  coinPrice: 350,
  totalStock: 10,
  availableStock: 8,
  unitsSold: 2,
  limitedStock: true,
  active: true,
  configuration: { charges: 2, applicableChallenges: 'ALL' },
};

class CatalogManageServiceStub {
  readonly offerValue = signal<unknown>(RAW_OFFER);
  readonly offerError = signal<unknown>(undefined);
  updateResult: Observable<unknown> = throwError(() => new Error('not set'));
  updateCalls = 0;

  /** Idle (no value) while the page has no valid offer id, like the real resource. */
  catalogOfferResource(
    _courseId: () => string | undefined,
    offerId: () => number | undefined,
  ): HttpResourceRef<unknown> {
    return {
      value: computed(() => (offerId() === undefined ? undefined : this.offerValue())),
      isLoading: signal(false),
      error: this.offerError,
      reload: () => true,
    } as unknown as HttpResourceRef<unknown>;
  }

  update(): Observable<unknown> {
    this.updateCalls++;
    return this.updateResult;
  }
}

describe('EditOfferPageComponent', () => {
  let fixture: ComponentFixture<EditOfferPageComponent>;
  let service: CatalogManageServiceStub;
  const courseClosed = signal(false);

  beforeEach(async () => {
    courseClosed.set(false);
    service = new CatalogManageServiceStub();
    await TestBed.configureTestingModule({
      imports: [EditOfferPageComponent],
      providers: [
        provideSpanishI18n(),
        { provide: SystemSettingsService, useValue: createSystemSettingsStub() },
        provideRouter([]),
        { provide: CatalogManageService, useValue: service },
        courseMarketContextDouble(courseClosed),
      ],
    }).compileComponents();

    TestBed.inject(TokenStoreService).setFromMe(meWithRole('PROFESSOR'));

    fixture = TestBed.createComponent(EditOfferPageComponent);
    fixture.componentRef.setInput('courseId', 'COURSE_PROG4_2026');
    fixture.componentRef.setInput('offerId', '7');
    fixture.detectChanges();
  });

  function submit(): void {
    fixture.componentInstance.onSubmit({ customName: 'x', totalStock: 1 });
    fixture.detectChanges();
  }

  function text(): string {
    return textOf(fixture);
  }

  it('says the offer does not exist without printing the id the URL carried', () => {
    const offerId = '3f2a9c1e-7b4d-4e8a-9d21-5c6b8a0f1e34';
    fixture.componentRef.setInput('offerId', offerId);
    fixture.detectChanges();

    expect(text()).toContain('No encontramos la oferta');
    expect(text()).toContain('La oferta solicitada no existe');
    expect(text()).not.toContain(offerId);
  });

  it('replaces the form with the closed notice when Courses archived the course', () => {
    expect((fixture.nativeElement as HTMLElement).querySelector('app-offer-form')).not.toBeNull();

    courseClosed.set(true);
    fixture.detectChanges();

    expect(text()).toContain('Curso cerrado');
    expect(text()).toContain('no se pueden publicar ni editar ofertas');
    expect((fixture.nativeElement as HTMLElement).querySelector('app-offer-form')).toBeNull();
  });

  it('shows the closed notice, not the raw detail, when tpi-market answers course-closed', () => {
    service.updateResult = throwError(() =>
      apiError('course-closed', 403, 'El curso 3f2a-uuid está cerrado: no admite cambios.'),
    );

    submit();

    expect(text()).toContain('Curso cerrado');
    expect(text()).not.toContain('3f2a-uuid');
    expect(fixture.componentInstance.forbidden()).toBe(false);
    expect((fixture.nativeElement as HTMLElement).querySelector('app-offer-form')).toBeNull();
  });

  it('shows the problem detail and marks the invalid fields on a 400 from tpi-market', () => {
    service.updateResult = throwError(() =>
      apiError('validation-error', 400, 'La solicitud contiene campos inválidos.', [
        { field: 'customName', message: 'El nombre es demasiado corto.' },
        { field: 'totalStock', message: 'No puede ser menor que las unidades vendidas.' },
      ]),
    );

    submit();

    expect(text()).toContain('La solicitud contiene campos inválidos.');
    // The edit form opens on the general step, so the name error is on screen.
    expect(text()).toContain('El nombre es demasiado corto.');
    expect(fixture.componentInstance.fieldErrors()).toEqual({
      customName: 'El nombre es demasiado corto.',
      totalStock: 'No puede ser menor que las unidades vendidas.',
    });
    expect(fixture.componentInstance.isSubmitting()).toBe(false);
  });

  it('shows the real status when the failure is not problem+json', () => {
    service.updateResult = throwError(() => new HttpErrorResponse({ status: 502 }));

    submit();

    expect(text()).toContain('La solicitud falló (estado 502).');
    expect(text()).not.toContain('undefined');
  });

  it('shows the problem detail when the offer cannot be loaded', () => {
    // A 403 gets its own forbidden state instead (professor-catalog-entry ext. 1),
    // so this exercises the generic callout with a different status.
    service.offerError.set(
      apiError('service-unavailable', 503, 'La tienda no está disponible en este momento.'),
    );
    fixture.detectChanges();

    expect(text()).toContain('No pudimos cargar la oferta');
    expect(text()).toContain('La tienda no está disponible en este momento.');
  });

  it('says the offer does not exist, with no retry, when tpi-market answers 404', () => {
    service.offerError.set(apiError('catalog-offer-not-found', 404, 'La oferta 7 no existe.'));
    fixture.detectChanges();

    expect(text()).toContain('No encontramos la oferta');
    expect(text()).not.toContain('No pudimos cargar la oferta');
    expect(text()).not.toContain('La oferta 7 no existe.');
  });

  it('opens a paused offer in the form', () => {
    service.offerValue.set({ ...RAW_OFFER, active: false, publicationRemainingMinutes: 30 });
    fixture.detectChanges();

    expect(fixture.componentInstance.offer()?.active).toBe(false);
    expect((fixture.nativeElement as HTMLElement).querySelector('app-offer-form')).not.toBeNull();
  });

  describe('browser prompt and history while leaving (US-11556)', () => {
    function makeDirty(): void {
      const form = fixture.debugElement.query(By.directive(OfferFormComponent));
      (form.componentInstance as OfferFormComponent).coinPrice.set('999');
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
      (form.componentInstance as OfferFormComponent).coinPrice.set('999');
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
      service.updateResult = of({ customName: 'x' });
      submit();
      await Promise.resolve();

      expect(navigate).toHaveBeenCalledWith(['/courses', 'COURSE_PROG4_2026', 'market']);
      expect(modal()).toBeNull();
    });
  });
});

const CATALOG_URL = '/api/market/courses/C1/catalog/manage';

describe('EditOfferPageComponent · forbidden state (professor-catalog-entry ext. 1)', () => {
  let fixture: ComponentFixture<EditOfferPageComponent>;
  let http: HttpTestingController;

  function text(): string {
    return textOf(fixture);
  }

  /** The GET of one offer by id; the PATCH of a save goes to the same URL. */
  function getOffer(id = 7, course = 'C1'): TestRequest {
    return http.expectOne(
      r => r.method === 'GET' && r.url === `/api/market/courses/${course}/catalog/manage/${id}`,
    );
  }

  async function renderAs(role: Role): Promise<void> {
    await TestBed.configureTestingModule({
      imports: [EditOfferPageComponent],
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

    fixture = TestBed.createComponent(EditOfferPageComponent);
    fixture.componentRef.setInput('courseId', 'C1');
    fixture.componentRef.setInput('offerId', '7');
    fixture.detectChanges();
  }

  afterEach(() => {
    try {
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

  it('shows the forbidden state instead of the generic callout when the offer answers 403', async () => {
    await renderAs('PROFESSOR');

    getOffer().flush(
      { status: 403, detail: 'No estás asignado a esta cohorte.' },
      { status: 403, statusText: 'Forbidden' },
    );
    await fixture.whenStable();
    fixture.detectChanges();

    expect(text()).toContain('No tenés permisos para gestionar esta vitrina');
    expect(text()).not.toContain('No pudimos cargar la oferta');
  });

  it('reads only the offer of the route, never the whole catalog', async () => {
    await renderAs('PROFESSOR');

    getOffer().flush(RAW_OFFER);
    await fixture.whenStable();
    fixture.detectChanges();

    http.expectNone(r => r.url.startsWith(`${CATALOG_URL}?`));
    expect((fixture.nativeElement as HTMLElement).querySelector('app-offer-form')).not.toBeNull();
  });

  it('makes no request for an id that cannot be an offer', async () => {
    await renderAs('PROFESSOR');
    getOffer().flush(RAW_OFFER);
    await fixture.whenStable();

    fixture.componentRef.setInput('offerId', 'abc');
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    http.expectNone(() => true);
    expect(text()).toContain('No encontramos la oferta');
  });

  it('says the offer does not exist when tpi-market answers 404', async () => {
    await renderAs('PROFESSOR');

    getOffer().flush(
      { status: 404, detail: 'La oferta 7 no existe.' },
      { status: 404, statusText: 'Not Found' },
    );
    await fixture.whenStable();
    fixture.detectChanges();

    expect(text()).toContain('No encontramos la oferta');
    expect(text()).not.toContain('No pudimos cargar la oferta');
  });

  it('loads the offer for a GESTOR', async () => {
    await renderAs('GESTOR');

    getOffer().flush(RAW_OFFER);
    await fixture.whenStable();
    fixture.detectChanges();

    expect(text()).not.toContain('No tenés permisos para gestionar esta vitrina');
  });

  it('shows the forbidden state when the update submission answers 403', async () => {
    await renderAs('PROFESSOR');

    getOffer().flush(RAW_OFFER);
    await fixture.whenStable();
    fixture.detectChanges();

    fixture.componentInstance.onSubmit({ customName: 'x', totalStock: 1 });
    http
      .expectOne(`${CATALOG_URL}/7`)
      .flush(
        { status: 403, detail: 'No estás asignado a esta cohorte.' },
        { status: 403, statusText: 'Forbidden' },
      );
    fixture.detectChanges();

    expect(text()).toContain('No tenés permisos para gestionar esta vitrina');
    expect(text()).not.toContain('No pudimos guardar los cambios');
  });

  it('resets the forbidden state when the route navigates to a different offer', async () => {
    await renderAs('PROFESSOR');

    getOffer().flush(RAW_OFFER);
    await fixture.whenStable();
    fixture.detectChanges();

    fixture.componentInstance.onSubmit({ customName: 'x', totalStock: 1 });
    http
      .expectOne(`${CATALOG_URL}/7`)
      .flush(
        { status: 403, detail: 'No estás asignado a esta cohorte.' },
        { status: 403, statusText: 'Forbidden' },
      );
    fixture.detectChanges();

    expect(text()).toContain('No tenés permisos para gestionar esta vitrina');

    // The navigation alone resets the forbidden state; the new offer is then read by id.
    fixture.componentRef.setInput('offerId', '9');
    fixture.detectChanges();
    getOffer(9).flush({ ...RAW_OFFER, id: 9 });
    await fixture.whenStable();
    fixture.detectChanges();

    expect(text()).not.toContain('No tenés permisos para gestionar esta vitrina');
  });

  it('resets the forbidden state when the route navigates to a different course', async () => {
    await renderAs('PROFESSOR');

    getOffer().flush(RAW_OFFER);
    await fixture.whenStable();
    fixture.detectChanges();

    fixture.componentInstance.onSubmit({ customName: 'x', totalStock: 1 });
    http
      .expectOne(`${CATALOG_URL}/7`)
      .flush(
        { status: 403, detail: 'No estás asignado a esta cohorte.' },
        { status: 403, statusText: 'Forbidden' },
      );
    fixture.detectChanges();

    expect(text()).toContain('No tenés permisos para gestionar esta vitrina');

    fixture.componentRef.setInput('courseId', 'c-2');
    fixture.detectChanges();
    getOffer(7, 'c-2').flush(RAW_OFFER);
    await fixture.whenStable();
    fixture.detectChanges();

    expect(text()).not.toContain('No tenés permisos para gestionar esta vitrina');
  });
});

describe('EditOfferPageComponent · redesigned editor shell', () => {
  let fixture: ComponentFixture<EditOfferPageComponent>;
  let service: CatalogManageServiceStub;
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
    await TestBed.configureTestingModule({
      imports: [EditOfferPageComponent],
      providers: [
        provideSpanishI18n(),
        { provide: SystemSettingsService, useValue: createSystemSettingsStub() },
        provideRouter([]),
        { provide: CatalogManageService, useValue: service },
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

    fixture = TestBed.createComponent(EditOfferPageComponent);
    fixture.componentRef.setInput('courseId', 'COURSE_PROG4_2026');
    fixture.componentRef.setInput('offerId', '7');
    fixture.detectChanges();
  });

  it('opens in the side panel of the catalog: the panel carries the title and the way out, only a line for assistive technology stays', () => {
    expect(host().querySelector('app-back-link')).toBeNull();
    expect(host().querySelector('h1')).toBeNull();
    expect(text()).toContain('Los cambios se ven en la tienda de Cohorte 2026 apenas guardás.');
  });

  it('opens the editor on the information step', () => {
    expect(host().querySelector('app-offer-form')).not.toBeNull();
    expect(text()).toContain('Cómo la ven tus alumnos');
  });

  it('goes back to the catalog with a toast instead of an inline callout once saved', () => {
    service.updateResult = of({ id: 7, customName: 'Escudo Rúnico' });

    fixture.componentInstance.onSubmit({ customName: 'Escudo Rúnico', totalStock: 1 });
    fixture.detectChanges();

    expect(toast.success).toHaveBeenCalledWith('Guardaste los cambios de "Escudo Rúnico".');
    expect(router.navigate).toHaveBeenCalledWith(['/courses', 'COURSE_PROG4_2026', 'market']);
    expect(text()).not.toContain('Oferta actualizada');
  });

  it('keeps the form when the save fails', () => {
    service.updateResult = throwError(() => new HttpErrorResponse({ status: 504 }));

    fixture.componentInstance.onSubmit({ customName: 'x', totalStock: 1 });
    fixture.detectChanges();

    expect(toast.success).not.toHaveBeenCalled();
    expect(host().querySelector('app-offer-form')).not.toBeNull();
  });

  describe('save failure notice', () => {
    beforeEach(() => vi.useFakeTimers());
    afterEach(() => vi.useRealTimers());

    function failSave(): void {
      service.updateResult = throwError(() => new HttpErrorResponse({ status: 504 }));
      fixture.componentInstance.onSubmit({ customName: 'x', totalStock: 1 });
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
      service.updateResult = new Subject<unknown>();
      noticeButton(0).focus();

      noticeButton(0).click();
      fixture.detectChanges();

      expect(host().querySelector('generic-callout.publish-error')).toBeNull();
      expect(document.activeElement).toBe(
        host().querySelector('app-offer-editor-head p[tabindex]'),
      );
    });
  });

  it('says so when the offer is not in the catalog', () => {
    service.offerError.set(apiError('catalog-offer-not-found', 404, 'No existe.'));
    fixture.detectChanges();

    expect(text()).toContain('No encontramos la oferta');
    expect(host().querySelector('app-offer-form')).toBeNull();
  });

  it('shows a read-only professor why there is no form, and sends nothing', () => {
    readOnly.set(true);
    fixture.detectChanges();

    expect(host().querySelector('app-offer-form')).toBeNull();
    expect(text()).toContain('solo lectura');

    fixture.componentInstance.onSubmit({ customName: 'x' });
    expect(service.updateCalls).toBe(0);
  });

  it('offers no form until the cohort context has resolved', () => {
    resolved.set(false);
    fixture.detectChanges();

    expect(host().querySelector('app-offer-form')).toBeNull();

    fixture.componentInstance.onSubmit({ customName: 'x' });
    expect(service.updateCalls).toBe(0);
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
});
