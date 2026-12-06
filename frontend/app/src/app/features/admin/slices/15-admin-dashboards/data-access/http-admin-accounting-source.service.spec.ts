// @vitest-environment jsdom
import '@angular/compiler';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized
}

import { API } from '../../../../../core/config/api.config';
import type { AccountingMetricsData } from './admin-dashboards.models';
import { HttpAdminAccountingSource } from './http-admin-accounting-source.service';

describe('HttpAdminAccountingSource', () => {
  let source: HttpAdminAccountingSource;
  let httpMock: HttpTestingController;

  beforeEach(() => {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    source = TestBed.inject(HttpAdminAccountingSource);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
    TestBed.resetTestingModule();
  });

  const request = (): ReturnType<HttpTestingController['expectOne']> =>
    httpMock.expectOne(req => req.url.startsWith(API.accountingEconomySummary));

  describe.each([403, 503])('when the economy summary answers %i', status => {
    it('getAccountingData_failure_propagatesTheErrorInsteadOfZeros', () => {
      // GIVEN
      const values: AccountingMetricsData[] = [];
      let failure: { status?: number } | undefined;

      // WHEN
      source.getAccountingData('2026-10-18', '2026-10-25').subscribe({
        next: data => values.push(data),
        error: (error: { status?: number }) => {
          failure = error;
        },
      });
      request().flush('nope', { status, statusText: 'error' });

      // THEN
      expect(values.length).toBe(0);
      expect(failure?.status).toBe(status);
    });
  });

  it('getAccountingData_genuineZeros_areShownAsZeroNotUnavailable', () => {
    // GIVEN a backend that answers with real zeros
    let data: AccountingMetricsData | undefined;

    // WHEN
    source.getAccountingData().subscribe(value => {
      data = value;
    });
    request().flush({
      cohorts: { withAccounts: 0 },
      coins: { earned: 0, spent: 0, inCirculation: 0, reserved: 0, averagePerStudent: 0 },
      lives: { lostTotal: 0, studentsWithoutLives: 0, averagePerStudent: 0 },
    });

    // THEN
    expect(data?.totalCoins).toBe(0);
    expect(data?.coinsEarned).toBe(0);
    expect(data?.coinsSpent).toBe(0);
    expect(data?.avgCoinsPerStudent).toBe(0);
    expect(data?.totalLives).toBe(0);
    expect(data?.studentsWithoutLives).toBe(0);
    expect(data?.cohortsWithAccounts).toBe(0);
  });

  it('getAccountingData_fieldsTheBackendOmits_areUnavailableNotZero', () => {
    // GIVEN a backend that leaves out the lives block and one coin figure
    let data: AccountingMetricsData | undefined;

    // WHEN
    source.getAccountingData().subscribe(value => {
      data = value;
    });
    request().flush({ cohorts: { withAccounts: 2 }, coins: { earned: 40 } });

    // THEN
    expect(data?.coinsEarned).toBe(40);
    expect(data?.cohortsWithAccounts).toBe(2);
    expect(data?.coinsSpent).toBeNull();
    expect(data?.totalCoins).toBeNull();
    expect(data?.totalLives).toBeNull();
    expect(data?.studentsWithoutLives).toBeNull();
  });

  describe('request', () => {
    it('getAccountingData_twoDays_sendsZonedInstantsWithAnExclusiveEnd', () => {
      // GIVEN / WHEN
      source.getAccountingData('2026-10-28', '2026-11-04').subscribe();
      const call = httpMock.expectOne(req => req.url === API.accountingEconomySummary);

      // THEN `to` is the start of the day after the last one, across the month end
      expect(call.request.params.get('from')).toBe('2026-10-28T00:00:00-03:00');
      expect(call.request.params.get('to')).toBe('2026-11-05T00:00:00-03:00');
      call.flush({});
    });

    it('getAccountingData_withoutCourse_callsThePlatformSummaryWithoutCourseId', () => {
      // GIVEN / WHEN
      source.getAccountingData('2026-10-28', '2026-11-04').subscribe();
      const call = httpMock.expectOne(req => req.url === API.accountingEconomySummary);

      // THEN
      expect(call.request.params.has('courseId')).toBe(false);
      call.flush({});
    });

    it('getAccountingData_withCourse_callsTheCourseSummaryWithTheSameWindow', () => {
      // GIVEN / WHEN
      source.getAccountingData('2026-10-28', '2026-11-04', 'c1').subscribe();
      const call = httpMock.expectOne(req => req.url === API.accountingCourseEconomySummary('c1'));

      // THEN the course goes in the path, never as a query parameter
      expect(call.request.params.get('from')).toBe('2026-10-28T00:00:00-03:00');
      expect(call.request.params.get('to')).toBe('2026-11-05T00:00:00-03:00');
      expect(call.request.params.has('courseId')).toBe(false);
      call.flush({});
    });

    it('getAccountingData_withoutDays_sendsNoWindow', () => {
      // GIVEN / WHEN
      source.getAccountingData().subscribe();
      const call = request();

      // THEN
      expect(call.request.params.keys()).toEqual([]);
      call.flush({});
    });
  });

  describe('course summary', () => {
    const courseRequest = (): ReturnType<HttpTestingController['expectOne']> =>
      httpMock.expectOne(API.accountingCourseEconomySummary('c1'));

    it('getAccountingData_courseGenuineZeros_areShownAsZeroNotUnavailable', () => {
      // GIVEN a course that answers with real zeros
      let data: AccountingMetricsData | undefined;

      // WHEN
      source.getAccountingData(undefined, undefined, 'c1').subscribe(value => {
        data = value;
      });
      courseRequest().flush({
        coins: { earned: 0, spent: 0, inCirculation: 0, reserved: 0, averagePerStudent: 0 },
        lives: { lostTotal: 0, studentsWithoutLives: 0, averagePerStudent: 0 },
      });

      // THEN
      expect(data?.totalCoins).toBe(0);
      expect(data?.coinsEarned).toBe(0);
      expect(data?.coinsSpent).toBe(0);
      expect(data?.coinsReserved).toBe(0);
      expect(data?.avgCoinsPerStudent).toBe(0);
      expect(data?.totalLives).toBe(0);
      expect(data?.studentsWithoutLives).toBe(0);
    });

    it('getAccountingData_courseWithoutActiveAccounts_leavesTheAverageAndCohortsUnavailable', () => {
      // GIVEN a course summary: no `cohorts`, and a null average for a cohort without active accounts
      let data: AccountingMetricsData | undefined;

      // WHEN
      source.getAccountingData(undefined, undefined, 'c1').subscribe(value => {
        data = value;
      });
      courseRequest().flush({
        coins: { earned: 40, spent: 0, inCirculation: 40, reserved: 0, averagePerStudent: null },
        lives: { lostTotal: 0, studentsWithoutLives: 0, averagePerStudent: null },
      });

      // THEN
      expect(data?.coinsEarned).toBe(40);
      expect(data?.coinsSpent).toBe(0);
      expect(data?.avgCoinsPerStudent).toBeNull();
      expect(data?.cohortsWithAccounts).toBeNull();
    });
  });
});
