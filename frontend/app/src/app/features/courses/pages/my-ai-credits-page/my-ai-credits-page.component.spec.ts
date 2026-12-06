import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';

import { BehaviorSubject } from 'rxjs';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { MyAiCreditsPageComponent, RANGE_APPLY_DELAY_MS } from './my-ai-credits-page.component';

const COHORT = '11111111-1111-4111-8111-111111111111';
const URL = '/api/llm/me/ai-consumption';
const HISTORY_URL = URL + '/history';

function amount(credits: string): { credits: string; exact_credits: string } {
  return { credits, exact_credits: credits + '.000' };
}
/** A student summary as llm-service answers GET /me/ai-consumption in the cosmetic mode. */
function summary(
  balance: Record<string, unknown> = {},
  usage: Record<string, unknown>[] | null = [
    { domain: 'tutor', used: amount('9000') },
    { domain: 'assistant', used: amount('2340') },
    { domain: 'agent', used: amount('1000') },
  ],
): Record<string, unknown> {
  return {
    course_cohort_id: COHORT,
    as_of: '2026-10-27T12:00:00Z',
    policy: { unit: 'CREDITS', version: 'CREDITS_V1', factor: '100000', exact_scale: 3 },
    balance: {
      allocated: amount('50000'),
      consumed: amount('12340'),
      reserved: amount('0'),
      available: amount('37660'),
      debt: amount('0'),
      commitment_shortfall: amount('0'),
      ...balance,
    },
    recorded_totals: {},
    financial_quality: { pending_attempts: 0 },
    availability: {
      scope: 'SYSTEM_PAID_ASSISTANCE',
      budget_mode: 'OFF',
      initialization_status: 'READY',
      status: 'NOT_ENFORCED',
    },
    physical_usage: {},
    ...(usage === null ? {} : { usage_by_category: usage }),
  };
}
/** One page of GET /me/ai-consumption/history. */
function historyPage(
  items: Record<string, unknown>[] = [],
  nextCursor: string | null = null,
): Record<string, unknown> {
  return {
    course_cohort_id: COHORT,
    view: 'MOVEMENTS',
    as_of: '2026-10-27T12:00:00Z',
    policy: {},
    items,
    coverage: {},
    next_cursor: nextCursor,
  };
}
function movement(
  id: string,
  direction: 'CREDIT' | 'DEBIT',
  credits: string,
  extra: { source?: string | null; domain?: string | null; kind?: string } = {},
): Record<string, unknown> {
  return {
    id,
    kind: extra.kind ?? (direction === 'CREDIT' ? 'ALLOCATION' : 'CONSUMPTION'),
    occurred_at: '2026-10-26T15:00:00Z',
    direction,
    posted_delta: amount(credits),
    reservation: null,
    quality: 'CALCULATED',
    late: false,
    related_attempt_id: null,
    domain: extra.domain ?? null,
    source: extra.source ?? null,
  };
}

