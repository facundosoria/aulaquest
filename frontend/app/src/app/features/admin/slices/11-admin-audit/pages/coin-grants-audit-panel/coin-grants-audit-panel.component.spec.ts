import { provideHttpClient } from '@angular/common/http';
import {
  HttpTestingController,
  provideHttpClientTesting,
  type TestRequest,
} from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideFakeI18n } from '../../../../../../core/i18n/i18n-testing';
import { UserLookupService } from '../../../../data-access/user-lookup.service';
import type { CourseCatalogEntry } from '../../../../data-access/admin-course-catalog.service';
import {
  CoinGrantsAuditPanelComponent,
  isAdjustableCourse,
} from './coin-grants-audit-panel.component';

describe('isAdjustableCourse', () => {
  const course = (overrides: Partial<CourseCatalogEntry>): CourseCatalogEntry => ({
    id: 'c1',
    name: 'Programación IV',
    status: 'ACTIVE',
    startDate: '2026-03-01',
    endDate: '2026-12-15',
    ...overrides,
  });
  const today = '2026-11-08';

  it('takes an active course running today', () => {
    expect(isAdjustableCourse(course({}), today)).toBe(true);
    expect(isAdjustableCourse(course({ endDate: '' }), today)).toBe(true);
    expect(isAdjustableCourse(course({ startDate: '2026-11-08T00:00:00Z' }), today)).toBe(true);
  });

  it('leaves out a draft, an archived course, one not started and one already over', () => {
    expect(isAdjustableCourse(course({ status: 'DRAFT' }), today)).toBe(false);
    expect(isAdjustableCourse(course({ status: 'ARCHIVED' }), today)).toBe(false);
    expect(isAdjustableCourse(course({ startDate: '2026-11-09' }), today)).toBe(false);
    expect(isAdjustableCourse(course({ startDate: '' }), today)).toBe(false);
    expect(isAdjustableCourse(course({ endDate: '2026-11-07' }), today)).toBe(false);
  });
});

const ENTRIES = '/accounting/coin-grants/entries';
const ORGANIZATION_POLICY = '/accounting/coin-grants/policy';

const PAGE = {
  content: [
    {
      ledgerEntryId: 'e1',
      grantId: 'g1',
      courseId: 'c1',
      studentId: 's1',
      operation: 'CREDIT',
      amount: 50,
      concept: 'CLASS_PARTICIPATION',
      conceptLabel: 'Participación en clase',
      reason: null,
      requestedBy: 'p1',
      requestedByRole: 'PROFESSOR',
      createdDatetime: '2026-11-07T14:00:00Z',
      voided: false,
      voidedDatetime: null,
      voidedBy: null,
      voidEntryId: null,
    },
  ],
  page: 0,
  size: 20,
  totalElements: 1,
  totalPages: 1,
};

// Read in camelCase, as the case-converter interceptor hands it over (not installed here).
const POLICY = {
  allowedTargets: ['SINGLE', 'SELECTED'],
  debitEnabled: true,
  maxAmount: 100,
  maxStudents: null,
  concepts: [
    {
      code: 'CLASS_PARTICIPATION',
      label: 'Participación en clase',
      operations: ['CREDIT'],
      requiresReason: false,
    },
  ],
};

