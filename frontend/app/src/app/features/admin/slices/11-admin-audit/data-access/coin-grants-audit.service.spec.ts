import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { HttpErrorResponse } from '@angular/common/http';

import {
  toCoinGrantVoidFailure,
  toZonedInstant,
  voidFailureNeedsReload,
  type CoinGrantEntryDto,
  type CoinGrantsAuditQuery,
} from './coin-grants-audit.models';
import { CoinGrantsAuditService } from './coin-grants-audit.service';

const QUERY: CoinGrantsAuditQuery = {
  courseId: '',
  requestedBy: '',
  studentId: '',
  from: '',
  to: '',
  page: 0,
  pageSize: 10,
};

describe('toZonedInstant', () => {
  it('turns a local day and time into an instant with its zone', () => {
    const instant = toZonedInstant('2026-11-07T00:00');
    expect(instant).toMatch(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{3}Z$/);
    expect(new Date(instant).getTime()).toBe(new Date('2026-11-07T00:00').getTime());
  });

  it('leaves an empty or broken bound empty', () => {
    expect(toZonedInstant('')).toBe('');
    expect(toZonedInstant('no es fecha')).toBe('');
  });
});

describe('toCoinGrantVoidFailure', () => {
  const failure = (status: number, code?: string): HttpErrorResponse =>
    new HttpErrorResponse({ status, error: code ? { code } : null });

  it('reads the code of Accounting first', () => {
    expect(toCoinGrantVoidFailure(failure(409, 'ACCOUNTING_COIN_GRANT_ALREADY_VOIDED'))).toBe(
      'alreadyVoided',
    );
    expect(
      toCoinGrantVoidFailure(failure(422, 'ACCOUNTING_COIN_GRANT_VOID_INSUFFICIENT_BALANCE')),
    ).toBe('insufficientBalance');
    expect(toCoinGrantVoidFailure(failure(403, 'ACCOUNTING_COIN_GRANT_VOID_NOT_AUTHOR'))).toBe(
      'notAuthor',
    );
  });

  it('falls back on the status, and reads the list again when it no longer matches', () => {
    expect(toCoinGrantVoidFailure(failure(403))).toBe('forbidden');
    expect(toCoinGrantVoidFailure(failure(404))).toBe('notFound');
    expect(toCoinGrantVoidFailure(failure(503))).toBe('retry');
    expect(voidFailureNeedsReload('notFound')).toBe(true);
    expect(voidFailureNeedsReload('retry')).toBe(false);
  });
});

describe('CoinGrantsAuditService', () => {
  let service: CoinGrantsAuditService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(CoinGrantsAuditService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  function ask(query: CoinGrantsAuditQuery): URLSearchParams {
    TestBed.runInInjectionContext(() => service.entriesResource(() => query));
    TestBed.tick();
    const request = http.expectOne(r => r.url.endsWith('/accounting/coin-grants/entries'));
    request.flush({ content: [], page: 0, size: 10, totalElements: 0, totalPages: 0 });
    return new URLSearchParams(request.request.params.toString());
  }

  it('asks only the page without filters', () => {
    const params = ask(QUERY);
    expect([...params.keys()].sort()).toEqual(['page', 'size']);
  });

  it('sends every filter in snake_case', () => {
    const params = ask({
      ...QUERY,
      courseId: 'c1',
      requestedBy: 'p1',
      studentId: 's1',
      from: '2026-11-01T03:00:00.000Z',
      to: '2026-11-08T03:00:00.000Z',
      page: 2,
      pageSize: 25,
    });
    expect(Object.fromEntries(params)).toEqual({
      page: '2',
      size: '25',
      course_id: 'c1',
      requested_by: 'p1',
      student_id: 's1',
      from: '2026-11-01T03:00:00.000Z',
      to: '2026-11-08T03:00:00.000Z',
    });
  });

  it('voids one entry in its course, with the void id and the reason', () => {
    const entry = { ledgerEntryId: 'e 1', courseId: 'c/1' } as CoinGrantEntryDto;
    service.voidEntry(entry, { voidId: 'v1', reason: 'Error' }).subscribe();
    const request = http.expectOne(r =>
      r.url.endsWith('/accounting/courses/c%2F1/coin-grants/entries/e%201/void'),
    );
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({ voidId: 'v1', reason: 'Error' });
    request.flush({});
  });

  it('reads the policy of the organization', () => {
    TestBed.runInInjectionContext(() => service.organizationPolicyResource());
    TestBed.tick();
    http.expectOne(r => r.url.endsWith('/accounting/coin-grants/policy')).flush({});
  });

  it('reads the reason of a void from the history of the student, around its moment', async () => {
    const voided = {
      courseId: 'c1',
      studentId: 's1',
      voided: true,
      voidEntryId: 'r1',
      voidedDatetime: '2026-11-08T10:00:00.000Z',
    } as CoinGrantEntryDto;
    const resource = TestBed.runInInjectionContext(() => service.voidReasonResource(() => voided));
    TestBed.tick();
    const request = http.expectOne(r => r.url.endsWith('/courses/c1/accounts/s1/coins-movements'));
    expect(request.request.params.get('from')).toBe('2026-11-08T09:59:59.000Z');
    expect(request.request.params.get('to')).toBe('2026-11-08T10:00:01.000Z');
    request.flush({
      content: [
        { id: 'x', description: 'Otro movimiento' },
        { id: 'r1', description: 'Se cargó dos veces' },
      ],
    });
    await new Promise(resolve => setTimeout(resolve));
    TestBed.tick();
    expect(resource.value()).toBe('Se cargó dos veces');
  });

  it('asks nothing for an entry in force', () => {
    TestBed.runInInjectionContext(() =>
      service.voidReasonResource(() => ({ voided: false }) as CoinGrantEntryDto),
    );
    TestBed.tick();
    http.expectNone(r => r.url.includes('/coins-movements'));
  });
});
