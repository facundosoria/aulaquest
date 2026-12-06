import { afterEach, describe, expect, it, vi } from 'vitest';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';

import { provideSystemSettingsTesting } from '../../../../../../core/config/system-settings/system-settings.testing';
import { provideFakeI18n } from '../../../../../../core/i18n/i18n-testing';
import { caseConverterInterceptor } from '../../../../../../core/interceptors/case-converter.interceptor';
import { PermissionsService } from '../../../../../../core/services/permissions.service';
import { ToastService } from '../../../../../../core/services/toast.service';

import { AdminCourseCatalogService } from '../../../../data-access/admin-course-catalog.service';
import {
  BUDGET_COURSE as COURSE,
  OTHER_BUDGET_COURSE as OTHER,
  budgetFixture,
  poolFixture,
} from '../../testing/course-budget.fixture';
import {
  ADMIN_CREDITS_POLL_MS,
  AiCreditsCoursePageComponent,
} from './ai-credits-course-page.component';
import { CourseBudgetManagerComponent } from '../course-budget-manager/course-budget-manager.component';
import { usdToCredits } from '../../data-access/course-budget-credits';

const BASE = `/api/llm/courses/${COURSE}/ai-budget`;
const PUT = `/api/llm/admin/courses/${COURSE}/ai-budget`;
const POOLS = '/market/pools';

