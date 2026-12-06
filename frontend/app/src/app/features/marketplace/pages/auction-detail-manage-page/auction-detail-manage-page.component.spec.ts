import {
  HttpErrorResponse,
  HttpInterceptorFn,
  provideHttpClient,
  withInterceptors,
} from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { catchError, throwError } from 'rxjs';
import { vi } from 'vitest';

import { provideSystemSettingsTesting } from '../../../../core/config/system-settings/system-settings.testing';
import { RegionalFormatService } from '../../../../core/format';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import {
  ApiError,
  ProblemDetails,
  problemTypeSlug,
} from '../../../../core/models/problem-details.model';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { ToastService } from '../../../../core/services/toast.service';
import { courseMarketContextDouble } from '../../../../testing/course-market-context.testing';
import { elementOf, textOf } from '../../../../testing/dom.testing';
import { meWithRole } from '../../../../testing/me-with-role.testing';
import {
  AUCTION_DETAIL_POLL_MS,
  AUCTION_SETTLING_POLL_MS,
} from '../../data-access/auction-live-refresh';
import { formatAuctionDateTime } from '../../data-access/auction-manage-view';
import { AuctionDetailManagePageComponent } from './auction-detail-manage-page.component';

const DETAIL_URL = '/api/market/courses/C1/auctions/a1/detail';
const BIDS_URL = '/api/market/courses/C1/auctions/a1/bids';

const NO_BIDS = { content: [], page: { size: 100, number: 0, total_elements: 0, total_pages: 0 } };

const OPEN_DETAIL = {
  id: 'a1',
  status: 'OPEN',
  mode: 'VISIBLE',
  version: 4,
  lot: {
    template_id: 'shield',
    item_type: 'SHIELD',
    name: 'Escudo del final',
    description: 'Absorbe 2 fallos en exámenes teóricos.',
    configuration: {
      charges: 2,
      applicable_challenges: 'THEORETICAL_ONLY',
      usable_in_exams: true,
    },
  },
  starts_at: '2026-10-19T18:00:00',
  ends_at: '2026-10-22T18:00:00',
  duration_minutes: 4320,
  final_phase_minutes: 30,
  min_increment: 10,
  base_amount: 120,
  best_bid: 260,
  in_final_phase: false,
};

