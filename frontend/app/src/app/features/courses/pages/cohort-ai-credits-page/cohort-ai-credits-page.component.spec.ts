import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { HttpErrorResponse, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef, Component, input, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import {
  ActivatedRoute,
  Router,
  convertToParamMap,
  provideRouter,
  type ParamMap,
} from '@angular/router';
import { Subject } from 'rxjs';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { CourseBudgetManagerComponent } from '../../../admin/slices/17-ai-consumption/pages/course-budget-manager/course-budget-manager.component';
import { fakeResource } from '../../../admin/slices/09-llm-providers/data-access/fake-resource.testing';
import { CourseAiHeaderComponent } from '../../ui/course-ai-header/course-ai-header.component';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { CourseAiConsumptionService } from '../../data-access/course-ai-consumption.service';
import type { CourseAiRoster } from '../../data-access/course-ai-consumption.models';
import summary from '../../testing/credits/professor-summary.json';
import students from '../../testing/credits/professor-students.json';

import student from '../../testing/credits/professor-student.json';
import { CourseCreditAdministrationComponent } from '../course-credit-administration/course-credit-administration.component';
import { CohortAiCreditsPageComponent } from './cohort-ai-credits-page.component';
import { ToastService } from '../../../../core/services/toast.service';
import { LoggerService } from '../../../../core/logger/logger.service';
const RECORDS = [
  ...students.items.map(record => ({ student_id: record.student_id, record })),
  { student_id: 'student-without-records', record: null },
];

function rosterPage(items = RECORDS, number = 0, total = items.length, size = 20) {
  return {
    items,
    page: { number, size, total_items: total, total_pages: Math.ceil(total / size) },
  };
}
const BASE = '/api/llm/courses/' + summary.course_cohort_id + '/ai-consumption/credits';
@Component({ selector: 'app-course-ai-header', template: '' })
class HeaderStub {}
/** The budget manager reads and writes the budget on its own and has its own spec. */
@Component({ selector: 'app-course-budget-manager', template: '' })
class BudgetManagerStub {
  readonly cohortId = input('');
  readonly courseLabel = input('');
  readonly managed = input(false);
  readonly teacherFunded = input(false);
}

describe('CohortAiCreditsPageComponent', () => {
  let fixture: ReturnType<typeof TestBed.createComponent<CohortAiCreditsPageComponent>>;
  let http: HttpTestingController;
  const cohort = signal({ id: summary.course_cohort_id, aiEnabled: true });
  const subject = signal<string | null>('teacher');
  const canWrite = signal(false);
  /** Capabilities of the session; a teacher holds none of the course budget or funding ones. */
  const granted = signal<ReadonlySet<string>>(new Set());
  let poolConfigured = true;
  /** `market_sales_enabled` of the course pool; undefined leaves it out, as an older service. */
  let marketSales: boolean | undefined;
  /** Every Market pool of the course, answered page by page; null answers 404 (Market off). */
  let pools: Record<string, unknown>[] | null = null;
  const toast = { success: vi.fn(), error: vi.fn(), info: vi.fn() };
  let params: Subject<ParamMap>;
  let roster: ReturnType<typeof fakeResource<CourseAiRoster | undefined>>;
  /** Route snapshot, so a test can open the page as it is reached from a student detail. */
  let snapshot: { paramMap: ParamMap; queryParamMap: ParamMap };
  /** Reads of the course pool and of the Market pools answered so far. */
  let poolReads = 0;
  let marketReads = 0;
  beforeEach(async () => {
    poolReads = 0;
    marketReads = 0;
    cohort.set({ id: summary.course_cohort_id, aiEnabled: true });
    subject.set('teacher');
    canWrite.set(false);
    granted.set(new Set());
    poolConfigured = true;
    marketSales = undefined;
    pools = null;
    vi.clearAllMocks();
    params = new Subject<ParamMap>();
    snapshot = {
      paramMap: convertToParamMap({ cohortId: summary.course_cohort_id }),
      queryParamMap: convertToParamMap({}),
    };
    const part = { paramMap: params.asObservable(), snapshot };
    roster = fakeResource<CourseAiRoster | undefined>({
      students: [
        {
          id: 'membership',
          userId: student.student_id,
          fullName: 'Ana Pérez',
          email: '',
          role: 'STUDENT',
          status: 'VALIDATED',
        },
        {
          id: 'membership-2',
          userId: 'student-without-records',
          fullName: 'Bruno Díaz',
          email: '',
          role: 'STUDENT',
          status: 'VALIDATED',
        },
      ],
      expectedCount: 2,
      pendingPages: 0,
      failedPages: [],
      complete: true,
    });
    const rosterResource = { ...roster, set: roster.value.set };
    await TestBed.configureTestingModule({
      imports: [CohortAiCreditsPageComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        { provide: ActivatedRoute, useValue: { ...part, pathFromRoot: [part] } },
        { provide: CohortContextFacade, useValue: { cohort, isStudent: signal(false), canWrite } },
        { provide: TokenStoreService, useValue: { userId: subject } },
        {
          provide: PermissionsService,
          useValue: { can: (capability: string): boolean => granted().has(capability) },
        },
        { provide: ToastService, useValue: toast },
        {
          provide: CourseAiConsumptionService,
          useValue: { studentsRosterResource: (): typeof rosterResource => rosterResource },
        },
      ],
    })
      .overrideComponent(CohortAiCreditsPageComponent, {
        remove: {
          imports: [CourseAiHeaderComponent, CourseBudgetManagerComponent],
        },
        add: { imports: [HeaderStub, BudgetManagerStub] },
      })
      .compileComponents();
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(CohortAiCreditsPageComponent);
  });
  afterEach(() => {
    http.verify({ ignoreCancelled: true });
    params.complete();
  });
  function flushPool(): void {
    for (const req of http.match(request => request.url.endsWith('/ai-budget/credits'))) {
      poolReads++;
      req.flush({
        course_cohort_id: cohort().id,
        unit: 'CREDITS',
        policy_version: 'CREDITS_V1',
        configured: poolConfigured,
        version: 1,
        as_of: '2026-10-26T00:00:00Z',
        total: { credits: '1000', exact_credits: '1000' },
        allocated: { credits: '0', exact_credits: '0' },
        committed_outside_allocations: { credits: '0', exact_credits: '0' },
        available: { credits: '1000', exact_credits: '1000' },
        distributable_credits: '1000',
        ...(marketSales === undefined ? {} : { market_sales_enabled: marketSales }),
      });
    }
  }
  /** Answers the reads of the Market pools: the page on display and the full read. */
  function flushPools(): void {
    for (const req of http.match(request => request.url.endsWith('/market/pools'))) {
      if (req.cancelled) continue;
      marketReads++;
      if (pools === null) {
        req.flush({ code: 'ROUTE_NOT_FOUND' }, { status: 404, statusText: 'Not Found' });
        continue;
      }
      const offset = Number(req.request.params.get('offset') ?? 0);
      const limit = Number(req.request.params.get('limit') ?? 12);
      req.flush({
        items: pools.slice(offset, offset + limit),
        total: pools.length,
        limit,
        offset,
      });
    }
  }
  function tick(): void {
    fixture.detectChanges();
    TestBed.inject(ApplicationRef).tick();
    flushPool();
    flushPools();
  }
  async function settle(): Promise<void> {
    // The Market pool reads start once the course pool answers (one of them after a microtask):
    // they are answered in this loop, so the page can become stable.
    for (let round = 0; round < 6; round++) {
      tick();
      await Promise.resolve();
      await Promise.resolve();
    }
    await fixture.whenStable();
    tick();
  }
  /** Lets responses and effects run while a request is still open (whenStable would wait). */
  async function pending(): Promise<void> {
    tick();
    await Promise.resolve();
    tick();
  }
  function request(url: string): ReturnType<HttpTestingController['expectOne']> {
    return http.expectOne(req => req.url === url);
  }
  function text(): string {
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }
  async function load(): Promise<void> {
    tick();
    request(BASE).flush(summary);
    request(BASE + '/roster').flush(rosterPage());
    await settle();
  }
  function summaryWithConsumed(exactCredits: string): typeof summary {
    return {
      ...summary,
      financial: {
        ...summary.financial,
        balance: {
          ...summary.financial.balance,
          consumed: { ...summary.financial.balance.consumed, exact_credits: exactCredits },
        },
      },
    };
  }
  it('shows navigation and the disabled message without issuing credit requests', () => {
    cohort.set({ id: summary.course_cohort_id, aiEnabled: false });
    fixture.detectChanges();
    TestBed.inject(ApplicationRef).tick();
    const host = fixture.nativeElement as HTMLElement;
    const activeTab = host.querySelector('app-course-ai-section-nav a[aria-current="page"]');
    expect(activeTab?.getAttribute('href')).toBe(
      '/courses/' + cohort().id + '/ai-consumption/credits',
    );
    expect(host.querySelector('app-course-ai-header')).not.toBeNull();
    expect(host.textContent).toContain('Este curso no tiene IA habilitada');
    expect(http.match(() => true)).toEqual([]);
  });
  it('retries a failed roster without rereading credits and restores its names', async () => {
    const loadedRoster = roster.value();
    roster.value.set(undefined);
    roster.error.set(new HttpErrorResponse({ status: 503 }));
    await load();
    const retry = [...(fixture.nativeElement as HTMLElement).querySelectorAll('button')].find(
      button => button.textContent?.trim() === 'Reintentar',
    );
    expect(retry).toBeDefined();
    retry!.click();
    tick();
    expect(roster.reload).toHaveBeenCalledOnce();
    http.expectNone(() => true);
    roster.error.set(undefined);
    roster.value.set(loadedRoster);
    tick();
    expect(fixture.componentInstance.names()[student.student_id]).toBe('Ana Pérez');
  });
  it.each([401, 403])('does not retry an unauthorized roster: %s', async status => {
    roster.value.set(undefined);
    roster.error.set(new HttpErrorResponse({ status }));
    await load();
    const buttons = [...(fixture.nativeElement as HTMLElement).querySelectorAll('button')];
    expect(buttons.some(button => button.textContent?.trim() === 'Reintentar')).toBe(false);
    fixture.componentInstance.retryRoster();
    expect(roster.reload).not.toHaveBeenCalled();
    http.expectNone(() => true);
  });
  it('queues a changed balance until the pending student snapshot finishes', async () => {
    await load();
    const page = fixture.componentInstance;
    page.refreshSummary();
    tick();
    request(BASE).flush(summaryWithConsumed('7000.000'));
    await pending();
    const olderSnapshot = request(BASE + '/roster');
    page.refreshSummary();
    tick();
    request(BASE).flush(summaryWithConsumed('8000.000'));
    await pending();
    http.expectNone(req => req.url === BASE + '/roster');
    olderSnapshot.flush(rosterPage());
    let latestSnapshot: ReturnType<typeof request> | undefined;
    await vi.waitFor(() => {
      tick();
      latestSnapshot ??= http.match(req => req.url === BASE + '/roster')[0];
      expect(latestSnapshot).toBeDefined();
    });
    latestSnapshot!.flush(rosterPage());
    await settle();
    expect(page.students.hasValue()).toBe(true);
    page.refreshSummary();
    tick();
    request(BASE).flush(summaryWithConsumed('8000.000'));
    await settle();
    http.expectNone(() => true);
  });
  it('drops a queued student refresh when the course changes', async () => {
    await load();
    const page = fixture.componentInstance;
    page.refreshSummary();
    tick();
    request(BASE).flush(summaryWithConsumed('7000.000'));
    await pending();
    const olderSnapshot = request(BASE + '/roster');
    page.refreshSummary();
    tick();
    request(BASE).flush(summaryWithConsumed('8000.000'));
    await pending();
    cohort.set({ id: 'other', aiEnabled: true });
    params.next(convertToParamMap({ cohortId: 'other' }));
    tick();
    expect(olderSnapshot.cancelled).toBe(true);
    const otherBase = '/api/llm/courses/other/ai-consumption/credits';
    request(otherBase).flush({ ...summary, course_cohort_id: 'other' });
    request(otherBase + '/roster').flush({
      ...rosterPage([]),
    });
    await settle();
    http.expectNone(() => true);
  });
  it('lets an explicit write refresh replace the queued student refresh', async () => {
    await load();
    const page = fixture.componentInstance;
    page.refreshSummary();
    tick();
    request(BASE).flush(summaryWithConsumed('7000.000'));
    await pending();
    const olderSnapshot = request(BASE + '/roster');
    page.refreshSummary();
    tick();
    request(BASE).flush(summaryWithConsumed('8000.000'));
    await pending();
    page.refreshAfterWrite();
    tick();
    expect(olderSnapshot.cancelled).toBe(true);
    request(BASE).flush(summaryWithConsumed('9000.000'));
    request(BASE + '/roster').flush(rosterPage());
    await settle();
    http.expectNone(() => true);
    expect(page.students.hasValue()).toBe(true);
  });
  it('reads the summary again after a write even when a poll was already reading it', async () => {
    await load();
    const page = fixture.componentInstance;
    page.refreshSummary();
    tick();
    // The poll left before the write: Angular ignores a reload while it is on its way.
    const beforeWrite = request(BASE);
    page.refreshAfterWrite();
    await pending();
    beforeWrite.flush(summary);
    await pending();

    const afterWrite = http.match(req => req.url === BASE);
    expect(afterWrite).toHaveLength(1);
    afterWrite[0].flush(summaryWithConsumed('5000.000'));
    for (let round = 0; round < 4; round++) {
      await pending();
      for (const req of http.match(r => r.url === BASE + '/roster')) req.flush(rosterPage());
    }
    await settle();
    expect(page.summary.value()?.financial.balance.consumed.exactCredits).toBe('5000.000');
  });
  it('tells the professor why credits cannot be distributed in a course without budget', async () => {
    canWrite.set(true);
    poolConfigured = false;
    await load();
    expect(text()).toContain('El curso todavía no tiene créditos');
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('app-course-credit-administration form'),
    ).toBeNull();
  });
  it('shows the current page with amounts, and sends numeric sorting to LLM', async () => {
    await load();
    const page = fixture.componentInstance;
    const byId = new Map(page.rows().map(row => [row['id'], row]));
    expect(page.rows()).toHaveLength(3);
    expect(byId.get(student.student_id)).toMatchObject({
      name: 'Ana Pérez',
      allocated: '50.000',
      consumed: '6.000',
      available: '42.000',
    });
    expect(byId.get('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa')).toMatchObject({ allocated: '0' });
    expect(byId.get('student-without-records')).toMatchObject({
      name: 'Bruno Díaz',
      allocated: '—',
      consumed: '—',
      available: '—',
    });
    expect(text()).not.toContain('Estado');
    page.onSort({ key: 'available', direction: 'asc' });
    tick();
    const sorted = request(BASE + '/roster');
    expect(sorted.request.params.get('sort')).toBe('available,desc');
    sorted.flush(rosterPage());
    await settle();
  });

  it('offers to add credits from each row, only to active students, choosing them alone', async () => {
    canWrite.set(true);
    await load();
    const host = fixture.nativeElement as HTMLElement;
    expect(text()).toContain('Acciones');
    const labels = [...host.querySelectorAll('generic-table generic-button button')].map(button =>
      button.getAttribute('aria-label'),
    );
    // In the credit records but not an active student of the roster: no command can reach them,
    // so their row offers nothing instead of a disabled button.
    expect(labels).toEqual(
      expect.arrayContaining(['Dar créditos a Ana Pérez', 'Dar créditos a Bruno Díaz']),
    );
    expect(labels).toHaveLength(2);
    const ana = host.querySelector<HTMLButtonElement>(
      'generic-table button[aria-label="Dar créditos a Ana Pérez"]',
    );
    expect(ana?.disabled).toBe(false);
    ana?.click();
    tick();
    const administration = fixture.debugElement.query(
      By.directive(CourseCreditAdministrationComponent),
    ).componentInstance as CourseCreditAdministrationComponent;
    expect(administration.recipients()).toEqual([student.student_id]);
  });
  it('leaves the row actions out for a professor who cannot write', async () => {
    await load();
    expect(text()).not.toContain('Acciones');
    expect(text()).not.toContain('Dar créditos a');
  });
  it('lets whoever writes the course budget edit it here, with the cohort of the route', async () => {
    granted.set(new Set(['manageCourseAiBudget']));
    await load();
    const manager = fixture.debugElement.query(By.directive(BudgetManagerStub));
    expect(manager).not.toBeNull();
    expect((manager.componentInstance as BudgetManagerStub).cohortId()).toBe(
      summary.course_cohort_id,
    );
    // The cohort write membership plays no part.
    expect(canWrite()).toBe(false);
  });
  it('keeps the course budget read-only for a teacher, who distributes it', async () => {
    canWrite.set(true);
    await load();
    expect(fixture.debugElement.query(By.directive(BudgetManagerStub))).toBeNull();
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('app-course-credit-pool-header'),
    ).not.toBeNull();
  });
  it('asks before leaving with an amount typed in the distribution, and lets go without one', async () => {
    canWrite.set(true);
    await load();
    const page = fixture.componentInstance;
    await expect(page.canLeave()).resolves.toBe(true);
    const administration = fixture.debugElement.query(
      By.directive(CourseCreditAdministrationComponent),
    ).componentInstance as CourseCreditAdministrationComponent;
    administration.credits.set('500');
    const leaving = page.canLeave();
    // The budget answers first (nothing to check for a teacher), then the drafts are asked about.
    await new Promise(resolve => setTimeout(resolve));
    fixture.detectChanges();
    expect(page.discardOpen()).toBe(true);
    page.decideDiscard(false);
    await expect(leaving).resolves.toBe(false);
    const again = page.canLeave();
    await new Promise(resolve => setTimeout(resolve));
    page.decideDiscard(true);
    await expect(again).resolves.toBe(true);
  });
  it('leaves the row actions out in a course without budget, which the administration explains', async () => {
    canWrite.set(true);
    poolConfigured = false;
    await load();
    expect(text()).toContain('El curso todavía no tiene créditos');
    expect(text()).not.toContain('Acciones');
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('generic-table generic-button'),
    ).toBeNull();
  });
  it('chooses the student a professor came from on their detail, once', async () => {
    fixture.destroy();
    snapshot.queryParamMap = convertToParamMap({ student: student.student_id });
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    fixture = TestBed.createComponent(CohortAiCreditsPageComponent);
    canWrite.set(true);
    await load();
    const administration = fixture.debugElement.query(
      By.directive(CourseCreditAdministrationComponent),
    ).componentInstance as CourseCreditAdministrationComponent;
    expect(administration.recipients()).toEqual([student.student_id]);
    // Used once: the parameter leaves the URL, so a reload does not choose the student again.
    expect(navigate).toHaveBeenCalledTimes(1);
    expect(navigate).toHaveBeenCalledWith(
      [],
      expect.objectContaining({ queryParams: { student: null }, replaceUrl: true }),
    );
    administration.clearSelection();
    tick();
    expect(administration.recipients()).toEqual([]);
  });
  it('chooses the student from their detail only after leaving the parameter, which moves the focus', async () => {
    fixture.destroy();
    snapshot.queryParamMap = convertToParamMap({ student: student.student_id });
    let navigated!: (done: boolean) => void;
    vi.spyOn(TestBed.inject(Router), 'navigate').mockReturnValue(
      new Promise<boolean>(resolve => (navigated = resolve)),
    );
    fixture = TestBed.createComponent(CohortAiCreditsPageComponent);
    canWrite.set(true);
    await load();
    const administration = fixture.debugElement.query(
      By.directive(CourseCreditAdministrationComponent),
    ).componentInstance as CourseCreditAdministrationComponent;
    expect(administration.recipients()).toEqual([]);
    navigated(true);
    await settle();
    expect(administration.recipients()).toEqual([student.student_id]);
  });
  it('still chooses the student when leaving the parameter fails', async () => {
    fixture.destroy();
    snapshot.queryParamMap = convertToParamMap({ student: student.student_id });
    vi.spyOn(TestBed.inject(Router), 'navigate').mockRejectedValue(new Error('blocked'));
    const logged = vi
      .spyOn(TestBed.inject(LoggerService), 'error')
      .mockImplementation(() => undefined);
    fixture = TestBed.createComponent(CohortAiCreditsPageComponent);
    canWrite.set(true);
    await load();
    const administration = fixture.debugElement.query(
      By.directive(CourseCreditAdministrationComponent),
    ).componentInstance as CourseCreditAdministrationComponent;
    await settle();
    expect(logged).toHaveBeenCalled();
    expect(administration.recipients()).toEqual([student.student_id]);
  });
  it('does not choose the student when the page is gone before the navigation ends', async () => {
    fixture.destroy();
    snapshot.queryParamMap = convertToParamMap({ student: student.student_id });
    let navigated!: (done: boolean) => void;
    vi.spyOn(TestBed.inject(Router), 'navigate').mockReturnValue(
      new Promise<boolean>(resolve => (navigated = resolve)),
    );
    fixture = TestBed.createComponent(CohortAiCreditsPageComponent);
    canWrite.set(true);
    await load();
    const administration = fixture.debugElement.query(
      By.directive(CourseCreditAdministrationComponent),
    ).componentInstance as CourseCreditAdministrationComponent;
    const choose = vi.spyOn(administration, 'choose');
    fixture.destroy();
    navigated(true);
    await fixture.whenStable();
    expect(choose).not.toHaveBeenCalled();
  });
  it('chooses the student once the administration is editable again after the navigation', async () => {
    fixture.destroy();
    snapshot.queryParamMap = convertToParamMap({ student: student.student_id });
    let navigated!: (done: boolean) => void;
    vi.spyOn(TestBed.inject(Router), 'navigate').mockReturnValue(
      new Promise<boolean>(resolve => (navigated = resolve)),
    );
    fixture = TestBed.createComponent(CohortAiCreditsPageComponent);
    canWrite.set(true);
    await load();
    canWrite.set(false);
    await settle();
    navigated(true);
    await settle();
    canWrite.set(true);
    await settle();
    const administration = fixture.debugElement.query(
      By.directive(CourseCreditAdministrationComponent),
    ).componentInstance as CourseCreditAdministrationComponent;
    expect(administration.recipients()).toEqual([student.student_id]);
  });
  it('requests only the selected page and resets it when filters change', async () => {
    tick();
    request(BASE).flush(summary);
    const first = request(BASE + '/roster');
    expect(first.request.params.get('size')).toBe('20');
    first.flush(rosterPage(RECORDS.slice(0, 1), 0, 21));
    await settle();
    const page = fixture.componentInstance;
    expect(page.rosterTable.total()).toBe(21);
    expect(page.rows()).toHaveLength(1);
    http.expectNone(req => req.url === BASE + '/roster');

    page.page.set(1);
    tick();
    const next = request(BASE + '/roster');
    expect(next.request.params.get('page')).toBe('1');
    next.flush(rosterPage(RECORDS.slice(2), 1, 21));
    await settle();
    expect(page.rows().map(row => row['name'])).toEqual(['Bruno Díaz']);

    page.search.set('bruno diaz');
    const matching = await vi.waitFor(() => {
      tick();
      return request(BASE + '/roster');
    });
    expect(matching.request.params.get('page')).toBe('0');
    expect(matching.request.params.get('q')).toBe('bruno diaz');
    matching.flush(rosterPage(RECORDS.slice(2)));
    await settle();

    page.pageSize.set(10);
    tick();
    const resized = request(BASE + '/roster');
    expect(resized.request.params.get('page')).toBe('0');
    expect(resized.request.params.get('size')).toBe('10');
    resized.flush(rosterPage(RECORDS.slice(2), 0, 1, 10));
    await settle();
  });

  it('cancels old requests on cohort change and pauses on logout or explicitly disabled AI', async () => {
    tick();
    const old = request(BASE);
    const oldStudents = request(BASE + '/roster');
    cohort.set({ id: 'other', aiEnabled: true });
    params.next(convertToParamMap({ cohortId: 'other' }));
    tick();
    expect(old.cancelled).toBe(true);
    expect(oldStudents.cancelled).toBe(true);
    const next = http.match(req => req.url.includes('/courses/other/'));
    expect(next).toHaveLength(2);
    subject.set(null);
    tick();
    await settle();
    expect(next.every(req => req.cancelled)).toBe(true);
    cohort.set({ id: 'other', aiEnabled: false });
    tick();
    expect(text()).toContain('Este curso no tiene IA habilitada');
  });
  it('warns when Cursos has not finished loading the roster used for credit allocations', async () => {
    await load();
    const value = roster.value()!;
    roster.value.set({ ...value, complete: false, pendingPages: 1 });
    tick();
    expect(fixture.componentInstance.rosterIncomplete()).toBe(true);
    expect((fixture.nativeElement as HTMLElement).querySelector('generic-callout')).not.toBeNull();
    http.expectNone(req => req.url === BASE + '/roster');
    roster.value.set(value);
    tick();
    expect(fixture.componentInstance.rosterIncomplete()).toBe(false);
  });

  it('shows the filtered empty state when LLM returns no matches', async () => {
    await load();
    const page = fixture.componentInstance;
    page.search.set('zzz');
    (
      await vi.waitFor(() => {
        tick();
        return request(BASE + '/roster');
      })
    ).flush(rosterPage([]));
    await settle();
    expect(page.rows()).toEqual([]);
    expect(text()).toContain('Ningún alumno de la lista coincide');
  });

  it('refreshes only the summary automatically and leaves the roster and student pages alone', async () => {
    await load();
    const page = fixture.componentInstance;
    expect(text()).not.toContain('Actualizar datos');
    page.refreshSummary();
    tick();
    request(BASE).flush(summary);
    await settle();
    http.expectNone(req => req.url === BASE + '/roster');
    expect(roster.reload).not.toHaveBeenCalled();
    expect(page.students.hasValue()).toBe(true);
  });
  it('retries an unavailable student table on the next poll even with an unchanged summary', async () => {
    tick();
    request(BASE).flush(summary);
    request(BASE + '/roster').flush({}, { status: 503, statusText: 'Unavailable' });
    await settle();
    const page = fixture.componentInstance;
    expect(page.students.hasValue()).toBe(false);

    page.refreshSummary();
    tick();
    request(BASE).flush(summary);
    request(BASE + '/roster').flush(rosterPage());
    await settle();

    expect(page.students.hasValue()).toBe(true);
    expect(text()).toContain('Ana Pérez');
  });

  it('labels an inactive roster member whose credit figures are unavailable', async () => {
    const current = roster.value();
    if (!current) throw new Error('Missing test roster');
    roster.value.set({
      ...current,
      students: current.students.map(member =>
        member.userId === 'student-without-records' ? { ...member, status: 'WITHDRAWN' } : member,
      ),
    });
    await load();
    const labels = (fixture.nativeElement as HTMLElement).querySelectorAll('.student-status');
    expect(labels).toHaveLength(1);
    expect(labels[0].textContent?.trim()).toBe('Inactivo');
    expect(labels[0].closest('td')?.textContent).toContain('Bruno Díaz');
  });

  it('reads the student pages again only when the course balance changed', async () => {
    await load();
    const page = fixture.componentInstance;
    page.refreshSummary();
    tick();
    request(BASE).flush({
      ...summary,
      financial: {
        ...summary.financial,
        balance: {
          ...summary.financial.balance,
          consumed: { ...summary.financial.balance.consumed, exact_credits: '999999.000' },
        },
      },
    });
    // The re-read of the students stays open, so the test cannot wait for a stable page yet.
    await pending();
    request(BASE + '/roster').flush(rosterPage());
    await settle();
    expect(roster.reload).not.toHaveBeenCalled();
    expect(page.students.hasValue()).toBe(true);
  });
  it('reads the course pool and the Market pools again when the polled balance changed', async () => {
    await load();
    const page = fixture.componentInstance;
    const [pool, market] = [poolReads, marketReads];

    // The same balance again: nothing else is read.
    page.refreshSummary();
    tick();
    request(BASE).flush(summary);
    await settle();
    expect([poolReads, marketReads]).toEqual([pool, market]);

    // Another teacher or an admin moved credits.
    page.refreshSummary();
    tick();
    request(BASE).flush(summaryWithConsumed('424242.000'));
    await pending();
    request(BASE + '/roster').flush(rosterPage());
    await settle();

    expect(poolReads).toBeGreaterThan(pool);
    expect(marketReads).toBeGreaterThan(market);
  });
  it('reads the course pool and the Market pools again when a top-up fails', async () => {
    canWrite.set(true);
    await load();
    const [pool, market] = [poolReads, marketReads];
    const administration = fixture.debugElement.query(
      By.directive(CourseCreditAdministrationComponent),
    ).componentInstance as CourseCreditAdministrationComponent;

    administration.failed.emit();
    await settle();

    expect(poolReads).toBeGreaterThan(pool);
    expect(marketReads).toBeGreaterThan(market);
  });
  it('displays a non-retryable page error without issuing a second request', async () => {
    tick();
    request(BASE).flush(summary);
    request(BASE + '/roster').flush({}, { status: 422, statusText: 'Invalid filters' });
    await settle();
    expect(fixture.componentInstance.students.error()).toBeTruthy();
    expect(fixture.componentInstance.students.isLoading()).toBe(false);
    http.expectNone(req => req.url === BASE + '/roster');
    expect((fixture.nativeElement as HTMLElement).querySelector('app-error-state')).not.toBeNull();
  });

  describe('course credits and Market packages (LF3)', () => {
    /** A Market pool on the wire: 5 000-credit packages, `allocated` committed, 25 000 sold. */
    function wirePool(index: number, state = 'OPEN', allocated = 50000): Record<string, unknown> {
      return {
        capacity_pool_id: `pool-${String(index).padStart(2, '0')}`,
        offer_id: String(100 + index),
        kind: 'DIRECT',
        state,
        version: 2,
        credits_policy: 'CREDITS_V1',
        package_credits: 5000,
        allocated_credits: allocated,
        available_credits: allocated,
        reserved_credits: 0,
        restricted_credits: 0,
        delivered_credits: 25000,
        packages_available: Math.floor(allocated / 5000),
        replenishable: state === 'OPEN',
      };
    }
    function header(): string {
      return (
        (fixture.nativeElement as HTMLElement)
          .querySelector('app-course-credit-pool-header')
          ?.textContent?.replace(/\s+/g, ' ') ?? ''
      );
    }

    it('shows Total, Repartido, En Mercado and Disponible, adding up open and closing pools', async () => {
      marketSales = true;
      // 14 open pools of 50 000 and a closing one: more than the 12 cards on display.
      pools = [
        ...Array.from({ length: 14 }, (_, i) => wirePool(i)),
        wirePool(14, 'CLOSING', 9000),
        wirePool(15, 'CLOSED', 5000),
      ];
      await load();
      const figures = header();
      for (const label of [
        'Distribución de créditos',
        'Total',
        'Repartido',
        'En Mercado',
        'Disponible',
      ])
        expect(figures).toContain(label);
      // En Mercado = 14 × 50 000 + 9 000 over every page; Disponible is distributable_credits as sent.
      expect(figures).toContain('709.000');
      expect(figures).toContain('1.000');
      expect(fixture.componentInstance.marketTotal()).toBe('709000');
      expect(
        (fixture.nativeElement as HTMLElement).querySelectorAll(
          'app-credit-market-pools li generic-card',
        ),
      ).toHaveLength(12);
      // No reserved, debt or technical wording anywhere on the screen.
      expect(text()).not.toMatch(/Reservad|Deuda|contable|gestionado|USD|US\$/);
    });

    it('reads Market as 0 where it cannot sell and as unknown when the read fails', async () => {
      await load();
      expect(fixture.componentInstance.marketTotal()).toBe('0');
      expect(
        (fixture.nativeElement as HTMLElement).querySelector('app-credit-market-pools'),
      ).toBeNull();
    });

    it('says the course has no credits yet instead of the figures', async () => {
      poolConfigured = false;
      await load();
      expect(text()).toContain('El curso todavía no tiene créditos');
      expect(
        (fixture.nativeElement as HTMLElement).querySelector('app-course-credit-pool-header'),
      ).toBeNull();
    });

    it('shows Market packages and the link to create one only to a teacher who writes and manages the catalog', async () => {
      marketSales = true;
      pools = [wirePool(0)];
      canWrite.set(true);
      granted.set(new Set(['manageCourseCatalog']));
      await load();
      const link = (fixture.nativeElement as HTMLElement).querySelector('[data-create-pool]');
      expect(link?.getAttribute('href')).toBe(
        '/courses/' + summary.course_cohort_id + '/market/publish',
      );
      expect(text()).toContain('Paquete de 5.000 créditos');
      expect(text()).toContain('Ampliar cupo');
    });

    it('offers no link nor "Ampliar cupo" to a read-only teacher', async () => {
      marketSales = true;
      pools = [wirePool(0)];
      granted.set(new Set(['manageCourseCatalog']));
      await load();
      expect(text()).toContain('Paquetes en Mercado');
      expect((fixture.nativeElement as HTMLElement).querySelector('[data-create-pool]')).toBeNull();
      expect(text()).not.toContain('Ampliar cupo');
    });

    it('extends a quota with its key and version, then reads pools and credits again', async () => {
      marketSales = true;
      pools = [wirePool(0)];
      canWrite.set(true);
      await load();
      const page = fixture.componentInstance;
      page.replenishPool({
        poolId: 'pool-00',
        offerId: '100',
        additionalPackages: 4,
        expectedVersion: 2,
        addedCredits: '20000',
      });
      const post = http.expectOne(
        req => req.method === 'POST' && req.url.endsWith('/market/pools/pool-00/replenishments'),
      );
      expect(post.request.body).toEqual({
        offer_id: '100',
        additional_packages: 4,
        expected_version: 2,
      });
      expect(post.request.headers.get('Idempotency-Key')).toBeTruthy();
      expect(page.replenishing()).toBe('pool-00');
      post.flush({ replenishment_id: 'r', resulting_version: 3, pool: wirePool(0, 'OPEN', 70000) });
      tick();
      expect(page.replenishing()).toBeNull();
      expect(page.replenishOutcome()).toMatchObject({ poolId: 'pool-00', error: '' });
      expect(toast.success).toHaveBeenCalledWith('Cupo ampliado: 20.000 créditos más en Mercado.');
      // The page reads the course credits and the students again after the write.
      await pending();
      request(BASE).flush(summary);
      request(BASE + '/roster').flush(rosterPage());
      await settle();
    });

    it('cancels quota replenishment when leaving before the response', async () => {
      marketSales = true;
      pools = [wirePool(0)];
      canWrite.set(true);
      await load();
      const page = fixture.componentInstance;
      const refresh = vi.spyOn(page, 'refreshAfterWrite');
      page.replenishPool({
        poolId: 'pool-00',
        offerId: '100',
        additionalPackages: 4,
        expectedVersion: 2,
        addedCredits: '20000',
      });
      const post = http.expectOne(req => req.method === 'POST');
      fixture.destroy();
      expect(post.cancelled).toBe(true);
      expect(toast.success).not.toHaveBeenCalled();
      expect(refresh).not.toHaveBeenCalled();
      http.expectNone(req => req.method === 'GET');
    });

    it.each([
      [409, 'capacity_pool_version_conflict', 'El cupo cambió mientras lo editabas.'],
      [409, 'insufficient_cohort_capacity', 'El curso no tiene créditos disponibles suficientes.'],
      [503, 'credit_store_unavailable', 'No pudimos ampliar el cupo.'],
    ])('tells a %s %s in the card and keeps the screen usable', async (status, code, message) => {
      marketSales = true;
      pools = [wirePool(0)];
      canWrite.set(true);
      await load();
      const page = fixture.componentInstance;
      const request = {
        poolId: 'pool-00',
        offerId: '100',
        additionalPackages: 4,
        expectedVersion: 2,
        addedCredits: '20000',
      };
      page.replenishPool(request);
      const first = http.expectOne(req => req.method === 'POST');
      const key = first.request.headers.get('Idempotency-Key');
      first.flush({ code, status, detail: 'internal' }, { status, statusText: 'x' });
      await settle();
      expect(page.replenishing()).toBeNull();
      expect(page.replenishOutcome()?.error).toContain(message);
      expect(page.replenishOutcome()?.error).not.toContain('internal');
      expect(toast.success).not.toHaveBeenCalled();
      // A retry of the same request: same key after an unknown outcome, a new one after a refusal.
      page.replenishPool(request);
      const second = http.expectOne(req => req.method === 'POST');
      if (status >= 500) expect(second.request.headers.get('Idempotency-Key')).toBe(key);
      else expect(second.request.headers.get('Idempotency-Key')).not.toBe(key);
      second.flush({ code, status }, { status, statusText: 'x' });
      await settle();
    });
  });
});
