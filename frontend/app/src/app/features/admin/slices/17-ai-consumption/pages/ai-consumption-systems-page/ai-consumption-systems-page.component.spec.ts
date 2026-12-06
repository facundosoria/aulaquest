import { HttpErrorResponse } from '@angular/common/http';
import { ResourceRef, signal, untracked } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';

import { I18nPort } from '../../../../../../core/i18n/i18n.port';
import { provideSwitchableI18n } from '../../../../../../core/i18n/i18n-testing';

import {
  AI_DOMAINS,
  AiDomain,
  ConsumptionFilters,
  DomainDetail,
} from '../../data-access/ai-consumption.models';
import { AiConsumptionService } from '../../data-access/ai-consumption.service';
import { DomainDetailOutcome } from '../../data-access/systems-aggregate';
import { AiConsumptionSystemsPageComponent } from './ai-consumption-systems-page.component';

const URL = '/admin/ai-consumption/systems';

function detail(domain: AiDomain, calls: number): DomainDetail {
  return {
    domain,
    calls,
    tokensIn: calls * 100,
    tokensOut: calls * 40,
    costUsd: '1.0000',
    avgCostPerCallUsd: '0.1000',
    errors: 0,
    errorRatePct: '0.00',
    period: { from: '2026-10-16', to: '2026-10-23' },
    includeNonAi: false,
    estimated: true,
    latencyMs: { p50: calls ? 800 : 0, p95: calls ? 2100 : 0 },
    models: calls
      ? [
          {
            providerKey: 'openai',
            model: 'gpt-4o-mini',
            calls,
            tokensIn: calls * 100,
            tokensOut: calls * 40,
            costUsd: '1.0000',
            errors: 0,
          },
        ]
      : [],
  };
}

/** Every domain loaded; only tutor had calls. */
const ALL_LOADED: DomainDetailOutcome[] = AI_DOMAINS.map(domain => ({
  domain,
  detail: detail(domain, domain === 'tutor' ? 10 : 0),
}));

const failure = (domain: AiDomain): DomainDetailOutcome => ({
  domain,
  error: new HttpErrorResponse({ status: 500, statusText: 'Server Error' }),
});

