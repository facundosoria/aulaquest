import { untracked } from '@angular/core';
import { HttpErrorResponse, HttpResourceRef } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';

import { I18nPort } from '../../../../../../core/i18n/i18n.port';
import { provideSwitchableI18n } from '../../../../../../core/i18n/i18n-testing';

import {
  LISTED_DOMAINS,
  DomainDetail,
  DomainsConsumption,
} from '../../data-access/ai-consumption.models';
import { AiConsumptionService } from '../../data-access/ai-consumption.service';
import { DomainsRankingPageComponent } from './domains-ranking-page.component';

function createMockResource<T>(data: T | null, error: unknown): HttpResourceRef<T | undefined> {
  return {
    value: () => {
      if (error) {
        throw new Error('Resource is currently in an error state');
      }
      return data ?? undefined;
    },
    hasValue: () => !error && data !== null && data !== undefined,
    isLoading: () => false,
    error: () => error,
    reload: () => false,
    status: () => (error ? 'error' : 'resolved'),
  } as unknown as HttpResourceRef<T | undefined>;
}

const MOCK_DOMAINS_DATA: DomainsConsumption = {
  period: { from: '2026-10-01', to: '2026-10-10' },
  includeNonAi: false,
  estimated: true,
  items: [
    {
      domain: 'tutor',
      calls: 1000,
      tokensIn: 40000,
      tokensOut: 15000,
      costUsd: '70.0000',
      avgCostPerCallUsd: '0.0700',
      errors: 0,
      errorRatePct: '0.00',
    },
    {
      domain: 'evaluator',
      calls: 500,
      tokensIn: 20000,
      tokensOut: 10000,
      costUsd: '30.0000',
      avgCostPerCallUsd: '0.0600',
      errors: 2,
      errorRatePct: '0.40',
    },
  ],
};

const MOCK_DETAIL: DomainDetail = {
  domain: 'tutor',
  calls: 1000,
  tokensIn: 40000,
  tokensOut: 15000,
  costUsd: '70.0000',
  avgCostPerCallUsd: '0.0700',
  errors: 0,
  errorRatePct: '0.00',
  period: { from: '2026-10-01', to: '2026-10-10' },
  includeNonAi: false,
  estimated: true,
  latencyMs: { p50: 100, p95: 250 },
  models: [],
};

