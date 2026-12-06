import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { Router, provideRouter } from '@angular/router';

import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { ToastService } from '../../../../core/services/toast.service';
import { courseMarketContextDouble } from '../../../../testing/course-market-context.testing';
import { elementOf, textOf } from '../../../../testing/dom.testing';
import { meWithRole } from '../../../../testing/me-with-role.testing';
import {
  AuctionFormValue,
  emptyAuctionForm,
  localDateTimeValue,
} from '../../data-access/auction-form';
import { wireCatalogPage } from '../../data-access/catalog-page.testing';
import { toMarketDateTime } from '../../data-access/goal-closes-at';
import { AuctionFormComponent } from '../../ui/auction-form/auction-form.component';
import { MANAGE_COURSE_ROUTES } from '../../marketplace.routes';
import { unsavedChangesGuard } from '../../../../core/guards/unsaved-changes.guard';
import { AuctionFormPageComponent } from './auction-form-page.component';

const BASE = '/api/market/courses/C1/auctions';
const TEMPLATES = [
  {
    template_id: 'shield',
    item_type: 'SHIELD',
    name: 'Escudo',
    default_coin_price: 100,
    parameters: [],
    default_configuration: {},
  },
  {
    template_id: 'life',
    item_type: 'LIFE',
    name: 'Vida extra',
    default_coin_price: 100,
    parameters: [],
    default_configuration: {},
  },
  {
    template_id: 'tpl-ai-credits',
    item_type: 'AI_CREDITS',
    name: 'Paquete de Créditos de IA',
    default_coin_price: 250,
    parameters: [],
    default_configuration: { credits_quantity: 50 },
  },
];

/** The course shop as tpi-market lists it: a life and a skin, which no lot can copy, and a boost. */
const SHOP = [
  { id: 1, item_type: 'LIFE', name: 'Vida', configuration: { lives_granted: 1 } },
  { id: 2, item_type: 'ROBOT_SKIN', name: 'Skin dorada', configuration: {} },
  {
    id: 120,
    item_type: 'BOOST_COINS',
    name: 'Monedas',
    configuration: { multiplier: 2, boost_mode: 'PER_EXAM', attempts: 3 },
  },
].map(offer => ({
  course_id: 'C1',
  template_id: 'tpl',
  coin_price: 10,
  units_sold: 0,
  active: true,
  ...offer,
}));

const FORM: AuctionFormValue = {
  ...emptyAuctionForm(),
  templateId: 'shield',
  itemType: 'SHIELD',
  charges: '2',
  // A day after now; the duration is measured again when the form is sent.
  closes: localDateTimeValue(new Date(Date.now() + 1440 * 60000)),
  finalPhase: '30',
};

