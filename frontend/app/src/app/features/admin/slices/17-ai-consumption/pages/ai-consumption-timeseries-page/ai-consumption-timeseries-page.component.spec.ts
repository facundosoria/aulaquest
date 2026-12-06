import { provideHttpClient, withInterceptors } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { caseConverterInterceptor } from '../../../../../../core/interceptors/case-converter.interceptor';

import { AI_CONSUMPTION_API_BASE } from '../../data-access/ai-consumption.service';
import { AiConsumptionTimeseriesPageComponent } from './ai-consumption-timeseries-page.component';

/** Body exactly as llm-service sends it (snake_case), from its `timeseries-week.json` example. */
const WEEK_BODY = {
  granularity: 'week',
  timezone: 'UTC',
  domain: null,
  period: { from: '2026-10-01', to: '2026-10-10' },
  include_non_ai: false,
  estimated: true,
  points: [
    {
      period_start: '2026-09-28',
      period_end: '2026-10-04',
      cost_usd: '1.8000',
      calls: 150,
      tokens_in: 70000,
      tokens_out: 24000,
      is_partial: false,
    },
    {
      period_start: '2026-10-05',
      period_end: '2026-10-11',
      cost_usd: '3.2000',
      calls: 262,
      tokens_in: 113200,
      tokens_out: 37400,
      is_partial: true,
    },
  ],
};

/** The same weeks inside a range that covers them whole. */
const WHOLE_WEEKS_BODY = { ...WEEK_BODY, period: { from: '2026-09-28', to: '2026-10-11' } };

/** URL of the timeseries endpoint of the base service. */
const TIMESERIES_URL = `/api${AI_CONSUMPTION_API_BASE}/timeseries`;

const ZERO_BODY = {
  ...WEEK_BODY,
  points: WEEK_BODY.points.map(point => ({
    ...point,
    cost_usd: '0.0000',
    calls: 0,
    tokens_in: 0,
    tokens_out: 0,
  })),
};

/** Twelve whole weeks, from 2026-07-20 to 2026-10-11: one page of twelve. */
const TWELVE_WEEKS_BODY = {
  ...WEEK_BODY,
  period: { from: '2026-07-20', to: '2026-10-11' },
  points: Array.from({ length: 12 }, (_, index) => {
    const start = new Date(Date.UTC(2026, 6, 20 + index * 7));
    const end = new Date(Date.UTC(2026, 6, 26 + index * 7));
    return {
      ...WEEK_BODY.points[0],
      period_start: start.toISOString().slice(0, 10),
      period_end: end.toISOString().slice(0, 10),
      cost_usd: `${index + 1}.0000`,
      is_partial: false,
    };
  }),
};

/** Fifteen whole weeks, from 2026-07-06 to 2026-10-11: a page of twelve and a page of three. */
const FIFTEEN_WEEKS_BODY = {
  ...WEEK_BODY,
  period: { from: '2026-07-06', to: '2026-10-11' },
  points: Array.from({ length: 15 }, (_, index) => {
    const start = new Date(Date.UTC(2026, 6, 6 + index * 7));
    const end = new Date(Date.UTC(2026, 6, 12 + index * 7));
    return {
      ...WEEK_BODY.points[0],
      period_start: start.toISOString().slice(0, 10),
      period_end: end.toISOString().slice(0, 10),
      cost_usd: `${index + 1}.0000`,
      is_partial: false,
    };
  }),
};

/** A range that ends after today (2026-10-12): the last week has not come yet. */
const FUTURE_WEEKS_BODY = {
  ...WEEK_BODY,
  period: { from: '2026-10-05', to: '2026-10-25' },
  points: [
    { ...WEEK_BODY.points[1], period_start: '2026-10-12', period_end: '2026-10-18' },
    {
      ...WEEK_BODY.points[0],
      period_start: '2026-10-19',
      period_end: '2026-10-25',
      cost_usd: '0.0000',
      calls: 0,
      tokens_in: 0,
      tokens_out: 0,
    },
  ],
};

/** Previous range, asked by months: only its total cost is read. */
const PREVIOUS_BODY = {
  ...WEEK_BODY,
  granularity: 'month',
  points: [{ ...WEEK_BODY.points[0], cost_usd: '4.0000', is_partial: false }],
};

