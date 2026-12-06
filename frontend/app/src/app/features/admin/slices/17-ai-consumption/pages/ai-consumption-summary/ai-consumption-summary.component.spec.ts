import { provideHttpClient, withInterceptors } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { ApplicationRef } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';

import { vi } from 'vitest';

import { GenericSelect } from '@2026-p4-fe/ui';

import { provideEnglishI18n, provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { caseConverterInterceptor } from '../../../../../../core/interceptors/case-converter.interceptor';

import {
  CEILING_CRITICAL_PCT,
  CEILING_EXCEEDED_PCT,
  CEILING_WARNING_PCT,
} from '../../data-access/ceiling-level';
import { MONTHS_OFFERED } from '../../data-access/summary-month';

import { AiConsumptionSummaryComponent } from './ai-consumption-summary.component';

const SUMMARY_URL = '/api/llm/admin/consumption/summary';
const DOMAINS_URL = '/api/llm/admin/consumption/domains';

/** The summary as the service sends it: snake_case on the wire, amounts as text. */
function wireSummary(calls = 12345): Record<string, unknown> {
  return {
    period: { from: '2026-10-01', to: '2026-10-12' },
    include_non_ai: false,
    month: {
      month: '2026-10',
      cost_usd: '16.7500',
      calls,
      tokens_in: 1234567,
      tokens_out: 89012,
      ceiling_usd: '50.0000',
      ceiling_used_pct: '33.50',
      projected_close_usd: '33.1000',
      is_partial: true,
    },
    balance: { funded_usd: '100.0000', consumed_usd: '62.2500', remaining_usd: '37.7500' },
    estimated: true,
  };
}

describe('AiConsumptionSummaryComponent', () => {
  let fixture: ComponentFixture<AiConsumptionSummaryComponent>;
  let controller: HttpTestingController;

  beforeEach(() => {
    // GIVEN the 12th of October 2026, 15:00 UTC
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date(Date.UTC(2026, 9, 12, 15, 0, 0)));
    TestBed.configureTestingModule({
      imports: [AiConsumptionSummaryComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    controller = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    // The share chart asks for the domains of the month; these tests are about the summary.
    answerDomains();
    controller.verify();
    vi.useRealTimers();
  });

  /** Renders the page and lets its resource send the request. */
  function open(): void {
    fixture = TestBed.createComponent(AiConsumptionSummaryComponent);
    fixture.detectChanges();
    TestBed.tick();
  }

  /** Answers the domains request of the share chart, which the summary tests do not look at. */
  function answerDomains(): void {
    for (const request of controller.match(candidate => candidate.url === DOMAINS_URL)) {
      request.flush({ period: { from: '', to: '' }, include_non_ai: false, items: [] });
    }
  }

  /** Lets the page publish the answer it just received. */
  async function settle(): Promise<void> {
    TestBed.tick();
    answerDomains();
    await TestBed.inject(ApplicationRef).whenStable();
    fixture.detectChanges();
  }

  function expectSummary(): TestRequest {
    const request = controller.expectOne(candidate => candidate.url === SUMMARY_URL);
    expect(request.request.method).toBe('GET');
    return request;
  }

  const element = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const selects = (): GenericSelect[] =>
    fixture.debugElement
      .queryAll(By.directive(GenericSelect))
      .map(node => node.componentInstance as GenericSelect);
  const yearSelect = (): GenericSelect => selects()[0];
  const monthSelect = (): GenericSelect => selects()[1];
  const busy = (): string | null =>
    element().querySelector('section.summary')?.getAttribute('aria-busy') ?? null;

  it('asks for the month in course without dates, so the service measures up to today', () => {
    // GIVEN
    // WHEN the page opens
    open();

    // THEN
    const request = expectSummary();
    expect(request.request.params.get('include_non_ai')).toBe('false');
    expect(request.request.params.has('from')).toBe(false);
    expect(request.request.params.has('to')).toBe(false);
    request.flush(wireSummary());
  });

  it('explains the page and each block with one help beside its heading', async () => {
    // GIVEN
    // WHEN the page shows the month
    open();
    expectSummary().flush(wireSummary());
    await settle();

    // THEN
    const buttons = Array.from(
      element().querySelectorAll<HTMLButtonElement>('app-help-hint button[aria-haspopup]'),
    );
    expect(buttons.map(button => button.getAttribute('aria-label'))).toEqual([
      'Ayuda: Resumen del mes',
      'Ayuda: Uso del límite mensual',
      'Ayuda: Datos del mes',
      'Ayuda: Saldo total de proveedores',
    ]);
    for (const button of buttons) {
      expect(button.closest('h1, h2, h3, [role="heading"]')).toBeNull();
    }
  });

  describe('help texts', () => {
    /** Opens the help of a button and reads its three steps; the cross of the last one closes it. */
    async function readSteps(label: string): Promise<string[]> {
      const button = Array.from(
        element().querySelectorAll<HTMLButtonElement>('app-help-hint button[aria-haspopup]'),
      ).find(candidate => candidate.getAttribute('aria-label') === label);
      expect(button).toBeDefined();
      button?.click();
      await settle();
      const steps: string[] = [];
      for (let index = 0; index < 3; index++) {
        steps.push(document.querySelector('[role="dialog"] .step')?.textContent?.trim() ?? '');
        const navigation = document.querySelectorAll<HTMLButtonElement>(
          '[role="dialog"] .nav button',
        );
        const closeCross = document.querySelector<HTMLButtonElement>(
          '[role="dialog"] button[aria-label="Cerrar la ayuda"]',
        );
        (index < 2 ? navigation[navigation.length - 1] : closeCross)?.click();
        await settle();
      }
      return steps;
    }

    async function showMonth(): Promise<void> {
      open();
      expectSummary().flush(wireSummary());
      await settle();
    }

    it('reads in Spanish the three steps of each help', async () => {
      // GIVEN the month on screen
      await showMonth();

      // WHEN each help is opened and read to the end
      const month = await readSteps('Ayuda: Resumen del mes');
      const metrics = await readSteps('Ayuda: Datos del mes');
      const ceiling = await readSteps('Ayuda: Uso del límite mensual');
      const balance = await readSteps('Ayuda: Saldo total de proveedores');

      // THEN
      expect(month).toEqual([
        'Cuánto gastó la IA en el mes elegido, cuánto queda del límite mensual y el saldo de los proveedores. Elegís el mes en curso o uno de los once anteriores. Los meses se miden en UTC.',
        'El mes en curso es parcial: cuenta desde el día 1 hasta hoy. Un mes cerrado cuenta todos sus días.',
        'No se cuentan los cursos con la IA desactivada. Los importes son estimados: se calculan con los tokens y la tabla de precios, así que pueden diferir de la factura del proveedor.',
      ]);
      expect(metrics).toEqual([
        'Costo del mes es el gasto estimado de la IA y Llamadas, las veces que se la usó.',
        'Tokens de entrada son lo que se le envía al modelo; los de salida, lo que responde.',
        'La proyección de cierre es lineal (costo ÷ días transcurridos × días del mes) y solo aparece en el mes en curso.',
      ]);
      expect(ceiling).toEqual([
        'El límite mensual es el monto contra el que se mide el gasto de IA; llegar a él no corta el uso. El porcentaje puede pasar de 100 %.',
        'Uso normal, por debajo de 70 %; Atención, desde 70 %; Crítico, desde 90 %; Límite alcanzado o superado, desde 100 %.',
        'La barra se llena como máximo hasta 100 %, aunque el uso sea mayor.',
      ]);
      expect(balance).toEqual([
        'Suma los proveedores que tuvieron uso. Aportado es lo declarado; Consumido, el gasto estimado; Restante, la diferencia.',
        'Son totales acumulados, no del mes que elijas. Consumido no incluye los cursos con la IA desactivada.',
        'Si el consumo supera lo aportado, el restante queda negativo; si lo aportado es cero, se lee "Sin fondos aportados". Los proveedores con uso y sin fondos declarados no suman a Aportado y se avisan aparte.',
      ]);
    });

    it('keeps the thresholds and the months of the help in line with the code', async () => {
      // GIVEN the month on screen
      await showMonth();

      // WHEN the help of the ceiling and the one of the month are read
      const ceiling = await readSteps('Ayuda: Uso del límite mensual');
      const month = await readSteps('Ayuda: Resumen del mes');

      // THEN the numbers of the text are the ones the screen applies
      expect(ceiling[1]).toContain(`por debajo de ${CEILING_WARNING_PCT} %`);
      expect(ceiling[1]).toContain(`Atención, desde ${CEILING_WARNING_PCT} %`);
      expect(ceiling[1]).toContain(`Crítico, desde ${CEILING_CRITICAL_PCT} %`);
      expect(ceiling[1]).toContain(`desde ${CEILING_EXCEEDED_PCT} %`);
      expect(ceiling[2]).toContain(`hasta ${CEILING_EXCEEDED_PCT} %`);
      expect(MONTHS_OFFERED - 1).toBe(11);
      expect(month[0]).toContain('once anteriores');
    });

    describe('in English', () => {
      beforeEach(() => {
        TestBed.resetTestingModule();
        TestBed.configureTestingModule({
          imports: [AiConsumptionSummaryComponent],
          providers: [
            provideEnglishI18n(),
            provideRouter([]),
            provideHttpClient(withInterceptors([caseConverterInterceptor])),
            provideHttpClientTesting(),
          ],
        });
        controller = TestBed.inject(HttpTestingController);
      });

      it('reads in English the three steps of each help', async () => {
        // GIVEN the month on screen
        await showMonth();

        // WHEN each help is opened and read to the end
        const month = await readSteps('Help: Month summary');
        const metrics = await readSteps('Help: Month data');
        const ceiling = await readSteps('Help: Monthly ceiling usage');
        const balance = await readSteps('Help: Total balance of the providers');

        // THEN
        expect(month).toEqual([
          "How much the AI spent in the chosen month, how much of the monthly limit is left and the providers' balance. You can pick the current month or any of the eleven before it. Months are measured in UTC.",
          'The current month is partial: it counts from day 1 up to today. A closed month counts all its days.',
          "Courses with AI turned off are not counted. Amounts are estimated from tokens and a price table, so they may differ from the provider's invoice.",
        ]);
        expect(metrics).toEqual([
          'Cost of the month is the estimated AI spending and Calls, the number of times it was used.',
          'Input tokens are what is sent to the model; output tokens, what it answers.',
          'The projected month-end cost is linear (cost ÷ days elapsed × days in the month) and only appears in the current month.',
        ]);
        expect(ceiling).toEqual([
          'The monthly ceiling is the amount AI spending is measured against; reaching it does not cut off use. The percentage can exceed 100%.',
          'Normal usage, below 70%; Warning, from 70%; Critical, from 90%; Ceiling reached or exceeded, from 100%.',
          'The bar fills up to 100% at most, even if usage is higher.',
        ]);
        expect(balance).toEqual([
          'It adds up the providers that had usage. Funded is what was declared; Consumed, the estimated spend; Remaining, the difference.',
          'They are cumulative totals, not for the month you choose. Consumed leaves out the courses with AI turned off.',
          'If consumption exceeds what was funded, the remaining amount goes negative; if the funded total is zero, it reads "No funds provided". Providers with usage and no declared funds do not add to Funded and are reported apart.',
        ]);
      });
    });
  });

  it('opens with its own title and groups the filters in a fieldset with a legend', async () => {
    // GIVEN
    // WHEN
    open();
    expectSummary().flush(wireSummary());
    await settle();

    // THEN the native fieldset names the group, there is no role on a div
    expect(element().querySelector('generic-title')?.textContent).toContain('Resumen del mes');
    expect(element().querySelector('fieldset.filters legend')?.textContent).toContain(
      'Filtros del resumen',
    );
    expect(element().querySelector('[role="group"]')).toBeNull();
    expect(yearSelect().ariaLabel()).toBe('Año');
    expect(monthSelect().ariaLabel()).toBe('Mes');
  });

  it('render_filtersLegend_hidesItWithTheKitScreenReaderClass', async () => {
    // GIVEN
    // WHEN
    open();
    expectSummary().flush(wireSummary());
    await settle();

    // THEN the legend is hidden on screen with the kit class, not a local copy, and still named
    const legend = element().querySelector('fieldset.filters legend');
    expect(legend?.classList.contains('tpi-sr-only')).toBe(true);
    expect(legend?.classList.contains('visually-hidden')).toBe(false);
  });

  it('has a single first-level heading and skips no level, since the shell brings none', async () => {
    // GIVEN the month on screen
    open();
    expectSummary().flush(wireSummary());

    // WHEN the page settles
    await settle();

    // THEN the title is the only h1 and each of the three blocks is an h2
    const levels = Array.from(element().querySelectorAll('[role="heading"]')).map(heading =>
      Number(heading.getAttribute('aria-level')),
    );
    expect(levels).toEqual([1, 2, 2, 2]);
  });

  it('marks the screen as busy while the summary loads and shows a skeleton of it', async () => {
    // GIVEN a request still in flight
    open();

    // WHEN it is not answered yet
    // THEN
    expect(busy()).toBe('true');
    expect(element().querySelector('generic-skeleton')).not.toBeNull();

    // AND once it is answered
    expectSummary().flush(wireSummary());
    await settle();
    expect(busy()).toBe('false');
    expect(element().querySelector('generic-skeleton')).toBeNull();
  });

  it('shows the cost of the month, the usage of the ceiling and the balance of the providers', async () => {
    // GIVEN
    open();

    // WHEN the service answers
    expectSummary().flush(wireSummary());
    await settle();

    // THEN
    expect(element().querySelector('app-month-metrics')).not.toBeNull();
    expect(element().querySelector('app-ceiling-usage')).not.toBeNull();
    expect(element().querySelector('app-funds-balance')).not.toBeNull();
    expect(element().textContent).toContain('US$ 16,75');
    expect(element().textContent).toContain('Uso normal');
    expect(element().textContent).toContain('US$ 100,00');
  });

  it('offers no way to edit the ceiling, since llm-service does not expose it', async () => {
    // GIVEN the month on screen
    open();
    expectSummary().flush(wireSummary());
    await settle();

    // THEN the summary only reports the ceiling, with no drawer or button to change it
    expect(element().querySelector('app-set-ceiling-drawer')).toBeNull();
    expect(element().textContent).not.toContain('Editar límite');
  });

  it('shows the cost share by domain of the month once the service answers it', async () => {
    // GIVEN
    open();
    expectSummary().flush(wireSummary());

    // WHEN the domains of the same month arrive
    const request = controller.expectOne(candidate => candidate.url === DOMAINS_URL);
    expect(request.request.params.get('include_non_ai')).toBe('false');
    request.flush({
      period: { from: '2026-10-01', to: '2026-10-12' },
      include_non_ai: false,
      estimated: true,
      items: [
        {
          domain: 'tutor',
          calls: 3,
          tokens_in: 10,
          tokens_out: 5,
          cost_usd: '3.0000',
          avg_cost_per_call_usd: '1.0000',
          errors: 0,
          error_rate_pct: '0.00',
        },
      ],
    });
    await settle();

    // THEN
    expect(element().querySelector('app-domain-cost-ranking .donut')).not.toBeNull();
    expect(element().textContent).toContain('Tutor');
  });

  it('says there is no usage when the month had no calls, instead of showing zeros', async () => {
    // GIVEN
    open();

    // WHEN the service answers a month without calls
    expectSummary().flush(wireSummary(0));
    await settle();

    // THEN
    expect(element().textContent).toContain('Sin consumo en este mes');
    expect(element().querySelector('app-month-metrics')).toBeNull();
  });

  it('only suggests another month when the month had no calls, since the checkbox is gone', async () => {
    // GIVEN
    open();

    // WHEN the service answers a month without calls
    expectSummary().flush(wireSummary(0));
    await settle();

    // THEN it does not point to a way of counting the courses without AI that no longer exists
    expect(element().textContent).toContain('Probá con otro mes');
    expect(element().textContent).not.toContain('cursos sin IA');
  });

  it('says the ranking could not load and retries only the ranking, keeping the summary', async () => {
    // GIVEN the summary answers but the domains request fails
    open();
    expectSummary().flush(wireSummary());
    controller
      .expectOne(candidate => candidate.url === DOMAINS_URL)
      .flush(
        { status: 503, error: 'dependency_unavailable' },
        { status: 503, statusText: 'Service Unavailable' },
      );
    await settle();

    // THEN the month still shows, with a notice where the ranking would be
    expect(element().querySelector('app-month-metrics')).not.toBeNull();
    expect(element().querySelector('app-domain-cost-ranking')).toBeNull();
    const notice = element().querySelector('.ranking-failed');
    expect(notice?.textContent).toContain('No pudimos cargar el ranking de funcionalidades.');

    // WHEN the admin retries it
    notice?.querySelector<HTMLButtonElement>('[action] button')?.click();
    TestBed.tick();

    // THEN only the domains are asked again
    controller.expectNone(candidate => candidate.url === SUMMARY_URL);
    const again = controller.expectOne(candidate => candidate.url === DOMAINS_URL);
    again.flush({ period: { from: '', to: '' }, include_non_ai: false, items: [] });
    await settle();
    expect(element().querySelector('.ranking-failed')).toBeNull();
  });

  it('shows no ranking notice while the domains answer', async () => {
    open();
    expectSummary().flush(wireSummary());
    await settle();

    expect(element().querySelector('.ranking-failed')).toBeNull();
  });

  it('shows the failure of the service and offers a retry that asks again', async () => {
    // GIVEN the service is down
    open();
    expectSummary().flush(
      { status: 503, error: 'dependency_unavailable' },
      { status: 503, statusText: 'Service Unavailable' },
    );
    await settle();
    expect(element().textContent).toContain('El servicio de IA no responde');

    // WHEN the admin retries
    element().querySelector<HTMLButtonElement>('[action] button')?.click();
    TestBed.tick();

    // THEN it asks again, and shows the data when the service is back
    expectSummary().flush(wireSummary());
    await settle();
    expect(element().querySelector('app-month-metrics')).not.toBeNull();
  });

  it('offers the years of the last twelve months and the months of the year, with the current ones chosen', () => {
    // GIVEN
    // WHEN
    open();
    expectSummary().flush(wireSummary());

    // THEN the year comes first and the month is only a name, newest first
    expect(
      yearSelect()
        .options()
        .map(option => option.value),
    ).toEqual(['2026', '2025']);
    expect(yearSelect().value()).toBe('2026');
    const options = monthSelect().options();
    expect(options.length).toBe(10);
    expect(options[0]).toEqual({ value: '10', label: 'Octubre' });
    expect(options[9]).toEqual({ value: '01', label: 'Enero' });
    expect(monthSelect().value()).toBe('10');
  });

  it('lands on the newest month of a year that does not offer the month on display', async () => {
    // GIVEN October 2026 on screen
    open();
    expectSummary().flush(wireSummary());
    await settle();

    // WHEN the admin picks 2025, which only offers November and December
    yearSelect().value.set('2025');
    TestBed.tick();

    // THEN December 2025 is asked for, whole, and the month select lists only its two months
    const request = expectSummary();
    expect(request.request.params.get('from')).toBe('2025-12-01');
    expect(request.request.params.get('to')).toBe('2025-12-31');
    request.flush(wireSummary());
    expect(
      monthSelect()
        .options()
        .map(option => option.value),
    ).toEqual(['12', '11']);
    expect(monthSelect().value()).toBe('12');
  });

  it('rankingLink_ofAPastMonth_carriesThatMonthToTheFeaturesTable', async () => {
    // GIVEN the admin picked September
    open();
    expectSummary().flush(wireSummary());
    await settle();
    monthSelect().value.set('09');
    TestBed.tick();
    expectSummary().flush(wireSummary());

    // WHEN the ranking of September arrives, with the period the service measured
    const request = controller.expectOne(
      candidate => candidate.url === DOMAINS_URL && candidate.params.get('from') === '2026-09-01',
    );
    request.flush({
      period: { from: '2026-09-01', to: '2026-09-30' },
      include_non_ai: false,
      estimated: true,
      items: [
        {
          domain: 'tutor',
          calls: 3,
          tokens_in: 10,
          tokens_out: 5,
          cost_usd: '3.0000',
          avg_cost_per_call_usd: '1.0000',
          errors: 0,
          error_rate_pct: '0.00',
        },
      ],
    });
    await settle();

    // THEN "Ver detalle por funcionalidad" opens the table on September, not on the last week
    const link = element().querySelector('app-domain-cost-ranking a');
    expect(link?.getAttribute('href')).toBe(
      '/admin/ai-consumption/domains?from=2026-09-01&to=2026-09-30',
    );
  });

  it('asks for the whole month when the admin picks a past one', async () => {
    // GIVEN the current month already on screen
    open();
    expectSummary().flush(wireSummary());
    await settle();

    // WHEN the admin picks September
    monthSelect().value.set('09');
    TestBed.tick();

    // THEN
    const request = expectSummary();
    expect(request.request.params.get('from')).toBe('2026-09-01');
    expect(request.request.params.get('to')).toBe('2026-09-30');
    expect(request.request.params.get('include_non_ai')).toBe('false');
    request.flush(wireSummary());
  });

  it('offers no checkbox for the courses without AI, which it always leaves out', async () => {
    // GIVEN
    // WHEN
    open();
    expectSummary().flush(wireSummary());
    await settle();

    // THEN the month is the only filter, and nothing asks to count the courses without AI
    expect(element().querySelector('generic-checkbox')).toBeNull();
    expect(element().querySelector('input[type="checkbox"]')).toBeNull();
    expect(element().textContent).not.toContain('Incluir cursos sin IA');
  });
});
