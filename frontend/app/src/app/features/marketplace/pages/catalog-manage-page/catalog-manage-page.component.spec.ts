import { HttpRequest, provideHttpClient } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { Router, provideRouter } from '@angular/router';

import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { Role } from '../../../../core/models/auth.model';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { ToastService } from '../../../../core/services/toast.service';
import { meWithRole } from '../../../../testing/me-with-role.testing';
import { elementOf, textOf } from '../../../../testing/dom.testing';
import { courseMarketContextDouble } from '../../../../testing/course-market-context.testing';
import { SEARCH_DEBOUNCE_MS } from '../../data-access/catalog-paging';
import { searchable } from '../../data-access/catalog-search';
import { ManageMarketFrameComponent } from '../../ui/manage-market-frame/manage-market-frame.component';
import { CatalogManagePageComponent } from './catalog-manage-page.component';

const CATALOG_URL = '/api/market/courses/C1/catalog/manage';
const POOLS_URL = '/api/llm/v2/credits/courses/C1/market/pools';

/** The page sizes of the screen (cards, list): the requests that carry one are the list, the rest are counts. */
const LIST_SIZES: readonly (string | null)[] = ['12', '10'];

/** A manage offer as tpi-market answers it, after the case converter. */
interface FakeOffer {
  id: number;
  itemType: string;
  name: string;
  description?: string | null;
  coinPrice: number;
  unitsSold: number;
  active: boolean;
  publicationExpiresAt?: string;
  configuration: { effectSummary?: string; [key: string]: unknown };
  [key: string]: unknown;
}

/** Reads of the catalog, whatever page or count they ask for. */
const isCatalogRead = (request: HttpRequest<unknown>): boolean =>
  request.method === 'GET' && request.url.startsWith(`${CATALOG_URL}?`);

const queryOf = (request: HttpRequest<unknown>): URLSearchParams =>
  new URL(request.url, 'http://localhost').searchParams;

const isListRead = (request: HttpRequest<unknown>): boolean =>
  isCatalogRead(request) && LIST_SIZES.includes(queryOf(request).get('size'));

