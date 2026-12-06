import { afterEach, describe, expect, it, vi } from 'vitest';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { ApplicationRef, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, Router, convertToParamMap, provideRouter } from '@angular/router';
import { BehaviorSubject } from 'rxjs';

import en from '../../../../../../../assets/i18n/en.json';
import es from '../../../../../../../assets/i18n/es.json';
import pt from '../../../../../../../assets/i18n/pt.json';
import { provideFakeI18n } from '../../../../../../core/i18n/i18n-testing';
import { provideSystemSettingsTesting } from '../../../../../../core/config/system-settings/system-settings.testing';
import { caseConverterInterceptor } from '../../../../../../core/interceptors/case-converter.interceptor';
import { PermissionsService } from '../../../../../../core/services/permissions.service';

import { AdminCourseCatalogService } from '../../../../data-access/admin-course-catalog.service';
import { creditUsdText } from '../../data-access/admin-ai-credit-format';
import course from '../../testing/credits/course-summary.json';
import { budgetFixture, poolFixture } from '../../testing/course-budget.fixture';
import { AiCreditsCoursePageComponent } from './ai-credits-course-page.component';

const COURSE = course.course_cohort_id;
const SUMMARY_URL = `/api/llm/courses/${COURSE}/ai-consumption/credits`;