describe('AiConsumptionTimeseriesPageComponent', () => {
  let fixture: ComponentFixture<AiConsumptionTimeseriesPageComponent> | undefined;
  let http: HttpTestingController;
  let router: Router;

  const page = (): AiConsumptionTimeseriesPageComponent => fixture!.componentInstance;
  const host = (): HTMLElement => fixture!.nativeElement as HTMLElement;
  const text = (): string => host().textContent ?? '';

  /** Requests of the shown range; the one of the previous range ends before it starts. */
  function pending(): TestRequest[] {
    const to = page().to();
    return http.match(req => req.url === TIMESERIES_URL && req.params.get('to') === to);
  }

  function previousPending(): TestRequest[] {
    const to = page().to();
    return http.match(req => req.url === TIMESERIES_URL && req.params.get('to') !== to);
  }

  function lastRequest(): TestRequest {
    const requests = pending();
    expect(requests.length).toBeGreaterThan(0);
    return requests[requests.length - 1];
  }

  /** Runs the effects and renders. Never awaits stability: a pending request keeps the app unstable. */
  async function settle(): Promise<void> {
    TestBed.tick();
    await new Promise(resolve => setTimeout(resolve));
    fixture!.detectChanges();
  }

  /**
   * Lets the answered request reach the view. The comparison request is answered first: a pending
   * request keeps the app unstable.
   */
  async function afterResponse(previous: object = PREVIOUS_BODY): Promise<void> {
    // The comparison is asked only once the current series has arrived.
    await settle();
    previousPending().forEach(request => request.flush(previous));
    await fixture!.whenStable();
    fixture!.detectChanges();
  }

  async function respond(body: object, previous: object = PREVIOUS_BODY): Promise<void> {
    await settle();
    lastRequest().flush(body);
    await afterResponse(previous);
  }

  async function fail(status: number, body: object): Promise<void> {
    await settle();
    lastRequest().flush(body, { status, statusText: 'Error' });
    await afterResponse();
  }

  /**
   * Opens the screen on a URL. The screen of a previous `create` is destroyed first and its
   * cancelled requests dropped, so only one component is alive and `http.verify()` sees only the
   * requests of this one.
   */
  async function create(url = '/'): Promise<void> {
    fixture?.destroy();
    http.match(() => true);
    await router.navigateByUrl(url);
    fixture = TestBed.createComponent(AiConsumptionTimeseriesPageComponent);
    fixture.detectChanges();
  }

  // --- The filters, used through the template of app-timeseries-filters, as the admin does. ---

  const filters = (): HTMLElement => host().querySelector('app-timeseries-filters')!;

  function pickGranularity(label: string): void {
    const select = filters().querySelector<HTMLSelectElement>('generic-select.granularity select')!;
    const option = Array.from(select.options).find(item => item.textContent?.trim() === label);
    expect(option).toBeDefined();
    select.value = option!.value;
    select.dispatchEvent(new Event('change'));
  }

  /** Opens the searchable domain picker and clicks the option of that domain. */
  function pickDomain(value: string): void {
    const label = page()
      .domainOptions()
      .find(option => option.value === value)!.label;
    filters().querySelector<HTMLInputElement>('app-searchable-select.domain input')!.click();
    fixture!.detectChanges();
    Array.from(
      filters().querySelectorAll<HTMLElement>('app-searchable-select.domain [role="option"]'),
    )
      .find(option => option.textContent?.trim() === label)!
      .click();
  }

  /** Types a date in "Desde" (0) or "Hasta" (1). */
  function typeDate(field: 0 | 1, value: string): void {
    const input = filters().querySelectorAll<HTMLInputElement>('input[type="date"]')[field];
    input.value = value;
    input.dispatchEvent(new Event('input'));
  }

  const summaryText = (): string =>
    host().querySelector('app-timeseries-summary')?.textContent ?? '';

  beforeEach(async () => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-10-12T15:00:00Z'));
    TestBed.configureTestingModule({
      imports: [AiConsumptionTimeseriesPageComponent],
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        provideRouter([]),
        provideSpanishI18n(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    router = TestBed.inject(Router);
    fixture = undefined;
    await create();
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  it('opens with weeks of the last three months, for every domain', async () => {
    await settle();
    const params = lastRequest().request.params;

    expect(params.get('granularity')).toBe('week');
    expect(params.get('from')).toBe('2026-08-01');
    expect(params.get('to')).toBe('2026-10-12');
    expect(params.get('include_non_ai')).toBe('false');
    expect(params.has('domain')).toBe(false);
  });

  it('asks the previous range only after the current one has arrived, not alongside it', async () => {
    await settle();
    expect(previousPending()).toHaveLength(0);

    lastRequest().flush(WEEK_BODY);
    await settle();
    const [previous] = previousPending();

    expect(previous.request.params.get('from')).toBe('2026-05-20');
    expect(previous.request.params.get('to')).toBe('2026-07-31');
    expect(previous.request.params.get('granularity')).toBe('month');
  });

  it('shows a loading status while the first request is pending', async () => {
    await settle();

    const status = host().querySelector('app-consumption-state [role="status"]');
    expect(status?.textContent?.trim()).toBe('Cargando el consumo de IA…');
    expect(status?.querySelector('generic-skeleton')).not.toBeNull();
    expect(host().querySelector('.results')?.getAttribute('aria-busy')).toBe('true');
  });

  it('names the page with a level 1 heading and the chart with a level 2 one', async () => {
    await settle();

    const page = host().querySelector('#h-timeseries [role="heading"]');
    expect(page?.getAttribute('aria-level')).toBe('1');
    expect(host().querySelectorAll('[aria-level="1"]').length).toBe(1);
  });

  it('leads with the totals of the range and the change against the previous one', async () => {
    await respond(WEEK_BODY);

    const summary = summaryText();
    expect(summary).toContain('Costo total');
    expect(summary).toContain('US$ 5,00');
    expect(summary).toContain('+25 % frente a 20/05/2026–31/07/2026');
    expect(summary).toContain('412');
    expect(summary).toContain('US$ 0,0121');
  });

  it('says when the previous range had no cost to compare against', async () => {
    await respond(WEEK_BODY, ZERO_BODY);

    expect(text()).toContain('Sin consumo en 20/05/2026–31/07/2026 para comparar');
  });

  describe('comparison with the previous range', () => {
    const retryComparisonButton = (): HTMLButtonElement | undefined =>
      Array.from(host().querySelectorAll<HTMLButtonElement>('.retry-comparison button')).find(
        button => button.textContent?.includes('Reintentar la comparación'),
      );

    /** Answers the series, then fails the request of the previous range. */
    async function failComparison(): Promise<void> {
      await settle();
      lastRequest().flush(WEEK_BODY);
      await settle();
      previousPending().forEach(request =>
        request.flush(
          { status: 503, error: 'dependency_unavailable' },
          { status: 503, statusText: 'Error' },
        ),
      );
      await fixture!.whenStable();
      fixture!.detectChanges();
    }

    it('says the comparison failed instead of "Sin comparación", and offers to retry it', async () => {
      await failComparison();

      expect(summaryText()).toContain('No se pudo cargar el período anterior para comparar.');
      expect(summaryText()).not.toContain('Sin comparación');
      expect(summaryText()).toContain('US$ 5,00');
      expect(retryComparisonButton()).toBeDefined();
    });

    it('asks only the previous range again when the admin retries the comparison', async () => {
      await failComparison();

      retryComparisonButton()!.click();
      await settle();
      expect(pending()).toHaveLength(0);
      const [previous] = previousPending();
      previous.flush(PREVIOUS_BODY);
      await fixture!.whenStable();
      fixture!.detectChanges();

      expect(summaryText()).toContain('+25 % frente a 20/05/2026–31/07/2026');
      expect(retryComparisonButton()).toBeUndefined();
    });

    it('keeps the last comparison while new filters load, instead of "Sin comparación"', async () => {
      await respond(WEEK_BODY);

      pickDomain('tutor');
      await settle();

      expect(host().querySelector('.data.is-stale')).not.toBeNull();
      expect(summaryText()).toContain('+25 % frente a 20/05/2026–31/07/2026');
      expect(summaryText()).not.toContain('Sin comparación');
      // Still one request at a time: the comparison of the new filters waits for their series.
      expect(previousPending()).toHaveLength(0);
    });

    it('says it is comparing while the comparison of the new filters loads', async () => {
      await respond(WEEK_BODY);

      pickDomain('tutor');
      await settle();
      lastRequest().flush({ ...WEEK_BODY, domain: 'tutor' });
      await settle();

      const [previous] = previousPending();
      expect(previous.request.params.get('domain')).toBe('tutor');
      expect(summaryText()).toContain('Comparando con el período anterior…');

      previous.flush({ ...PREVIOUS_BODY, domain: 'tutor' });
      await fixture!.whenStable();
      fixture!.detectChanges();
      expect(summaryText()).toContain('+25 % frente a');
    });

    it('does not ask the previous range again when only the granularity changes', async () => {
      await respond(WEEK_BODY);

      pickGranularity('Mes');
      await settle();
      expect(summaryText()).toContain('+25 % frente a');
      lastRequest().flush({ ...WEEK_BODY, granularity: 'month' });
      await settle();

      expect(previousPending()).toHaveLength(0);
      expect(summaryText()).toContain('+25 % frente a 20/05/2026–31/07/2026');
      http.verify();
    });
  });

  /** Columns of the chart: the button of each period. */
  const columns = (): HTMLButtonElement[] =>
    Array.from(host().querySelectorAll<HTMLButtonElement>('app-timeseries-chart .col-button'));

  /** Full name of each period on screen (with its state), without its amount. */
  const periodNames = (): string[] =>
    columns().map(column => column.getAttribute('aria-label')?.split(',')[0] ?? '');

  /** Short label under each column. */
  const columnLabels = (): string[] =>
    Array.from(host().querySelectorAll('app-timeseries-chart .col-label')).map(
      label => label.textContent?.trim() ?? '',
    );

  /** Picks the column of the period at index and returns the text of its open figures. */
  function openDetail(index: number): string {
    columns()[index].click();
    fixture!.detectChanges();
    return host().querySelector('app-timeseries-chart .detail')?.textContent ?? '';
  }

  /** What the info button says, in one text. */
  const helpText = (): string => page().helpSteps().join(' ');

  it('opens on the chart with no table: the periods are listed once', async () => {
    await respond(WHOLE_WEEKS_BODY);

    expect(host().querySelector('table')).toBeNull();
    expect(text()).not.toContain('Detalle por período');
    expect(host().querySelector('.detail')).toBeNull();
  });

  describe('table view', () => {
    /** Picks "Gráfico" or "Tabla" in the switch over the periods. */
    function pickView(label: string): void {
      const option = Array.from(
        host().querySelectorAll<HTMLButtonElement>('.view-switch button'),
      ).find(button => button.textContent?.trim() === label);
      expect(option).toBeDefined();
      option!.click();
      fixture!.detectChanges();
    }

    /** Text of the cells of the given columns (zero-based) of every body row. */
    const tableCells = (columns: number[]): (string | undefined)[][] =>
      Array.from(host().querySelectorAll('app-timeseries-table tbody tr')).map(tr => {
        const tds = tr.querySelectorAll('td');
        return columns.map(column => tds[column]?.textContent?.trim());
      });

    it('offers a labelled switch between the chart and the table', async () => {
      await respond(WHOLE_WEEKS_BODY);

      const group = host().querySelector('.view-switch [role="group"]');
      expect(group?.getAttribute('aria-label')).toBe('Ver como');
      const pressed = host().querySelector('.view-switch button[aria-pressed="true"]');
      expect(pressed?.textContent?.trim()).toBe('Gráfico');
    });

    it('shows the same periods as a table with every exact figure, in place of the bars', async () => {
      await respond(WHOLE_WEEKS_BODY);

      pickView('Tabla');

      expect(host().querySelector('app-timeseries-chart')).toBeNull();
      // Period, exact cost, calls, input tokens and state.
      expect(tableCells([0, 1, 2, 4, 6])).toEqual([
        ['05/10', 'US$ 3,2000', '262', '113.200', 'Parcial'],
        ['28/09', 'US$ 1,8000', '150', '70.000', 'Cerrado'],
      ]);
    });

    it('goes back to the bars from the same switch', async () => {
      await respond(WHOLE_WEEKS_BODY);
      pickView('Tabla');

      pickView('Gráfico');

      expect(host().querySelector('app-timeseries-table')).toBeNull();
      expect(columns()).toHaveLength(2);
    });

    it('shows up to twenty rows a page, the newest first, with no pager while they all fit', async () => {
      await respond(FIFTEEN_WEEKS_BODY);
      pickView('Tabla');

      const rows = tableCells([0]);
      expect(rows).toHaveLength(15);
      expect(rows[0]).toEqual(['12/10']);
      expect(rows[1]).toEqual(['05/10']);
      expect(host().querySelectorAll('generic-pagination')).toHaveLength(0);
    });

    it('keeps the table when new filters arrive', async () => {
      await respond(WHOLE_WEEKS_BODY);
      pickView('Tabla');

      pickGranularity('Mes');
      await respond({ ...WHOLE_WEEKS_BODY, granularity: 'month' });

      expect(host().querySelector('app-timeseries-table table')).not.toBeNull();
      expect(host().querySelector('app-timeseries-chart')).toBeNull();
    });
  });

  describe('legend of the chart', () => {
    const legendItems = (): string[] =>
      Array.from(host().querySelectorAll('app-timeseries-chart .legend-item')).map(
        item => item.textContent?.replace(/\s+/g, ' ').trim() ?? '',
      );

    it('names only the states the periods of the range are in, with one word each', async () => {
      await respond(WEEK_BODY);

      expect(legendItems()).toEqual(['Parcial', 'Recortado']);
      expect(
        host().querySelectorAll(
          'app-timeseries-chart .col.tone-clipped, app-timeseries-chart .col.tone-partial',
        ),
      ).toHaveLength(2);
    });

    it('lists the closed periods too, so every color on screen is named', async () => {
      await respond(WHOLE_WEEKS_BODY);

      expect(legendItems()).toEqual(['Cerrado', 'Parcial']);
    });

    it('keeps what each state means in the info button, not on the chart', async () => {
      await respond(WEEK_BODY);

      expect(helpText()).toContain('Parcial el período sigue en curso');
      expect(helpText()).toContain('Recortado el período empieza o termina fuera del rango');
      expect(text()).not.toContain('sigue en curso');
    });

    it('is a labelled list', async () => {
      await respond(WEEK_BODY);

      expect(
        host().querySelector('app-timeseries-chart ul.legend')?.getAttribute('aria-label'),
      ).toBe('Referencias del gráfico');
    });
  });

  it('opens the exact figures of one period under the chart, with UTC dates', async () => {
    await respond(WHOLE_WEEKS_BODY);

    const first = openDetail(1);
    expect(first).toContain('28/09/2026');
    expect(first).toContain('04/10/2026');
    expect(first).toContain('US$ 1,8000');
    expect(first).toContain('150');
    expect(first).toContain('70.000');
    expect(first).toContain('Cerrado');
    expect(host().querySelectorAll('.detail')).toHaveLength(1);

    expect(openDetail(0)).toContain('Parcial');
    expect(host().querySelectorAll('.detail')).toHaveLength(1);
  });

  it('marks incomplete periods in the chart, in words and not only with color', async () => {
    await respond(WEEK_BODY);

    expect(periodNames()).toEqual(['05/10 (parcial)', '28/09 (recortado)']);
    expect(columns().map(column => column.getAttribute('aria-label'))).toEqual([
      '05/10 (parcial), US$ 3,20',
      '28/09 (recortado), US$ 1,80',
    ]);
    expect(columnLabels()).toEqual(['05/10', '28/09']);
  });

  it('marks a closed period the range cuts as clipped and says what that means', async () => {
    await respond(WEEK_BODY);

    expect(openDetail(1)).toContain('Recortado');
    expect(helpText()).toContain('solo suma los días de adentro');
  });

  it('marks a period after today as upcoming, not as a closed period in zero', async () => {
    await respond(FUTURE_WEEKS_BODY);

    expect(periodNames()).toEqual(['19/10 (por venir)', '12/10 (parcial)']);
    const upcoming = openDetail(0);
    expect(upcoming).toContain('Por venir');
    expect(upcoming).not.toContain('Cerrado');
  });

  describe('edges of an incomplete period', () => {
    const closedWeek = WEEK_BODY.points[0];

    it('takes a closed period that starts today as current, not as upcoming', async () => {
      await respond({
        ...WEEK_BODY,
        granularity: 'day',
        period: { from: '2026-10-12', to: '2026-10-12' },
        points: [{ ...closedWeek, period_start: '2026-10-12', period_end: '2026-10-12' }],
      });

      expect(periodNames()).toEqual(['12/10']);
    });

    it('marks as clipped a period that only ends after the range', async () => {
      await respond({
        ...WEEK_BODY,
        period: { from: '2026-09-28', to: '2026-10-01' },
        points: [closedWeek],
      });

      expect(periodNames()).toEqual(['28/09 (recortado)']);
    });

    it('marks as clipped a period that only starts before the range', async () => {
      await respond({
        ...WEEK_BODY,
        period: { from: '2026-09-30', to: '2026-10-04' },
        points: [closedWeek],
      });

      expect(periodNames()).toEqual(['28/09 (recortado)']);
    });

    it('leaves unmarked a period that matches the range exactly', async () => {
      await respond({
        ...WEEK_BODY,
        period: { from: '2026-09-28', to: '2026-10-04' },
        points: [closedWeek],
      });

      expect(periodNames()).toEqual(['28/09']);
    });
  });

  it('keeps what the screen explained in lines in its info button, and the UTC note and domain on screen', async () => {
    await respond(WEEK_BODY);

    expect(host().querySelector('.page-subtitle')).toBeNull();
    expect(host().querySelector('app-estimated-amounts-note')).toBeNull();
    expect(host().querySelector('app-help-hint button')?.getAttribute('aria-label')).toBe(
      'Ayuda: Evolución del costo',
    );
    expect(helpText()).toContain('Importes estimados');
    expect(helpText()).toContain('tabla de precios');
    expect(text()).not.toContain('tabla de precios');
    expect(text()).toContain('Fecha en UTC.');
    expect(text()).toContain('Funcionalidad: Todas las funcionalidades');
  });

  it('explains the page in a help button instead of a subtitle under the title', async () => {
    await respond(WEEK_BODY);

    const helpButton = host().querySelector<HTMLButtonElement>(
      'app-help-hint button[aria-haspopup]',
    );
    expect(helpButton?.getAttribute('aria-label')).toBe('Ayuda: Evolución del costo');
    expect(host().querySelector('.page-subtitle')).toBeNull();
  });

  it('keeps the last answer on screen, marked as stale, while new filters load', async () => {
    await respond(WEEK_BODY);

    pickGranularity('Mes');
    await settle();

    expect(host().querySelector('.data.is-stale')).not.toBeNull();
    expect(host().querySelector('app-timeseries-chart')).not.toBeNull();
    const status = host().querySelector('.refreshing [role="status"]');
    expect(status?.getAttribute('aria-label')).toBe('Actualizando con los filtros nuevos…');
  });

  it('clears the old answer when the range turns invalid while it is on screen', async () => {
    await respond(WEEK_BODY);

    typeDate(0, '2026-10-20');
    await settle();

    expect(pending()).toHaveLength(0);
    expect(host().querySelector('app-timeseries-chart')).toBeNull();
    expect(host().querySelector('app-timeseries-summary')).toBeNull();
    expect(host().querySelector('.data.is-stale')).toBeNull();
    expect(text()).toContain('Corregí el rango de fechas para ver la evolución.');
    expect(text()).toContain('«Hasta» no puede ser anterior a «Desde».');
    expect(host().querySelector('.results')?.getAttribute('aria-busy')).toBe('false');
  });

  /** Text of the live region read by a screen reader. */
  // The page's own region: the kit's form fields carry live regions of their own.
  const liveRegion = (): HTMLElement | null =>
    host().querySelector<HTMLElement>('.timeseries-page > p[aria-live="polite"]');
  const announcement = (): string => liveRegion()?.textContent?.trim() ?? '';

  describe('screen reader announcements', () => {
    it('has its live region on the page before the first answer, so the answer is spoken', async () => {
      await create();

      expect(liveRegion()).not.toBeNull();
      expect(announcement()).toBe('');
    });

    it('says what the answer brings once it arrives: grouping, periods and total', async () => {
      await respond(TWELVE_WEEKS_BODY);

      expect(announcement()).toBe(
        'Resultados cargados. Costo por semana. Períodos: 12. Total: US$ 78,00.',
      );
    });

    it('keeps quiet while new filters load and speaks again when their answer arrives', async () => {
      await respond(TWELVE_WEEKS_BODY);

      pickGranularity('Mes');
      await settle();
      expect(announcement()).toContain('Costo por semana');

      lastRequest().flush({ ...TWELVE_WEEKS_BODY, granularity: 'month' });
      await afterResponse();
      expect(announcement()).toContain('Costo por mes');
      // Only the first answer says "cargados"; the next ones say they updated.
      expect(announcement()).toMatch(/^Resultados actualizados./);
    });

    it('says there is no consumption when every period is zero, with the empty state on screen', async () => {
      await respond(ZERO_BODY);

      expect(announcement()).toBe('Resultados cargados. No hay consumo en el rango.');
    });
  });

  describe('pagination', () => {
    /** Clicks a button of the pager under the chart ("Página anterior" or "Página siguiente"). */
    function turnPage(label: 'Página anterior' | 'Página siguiente'): void {
      host().querySelector<HTMLButtonElement>(`.pagination button[aria-label="${label}"]`)!.click();
      fixture!.detectChanges();
      // The focus moves after the next render, as in the browser.
      TestBed.tick();
    }

    it('opens on the latest periods, newest first, at most 12 a page, with one pager under them', async () => {
      await respond(FIFTEEN_WEEKS_BODY);

      expect(columnLabels()).toHaveLength(12);
      expect(columnLabels()[0]).toBe('12/10');
      expect(page().pageBars()).toHaveLength(12);
      expect(page().page()).toBe(0);
      const pagers = host().querySelectorAll('.pagination generic-pagination');
      expect(pagers).toHaveLength(1);
      expect(pagers[0].textContent).toContain('Mostrando');
      expect(pagers[0].textContent).toContain('15');
      expect(pagers[0].textContent).toContain('períodos');
    });

    it('moves to the next page from the pager and focuses the chart heading, which says the range', async () => {
      await respond(FIFTEEN_WEEKS_BODY);
      const before = announcement();
      // What a screen reader reads is the text the heading has when it takes the focus.
      const heading = host().querySelector<HTMLElement>('#h-chart [role="heading"]')!;
      let readOnFocus = '';
      heading.addEventListener('focus', () => (readOnFocus = heading.textContent ?? ''));

      turnPage('Página siguiente');

      expect(columnLabels()).toHaveLength(3);
      expect(document.activeElement).toBe(heading);
      expect(readOnFocus).toContain('Períodos 13 a 15 de 15');
      expect(readOnFocus).not.toContain('Períodos 1 a 12');
      // Only the heading tells the change: the live region does not say it a second time.
      expect(announcement()).toBe(before);
    });

    it('keeps the height of a drawn column from page to page, measured against the whole range', async () => {
      await respond(FIFTEEN_WEEKS_BODY);
      /** Height of each column, in percent of its track. */
      const heights = (): number[] =>
        Array.from(host().querySelectorAll<HTMLElement>('app-timeseries-chart .col-bar')).map(col =>
          parseFloat(col.style.blockSize),
        );

      // Latest page, newest first: US$ 15 (the most expensive week) down to US$ 4.
      expect(heights()[0]).toBeCloseTo(100);
      expect(heights()[11]).toBeCloseTo((4 / 15) * 100);

      turnPage('Página siguiente');

      // Last page: US$ 3, 2 and 1, still against US$ 15 and not against the tallest column shown.
      [20, (2 / 15) * 100, (1 / 15) * 100].forEach((expected, index) =>
        expect(heights()[index]).toBeCloseTo(expected),
      );
    });

    it('goes back to the latest page when a filter changes', async () => {
      await respond(FIFTEEN_WEEKS_BODY);
      turnPage('Página siguiente');

      pickDomain('tutor');
      await settle();
      lastRequest().flush({ ...FIFTEEN_WEEKS_BODY, domain: 'tutor' });
      await afterResponse();

      expect(page().page()).toBe(0);
      expect(columnLabels()[0]).toBe('12/10');
    });

    it('keeps the page and its open figures while new filters load, until their answer arrives', async () => {
      await respond(FIFTEEN_WEEKS_BODY);
      turnPage('Página siguiente');
      openDetail(0);

      pickDomain('tutor');
      await settle();
      expect(page().page()).toBe(1);
      expect(host().querySelector('app-timeseries-chart .detail')).not.toBeNull();

      lastRequest().flush({ ...FIFTEEN_WEEKS_BODY, domain: 'tutor' });
      await afterResponse();
      expect(page().page()).toBe(0);
      expect(columnLabels()[0]).toBe('12/10');
    });

    it('closes open figures when the admin leaves their page, and does not reopen them on return', async () => {
      await respond(FIFTEEN_WEEKS_BODY);
      openDetail(0);
      expect(host().querySelector('app-timeseries-chart .detail')).not.toBeNull();

      turnPage('Página siguiente');
      turnPage('Página anterior');

      expect(columnLabels()[0]).toBe('12/10');
      expect(host().querySelector('app-timeseries-chart .detail')).toBeNull();
    });

    it('shows no pager when every period fits in one page', async () => {
      await respond(TWELVE_WEEKS_BODY);

      expect(columnLabels()).toHaveLength(12);
      expect(host().querySelector('generic-pagination')).toBeNull();
    });
  });

  it('sends the chosen domain and leaves it out again for every domain', async () => {
    await respond(WEEK_BODY);

    pickDomain('tutor');
    await settle();
    const tutor = lastRequest();
    expect(tutor.request.params.get('domain')).toBe('tutor');
    tutor.flush({ ...WEEK_BODY, domain: 'tutor' });
    await afterResponse();
    expect(text()).toContain('Funcionalidad: Tutor');

    pickDomain('');
    await settle();
    expect(lastRequest().request.params.has('domain')).toBe(false);
  });

  it('always sends the granularity the admin picks', async () => {
    await respond(WEEK_BODY);

    pickGranularity('Mes');
    await settle();

    expect(lastRequest().request.params.get('granularity')).toBe('month');
  });

  it('query_anyFilters_alwaysLeavesTheCoursesWithoutAiOutAndOffersNoCheckbox', async () => {
    // GIVEN: the screen as it opens

    // WHEN
    await settle();
    const request = lastRequest();

    // THEN
    expect(request.request.params.get('include_non_ai')).toBe('false');
    expect(filters().querySelector('generic-checkbox')).toBeNull();
    expect(text()).not.toContain('Incluir cursos sin IA');
    request.flush(WEEK_BODY);
    await afterResponse();
  });

  it('sends the dates the admin types', async () => {
    await respond(WEEK_BODY);

    typeDate(0, '2026-01-01');
    typeDate(1, '2026-03-31');
    await settle();

    const params = lastRequest().request.params;
    expect(params.get('from')).toBe('2026-01-01');
    expect(params.get('to')).toBe('2026-03-31');
  });

  describe('filters in the URL', () => {
    it('replaces the URL entry, so Back leaves the screen instead of undoing a filter', async () => {
      await respond(WEEK_BODY);
      const navigate = vi.spyOn(router, 'navigate');

      pickGranularity('Mes');
      await settle();

      expect(navigate).toHaveBeenCalledWith([], expect.objectContaining({ replaceUrl: true }));
    });

    it('keeps the parameters of the URL that are not filters', async () => {
      await create('/?utm=keep');
      await respond(WEEK_BODY);

      pickGranularity('Mes');
      await settle();

      expect(router.url).toContain('granularity=month');
      expect(router.url).toContain('utm=keep');
    });

    it('keeps the filters in the URL, so the view survives a reload', async () => {
      await respond(WEEK_BODY);

      pickGranularity('Día');
      pickDomain('tutor');
      await settle();

      const url = router.url;
      expect(url).toContain('granularity=day');
      expect(url).toContain('domain=tutor');
      expect(url).toContain('from=2026-08-01');
      expect(url).toContain('to=2026-10-12');
    });

    it('opens with the filters of the URL and drops an old include_non_ai', async () => {
      await create(
        '/?granularity=month&domain=rag&from=2026-01-01&to=2026-06-30&include_non_ai=true',
      );
      await settle();

      const request = lastRequest();
      const params = request.request.params;
      expect(params.get('granularity')).toBe('month');
      expect(params.get('domain')).toBe('rag');
      expect(params.get('from')).toBe('2026-01-01');
      expect(params.get('to')).toBe('2026-06-30');
      expect(params.get('include_non_ai')).toBe('false');
      expect(router.url).not.toContain('include_non_ai');

      request.flush({ ...WEEK_BODY, granularity: 'month', domain: 'rag' });
      await afterResponse();
      http.verify();
    });

    it('opens with the default range when the dates in the URL are empty', async () => {
      await create('/?from=&to=');
      await settle();

      const params = lastRequest().request.params;
      expect(params.get('from')).toBe('2026-08-01');
      expect(params.get('to')).toBe('2026-10-12');
    });

    it('ignores a granularity or domain in the URL that does not exist', async () => {
      await create('/?granularity=year&domain=nope');
      await settle();

      const request = lastRequest();
      expect(request.request.params.get('granularity')).toBe('week');
      expect(request.request.params.has('domain')).toBe(false);

      request.flush(WEEK_BODY);
      await afterResponse();
      http.verify();
    });

    it('follows the URL when it changes under the screen (Back/Forward, a shared link)', async () => {
      await respond(WEEK_BODY);

      await router.navigateByUrl('/?granularity=month&domain=rag&from=2026-01-01&to=2026-06-30');
      await settle();

      expect(page().granularity()).toBe('month');
      expect(page().domain()).toBe('rag');
      expect(page().from()).toBe('2026-01-01');
      const params = lastRequest().request.params;
      expect(params.get('granularity')).toBe('month');
      expect(params.get('domain')).toBe('rag');
      expect(params.get('to')).toBe('2026-06-30');
    });

    it('goes back to the default view on a clean link of the menu', async () => {
      await create('/?granularity=month&domain=rag&from=2026-01-01&to=2026-06-30');
      await respond({ ...WEEK_BODY, granularity: 'month', domain: 'rag' });

      await router.navigateByUrl('/');
      await settle();

      expect(page().granularity()).toBe('week');
      expect(page().domain()).toBe('');
      expect(page().from()).toBe('2026-08-01');
      expect(page().to()).toBe('2026-10-12');
      const params = lastRequest().request.params;
      expect(params.get('granularity')).toBe('week');
      expect(params.has('domain')).toBe(false);
    });

    it('writes only a valid range in the URL and keeps the date being typed', async () => {
      await respond(WEEK_BODY);

      typeDate(1, '0002-10-12');
      await settle();

      expect(router.url).toContain('to=2026-10-12');
      expect(page().to()).toBe('0002-10-12');
      expect(page().toError()).toBe('Las fechas tienen que estar entre los años 2000 y 2100.');
    });
  });

  it('does not ask for a range longer than 12 months and says why on "Hasta"', async () => {
    await respond(WEEK_BODY);

    typeDate(0, '2025-10-12');
    typeDate(1, '2026-10-12');
    await settle();

    expect(pending()).toHaveLength(0);
    expect(page().toError()).toBe('El rango no puede superar los 12 meses.');
    expect(page().fromError()).toBe('');
    expect(text()).toContain('El rango no puede superar los 12 meses.');
  });

  it('asks for a range of exactly 12 months', async () => {
    await respond(WEEK_BODY);

    typeDate(0, '2025-10-12');
    typeDate(1, '2026-10-11');
    await settle();

    const params = lastRequest().request.params;
    expect(params.get('from')).toBe('2025-10-12');
    expect(params.get('to')).toBe('2026-10-11');
  });

  it('keeps naming the domain of the answer on screen while another domain loads', async () => {
    await respond(WEEK_BODY);

    pickDomain('tutor');
    await settle();
    expect(host().querySelector('.scope-item')?.textContent).toContain(
      'Funcionalidad: Todas las funcionalidades',
    );

    lastRequest().flush({ ...WEEK_BODY, domain: 'tutor' });
    await afterResponse();
    expect(host().querySelector('.scope-item')?.textContent).toContain('Funcionalidad: Tutor');
  });

  it('reads today again with every answer, so a screen left open past midnight catches up', async () => {
    const tomorrow = {
      ...WEEK_BODY.points[0],
      period_start: '2026-10-13',
      period_end: '2026-10-13',
    };
    const body = {
      ...WEEK_BODY,
      granularity: 'day',
      period: { from: '2026-10-13', to: '2026-10-13' },
      points: [tomorrow],
    };
    const labels = periodNames;
    await respond(body);
    expect(labels()).toEqual(['13/10 (por venir)']);

    vi.setSystemTime(new Date('2026-10-13T15:00:00Z'));
    pickDomain('tutor');
    await settle();
    lastRequest().flush({ ...body, domain: 'tutor' });
    await afterResponse();

    expect(labels()).toEqual(['13/10']);
  });

  it('shows the range problem on the date that has to change, not on the other one', async () => {
    await respond(WEEK_BODY);

    typeDate(0, '2025-10-12');
    typeDate(1, '2026-10-12');
    await settle();

    const [from, to] = Array.from(filters().querySelectorAll('generic-input'));
    expect(to.textContent).toContain('El rango no puede superar los 12 meses.');
    expect(from.textContent).not.toContain('El rango no puede superar los 12 meses.');
  });

  it('says there is no consumption when every period is zero', async () => {
    await respond(ZERO_BODY);

    expect(text()).toContain('No hay consumo en el rango');
    expect(host().querySelector('app-timeseries-chart')).toBeNull();
    expect(host().querySelector('app-timeseries-summary')).toBeNull();
  });

  const retryButton = (): HTMLButtonElement | undefined =>
    Array.from(host().querySelectorAll('button')).find(button =>
      button.textContent?.includes('Reintentar'),
    );

  it('shows the 422 of the server, naming the filter it refused', async () => {
    await fail(422, { status: 422, error: 'invalid_parameter', parameter: 'to' });

    expect(text()).toContain('Revisá el filtro «to»: no es válido.');
    expect(host().querySelector('app-timeseries-chart')).toBeNull();
  });

  it('holds the retry of a 503 for the time the service asked', async () => {
    await fail(503, { status: 503, error: 'dependency_unavailable', retry_after: 30 });

    expect(text()).toContain('Podés reintentar en 30 segundos.');
    expect(retryButton()?.disabled).toBe(true);
  });

  it('asks again when the admin retries a 503', async () => {
    await fail(503, { status: 503, error: 'dependency_unavailable' });

    retryButton()?.click();
    await settle();
    expect(pending()).toHaveLength(1);
  });
});