describe('AiConsumptionSystemsPageComponent', () => {
  const outcomes = signal<DomainDetailOutcome[] | undefined>(ALL_LOADED);
  let reloads = 0;
  let askedFilters: (() => ConsumptionFilters | undefined) | undefined;

  async function render(
    url = URL,
  ): Promise<{ host: HTMLElement; page: AiConsumptionSystemsPageComponent }> {
    const harness = await RouterTestingHarness.create();
    const page = await harness.navigateByUrl(url, AiConsumptionSystemsPageComponent);
    harness.detectChanges();
    return { host: harness.routeNativeElement!, page };
  }

  async function open(url = URL): Promise<HTMLElement> {
    return (await render(url)).host;
  }

  beforeEach(() => {
    outcomes.set(ALL_LOADED);
    reloads = 0;
    askedFilters = undefined;
    const service: Partial<AiConsumptionService> = {
      allDomainDetailsResource: filters => {
        askedFilters = filters;
        return {
          value: () => outcomes(),
          hasValue: () => outcomes() !== undefined,
          isLoading: () => outcomes() === undefined,
          error: () => undefined,
          reload: () => {
            reloads++;
            return true;
          },
        } as unknown as ResourceRef<readonly DomainDetailOutcome[] | undefined>;
      },
    };
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          { path: 'admin/ai-consumption/systems', component: AiConsumptionSystemsPageComponent },
        ]),
        provideSwitchableI18n(),
        { provide: AiConsumptionService, useValue: service },
      ],
    });
    const i18n = TestBed.inject(I18nPort);
    const translate = i18n.t.bind(i18n);
    i18n.t = (key, params): string => untracked(() => translate(key, params));
  });

  it('systemsPage_loaded_showsTheHeadingWithItsHelpBesideItAndNoSubtitle', async () => {
    // GIVEN / WHEN
    const host = await open();

    // THEN
    const heading = host.querySelector('[role="heading"][aria-level="1"]');
    const help = host.querySelector<HTMLButtonElement>('app-help-hint button[aria-haspopup]');
    expect(heading?.textContent?.trim()).toBe('Sistemas');
    expect(help?.getAttribute('aria-label')).toBe('Ayuda: Sistemas');
    expect(help?.closest('h1, [role="heading"]')).toBeNull();
    expect(host.querySelector('.page-subtitle, generic-subtitle')).toBeNull();
  });

  it('systemsPage_loaded_showsTokensByProviderModelsAndLatencyWithoutPeopleData', async () => {
    // GIVEN / WHEN
    const host = await open();

    // THEN
    // Each block explains itself with its own info button, so no line of notes is left on the page.
    expect(host.querySelector('app-estimated-amounts-note')).toBeNull();
    expect(host.querySelectorAll('.blocks app-help-hint').length).toBe(3);
    expect(host.querySelector('app-provider-tokens')?.textContent).toContain(
      'Tokens por proveedor',
    );
    expect(host.querySelector('app-domain-models-table')?.textContent).toContain('gpt-4o-mini');
    const latency = host.querySelector('app-domain-latency')?.textContent ?? '';
    expect(latency).toContain('Latencia por dominio (p50 / p95)');
    expect(latency).toContain('Tutor');
    expect(latency).not.toContain('RAG');
    expect(host.querySelector('generic-callout[tone="danger"]')).toBeNull();
    expect(host.textContent).not.toMatch(/alumno|docente|curso/i);
  });

  it('systemsPage_oneDomainFails_keepsTheRestAndOffersARetry', async () => {
    // GIVEN
    outcomes.set(ALL_LOADED.map(outcome => (outcome.domain === 'rag' ? failure('rag') : outcome)));

    // WHEN
    const host = await open();
    const callout = host.querySelector('generic-callout');
    callout?.querySelector<HTMLButtonElement>('generic-button button')?.click();

    // THEN
    expect(callout?.textContent).toContain('Faltan dominios');
    expect(callout?.textContent).toContain('Búsqueda en el material');
    expect(reloads).toBe(1);
    expect(host.querySelector('app-domain-latency')).not.toBeNull();
  });

  it('systemsPage_everyDomainFails_showsTheErrorStateInstead', async () => {
    // GIVEN
    outcomes.set(AI_DOMAINS.map(domain => failure(domain)));

    // WHEN
    const host = await open();

    // THEN
    expect(host.querySelector('[role="alert"]')?.textContent).toContain(
      'No se pudo cargar el consumo',
    );
    expect(host.querySelector('app-domain-latency')).toBeNull();
  });

  it('systemsPage_noCallsInThePeriod_showsTheEmptyState', async () => {
    // GIVEN
    outcomes.set(AI_DOMAINS.map(domain => ({ domain, detail: detail(domain, 0) })));

    // WHEN
    const host = await open();

    // THEN
    expect(host.textContent).toContain('Sin consumo en este período');
    expect(host.querySelector('app-provider-tokens')).toBeNull();
  });

  it('systemsPage_periodInTheUrl_asksForItAndMovesToWhenFromPassesIt', async () => {
    // GIVEN
    const { page } = await render(`${URL}?from=2026-10-01&to=2026-10-05`);
    const router = TestBed.inject(Router);

    // WHEN
    const asked = askedFilters?.();
    page.onFromChange('2026-10-07');
    await new Promise(resolve => setTimeout(resolve));

    // THEN
    expect(asked).toEqual({ from: '2026-10-01', to: '2026-10-05', includeNonAi: false });
    expect(router.url).toBe(`${URL}?from=2026-10-07&to=2026-10-07`);
  });
});