describe('AiCreditsCoursePageComponent', () => {
  let fixture: ComponentFixture<AiCreditsCoursePageComponent>;
  let http: HttpTestingController;

  function setup(
    query: Record<string, string> = {},
    route?: object,
    dictionary: Record<string, string> = {},
  ): void {
    TestBed.configureTestingModule({
      imports: [AiCreditsCoursePageComponent],
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        provideFakeI18n(dictionary),
        provideSystemSettingsTesting(),
        provideRouter([]),
        {
          provide: PermissionsService,
          useValue: {
            can: (capability: string): boolean => capability !== 'readCourseCreditFunding',
          },
        },
        {
          provide: ActivatedRoute,
          useValue: route ?? { snapshot: { queryParamMap: convertToParamMap(query) } },
        },
        {
          provide: AdminCourseCatalogService,
          useValue: {
            names: signal(new Map([[COURSE, 'Programación IV']])),
            entries: signal([
              {
                id: COURSE,
                name: 'Programación IV',
                status: 'ACTIVE',
                startDate: '2026-03-02',
                endDate: '2026-07-10',
              },
            ]),
            state: signal('ready'),
            ensureLoaded: vi.fn(),
          },
        },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(AiCreditsCoursePageComponent);
    step();
  }

  afterEach(() => http.verify({ ignoreCancelled: true }));

  /** Renders and lets the resources send their requests, without waiting for the answers. */
  function step(): void {
    fixture.detectChanges();
    TestBed.inject(ApplicationRef).tick();
    // These regression tests exercise the existing summary; budget workflows have their own suite.
    for (const request of http.match(candidate =>
      /\/ai-budget(?:\/credits)?$/.test(candidate.url),
    )) {
      const cohort = /\/courses\/([^/]+)\//.exec(request.request.url)?.[1] ?? COURSE;
      request.flush(
        request.request.url.endsWith('/credits') ? poolFixture(cohort) : budgetFixture(cohort),
      );
    }
    // Market cannot sell in these courses: their pools answer 404.
    for (const request of http.match(candidate => candidate.url.endsWith('/market/pools')))
      if (!request.cancelled)
        request.flush({ code: 'ROUTE_NOT_FOUND' }, { status: 404, statusText: 'Not Found' });
    fixture.detectChanges();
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

  function text(): string {
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  function expectOne(url: string): TestRequest {
    return http.expectOne(request => request.url === url);
  }

  /** Opens the usage detail of the course ("Consumo por curso"), which shows cost and features. */
  function setupUsageDetail(): void {
    setup(
      {},
      {
        snapshot: {
          data: { usageDetail: true },
          paramMap: convertToParamMap({ courseId: COURSE }),
          queryParamMap: convertToParamMap({}),
        },
        paramMap: new BehaviorSubject(convertToParamMap({ courseId: COURSE })),
      },
    );
  }

  it('follows the course of the URL in the usage detail when the router reuses the screen', async () => {
    const other = '99999999-9999-4999-8999-999999999999';
    const params = new BehaviorSubject(convertToParamMap({ courseId: COURSE }));
    setup(
      {},
      {
        snapshot: {
          data: { usageDetail: true },
          paramMap: convertToParamMap({ courseId: COURSE }),
          queryParamMap: convertToParamMap({}),
        },
        paramMap: params,
      },
    );
    expectOne(SUMMARY_URL).flush(course);
    await settle();
    expect(fixture.componentInstance.courseCohortId()).toBe(COURSE);

    params.next(convertToParamMap({ courseId: other }));
    step();
    expect(fixture.componentInstance.courseCohortId()).toBe(other);
    expectOne(`/api/llm/courses/${other}/ai-consumption/credits`).flush({
      ...course,
      course_cohort_id: other,
    });
    await settle();
  });

  it('asks for nothing until a course is picked, and never for a student', () => {
    setup();
    expect(text()).toContain('admin.aiConsumption.credits.course.emptyTitle');
    http.expectNone(() => true);
  });

  it('shows only the course credits on Credits: no student balances, policy nor V2 panel', async () => {
    setup({ course: COURSE });
    await settle();
    http.expectNone(SUMMARY_URL);
    http.expectNone('/api/llm/admin/consumption/credit-policy');
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('app-course-budget-manager')).not.toBeNull();
    expect(host.querySelector('app-course-credit-economy-admin')).toBeNull();
    expect(host.querySelector('app-consumption-state')).toBeNull();
    expect(text()).not.toContain('admin.aiConsumption.credits.policy');
    expect(text()).not.toContain('admin.aiConsumption.credits.course.balanceTitle');
  });

  it('shows the usage detail added up: usage and features', async () => {
    setupUsageDetail();
    const request = expectOne(SUMMARY_URL);
    expect(request.request.params.keys()).toEqual([]);
    request.flush(course);
    await settle();

    const page = fixture.componentInstance;
    // An incomplete cost shows its known part, marked incomplete, never as the full cost.
    expect(page.physicalCost()).toEqual({
      value: creditUsdText('0.06010000', 'es-AR', ''),
      complete: false,
      unpriced: false,
    });
    expect(page.features().map(feature => feature.key)).toEqual(
      course.physical.domains.map(group => group.key ?? ''),
    );
    expect(text()).not.toContain('aiCredits.');
  });

  it('unpricedCost_inAFeatureWithNothingPriced_readsUnpricedInsteadOfZero', async () => {
    // GIVEN the practical grader used a model without a price: cost null, nothing known
    setupUsageDetail();

    // WHEN
    expectOne(SUMMARY_URL).flush(course);
    await settle();

    // THEN its row names it as unpriced; the tutor keeps its exact cost
    const rows = fixture.componentInstance.features();
    const grader = rows.find(row => row.key === 'practical_grader');
    const tutor = rows.find(row => row.key === 'tutor');
    expect(grader?.cost).toBe('admin.aiConsumption.credits.course.costUnpriced');
    expect(grader?.cost).not.toContain('0,00');
    expect(tutor?.cost).toBe(creditUsdText('0.06000000', 'es-AR', ''));
  });

  it('unpricedCost_inTheTotalOfThePeriod_readsUnpricedWithItsReason', async () => {
    // GIVEN a period where no attempt could be priced
    setupUsageDetail();
    const unpriced = structuredClone(course);
    unpriced.physical.totals.costs = {
      ...unpriced.physical.totals.costs,
      cost_usd: null,
      known_cost_usd: '0.00000000',
    };

    // WHEN
    expectOne(SUMMARY_URL).flush(unpriced);
    await settle();

    // THEN the total is not a zero and says why; "incomplete" is for a known part
    expect(fixture.componentInstance.physicalCost()).toEqual({
      value: 'admin.aiConsumption.credits.course.costUnpriced',
      complete: false,
      unpriced: true,
    });
    expect(text()).toContain('admin.aiConsumption.credits.course.costUnpricedHint');
    expect(text()).not.toContain('admin.aiConsumption.credits.course.costIncomplete');
  });

  it('featuresTable_saysItCountsAttempts_notTheCallsOfTheFeaturesScreen', async () => {
    // GIVEN
    setupUsageDetail();

    // WHEN
    expectOne(SUMMARY_URL).flush(course);
    await settle();

    // THEN the measure is named next to the table, in the three languages
    expect(text()).toContain('admin.aiConsumption.credits.course.attemptsNote');
    expect(es.admin.aiConsumption.credits.course.attemptsNote).toContain('«Intentos»');
    expect(es.admin.aiConsumption.credits.course.attemptsNote).toContain('«Llamadas»');
    expect(en.admin.aiConsumption.credits.course.attemptsNote).toContain('Attempts');
    expect(pt.admin.aiConsumption.credits.course.attemptsNote).toContain('«Tentativas»');
  });

  it('puts the ghost clear before the primary apply in the period filter', async () => {
    // The period filter lives in the usage detail; the budget screen has none.
    setup(
      {},
      {
        snapshot: {
          data: { usageDetail: true },
          paramMap: convertToParamMap({ courseId: COURSE }),
          queryParamMap: convertToParamMap({}),
        },
        paramMap: new BehaviorSubject(convertToParamMap({ courseId: COURSE })),
      },
    );
    expectOne(SUMMARY_URL).flush(course);
    await settle();

    const buttons = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll('.filters generic-button'),
    );

    expect(buttons.map(button => button.textContent?.trim())).toEqual([
      'admin.aiConsumption.credits.period.clear',
      'admin.aiConsumption.credits.period.apply',
    ]);
    expect(buttons[0].querySelector('button')?.classList.contains('tpi-btn-ghost')).toBe(true);
    expect(buttons[1].querySelector('button')?.classList.contains('tpi-btn-primary')).toBe(true);
  });

  it('rejects half a period and sends a valid one', async () => {
    setupUsageDetail();
    expectOne(SUMMARY_URL).flush(course);
    await settle();

    const page = fixture.componentInstance;
    page.fromDraft.set('2026-10-01');
    page.applyRange();
    step();
    expect(page.rangeError()).toBe(true);
    http.expectNone(SUMMARY_URL);

    page.toDraft.set('2026-10-25');
    page.applyRange();
    step();
    const request = expectOne(SUMMARY_URL);
    expect(request.request.params.get('from')).toBe('2026-10-01');
    expect(request.request.params.get('to')).toBe('2026-10-25');
    request.flush(course);
    await settle();
  });

  it('ignores the student of an old link and drops it from the URL', async () => {
    setup({ course: COURSE, student: '33333333-3333-4333-8333-333333333333' });
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate');
    http.expectNone(request => request.url.includes('/admin/consumption/credits'));
    await settle();
    fixture.componentInstance.selectCourse(COURSE);
    step();
    expect(fixture.componentInstance.courseCohortId()).toBe(COURSE);
    // No navigation of the page ever puts a student back in the URL.
    const students = navigate.mock.calls.map(
      ([, extras]) => (extras?.queryParams as Record<string, unknown> | undefined)?.['student'],
    );
    expect(students.every(student => student === null || student === undefined)).toBe(true);
  });

  it('reads another course when it is picked', async () => {
    setup({ course: COURSE });
    await settle();
    const other = '22222222-0000-4000-8000-000000000000';
    fixture.componentInstance.selectCourse(other);
    await settle();
    expect(fixture.componentInstance.courseCohortId()).toBe(other);
    http.expectNone(`/api/llm/courses/${other}/ai-consumption/credits`);
  });
});
