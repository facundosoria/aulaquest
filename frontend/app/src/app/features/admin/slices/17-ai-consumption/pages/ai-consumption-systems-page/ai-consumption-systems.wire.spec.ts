import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { caseConverterInterceptor } from '../../../../../../core/interceptors/case-converter.interceptor';
import { AI_DOMAINS, AiDomain } from '../../data-access/ai-consumption.models';
import { AiConsumptionSystemsPageComponent } from './ai-consumption-systems-page.component';

/** One model's consumption in snake_case as T07 answers it. */
interface WireModelConsumption {
  provider_key: string;
  model: string;
  calls: number;
  tokens_in: number;
  tokens_out: number;
  cost_usd: string;
  errors: number;
}

/** Detail of one domain in snake_case as T07 answers it under /api/llm/admin/consumption/domains/{domain}. */
interface WireDomainDetail {
  domain: string;
  calls: number;
  tokens_in: number;
  tokens_out: number;
  cost_usd: string;
  avg_cost_per_call_usd: string;
  errors: number;
  error_rate_pct: string;
  period: { from: string; to: string };
  include_non_ai: boolean;
  estimated: boolean;
  latency_ms: { p50: number; p95: number };
  models: WireModelConsumption[];
}

/** Creates a domain detail response on the wire; defaults to zero calls. */
function wireDomainDetail(
  domain: string,
  calls = 0,
  overrides: Partial<WireDomainDetail> = {},
): WireDomainDetail {
  const base: WireDomainDetail = {
    domain,
    calls,
    tokens_in: calls * 100,
    tokens_out: calls * 40,
    cost_usd: calls > 0 ? '1.5000' : '0.0000',
    avg_cost_per_call_usd: calls > 0 ? '0.1500' : '0.0000',
    errors: 0,
    error_rate_pct: '0.00',
    period: { from: '2026-10-17', to: '2026-10-24' },
    include_non_ai: false,
    estimated: true,
    latency_ms: { p50: calls > 0 ? 450 : 0, p95: calls > 0 ? 1200 : 0 },
    models:
      calls > 0
        ? [
            {
              provider_key: 'openai',
              model: 'gpt-4o-mini',
              calls,
              tokens_in: calls * 100,
              tokens_out: calls * 40,
              cost_usd: '1.5000',
              errors: 0,
            },
          ]
        : [],
  };
  return { ...base, ...overrides };
}

/**
 * Cross-testing of S3-21 (Bruno) from the wire to the screen: the "Systems" tab with the real
 * AiConsumptionService and caseConverterInterceptor, fed with snake_case responses from the
 * llm-service (T07). Component unit tests mock allDomainDetailsResource, leaving unverified
 * that the 13 domain requests in snake_case aggregate tokens by provider and latency percentiles.
 */