describe('CoinGrantsAuditPanelComponent', () => {
  let fixture: ComponentFixture<CoinGrantsAuditPanelComponent>;
  let http: HttpTestingController;
  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const panel = (): CoinGrantsAuditPanelComponent => fixture.componentInstance;

  async function settle(): Promise<void> {
    TestBed.tick();
    await new Promise(resolve => setTimeout(resolve));
    TestBed.tick();
  }

  /** The policy of the organization, read once when the tab opens. */
  function organizationPolicy(): TestRequest {
    return http.expectOne(request => request.url.endsWith(ORGANIZATION_POLICY));
  }

  /** The last request of the list still waiting. */
  function entriesRequest(): TestRequest {
    const pending = http.match(request => request.url.endsWith(ENTRIES));
    expect(pending.length).toBeGreaterThan(0);
    return pending[pending.length - 1];
  }

  const paramsOf = (request: TestRequest): Record<string, string> =>
    Object.fromEntries(new URLSearchParams(request.request.params.toString()));

  beforeEach(async () => {
    localStorage.clear();
    await TestBed.configureTestingModule({
      imports: [CoinGrantsAuditPanelComponent],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideFakeI18n(),
        UserLookupService,
      ],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(CoinGrantsAuditPanelComponent);
    await settle();
  });

  afterEach(() => {
    localStorage.clear();
  });

  it('asks the first page of the last seven days, with instants that carry their zone', () => {
    const params = paramsOf(entriesRequest());
    expect(params['page']).toBe('0');
    expect(params['size']).toBe('20');
    expect(params['from']).toMatch(/Z$/);
    expect(params['course_id']).toBeUndefined();
  });

  it('remembers the rows per page across reloads and asks that many rows', async () => {
    entriesRequest().flush(PAGE);
    await settle();

    panel().setPageSize(50);
    await settle();

    expect(paramsOf(entriesRequest())['size']).toBe('50');
    expect(localStorage.getItem('tpi.pageSize.admin.audit.coinGrants')).toBe('50');
  });

  it('lists what Accounting answers', async () => {
    entriesRequest().flush(PAGE);
    await settle();
    fixture.detectChanges();
    expect(host().querySelector('app-coin-grants-audit-table')).not.toBeNull();
    expect(panel().total()).toBe(1);
  });

  it('says manual grants are turned off when Accounting answers 404, with no retry', async () => {
    entriesRequest().flush(null, { status: 404, statusText: 'Not Found' });
    await settle();
    fixture.detectChanges();
    expect(panel().failure()).toEqual({
      messageKey: 'admin.backoffice.audit.coinGrants.table.unavailable',
      retryable: false,
    });
    expect(host().textContent).toContain('admin.backoffice.audit.coinGrants.table.unavailable');
  });

  it('filters by course and student on the server, back on the first page', async () => {
    entriesRequest().flush(PAGE);
    panel().goToPage(3);
    panel().setCourse('c1');
    panel().setStudent('s1');
    await settle();
    const params = paramsOf(entriesRequest());
    expect([params['course_id'], params['student_id'], params['page']]).toEqual(['c1', 's1', '0']);
  });

  it('asks the course of an adjustment first, then its policy and its students', async () => {
    entriesRequest().flush(PAGE);
    panel().openAdjust();
    await settle();
    expect(http.match(request => request.url.includes('/courses/'))).toEqual([]);

    panel().pickAdjustCourse('c1');
    await settle();
    const policy = http.expectOne(request =>
      request.url.endsWith('/courses/c1/coin-grants/policy'),
    );
    expect(
      http.match(request => request.url.includes('/course-cohorts/c1/participants')).length,
    ).toBe(1);
    policy.flush(POLICY);
    await settle();
    fixture.detectChanges();
    expect(panel().adjustPolicyValue()?.maxAmount).toBe(100);
  });

  it('says why a course cannot be adjusted when Accounting refuses it', async () => {
    entriesRequest().flush(PAGE);
    panel().openAdjust();
    panel().pickAdjustCourse('c1');
    await settle();
    http
      .expectOne(request => request.url.endsWith('/courses/c1/coin-grants/policy'))
      .flush(null, { status: 403, statusText: 'Forbidden' });
    await settle();
    expect(panel().adjustPolicyProblemKey()).toBe('accounting.coinAdjustment.errors.forbidden');
  });

  it('offers "Ajuste de crédito" and "Anular" only when the policy of the organization allows', async () => {
    entriesRequest().flush(PAGE);
    await settle();
    fixture.detectChanges();
    expect(host().textContent).not.toContain('accounting.coinAdjustment.open');

    organizationPolicy().flush({ ...POLICY, canVoid: true });
    await settle();
    fixture.detectChanges();
    expect(panel().canAdjust()).toBe(true);
    expect(panel().canVoid()).toBe(true);
    expect(host().textContent).toContain('accounting.coinAdjustment.open');
  });

  it('hides both actions when Accounting refuses the policy of the organization', async () => {
    organizationPolicy().flush(null, { status: 403, statusText: 'Forbidden' });
    await settle();
    fixture.detectChanges();
    expect(panel().canAdjust()).toBe(false);
    expect(panel().canVoid()).toBe(false);
    expect(host().textContent).not.toContain('accounting.coinAdjustment.open');
  });

  it('voids the entry open after confirming, and reads the list again', async () => {
    entriesRequest().flush(PAGE);
    organizationPolicy().flush({ ...POLICY, canVoid: true });
    await settle();
    panel().showDetail('e1');
    panel().askVoid('Error de carga');
    expect(panel().pendingVoid()?.entry.ledgerEntryId).toBe('e1');

    panel().confirmVoid();
    const request = http.expectOne(r => r.url.endsWith('/courses/c1/coin-grants/entries/e1/void'));
    expect(request.request.method).toBe('POST');
    const body = request.request.body as { voidId: string; reason?: string };
    expect(body.reason).toBe('Error de carga');
    expect(body.voidId).toMatch(/^[0-9a-f-]{36}$/);
    expect(panel().voidingId()).toBe('e1');

    request.flush({ ...PAGE.content[0], voided: true, voidedBy: 'a1', voidEntryId: 'r1' });
    await settle();
    expect(panel().voidingId()).toBeNull();
    expect(panel().openEntry()?.voided).toBe(true);
    expect(entriesRequest()).toBeTruthy();
  });

  it('keeps the void id on a retry and tells the failure by its code', async () => {
    entriesRequest().flush(PAGE);
    organizationPolicy().flush({ ...POLICY, canVoid: true });
    await settle();
    panel().showDetail('e1');

    panel().askVoid('');
    panel().confirmVoid();
    const first = http.expectOne(r => r.url.endsWith('/entries/e1/void'));
    const firstId = (first.request.body as { voidId: string }).voidId;
    expect(Object.keys(first.request.body as object)).toEqual(['voidId']);
    first.flush(null, { status: 503, statusText: 'Unavailable' });
    expect(panel().openVoidFailure()).toBe('retry');

    panel().askVoid('');
    panel().confirmVoid();
    const second = http.expectOne(r => r.url.endsWith('/entries/e1/void'));
    expect((second.request.body as { voidId: string }).voidId).toBe(firstId);
    second.flush(
      { code: 'ACCOUNTING_COIN_GRANT_VOID_INSUFFICIENT_BALANCE' },
      { status: 422, statusText: 'Unprocessable' },
    );
    expect(panel().openVoidFailure()).toBe('insufficientBalance');
  });

  it('offers only the students with an active account in the course', async () => {
    entriesRequest().flush(PAGE);
    panel().openAdjust();
    panel().pickAdjustCourse('c1');
    await settle();
    http
      .expectOne(request => request.url.includes('/course-cohorts/c1/participants'))
      .flush({
        content: [
          { userId: 's1', fullName: 'Ana Real', studentNumber: '1' },
          { userId: 's2', fullName: 'Luis Gómez', studentNumber: '2' },
        ],
        page: 0,
        size: 100,
        totalElements: 2,
        totalPages: 1,
      });
    await settle();
    expect(panel().adjustListLoading()).toBe(true);
    expect(panel().adjustStudents()).toEqual([]);

    const accounts = http.expectOne(request =>
      request.url.endsWith('/courses/c1/accounts/balances'),
    );
    expect(accounts.request.params.get('status')).toBe('ACTIVE');
    accounts.flush({ content: [{ studentId: 's2' }], totalPages: 1 });
    await settle();
    expect(
      panel()
        .adjustStudents()
        .map(student => student.userId),
    ).toEqual(['s2']);
    expect(panel().adjustListLoading()).toBe(false);
  });

  it('says the list failed when the accounts cannot be read', async () => {
    entriesRequest().flush(PAGE);
    panel().openAdjust();
    panel().pickAdjustCourse('c1');
    await settle();
    http
      .expectOne(request => request.url.endsWith('/courses/c1/accounts/balances'))
      .flush(null, { status: 503, statusText: 'Unavailable' });
    await settle();
    expect(panel().adjustListFailed()).toBe(true);
  });
});
