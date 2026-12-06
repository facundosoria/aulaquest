import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { environment } from '../../../../environments/environment';
import { DEV_GOD_MODE_ENABLED, DevMockBankService } from './dev-mock-bank.service';

const BALANCE_URL = '/api/market/dev/mock-bank/balance';

describe('DevMockBankService', () => {
  let service: DevMockBankService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(DevMockBankService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('follows the development-only environment flag', () => {
    expect(TestBed.inject(DEV_GOD_MODE_ENABLED)).toBe(
      environment.godMode && !environment.production,
    );
  });

  it('stays idle without a course id', () => {
    TestBed.runInInjectionContext(() => service.balance(signal(undefined)));

    TestBed.tick();

    http.expectNone(() => true);
  });

  it('reads the balance with a snake_case course_id param and returns camelCase', async () => {
    const appRef = TestBed.inject(ApplicationRef);
    const resource = TestBed.runInInjectionContext(() => service.balance(signal('c-1')));

    TestBed.tick();

    const req = http.expectOne(r => r.url === BALANCE_URL);
    expect(req.request.method).toBe('GET');
    expect(req.request.urlWithParams).toBe(`${BALANCE_URL}?course_id=c-1`);
    req.flush({ student_id: 's-1', course_id: 'c-1', balance: 120, unlimited: false });
    await appRef.whenStable();

    expect(resource.value()).toEqual({
      studentId: 's-1',
      courseId: 'c-1',
      balance: 120,
      unlimited: false,
    });
  });

  it('credits coins with a snake_case body', () => {
    service.credit('c-1', 100).subscribe();

    const req = http.expectOne(`${BALANCE_URL}/credit`);
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ course_id: 'c-1', amount: 100 });
    req.flush({});
  });

  it('sets the exact balance with a snake_case body', () => {
    service.setBalance('c-1', 0).subscribe();

    const req = http.expectOne(BALANCE_URL);
    expect(req.request.method).toBe('PUT');
    expect(req.request.body).toEqual({ course_id: 'c-1', balance: 0 });
    req.flush({});
  });
});