describe('AiConsumptionSystemsPageComponent systems metrics from the wire (S3-21)', () => {
  let fixture: ComponentFixture<AiConsumptionSystemsPageComponent>;
  let httpTesting: HttpTestingController;

  async function renderWith(
    responses: Partial<Record<AiDomain, WireDomainDetail | { error: number }>> = {},
  ): Promise<void> {
    TestBed.configureTestingModule({
      imports: [AiConsumptionSystemsPageComponent],
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        provideRouter([]),
        provideSpanishI18n(),
      ],
    });
    httpTesting = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(AiConsumptionSystemsPageComponent);
    fixture.detectChanges();

    for (const domain of AI_DOMAINS) {
      const req = httpTesting.expectOne(request =>
        request.url.startsWith(`/api/llm/admin/consumption/domains/${domain}`),
      );
      const resp = responses[domain] ?? wireDomainDetail(domain, 0);
      if ('error' in resp) {
        req.flush(
          { message: 'Internal Server Error' },
          { status: resp.error, statusText: 'Error' },
        );
      } else {
        req.flush(resp);
      }
    }

    await TestBed.inject(ApplicationRef).whenStable();
    fixture.detectChanges();
  }

  afterEach(() => {
    httpTesting.verify();
  });

  it('render_backendResponsesWithMultipleProviders_aggregatesTokensAndLatenciesFromWire', async () => {
    // GIVEN: wire responses in snake_case for two domains with calls and different providers
    await renderWith({
      tutor: wireDomainDetail('tutor', 10, {
        latency_ms: { p50: 800, p95: 2100 },
        models: [
          {
            provider_key: 'openai',
            model: 'gpt-4o-mini',
            calls: 10,
            tokens_in: 1000,
            tokens_out: 400,
            cost_usd: '1.4000',
            errors: 0,
          },
        ],
      }),
      agent: wireDomainDetail('agent', 5, {
        latency_ms: { p50: 500, p95: 1400 },
        models: [
          {
            provider_key: 'anthropic',
            model: 'claude-3-5-sonnet',
            calls: 5,
            tokens_in: 2500,
            tokens_out: 500,
            cost_usd: '3.0000',
            errors: 0,
          },
        ],
      }),
    });

    // WHEN
    const host = fixture.nativeElement as HTMLElement;

    // THEN: provider tokens section is rendered and aggregated from snake_case wire fields
    const providerHeader = host.querySelector('app-provider-tokens h2');
    expect(providerHeader?.textContent?.trim()).toBe('Tokens por proveedor');

    const providerRows = [...host.querySelectorAll('app-provider-tokens .row:not(.head)')].map(
      row => row.textContent?.replace(/\s+/g, ' ').trim() ?? '',
    );
    expect(providerRows.length).toBe(2);
    // Anthropic has 2500 in + 500 out = 3000 tokens (sorted first due to highest tokens)
    expect(providerRows[0]).toContain('anthropic');
    expect(providerRows[0]).toContain('3.000');
    // OpenAI has 1000 in + 400 out = 1400 tokens
    expect(providerRows[1]).toContain('openai');
    expect(providerRows[1]).toContain('1.400');

    // AND: latency percentiles are rendered for domains with calls, formatted with p50 and p95
    const latencyHeader = host.querySelector('app-domain-latency h2');
    expect(latencyHeader?.textContent?.trim()).toBe('Latencia por dominio (p50 / p95)');

    const latencyRows = [...host.querySelectorAll('app-domain-latency .row:not(.head)')].map(
      row => row.textContent?.replace(/\s+/g, ' ').trim() ?? '',
    );
    expect(latencyRows.length).toBe(2);
    expect(latencyRows[0]).toContain('Tutor');
    expect(latencyRows[0]).toContain('800');
    expect(latencyRows[0]).toContain('2.100');

    expect(latencyRows[1]).toContain('Asistente del cuaderno');
    expect(latencyRows[1]).toContain('500');
    expect(latencyRows[1]).toContain('1.400');

    // AND: no partial failure callout is shown
    expect(host.querySelector('generic-callout[tone="danger"]')).toBeNull();
  });

  it('render_oneDomainReturnsServerError_showsDangerCalloutAndRetainsRemainingData', async () => {
    // GIVEN: 1 domain fails with HTTP 500 while another succeeds with calls
    await renderWith({
      tutor: { error: 500 },
      agent: wireDomainDetail('agent', 5, {
        latency_ms: { p50: 500, p95: 1400 },
        models: [
          {
            provider_key: 'anthropic',
            model: 'claude-3-5-sonnet',
            calls: 5,
            tokens_in: 2500,
            tokens_out: 500,
            cost_usd: '3.0000',
            errors: 0,
          },
        ],
      }),
    });

    // WHEN
    const host = fixture.nativeElement as HTMLElement;

    // THEN: danger callout informs about the failed domain
    const callout = host.querySelector('generic-callout[tone="danger"]');
    expect(callout).not.toBeNull();
    expect(callout?.textContent).toContain('Tutor');

    // AND: successful domains are still displayed without blanking the screen
    const providerRows = [...host.querySelectorAll('app-provider-tokens .row:not(.head)')].map(
      row => row.textContent?.replace(/\s+/g, ' ').trim() ?? '',
    );
    expect(providerRows.length).toBe(1);
    expect(providerRows[0]).toContain('anthropic');

    const latencyRows = [...host.querySelectorAll('app-domain-latency .row:not(.head)')].map(
      row => row.textContent?.replace(/\s+/g, ' ').trim() ?? '',
    );
    expect(latencyRows.length).toBe(1);
    expect(latencyRows[0]).toContain('Asistente del cuaderno');
  });

  it('render_allDomainsReturnZeroCalls_showsEmptyState', async () => {
    // GIVEN: all 13 domains succeed but have 0 calls
    await renderWith({});

    // WHEN
    const host = fixture.nativeElement as HTMLElement;

    // THEN: empty state is shown instead of charts or tables
    expect(host.querySelector('generic-empty-state')).not.toBeNull();
    expect(host.querySelector('app-provider-tokens')).toBeNull();
    expect(host.querySelector('app-domain-latency')).toBeNull();
  });
});