describe('AuctionDetailManagePageComponent', () => {
  let fixture: ComponentFixture<AuctionDetailManagePageComponent>;
  let http: HttpTestingController;

  /** Like the auth interceptor: a problem+json failure reaches the screen as an ApiError. */
  const asApiError: HttpInterceptorFn = (request, next) =>
    next(request).pipe(
      catchError((error: HttpErrorResponse) => {
        const problem: ProblemDetails = {
          type: 'https://tpi.utn.frc/errors/auction-not-found',
          title: 'Not Found',
          status: error.status,
          detail: 'detail',
          instance: request.url,
          requestId: 'request-1',
        };
        return throwError(() => new ApiError(problem, problemTypeSlug(problem)));
      }),
    );

  const contextFailed = signal(false);
  const retryCourse = vi.fn();

  async function render(
    readOnly = false,
    bidsOrProblemJson: object | boolean = NO_BIDS,
  ): Promise<void> {
    const bids = typeof bidsOrProblemJson === 'object' ? bidsOrProblemJson : NO_BIDS;
    const problemJson = typeof bidsOrProblemJson === 'boolean' ? bidsOrProblemJson : false;
    await TestBed.configureTestingModule({
      imports: [AuctionDetailManagePageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        provideSystemSettingsTesting(),
        provideHttpClient(
          withInterceptors(
            problemJson ? [asApiError, caseConverterInterceptor] : [caseConverterInterceptor],
          ),
        ),
        provideHttpClientTesting(),
        courseMarketContextDouble(signal(false), {
          name: signal('Programación II'),
          readOnly: signal(readOnly),
          failed: contextFailed,
          retry: retryCourse,
        }),
      ],
    }).compileComponents();
    TestBed.inject(TokenStoreService).setFromMe(meWithRole('PROFESSOR'));
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(AuctionDetailManagePageComponent);
    fixture.componentRef.setInput('courseId', 'C1');
    fixture.componentRef.setInput('auctionId', 'a1');
    fixture.detectChanges();
    TestBed.tick();
    http.expectOne(request => request.url === BIDS_URL).flush(bids);
  }

  async function settle(): Promise<void> {
    await fixture.whenStable();
    fixture.detectChanges();
  }

  afterEach(() => {
    try {
      http.verify();
    } finally {
      contextFailed.set(false);
      retryCourse.mockClear();
      TestBed.resetTestingModule();
    }
  });

  function text(): string {
    return textOf(fixture);
  }

  it('says why Edit, Close and Cancel are missing when the course lookup failed, and retries it', async () => {
    contextFailed.set(true);
    await render(true);
    http.expectOne(DETAIL_URL).flush(OPEN_DETAIL);
    await settle();

    expect(text()).toContain('No pudimos cargar el curso');
    expect(text()).toContain(
      'Sin eso no sabemos si podés editar, cerrar o cancelar la subasta acá.',
    );
    Array.from(elementOf(fixture).querySelectorAll<HTMLButtonElement>('.course-failed button'))
      .find(button => button.textContent?.includes('Reintentar'))
      ?.click();
    expect(retryCourse).toHaveBeenCalledTimes(1);
  });

  it('shows no lookup failure while the course answers', async () => {
    await render();
    http.expectOne(DETAIL_URL).flush(OPEN_DETAIL);
    await settle();

    expect(text()).not.toContain('No pudimos cargar el curso');
  });

  it('heads the detail with a way back to Subastas, the lot and the course', async () => {
    await render();
    http.expectOne(DETAIL_URL).flush(OPEN_DETAIL);
    await settle();

    const element = elementOf(fixture);
    expect(element.querySelector('app-back-link')?.textContent).toContain('Volver a Subastas');
    expect(element.querySelector('h1')?.textContent?.trim()).toBe('Escudo del final');
    expect(text()).toContain('Programación II');
  });

  describe('in the side panel', () => {
    async function renderEmbedded(detail: object = OPEN_DETAIL): Promise<void> {
      await render();
      fixture.componentRef.setInput('embedded', true);
      fixture.componentRef.setInput('returnTo', 'auctions');
      http.expectOne(DETAIL_URL).flush(detail);
      await settle();
    }

    it('draws the auction without the page header, back link or course name', async () => {
      await renderEmbedded();

      const element = elementOf(fixture);
      expect(element.querySelector('app-back-link')).toBeNull();
      expect(element.querySelector('h1')).toBeNull();
      expect(element.querySelector('.page.is-embedded')).not.toBeNull();
      expect(element.querySelector('.embedded-title')?.textContent?.trim()).toBe(
        'Escudo del final',
      );
      expect(text()).not.toContain('Programación II');
    });

    it('keeps Editar pointing at the edit form of the same section', async () => {
      await renderEmbedded({ ...OPEN_DETAIL, status: 'DRAFT', starts_at: null, ends_at: null });

      const edit = Array.from(elementOf(fixture).querySelectorAll('a')).find(
        link => link.textContent?.trim() === 'Editar',
      );
      expect(edit?.getAttribute('href')).toBe('/courses/C1/market/auctions/a1/edit');
    });

    it('leads back to the section from the not found state', async () => {
      await render();
      fixture.componentRef.setInput('embedded', true);
      fixture.componentRef.setInput('returnTo', 'auctions');
      http.expectOne(DETAIL_URL).flush({}, { status: 404, statusText: 'Not Found' });
      await settle();

      const element = elementOf(fixture);
      expect(element.querySelector('h1')).toBeNull();
      expect(text()).toContain('No encontramos esta subasta');
      expect(element.querySelector('a[href="/courses/C1/market/auctions"]')).not.toBeNull();
    });
  });

  it('renders lot description and detailed configuration parameters', async () => {
    await render();
    http.expectOne(DETAIL_URL).flush(OPEN_DETAIL);
    await settle();

    const element = elementOf(fixture);
    expect(element.querySelector('.lot-info')?.textContent).toContain(
      'Absorbe 2 fallos en exámenes teóricos.',
    );
    expect(element.querySelectorAll('.lot-config-dl .config-entry').length).toBe(3);
  });

  it('lists who bid, how much and when, in the order the backend sends (newest first)', async () => {
    await render(false, {
      content: [
        {
          bid_id: 2,
          student_id: 'u-2',
          display_name: 'Ana Pérez',
          amount: 300,
          placed_at: '2026-10-20T10:00:00Z',
          status: 'ACTIVE',
        },
        {
          bid_id: 1,
          student_id: 'u-1',
          display_name: null,
          amount: 260,
          placed_at: '2026-10-20T09:00:00Z',
          status: 'REPLACED',
        },
      ],
      page: { size: 100, number: 0, total_elements: 2, total_pages: 1 },
    });
    http.expectOne(DETAIL_URL).flush(OPEN_DETAIL);
    await settle();

    const rows = Array.from(elementOf(fixture).querySelectorAll('app-auction-bids-table tbody tr'));
    expect(rows.length).toBe(2);
    expect(rows[0].textContent).toContain('Ana Pérez');
    expect(rows[1].textContent).toContain('Alumno sin nombre');
    expect(rows[0].textContent).toContain('300');
    expect(rows[0].textContent).toContain('Vigente');
    expect(rows[1].textContent).toContain('Reemplazada');
  });

  it('says so when nobody bid yet', async () => {
    await render();
    http.expectOne(DETAIL_URL).flush(OPEN_DETAIL);
    await settle();
    expect(text()).toContain('Todavía nadie pujó en esta subasta.');
  });

  it('shows the state, the lot, the bidding figures and the timeline', async () => {
    await render();
    http.expectOne(DETAIL_URL).flush(OPEN_DETAIL);
    await settle();

    expect(text()).toContain('En curso');
    expect(text()).toContain('Puja visible');
    expect(text()).toContain('Escudo · Cargas: 2 · Solo teóricos · También se permite en exámenes');
    expect(text()).toContain('Absorbe 2 fallos en exámenes teóricos.');
    const stats = Array.from(elementOf(fixture).querySelectorAll('dl.stats > div')).map(
      stat =>
        `${textOf(stat.querySelector('dt')!).trim()} ${textOf(stat.querySelector('dd')!).trim()}`,
    );
    expect(stats).toEqual([
      'Mejor oferta 260',
      'Base 120',
      'Incremento mínimo +10',
      'Fase final ciega 30 min',
    ]);
    const timeline = Array.from(elementOf(fixture).querySelectorAll('dl.timeline > div')).map(
      row =>
        `${textOf(row.querySelector('dt')!).trim()} ${textOf(row.querySelector('dd')!).trim()}`,
    );
    expect(timeline).toEqual([
      `Apertura ${formatAuctionDateTime('2026-10-19T18:00:00', TestBed.inject(RegionalFormatService))}`,
      'Duración 3 días',
      `Fase final desde ${formatAuctionDateTime('2026-10-22T17:30:00', TestBed.inject(RegionalFormatService))}`,
      `Cierre ${formatAuctionDateTime('2026-10-22T18:00:00', TestBed.inject(RegionalFormatService))}`,
    ]);
    expect(text()).toContain('Resultado al cierre');
  });

  it('hides the best bid of a blind auction', async () => {
    await render();
    http
      .expectOne(DETAIL_URL)
      .flush({ ...OPEN_DETAIL, mode: 'BLIND', min_increment: null, final_phase_minutes: null });
    await settle();

    expect(textOf(elementOf(fixture).querySelector('dl.stats > div')!)).toContain('Oculta');
  });

  for (const [allowRebid, stat] of [
    [true, 'Retiro de la oferta Permite volver a ofertar'],
    [false, 'Retiro de la oferta Definitivo'],
  ] as const) {
    it(`tells the withdrawal rule of a blind auction (re-bid allowed: ${allowRebid})`, async () => {
      await render();
      http.expectOne(DETAIL_URL).flush({
        ...OPEN_DETAIL,
        mode: 'BLIND',
        min_increment: null,
        final_phase_minutes: null,
        allow_rebid_after_withdrawal: allowRebid,
      });
      await settle();

      const stats = Array.from(elementOf(fixture).querySelectorAll('dl.stats > div')).map(
        row =>
          `${textOf(row.querySelector('dt')!).trim()} ${textOf(row.querySelector('dd')!).trim()}`,
      );
      expect(stats.at(-1)).toBe(stat);
    });
  }

  it('shows the winning bid of a blind auction once it has ended', async () => {
    await render();
    http.expectOne(DETAIL_URL).flush({
      ...OPEN_DETAIL,
      status: 'CLOSED',
      mode: 'BLIND',
      min_increment: null,
      final_phase_minutes: null,
      best_bid: 310,
    });
    await settle();

    const stat = textOf(elementOf(fixture).querySelector('dl.stats > div')!);
    expect(stat).toContain('Oferta ganadora');
    expect(stat).toContain('310');
    expect(stat).not.toContain('Oculta');
  });

  it('explains the result of a closed auction', async () => {
    await render();
    http.expectOne(DETAIL_URL).flush({ ...OPEN_DETAIL, status: 'CLOSED', best_bid: 310 });
    await settle();

    expect(text()).toContain('Oferta ganadora');
    expect(text()).toContain('Subasta cerrada');
    expect(
      Array.from(elementOf(fixture).querySelectorAll('button')).some(
        button => button.textContent?.trim() === 'Cancelar subasta',
      ),
    ).toBe(false);
  });

  it('cancels an open auction after the destructive confirmation', async () => {
    await render();
    http.expectOne(DETAIL_URL).flush(OPEN_DETAIL);
    await settle();
    const success = vi.spyOn(TestBed.inject(ToastService), 'success');

    Array.from(elementOf(fixture).querySelectorAll<HTMLButtonElement>('button'))
      .find(button => button.textContent?.trim() === 'Cancelar subasta')
      ?.click();
    fixture.detectChanges();
    expect(text()).toContain('¿Cancelar la subasta?');

    fixture.componentInstance.confirmCancel();
    const request = http.expectOne('/api/market/courses/C1/auctions/a1/cancel');
    expect(request.request.body).toEqual({ version: 4 });
    request.flush({ id: 'a1', status: 'CANCELLED', mode: 'VISIBLE', version: 5 });
    TestBed.tick();

    expect(success).toHaveBeenCalledWith('Subasta cancelada. Se liberaron las monedas reservadas.');
    http.expectOne(DETAIL_URL).flush({ ...OPEN_DETAIL, status: 'CANCELLED', version: 5 });
    http.expectOne(request => request.url === BIDS_URL).flush(NO_BIDS);
    await settle();
    expect(text()).toContain('Nadie recibe el lote y se devolvieron todas las monedas reservadas.');
  });

  /** A button of the page header (the confirmation modal repeats the label in its own button). */
  function button(label: string): HTMLButtonElement | undefined {
    return Array.from(
      elementOf(fixture).querySelectorAll<HTMLButtonElement>('.head-tools button'),
    ).find(candidate => candidate.textContent?.trim() === label);
  }

  /** A button of the confirmation modals, which render apart from the page header. */
  function modalButton(label: string): HTMLButtonElement {
    const found = Array.from(
      elementOf(fixture).querySelectorAll<HTMLButtonElement>('generic-confirm-modal button'),
    ).find(candidate => candidate.textContent?.trim() === label);
    if (!found) throw new Error(`No modal button "${label}"`);
    return found;
  }

  for (const status of ['DRAFT', 'SCHEDULED', 'CLOSED', 'CANCELLED', 'EVALUATING_WINNER']) {
    it(`offers no close action for a ${status} auction`, async () => {
      await render();
      http.expectOne(DETAIL_URL).flush({ ...OPEN_DETAIL, status });
      await settle();

      expect(button('Cerrar subasta')).toBeUndefined();
    });
  }

  it('closes an open auction after a destructive confirmation', async () => {
    await render();
    http.expectOne(DETAIL_URL).flush(OPEN_DETAIL);
    await settle();
    const success = vi.spyOn(TestBed.inject(ToastService), 'success');

    button('Cerrar subasta')?.click();
    fixture.detectChanges();
    expect(text()).toContain('¿Cerrar la subasta ahora?');
    expect(modalButton('Cerrar subasta').classList.toString()).toContain('danger');

    modalButton('Cerrar subasta').click();
    fixture.detectChanges();
    expect(fixture.componentInstance.busy()).toBe(true);
    expect(button('Cerrando…')?.disabled).toBe(true);
    expect(elementOf(fixture).querySelector('.page-head [role="status"]')?.textContent).toContain(
      'Cerrando la subasta',
    );
    fixture.componentInstance.confirmClose();
    const request = http.expectOne('/api/market/courses/C1/auctions/a1/close');
    expect(request.request.body).toEqual({ version: 4 });
    request.flush({ id: 'a1', status: 'EVALUATING_WINNER', mode: 'VISIBLE', version: 5 });
    TestBed.tick();

    expect(success).toHaveBeenCalledWith('Subasta cerrada: se está liquidando al ganador.');
    expect(fixture.componentInstance.busy()).toBe(false);
    http.expectOne(DETAIL_URL).flush({ ...OPEN_DETAIL, status: 'EVALUATING_WINNER', version: 5 });
    http.expectOne(request => request.url === BIDS_URL).flush(NO_BIDS);
    await settle();
    expect(button('Cerrar subasta')).toBeUndefined();
  });

  it('reads the detail and the bids again in the background, without locking the actions', async () => {
    vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
    try {
      await render();
      http.expectOne(DETAIL_URL).flush(OPEN_DETAIL);
      await settle();

      vi.advanceTimersByTime(AUCTION_DETAIL_POLL_MS);
      TestBed.tick();
      fixture.detectChanges();
      const detail = http.expectOne(DETAIL_URL);
      const bids = http.expectOne(request => request.url === BIDS_URL);
      expect(fixture.componentInstance.locked()).toBe(false);
      expect(button('Cerrar subasta')?.disabled).toBe(false);

      // While the read runs, the next tick is skipped: no second pair of requests.
      vi.advanceTimersByTime(AUCTION_DETAIL_POLL_MS);
      TestBed.tick();
      http.expectNone(DETAIL_URL);

      detail.flush({ ...OPEN_DETAIL, best_bid: 300 });
      bids.flush(NO_BIDS);
      await settle();
      expect(text()).toContain('300');
    } finally {
      vi.useRealTimers();
    }
  });

  const bid = (id: number, amount: number, status: string): object => ({
    bid_id: id,
    student_id: `s-${id}`,
    display_name: `Alumno ${id}`,
    amount,
    placed_at: '2026-10-20T12:00:00',
    status,
  });
  const page = (content: object[]): object => ({
    content,
    page: { size: 100, number: 0, total_elements: content.length, total_pages: 1 },
  });

  it('tints the best bid and marks the new bid when a background read brings them', async () => {
    vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
    try {
      await render(false, page([bid(1, 260, 'WINNING')]));
      http.expectOne(DETAIL_URL).flush(OPEN_DETAIL);
      await settle();
      const root = fixture.nativeElement as HTMLElement;
      // The first load is not a change.
      expect(root.querySelector('[data-flash="true"]')).toBeNull();
      expect(root.querySelector('tr[data-row-tone]')).toBeNull();

      vi.advanceTimersByTime(AUCTION_DETAIL_POLL_MS);
      TestBed.tick();
      // The two reads run in parallel: the detail lands first and the bids a moment later.
      const bids = http.expectOne(request => request.url === BIDS_URL);
      http.expectOne(DETAIL_URL).flush({ ...OPEN_DETAIL, best_bid: 300 });
      // Let the detail land alone (whenStable would wait for the pending bids).
      await new Promise(resolve => setTimeout(resolve));
      TestBed.tick();
      fixture.detectChanges();
      expect(fixture.componentInstance.detail.isLoading()).toBe(false);
      expect(root.querySelector('.stats > div:first-child')?.getAttribute('data-flash')).toBe(
        'true',
      );
      bids.flush(page([bid(2, 300, 'WINNING'), bid(1, 260, 'ACTIVE')]));
      await settle();

      expect(root.querySelector('.stats > div:first-child')?.getAttribute('data-flash')).toBe(
        'true',
      );
      expect(root.querySelector('.badges')?.getAttribute('data-flash')).toBeNull();
      const rows = root.querySelectorAll('app-auction-bids-table tbody tr');
      expect(rows[0].getAttribute('data-row-tone')).toBe('primary');
      expect(rows[0].textContent).toContain('Puja nueva');
      expect(rows[1].getAttribute('data-row-tone')).toBeNull();
    } finally {
      vi.useRealTimers();
    }
  });

  it('keeps the auction and retries failed bids, marking only new bids on the next poll', async () => {
    vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
    try {
      await render();
      http.expectOne(DETAIL_URL).flush(OPEN_DETAIL);
      await settle();
      const poll = (): void => {
        vi.advanceTimersByTime(AUCTION_DETAIL_POLL_MS);
        TestBed.tick();
        http.expectOne(DETAIL_URL).flush(OPEN_DETAIL);
      };
      poll();
      http
        .expectOne(request => request.url === BIDS_URL)
        .flush({}, { status: 500, statusText: 'Internal Server Error' });
      await settle();
      expect(text()).toContain('Escudo del final');
      expect(text()).toContain('No pudimos cargar las pujas.');

      const root = fixture.nativeElement as HTMLElement;
      const retry = Array.from(root.querySelectorAll('button')).find(button =>
        button.textContent.includes('Reintentar'),
      );
      expect(retry).toBeDefined();
      retry?.click();
      TestBed.tick();
      http.expectOne(request => request.url === BIDS_URL).flush(page([bid(1, 260, 'WINNING')]));
      await settle();
      expect(root.querySelector('tr[data-row-tone]')).toBeNull();
      poll();
      http
        .expectOne(request => request.url === BIDS_URL)
        .flush(page([bid(2, 300, 'WINNING'), bid(1, 260, 'ACTIVE')]));
      await settle();
      const marked = root.querySelectorAll('tr[data-row-tone="primary"]');
      expect(marked.length).toBe(1);
      expect(marked[0].textContent).toContain('Puja nueva');
      expect(marked[0].textContent).toContain('300');
    } finally {
      vi.useRealTimers();
    }
  });

  it('stops reading the detail and the bids once the auction no longer changes', async () => {
    vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
    try {
      await render();
      http.expectOne(DETAIL_URL).flush({ ...OPEN_DETAIL, status: 'CLOSED', version: 5 });
      await settle();

      vi.advanceTimersByTime(AUCTION_DETAIL_POLL_MS * 3);
      TestBed.tick();

      http.expectNone(DETAIL_URL);
      http.expectNone(request => request.url === BIDS_URL);
    } finally {
      vi.useRealTimers();
    }
  });

  it('polls every 1500 ms while in settlement status, and keeps 5000 ms when open', async () => {
    vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
    const futureOpen = { ...OPEN_DETAIL, ends_at: new Date(Date.now() + 86_400_000).toISOString() };
    try {
      await render();
      http.expectOne(DETAIL_URL).flush(futureOpen);
      await settle();

      // In OPEN status with future end, 1500 ms does not trigger reload; 5000 ms does.
      vi.advanceTimersByTime(AUCTION_SETTLING_POLL_MS);
      TestBed.tick();
      http.expectNone(DETAIL_URL);

      vi.advanceTimersByTime(AUCTION_DETAIL_POLL_MS - AUCTION_SETTLING_POLL_MS);
      TestBed.tick();
      http.expectOne(DETAIL_URL).flush({ ...futureOpen, status: 'EVALUATING_WINNER' });
      http.expectOne(request => request.url === BIDS_URL).flush(NO_BIDS);
      await settle();

      // Now in EVALUATING_WINNER: polls every 1500 ms
      vi.advanceTimersByTime(AUCTION_SETTLING_POLL_MS);
      TestBed.tick();
      http.expectOne(DETAIL_URL).flush({ ...futureOpen, status: 'EVALUATING_WINNER' });
      http.expectOne(request => request.url === BIDS_URL).flush(NO_BIDS);
      await settle();
    } finally {
      vi.useRealTimers();
    }
  });

  it('polls every 1500 ms when OPEN but end time has passed', async () => {
    vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
    const pastOpen = { ...OPEN_DETAIL, ends_at: new Date(Date.now() - 1000).toISOString() };
    try {
      await render();
      http.expectOne(DETAIL_URL).flush(pastOpen);
      await settle();

      vi.advanceTimersByTime(AUCTION_SETTLING_POLL_MS);
      TestBed.tick();
      http.expectOne(DETAIL_URL).flush(pastOpen);
      http.expectOne(request => request.url === BIDS_URL).flush(NO_BIDS);
      await settle();
    } finally {
      vi.useRealTimers();
    }
  });

  it('locks the actions on a reload of the professor once a background read landed', async () => {
    vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
    try {
      await render();
      http.expectOne(DETAIL_URL).flush(OPEN_DETAIL);
      await settle();
      vi.advanceTimersByTime(AUCTION_DETAIL_POLL_MS);
      TestBed.tick();
      http.expectOne(DETAIL_URL).flush(OPEN_DETAIL);
      http.expectOne(request => request.url === BIDS_URL).flush(NO_BIDS);
      await settle();

      // A reload that is not a background tick (the retry of the page) locks them again.
      fixture.componentInstance.detail.reload();
      TestBed.tick();
      expect(fixture.componentInstance.locked()).toBe(true);
      http.expectOne(DETAIL_URL).flush(OPEN_DETAIL);
      await settle();
      expect(fixture.componentInstance.locked()).toBe(false);
    } finally {
      vi.useRealTimers();
    }
  });

  it('locks the actions again while the detail reloads after a command', async () => {
    vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
    try {
      await render();
      http.expectOne(DETAIL_URL).flush(OPEN_DETAIL);
      await settle();
      vi.advanceTimersByTime(AUCTION_DETAIL_POLL_MS);
      TestBed.tick();
      http.expectOne(DETAIL_URL).flush(OPEN_DETAIL);
      http.expectOne(request => request.url === BIDS_URL).flush(NO_BIDS);
      await settle();

      fixture.componentInstance.confirmClose();
      http
        .expectOne('/api/market/courses/C1/auctions/a1/close')
        .flush({ id: 'a1', status: 'EVALUATING_WINNER', mode: 'VISIBLE', version: 5 });
      TestBed.tick();

      expect(fixture.componentInstance.busy()).toBe(false);
      expect(fixture.componentInstance.locked()).toBe(true);
      http.expectOne(DETAIL_URL).flush({ ...OPEN_DETAIL, status: 'EVALUATING_WINNER', version: 5 });
      http.expectOne(request => request.url === BIDS_URL).flush(NO_BIDS);
      await settle();
    } finally {
      vi.useRealTimers();
    }
  });

  it('says so when the closed auction had no bids', async () => {
    await render();
    http.expectOne(DETAIL_URL).flush(OPEN_DETAIL);
    await settle();
    const success = vi.spyOn(TestBed.inject(ToastService), 'success');

    fixture.componentInstance.askClose();
    fixture.componentInstance.confirmClose();
    http
      .expectOne('/api/market/courses/C1/auctions/a1/close')
      .flush({ id: 'a1', status: 'MARKED_DESERTED', mode: 'VISIBLE', version: 5 });
    TestBed.tick();

    expect(success).toHaveBeenCalledWith('Subasta cerrada sin ofertas (desierta).');
    http.expectOne(DETAIL_URL).flush({ ...OPEN_DETAIL, status: 'MARKED_DESERTED', version: 5 });
    http.expectOne(request => request.url === BIDS_URL).flush(NO_BIDS);
    await settle();
  });

  it('warns to retry, without claiming the auction changed, on a pending-bids 409 when closing', async () => {
    await render();
    http.expectOne(DETAIL_URL).flush(OPEN_DETAIL);
    await settle();
    const warning = vi.spyOn(TestBed.inject(ToastService), 'warning');
    const error = vi.spyOn(TestBed.inject(ToastService), 'error');

    fixture.componentInstance.askClose();
    fixture.componentInstance.confirmClose();
    http.expectOne('/api/market/courses/C1/auctions/a1/close').flush(
      {
        status: 409,
        code: 'MARKET_AUCTION_CLOSE_PENDING_BIDS',
        slug: 'auction-close-pending-bids',
      },
      { status: 409, statusText: 'Conflict' },
    );
    TestBed.tick();

    expect(warning).toHaveBeenCalledWith(
      'Hay ofertas confirmándose. Reintentá el cierre en unos segundos.',
    );
    expect(error).not.toHaveBeenCalled();
    expect(fixture.componentInstance.busy()).toBe(false);
    http.expectNone(DETAIL_URL);
    expect(button('Cerrar subasta')?.disabled).toBe(false);
  });

  it('reloads the auction and explains it on a 409 when closing', async () => {
    await render();
    http.expectOne(DETAIL_URL).flush(OPEN_DETAIL);
    await settle();
    const success = vi.spyOn(TestBed.inject(ToastService), 'success');
    const error = vi.spyOn(TestBed.inject(ToastService), 'error');

    fixture.componentInstance.askClose();
    fixture.componentInstance.confirmClose();
    http
      .expectOne('/api/market/courses/C1/auctions/a1/close')
      .flush({ status: 409 }, { status: 409, statusText: 'Conflict' });
    TestBed.tick();

    expect(success).not.toHaveBeenCalled();
    expect(error).toHaveBeenCalledWith(
      'La subasta ya cambió (se cerró o se canceló). Mostramos su estado actual.',
    );
    expect(fixture.componentInstance.busy()).toBe(false);
    // The reload is still in flight: the stale OPEN detail must not allow a second command.
    expect(button('Cerrar subasta')?.disabled).toBe(true);
    expect(button('Cancelar subasta')?.disabled).toBe(true);
    fixture.componentInstance.askClose();
    fixture.componentInstance.confirmClose();
    fixture.componentInstance.askCancel();
    fixture.componentInstance.confirmCancel();
    http.expectNone('/api/market/courses/C1/auctions/a1/close');
    http.expectNone('/api/market/courses/C1/auctions/a1/cancel');
    http.expectNone('/api/market/courses/C1/auctions/a1');
    http.expectOne(DETAIL_URL).flush({ ...OPEN_DETAIL, status: 'CANCELLED', version: 5 });
    http.expectOne(request => request.url === BIDS_URL).flush(NO_BIDS);
    await settle();
    expect(button('Cerrar subasta')).toBeUndefined();
  });

  it('offers no close action and ignores the handler when the course is read-only', async () => {
    await render(true);
    http.expectOne(DETAIL_URL).flush(OPEN_DETAIL);
    await settle();

    expect(button('Cerrar subasta')).toBeUndefined();
    fixture.componentInstance.askClose();
    fixture.componentInstance.confirmClose();
    expect(fixture.componentInstance.closeOpen()).toBe(false);
    expect(fixture.componentInstance.busy()).toBe(false);
    http.expectNone('/api/market/courses/C1/auctions/a1/close');
  });

  it('shows the error and sends nothing when the version to close cannot be read', async () => {
    await render();
    http.expectOne(DETAIL_URL).flush({ ...OPEN_DETAIL, version: undefined });
    await settle();
    const error = vi.spyOn(TestBed.inject(ToastService), 'error');

    button('Cerrar subasta')?.click();
    fixture.detectChanges();
    modalButton('Cerrar subasta').click();
    http
      .expectOne('/api/market/courses/C1/auctions/a1')
      .flush({}, { status: 500, statusText: 'Internal Server Error' });
    TestBed.tick();

    expect(error).toHaveBeenCalled();
    http.expectNone('/api/market/courses/C1/auctions/a1/close');
    expect(fixture.componentInstance.busy()).toBe(false);
    expect(fixture.componentInstance.closing()).toBe(false);
  });

  it('shows the generic error and never fakes success on other failures', async () => {
    await render();
    http.expectOne(DETAIL_URL).flush(OPEN_DETAIL);
    await settle();
    const success = vi.spyOn(TestBed.inject(ToastService), 'success');
    const error = vi.spyOn(TestBed.inject(ToastService), 'error');

    fixture.componentInstance.askClose();
    fixture.componentInstance.confirmClose();
    http
      .expectOne('/api/market/courses/C1/auctions/a1/close')
      .flush({}, { status: 503, statusText: 'Service Unavailable' });
    TestBed.tick();

    expect(success).not.toHaveBeenCalled();
    expect(error).toHaveBeenCalled();
    expect(fixture.componentInstance.busy()).toBe(false);
  });

  it('reads the version first when the detail comes without one, and never sends 0', async () => {
    await render();
    const withoutVersion = { ...OPEN_DETAIL, version: undefined };
    http.expectOne(DETAIL_URL).flush(withoutVersion);
    await settle();

    Array.from(elementOf(fixture).querySelectorAll<HTMLButtonElement>('button'))
      .find(button => button.textContent?.trim() === 'Cancelar subasta')
      ?.click();
    fixture.detectChanges();
    fixture.componentInstance.confirmCancel();

    const read = http.expectOne('/api/market/courses/C1/auctions/a1');
    expect(read.request.method).toBe('GET');
    http.expectNone('/api/market/courses/C1/auctions/a1/cancel');
    read.flush({ id: 'a1', status: 'OPEN', mode: 'VISIBLE', version: 9 });
    const request = http.expectOne('/api/market/courses/C1/auctions/a1/cancel');
    expect(request.request.body).toEqual({ version: 9 });
    request.flush({ id: 'a1', status: 'CANCELLED', mode: 'VISIBLE', version: 10 });
    TestBed.tick();
    http.expectOne(DETAIL_URL).flush({ ...OPEN_DETAIL, status: 'CANCELLED', version: 10 });
    http.expectOne(request => request.url === BIDS_URL).flush(NO_BIDS);
    await settle();
  });

  it('shows the error and sends nothing when the version cannot be read', async () => {
    await render();
    const withoutVersion = { ...OPEN_DETAIL, version: undefined };
    http.expectOne(DETAIL_URL).flush(withoutVersion);
    await settle();
    const error = vi.spyOn(TestBed.inject(ToastService), 'error');

    fixture.componentInstance.askCancel();
    fixture.componentInstance.confirmCancel();
    http
      .expectOne('/api/market/courses/C1/auctions/a1')
      .flush({}, { status: 500, statusText: 'Internal Server Error' });
    TestBed.tick();

    expect(error).toHaveBeenCalled();
    http.expectNone('/api/market/courses/C1/auctions/a1/cancel');
    expect(fixture.componentInstance.busy()).toBe(false);
  });

  it('links a draft to its edit form', async () => {
    await render();
    http
      .expectOne(DETAIL_URL)
      .flush({ ...OPEN_DETAIL, status: 'DRAFT', starts_at: null, ends_at: null });
    await settle();

    const edit = Array.from(elementOf(fixture).querySelectorAll('a')).find(
      link => link.textContent?.trim() === 'Editar',
    );
    expect(edit?.getAttribute('href')).toBe('/courses/C1/market/auctions/a1/edit');
    expect(text()).toContain('Sin programar');
  });

  it('offers to discard a draft with the draft confirmation, not the refund one', async () => {
    await render();
    http
      .expectOne(DETAIL_URL)
      .flush({ ...OPEN_DETAIL, status: 'DRAFT', starts_at: null, ends_at: null });
    await settle();

    const labels = Array.from(elementOf(fixture).querySelectorAll('.head-tools button')).map(
      button => button.textContent?.trim(),
    );
    expect(labels).toEqual(['Descartar borrador']);

    elementOf(fixture).querySelector<HTMLButtonElement>('.head-tools button')?.click();
    fixture.detectChanges();
    expect(text()).toContain('¿Descartar el borrador?');
    expect(text()).not.toContain('¿Cancelar la subasta?');
  });

  it('says the auction does not exist on a 404', async () => {
    await render();
    http.expectOne(DETAIL_URL).flush({}, { status: 404, statusText: 'Not Found' });
    await settle();

    expect(text()).toContain('No encontramos esta subasta');
  });

  it('says the auction does not exist on a problem+json 404, with a way out and no retry', async () => {
    await render(false, true);
    http.expectOne(DETAIL_URL).flush({}, { status: 404, statusText: 'Not Found' });
    await settle();

    expect(text()).toContain('No encontramos esta subasta');
    expect(text()).not.toContain('Reintentar');
  });

  for (const failure of [
    { status: 404, statusText: 'Not Found' },
    { status: 500, statusText: 'Internal Server Error' },
  ]) {
    it(`keeps one page heading when the auction fails with ${failure.status}`, async () => {
      await render();
      http.expectOne(DETAIL_URL).flush({}, failure);
      await settle();

      const headings = Array.from(elementOf(fixture).querySelectorAll('h1'));
      expect(headings.map(heading => heading.textContent?.trim())).toEqual(['Detalle de subasta']);
    });
  }
});
