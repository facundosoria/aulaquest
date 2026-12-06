import { provideHttpClient, withInterceptors } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';

import { it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { ToastService } from '../../../../core/services/toast.service';
import { courseMarketContextDouble } from '../../../../testing/course-market-context.testing';
import { elementOf, textOf } from '../../../../testing/dom.testing';
import { meWithRole } from '../../../../testing/me-with-role.testing';
import { AuctionResponse, AuctionStatus } from '../../data-access/auction-manage.models';
import {
  auctionStatusGroup,
  compareAuctionsBySchedule,
} from '../../data-access/auction-manage-view';
import { AUCTION_LIST_POLL_MS } from '../../data-access/auction-live-refresh';
import { SEARCH_DEBOUNCE_MS } from '../../data-access/catalog-paging';
import { searchable } from '../../data-access/catalog-search';
import { toMarketDateTime } from '../../data-access/goal-closes-at';
import { ManageMarketFrameComponent } from '../../ui/manage-market-frame/manage-market-frame.component';
import { ManageEditorDrawerComponent } from '../../ui/manage-editor-drawer/manage-editor-drawer.component';
import { AuctionsManagePageComponent } from './auctions-manage-page.component';

const BASE = '/api/market/courses/C1/auctions';
const VIEW_KEY = 'tpi.view.marketplace';

/** One auction as tpi-market sends it, in snake_case. */
interface WireAuction {
  readonly id: string;
  readonly status: string;
  readonly mode: string;
  readonly lot: { readonly name: string };
  readonly ends_at?: string;
  readonly scheduled_start_at?: string;
  readonly [key: string]: unknown;
}

/** The fields the schedule order reads, in the shape the page reads them. */
function scheduleView(auction: WireAuction): AuctionResponse {
  return {
    status: auction.status,
    endsAt: auction.ends_at,
    scheduledStartAt: auction.scheduled_start_at,
  } as unknown as AuctionResponse;
}

const SHIELD_LOT = {
  template_id: 'shield',
  item_type: 'SHIELD',
  name: 'Escudo del final',
  configuration: { charges: 2, applicable_challenges: 'THEORETICAL_ONLY' },
};

const OPEN = [
  {
    id: 'open-1',
    status: 'OPEN',
    mode: 'VISIBLE',
    version: 4,
    lot: SHIELD_LOT,
    base_amount: 120,
    min_increment: 10,
    final_phase_minutes: 30,
    ends_at: '2026-10-21T18:00:00',
    best_bid: 260,
    in_final_phase: false,
  },
];

const DRAFTS = {
  content: [
    {
      id: 'draft-1',
      status: 'DRAFT',
      mode: 'BLIND',
      version: 1,
      lot: {
        template_id: 'boost_xp',
        item_type: 'BOOST_XP',
        name: 'Turbo de XP',
        configuration: { multiplier: 1.5, boost_mode: 'TTL', duration_minutes: 1440 },
      },
      duration_minutes: 1440,
    },
    {
      id: 'scheduled-1',
      status: 'SCHEDULED',
      mode: 'VISIBLE',
      version: 2,
      lot: { ...SHIELD_LOT, name: 'Escudo rúnico x3' },
      base_amount: 200,
      scheduled_start_at: '2026-10-28T09:00:00',
      duration_minutes: 10080,
    },
  ],
  page: { size: 100, number: 0, total_elements: 2, total_pages: 1 },
};

const HISTORY = {
  content: [
    {
      id: 'closed-1',
      status: 'CLOSED',
      mode: 'VISIBLE',
      version: 9,
      lot: { ...SHIELD_LOT, name: 'Escudo de laboratorio' },
      ends_at: '2026-10-15T18:00:00',
      best_bid: 310,
    },
  ],
  page: { size: 100, number: 0, total_elements: 1, total_pages: 1 },
};

describe('AuctionsManagePageComponent', () => {
  let fixture: ComponentFixture<AuctionsManagePageComponent>;
  let http: HttpTestingController;
  const readOnly = signal(false);
  const contextFailed = signal(false);
  const retryCourse = vi.fn();

  function element(): HTMLElement {
    return elementOf(fixture);
  }

  function text(): string {
    return textOf(fixture);
  }

  async function settle(): Promise<void> {
    await fixture.whenStable();
    fixture.detectChanges();
  }

  async function render(): Promise<void> {
    await TestBed.configureTestingModule({
      imports: [AuctionsManagePageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        courseMarketContextDouble(signal(false), {
          readOnly,
          failed: contextFailed,
          retry: retryCourse,
        }),
      ],
    }).compileComponents();
    TestBed.inject(TokenStoreService).setFromMe(meWithRole('PROFESSOR'));
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(AuctionsManagePageComponent);
    fixture.componentRef.setInput('courseId', 'C1');
    fixture.detectChanges();
    TestBed.tick();
  }

  /** Every auction of the course, as the fake server holds them. */
  const ALL: readonly WireAuction[] = [...OPEN, ...DRAFTS.content, ...HISTORY.content];

  /**
   * Answers every pending `GET /auctions/manage` as tpi-market would: filters by state group,
   * mode and lot name, orders and pages `auctions`. `fail` picks the requests that answer 500.
   */
  function serve(
    auctions: readonly WireAuction[] = ALL,
    fail: (request: TestRequest) => boolean = () => false,
  ): void {
    for (const request of http.match(r => r.url === `${BASE}/manage`)) {
      if (request.cancelled) continue;
      if (fail(request)) {
        request.flush({}, { status: 500, statusText: 'Error' });
        continue;
      }
      const params = request.request.params;
      const status = params.get('status');
      const mode = params.get('mode');
      const term = searchable(params.get('q') ?? '');
      const rows = auctions
        .filter(
          auction =>
            (!status || auctionStatusGroup(auction.status as AuctionStatus) === status) &&
            (!mode || auction.mode === mode) &&
            (!term || searchable(auction.lot.name).includes(term)),
        )
        .sort((a, b) => compareAuctionsBySchedule(scheduleView(a), scheduleView(b)));
      const size = Number(params.get('size') ?? 20);
      const page = Number(params.get('page') ?? 0);
      request.flush({
        content: rows.slice(page * size, (page + 1) * size),
        page: {
          size,
          number: page,
          total_elements: rows.length,
          total_pages: Math.ceil(rows.length / size),
        },
      });
    }
  }

  /**
   * Renders without waiting for stability. shortcut: with a partial page (more auctions than fit,
   * or none matching while the course has some) `whenStable` does not settle in this spec; the
   * cause is not tracked down, find it if a test here starts timing out again.
   */
  async function rendered(): Promise<void> {
    TestBed.tick();
    fixture.detectChanges();
    await new Promise(resolve => setTimeout(resolve));
    fixture.detectChanges();
  }

  /** Answers the reads of the page and lets it render. */
  async function answer(auctions: readonly WireAuction[] = ALL): Promise<void> {
    serve(auctions);
    await settle();
  }

  /** Lets the search debounce pass, then answers the reads it started. */
  async function search(term: string): Promise<void> {
    fixture.componentInstance.searchQuery.set(term);
    fixture.detectChanges();
    await new Promise(resolve => setTimeout(resolve, SEARCH_DEBOUNCE_MS + 50));
    fixture.detectChanges();
    TestBed.tick();
    await answer();
  }

  /** Changes a filter and answers the reads it started. */
  async function refilter(change: () => void): Promise<void> {
    change();
    fixture.detectChanges();
    TestBed.tick();
    await answer();
  }

  afterEach(() => {
    try {
      // Reads a filter change started and the test did not look at; anything else still fails.
      serve();
      http.verify();
    } finally {
      TestBed.resetTestingModule();
      readOnly.set(false);
      contextFailed.set(false);
      retryCourse.mockClear();
      localStorage.removeItem(VIEW_KEY);
    }
  });

  /** Answers the lists the page reads again after an action. */
  function flushReloads(): void {
    serve();
  }

  function cards(): HTMLElement[] {
    return Array.from(element().querySelectorAll<HTMLElement>('app-auction-card'));
  }

  function rows(): HTMLElement[] {
    return Array.from(element().querySelectorAll<HTMLElement>('app-auction-row'));
  }

  function rowOf(name: string): HTMLElement {
    const row = rows().find(candidate => candidate.textContent?.includes(name));
    if (!row) throw new Error(`No row for ${name}`);
    return row;
  }

  function names(): string[] {
    return cards().map(card => card.querySelector('h2')?.textContent?.trim() ?? '');
  }

  /** The chips of the filter named `label`; the filters popover is opened to reach them. */
  function filterChips(label: string): HTMLButtonElement[] {
    const frame = fixture.debugElement.query(By.directive(ManageMarketFrameComponent));
    (frame.componentInstance as ManageMarketFrameComponent).filtersOpen.set(true);
    fixture.detectChanges();
    const group = Array.from(
      document.body.querySelectorAll<HTMLElement>('.filters-panel [role="group"]'),
    ).find(candidate => candidate.getAttribute('aria-label') === label);
    if (!group) throw new Error(`No ${label} filter`);
    return Array.from(group.querySelectorAll<HTMLButtonElement>('button'));
  }

  /** Visible chip labels of the filter named `label`. */
  function filterLabels(label: string): string[] {
    return filterChips(label).map(
      chip => chip.textContent?.replace(/[ \t\r\n]+/g, ' ').trim() ?? '',
    );
  }

  /** Presses the chip whose label starts with `option` in the filter named `label`. */
  function pickFilter(label: string, option: string): void {
    const chip = filterChips(label).find(candidate =>
      candidate.textContent?.trim().startsWith(option),
    );
    if (!chip) throw new Error(`No ${option} option in ${label}`);
    chip.click();
    fixture.detectChanges();
  }

  function buttonNamed(label: string, root: ParentNode = element()): HTMLButtonElement | undefined {
    return Array.from(root.querySelectorAll<HTMLButtonElement>('button')).find(
      button => button.textContent?.trim() === label,
    );
  }

  function cardOf(name: string): HTMLElement {
    const card = cards().find(candidate => candidate.textContent?.includes(name));
    if (!card) throw new Error(`No card for ${name}`);
    return card;
  }

  it('sits under the market header with Subastas current and a link to create one', async () => {
    await render();
    await answer();

    expect(
      element().querySelector('app-manage-market-header a[aria-current="page"]')?.textContent,
    ).toContain('Subastas');
    const create = Array.from(element().querySelectorAll('a')).find(
      link => link.textContent?.trim() === 'Nueva subasta',
    );
    expect(create?.getAttribute('href')).toBe('/courses/C1/market/auctions/new');
    expect(
      element()
        .querySelector(
          'generic-view-toggle [role="radiogroup"], generic-view-toggle [role="group"]',
        )
        ?.getAttribute('aria-label'),
    ).toBe('Vista de las subastas');
  });

  it('counts the filters of the popover on its button, not the search, and clears only them', async () => {
    await render();
    await answer();
    const page = fixture.componentInstance;
    const badge = (): string | undefined =>
      element().querySelector('.filters-trigger generic-badge')?.textContent?.trim();

    page.searchQuery.set('turbo');
    fixture.detectChanges();
    expect(badge()).toBeUndefined();

    pickFilter('Modalidad', 'Puja ciega');
    expect(badge()).toBe('1');

    page.clearPanelFilters();
    fixture.detectChanges();
    expect(badge()).toBeUndefined();
    expect(page.searchQuery()).toBe('turbo');
  });

  it('lists open, scheduled, draft and ended auctions, next to open or close first', async () => {
    await render();
    await answer();

    expect(names()).toEqual([
      'Escudo del final',
      'Escudo rúnico x3',
      'Turbo de XP',
      'Escudo de laboratorio',
    ]);
    expect(element().querySelector('p.count[role="status"]')?.textContent?.trim()).toBe(
      '4 subastas',
    );
    expect(filterLabels('Estado')).toEqual([
      'Todas (4)',
      'En curso (1)',
      'Programadas (1)',
      'Borradores (1)',
      'Finalizadas (1)',
      'Canceladas (0)',
    ]);
    expect(filterLabels('Modalidad')).toEqual(['Todas (4)', 'Puja visible (3)', 'Puja ciega (1)']);
    // A blind auction never shows its bids; a visible one shows the best.
    expect(cardOf('Turbo de XP').textContent).toContain('Oculta hasta el cierre');
    expect(cardOf('Escudo del final').textContent).toContain('260');
    expect(cardOf('Escudo de laboratorio').textContent).toContain('Oferta ganadora');
  });

  describe('background refresh', () => {
    /** The open auction with a higher best bid, as another student's bid leaves it. */
    const outbid = (): WireAuction[] =>
      ALL.map(auction => (auction.id === OPEN[0].id ? { ...auction, best_bid: 345 } : auction));
    const pendingReads = (): number =>
      http.match(r => r.url === `${BASE}/manage`).filter(r => !r.cancelled).length;

    it('reads the list and its totals again on every tick and shows what changed', async () => {
      vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
      try {
        await render();
        await answer();
        expect(cardOf('Escudo del final').textContent).not.toContain('345');

        vi.advanceTimersByTime(AUCTION_LIST_POLL_MS);
        TestBed.tick();
        await answer(outbid());

        expect(cardOf('Escudo del final').textContent).toContain('345');
      } finally {
        vi.useRealTimers();
      }
    });

    it('leaves a filtered result unmarked and highlights the following poll on the same auction', async () => {
      vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
      try {
        await render();
        await answer();
        const figure = (): Element | null =>
          cardOf('Escudo del final').querySelector('.figure[data-flash]');
        const poll = (): void => {
          vi.advanceTimersByTime(AUCTION_LIST_POLL_MS);
          TestBed.tick();
        };
        poll();
        await answer();
        fixture.componentInstance.reloadAll();
        TestBed.tick();
        await answer(outbid());
        expect(figure()).toBeNull();
        poll();
        const previousQuery = http.expectOne(
          request => request.url === BASE + '/manage' && request.params.has('sort'),
        );
        fixture.componentInstance.modeFilter.set('VISIBLE');
        TestBed.tick();
        expect(previousQuery.cancelled).toBe(true);
        await answer();
        expect(figure()).toBeNull();
        poll();
        await answer(outbid());
        expect(figure()).toBeTruthy();
      } finally {
        vi.useRealTimers();
      }
    });

    it('skips a tick while a dialog about one auction is open', async () => {
      vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
      try {
        await render();
        await answer();
        const page = fixture.componentInstance;
        page.target.set(page.pageItems()[0]);

        vi.advanceTimersByTime(AUCTION_LIST_POLL_MS);
        TestBed.tick();
        expect(pendingReads()).toBe(0);

        page.target.set(null);
        vi.advanceTimersByTime(AUCTION_LIST_POLL_MS);
        TestBed.tick();
        expect(pendingReads()).toBeGreaterThan(0);
        serve();
        await rendered();
      } finally {
        vi.useRealTimers();
      }
    });
  });

  it('asks the server for one page of the list, never the whole of it', async () => {
    await render();
    const list = http
      .match(r => r.url === `${BASE}/manage`)
      .find(r => r.request.params.get('size') === '12');
    expect(list?.request.params.get('page')).toBe('0');
    expect(list?.request.params.get('sort')).toBe('schedule');
    expect(list?.request.params.has('status')).toBe(false);
    list?.flush({ content: [], page: { size: 12, number: 0, total_elements: 0, total_pages: 0 } });
    serve();
    await rendered();
  });

  it('reads the course total from the "Todas" mode count, not from a request of its own', async () => {
    await render();
    // The list, 6 state-group counts and 3 mode counts: each /manage call also costs a staff check.
    const requests = http.match(r => r.url === `${BASE}/manage`);
    expect(requests.length).toBe(10);
    for (const request of requests) {
      request.flush({
        content: [],
        page: { size: 1, number: 0, total_elements: 0, total_pages: 0 },
      });
    }
    await rendered();
  });

  it('sends the state group, bidding mode and lot name to the server', async () => {
    await render();
    await answer();
    const page = fixture.componentInstance;

    await refilter(() => page.statusFilter.set('ENDED'));
    expect(names()).toEqual(['Escudo de laboratorio']);

    await refilter(() => {
      page.statusFilter.set('ALL');
      page.modeFilter.set('BLIND');
    });
    expect(names()).toEqual(['Turbo de XP']);

    await refilter(() => page.modeFilter.set('ALL'));
    await search('  RUNICO ');
    expect(names()).toEqual(['Escudo rúnico x3']);

    await search('nada');
    expect(text()).toContain('No hay subastas con esos filtros');
  });

  it('pages on the server: the second page asks for page 1', async () => {
    const many = Array.from({ length: 14 }, (_, index) => ({
      ...DRAFTS.content[0],
      id: `draft-${index}`,
      lot: { ...DRAFTS.content[0].lot, name: `Borrador ${index}` },
    }));
    await render();
    serve(many);
    await rendered();
    expect(cards().length).toBe(12);

    fixture.componentInstance.requestedPage.set(1);
    await rendered();
    serve(many);
    await rendered();
    expect(cards().length).toBe(2);
  });

  it('pages by the size the professor picks, from the first page', async () => {
    const many = Array.from({ length: 30 }, (_, index) => ({
      ...DRAFTS.content[0],
      id: `draft-${index}`,
      lot: { ...DRAFTS.content[0].lot, name: `Borrador ${index}` },
    }));
    await render();
    serve(many);
    await rendered();
    fixture.componentInstance.requestedPage.set(1);
    await rendered();
    serve(many);
    await rendered();
    expect(fixture.componentInstance.pageSizeOptions()).toEqual([12, 24, 48]);

    fixture.componentInstance.setPageSize(24);
    await rendered();
    serve(many);
    await rendered();
    expect(fixture.componentInstance.requestedPage()).toBe(0);
    expect(cards().length).toBe(24);
  });

  it('shows the error state when the list fails, and retries', async () => {
    await render();
    serve(ALL, request => request.request.params.get('size') === '12');
    await settle();

    expect(element().querySelector('app-error-state')).not.toBeNull();
    expect(text()).toContain('No pudimos cargar las subastas');
    buttonNamed('Reintentar')?.click();
    TestBed.tick();
    flushReloads();
    await settle();
    expect(element().querySelector('app-error-state')).toBeNull();
  });

  it('invites to create the first auction when there is none', async () => {
    await render();
    await answer([]);

    expect(text()).toContain('Todavía no hay subastas');
    const first = Array.from(element().querySelectorAll('a')).find(
      link => link.textContent?.trim() === 'Crear la primera subasta',
    );
    expect(first?.getAttribute('href')).toBe('/courses/C1/market/auctions/new');
  });

  /** Opens the page in the cards or the list view, as remembered from a previous visit. */
  function rememberView(view: 'cards' | 'list'): void {
    localStorage.setItem(VIEW_KEY, view);
  }

  /** The card or the row of the auction `name`, whichever view is shown. */
  function itemOf(name: string): HTMLElement {
    const item = Array.from(
      element().querySelectorAll<HTMLElement>('app-auction-card, app-auction-row'),
    ).find(candidate => candidate.textContent?.includes(name));
    if (!item) throw new Error(`No auction ${name}`);
    return item;
  }

  it.each(['cards', 'list'] as const)(
    'offers "Abrir ahora" next to "Programar" for a draft in the %s view',
    async view => {
      rememberView(view);
      await render();
      await answer();

      const draft = itemOf('Turbo de XP');
      expect(buttonNamed('Abrir ahora', draft)).toBeDefined();
      expect(buttonNamed('Programar', draft)).toBeDefined();
      expect(buttonNamed('Abrir ahora', itemOf('Escudo rúnico x3'))).toBeUndefined();
    },
  );

  it('opens a draft right away only after the confirmation, sending its version', async () => {
    await render();
    await answer();

    buttonNamed('Abrir ahora', cardOf('Turbo de XP'))?.click();
    fixture.detectChanges();
    expect(fixture.componentInstance.openNowOpen()).toBe(true);
    expect(text()).toContain('¿Abrir la subasta ahora?');
    http.expectNone(`${BASE}/draft-1/open`);

    fixture.componentInstance.confirmOpenNow();
    const request = http.expectOne(`${BASE}/draft-1/open`);
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({ version: 1 });
    expect(cardOf('Turbo de XP').hasAttribute('data-celebrate')).toBe(false);
    request.flush({ id: 'draft-1', status: 'OPEN', mode: 'BLIND', version: 2 });
    fixture.detectChanges();
    expect(cardOf('Turbo de XP').getAttribute('data-celebrate')).toBe('true');
    TestBed.tick();
    flushReloads();
    await settle();
  });

  it('cancels a scheduled auction only after the destructive confirmation', async () => {
    await render();
    await answer();

    buttonNamed('Cancelar subasta', cardOf('Escudo rúnico x3'))?.click();
    fixture.detectChanges();
    expect(text()).toContain('¿Cancelar la subasta?');

    fixture.componentInstance.confirmCancel();
    const request = http.expectOne(`${BASE}/scheduled-1/cancel`);
    expect(request.request.body).toEqual({ version: 2 });
    request.flush({ id: 'scheduled-1', status: 'CANCELLED', mode: 'VISIBLE', version: 3 });
    TestBed.tick();
    flushReloads();
    await settle();
  });

  /** The drafts as the list may answer them: the scheduled one comes without its version. */
  const DRAFTS_WITHOUT_VERSION = {
    ...DRAFTS,
    content: DRAFTS.content.map(item =>
      item.id === 'scheduled-1' ? { ...item, version: undefined } : item,
    ),
  };

  it('reads the version from the auction before cancelling a list copy that lacks it', async () => {
    await render();
    await answer([...OPEN, ...DRAFTS_WITHOUT_VERSION.content, ...HISTORY.content]);

    buttonNamed('Cancelar subasta', cardOf('Escudo rúnico x3'))?.click();
    fixture.detectChanges();
    fixture.componentInstance.confirmCancel();

    const read = http.expectOne(`${BASE}/scheduled-1`);
    expect(read.request.method).toBe('GET');
    http.expectNone(`${BASE}/scheduled-1/cancel`);
    read.flush({ id: 'scheduled-1', status: 'SCHEDULED', mode: 'VISIBLE', version: 7 });

    const request = http.expectOne(`${BASE}/scheduled-1/cancel`);
    expect(request.request.body).toEqual({ version: 7 });
    request.flush({ id: 'scheduled-1', status: 'CANCELLED', mode: 'VISIBLE', version: 8 });
    TestBed.tick();
    flushReloads();
    await settle();
  });

  it('never sends a version of 0 when the auction cannot be read', async () => {
    await render();
    await answer([...OPEN, ...DRAFTS_WITHOUT_VERSION.content, ...HISTORY.content]);
    const error = vi.spyOn(TestBed.inject(ToastService), 'error');

    buttonNamed('Cancelar subasta', cardOf('Escudo rúnico x3'))?.click();
    fixture.detectChanges();
    fixture.componentInstance.confirmCancel();
    http
      .expectOne(`${BASE}/scheduled-1`)
      .flush({}, { status: 500, statusText: 'Internal Server Error' });
    TestBed.tick();

    expect(error).toHaveBeenCalled();
    http.expectNone(`${BASE}/scheduled-1/cancel`);
    expect(fixture.componentInstance.busyId()).toBeNull();
  });

  it('offers the schedule dialog the current local minute, read again on every open', async () => {
    vi.useFakeTimers({ toFake: ['Date'] });
    try {
      vi.setSystemTime(new Date(2026, 9, 22, 23, 30, 15));
      await render();
      await answer();
      const page = fixture.componentInstance;

      buttonNamed('Programar', cardOf('Turbo de XP'))?.click();
      fixture.detectChanges();
      expect(page.minStart()).toBe('2026-10-22T23:30');

      page.scheduleOpen.set(false);
      vi.setSystemTime(new Date(2026, 9, 23, 0, 5, 0));
      buttonNamed('Programar', cardOf('Turbo de XP'))?.click();
      fixture.detectChanges();
      expect(page.minStart()).toBe('2026-10-23T00:05');
    } finally {
      vi.useRealTimers();
    }
  });

  it('suggests an opening today, ten minutes ahead on the next time option, on every open', async () => {
    vi.useFakeTimers({ toFake: ['Date'] });
    try {
      vi.setSystemTime(new Date(2026, 9, 22, 14, 31, 15));
      await render();
      await answer();
      const page = fixture.componentInstance;

      buttonNamed('Programar', cardOf('Turbo de XP'))?.click();
      fixture.detectChanges();
      expect(page.scheduleAt()).toBe('2026-10-22T14:45');
      expect(page.scheduleError()).toBe('');

      // A changed opening does not carry over: the next open suggests again from its own now.
      page.scheduleAt.set('2026-10-28T09:00');
      page.scheduleOpen.set(false);
      vi.setSystemTime(new Date(2026, 9, 22, 15, 0, 0));
      buttonNamed('Programar', cardOf('Turbo de XP'))?.click();
      fixture.detectChanges();
      expect(page.scheduleAt()).toBe('2026-10-22T15:10');
    } finally {
      vi.useRealTimers();
    }
  });

  it('schedules a draft with the chosen opening', async () => {
    await render();
    await answer();

    buttonNamed('Programar', cardOf('Turbo de XP'))?.click();
    fixture.detectChanges();
    const page = fixture.componentInstance;
    expect(page.scheduleOpen()).toBe(true);

    // Emptied by the professor, the opening is asked for instead of sent.
    page.scheduleAt.set('');
    page.confirmSchedule();
    fixture.detectChanges();
    expect(text()).toContain('Elegí la fecha y la hora de apertura.');
    http.expectNone(`${BASE}/draft-1/schedule`);

    page.scheduleAt.set('2026-10-28T09:00');
    page.confirmSchedule();
    const request = http.expectOne(`${BASE}/draft-1/schedule`);
    expect(request.request.body).toEqual({
      scheduled_start_at: toMarketDateTime('2026-10-28T09:00'),
      version: 1,
    });
    request.flush({ id: 'draft-1', status: 'SCHEDULED', mode: 'BLIND', version: 2 });
    expect(page.celebration.active().has('draft-1')).toBe(true);
    TestBed.tick();
    flushReloads();
    await settle();
  });

  it('keeps the schedule dialog open with the chosen date when scheduling fails', async () => {
    await render();
    await answer();
    const error = vi.spyOn(TestBed.inject(ToastService), 'error');

    buttonNamed('Programar', cardOf('Turbo de XP'))?.click();
    fixture.detectChanges();
    const page = fixture.componentInstance;
    page.scheduleAt.set('2026-10-28T09:00');
    page.confirmSchedule();
    http
      .expectOne(`${BASE}/draft-1/schedule`)
      .flush({}, { status: 500, statusText: 'Internal Server Error' });
    TestBed.tick();
    fixture.detectChanges();

    expect(page.scheduleOpen()).toBe(true);
    expect(page.scheduleAt()).toBe('2026-10-28T09:00');
    expect(page.busyId()).toBeNull();
    // One message, inside the dialog, instead of a toast.
    expect(page.celebration.active().size).toBe(0);
    expect(page.scheduleFailure()).toBeTruthy();
    expect(error).not.toHaveBeenCalled();

    // A second try goes out for the same auction.
    page.confirmSchedule();
    expect(page.scheduleFailure()).toBeNull();
    http
      .expectOne(`${BASE}/draft-1/schedule`)
      .flush({ id: 'draft-1', status: 'SCHEDULED', mode: 'BLIND', version: 2 });
    TestBed.tick();
    expect(page.scheduleOpen()).toBe(false);
    flushReloads();
    await settle();
  });

  it.each(['cards', 'list'] as const)(
    'offers no actions to a read-only professor in the %s view',
    async view => {
      rememberView(view);
      readOnly.set(true);
      await render();
      await answer();

      expect(itemOf('Escudo rúnico x3')).toBeDefined();
      expect(buttonNamed('Programar')).toBeUndefined();
      expect(buttonNamed('Cancelar subasta')).toBeUndefined();
      expect(
        Array.from(element().querySelectorAll('a')).some(
          link => link.textContent?.trim() === 'Nueva subasta',
        ),
      ).toBe(false);
    },
  );

  it('says why the actions are missing when the course lookup failed, and retries it', async () => {
    readOnly.set(true);
    contextFailed.set(true);
    await render();
    await answer();

    expect(text()).toContain('No pudimos cargar el curso');
    expect(text()).toContain('Sin eso no sabemos si podés crear o editar subastas acá.');
    buttonNamed('Reintentar', element().querySelector('.course-failed') ?? element())?.click();
    expect(retryCourse).toHaveBeenCalledTimes(1);
  });

  it('shows no lookup failure while the course answers', async () => {
    await render();
    await answer();

    expect(text()).not.toContain('No pudimos cargar el curso');
  });

  describe('view', () => {
    beforeEach(() => localStorage.removeItem(VIEW_KEY));
    afterEach(() => localStorage.removeItem(VIEW_KEY));

    it('remembers the view chosen with the toggle for the next visit', async () => {
      await render();
      await answer();

      buttonNamed('Lista')?.click();
      fixture.detectChanges();

      expect(rows().length).toBe(4);
      expect(localStorage.getItem(VIEW_KEY)).toBe('list');
    });

    it('opens in the view remembered from a previous visit', async () => {
      localStorage.setItem(VIEW_KEY, 'list');
      await render();
      await answer();

      expect(rows().length).toBe(4);
      expect(cards()).toEqual([]);
    });

    it('lists the same auctions as rows, in the same order, with no table', async () => {
      localStorage.setItem(VIEW_KEY, 'list');
      await render();
      await answer();

      const list = element().querySelector('ul.auctions-list');
      expect(list?.getAttribute('aria-label')).toBe('Subastas');
      expect(element().querySelector('generic-table')).toBeNull();
      expect(rows().map(row => row.querySelector('h2')?.textContent?.trim())).toEqual([
        'Escudo del final',
        'Escudo rúnico x3',
        'Turbo de XP',
        'Escudo de laboratorio',
      ]);
      expect(rowOf('Escudo de laboratorio').textContent).toContain('Oferta ganadora');
    });

    it('cancels from a row through the same destructive confirmation as the card', async () => {
      localStorage.setItem(VIEW_KEY, 'list');
      await render();
      await answer();

      buttonNamed('Cancelar subasta', rowOf('Escudo rúnico x3'))?.click();
      fixture.detectChanges();
      expect(fixture.componentInstance.cancelOpen()).toBe(true);
      expect(text()).toContain('¿Cancelar la subasta?');

      fixture.componentInstance.confirmCancel();
      const request = http.expectOne(`${BASE}/scheduled-1/cancel`);
      expect(request.request.body).toEqual({ version: 2 });
      request.flush({ id: 'scheduled-1', status: 'CANCELLED', mode: 'VISIBLE', version: 3 });
      TestBed.tick();
      flushReloads();
      await settle();
    });

    it('schedules a draft from its row', async () => {
      localStorage.setItem(VIEW_KEY, 'list');
      await render();
      await answer();

      buttonNamed('Programar', rowOf('Turbo de XP'))?.click();
      fixture.detectChanges();

      expect(fixture.componentInstance.scheduleOpen()).toBe(true);
      expect(fixture.componentInstance.target()?.id).toBe('draft-1');
    });

    it('shows one card skeleton per auction of a page while loading', async () => {
      await render();

      expect(element().querySelectorAll('[aria-busy="true"] .tpi-skeleton-card').length).toBe(12);
      await answer();
    });

    it('shows one row skeleton per auction of a page while loading in the list view', async () => {
      localStorage.setItem(VIEW_KEY, 'list');
      await render();

      expect(element().querySelectorAll('[aria-busy="true"] generic-skeleton').length).toBe(10);
      expect(element().querySelector('.tpi-skeleton-card')).toBeNull();
      await answer();
    });
  });

  it('renders the editor drawer with a return link to the auctions list and reloads on close', async () => {
    await render();
    await answer();

    const drawer = fixture.debugElement.query(By.directive(ManageEditorDrawerComponent));
    expect(drawer).not.toBeNull();
    const drawerComponent = drawer.componentInstance as ManageEditorDrawerComponent;
    expect(drawerComponent.closeLink()).toEqual(['/courses', 'C1', 'market', 'auctions']);
    expect(drawerComponent.showKindChips()).toBe(false);

    fixture.componentInstance.onDrawerClosed();
    fixture.detectChanges();
    TestBed.tick();

    let reloaded = 0;
    serve(ALL, () => {
      reloaded++;
      return false;
    });
    await settle();
    expect(reloaded).toBeGreaterThan(0);
  });
});
