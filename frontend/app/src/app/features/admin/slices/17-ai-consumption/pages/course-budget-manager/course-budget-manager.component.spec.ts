import { afterEach, describe, expect, it, vi } from 'vitest';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef, signal } from '@angular/core';
import { type ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSystemSettingsTesting } from '../../../../../../core/config/system-settings/system-settings.testing';
import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { SKIP_ERROR_TOAST } from '../../../../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../../../../core/interceptors/case-converter.interceptor';
import { PermissionsService } from '../../../../../../core/services/permissions.service';
import { ToastService } from '../../../../../../core/services/toast.service';
import {
  BUDGET_COURSE as COURSE,
  budgetFixture,
  poolFixture,
} from '../../testing/course-budget.fixture';
import { CourseBudgetManagerComponent } from './course-budget-manager.component';

const BASE = `/api/llm/courses/${COURSE}/ai-budget`;
const PUT = `/api/llm/admin/courses/${COURSE}/ai-budget`;
const CREDIT_V2 = `/api/llm/v2/credits/courses/${COURSE}`;
const ECONOMY = CREDIT_V2 + '/economy';
const FUNDING_ECONOMY = CREDIT_V2 + '/funding/economy';
const FUNDING_SOURCES = CREDIT_V2 + '/funding/sources';

/** A Market pool on the wire committing `allocated` credits. */
function wirePool(index: number, allocated: number, state = 'OPEN'): Record<string, unknown> {
  return {
    capacity_pool_id: `pool-${index}`,
    offer_id: String(index + 1),
    kind: 'DIRECT',
    state,
    version: 1,
    credits_policy: 'CREDITS_V1',
    package_credits: 10,
    allocated_credits: allocated,
    available_credits: allocated,
    reserved_credits: 0,
    restricted_credits: 0,
    delivered_credits: 0,
    packages_available: allocated / 10,
    replenishable: true,
  };
}

/**
 * The whole review, confirmation and reconciliation flow is covered through the Backoffice page
 * (`ai-credits-course-budget.spec.ts`); this spec covers what the manager decides on its own,
 * whichever route hosts it: the four figures, the total in credits and the Market sale.
 */