describe('MyAiCreditsPageComponent', () => {
  let fixture: ReturnType<typeof TestBed.createComponent<MyAiCreditsPageComponent>>;
  let http: HttpTestingController;

  beforeEach(async () => {
    vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
    const part = {
      paramMap: new BehaviorSubject(convertToParamMap({ cohortId: COHORT })),
      snapshot: { paramMap: convertToParamMap({ cohortId: COHORT }) },
    };
    await TestBed.configureTestingModule({
      imports: [MyAiCreditsPageComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        { provide: ActivatedRoute, useValue: { ...part, pathFromRoot: [part] } },
        {
          provide: CohortContextFacade,
          useValue: {
            cohort: signal({ id: COHORT, aiEnabled: true }),
            isStudent: signal(true),
            canWrite: signal(false),
          },
        },
        { provide: TokenStoreService, useValue: { userId: signal('student') } },
      ],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(MyAiCreditsPageComponent);
  });
  afterEach(() => {
    vi.useRealTimers();
    http.verify({ ignoreCancelled: true });
  });

  function tick(): void {
    fixture.detectChanges();
    TestBed.inject(ApplicationRef).tick();
  }
  async function flushMicrotasks(): Promise<void> {
    for (let i = 0; i < 4; i++) {
      await Promise.resolve();
      tick();
    }
  }
  /** Answers the next history read with one page. */
  async function historyRead(
    page: Record<string, unknown>,
  ): Promise<ReturnType<HttpTestingController['expectOne']>> {
    await flushMicrotasks();
    const req = http.expectOne(r => r.url === HISTORY_URL);
    req.flush(page);
    await flushMicrotasks();
    return req;
  }
  async function load(
    body: Record<string, unknown> = summary(),
    history: Record<string, unknown> = historyPage(),
  ): Promise<void> {
    tick();
    http.expectOne(req => req.url === URL).flush(body);
    await historyRead(history);
    await fixture.whenStable();
    tick();
  }
  function host(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }
  function text(): string {
    return host().textContent?.replace(/\s+/g, ' ') ?? '';
  }

  it('loads one page of own credits and waits for navigation before asking for the next', async () => {
    tick();
    const own = http.expectOne(req => req.url === URL);
    expect(own.request.params.keys()).toEqual(['course_cohort_id']);
    own.flush(summary());
    const first = await historyRead(historyPage([movement('a', 'CREDIT', '50000')], 'next'));
    expect(first.request.params.get('limit')).toBe('10');
    expect(first.request.params.get('view')).toBe('MOVEMENTS');
    expect(first.request.params.has('student_id')).toBe(false);
    expect(first.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(fixture.componentInstance.movements().map(item => item.id)).toEqual(['a']);
    expect(host().querySelector('app-credit-movement-list')).not.toBeNull();
    expect(host().querySelector('.history .body')?.getAttribute('aria-busy')).toBe('false');
    http.expectNone(req => req.url === HISTORY_URL);
    fixture.componentInstance.goToPage(1);
    const second = await historyRead(historyPage([movement('b', 'DEBIT', '9000')]));
    expect(second.request.params.get('cursor')).toBe('next');
    expect(fixture.componentInstance.movements().map(item => item.id)).toEqual(['b']);
    expect(host().querySelector('.history .body')?.getAttribute('aria-busy')).toBe('false');
  });

  it('shows three numbers, "Tenés, Usaste, Recibiste", and nothing technical', async () => {
    await load();
    const stats = [...host().querySelectorAll('generic-stat')].map(stat =>
      stat.textContent?.replace(/\s+/g, ' ').trim(),
    );
    expect(stats).toEqual(['Tenés 37.660', 'Usaste 12.340', 'Recibiste 50.000']);
    expect(text()).not.toMatch(/Reservad|deuda|Deuda|contable|bloque|no va a responder|USD|tokens/);
    expect(host().querySelector('app-credit-availability')).toBeNull();
  });

  it('says 0 available and nothing more, without warnings nor blocked states', async () => {
    await load(summary({ available: amount('0'), consumed: amount('50000') }));
    expect(text()).toContain('Tenés 0');
    expect(host().querySelector('generic-callout')).toBeNull();
    expect(text()).not.toMatch(/sin créditos|no va a|bloque|limit/i);
  });

  it('charts what the credits were used on from usage_by_category, never from the history', async () => {
    await load(summary(), historyPage([movement('a', 'DEBIT', '1', { domain: 'tutor' })]));
    expect(text()).toContain('En qué usaste tus créditos');
    expect(fixture.componentInstance.usage()).toEqual([
      { label: 'Tutor', value: 9000 },
      { label: 'Agente de código', value: 2340 },
      { label: 'Mi cuaderno', value: 1000 },
    ]);
    expect(host().querySelector('generic-chart')).not.toBeNull();
  });

  it('says nothing was used yet when every category is 0, and leaves the chart out without the field', async () => {
    await load(
      summary({}, [
        { domain: 'tutor', used: amount('0') },
        { domain: 'assistant', used: amount('0') },
      ]),
    );
    expect(text()).toContain('Todavía no usaste créditos');
    expect(host().querySelector('generic-chart')).toBeNull();
    fixture.destroy();
    fixture = TestBed.createComponent(MyAiCreditsPageComponent);
    await load(summary({}, null));
    expect(text()).not.toContain('En qué usaste tus créditos');
  });

  it('names each movement by its source or AI feature', async () => {
    await load(
      summary(),
      historyPage([
        movement('1', 'CREDIT', '10000', { source: 'PROFESSOR' }),
        movement('2', 'CREDIT', '5000', { source: 'ADMIN' }),
        movement('3', 'CREDIT', '5000', { source: 'MARKET' }),
        movement('4', 'CREDIT', '1000', { source: 'INITIAL' }),
        movement('5', 'DEBIT', '2000', { domain: 'tutor' }),
        movement('6', 'DEBIT', '3000', { domain: 'assistant' }),
        movement('7', 'DEBIT', '1000', { domain: 'agent', kind: 'NOTEBOOK_CONSUMPTION' }),
      ]),
    );
    const titles = [...host().querySelectorAll('generic-list-item')].map(
      item =>
        item.getAttribute('ng-reflect-title') ??
        item.querySelector('[class*="title"]')?.textContent?.trim(),
    );
    for (const label of [
      'Te asignó el docente',
      'Recarga',
      'Compra en Mercado',
      'Asignación inicial',
      'Tutor',
      'Agente de código',
      'Mi cuaderno',
    ])
      expect(text()).toContain(label);
    expect(titles).toHaveLength(7);
    expect(text()).toContain('+10.000');
    expect(text()).toContain('-2.000');
  });

  it('pages the movements with the kit paginator, 10 at a time, and starts again on a new range', async () => {
    const many = Array.from({ length: 23 }, (_, i) =>
      movement(`m${i}`, 'DEBIT', '10', { domain: 'tutor' }),
    );
    await load(summary(), historyPage(many.slice(0, 10), 'page-2'));
    const page = fixture.componentInstance;
    expect(page.movements()).toHaveLength(10);
    expect(host().querySelector('generic-pagination')).not.toBeNull();
    expect(text()).not.toContain('Ver más');
    page.goToPage(1);
    await historyRead(historyPage(many.slice(10, 20), 'page-3'));
    page.goToPage(2);
    const last = await historyRead(historyPage(many.slice(20)));
    expect(last.request.params.get('cursor')).toBe('page-3');
    expect(page.movements()).toHaveLength(3);
    page.setRangeDay('from', '2026-10-01');
    page.setRangeDay('to', '2026-10-27');
    await new Promise(resolve => setTimeout(resolve, RANGE_APPLY_DELAY_MS + 20));
    tick();
    expect(page.page()).toBe(0);
    expect(page.movements()).toEqual([]);
    await historyRead(historyPage([]));
    expect(text()).toContain('No hay resultados con estos filtros');
  });

  it('continues past the old page limit without reading ahead', async () => {
    await load(summary(), historyPage([movement('head', 'DEBIT', '10')], 'c0'));
    const page = fixture.componentInstance;
    for (let index = 1; index <= 21; index++) {
      http.expectNone(req => req.url === HISTORY_URL);
      page.goToPage(index);
      const request = await historyRead(
        historyPage([movement('m' + index, 'DEBIT', '10')], 'c' + index),
      );
      expect(request.request.params.get('cursor')).toBe('c' + (index - 1));
    }
    expect(page.page()).toBe(21);
    expect(page.movements().map(item => item.id)).toEqual(['m21']);
  });

  it.each([403, 503])('tells a %s of the balance without the server detail', async status => {
    tick();
    http
      .expectOne(req => req.url === URL)
      .flush({ detail: 'PRIVATE' }, { status, statusText: 'Failure' });
    await historyRead(historyPage());
    await fixture.whenStable();
    tick();
    expect(text()).not.toContain('PRIVATE');
    expect(host().querySelector('app-error-state')).not.toBeNull();
  });

  it('reloads only the first page on a balance change while showing the newest movements', async () => {
    const first = movement('a', 'CREDIT', '50000');
    await load(summary(), historyPage([first], 'next'));
    vi.advanceTimersByTime(15_000);
    await flushMicrotasks();
    http.expectOne(req => req.url === URL).flush(summary());
    await flushMicrotasks();
    http.expectNone(req => req.url === HISTORY_URL);
    vi.advanceTimersByTime(15_000);
    await flushMicrotasks();
    http.expectOne(req => req.url === URL).flush(summary({ available: amount('37650') }));
    const refresh = await historyRead(
      historyPage([movement('new', 'DEBIT', '10'), first], 'new-cursor'),
    );
    expect(refresh.request.params.has('cursor')).toBe(false);
    expect(refresh.request.params.get('limit')).toBe('10');
    http.expectNone(req => req.url === HISTORY_URL);
    expect(fixture.componentInstance.movements().map(item => item.id)).toEqual(['new', 'a']);
  });

  it('uses the new cursor after reloading the head', async () => {
    await load(summary(), historyPage([movement('older', 'DEBIT', '10')], 'old-cursor'));
    const page = fixture.componentInstance;
    page.history.refreshLatest();
    await historyRead(historyPage([movement('new', 'DEBIT', '10')], 'fresh-cursor'));
    http.expectNone(req => req.url === HISTORY_URL);
    page.goToPage(1);
    const next = await historyRead(historyPage([movement('previous', 'DEBIT', '10')]));
    expect(next.request.params.get('cursor')).toBe('fresh-cursor');
    expect(page.movements().map(item => item.id)).toEqual(['previous']);
  });

  it('returns to the newest movements when the balance changes on an older page', async () => {
    await load(summary(), historyPage([movement('first', 'DEBIT', '10')], 'older'));
    const page = fixture.componentInstance;
    page.goToPage(1);
    await historyRead(historyPage([movement('second', 'DEBIT', '10')]));
    expect(page.page()).toBe(1);

    vi.advanceTimersByTime(15_000);
    await flushMicrotasks();
    http.expectOne(req => req.url === URL).flush(summary({ available: amount('37650') }));
    const head = await historyRead(
      historyPage([movement('newest', 'DEBIT', '10')], 'fresh-cursor'),
    );

    expect(head.request.params.has('cursor')).toBe(false);
    expect(page.page()).toBe(0);
    expect(page.movements().map(item => item.id)).toEqual(['newest']);
  });

  it('keeps the first page when the next page fails and retries the same cursor', async () => {
    const first = movement('a', 'CREDIT', '50000', { source: 'PROFESSOR' });
    await load(summary(), historyPage([first], 'next'));
    fixture.componentInstance.goToPage(1);
    await flushMicrotasks();
    http
      .expectOne(r => r.url === HISTORY_URL)
      .flush({}, { status: 503, statusText: 'Unavailable' });
    await flushMicrotasks();
    expect(text()).toContain('Te asignó el docente');
    const retry = host().querySelector<HTMLButtonElement>('.history .body generic-callout button');
    expect(retry?.textContent?.trim()).toBe('Reintentar');
    retry?.click();
    const recovered = await historyRead(historyPage([movement('b', 'DEBIT', '10')]));
    expect(recovered.request.params.get('cursor')).toBe('next');
    expect(fixture.componentInstance.page()).toBe(1);
    expect(host().querySelector('.history .body generic-callout')).toBeNull();
  });

  it('keeps the movements on screen when a new read of the history fails', async () => {
    await load(summary(), historyPage([movement('a', 'CREDIT', '50000', { source: 'PROFESSOR' })]));
    fixture.componentInstance.history.reload();
    await flushMicrotasks();
    http
      .expectOne(r => r.url === HISTORY_URL)
      .flush({ detail: 'x' }, { status: 503, statusText: 'Unavailable' });
    await flushMicrotasks();
    expect(text()).toContain('Te asignó el docente');
    expect(host().querySelector('.body generic-callout')).not.toBeNull();
  });
});