describe('CatalogManagePageComponent', () => {
  let fixture: ComponentFixture<CatalogManagePageComponent>;
  let http: HttpTestingController;
  const courseClosed = signal(false);
  const readOnlyProfessor = signal(false);
  const courseName = signal<string | null>('Programación IV');
  const contextResolved = signal(true);
  const contextFailed = signal(false);
  const retryCourse = vi.fn();

  /** What the fake tpi-market holds; every read of the catalog is answered from it. */
  let served: FakeOffer[] = [];
  /** The query of every catalog read the fake answered, oldest first. */
  let answered: URLSearchParams[] = [];

  beforeEach(() => {
    courseClosed.set(false);
    readOnlyProfessor.set(false);
    courseName.set('Programación IV');
    contextResolved.set(true);
    contextFailed.set(false);
    retryCourse.mockClear();
    served = [];
    answered = [];
  });

  function element(): HTMLElement {
    return elementOf(fixture);
  }

  function text(): string {
    return textOf(fixture);
  }

  async function renderAs(role: Role): Promise<void> {
    await TestBed.configureTestingModule({
      imports: [CatalogManagePageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        provideHttpClient(),
        provideHttpClientTesting(),
        courseMarketContextDouble(courseClosed, {
          name: courseName,
          readOnly: readOnlyProfessor,
          resolved: contextResolved,
          failed: contextFailed,
          retry: retryCourse,
        }),
      ],
    }).compileComponents();

    TestBed.inject(TokenStoreService).setFromMe(meWithRole(role));
    http = TestBed.inject(HttpTestingController);

    fixture = TestBed.createComponent(CatalogManagePageComponent);
    fixture.componentRef.setInput('courseId', 'C1');
    fixture.detectChanges();
  }

  afterEach(() => {
    try {
      answerOverview();
      http.verify();
    } finally {
      TestBed.resetTestingModule();
    }
  });

  function buttonNamed(label: string, root: ParentNode = element()): HTMLButtonElement | undefined {
    return Array.from(root.querySelectorAll<HTMLButtonElement>('button')).find(button =>
      button.textContent?.trim().startsWith(label),
    );
  }

  /** The ⋮ button of a card: the pause/activate entry lives in its menu. */
  function toggleTrigger(card: HTMLElement): HTMLButtonElement | undefined {
    return card.querySelector<HTMLButtonElement>('generic-dropdown button') ?? undefined;
  }

  /** Opens the ⋮ menu of a card and returns the entry that starts with `label` (it is an overlay). */
  function menuEntry(card: HTMLElement, label: string): HTMLElement | undefined {
    const trigger = toggleTrigger(card);
    if (!trigger) return undefined;
    trigger.click();
    fixture.detectChanges();
    return Array.from(document.body.querySelectorAll<HTMLElement>('[role="menuitem"]')).find(
      entry => entry.textContent?.trim().startsWith(label),
    );
  }

  function offerCards(): HTMLElement[] {
    return Array.from(element().querySelectorAll<HTMLElement>('app-catalog-offer'));
  }

  function cardOf(name: string): HTMLElement {
    const card = offerCards().find(candidate => candidate.textContent?.includes(name));
    if (!card) {
      throw new Error(`No card for ${name}`);
    }
    return card;
  }

  function linkNamed(label: string, root: ParentNode = element()): HTMLAnchorElement | undefined {
    return Array.from(root.querySelectorAll<HTMLAnchorElement>('a')).find(link =>
      link.textContent?.trim().startsWith(label),
    );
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

  function statusOfOffer(offer: FakeOffer): string {
    if (!offer.active) return 'INACTIVE';
    return offer.publicationExpiresAt && Date.parse(offer.publicationExpiresAt) <= Date.now()
      ? 'EXPIRED'
      : 'ACTIVE';
  }

  /** Answers one read of the catalog the way tpi-market does: filter, order, then page. */
  function answer(request: TestRequest): void {
    if (request.cancelled) return;
    const query = queryOf(request.request);
    answered.push(query);
    const type = query.get('item_type');
    const status = query.get('status');
    const term = searchable(query.get('q'));
    const rows = served
      .filter(
        offer =>
          (!type || offer.itemType === type) &&
          (!status || status === 'ALL' || statusOfOffer(offer) === status) &&
          (!term ||
            [offer.name, offer.description, offer.configuration.effectSummary].some(field =>
              searchable(field).includes(term),
            )),
      )
      .sort((a, b) => {
        switch (query.get('sort')) {
          case 'sold':
            return b.unitsSold - a.unitsSold || b.id - a.id;
          case 'price_asc':
            return a.coinPrice - b.coinPrice || b.id - a.id;
          case 'price_desc':
            return b.coinPrice - a.coinPrice || b.id - a.id;
          case 'name':
            return a.name.localeCompare(b.name);
          default:
            return b.id - a.id;
        }
      });
    const size = Number(query.get('size') ?? 20);
    const page = Number(query.get('page') ?? 0);
    request.flush({
      content: rows.slice(page * size, (page + 1) * size),
      page: {
        number: page,
        size,
        totalElements: rows.length,
        totalPages: Math.ceil(rows.length / size),
      },
    });
  }

  /** The overview strip reads the week's sales and the open goals: answer them with nothing. */
  function answerOverview(): void {
    http
      .match(request => request.url.includes('/sales/summary'))
      .forEach(request => {
        if (!request.cancelled) request.flush({ confirmedOrders: 0, totalCoinsSpent: 0 });
      });
    http
      .match(request => /\/goals(\?|$)/.test(request.url))
      .forEach(request => {
        if (!request.cancelled) {
          request.flush({
            content: [],
            page: { number: 0, size: 1, totalElements: 0, totalPages: 0 },
          });
        }
      });
  }

  /** Lets the page ask, answers everything it asked from `served`, until it asks no more. */
  async function settle(): Promise<void> {
    // The app is never stable while a request is open, so this waits on timers, not on stability.
    for (let round = 0; round < 8; round++) {
      fixture.detectChanges();
      await new Promise(resolve => setTimeout(resolve));
      fixture.detectChanges();
      answerOverview();
      const pending = http.match(isCatalogRead);
      if (pending.length === 0) break;
      pending.forEach(answer);
    }
    await new Promise(resolve => setTimeout(resolve));
    fixture.detectChanges();
  }

  /** Sets the search as typed and waits for the debounce, then for the answers. */
  async function typeSearch(value: string): Promise<void> {
    fixture.componentInstance.searchQuery.set(value);
    fixture.detectChanges();
    await new Promise(resolve => setTimeout(resolve, SEARCH_DEBOUNCE_MS + 40));
    await settle();
  }

  /** The query of the last list read (a page of ten) the fake answered. */
  function lastListQuery(): URLSearchParams {
    const list = answered.filter(query => LIST_SIZES.includes(query.get('size')));
    return list[list.length - 1];
  }

  it('shows the forbidden state and makes no request for a STUDENT', async () => {
    await renderAs('STUDENT');

    expect(text()).toContain('No tenés permisos para gestionar esta vitrina');
    http.expectNone(() => true);
  });

  it('loads the catalog and renders the page for a PROFESSOR and a GESTOR', async () => {
    await renderAs('PROFESSOR');

    await settle();

    expect(element().querySelector('h1')?.textContent?.trim()).toBe('Catálogo · Programación IV');
    expect(text()).not.toContain('No tenés permisos para gestionar esta vitrina');

    TestBed.resetTestingModule();
    await renderAs('GESTOR');
    await settle();
    expect(element().querySelector('h1')?.textContent).toContain('Programación IV');
  });

  it('falls back to a generic heading while the cohort name is unknown', async () => {
    courseName.set(null);
    await renderAs('PROFESSOR');
    await settle();

    expect(element().querySelector('h1')?.textContent?.trim()).toBe('Catálogo · Curso');
  });

  it('has no back link of its own: the breadcrumb goes up to the vitrinas list', async () => {
    await renderAs('PROFESSOR');
    await settle();

    expect(element().querySelector('a.back')).toBeNull();
  });

  const managementOffers: FakeOffer[] = [
    {
      id: 101,
      courseId: 'C1',
      templateId: 'shield',
      itemType: 'SHIELD',
      name: 'Escudo Arcano',
      description: 'Protege un intento.',
      coinPrice: 350,
      totalStock: 10,
      availableStock: 4,
      unitsSold: 6,
      limitedStock: true,
      active: true,
      configuration: {
        charges: 1,
        applicableChallenges: 'ALL',
        effectSummary: 'Absorbe un fallo.',
      },
    },
    {
      id: 102,
      courseId: 'C1',
      templateId: 'life',
      itemType: 'LIFE',
      name: 'Vida extra',
      description: 'Recupera una oportunidad.',
      coinPrice: 150,
      totalStock: null,
      availableStock: null,
      unitsSold: 2,
      limitedStock: false,
      active: false,
      configuration: { livesGranted: 1, effectSummary: 'Agrega una vida.' },
    },
    {
      // tpi-market keeps `active = true` once the publication deadline passes.
      id: 103,
      courseId: 'C1',
      templateId: 'boost-xp',
      itemType: 'BOOST_XP',
      name: 'Potenciador de temporada',
      description: 'Solo durante el parcial.',
      coinPrice: 200,
      totalStock: null,
      availableStock: null,
      unitsSold: 1,
      limitedStock: false,
      active: true,
      publicationExpiresAt: '2020-01-01T00:00:00',
      configuration: {
        multiplier: 1.5,
        boostMode: 'PER_EXAM',
        attempts: 1,
        effectSummary: 'Multiplica la XP de un examen.',
      },
    },
  ];

  async function renderOffers(offers: FakeOffer[] = managementOffers): Promise<void> {
    served = offers;
    await renderAs('PROFESSOR');
    await settle();
  }

  describe('page size', () => {
    it('offers the shared options of the active view and starts from the first page', async () => {
      await renderOffers([...managementOffers, ...extraShields(20)]);
      const page = fixture.componentInstance;
      expect(page.pageSizeOptions()).toEqual([12, 24, 48]);
      expect(page.pageSize()).toBe(12);
      page.requestedPage.set(1);
      await settle();

      page.setPageSize(24);
      await settle();
      expect(page.pageSize()).toBe(24);
      expect(page.page()).toBe(0);

      page.view.set('list');
      await settle();
      expect(page.pageSizeOptions()).toEqual([10, 20, 50]);
      expect(page.pageSize()).toBe(10);
    });
  });

  /** `count` extra active shield offers named "Escudo 1", "Escudo 2"... */
  function extraShields(count: number): FakeOffer[] {
    return Array.from({ length: count }, (_, index) => ({
      ...managementOffers[0],
      id: 200 + index,
      name: `Escudo ${index + 1}`,
      description: undefined,
      unitsSold: 0,
      configuration: { charges: 1, applicableChallenges: 'ALL', effectSummary: 'Cubre un fallo.' },
    }));
  }

  describe('section', () => {
    it('sits under the market header with Catálogo as the current section', async () => {
      await renderOffers();

      const current = element().querySelector('app-manage-market-header a[aria-current="page"]');
      expect(current?.textContent?.trim()).toBe('Catálogo');
      expect(linkNamed('Metas colectivas')?.getAttribute('href')).toBe('/courses/C1/market/goals');
      // Movimientos is a tab of the market header: nothing else in the app leads to it.
      expect(linkNamed('Movimientos')?.getAttribute('href')).toBe('/courses/C1/market/movements');
      // The catalog totals moved to Análisis.
      expect(element().querySelector('dl.stats')).toBeNull();
    });
  });

  describe('listing', () => {
    it('renders one card per offer without visible ids or purchase buttons', async () => {
      await renderOffers();

      expect(offerCards().length).toBe(3);
      expect(element().querySelector('app-purchase-button')).toBeNull();
      expect(text()).not.toContain('#101');
      expect(text()).toContain('Activa');
      expect(text()).toContain('Pausada');
      expect(text()).toContain('Vencida');
    });

    it('asks the server for the newest first page of twelve cards, with no filter', async () => {
      await renderOffers();

      expect(Object.fromEntries(lastListQuery())).toEqual({
        sort: 'recent',
        page: '0',
        size: '12',
      });
    });

    it('lists one type filter per item type, each with its offer count', async () => {
      await renderOffers();

      expect(filterLabels('Tipo')).toEqual([
        'Todo (3)',
        'Escudos (1)',
        'XP (1)',
        'Monedas (0)',
        'Vidas (1)',
      ]);
    });

    it('filters by type on the server from the filters popover', async () => {
      await renderOffers();
      const page = fixture.componentInstance;

      pickFilter('Tipo', 'Escudos');
      await settle();

      expect(page.selectedCategory()).toBe('SHIELD');
      expect(lastListQuery().get('item_type')).toBe('SHIELD');
      expect(offerCards().length).toBe(1);
      expect(offerCards()[0].textContent).toContain('Escudo Arcano');
    });

    it('counts the status filters within the chosen type, expired offers included', async () => {
      await renderOffers();
      expect(filterLabels('Estado')).toEqual([
        'Todas (3)',
        'Activas (1)',
        'Pausadas (1)',
        'Vencidas (1)',
      ]);

      fixture.componentInstance.selectedCategory.set('LIFE');
      await settle();
      expect(filterLabels('Estado')).toEqual([
        'Todas (1)',
        'Activas (0)',
        'Pausadas (1)',
        'Vencidas (0)',
      ]);
    });

    it('keeps the status counts of the previous type until the new ones arrive', async () => {
      await renderOffers();
      expect(filterLabels('Estado')[1]).toBe('Activas (1)');

      fixture.componentInstance.selectedCategory.set('LIFE');
      fixture.detectChanges();

      // The counts of LIFE are still on their way: the chips do not flash to zero.
      expect(http.match(isCatalogRead).length).toBeGreaterThan(0);
      expect(filterLabels('Estado')[1]).toBe('Activas (1)');
    });

    it('filters by status on the server, treating an expired offer as expired and not active', async () => {
      await renderOffers();

      pickFilter('Estado', 'Vencidas');
      await settle();
      expect(lastListQuery().get('status')).toBe('EXPIRED');
      expect(offerCards().length).toBe(1);
      expect(offerCards()[0].textContent).toContain('Potenciador de temporada');

      pickFilter('Estado', 'Activas');
      await settle();
      expect(lastListQuery().get('status')).toBe('ACTIVE');
      expect(offerCards().length).toBe(1);
      expect(offerCards()[0].textContent).toContain('Escudo Arcano');

      pickFilter('Estado', 'Pausadas');
      await settle();
      expect(lastListQuery().get('status')).toBe('INACTIVE');
      expect(offerCards()[0].textContent).toContain('Vida extra');
    });

    it('counts the filters of the popover on its button, not the search, and clears only them', async () => {
      await renderOffers();
      const page = fixture.componentInstance;
      const badge = (): string | undefined =>
        element().querySelector('.filters-trigger generic-badge')?.textContent?.trim();

      page.searchQuery.set('algo');
      fixture.detectChanges();
      expect(badge()).toBeUndefined();

      pickFilter('Tipo', 'Escudos');
      expect(badge()).toBe('1');
      pickFilter('Estado', 'Activas');
      expect(badge()).toBe('2');

      page.clearPanelFilters();
      fixture.detectChanges();
      expect(badge()).toBeUndefined();
      expect(page.searchQuery()).toBe('algo');
      await new Promise(resolve => setTimeout(resolve, SEARCH_DEBOUNCE_MS + 40));
      await settle();
    });

    it('sends what is typed in the search box to the server, trimmed', async () => {
      await renderOffers();
      const search = element().querySelector<HTMLInputElement>('generic-search-field input');
      expect(search?.getAttribute('placeholder')).toBe('Buscá por nombre o efecto');

      const type = async (value: string): Promise<void> => {
        if (search) {
          search.value = value;
          search.dispatchEvent(new Event('input', { bubbles: true }));
        }
        fixture.detectChanges();
        await new Promise(resolve => setTimeout(resolve, SEARCH_DEBOUNCE_MS + 40));
        await settle();
      };
      const found = (): string[] =>
        offerCards().map(card => card.querySelector('h2, h3')?.textContent?.trim() ?? '');

      await type('  ESCUDO  ');
      expect(lastListQuery().get('q')).toBe('ESCUDO');
      expect(found()).toEqual(['Escudo Arcano']);
      await type('oportunidad');
      expect(found()).toEqual(['Vida extra']);
      await type('absorbe');
      expect(found()).toEqual(['Escudo Arcano']);
    });

    it('waits for the typing to stop before asking the server', async () => {
      await renderOffers();
      const before = answered.length;
      const page = fixture.componentInstance;

      page.searchQuery.set('e');
      fixture.detectChanges();
      page.searchQuery.set('es');
      fixture.detectChanges();
      page.searchQuery.set('esc');
      fixture.detectChanges();

      http.expectNone(isCatalogRead);

      await new Promise(resolve => setTimeout(resolve, SEARCH_DEBOUNCE_MS + 40));
      await settle();

      const listAfter = answered
        .slice(before)
        .filter(query => LIST_SIZES.includes(query.get('size')));
      expect(listAfter.map(query => query.get('q'))).toEqual(['esc']);
    });

    it('shows the result count in the toolbar as one status line, not on the whole grid', async () => {
      await renderOffers();
      const status = (): string | undefined =>
        element().querySelector('p.count[role="status"]')?.textContent?.trim();

      expect(element().querySelector('.offers[aria-live]')).toBeNull();
      expect(status()).toBe('3 ofertas');

      fixture.componentInstance.selectedCategory.set('LIFE');
      await settle();
      expect(status()).toBe('1 oferta');

      await typeSearch('zzz');
      expect(status()).toBe('0 ofertas');
    });

    it('reads the result count from the server total, not from the page', async () => {
      await renderOffers([...managementOffers, ...extraShields(22)]);

      expect(offerCards().length).toBe(12);
      expect(element().querySelector('p.count[role="status"]')?.textContent?.trim()).toBe(
        '25 ofertas',
      );
    });

    it('sorts on the server by most sold, price and name', async () => {
      await renderOffers();
      const page = fixture.componentInstance;
      const names = (): string[] =>
        offerCards().map(card => card.querySelector('h2, h3')?.textContent?.trim() ?? '');

      // Newest first by default.
      expect(names()).toEqual(['Potenciador de temporada', 'Vida extra', 'Escudo Arcano']);
      page.sort.set('sold');
      await settle();
      expect(lastListQuery().get('sort')).toBe('sold');
      expect(names()).toEqual(['Escudo Arcano', 'Vida extra', 'Potenciador de temporada']);
      page.sort.set('priceAsc');
      await settle();
      expect(lastListQuery().get('sort')).toBe('price_asc');
      expect(names()).toEqual(['Vida extra', 'Potenciador de temporada', 'Escudo Arcano']);
      page.sort.set('priceDesc');
      await settle();
      expect(lastListQuery().get('sort')).toBe('price_desc');
      expect(names()).toEqual(['Escudo Arcano', 'Potenciador de temporada', 'Vida extra']);
      page.sort.set('name');
      await settle();
      expect(lastListQuery().get('sort')).toBe('name');
      expect(names()).toEqual(['Escudo Arcano', 'Potenciador de temporada', 'Vida extra']);
    });

    it('keeps the list in place while the next answer is on its way', async () => {
      await renderOffers();

      fixture.componentInstance.sort.set('priceAsc');
      fixture.detectChanges();

      // The request for the new order is open and unanswered.
      expect(http.match(isListRead).length).toBe(1);
      expect(offerCards().length).toBe(3);
      expect(element().querySelector('generic-skeleton')).toBeNull();
      expect(element().querySelector('generic-search-field')).not.toBeNull();
      await settle();
    });

    it('turns an offer expired when its deadline passes while the page is open', async () => {
      await renderOffers([{ ...managementOffers[0], publicationExpiresAt: '2026-10-04T15:00:00' }]);
      const page = fixture.componentInstance;

      page.now.set(new Date(Date.UTC(2026, 9, 4, 14, 59, 59)));
      fixture.detectChanges();
      expect(text()).toContain('Activa');

      page.now.set(new Date(Date.UTC(2026, 9, 4, 15, 0, 0)));
      fixture.detectChanges();
      expect(text()).toContain('Vencida');
    });
  });

  describe('empty states', () => {
    it('invites to publish the first offer and hides stats, tabs and tools of an empty vitrina', async () => {
      await renderOffers([]);

      expect(text()).toContain('Todavía no publicaste nada en la tienda');
      expect(text()).toContain('Lo que publiques va a aparecer acá');
      expect(element().querySelector('generic-empty-state generic-item-icon')).not.toBeNull();
      expect(element().querySelectorAll('generic-radio-group').length).toBe(0);
      expect(element().querySelector('generic-search-field')).toBeNull();
      expect(linkNamed('Publicar en la tienda')?.getAttribute('href')).toBe(
        '/courses/C1/market/publish',
      );
      // Each other type starts from its own publish screen (the header tabs have similar names).
      const empty = element().querySelector<HTMLElement>('generic-empty-state') ?? element();
      expect(linkNamed('Ítem a la venta', empty)?.getAttribute('href')).toBe(
        '/courses/C1/market/publish',
      );
      expect(linkNamed('Cofre', empty)?.getAttribute('href')).toBe(
        '/courses/C1/market/publish/chest',
      );
      expect(linkNamed('Subasta', empty)?.getAttribute('href')).toBe(
        '/courses/C1/market/publish/auction',
      );
      expect(linkNamed('Meta del curso', empty)?.getAttribute('href')).toBe(
        '/courses/C1/market/publish/goal',
      );
    });

    it('says no offer matches the filters and clears them from the empty state', async () => {
      await renderOffers();
      const page = fixture.componentInstance;
      page.selectedCategory.set('LIFE');
      page.statusFilter.set('ACTIVE');
      await typeSearch('algo');

      expect(offerCards().length).toBe(0);
      expect(text()).toContain('Ninguna oferta coincide con esos filtros.');
      expect(text()).not.toContain('Todavía no publicaste nada en la tienda');

      buttonNamed('Limpiar filtros')?.click();
      await settle();

      expect(page.selectedCategory()).toBe('all');
      expect(page.statusFilter()).toBe('ALL');
      expect(page.searchQuery()).toBe('');
      expect(offerCards().length).toBe(3);
    });
  });

  describe('view', () => {
    const VIEW_KEY = 'tpi.view.marketplace';

    beforeEach(() => localStorage.removeItem(VIEW_KEY));
    afterEach(() => localStorage.removeItem(VIEW_KEY));

    it('remembers the view chosen with the toggle for the next visit', async () => {
      await renderOffers();

      buttonNamed('Lista')?.click();
      fixture.detectChanges();
      await settle();

      expect(element().querySelectorAll('.tpi-offer-list').length).toBe(3);
      expect(localStorage.getItem(VIEW_KEY)).toBe('list');
    });

    it('opens in the view remembered from a previous visit', async () => {
      localStorage.setItem(VIEW_KEY, 'list');
      await renderOffers();

      expect(element().querySelectorAll('.tpi-offer-list').length).toBe(3);
    });

    it('shows row skeletons, one per offer of a page, while loading in the list view', async () => {
      localStorage.setItem(VIEW_KEY, 'list');
      await renderAs('PROFESSOR');

      const skeletons = element().querySelectorAll('[aria-busy="true"] generic-skeleton');
      expect(skeletons.length).toBe(10);
      expect(element().querySelector('.tpi-skeleton-card')).toBeNull();
      expect(element().querySelector('.offers')?.getAttribute('data-view')).toBe('list');
      await settle();
    });
  });

  describe('cards view', () => {
    it('draws every offer with the student shop card in manage mode', async () => {
      await renderOffers();

      expect(element().querySelectorAll('app-shop-card').length).toBe(3);
      expect(element().querySelector('generic-offer-card')).toBeNull();
      expect(element().querySelector('app-shop-card .cta')?.textContent).toContain('Editar');
    });

    it('draws card skeletons, not rows, while loading', async () => {
      await renderAs('PROFESSOR');

      expect(element().querySelector('.offers')?.getAttribute('data-view')).toBe('cards');
      expect(element().querySelector('[aria-busy="true"] generic-skeleton')).not.toBeNull();
      await settle();
    });
  });

  describe('list view', () => {
    it('keeps the kit offer card for the compact rows', async () => {
      await renderOffers();
      fixture.componentInstance.view.set('list');
      fixture.detectChanges();
      await settle();

      expect(element().querySelectorAll('generic-offer-card').length).toBe(3);
      expect(element().querySelector('app-shop-card')).toBeNull();
    });

    it('switches the same offers to compact rows and back', async () => {
      await renderOffers();
      expect(element().querySelector('.tpi-offer-list')).toBeNull();

      fixture.componentInstance.view.set('list');
      fixture.detectChanges();
      await settle();
      expect(element().querySelectorAll('.tpi-offer-list').length).toBe(3);
      expect(element().querySelector('.offers')?.getAttribute('data-view')).toBe('list');

      fixture.componentInstance.view.set('cards');
      fixture.detectChanges();
      await settle();
      expect(element().querySelector('.tpi-offer-list')).toBeNull();
    });
  });

  describe('pagination', () => {
    it('shows twelve cards per page and keeps the pager while everything fits on one page', async () => {
      await renderOffers([...managementOffers, ...extraShields(9)]);

      expect(offerCards().length).toBe(12);
      expect(element().querySelector('generic-pagination')).not.toBeNull();
    });

    it('shows a pager from the 13th offer on, with twelve offers on the first page', async () => {
      await renderOffers([...managementOffers, ...extraShields(10)]);

      expect(offerCards().length).toBe(12);
      expect(element().querySelector('generic-pagination')).not.toBeNull();
      expect(text()).toContain('ofertas');
    });

    it('asks the server for the page the pager moves to', async () => {
      await renderOffers([...managementOffers, ...extraShields(13)]);

      fixture.componentInstance.requestedPage.set(1);
      await settle();

      expect(lastListQuery().get('page')).toBe('1');
      expect(offerCards().length).toBe(4);
    });

    it('returns to the first page when the view changes', async () => {
      await renderOffers([...managementOffers, ...extraShields(13)]);
      const page = fixture.componentInstance;
      page.requestedPage.set(1);
      await settle();

      page.view.set('list');
      await settle();

      expect(page.page()).toBe(0);
      expect(lastListQuery().get('page')).toBe('0');
      expect(offerCards().length).toBe(10);
    });

    it('returns to the first page when a filter changes', async () => {
      await renderOffers([...managementOffers, ...extraShields(13)]);
      const page = fixture.componentInstance;

      page.requestedPage.set(1);
      await settle();
      expect(offerCards().length).toBe(4);

      page.statusFilter.set('ACTIVE');
      fixture.detectChanges();
      expect(page.page()).toBe(0);
      await settle();
      expect(lastListQuery().get('page')).toBe('0');

      page.requestedPage.set(1);
      page.selectedCategory.set('SHIELD');
      fixture.detectChanges();
      expect(page.page()).toBe(0);
      await settle();

      page.requestedPage.set(1);
      await settle();
      await typeSearch('escudo');
      expect(page.page()).toBe(0);
      expect(lastListQuery().get('page')).toBe('0');
    });

    it('keeps the pager on the last page that still exists when the list shrinks', async () => {
      await renderOffers([...managementOffers, ...extraShields(12)]);
      const page = fixture.componentInstance;
      page.statusFilter.set('ACTIVE');
      page.requestedPage.set(1);
      await settle();
      expect(page.page()).toBe(1);
      expect(offerCards().length).toBe(1);

      served = [managementOffers[0], ...extraShields(11)];
      page.catalog.reload();
      await settle();

      expect(page.page()).toBe(0);
      expect(offerCards().length).toBe(12);
      expect(element().querySelector('generic-pagination')).not.toBeNull();
    });
  });

  describe('quick toggle', () => {
    /** Accepts the pause confirmation the card asks before the request goes out. */
    function confirmPause(): void {
      fixture.detectChanges();
      buttonNamed('Pausar oferta')?.click();
      fixture.detectChanges();
    }

    it('pauses an active offer, keeping its current values, and reloads the catalog', async () => {
      await renderOffers();
      const toast = TestBed.inject(ToastService);
      const info = vi.spyOn(toast, 'info');
      menuEntry(cardOf('Escudo Arcano'), 'Pausar')?.click();
      confirmPause();

      const request = http.expectOne(`${CATALOG_URL}/101`);
      expect(request.request.method).toBe('PATCH');
      expect(request.request.body).toEqual({
        customName: 'Escudo Arcano',
        customDescription: 'Protege un intento.',
        coinPrice: 350,
        active: false,
      });

      // While the request is in flight the actions of that card wait.
      expect(toggleTrigger(cardOf('Escudo Arcano'))?.getAttribute('aria-disabled')).toBe('true');
      expect(buttonNamed('Editar', cardOf('Escudo Arcano'))?.disabled).toBe(true);
      expect(buttonNamed('Editar', cardOf('Vida extra'))?.disabled).toBe(false);

      served = [{ ...managementOffers[0], active: false }, ...managementOffers.slice(1)];
      request.flush({ ...managementOffers[0], active: false });
      fixture.detectChanges();
      await settle();

      expect(info).toHaveBeenCalledWith(
        '"Escudo Arcano" se sacó de la tienda. Los que ya la compraron la conservan.',
      );
      expect(cardOf('Escudo Arcano').textContent).toContain('Pausada');
      expect(toggleTrigger(cardOf('Escudo Arcano'))?.getAttribute('aria-disabled')).toBeNull();
    });

    it('asks for confirmation before pausing and leaves the offer untouched when cancelled', async () => {
      await renderOffers();
      menuEntry(cardOf('Escudo Arcano'), 'Pausar')?.click();
      fixture.detectChanges();

      const dialog = Array.from(element().querySelectorAll<HTMLElement>('generic-confirm-modal'))
        .map(item => item.textContent ?? '')
        .join(' ');
      expect(dialog).toContain('¿Pausar "Escudo Arcano"?');
      expect(dialog).toContain('saca de la tienda para los alumnos');
      http.expectNone(`${CATALOG_URL}/101`);

      buttonNamed('Cancelar')?.click();
      fixture.detectChanges();

      http.expectNone(`${CATALOG_URL}/101`);
      expect(menuEntry(cardOf('Escudo Arcano'), 'Pausar')).toBeDefined();
      expect(buttonNamed('Pausar oferta')).toBeUndefined();
    });

    it('reloads the status counts too, so the filter chips follow the change', async () => {
      await renderOffers();
      expect(filterLabels('Estado')).toContain('Activas (1)');
      menuEntry(cardOf('Escudo Arcano'), 'Pausar')?.click();
      confirmPause();
      served = [{ ...managementOffers[0], active: false }, ...managementOffers.slice(1)];
      http.expectOne(`${CATALOG_URL}/101`).flush({ ...managementOffers[0], active: false });
      fixture.detectChanges();
      await settle();

      expect(filterLabels('Estado')).toEqual([
        'Todas (3)',
        'Activas (0)',
        'Pausadas (2)',
        'Vencidas (1)',
      ]);
    });

    it('keeps the offer busy until the reloaded catalog reflects the change', async () => {
      await renderOffers();
      menuEntry(cardOf('Escudo Arcano'), 'Pausar')?.click();
      confirmPause();
      http.expectOne(`${CATALOG_URL}/101`).flush({ ...managementOffers[0], active: false });
      fixture.detectChanges();

      // The reload is still on its way: the offer must not accept a second, stale click.
      const reloads = http.match(isCatalogRead);
      expect(reloads.some(reload => isListRead(reload.request))).toBe(true);
      fixture.detectChanges();
      expect(toggleTrigger(cardOf('Escudo Arcano'))?.getAttribute('aria-disabled')).toBe('true');
      fixture.componentInstance.toggleOffer(101);
      http.expectNone(`${CATALOG_URL}/101`);

      served = [{ ...managementOffers[0], active: false }, ...managementOffers.slice(1)];
      reloads.forEach(answer);
      await settle();

      expect(toggleTrigger(cardOf('Escudo Arcano'))?.getAttribute('aria-disabled')).toBeNull();
    });

    it('reloads the catalog when the side panel closes, so a new or edited offer shows up', async () => {
      await renderOffers();
      expect(http.match(isCatalogRead).length).toBe(0);

      (fixture.componentInstance as unknown as { onEditorDeactivate(): void }).onEditorDeactivate();
      fixture.detectChanges();

      const reloads = http.match(isCatalogRead);
      expect(reloads.some(reload => isListRead(reload.request))).toBe(true);
      reloads.forEach(answer);
      await settle();
    });

    it('activates a paused offer with unlimited stock without re-sending its stock', async () => {
      await renderOffers();
      const success = vi.spyOn(TestBed.inject(ToastService), 'success');
      menuEntry(cardOf('Vida extra'), 'Activar')?.click();

      const request = http.expectOne(`${CATALOG_URL}/102`);
      expect(request.request.body).toEqual({
        customName: 'Vida extra',
        customDescription: 'Recupera una oportunidad.',
        coinPrice: 150,
        active: true,
      });
      request.flush({ ...managementOffers[1], active: true });
      fixture.detectChanges();
      await settle();

      expect(success).toHaveBeenCalledWith('"Vida extra" vuelve a estar en la tienda.');
    });

    it('does not offer the toggle on an expired offer', async () => {
      await renderOffers();

      const expired = cardOf('Potenciador de temporada');
      expect(menuEntry(expired, 'Pausar')).toBeUndefined();
      expect(menuEntry(expired, 'Activar')).toBeUndefined();
      expect(buttonNamed('Editar', expired)).toBeDefined();
    });

    it('reports the failure with a danger toast, frees the card and does not reload', async () => {
      await renderOffers();
      const error = vi.spyOn(TestBed.inject(ToastService), 'error');
      menuEntry(cardOf('Escudo Arcano'), 'Pausar')?.click();
      confirmPause();

      http
        .expectOne(`${CATALOG_URL}/101`)
        .flush(
          { status: 409, detail: 'La oferta cambió mientras la editabas.' },
          { status: 409, statusText: 'Conflict' },
        );
      fixture.detectChanges();
      await fixture.whenStable();

      expect(error).toHaveBeenCalledWith('La oferta cambió mientras la editabas.');
      expect(toggleTrigger(cardOf('Escudo Arcano'))?.getAttribute('aria-disabled')).toBeNull();
      http.expectNone(isCatalogRead);
    });
  });

  describe('AI credits packages', () => {
    /** An AI credits offer as tpi-market answers it. */
    function aiOffer(overrides: Partial<FakeOffer>): FakeOffer {
      return {
        id: 201,
        courseId: 'C1',
        templateId: 'tpl-ai-credits',
        itemType: 'AI_CREDITS',
        name: 'Créditos x5000',
        coinPrice: 250,
        totalStock: null,
        availableStock: null,
        unitsSold: 0,
        limitedStock: false,
        active: false,
        capacityPoolId: null,
        packagesAvailable: null,
        creditsQuantity: 5000,
        configuration: { effectSummary: 'Otorga 5000 créditos' },
        ...overrides,
      };
    }

    const pausedWithoutQuota = aiOffer({});
    const isPoolsList = (request: HttpRequest<unknown>): boolean =>
      request.method === 'GET' && request.url === POOLS_URL;

    afterEach(() => localStorage.clear());

    it('tells the packages left as the stock, "Agotado" at zero, and "Cupo de paquetes sin informar" when unknown', async () => {
      await renderOffers([
        aiOffer({
          id: 201,
          name: 'Con cupo',
          active: true,
          capacityPoolId: 'p-1',
          packagesAvailable: 3,
        }),
        aiOffer({
          id: 202,
          name: 'Sin paquetes',
          active: true,
          capacityPoolId: 'p-2',
          packagesAvailable: 0,
        }),
        aiOffer({ id: 203, name: 'Sin dato', active: true, capacityPoolId: 'p-3' }),
      ]);

      expect(cardOf('Con cupo').textContent).toContain('Quedan 3 paquetes');
      expect(cardOf('Sin paquetes').textContent).toContain('Agotado');
      expect(cardOf('Sin dato').textContent).toContain('Cupo de paquetes sin informar');
      expect(cardOf('Sin dato').textContent).not.toContain('Quedan');
    });

    it('marks a paused offer without a quota and offers to finish it, not the plain activation', async () => {
      await renderOffers([pausedWithoutQuota, managementOffers[1]]);

      expect(cardOf('Créditos x5000').textContent).toContain('Pausada · falta reservar el cupo');
      expect(buttonNamed('Terminar de publicar', cardOf('Créditos x5000'))).toBeDefined();
      expect(menuEntry(cardOf('Créditos x5000'), 'Activar')).toBeUndefined();
      // Another paused offer keeps its plain activation.
      expect(menuEntry(cardOf('Vida extra'), 'Activar')).toBeDefined();
      expect(buttonNamed('Terminar de publicar', cardOf('Vida extra'))).toBeUndefined();
    });

    it('does not mark a paused offer that has its quota, or when the backend does not say', async () => {
      await renderOffers([
        aiOffer({ id: 201, name: 'Con cupo', capacityPoolId: 'p-1', packagesAvailable: 3 }),
        aiOffer({ id: 202, name: 'Sin campo', capacityPoolId: undefined }),
      ]);

      expect(buttonNamed('Terminar de publicar')).toBeUndefined();
      expect(menuEntry(cardOf('Con cupo'), 'Activar')).toBeDefined();
      expect(menuEntry(cardOf('Sin campo'), 'Activar')).toBeDefined();
    });

    it('goes to the activation when LLM already holds the quota of the offer, reserving nothing', async () => {
      await renderOffers([pausedWithoutQuota]);
      const success = vi.spyOn(TestBed.inject(ToastService), 'success');

      buttonNamed('Terminar de publicar', cardOf('Créditos x5000'))?.click();
      fixture.detectChanges();
      http.expectOne(isPoolsList).flush({
        items: [{ capacityPoolId: 'p-1', offerId: '201' }],
        total: 1,
        limit: 200,
        offset: 0,
      });
      const activation = http.expectOne(`${CATALOG_URL}/201`);
      expect(activation.request.method).toBe('PATCH');
      expect(activation.request.body).toEqual({ active: true });
      served = [
        { ...pausedWithoutQuota, active: true, capacityPoolId: 'p-1', packagesAvailable: 40 },
      ];
      activation.flush(served[0]);
      await settle();

      http.expectNone(request => request.method === 'POST' && request.url === POOLS_URL);
      expect(success).toHaveBeenCalledWith('"Créditos x5000" vuelve a estar en la tienda.');
      expect(cardOf('Créditos x5000').textContent).toContain('Quedan 40 paquetes');
    });

    it('reserves the quota with a fresh key, from the packages this browser remembers, then activates', async () => {
      localStorage.setItem('tpi.market.ai-credits-packages.C1.201', '40');
      await renderOffers([pausedWithoutQuota]);

      buttonNamed('Terminar de publicar', cardOf('Créditos x5000'))?.click();
      fixture.detectChanges();
      http.expectOne(isPoolsList).flush({ items: [], total: 0, limit: 200, offset: 0 });
      const reserve = http.expectOne(
        request => request.method === 'POST' && request.url === POOLS_URL,
      );
      // The page spec has no case converter: the body is still in the camelCase the service sends.
      expect(reserve.request.body).toEqual({ offerId: '201', packageCredits: 5000, packages: 40 });
      expect(reserve.request.headers.get('Idempotency-Key')).toMatch(/^[0-9a-f-]{36}$/);
      reserve.flush({ capacity_pool_id: 'p-1', offer_id: '201' });

      const activation = http.expectOne(`${CATALOG_URL}/201`);
      expect(activation.request.body).toEqual({ active: true });
      activation.flush({});
    });

    it('asks how many packages when this browser lost them and a quota has to be reserved', async () => {
      await renderOffers([pausedWithoutQuota]);

      buttonNamed('Terminar de publicar', cardOf('Créditos x5000'))?.click();
      fixture.detectChanges();
      http.expectOne(isPoolsList).flush({ items: [], total: 0, limit: 200, offset: 0 });
      fixture.detectChanges();

      expect(text()).toContain('¿Cuántos paquetes querés reservar?');
      http.expectNone(request => request.method === 'POST' && request.url === POOLS_URL);

      const input = element().querySelector<HTMLInputElement>('.finish-prompt input');
      input!.value = '25';
      input!.dispatchEvent(new Event('input'));
      fixture.detectChanges();
      buttonNamed('Reservar y publicar')?.click();
      fixture.detectChanges();
      http.expectOne(isPoolsList).flush({ items: [], total: 0, limit: 200, offset: 0 });
      const reserve = http.expectOne(
        request => request.method === 'POST' && request.url === POOLS_URL,
      );
      expect(reserve.request.body).toEqual({ offerId: '201', packageCredits: 5000, packages: 25 });
      reserve.flush({ capacity_pool_id: 'p-1', offer_id: '201' });
      http.expectOne(`${CATALOG_URL}/201`).flush({});
    });

    it('does not accept an empty or invalid amount of packages', async () => {
      await renderOffers([pausedWithoutQuota]);
      buttonNamed('Terminar de publicar', cardOf('Créditos x5000'))?.click();
      fixture.detectChanges();
      http.expectOne(isPoolsList).flush({ items: [], total: 0, limit: 200, offset: 0 });
      fixture.detectChanges();

      buttonNamed('Reservar y publicar')?.click();
      fixture.detectChanges();

      expect(text()).toContain('La cantidad de paquetes tiene que ser un número entero');
      http.expectNone(isPoolsList);
    });

    it('says the quota could not be reserved and leaves the offer paused, ready to try again', async () => {
      localStorage.setItem('tpi.market.ai-credits-packages.C1.201', '40');
      await renderOffers([pausedWithoutQuota]);
      const error = vi.spyOn(TestBed.inject(ToastService), 'error');

      buttonNamed('Terminar de publicar', cardOf('Créditos x5000'))?.click();
      fixture.detectChanges();
      http.expectOne(isPoolsList).flush({ items: [], total: 0, limit: 200, offset: 0 });
      http
        .expectOne(request => request.method === 'POST' && request.url === POOLS_URL)
        .flush(
          { status: 409, code: 'credit_state_conflict' },
          { status: 409, statusText: 'Conflict' },
        );
      fixture.detectChanges();

      expect(error).toHaveBeenCalledWith(
        'No se pudo reservar el cupo. Revisá que el curso tenga créditos disponibles y la venta habilitada.',
      );
      http.expectNone(`${CATALOG_URL}/201`);
      expect(buttonNamed('Terminar de publicar', cardOf('Créditos x5000'))?.disabled).toBe(false);
    });

    it('shows no "Terminar de publicar" to a read-only professor', async () => {
      readOnlyProfessor.set(true);
      await renderOffers([pausedWithoutQuota]);

      expect(buttonNamed('Terminar de publicar')).toBeUndefined();
    });

    it('activates an AI credits offer that already has its pool with a plain patch, without asking LLM', async () => {
      await renderOffers([
        aiOffer({ id: 202, name: 'Con cupo', capacityPoolId: 'p-1', packagesAvailable: 3 }),
      ]);

      fixture.componentInstance.toggleOffer(202);
      fixture.detectChanges();

      http.expectNone(isPoolsList);
      const activation = http.expectOne(`${CATALOG_URL}/202`);
      expect(activation.request.method).toBe('PATCH');
      expect((activation.request.body as { active: boolean }).active).toBe(true);
      activation.flush({});
    });

    it('routes Activar on an AI credits offer without a pool through the resume flow', async () => {
      await renderOffers([aiOffer({ id: 202, name: 'Sin campo', capacityPoolId: undefined })]);

      fixture.componentInstance.toggleOffer(202);
      fixture.detectChanges();

      // The pools lookup comes first: nothing is patched until LLM answers.
      http.expectNone(`${CATALOG_URL}/202`);
      http.expectOne(isPoolsList).flush({
        items: [{ capacityPoolId: 'p-1', offerId: '202' }],
        total: 1,
        limit: 200,
        offset: 0,
      });

      const activation = http.expectOne(`${CATALOG_URL}/202`);
      expect(activation.request.method).toBe('PATCH');
      expect(activation.request.body).toEqual({ active: true });
      activation.flush({});
    });
  });

  describe('navigation', () => {
    it('routes editing with the internal id and publishing from the toolbar', async () => {
      await renderOffers();
      const navigation = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

      buttonNamed('Editar', cardOf('Escudo Arcano'))?.click();
      expect(navigation).toHaveBeenCalledWith(['/courses', 'C1', 'market', 'edit', 101]);

      expect(linkNamed('Publicar ítem')?.getAttribute('href')).toBe('/courses/C1/market/publish');
    });
  });

  describe('read-only', () => {
    it('lets a read-only professor see the catalog without publishing or editing', async () => {
      readOnlyProfessor.set(true);
      await renderOffers();

      expect(text()).toContain(
        'Estás viendo la vitrina como profesor de solo lectura. Solo el titular puede publicar o editar ofertas.',
      );
      expect(linkNamed('Publicar ítem')).toBeUndefined();
      expect(linkNamed('Metas colectivas')).toBeDefined();
      expect(offerCards().length).toBe(3);
      offerCards().forEach(card => expect(card.querySelector('button')).toBeNull());
      expect(text()).not.toContain('Curso cerrado');
    });

    it('says why the actions are missing when the course lookup failed, and retries it', async () => {
      contextFailed.set(true);
      contextResolved.set(false);
      await renderOffers();

      expect(text()).toContain('No pudimos cargar el curso');
      expect(text()).toContain(
        'Sin eso no sabemos si podés publicar, pausar o editar ofertas acá.',
      );
      buttonNamed('Reintentar', element().querySelector('.course-failed') ?? element())?.click();
      expect(retryCourse).toHaveBeenCalledTimes(1);
    });

    it('shows no lookup failure while the course answers', async () => {
      await renderOffers();

      expect(text()).not.toContain('No pudimos cargar el curso');
    });

    it('treats the cohort as read-only until its context resolves', async () => {
      contextResolved.set(false);
      await renderOffers();

      expect(linkNamed('Publicar ítem')).toBeUndefined();
      offerCards().forEach(card => expect(card.querySelector('button')).toBeNull());
      fixture.componentInstance.toggleOffer(101);
      http.expectNone(`${CATALOG_URL}/101`);

      contextResolved.set(true);
      fixture.detectChanges();

      expect(linkNamed('Publicar ítem')).toBeDefined();
      expect(menuEntry(cardOf('Escudo Arcano'), 'Pausar')).toBeDefined();
    });

    it('shows the closed notice and no actions when the course is closed', async () => {
      courseClosed.set(true);
      await renderOffers();

      expect(text()).toContain('Curso cerrado');
      expect(text()).toContain('no se pueden publicar ni editar ofertas');
      expect(linkNamed('Publicar ítem')).toBeUndefined();
      offerCards().forEach(card => expect(card.querySelector('button')).toBeNull());
      // The history stays visible.
      expect(offerCards().length).toBe(3);
    });

    it('does not navigate to publish or edit nor toggle when read-only', async () => {
      courseClosed.set(true);
      await renderOffers();
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate');

      fixture.componentInstance.goToPublish();
      fixture.componentInstance.editOffer(101);
      fixture.componentInstance.toggleOffer(101);

      expect(navigate).not.toHaveBeenCalled();
      http.expectNone(() => true);
    });

    it('offers no call to action on an empty vitrina', async () => {
      readOnlyProfessor.set(true);
      await renderOffers([]);

      expect(text()).toContain('Todavía no publicaste nada en la tienda');
      expect(linkNamed('Publicar en la tienda')).toBeUndefined();
    });
  });

  describe('load states', () => {
    it('shows the forbidden state instead of the generic callout on a 403', async () => {
      await renderAs('PROFESSOR');

      http
        .match(isCatalogRead)
        .forEach(request =>
          request.flush(
            { status: 403, detail: 'No estás asignado a esta cohorte.' },
            { status: 403, statusText: 'Forbidden' },
          ),
        );
      answerOverview();
      await fixture.whenStable();
      fixture.detectChanges();

      expect(text()).toContain('No tenés permisos para gestionar esta vitrina');
      expect(text()).not.toContain('No pudimos cargar el catálogo');
    });

    it('shows card skeletons while loading, never an empty vitrina', async () => {
      await renderAs('PROFESSOR');

      expect(element().querySelectorAll('.tpi-skeleton-card').length).toBe(12);
      // A busy ancestor would defer the loading announcement until loading ends.
      expect(element().querySelector('[role="status"]')?.closest('[aria-busy="true"]')).toBeNull();
      expect(
        element().querySelector('generic-skeleton')?.closest('[aria-busy="true"]'),
      ).not.toBeNull();
      expect(element().querySelector('[role="status"]')?.textContent?.trim()).toBe(
        'Cargando ofertas...',
      );
      expect(text()).not.toContain('Todavía no publicaste nada en la tienda');
      await settle();
    });

    it('keeps the error callout and retry on a 500', async () => {
      await renderAs('PROFESSOR');

      http
        .match(isCatalogRead)
        .forEach(request => request.flush({}, { status: 500, statusText: 'Server Error' }));
      answerOverview();
      await fixture.whenStable();
      fixture.detectChanges();

      expect(text()).toContain('No pudimos cargar el catálogo');

      buttonNamed('Reintentar')?.click();
      fixture.detectChanges();
      expect(text()).not.toContain('Todavía no publicaste nada en la tienda');

      await settle();

      expect(text()).not.toContain('No pudimos cargar el catálogo');
    });
  });
});