describe('CourseBudgetManagerComponent', () => {
  let fixture: ComponentFixture<CourseBudgetManagerComponent>;
  let http: HttpTestingController | undefined;
  const capabilities = signal<ReadonlySet<string>>(new Set());
  const toast = { success: vi.fn(), warning: vi.fn(), info: vi.fn(), error: vi.fn() };
  /** Every pool of the course; null answers 404 (Market cannot sell). */
  let pools: Record<string, unknown>[] | null = null;
  /** `market_sales_enabled` of the course pool; undefined leaves it out. */
  let salesEnabled: boolean | undefined;

  function flushPools(): void {
    for (const req of http!.match(r => r.url.endsWith('/market/pools'))) {
      if (req.cancelled) continue;
      if (pools === null) {
        req.flush({ code: 'ROUTE_NOT_FOUND' }, { status: 404, statusText: 'Not Found' });
        continue;
      }
      const offset = Number(req.request.params.get('offset'));
      const limit = Number(req.request.params.get('limit'));
      req.flush({ items: pools.slice(offset, offset + limit), total: pools.length, limit, offset });
    }
  }
  function step(): void {
    fixture.detectChanges();
    TestBed.inject(ApplicationRef).tick();
    fixture.detectChanges();
    flushPools();
  }
  async function settle(): Promise<void> {
    for (let round = 0; round < 4; round++) {
      step();
      await Promise.resolve();
      await Promise.resolve();
    }
    await fixture.whenStable();
    step();
  }
  function reads(total = '10.0000', version = 1): void {
    http!.expectOne(BASE).flush(budgetFixture(COURSE, total, version));
    http!.expectOne(`${BASE}/credits`).flush({
      ...poolFixture(COURSE, version),
      ...(salesEnabled === undefined ? {} : { market_sales_enabled: salesEnabled }),
    });
  }
  async function create(
    inputs: {
      courseLabel?: string;
      can?: string[];
      funding?: 'approved' | 'pending' | 'unavailable';
      configured?: boolean;
    } = {},
  ): Promise<CourseBudgetManagerComponent> {
    capabilities.set(new Set(inputs.can ?? ['manageCourseAiBudget']));
    toast.success.mockClear();
    toast.error.mockClear();
    toast.warning.mockClear();
    TestBed.configureTestingModule({
      imports: [CourseBudgetManagerComponent],
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        provideSpanishI18n(),
        provideSystemSettingsTesting(),
        {
          provide: PermissionsService,
          useValue: { can: (capability: string): boolean => capabilities().has(capability) },
        },
        { provide: ToastService, useValue: toast },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(CourseBudgetManagerComponent);
    fixture.componentRef.setInput('cohortId', COURSE);
    fixture.componentRef.setInput('courseLabel', inputs.courseLabel ?? 'Curso Demo · Activo');
    step();
    if (inputs.configured === false) reads('0.0000', 0);
    else reads();
    if (inputs.funding) {
      const economy = http.expectOne(FUNDING_ECONOMY);
      expect(economy.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      economy.flush({ course_cohort_id: COURSE, mode: 'MANAGED' });
      for (let round = 0; round < 4; round++) {
        await Promise.resolve();
        step();
      }
      const sources = http.expectOne(FUNDING_SOURCES);
      expect(sources.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      if (inputs.funding === 'unavailable')
        sources.flush({}, { status: 403, statusText: 'Forbidden' });
      else sources.flush([{ kind: 'TEACHER', approval: inputs.funding.toUpperCase() }]);
    } else {
      http.expectNone(FUNDING_ECONOMY);
    }
    await settle();
    return fixture.componentInstance;
  }
  function text(): string {
    return (fixture.nativeElement as HTMLElement).textContent?.replace(/\s+/g, ' ') ?? '';
  }
  function button(label: string): HTMLButtonElement | undefined {
    return [...(fixture.nativeElement as HTMLElement).querySelectorAll('button')].find(
      b => b.textContent?.trim() === label,
    );
  }
  afterEach(() => {
    http?.verify({ ignoreCancelled: true });
    http = undefined;
    pools = null;
    salesEnabled = undefined;
  });

  it('says how many credits the course has and shows the four figures as sent', async () => {
    pools = [
      ...Array.from({ length: 13 }, (_, i) => wirePool(i, 10000)),
      wirePool(13, 5000, 'CLOSING'),
      wirePool(14, 5000, 'CLOSED'),
    ];
    const manager = await create();
    expect(text()).toContain(
      'Este curso tiene 1.000.000 créditos. El equipo docente los reparte entre sus alumnos o los vende en Mercado.',
    );
    expect(manager.figures().map(figure => [figure.label, figure.value])).toEqual([
      ['Créditos del curso', '1.000.000'],
      ['Repartidos', '300.000'],
      ['En Mercado', '135.000'],
      ['Disponibles', '600.000'],
    ]);
    expect(manager.minimumCredits()).toBe('435000');
    expect(text()).not.toMatch(/Versión|auditoría|contable|gestionado|US\$/);
  });

  it('shows En Mercado as unknown when the pools cannot be read, and uses only what is given out', async () => {
    const manager = await create();
    manager.refresh();
    step();
    reads();
    // 404 reads as no pools; another failure is unknown.
    pools = [];
    await settle();
    expect(manager.marketTotal()).toBe('0');
    fixture.destroy();
    TestBed.resetTestingModule();
    http = undefined;
    const failing = await (async (): Promise<CourseBudgetManagerComponent> => {
      capabilities.set(new Set(['manageCourseAiBudget']));
      TestBed.configureTestingModule({
        imports: [CourseBudgetManagerComponent],
        providers: [
          provideHttpClient(withInterceptors([caseConverterInterceptor])),
          provideHttpClientTesting(),
          provideSpanishI18n(),
          provideSystemSettingsTesting(),
          {
            provide: PermissionsService,
            useValue: { can: (capability: string): boolean => capabilities().has(capability) },
          },
          { provide: ToastService, useValue: toast },
        ],
      });
      http = TestBed.inject(HttpTestingController);
      fixture = TestBed.createComponent(CourseBudgetManagerComponent);
      fixture.componentRef.setInput('cohortId', COURSE);
      fixture.componentRef.setInput('courseLabel', 'Curso Demo');
      fixture.detectChanges();
      TestBed.inject(ApplicationRef).tick();
      reads();
      for (let i = 0; i < 4; i++) {
        await Promise.resolve();
        TestBed.inject(ApplicationRef).tick();
      }
      http
        .match(r => r.url.endsWith('/market/pools'))
        .forEach(req => req.flush({}, { status: 503, statusText: 'Unavailable' }));
      await settle();
      return fixture.componentInstance;
    })();
    expect(failing.marketTotal()).toBeNull();
    expect(failing.figures()[2].value).toBe('—');
    expect(failing.minimumCredits()).toBe('300000');
  });

  it('allows review at the amount already distributed if a Market page is malformed', async () => {
    const badPool = wirePool(0, 10000);
    delete badPool['allocated_credits'];
    pools = [badPool];
    const manager = await create();
    expect(manager.figures()[2].value).toBe('—');
    expect(manager.minimumCredits()).toBe('300000');
    manager.openBudgetEditor();
    step();
    reads();
    await settle();
    manager.reviewBudget({ totalCredits: '300000', reason: 'Ajuste' });
    step();
    reads();
    await settle();
    expect(manager.budgetPhase()).toBe('confirming');
  });

  it.each([
    ['approved', true],
    ['pending', false],
    ['unavailable', false],
  ] as const)('applies the preventive lock when teacher funding is %s', async (funding, locked) => {
    const manager = await create({
      can: ['manageCourseAiBudget', 'readCourseCreditFunding'],
      funding,
    });
    expect(manager.lockedByContributions()).toBe(locked);
    if (locked) {
      expect(button('Cambiar créditos')).toBeUndefined();
      expect(text()).toContain('El total de este curso no se puede cambiar desde acá.');
      manager.openBudgetEditor();
      expect(manager.budgetPhase()).toBe('idle');
      http!.expectNone(BASE);
    } else {
      expect(button('Cambiar créditos')?.disabled).toBe(false);
      manager.openBudgetEditor();
      step();
      reads();
      await settle();
      expect(manager.budgetEditorOpen()).toBe(true);
    }
  });

  it.each(['approved', 'pending'] as const)(
    'offers initial configuration of an empty pool only when %s funding permits it',
    async funding => {
      const manager = await create({
        can: ['manageCourseAiBudget', 'readCourseCreditFunding'],
        configured: false,
        funding,
      });
      expect(manager.budgetPool()?.configured).toBe(false);
      const configure = button('Asignar créditos');
      if (funding === 'approved') {
        expect(configure).toBeUndefined();
        expect(text()).not.toContain('Asignale créditos');
        expect(text()).toContain('El total de este curso no se puede cambiar desde acá.');
      } else {
        expect(configure?.disabled).toBe(false);
      }
    },
  );

  it('sends the total typed in credits as its exact USD', async () => {
    const manager = await create();
    manager.openBudgetEditor();
    step();
    reads();
    await settle();
    expect(manager.budgetInitialCredits()).toBe('1000000');
    manager.reviewBudget({ totalCredits: '1500000', reason: 'Ampliación autorizada' });
    step();
    reads();
    await settle();
    expect(manager.budgetPhase()).toBe('confirming');
    expect(manager.budgetConfirmation().map(item => item.value)).toContain(
      '1.500.000 créditos (≈ US$ 15,00)',
    );
    manager.confirmBudgetChange();
    const put = http!.expectOne(PUT);
    expect(put.request.body).toEqual({ total_usd: '15.0000', reason: 'Ampliación autorizada' });
    put.flush(budgetFixture(COURSE, '15.0000', 2));
    step();
    reads('15.0000', 2);
    await settle();
  });

  it('never sends a total below what is given out plus Market', async () => {
    pools = [wirePool(0, 200000)];
    const manager = await create();
    manager.openBudgetEditor();
    step();
    reads();
    await settle();
    manager.reviewBudget({ totalCredits: '400000', reason: 'Recorte' });
    step();
    expect(manager.budgetPhase()).toBe('editing');
    http!.expectNone(BASE);
  });

  it('shows the budget read-only without the budget capability', async () => {
    const manager = await create({ can: [] });
    expect(manager.budgetWritable()).toBe(false);
    expect(button('Cambiar créditos')).toBeUndefined();
    expect(text()).not.toContain('Venta en Mercado');
  });

  it('stops offering the editor after the service refuses a change for the whole course', async () => {
    const manager = await create();
    manager.openBudgetEditor();
    step();
    reads();
    await settle();
    manager.reviewBudget({ totalCredits: '1500000', reason: 'Ampliación autorizada' });
    step();
    reads();
    await settle();
    manager.confirmBudgetChange();
    http!
      .expectOne(PUT)
      .flush(
        { code: 'economic_contract_upgrade_required' },
        { status: 409, statusText: 'Conflict' },
      );
    step();
    expect(manager.lockedByContributions()).toBe(true);
    expect(manager.budgetNotice()).toBe('contributionsManaged');
    expect(text()).not.toMatch(/aporte/i);
  });

  it('asks before leaving with a draft, and lets go without one', async () => {
    const manager = await create();
    await expect(manager.canLeave()).resolves.toBe(true);
    manager.openBudgetEditor();
    step();
    reads();
    await settle();
    manager.budgetDirty.set(true);
    const leaving = manager.canLeave();
    expect(manager.budgetDiscardOpen()).toBe(true);
    manager.decideBudgetDiscard(true);
    await expect(leaving).resolves.toBe(true);
  });

  describe('Habilitar venta en Mercado', () => {
    const admin = ['manageCourseAiBudget', 'manageCourseCreditEconomy'];

    it('says before the button and in the confirmation that it cannot be undone', async () => {
      await create({ can: admin });
      expect(text()).toContain('Venta en Mercado');
      expect(text()).toContain('Una vez habilitada, la venta no se puede deshacer en este curso.');
      button('Habilitar venta en Mercado')?.click();
      fixture.detectChanges();
      const modal = (fixture.nativeElement as HTMLElement).querySelectorAll(
        'generic-confirm-modal',
      )[1];
      expect(modal.textContent).toContain('¿Habilitar la venta de créditos en Mercado?');
      expect(modal.textContent).toContain(
        'El equipo docente va a poder armar paquetes de créditos en Mercado y los alumnos los van a comprar con monedas. Cada paquete reserva parte de los créditos del curso.',
      );
      expect(modal.querySelector('strong')?.textContent).toContain(
        'Esta acción no se puede deshacer. Para dejar de vender, el equipo docente puede pausar sus paquetes en Mercado.',
      );
      expect(modal.textContent).toContain('Habilitar venta');
      expect(modal.textContent).toContain('Cancelar');
    });

    it('records the checkpoint, reads the version and activates once, then shows it enabled', async () => {
      const manager = await create({ can: admin });
      manager.salesConfirmOpen.set(true);
      manager.enableSales();
      expect(manager.salesBusy()).toBe(true);
      http!
        .expectOne(`${ECONOMY}/activation`)
        .flush({ code: 'not_found' }, { status: 404, statusText: 'Not Found' });
      const checkpoint = http!.expectOne(`${ECONOMY}/checkpoint`);
      expect(checkpoint.request.body).toEqual({ reference: `market-sales:${COURSE}` });
      checkpoint.flush({ reference: `market-sales:${COURSE}` });
      http!.expectOne(`${ECONOMY}/activation`).flush({
        mode: 'TRACKING',
        version: 3,
        reconciled: true,
        backed: true,
        drained: true,
        configured: true,
      });
      const activation = http!.expectOne(
        r => r.method === 'POST' && r.url === `${ECONOMY}/activation`,
      );
      expect(activation.request.headers.get('Idempotency-Key')).toBeTruthy();
      expect(activation.request.body).toEqual({
        checkpoint_reference: `market-sales:${COURSE}`,
        transition_reference: `market-sales:${COURSE}`,
        compatibility_reference: 'frontend-ai-credits-demo',
        reason: 'Enable AI credit sales in Market',
        version: 3,
      });
      activation.flush({ id: '99999999-9999-4999-8999-999999999999' });
      expect(manager.salesBusy()).toBe(true);
      expect(toast.success).not.toHaveBeenCalled();
      http!
        .expectOne(`${BASE}/credits`)
        .flush({ ...poolFixture(COURSE, 1), market_sales_enabled: true });
      await settle();
      expect(manager.salesBusy()).toBe(false);
      expect(manager.salesConfirmOpen()).toBe(false);
      expect(toast.success).toHaveBeenCalledOnce();
      expect(toast.success).toHaveBeenCalledWith(
        'Listo: la venta de créditos en Mercado quedó habilitada.',
      );
      expect(toast.warning).not.toHaveBeenCalled();
      expect(text()).toContain('Habilitada');
      expect(button('Habilitar venta en Mercado')).toBeUndefined();
    });

    it('stops at once for a course that is already MANAGED', async () => {
      const manager = await create({ can: admin });
      manager.enableSales();
      http!.expectOne(`${ECONOMY}/activation`).flush({
        mode: 'MANAGED',
        version: 4,
        reconciled: true,
        backed: true,
        drained: true,
        configured: true,
      });
      http!.expectNone(`${ECONOMY}/checkpoint`);
      expect(toast.success).not.toHaveBeenCalled();
      http!.expectOne(`${BASE}/credits`).flush(poolFixture(COURSE, 1));
      await settle();
      expect(toast.success).toHaveBeenCalledOnce();
      expect(toast.warning).not.toHaveBeenCalled();
    });

    it.each(['disabled', 'unverified'] as const)(
      'warns and updates the pool when sales are %s after a MANAGED response',
      async status => {
        salesEnabled = false;
        const manager = await create({ can: admin });
        const saved = vi.fn();
        manager.saved.subscribe(saved);
        manager.salesConfirmOpen.set(true);
        manager.enableSales();
        http!.expectOne(`${ECONOMY}/activation`).flush({ mode: 'MANAGED' });
        http!.expectNone(`${ECONOMY}/checkpoint`);
        const poolRead = http!.expectOne(`${BASE}/credits`);
        if (status === 'disabled') {
          poolRead.flush({ ...poolFixture(COURSE, 1), market_sales_enabled: false });
        } else {
          poolRead.flush({}, { status: 503, statusText: 'Unavailable' });
          step();
          const refreshed = http!.expectOne(`${BASE}/credits`);
          expect(refreshed.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
          refreshed.flush({ ...poolFixture(COURSE, 1), market_sales_enabled: true });
        }
        await settle();
        expect(saved).toHaveBeenCalledOnce();
        expect(manager.salesBusy()).toBe(false);
        expect(manager.salesConfirmOpen()).toBe(false);
        expect(toast.success).not.toHaveBeenCalled();
        expect(toast.error).not.toHaveBeenCalled();
        expect(toast.warning).toHaveBeenCalledOnce();
        expect(toast.warning.mock.calls[0][0]).toContain(
          status === 'disabled' ? 'está apagada en el servidor' : 'no pudimos confirmar',
        );
        if (status === 'disabled') {
          expect(button('Habilitar venta en Mercado')?.disabled).toBe(false);
        } else {
          expect(manager.salesEnabled()).toBe(true);
          expect(button('Habilitar venta en Mercado')).toBeUndefined();
        }
      },
    );

    it.each([
      [403, null, 'No tenés permiso para habilitar la venta de créditos en este curso.'],
      [
        409,
        'credit_checkpoint_conflict',
        'Este curso ya tiene una configuración de créditos distinta',
      ],
      [422, null, 'El curso todavía no cumple las condiciones para vender créditos.'],
      [503, null, 'No pudimos confirmar si se habilitó la venta.'],
    ])(
      'tells a %s once, in a toast, and leaves the button usable',
      async (status, code, message) => {
        const manager = await create({ can: admin });
        manager.salesConfirmOpen.set(true);
        manager.enableSales();
        http!
          .expectOne(`${ECONOMY}/activation`)
          .flush(code ? { code, detail: 'PRIVATE' } : { detail: 'PRIVATE' }, {
            status,
            statusText: 'x',
          });
        expect(toast.error).toHaveBeenCalledOnce();
        expect(toast.error.mock.calls[0][0]).toContain(message);
        expect(toast.error.mock.calls[0][0]).not.toContain('PRIVATE');
        expect(manager.salesBusy()).toBe(false);
        expect(manager.salesConfirmOpen()).toBe(false);
        step();
        http!.expectOne(`${BASE}/credits`).flush(poolFixture(COURSE, 1));
        await settle();
        expect(button('Habilitar venta en Mercado')?.disabled).toBe(false);
      },
    );

    it('is not offered without the economy capability', async () => {
      await create();
      expect(text()).not.toContain('Venta en Mercado');
    });
  });
});
