import { I18nPort } from '../../../../core/i18n';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { signal } from '@angular/core';
import { provideRouter } from '@angular/router';
import { By } from '@angular/platform-browser';
import { vi } from 'vitest';

import { GenericSegmented } from '@2026-p4-fe/ui';

import { BreadcrumbService } from '../../../../core/layout/breadcrumb/breadcrumb.service';

import { CohortRole, CourseCohortItem } from '../../../courses/data-access/course-cohort.models';
import { CoursesService } from '../../../courses/data-access/courses.service';
import { AccountingService } from '../../../accounting/data-access/accounting.service';
import { MarketplaceService } from '../../data-access/marketplace.service';
import { CohortCatalogSummary } from '../../data-access/catalog-summary.models';
import { CatalogSummaryService } from '../../data-access/catalog-summary.service';
import { fakeHttpResource } from '../../../admin/slices/09-llm-providers/data-access/fake-resource.testing';
import {
  CatalogManageListPageComponent,
  STUDENT_HEADING,
  STUDENT_SUBTITLE,
} from './catalog-manage-list-page.component';

function cohort(overrides: Partial<CourseCohortItem> = {}): CourseCohortItem {
  return {
    id: 'c-1',
    courseBaseName: 'Programación IV',
    status: 'ACTIVE',
    startDate: '2026-03-01',
    endDate: '2026-07-31',
    professorRole: CohortRole.Professor,
    ...overrides,
  };
}