describe('AuctionFormPageComponent', () => {
  let fixture: ComponentFixture<AuctionFormPageComponent>;
  let http: HttpTestingController;
  let navigate: ReturnType<typeof vi.spyOn>;

  const readOnly = signal(false);
  const contextFailed = signal(false);
  const contextResolved = signal(true);
  const retryCourse = vi.fn();

  async function render(auctionId?: string, flushTemplates = true): Promise<void> {
    await TestBed.configureTestingModule({
      imports: [AuctionFormPageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        courseMarketContextDouble(signal(false), {
          name: signal('Programación II'),
          readOnly,
          failed: contextFailed,
          resolved: contextResolved,
          retry: retryCourse,
        }),
      ],
    }).compileComponents();
    TestBed.inject(TokenStoreService).setFromMe(meWithRole('PROFESSOR'));
    http = TestBed.inject(HttpTestingController);
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    fixture = TestBed.createComponent(AuctionFormPageComponent);
    fixture.componentRef.setInput('courseId', 'C1');
    if (auctionId) fixture.componentRef.setInput('auctionId', auctionId);
    fixture.detectChanges();
    TestBed.tick();
    if (flushTemplates) http.expectOne('/api/market/templates').flush(TEMPLATES);
    // The shop offers a lot can copy: the whole course catalog, read once.
    for (const request of http.match(req =>
      req.url.startsWith('/api/market/courses/C1/catalog/manage'),
    )) {
      request.flush(wireCatalogPage(SHOP));
    }
  }

  async function settle(): Promise<void> {
    await fixture.whenStable();
    fixture.detectChanges();
  }

  function form(): AuctionFormComponent {
    return fixture.debugElement.query(By.directive(AuctionFormComponent))
      .componentInstance as AuctionFormComponent;
  }

  beforeEach(() => {
    readOnly.set(false);
    contextFailed.set(false);
    contextResolved.set(true);
    retryCourse.mockClear();
  });

  afterEach(() => {
    try {
      http.verify();
    } finally {
      TestBed.resetTestingModule();
    }
  });

  it('tells a read-only professor that they cannot create auctions here, instead of a blank page', async () => {
    readOnly.set(true);
    await render();
    await settle();

    expect(textOf(fixture)).toContain('Solo lectura');
    expect(textOf(fixture)).toContain('Nueva subasta');
    expect(fixture.debugElement.query(By.directive(AuctionFormComponent))).toBeNull();
  });

  it('says the course lookup failed and retries it, instead of a blank page', async () => {
    contextFailed.set(true);
    contextResolved.set(false);
    await render();
    await settle();

    expect(textOf(fixture)).toContain('No pudimos cargar el curso');
    const retry = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll('button'),
    ).find(button => button.textContent?.includes('Reintentar'));
    retry?.click();
    expect(retryCourse).toHaveBeenCalledTimes(1);
  });

  it('heads the form with a way back to Subastas and offers no life or AI credits template', async () => {
    await render();
    await settle();

    expect(textOf(fixture)).toContain('Nueva subasta');
    expect(textOf(fixture)).toContain('Subastá un ítem entre los alumnos de Programación II.');
    expect(textOf(fixture)).toContain('Volver a Subastas');
    expect(
      form()
        .templates()
        .map(template => template.templateId),
    ).toEqual(['shield']);
  });

  it('keeps a single page heading while the templates load', async () => {
    await render(undefined, false);
    fixture.detectChanges();

    const topHeadings = elementOf(fixture).querySelectorAll('h1, [role="heading"][aria-level="1"]');
    expect(topHeadings.length).toBe(1);
    http.expectOne('/api/market/templates').flush(TEMPLATES);
  });

  it('saves a draft and goes back to the list with a toast', async () => {
    await render();
    await settle();
    const success = vi.spyOn(TestBed.inject(ToastService), 'success');

    form().submitted.emit({ ...FORM, launch: 'DRAFT' });
    const request = http.expectOne(`${BASE}/drafts`);
    expect(request.request.method).toBe('POST');
    const body = request.request.body as { lot: { template_id: string }; duration_minutes: number };
    expect(body.lot.template_id).toBe('shield');
    // The close keeps whole minutes, so the seconds of "now" can move it by one.
    expect(Math.abs(body.duration_minutes - 1440)).toBeLessThanOrEqual(1);
    request.flush({ id: 'a1', status: 'DRAFT', mode: 'VISIBLE', version: 0 });

    expect(success).toHaveBeenCalledWith('Borrador de subasta guardado.');
    expect(navigate).toHaveBeenCalledWith(['/courses', 'C1', 'market', 'auctions']);
  });

  it('offers the boosts of the shop and saves a draft that copies one, with no template', async () => {
    await render();
    await settle();

    expect(
      form()
        .offers()
        .map(offer => offer.name),
    ).toEqual(['Monedas']);

    form().submitted.emit({
      ...FORM,
      source: 'OFFER',
      offerId: 120,
      templateId: '',
      itemType: 'BOOST_COINS',
      launch: 'DRAFT',
    });
    const request = http.expectOne(`${BASE}/drafts`);
    const body = request.request.body as { lot: Record<string, unknown> };
    expect(body.lot).toEqual({ source_offer_id: 120 });
    request.flush({ id: 'a1', status: 'DRAFT', mode: 'VISIBLE', version: 0 });
  });

  it('schedules a new auction as a draft and then its opening', async () => {
    await render();
    await settle();

    form().submitted.emit({ ...FORM, launch: 'SCHEDULED', start: '2030-10-28T09:00' });
    http
      .expectOne(`${BASE}/drafts`)
      .flush({ id: 'a1', status: 'DRAFT', mode: 'VISIBLE', version: 0 });
    const schedule = http.expectOne(`${BASE}/a1/schedule`);
    expect(schedule.request.body).toEqual({
      scheduled_start_at: toMarketDateTime('2030-10-28T09:00'),
      version: 0,
    });
    schedule.flush({ id: 'a1', status: 'SCHEDULED', mode: 'VISIBLE', version: 1 });
    expect(navigate).toHaveBeenCalled();
  });

  it('does not create a second draft when scheduling failed and the professor retries', async () => {
    await render();
    await settle();
    const scheduled = { ...FORM, launch: 'SCHEDULED' as const, start: '2030-10-28T09:00' };
    const error = vi.spyOn(TestBed.inject(ToastService), 'error');

    form().submitted.emit(scheduled);
    http
      .expectOne(`${BASE}/drafts`)
      .flush({ id: 'a1', status: 'DRAFT', mode: 'VISIBLE', version: 0 });
    http.expectOne(`${BASE}/a1/schedule`).flush({}, { status: 500, statusText: 'Error' });
    await settle();
    expect(error.mock.calls[0]?.[0]).toBe('No pudimos guardar la subasta');
    expect(navigate).not.toHaveBeenCalled();

    // The retry edits the draft that already exists, then schedules it: no POST /drafts.
    form().submitted.emit(scheduled);
    const patch = http.expectOne(`${BASE}/a1`);
    expect(patch.request.method).toBe('PATCH');
    http.expectNone(`${BASE}/drafts`);
    patch.flush({ id: 'a1', status: 'DRAFT', mode: 'VISIBLE', version: 1 });
    const schedule = http.expectOne(`${BASE}/a1/schedule`);
    expect(schedule.request.body).toEqual({
      scheduled_start_at: toMarketDateTime('2030-10-28T09:00'),
      version: 1,
    });
    schedule.flush({ id: 'a1', status: 'SCHEDULED', mode: 'VISIBLE', version: 2 });
    expect(navigate).toHaveBeenCalled();
  });

  it('reads the version of a created draft that came back without one, never sending 0', async () => {
    await render();
    await settle();

    form().submitted.emit({ ...FORM, launch: 'SCHEDULED', start: '2030-10-28T09:00' });
    http.expectOne(`${BASE}/drafts`).flush({ id: 'a1', status: 'DRAFT', mode: 'VISIBLE' });
    const read = http.expectOne(`${BASE}/a1`);
    expect(read.request.method).toBe('GET');
    http.expectNone(`${BASE}/a1/schedule`);
    read.flush({ id: 'a1', status: 'DRAFT', mode: 'VISIBLE', version: 5 });
    const schedule = http.expectOne(`${BASE}/a1/schedule`);
    expect((schedule.request.body as { version: number }).version).toBe(5);
    schedule.flush({ id: 'a1', status: 'SCHEDULED', mode: 'VISIBLE', version: 6 });
  });

  it('launches an auction right away when it opens now', async () => {
    await render();
    await settle();

    form().submitted.emit({ ...FORM, launch: 'OPEN' });
    const request = http.expectOne(BASE);
    expect(request.request.method).toBe('POST');
    request.flush({ id: 'a1', status: 'OPEN', mode: 'VISIBLE', version: 0 });
    expect(navigate).toHaveBeenCalled();
  });

  it('sends allow_rebid_after_withdrawal in snake_case for a blind auction that turned it on', async () => {
    await render();
    await settle();

    form().submitted.emit({
      ...FORM,
      mode: 'BLIND',
      allowRebidAfterWithdrawal: true,
      launch: 'OPEN',
    });
    const request = http.expectOne(BASE);
    const body = request.request.body as Record<string, unknown>;
    expect(body['allow_rebid_after_withdrawal']).toBe(true);
    expect('allowRebidAfterWithdrawal' in body).toBe(false);
    request.flush({ id: 'a1', status: 'OPEN', mode: 'BLIND', version: 0 });
  });

  it('leaves it out of the body of a visible auction, even if it was left on', async () => {
    await render();
    await settle();

    form().submitted.emit({ ...FORM, allowRebidAfterWithdrawal: true, launch: 'OPEN' });
    const request = http.expectOne(BASE);
    expect(
      'allow_rebid_after_withdrawal' in (request.request.body as Record<string, unknown>),
    ).toBe(false);
    request.flush({ id: 'a1', status: 'OPEN', mode: 'VISIBLE', version: 0 });
  });

  it('keeps the form and explains a failed save in a toast, not a banner that stays', async () => {
    await render();
    await settle();
    const error = vi.spyOn(TestBed.inject(ToastService), 'error');

    form().submitted.emit({ ...FORM, launch: 'DRAFT' });
    http.expectOne(`${BASE}/drafts`).flush({}, { status: 500, statusText: 'Error' });
    await settle();

    expect(error.mock.calls[0]?.[0]).toBe('No pudimos guardar la subasta');
    expect(error.mock.calls[0]?.[1]).toBe(
      'El servidor no pudo guardar la subasta. Intentá de nuevo en unos minutos.',
    );
    expect(textOf(fixture)).not.toContain('No pudimos guardar la subasta');
    expect(form()).toBeTruthy();
    expect(navigate).not.toHaveBeenCalled();
  });

  it('shows our text, not the gateway English, when the server fails with a message', async () => {
    await render();
    await settle();
    const error = vi.spyOn(TestBed.inject(ToastService), 'error');

    form().submitted.emit({ ...FORM, launch: 'DRAFT' });
    http
      .expectOne(`${BASE}/drafts`)
      .flush(
        { status: 503, title: 'Service Unavailable', detail: 'Upstream service unavailable' },
        { status: 503, statusText: 'Service Unavailable' },
      );
    await settle();

    expect(error.mock.calls[0]?.[1]).toBe(
      'El servidor no pudo guardar la subasta. Intentá de nuevo en unos minutos.',
    );
  });

  it('still shows the reason tpi-market gives for a refused save', async () => {
    await render();
    await settle();
    const error = vi.spyOn(TestBed.inject(ToastService), 'error');

    form().submitted.emit({ ...FORM, launch: 'DRAFT' });
    http
      .expectOne(`${BASE}/drafts`)
      .flush(
        { status: 400, title: 'Bad Request', detail: 'La plantilla no existe.' },
        { status: 400, statusText: 'Bad Request' },
      );
    await settle();

    expect(error.mock.calls[0]?.[1]).toBe('La plantilla no existe.');
  });

  it('lets a saved draft move its lot to a shop offer, clearing the template', async () => {
    await render('a1');
    http.expectOne(`${BASE}/a1`).flush({
      id: 'a1',
      status: 'DRAFT',
      mode: 'VISIBLE',
      version: 3,
      lot: { template_id: 'shield', item_type: 'SHIELD', configuration: { charges: 2 } },
      duration_minutes: 1440,
    });
    await settle();
    expect(form().sourceLocked()).toBe(false);

    form().submitted.emit({
      ...form().value(),
      source: 'OFFER',
      offerId: 120,
      templateId: '',
      itemType: 'BOOST_COINS',
    });
    const patch = http.expectOne(`${BASE}/a1`);
    const body = patch.request.body as { lot: Record<string, unknown>; source_offer_id: unknown };
    expect(body.lot['source_offer_id']).toBe(120);
    expect(body.lot['template_id']).toBeNull();
    expect(body.lot['configuration']).toBeNull();
    expect(body.source_offer_id).toBeNull();
    patch.flush({ id: 'a1', status: 'DRAFT', mode: 'VISIBLE', version: 4 });
  });

  it('keeps the source of a scheduled auction: the form does not offer to change it', async () => {
    await render('a1');
    http.expectOne(`${BASE}/a1`).flush({
      id: 'a1',
      status: 'SCHEDULED',
      mode: 'VISIBLE',
      version: 3,
      scheduled_start_at: '2030-10-28T12:00:00',
      lot: { template_id: 'shield', item_type: 'SHIELD', configuration: { charges: 2 } },
      duration_minutes: 1440,
    });
    await settle();

    expect(form().sourceLocked()).toBe(true);
  });

  it('edits a saved draft with a merge patch carrying its version', async () => {
    await render('a1');
    http.expectOne(`${BASE}/a1`).flush({
      id: 'a1',
      status: 'DRAFT',
      mode: 'VISIBLE',
      version: 3,
      lot: {
        template_id: 'shield',
        item_type: 'SHIELD',
        name: 'Escudo del final',
        configuration: { charges: 2 },
      },
      duration_minutes: 1440,
      final_phase_minutes: 30,
    });
    await settle();

    expect(textOf(fixture)).toContain('Editar subasta');
    expect(form().value().name).toBe('Escudo del final');

    form().submitted.emit({ ...form().value(), base: '50' });
    const patch = http.expectOne(`${BASE}/a1`);
    expect(patch.request.method).toBe('PATCH');
    const body = patch.request.body as { version: number; base_amount: number };
    expect(body.version).toBe(3);
    expect(body.base_amount).toBe(50);
    patch.flush({ id: 'a1', status: 'DRAFT', mode: 'VISIBLE', version: 4 });
    expect(navigate).toHaveBeenCalled();
  });

  it('opens a saved draft right away after saving its edits, with the new version', async () => {
    await render('a1');
    http.expectOne(`${BASE}/a1`).flush({
      id: 'a1',
      status: 'DRAFT',
      mode: 'VISIBLE',
      version: 3,
      lot: {
        template_id: 'shield',
        item_type: 'SHIELD',
        name: 'Escudo del final',
        configuration: { charges: 2 },
      },
      duration_minutes: 1440,
      final_phase_minutes: 30,
    });
    await settle();

    form().submitted.emit({ ...form().value(), launch: 'OPEN' });
    const patch = http.expectOne(`${BASE}/a1`);
    expect(patch.request.method).toBe('PATCH');
    expect((patch.request.body as { version: number }).version).toBe(3);
    http.expectNone(`${BASE}/a1/open`);
    patch.flush({ id: 'a1', status: 'DRAFT', mode: 'VISIBLE', version: 4 });

    const open = http.expectOne(`${BASE}/a1/open`);
    expect(open.request.method).toBe('POST');
    expect(open.request.body).toEqual({ version: 4 });
    open.flush({ id: 'a1', status: 'OPEN', mode: 'VISIBLE', version: 5 });
    expect(navigate).toHaveBeenCalled();
  });

  it('does not edit an auction that already opened', async () => {
    await render('a1');
    http.expectOne(`${BASE}/a1`).flush({ id: 'a1', status: 'OPEN', mode: 'VISIBLE', version: 3 });
    await settle();

    expect(textOf(fixture)).toContain('Solo se pueden editar los borradores');
    expect(fixture.debugElement.query(By.directive(AuctionFormComponent))).toBeNull();
  });
  describe('leaving with unsaved changes', () => {
    const LIST_URL = '/courses/C1/market/auctions';

    function confirmModal(): Element | null {
      return elementOf(fixture).querySelector('generic-confirm-modal');
    }

    it('guards the create and edit routes', async () => {
      const flatten = (routes: typeof MANAGE_COURSE_ROUTES): typeof MANAGE_COURSE_ROUTES =>
        routes.flatMap(route => [route, ...flatten(route.children ?? [])]);
      // The pages are lazy: resolve each route's loadComponent to find the form routes.
      const lazyRoutes = flatten(MANAGE_COURSE_ROUTES).flatMap(route =>
        route.loadComponent ? [{ route, load: route.loadComponent }] : [],
      );
      const resolved = await Promise.all(
        lazyRoutes.map(async ({ route, load }) => ({
          route,
          component: await (load() as Promise<unknown>),
        })),
      );
      const formRoutes = resolved
        .filter(({ component }) => component === AuctionFormPageComponent)
        .map(({ route }) => route);

      expect(formRoutes.map(route => route.path)).toEqual([
        'publish/auction',
        'new',
        ':auctionId/edit',
      ]);
      for (const route of formRoutes) {
        expect(route.canDeactivate ?? []).toContain(unsavedChangesGuard);
      }
    });

    it('leaves without asking while the form is untouched', async () => {
      await render();
      await settle();

      expect(fixture.componentInstance.canLeave(LIST_URL)).toBe(true);
      expect(confirmModal()).toBeNull();
    });

    it('asks before leaving with changes and stays when the professor keeps editing', async () => {
      await render();
      await settle();
      form().patch({ name: 'Escudo a medias' });
      fixture.detectChanges();

      expect(fixture.componentInstance.canLeave(LIST_URL)).toBe(false);
      fixture.detectChanges();
      expect(textOf(fixture)).toContain('Tenés cambios sin guardar. ¿Salir igual?');

      fixture.componentInstance.leave.stay();
      fixture.detectChanges();
      expect(confirmModal()).toBeNull();
      expect(form().value().name).toBe('Escudo a medias');
    });

    it('resumes the held navigation once the professor confirms', async () => {
      await render();
      await settle();
      const navigateByUrl = vi
        .spyOn(TestBed.inject(Router), 'navigateByUrl')
        .mockResolvedValue(true);
      form().patch({ name: 'Escudo a medias' });
      fixture.componentInstance.canLeave(LIST_URL);
      fixture.detectChanges();

      fixture.componentInstance.leave.confirm();
      fixture.detectChanges();

      expect(navigateByUrl).toHaveBeenCalledWith(LIST_URL, { replaceUrl: false });
      expect(confirmModal()).toBeNull();
    });

    it('does not count a loaded auction as a change until it is edited', async () => {
      await render('a1');
      http.expectOne(`${BASE}/a1`).flush({
        id: 'a1',
        status: 'DRAFT',
        mode: 'VISIBLE',
        version: 3,
        lot: { template_id: 'shield', item_type: 'SHIELD', name: 'Escudo', configuration: {} },
        duration_minutes: 1440,
        final_phase_minutes: 30,
      });
      await settle();

      expect(fixture.componentInstance.canLeave(LIST_URL)).toBe(true);
      form().patch({ base: '40' });
      expect(fixture.componentInstance.canLeave(LIST_URL)).toBe(false);
      fixture.componentInstance.leave.stay();
    });

    it('does not ask after saving, even if the form still holds its values', async () => {
      await render();
      await settle();
      form().patch({ name: 'Escudo del final' });
      const navigateAfterSave = vi
        .spyOn(TestBed.inject(Router), 'navigate')
        .mockImplementation(() => {
          expect(fixture.componentInstance.canLeave(LIST_URL)).toBe(true);
          return Promise.resolve(true);
        });

      form().submitted.emit({ ...FORM, launch: 'DRAFT' });
      http
        .expectOne(`${BASE}/drafts`)
        .flush({ id: 'a1', status: 'DRAFT', mode: 'VISIBLE', version: 0 });

      expect(navigateAfterSave).toHaveBeenCalledWith(['/courses', 'C1', 'market', 'auctions']);
    });

    it('navigates to custom returnTo when provided', async () => {
      await render();
      fixture.componentRef.setInput('returnTo', '');
      await settle();

      const navigateBack = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      fixture.componentInstance.backToSection();
      expect(navigateBack).toHaveBeenCalledWith(['/courses', 'C1', 'market']);
    });
  });
});