describe('DomainsRankingPageComponent', () => {
  let harness: RouterTestingHarness;
  let mockService: Partial<AiConsumptionService>;
  let currentResponse: DomainsConsumption | null = MOCK_DOMAINS_DATA;
  let currentError: unknown = null;

  beforeEach(() => {
    currentResponse = MOCK_DOMAINS_DATA;
    currentError = null;

    mockService = {
      domainsResource: (): HttpResourceRef<DomainsConsumption | undefined> =>
        createMockResource(currentResponse, currentError),
      domainDetailResource: (): HttpResourceRef<DomainDetail | undefined> =>
        createMockResource(MOCK_DETAIL, null),
    };

    TestBed.configureTestingModule({
      imports: [DomainsRankingPageComponent],
      providers: [
        provideRouter([
          { path: 'admin/ai-consumption/domains', component: DomainsRankingPageComponent },
          { path: 'admin/ai-consumption/domains/:domain', children: [] },
        ]),
        provideSwitchableI18n(),
        { provide: AiConsumptionService, useValue: mockService },
      ],
    });
    const i18n = TestBed.inject(I18nPort);
    const translate = i18n.t.bind(i18n);
    // Production t() translates once without tracking the active language.
    i18n.t = (key, params): string => untracked(() => translate(key, params));
  });

  it('renders ranking title, help-hint, search and table by default', async () => {
    harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/admin/ai-consumption/domains', DomainsRankingPageComponent);

    const host = harness.routeNativeElement!;
    expect(host.textContent).toContain('Consumo por funcionalidad');
    const help = host.querySelector<HTMLButtonElement>('app-help-hint button[aria-haspopup]');
    expect(help?.getAttribute('aria-label')).toBe('Ayuda: Consumo por funcionalidad');
    expect(help?.closest('h1, legend, label, [role="heading"]')).toBeNull();
    expect(host.querySelector('.page-subtitle')).toBeNull();
    expect(host.textContent).not.toContain('Atribución del gasto de IA');
    expect(host.querySelector('app-estimated-amounts-note')).toBeNull();
    expect(host.querySelector('generic-search-field')).not.toBeNull();

    const table = host.querySelector('app-domains-ranking-table');
    expect(table).not.toBeNull();
    // The share chart lives in the month summary, not here.
    expect(host.querySelector('app-domain-cost-ranking')).toBeNull();
    expect(host.querySelector('app-domains-ranking-cards')).toBeNull();
  });

  it('initializes filters from route query parameters or defaults to 1 week', async () => {
    harness = await RouterTestingHarness.create();
    const component = await harness.navigateByUrl(
      '/admin/ai-consumption/domains',
      DomainsRankingPageComponent,
    );

    // Default to one week
    expect(component.from()).toBe(component.defaultFrom);
    expect(component.to()).toBe(component.today);
    expect(component.viewMode()).toBe('list');

    await harness.navigateByUrl(
      '/admin/ai-consumption/domains?from=2026-09-01&to=2026-09-30&view=cards',
      DomainsRankingPageComponent,
    );

    expect(component.from()).toBe('2026-09-01');
    expect(component.to()).toBe('2026-09-30');
    expect(component.viewMode()).toBe('cards');

    const host = harness.routeNativeElement!;
    expect(host.querySelector('app-domains-ranking-cards')).not.toBeNull();
    expect(host.querySelector('app-domains-ranking-table')).toBeNull();
  });

  it('navigates merging query parameters on filter changes and view mode change', async () => {
    harness = await RouterTestingHarness.create();
    const component = await harness.navigateByUrl(
      '/admin/ai-consumption/domains?from=2026-10-01',
      DomainsRankingPageComponent,
    );

    const router = TestBed.inject(Router);

    component.onViewModeChange('cards');
    await harness.fixture.whenStable();
    expect(router.url).toContain('from=2026-10-01');
    expect(router.url).toContain('view=cards');

    component.onToChange('2026-10-15');
    await harness.fixture.whenStable();
    expect(router.url).toContain('to=2026-10-15');
  });

  it('opens the detail page of a domain, keeping the period, filters and view', async () => {
    harness = await RouterTestingHarness.create();
    const component = await harness.navigateByUrl(
      '/admin/ai-consumption/domains?from=2026-10-01&to=2026-10-07&view=cards',
      DomainsRankingPageComponent,
    );
    const router = TestBed.inject(Router);

    component.openDetail('tutor');
    await harness.fixture.whenStable();

    expect(router.url).toBe(
      '/admin/ai-consumption/domains/tutor?from=2026-10-01&to=2026-10-07&view=cards',
    );
  });

  it('carries the typed search term to the detail page', async () => {
    harness = await RouterTestingHarness.create();
    const component = await harness.navigateByUrl(
      '/admin/ai-consumption/domains',
      DomainsRankingPageComponent,
    );
    const router = TestBed.inject(Router);

    component.searchTerm.set(' tut ');
    component.openDetail('tutor');
    await harness.fixture.whenStable();

    expect(router.url).toBe(
      `/admin/ai-consumption/domains/tutor?from=${component.defaultFrom}&to=${component.today}&q=tut`,
    );
  });

  it('openDetail_fromTheDefaultWeek_writesThatWeekSoTheDetailMeasuresTheSameDays', async () => {
    // GIVEN the list on its default period: the URL has no dates
    harness = await RouterTestingHarness.create();
    const component = await harness.navigateByUrl(
      '/admin/ai-consumption/domains',
      DomainsRankingPageComponent,
    );
    const router = TestBed.inject(Router);

    // WHEN
    component.openDetail('tutor');
    await harness.fixture.whenStable();

    // THEN the detail gets the week of the list, not the default of the service
    expect(router.url).toBe(
      `/admin/ai-consumption/domains/tutor?from=${component.defaultFrom}&to=${component.today}`,
    );
  });

  it('callsNote_besideTheRanking_saysItCountsCallsNotTheAttemptsOfACourse', async () => {
    // GIVEN
    harness = await RouterTestingHarness.create();

    // WHEN
    await harness.navigateByUrl('/admin/ai-consumption/domains', DomainsRankingPageComponent);

    // THEN
    const note = harness.routeNativeElement!.querySelector('.measure-note');
    expect(note?.textContent).toContain('«Llamadas»');
    expect(note?.textContent).toContain('«Intentos»');
  });

  it('ignores a domain the service does not measure', async () => {
    harness = await RouterTestingHarness.create();
    const component = await harness.navigateByUrl(
      '/admin/ai-consumption/domains',
      DomainsRankingPageComponent,
    );
    const router = TestBed.inject(Router);

    component.openDetail('unknown');
    await harness.fixture.whenStable();

    expect(router.url).toBe('/admin/ai-consumption/domains');
  });

  it('lists every domain: the ones with usage first, the rest in zero', async () => {
    harness = await RouterTestingHarness.create();
    const component = await harness.navigateByUrl(
      '/admin/ai-consumption/domains',
      DomainsRankingPageComponent,
    );

    const domains = component.items().map(item => item.domain);
    expect(domains.length).toBe(LISTED_DOMAINS.length);
    expect(domains.slice(0, 2)).toEqual(['tutor', 'evaluator']);
    expect(new Set(domains)).toEqual(new Set(LISTED_DOMAINS));
    expect(
      component
        .items()
        .slice(2)
        .every(item => item.calls === 0),
    ).toBe(true);
    expect(component.usedItems().length).toBe(2);
  });

  it('renders a row for every domain on the first page, including the ones without calls', async () => {
    harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/admin/ai-consumption/domains', DomainsRankingPageComponent);

    // GIVEN ten functionalities and twenty per page: they all fit, so there is no pager
    const text = harness.routeNativeElement!.textContent;
    expect(text).toContain('Búsqueda en el material');
    // Without calls, the chat moderator and the personalized challenges are not listed either.
    expect(text).not.toContain('Moderador del chat');
    expect(text).not.toContain('Desafíos personalizados');
    expect(text).toContain('Plataforma');
    expect(harness.routeNativeElement!.querySelector('generic-pagination')).toBeNull();
    // Calls without a functionality are a bucket, not a functionality: no row while it has none.
    expect(text).not.toContain('Sin funcionalidad informada');
  });

  it('keeps the empty state when no domain had calls, instead of ten rows in zero', async () => {
    currentResponse = { ...MOCK_DOMAINS_DATA, items: [] };
    harness = await RouterTestingHarness.create();
    const component = await harness.navigateByUrl(
      '/admin/ai-consumption/domains',
      DomainsRankingPageComponent,
    );

    expect(component.usedItems().length).toBe(0);
    expect(harness.routeNativeElement!.textContent).toContain('No hay consumo registrado');
    expect(harness.routeNativeElement!.textContent).not.toContain('Clasificador del tutor');
  });

  it('renders empty state when there are no domain items', async () => {
    currentResponse = { ...MOCK_DOMAINS_DATA, items: [] };
    harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/admin/ai-consumption/domains', DomainsRankingPageComponent);

    const host = harness.routeNativeElement!;
    expect(host.textContent).toContain('No hay consumo registrado');
  });

  it('renders error state with retry button when service fails', async () => {
    currentResponse = null;
    currentError = new HttpErrorResponse({
      status: 503,
      error: { error: 'dependency_unavailable' },
    });
    harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/admin/ai-consumption/domains', DomainsRankingPageComponent);

    const host = harness.routeNativeElement!;
    expect(host.textContent).toContain('No se pudo cargar el consumo');
    expect(host.textContent).toContain('El servicio de IA no responde en este momento.');
    expect(host.querySelector('generic-button')).not.toBeNull();
  });

  it('clamps to date to avoid inverted range in URL when from change exceeds current to', async () => {
    harness = await RouterTestingHarness.create();
    const component = await harness.navigateByUrl(
      '/admin/ai-consumption/domains?from=2026-04-01&to=2026-04-10',
      DomainsRankingPageComponent,
    );

    const router = TestBed.inject(Router);
    component.onFromChange('2026-04-20');
    await harness.fixture.whenStable();

    expect(router.url).toContain('from=2026-04-20');
    expect(router.url).toContain('to=2026-04-20');
    expect(component.filters().to).toBe('2026-04-20');
  });

  it('filters items reactively when user types in search field', async () => {
    harness = await RouterTestingHarness.create();
    const component = await harness.navigateByUrl(
      '/admin/ai-consumption/domains',
      DomainsRankingPageComponent,
    );

    expect(component.filteredItems().length).toBe(LISTED_DOMAINS.length);

    component.onSearchChange('tutor');
    expect(component.filteredItems().map(item => item.domain)).toEqual(['tutor', 'evaluator']);

    component.onSearchChange('inexistente');
    expect(component.filteredItems().length).toBe(0);

    component.onSearchChange('');
    expect(component.filteredItems().length).toBe(LISTED_DOMAINS.length);
  });
  it('goes back to the first page when the search changes', async () => {
    harness = await RouterTestingHarness.create();
    const component = await harness.navigateByUrl(
      '/admin/ai-consumption/domains?page=1',
      DomainsRankingPageComponent,
    );
    // Five per page leaves a second page for the ten functionalities
    component.pageSize.set(5);
    expect(component.page()).toBe(1);

    // "a" still matches more than five domains: it must show the first five, not the leftover
    component.onSearchChange('a');
    await harness.fixture.whenStable();

    expect(TestBed.inject(Router).url).not.toContain('page=');
    expect(component.page()).toBe(0);
  });

  it('reapplies the same search to translated labels when the language changes', async () => {
    harness = await RouterTestingHarness.create();
    const component = await harness.navigateByUrl(
      '/admin/ai-consumption/domains',
      DomainsRankingPageComponent,
    );
    component.onSearchChange('plataforma');
    expect(component.filteredItems().map(item => item.domain)).toEqual(['platform']);

    await TestBed.inject(I18nPort).setLang('en');
    expect(component.filteredItems()).toEqual([]);

    await TestBed.inject(I18nPort).setLang('es');
    expect(component.filteredItems().map(item => item.domain)).toEqual(['platform']);
  });

  it('countsTheCoursesWithoutAi_soNoCallOfTheOrganizationIsHidden', async () => {
    harness = await RouterTestingHarness.create();
    const component = await harness.navigateByUrl(
      '/admin/ai-consumption/domains',
      DomainsRankingPageComponent,
    );

    expect(component.filters().includeNonAi).toBe(true);
    expect(harness.routeNativeElement!.textContent).toContain('Incluye los cursos sin IA.');
  });
});