describe('ADMIN course budget workflow', () => {
  let fixture: ComponentFixture<AiCreditsCoursePageComponent>;
  let http: HttpTestingController;
  const allowed = signal(true);
  const toast = { success: vi.fn(), info: vi.fn() };
  const host = (): AiCreditsCoursePageComponent => fixture.componentInstance;
  /** The budget lives in the shared manager, the same one Curso → IA → Créditos shows. */
  const page = (): CourseBudgetManagerComponent =>
    fixture.debugElement.query(By.directive(CourseBudgetManagerComponent))
      .componentInstance as CourseBudgetManagerComponent;
  const text = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';

  /** Market cannot sell in these courses: the read of their pools answers 404 (no pools). */
  function flushPools(): void {
    for (const req of http.match(r => r.url.endsWith(POOLS)))
      if (!req.cancelled)
        req.flush({ code: 'ROUTE_NOT_FOUND' }, { status: 404, statusText: 'Not Found' });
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
  function reads(
    total = '10.0000',
    version = 1,
    course = COURSE,
    pool: object = poolFixture(course, version),
  ): void {
    http
      .expectOne(`/api/llm/courses/${course}/ai-budget`)
      .flush(budgetFixture(course, total, version));
    http.expectOne(`/api/llm/courses/${course}/ai-budget/credits`).flush(pool);
  }
  async function setup(total = '10.0000', version = 1, pool?: object): Promise<void> {
    allowed.set(true);
    toast.success.mockClear();
    toast.info.mockClear();
    TestBed.configureTestingModule({
      imports: [AiCreditsCoursePageComponent],
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        provideFakeI18n(),
        provideSystemSettingsTesting(),
        provideRouter([]),
        {
          provide: PermissionsService,
          // Only the course budget capability opens the editor, never another admin one.
          useValue: {
            can: (capability: string): boolean =>
              capability === 'manageCourseAiBudget' && allowed(),
          },
        },
        { provide: ToastService, useValue: toast },
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { queryParamMap: convertToParamMap({ course: COURSE }) } },
        },
        {
          provide: AdminCourseCatalogService,
          useValue: {
            names: signal(
              new Map([
                [COURSE, 'Curso Demo'],
                [OTHER, 'Otro Demo'],
              ]),
            ),
            entries: signal(
              [COURSE, OTHER].map(id => ({
                id,
                name: id === COURSE ? 'Curso Demo' : 'Otro Demo',
                status: 'ACTIVE',
                startDate: '2026-03-02',
                endDate: '2026-07-10',
              })),
            ),
            state: signal('ready'),
            ensureLoaded: vi.fn(),
          },
        },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(AiCreditsCoursePageComponent);
    step();
    expect(
      (fixture.nativeElement as HTMLElement).querySelectorAll('generic-skeleton').length,
    ).toBeGreaterThan(0);
    reads(total, version, COURSE, pool);
    await settle();
  }
  async function open(total = '10.0000', version = 1): Promise<void> {
    page().openBudgetEditor();
    step();
    expect(page().budgetEditorOpen()).toBe(false);
    reads(total, version);
    await settle();
    expect(page().budgetEditorOpen()).toBe(true);
  }
  async function review(total = '15.0000', current = '10.0000', version = 1): Promise<void> {
    page().reviewBudget({
      totalCredits: usdToCredits(total) ?? '',
      reason: 'Ampliación autorizada',
    });
    step();
    reads(current, version);
    await settle();
  }
  afterEach(() => http?.verify({ ignoreCancelled: true }));

  it('shows the four figures of the course credits, without student balances nor the summary', async () => {
    await setup();
    expect(
      page()
        .figures()
        .map(figure => [figure.key, figure.value]),
    ).toEqual([
      ['total', '1.000.000'],
      ['allocated', page().figures()[1].value],
      ['market', '0'],
      ['distributable', '600.000'],
    ]);
    expect(host().summaryData()).toBeUndefined();
    const section = (fixture.nativeElement as HTMLElement).querySelector('generic-section-card');
    expect(section?.querySelectorAll('generic-stat')).toHaveLength(4);
    expect(section?.textContent).toContain('admin.aiConsumption.credits.budget.lead');
    expect(section?.textContent).not.toContain('US$');
    expect(section?.querySelector('generic-disclosure')).toBeNull();
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('app-admin-credit-token-usage'),
    ).toBeNull();
    expect(text()).not.toContain('admin.aiConsumption.credits.period.title');
  });

  it('reads the pool and the accounts again on its own, but never the budget while it is edited', async () => {
    vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
    try {
      await setup();
      // Nothing to press: a top-up a teacher makes shows up on the next poll.
      vi.advanceTimersByTime(ADMIN_CREDITS_POLL_MS);
      step();
      reads('10.0000', 1);
      await settle();
      expect(page().figures()[3].value).toBe('600.000');
      // While the admin edits the budget, nothing is read again.
      await open();
      vi.advanceTimersByTime(ADMIN_CREDITS_POLL_MS);
      step();
      http.expectNone(BASE);
      http.expectNone(`${BASE}/credits`);
      await settle();
      expect(page().budgetEditorOpen()).toBe(true);
    } finally {
      vi.useRealTimers();
    }
  });

  it.each(['allocated', 'committed_outside_allocations', 'as_of'])(
    'shows a read error for a pool without %s instead of rendering incomplete amounts',
    async field => {
      await setup('10.0000', 1, { ...poolFixture(), [field]: undefined });
      expect(page().budgetReady()).toBe(false);
      expect(page().budgetProblem()).toBeTruthy();
      expect(text()).toContain('admin.aiConsumption.credits.budget.readFailed');
      expect(
        (fixture.nativeElement as HTMLElement).querySelector('[data-budget-action]'),
      ).toBeNull();
      page().openBudgetEditor();
      expect(page().budgetEditorOpen()).toBe(false);
      http.expectNone(PUT);
    },
  );

  it('offers to configure a course without budget from its empty state, with no zero notice', async () => {
    await setup('0.0000', 0);
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('generic-empty-state [data-budget-action]')).not.toBeNull();
    expect(host.querySelector('generic-stat')).toBeNull();
  });

  it('titles the first budget confirmation as configuration', async () => {
    await setup('0.0000', 0);
    await open('0.0000', 0);
    await review('1.5000', '0.0000', 0);
    expect(page().budgetPhase()).toBe('confirming');
    expect(text()).toContain('admin.aiConsumption.credits.budget.configure');
  });

  it('sends an absolute total once after confirmation and refreshes all three reads', async () => {
    await setup();
    await open();
    await review();
    expect(page().budgetPhase()).toBe('confirming');
    expect(
      page()
        .budgetConfirmation()
        .map(item => item.value),
    ).toContain('admin.aiConsumption.credits.budget.creditsWithUsd');
    expect(toast.success).not.toHaveBeenCalled();
    page().confirmBudgetChange();
    page().confirmBudgetChange();
    const request = http.expectOne(PUT);
    expect(request.request.method).toBe('PUT');
    expect(request.request.body).toEqual({ total_usd: '15.0000', reason: 'Ampliación autorizada' });
    expect(request.request.headers.has('Idempotency-Key')).toBe(false);
    expect(page().budgetLocked()).toBe(true);
    request.flush(budgetFixture(COURSE, '15.0000', 2));
    step();
    reads('15.0000', 2);
    await settle();
    expect(toast.success).toHaveBeenCalledTimes(1);
    expect(page().budgetEditorOpen()).toBe(false);
    expect(page().budgetData()?.totalUsd).toBe('15.0000');
  });

  it('does not open confirmation with stale preflight values', async () => {
    await setup();
    await open();
    page().reviewBudget({ totalCredits: '1500000', reason: 'Motivo' });
    step();
    http.expectOne(BASE).flush(budgetFixture(COURSE, '10.0000', 1));
    step();
    expect(page().budgetPhase()).toBe('reviewing');
    http.expectOne(BASE + '/credits').flush(poolFixture());
    await settle();
    expect(page().budgetPhase()).toBe('confirming');
    http.expectNone(PUT);
  });

  it.each([
    ['12.0000', 2],
    ['10.0000', 3],
  ] as const)(
    'requires a new review after observable concurrent change to %s v%i',
    async (total, version) => {
      await setup();
      await open();
      await review('15.0000', total, version);
      expect(page().budgetPhase()).toBe('editing');
      expect(page().budgetNotice()).toBe('changed');
      expect(page().budgetInitialCredits()).toBe('1000000');
      page().confirmBudgetChange();
      http.expectNone(PUT);
      await review('15.0000', total, version);
      expect(page().budgetPhase()).toBe('confirming');
    },
  );

  it('does not write the same configured total, but can configure an initial zero', async () => {
    await setup('0.0000', 0);
    await open('0.0000', 0);
    await review('0.0000', '0.0000', 0);
    expect(page().budgetPhase()).toBe('confirming');
    page().confirmBudgetChange();
    http.expectOne(PUT).flush(budgetFixture(COURSE, '0.0000', 1));
    step();
    reads('0.0000', 1);
    await settle();
    // The same total as the current one is never written again.
    page().reloadBudget();
    step();
    reads('10.0000', 1);
    await settle();
    await open('10.0000', 1);
    await review('10.0000', '10.0000', 1);
    expect(page().budgetNotice()).toBe('unchanged');
    http.expectNone(PUT);
  });

  it('shows the server minimum and preserves the editor without exposing server detail', async () => {
    await setup();
    await open();
    // Above what is given out (the front only checks that), below the server minimum.
    await review('5.0000');
    page().confirmBudgetChange();
    http
      .expectOne(PUT)
      .flush(
        { error: 'invalid_amount', minimum_usd: '8.0000', detail: 'SECRET TECHNICAL DETAIL' },
        { status: 422, statusText: 'Invalid' },
      );
    await settle();
    expect(page().budgetMinimum()).toBe('8.0000');
    expect(page().budgetPhase()).toBe('editing');
    expect(text()).not.toContain('SECRET TECHNICAL DETAIL');
    http.expectNone(PUT);
  });

  it('closes the editor when teachers fund the course and never retries the total', async () => {
    await setup();
    await open();
    await review();
    page().confirmBudgetChange();
    http.expectOne(PUT).flush(
      {
        status: 409,
        code: 'economic_contract_upgrade_required',
        params: {},
        errors: [],
        detail: 'SECRET TECHNICAL DETAIL',
      },
      { status: 409, statusText: 'Conflict' },
    );
    await settle();
    expect(page().budgetNotice()).toBe('contributionsManaged');
    expect(page().budgetPhase()).toBe('idle');
    expect(page().budgetEditorOpen()).toBe(false);
    expect(text()).toContain('admin.aiConsumption.credits.budget.contributionsManaged');
    expect(text()).not.toContain('SECRET TECHNICAL DETAIL');
    http.expectNone(PUT);
  });

  it('reconciles a lost response using reads and never claims an unconfirmed write succeeded', async () => {
    await setup();
    await open();
    await review();
    page().confirmBudgetChange();
    http.expectOne(PUT).flush({}, { status: 503, statusText: 'Unavailable' });
    step();
    expect(page().budgetPhase()).toBe('reconciling');
    reads('15.0000', 2);
    await Promise.resolve();
    step();
    expect(page().budgetData()?.totalUsd).toBe('15.0000');
    expect(page().budgetPool()?.version).toBe(2);
    expect(page().budgetLoading()).toBe(false);
    expect(page().budgetReady()).toBe(true);
    expect(page().budgetPhase()).toBe('idle');
    await settle();
    expect(toast.success).not.toHaveBeenCalled();
    expect(toast.info).toHaveBeenCalledWith('admin.aiConsumption.credits.budget.reconciled');
    http.expectNone(PUT);
  });

  it('requires explicit new review when reconciliation reads a different total', async () => {
    await setup();
    await open();
    await review();
    page().confirmBudgetChange();
    http.expectOne(PUT).error(new ProgressEvent('error'));
    step();
    reads('12.0000', 2);
    await settle();
    expect(page().budgetNotice()).toBe('differentResult');
    expect(page().budgetChange()).toBeNull();
    page().confirmBudgetChange();
    http.expectNone(PUT);
    await review('15.0000', '12.0000', 2);
    expect(page().budgetPhase()).toBe('confirming');
  });

  it('locks uncertain submissions and retries only queries if reconciliation fails', async () => {
    await setup();
    await open();
    await review();
    page().confirmBudgetChange();
    http.expectOne(PUT).error(new ProgressEvent('error'));
    step();
    http.expectOne(BASE).flush({}, { status: 503, statusText: 'Unavailable' });
    http.expectOne(BASE + '/credits').flush(poolFixture());
    await settle();
    expect(page().budgetPhase()).toBe('uncertain');
    const original = page().budgetChange();
    page().reviewBudget({ totalCredits: '2000000', reason: 'Edited' });
    expect(page().budgetChange()).toBe(original);
    page().reloadBudget();
    step();
    // Still the previous version: the write has not landed yet, so the result stays unknown.
    reads('10.0000', 1);
    await settle();
    expect(page().budgetPhase()).toBe('uncertain');
    expect(page().budgetChange()).toBe(original);
    http.expectNone(PUT);
  });

  it('keeps a timed-out write uncertain until it lands, instead of calling the total different', async () => {
    await setup();
    await open();
    await review();
    page().confirmBudgetChange();
    http.expectOne(PUT).flush({}, { status: 503, statusText: 'Unavailable' });
    step();
    reads('10.0000', 1);
    await settle();
    expect(page().budgetPhase()).toBe('uncertain');
    expect(page().budgetNotice()).toBe('uncertain');
    expect(text()).toContain('admin.aiConsumption.credits.budget.checkResult');
    // The write lands later: checking again confirms it, with no second change.
    page().reloadBudget();
    step();
    reads('15.0000', 2);
    await Promise.resolve();
    step();
    await settle();
    expect(toast.info).toHaveBeenCalledWith('admin.aiConsumption.credits.budget.reconciled');
    expect(page().budgetPhase()).toBe('idle');
    http.expectNone(PUT);
  });

  it('tells a failed read once, through the error state of the budget', async () => {
    await setup();
    page().openBudgetEditor();
    step();
    http.expectOne(BASE).flush({}, { status: 503, statusText: 'Unavailable' });
    http.expectOne(BASE + '/credits').flush(poolFixture());
    await settle();
    expect(page().budgetNotice()).toBe('');
    expect(text().split('admin.aiConsumption.credits.budget.readFailed')).toHaveLength(2);
  });

  it('offers a single way to check an uncertain write when its check fails too', async () => {
    await setup();
    await open();
    await review();
    page().confirmBudgetChange();
    http.expectOne(PUT).error(new ProgressEvent('error'));
    step();
    http.expectOne(BASE).flush({}, { status: 503, statusText: 'Unavailable' });
    http.expectOne(BASE + '/credits').flush(poolFixture());
    await settle();
    expect(page().budgetPhase()).toBe('uncertain');
    expect(text()).toContain('admin.aiConsumption.credits.budget.uncertain');
    expect(text()).not.toContain('admin.aiConsumption.credits.budget.checkResult');
  });

  it('never traps the admin behind a read, and holds them only while a write is in flight', async () => {
    await setup();
    page().openBudgetEditor();
    step();
    expect(page().budgetPhase()).toBe('opening');
    await expect(page().canLeave()).resolves.toBe(true);
    reads();
    await settle();

    page().reviewBudget({ totalCredits: '1500000', reason: 'Motivo' });
    step();
    expect(page().budgetPhase()).toBe('reviewing');
    const leaving = page().canLeave();
    expect(page().budgetDiscardOpen()).toBe(true);
    page().decideBudgetDiscard(false);
    await expect(leaving).resolves.toBe(false);
    reads();
    await settle();

    expect(page().budgetPhase()).toBe('confirming');
    page().confirmBudgetChange();
    expect(page().budgetPhase()).toBe('saving');
    await expect(page().canLeave()).resolves.toBe(false);
    http.expectOne(PUT).flush(budgetFixture(COURSE, '15.0000', 2));
    step();
    reads('15.0000', 2);
    await settle();
  });

  it('closes a pending confirmation before deciding whether the admin can leave', async () => {
    await setup();
    await open();
    await review();
    expect(page().budgetPhase()).toBe('confirming');
    await expect(page().canLeave()).resolves.toBe(true);
    expect(page().budgetPhase()).toBe('editing');
    http.expectNone(PUT);
  });

  it('asks before discarding a draft and never sends it to another cohort', async () => {
    await setup();
    await open();
    page().budgetDirty.set(true);
    host().selectCourse(OTHER);
    expect(host().courseCohortId()).toBe(COURSE);
    page().decideBudgetDiscard(false);
    await settle();
    expect(page().budgetEditorOpen()).toBe(true);
    host().selectCourse(OTHER);
    page().decideBudgetDiscard(true);
    // The switch waits for the budget.
    await new Promise(resolve => setTimeout(resolve));
    step();
    reads('10.0000', 1, OTHER);
    // Credits reads no summary: only the budget and the pool of the other course.
    http.expectNone(`/api/llm/courses/${OTHER}/ai-consumption/credits`);
    await settle();
    expect(page().budgetEditorOpen()).toBe(false);
    expect(page().budgetChange()).toBeNull();
    page().confirmBudgetChange();
    http.expectNone(request => request.method === 'PUT');
  });

  it('invalidates pending reads if the route context changes externally', async () => {
    await setup();
    page().openBudgetEditor();
    step();
    const oldBudget = http.expectOne(BASE);
    const oldPool = http.expectOne(BASE + '/credits');
    oldBudget.flush(budgetFixture());
    host().courseCohortId.set(OTHER);
    step();
    expect(oldPool.cancelled).toBe(true);
    reads('10.0000', 1, OTHER);
    // Credits reads no summary: only the budget and the pool of the other course.
    http.expectNone(`/api/llm/courses/${OTHER}/ai-consumption/credits`);
    await settle();
    expect(page().budgetEditorOpen()).toBe(false);
    expect(page().budgetPhase()).toBe('idle');
  });

  it('blocks commands after permissions are lost, even with an existing confirmation', async () => {
    await setup();
    await open();
    await review();
    allowed.set(false);
    step();
    page().confirmBudgetChange();
    expect(page().budgetWritable()).toBe(false);
    http.expectNone(PUT);
  });

  it('does not disable budget changes because distributable capacity is zero or negative', async () => {
    await setup();
    page().reloadBudget();
    step();
    http.expectOne(BASE).flush(budgetFixture());
    http.expectOne(BASE + '/credits').flush({
      ...poolFixture(),
      available: { credits: '-1', exact_credits: '-0.100' },
      distributable_credits: '0',
    });
    await settle();
    expect(page().figures()[3].value).toBe('0');
    expect(page().budgetWritable()).toBe(true);
  });
});