describe('CatalogManageListPageComponent', () => {
  let fixture: ComponentFixture<CatalogManageListPageComponent>;
  let getMyCohortsResource: ReturnType<typeof vi.fn>;

  // Throws on value() while in error, like the real httpResource.
  const fakeResource = fakeHttpResource<
    { content: CourseCohortItem[]; totalElements: number; totalPages: number } | undefined
  >(undefined);
  const mockValue = fakeResource.value;
  const mockIsLoading = fakeResource.isLoading;
  const mockError = fakeResource.error;
  const reloadSpy = fakeResource.reload;

  let summaryResource: ReturnType<typeof vi.fn>;
  const summaryValue = signal<CohortCatalogSummary[] | undefined>(undefined);
  const summaryLoading = signal(false);
  const summaryError = signal<unknown>(undefined);
  const fakeSummaryResource = {
    value: summaryValue.asReadonly(),
    isLoading: summaryLoading.asReadonly(),
    error: summaryError.asReadonly(),
    hasValue: (): boolean => summaryValue() !== undefined,
  };

  let catalog: ReturnType<typeof vi.fn>;

  function element(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  beforeEach(async () => {
    localStorage.clear();
    mockValue.set(undefined);
    mockIsLoading.set(false);
    mockError.set(undefined);
    reloadSpy.mockReset();
    getMyCohortsResource = vi.fn(() => fakeResource);
    summaryValue.set(undefined);
    summaryLoading.set(false);
    summaryError.set(undefined);
    summaryResource = vi.fn(() => fakeSummaryResource);
    catalog = vi.fn(() => ({ value: signal(undefined), error: signal(undefined) }));

    await TestBed.configureTestingModule({
      imports: [CatalogManageListPageComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        // app-page reads its back link from the breadcrumbs, whose real service needs HTTP.
        { provide: BreadcrumbService, useValue: { parent: signal(null) } },
        { provide: CoursesService, useValue: { getMyCohortsResource } },
        { provide: CatalogSummaryService, useValue: { summaryResource } },
        { provide: MarketplaceService, useValue: { catalogTotal: catalog } },
        {
          provide: AccountingService,
          useValue: { userAccounting: { value: signal(undefined), error: signal(undefined) } },
        },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(CatalogManageListPageComponent);
    fixture.detectChanges();
  });

  it('requests every status by passing a status function that resolves to ALL', () => {
    const statusArg = getMyCohortsResource.mock.calls[0]?.[0] as () => string;
    expect(statusArg()).toBe('ALL');
  });

  it('asks for the cohorts quietly: the page shows its own error state', () => {
    expect(getMyCohortsResource.mock.calls[0]?.[3]).toEqual({ quiet: true });
  });

  it('asks for the size picked in each view, from the first page', () => {
    const page = fixture.componentInstance;
    const sizeNow = (): number => (getMyCohortsResource.mock.calls[0]?.[2] as () => number)();
    expect(page.pageSizeOptions()).toEqual([12, 24, 48]);
    expect(sizeNow()).toBe(12);
    page.page.set(2);

    page.setPageSize(24);
    expect(sizeNow()).toBe(24);
    expect(page.page()).toBe(0);

    page.view.set('list');
    expect(page.pageSizeOptions()).toEqual([10, 20, 50]);
    expect(sizeNow()).toBe(10);
    page.setPageSize(20);
    expect(sizeNow()).toBe(20);
  });

  it('respects an explicit status input when provided', () => {
    fixture.componentRef.setInput('status', 'ACTIVE');
    fixture.detectChanges();

    const statusArg = getMyCohortsResource.mock.calls[0]?.[0] as () => string;
    expect(statusArg()).toBe('ACTIVE');
  });

  it('leaves enter mode to default to ACTIVE when the route sets no status', () => {
    fixture.componentRef.setInput('mode', 'enter');
    fixture.detectChanges();

    expect(fixture.componentInstance.cohortStatus()).toBe('ACTIVE');
  });

  describe('scope switch between the active and all cohorts', () => {
    function scopeButton(label: string): HTMLButtonElement | undefined {
      return Array.from(
        element().querySelectorAll<HTMLButtonElement>('generic-segmented button'),
      ).find(btn => btn.textContent?.includes(label));
    }

    function statusNow(): string {
      return (getMyCohortsResource.mock.calls[0]?.[0] as () => string)();
    }

    it('starts on "Activos" at the ACTIVE route and on "Todos" at the manage route', () => {
      expect(scopeButton('Todos')?.getAttribute('aria-pressed')).toBe('true');

      fixture.componentRef.setInput('status', 'ACTIVE');
      fixture.detectChanges();

      expect(scopeButton('Activos')?.getAttribute('aria-pressed')).toBe('true');
      expect(element().querySelector('generic-segmented')?.textContent).toContain('Activos');
    });

    it('switches in place, asking for the other status and going back to page 0', () => {
      fixture.componentRef.setInput('status', 'ACTIVE');
      fixture.detectChanges();
      fixture.componentInstance.page.set(2);

      scopeButton('Todos')?.click();
      fixture.detectChanges();

      expect(statusNow()).toBe('ALL');
      expect(fixture.componentInstance.page()).toBe(0);
    });

    it('does not show it in enter mode, which keeps only the view toggle', () => {
      fixture.componentRef.setInput('mode', 'enter');
      fixture.detectChanges();

      expect(element().querySelector('generic-segmented')).toBeNull();
      expect(element().querySelector('generic-view-toggle')).not.toBeNull();
    });

    it('lets the professor switch to all cohorts when none is active', () => {
      fixture.componentRef.setInput('status', 'ACTIVE');
      mockValue.set({ content: [], totalElements: 0, totalPages: 0 });
      fixture.detectChanges();

      const empty = element().querySelector('generic-empty-state');
      expect(empty?.textContent).toContain('No tenés cursos activos');
      empty?.querySelector('button')?.click();
      fixture.detectChanges();

      expect(statusNow()).toBe('ALL');
    });
  });

  it('switches between the card grid and the list layout', () => {
    mockValue.set({ content: [cohort()], totalElements: 1, totalPages: 1 });
    fixture.detectChanges();
    expect(element().querySelector('app-vitrina-card .vit-card')?.classList).not.toContain(
      'is-list',
    );

    element().querySelectorAll<HTMLButtonElement>('generic-view-toggle button')[1]?.click();
    fixture.detectChanges();

    expect(element().querySelector('app-vitrina-card .vit-card')?.classList).toContain('is-list');
  });

  it('falls back to manage mode when the route binds an undefined mode', () => {
    fixture.componentRef.setInput('mode', undefined);
    fixture.detectChanges();

    expect(fixture.componentInstance.pickerMode()).toBe('manage');
  });

  describe('enter mode', () => {
    beforeEach(() => {
      fixture.componentRef.setInput('mode', 'enter');
      fixture.detectChanges();
    });

    it('asks only for the active cohorts and never for a vitrina summary', () => {
      mockValue.set({ content: [cohort({ id: 'c-1' })], totalElements: 1, totalPages: 1 });
      fixture.detectChanges();

      const statusArg = getMyCohortsResource.mock.calls[0]?.[0] as () => string;
      expect(statusArg()).toBe('ACTIVE');
      const idsArg = summaryResource.mock.calls[0]?.[0] as () => string[];
      expect(idsArg()).toEqual([]);
    });

    it('renders one course card per cohort, leading to the course market', () => {
      mockValue.set({
        content: [cohort({ id: 'c-1' }), cohort({ id: 'c-2' })],
        totalElements: 2,
        totalPages: 1,
      });
      fixture.detectChanges();

      expect(element().querySelectorAll('app-shop-course-item app-vitrina-card').length).toBe(2);
      expect(element().querySelector('app-vitrina-card a')?.getAttribute('href')).toBe(
        '/courses/c-1/market',
      );
      expect(element().textContent).not.toContain('Gestionar vitrina');
    });

    it('asks the market catalog once per course, and only in this mode', () => {
      mockValue.set({
        content: [cohort({ id: 'c-1' }), cohort({ id: 'c-2' })],
        totalElements: 2,
        totalPages: 1,
      });
      fixture.detectChanges();

      expect(catalog).toHaveBeenCalledTimes(2);
    });

    it('titles the page as Tienda, without the old market badge', () => {
      fixture.componentRef.setInput('heading', STUDENT_HEADING);
      fixture.componentRef.setInput('subtitle', STUDENT_SUBTITLE);
      fixture.detectChanges();

      expect(element().querySelector('generic-title')?.textContent?.trim()).toBe('Tienda');
      expect(element().querySelector('generic-subtitle')?.textContent?.trim()).toBe(
        'Cada curso tiene su propia vitrina y sus propias monedas. Elegí dónde querés gastar.',
      );
      expect(element().textContent).not.toContain('MERCADO DEL ALUMNO');
      expect(element().querySelector('generic-badge')).toBeNull();
    });

    it('does not show the Economía section nav: the market is no longer one of its tabs', () => {
      expect(element().querySelector('nav[aria-label="Secciones de Economía"]')).toBeNull();
    });

    it('switches between the cards and the list view', () => {
      mockValue.set({ content: [cohort()], totalElements: 1, totalPages: 1 });
      fixture.detectChanges();
      const grid = element().querySelector('.vit-list');
      expect(grid?.getAttribute('data-view')).toBe('cards');
      expect(element().querySelector('app-vitrina-card article')?.classList).not.toContain(
        'is-list',
      );

      element().querySelectorAll<HTMLButtonElement>('generic-view-toggle button')[1]?.click();
      fixture.detectChanges();

      expect(grid?.getAttribute('data-view')).toBe('list');
      expect(element().querySelector('app-vitrina-card article')?.classList).toContain('is-list');
    });

    it('names the items "cursos", not "cohortes", in its loading and pagination texts', () => {
      mockIsLoading.set(true);
      fixture.detectChanges();
      expect(element().querySelector('[aria-busy="true"]')?.getAttribute('aria-label')).toBe(
        'Cargando tus cursos',
      );

      mockIsLoading.set(false);
      mockValue.set({ content: [cohort()], totalElements: 13, totalPages: 2 });
      fixture.detectChanges();
      expect(element().querySelector('generic-pagination')?.textContent).toContain('13 cursos');
    });

    it('strictly filters out non-active cohorts (drafts, archived) even if returned by the backend', () => {
      mockValue.set({
        content: [
          cohort({ id: 'c-1', courseBaseName: 'Curso Activo', status: 'ACTIVE' }),
          cohort({ id: 'c-2', courseBaseName: 'Curso Borrador', status: 'DRAFT' }),
          cohort({ id: 'c-3', courseBaseName: 'Curso Archivado', status: 'ARCHIVED' }),
        ],
        totalElements: 3,
        totalPages: 1,
      });
      fixture.detectChanges();

      const cards = element().querySelectorAll('app-shop-course-item');
      expect(cards.length).toBe(1);
      expect(cards[0]?.textContent).toContain('Curso Activo');
      expect(element().textContent).not.toContain('Curso Borrador');
      expect(element().textContent).not.toContain('Curso Archivado');
    });

    it('announces each loading outcome through one status region that stays mounted', () => {
      const status = (): Element | null =>
        element().querySelector('.visually-hidden[role="status"]');

      mockIsLoading.set(true);
      fixture.detectChanges();
      const region = status();
      expect(region?.textContent?.trim()).toBe('Cargando tus cursos');

      mockIsLoading.set(false);
      mockValue.set({
        content: [cohort({ id: 'c-1' }), cohort({ id: 'c-2' })],
        totalElements: 2,
        totalPages: 1,
      });
      fixture.detectChanges();
      expect(status()).toBe(region);
      expect(region?.textContent?.trim()).toBe('2 cursos');

      mockValue.set({ content: [], totalElements: 0, totalPages: 0 });
      fixture.detectChanges();
      expect(region?.textContent?.trim()).toBe('No tenés cursos activos');

      mockError.set(new Error('network'));
      fixture.detectChanges();
      expect(region?.textContent?.trim()).toBe('No pudimos cargar tus cursos');
    });

    it('lays the loading placeholders out like the view the results will use', () => {
      element().querySelectorAll<HTMLButtonElement>('generic-view-toggle button')[1]?.click();
      mockIsLoading.set(true);
      fixture.detectChanges();

      const loading = element().querySelector('[aria-busy="true"]');
      expect(loading?.classList).toContain('vit-list');
      expect(loading?.getAttribute('data-view')).toBe('list');
    });

    it('explains how to get a course when the user has none', () => {
      mockValue.set({ content: [], totalElements: 0, totalPages: 0 });
      fixture.detectChanges();

      expect(element().textContent).toContain('No tenés cursos activos');
      expect(element().querySelector('a[href="/roadmap/student"]')).not.toBeNull();
    });
  });

  it('shows skeleton cards in a grid marked aria-busy while loading', () => {
    mockIsLoading.set(true);
    fixture.detectChanges();

    const loadingGrid = element().querySelector('[aria-busy="true"]');
    expect(loadingGrid).not.toBeNull();
    expect(loadingGrid?.querySelectorAll('generic-skeleton').length).toBe(12);
    expect(element().querySelector('app-shop-course-item')).toBeNull();
  });

  it('keeps the cards of the previous page, marked busy, while the next page loads', () => {
    mockValue.set({ content: [cohort({ id: 'c-1' })], totalElements: 21, totalPages: 3 });
    fixture.detectChanges();

    // A new page makes the resource drop its value while it loads.
    mockValue.set(undefined);
    mockIsLoading.set(true);
    fixture.detectChanges();

    expect(element().querySelector('generic-skeleton')).toBeNull();
    expect(element().querySelectorAll('app-vitrina-card').length).toBe(1);
    expect(element().querySelector('.vit-list[role="region"]')?.getAttribute('aria-busy')).toBe(
      'true',
    );
  });

  it('shows an error state with a Reintentar action that reloads the list', () => {
    mockError.set(new Error('network'));
    fixture.detectChanges();

    const emptyState = element().querySelector('generic-empty-state');
    expect(emptyState?.textContent).toContain('No pudimos cargar tus cursos');

    const retry = element().querySelector<HTMLButtonElement>('generic-empty-state button');
    retry?.click();
    expect(reloadSpy).toHaveBeenCalledTimes(1);
  });

  it('shows an empty state with a CTA to /courses when there are no cohorts', () => {
    mockValue.set({ content: [], totalElements: 0, totalPages: 0 });
    fixture.detectChanges();

    const emptyState = element().querySelector('generic-empty-state');
    expect(emptyState).not.toBeNull();
    const cta = element().querySelector('a[href="/courses"]');
    expect(cta).not.toBeNull();
  });

  it('renders one card per cohort', () => {
    mockValue.set({
      content: [cohort({ id: 'c-1' }), cohort({ id: 'c-2' })],
      totalElements: 2,
      totalPages: 1,
    });
    fixture.detectChanges();

    expect(element().querySelectorAll('app-vitrina-card').length).toBe(2);
  });

  it('leaves the professor picker as it was: no economy nav, no market requests', () => {
    mockValue.set({ content: [cohort()], totalElements: 1, totalPages: 1 });
    fixture.detectChanges();

    expect(element().querySelector('nav[aria-label="Secciones de Economía"]')).toBeNull();
    expect(element().querySelector('app-shop-course-item')).toBeNull();
    expect(element().querySelector('generic-segmented')).not.toBeNull();
    expect(element().querySelector('.cohorts-section')?.getAttribute('aria-live')).toBe('polite');
    expect(catalog).not.toHaveBeenCalled();
  });

  it('lists active cohorts first, then drafts, then archived', () => {
    mockValue.set({
      content: [
        cohort({ id: 'archived', courseBaseName: 'Archivada', status: 'ARCHIVED' }),
        cohort({ id: 'draft', courseBaseName: 'Borrador', status: 'DRAFT' }),
        cohort({ id: 'active', courseBaseName: 'Activa', status: 'ACTIVE' }),
      ],
      totalElements: 3,
      totalPages: 1,
    });
    fixture.detectChanges();

    const names = Array.from(element().querySelectorAll('app-vitrina-card .vit-name')).map(node =>
      node.textContent?.trim(),
    );
    expect(names).toEqual(['Activa', 'Borrador', 'Archivada']);
  });

  it('sets the heading in the UI font, not the pixel font', () => {
    const h1 = element().querySelector('generic-title, h1') ?? element();

    expect(getComputedStyle(h1).fontFamily).not.toContain('--font-retro');
  });

  it('gives the scope switch the small size of the kit, lighter next to the view toggle', () => {
    const scope = fixture.debugElement
      .query(By.directive(GenericSegmented))
      .injector.get(GenericSegmented);

    expect(scope.size()).toBe('sm');
  });

  it('shows the management heading by default and the one given by the route data', () => {
    expect(element().querySelector('generic-title, h1')?.textContent).toContain('Tienda');

    fixture.componentRef.setInput('heading', 'Tienda');
    fixture.componentRef.setInput('subtitle', 'Elegí una cohorte para abrir su vitrina.');
    fixture.detectChanges();

    expect(element().querySelector('generic-title, h1')?.textContent).toContain('Tienda');
    expect(element().querySelector('generic-subtitle')?.textContent).toContain(
      'Elegí una cohorte para abrir su vitrina.',
    );
  });

  describe('vitrina summary', () => {
    beforeEach(() => {
      mockValue.set({
        content: [cohort({ id: 'c-1' }), cohort({ id: 'c-2', courseBaseName: 'Programación III' })],
        totalElements: 2,
        totalPages: 1,
      });
      fixture.detectChanges();
    });

    function summaryText(index: number): string {
      const cards = element().querySelectorAll('app-vitrina-card');
      return cards[index]?.querySelector('.vit-stock')?.textContent ?? '';
    }

    it('asks for the summary of every cohort of the page in one resource', () => {
      expect(summaryResource).toHaveBeenCalledTimes(1);
      const idsArg = summaryResource.mock.calls[0]?.[0] as () => string[];
      expect(idsArg()).toEqual(['c-1', 'c-2']);
    });

    it('keeps the summary block empty while it loads', () => {
      summaryLoading.set(true);
      fixture.detectChanges();

      expect(summaryText(0).trim()).toBe('');
    });

    it('shows each card its own figures, and a dash for a cohort left out', () => {
      summaryValue.set([
        { courseId: 'c-1', activeOffers: 3, inactiveOffers: 1, lastUpdatedAt: null },
      ]);
      fixture.detectChanges();

      expect(summaryText(0)).toContain('3 ofertas activas');
      expect(summaryText(0)).toContain('1 pausada');
      expect(summaryText(1)).toContain('—');
    });

    it('keeps the list and its actions when the summary fails', () => {
      summaryError.set(new Error('market down'));
      fixture.detectChanges();

      expect(element().querySelectorAll('app-vitrina-card').length).toBe(2);
      expect(summaryText(0)).toContain('—');
      expect(
        element().querySelectorAll('app-vitrina-card .vit-name a[aria-describedby]').length,
      ).toBe(2);
    });
  });

  it('shows pagination even when there is a single page', () => {
    mockValue.set({ content: [cohort()], totalElements: 1, totalPages: 1 });
    fixture.detectChanges();

    expect(element().querySelector('generic-pagination')).not.toBeNull();
  });

  it('translates the pagination summary and accessible names when the language changes', async () => {
    mockValue.set({ content: [cohort()], totalElements: 21, totalPages: 3 });
    fixture.detectChanges();

    const i18n = TestBed.inject(I18nPort);
    const translate = i18n.t.bind(i18n);
    vi.spyOn(i18n, 't').mockImplementation((key, params) => {
      switch (key) {
        case 'marketplace.misc.list.nounCohorts':
          return 'cohorts';
        case 'common.pagination.nav':
          return 'Pagination of';
        case 'common.pagination.page':
          return 'Page';
        default:
          return translate(key, params);
      }
    });
    await i18n.setLang('en');
    fixture.detectChanges();

    const pagination = element().querySelector('generic-pagination');
    expect(pagination?.textContent).toContain('21 cohorts');
    expect(pagination?.querySelector('nav')?.getAttribute('aria-label')).toBe(
      'Pagination of cohorts',
    );
    expect(pagination?.querySelector('[aria-current="page"]')?.getAttribute('aria-label')).toBe(
      'Page 1',
    );
  });

  it('advances and retreats the page signal within bounds via next/prev', () => {
    mockValue.set({
      content: [cohort()],
      totalElements: 21,
      totalPages: 3,
    });
    fixture.detectChanges();

    const pageArg = getMyCohortsResource.mock.calls[0]?.[1] as () => number;
    expect(pageArg()).toBe(0);

    const nextButton = element().querySelector<HTMLButtonElement>(
      'generic-pagination button[aria-label="Página siguiente"]',
    );
    nextButton?.click();
    fixture.detectChanges();
    expect(pageArg()).toBe(1);

    const prevButton = element().querySelector<HTMLButtonElement>(
      'generic-pagination button[aria-label="Página anterior"]',
    );
    prevButton?.click();
    fixture.detectChanges();
    expect(pageArg()).toBe(0);

    prevButton?.click();
    fixture.detectChanges();
    expect(pageArg()).toBe(0);
  });
});
