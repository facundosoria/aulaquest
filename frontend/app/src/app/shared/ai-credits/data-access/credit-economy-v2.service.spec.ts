import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import {
  FIXTURE_COHORT,
  FIXTURE_STUDENT,
  MANAGED_ECONOMY,
  MANAGED_FROZEN_POSITION,
  MY_FUNDING_REQUESTS,
  READY_ACTIVATION,
} from '../testing/credit-economy-v2.fixtures';
import { CreditEconomyV2Service, type CreditEconomyScope } from './credit-economy-v2.service';

const BASE = '/api/llm/v2/credits/courses/' + FIXTURE_COHORT;

describe('CreditEconomyV2Service', () => {
  let http: HttpTestingController;
  let service: CreditEconomyV2Service;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(CreditEconomyV2Service);
  });
  afterEach(() => http.verify({ ignoreCancelled: true }));

  function tick(): void {
    TestBed.inject(ApplicationRef).tick();
  }
  async function settle(): Promise<void> {
    await Promise.resolve();
    tick();
  }

  it('reads the cohort economy quietly, without identity headers, and translates wire keys', async () => {
    const economy = TestBed.runInInjectionContext(() =>
      service.economyResource(() => ({ cohortId: FIXTURE_COHORT })),
    );
    tick();
    const req = http.expectOne(BASE + '/economy');
    expect(req.request.method).toBe('GET');
    expect(req.request.headers.has('X-User-Id')).toBe(false);
    expect(req.request.headers.has('X-Organization-Id')).toBe(false);
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush(MANAGED_ECONOMY);
    await settle();
    expect(economy.value()?.mode).toBe('MANAGED');
    expect(economy.value()?.policyVersion).toBe('CREDITS_V1');
    expect(economy.value()?.finances.distributable).toBe('0.000');
  });

  it('reads the own position and history without sending a student id', async () => {
    const scope = (): CreditEconomyScope => ({ cohortId: FIXTURE_COHORT });
    const [position, history] = TestBed.runInInjectionContext(() => [
      service.myPositionResource(scope),
      service.myHistoryResource(scope),
    ]);
    tick();
    const me = http.expectOne(BASE + '/me');
    expect(me.request.params.keys()).toEqual([]);
    me.flush(MANAGED_FROZEN_POSITION);
    http.expectOne(BASE + '/me/history').flush([
      {
        id: '55555555-5555-4555-8555-555555555555',
        operation: 'market.order.withdraw',
        dimension: 'ALLOCATION',
        amount: '-40000.000',
        occurred_at: '2026-11-12T10:00:00Z',
        domain: null,
      },
    ]);
    await settle();
    expect(position.value()?.balance.usable).toBe('20000.000');
    expect(position.value()?.restrictions.frozenUnreserved).toBe('80000.000');
    expect(position.value()?.breakdown?.[2].frozenUnreserved).toBe('40000.000');
    expect(history.value()?.[0].occurredAt).toBe('2026-11-12T10:00:00Z');
  });

  it('rejects an answer for another cohort, so a stale context is never shown', async () => {
    const position = TestBed.runInInjectionContext(() =>
      service.myPositionResource(() => ({ cohortId: FIXTURE_COHORT })),
    );
    tick();
    http
      .expectOne(BASE + '/me')
      .flush({ ...MANAGED_FROZEN_POSITION, course_cohort_id: 'another-cohort' });
    await settle();
    expect(position.error()).toBeTruthy();
    expect(position.hasValue()).toBe(false);
  });

  it('reads one student for the teacher and rejects an answer about another student', async () => {
    const scope = signal({ cohortId: FIXTURE_COHORT, studentId: FIXTURE_STUDENT });
    const student = TestBed.runInInjectionContext(() => service.studentPositionResource(scope));
    tick();
    http.expectOne(BASE + '/students/' + FIXTURE_STUDENT).flush(MANAGED_FROZEN_POSITION);
    await settle();
    expect(student.value()?.studentId).toBe(FIXTURE_STUDENT);
    scope.set({ cohortId: FIXTURE_COHORT, studentId: 'other-student' });
    tick();
    http.expectOne(BASE + '/students/other-student').flush(MANAGED_FROZEN_POSITION);
    await settle();
    expect(student.error()).toBeTruthy();
  });

  it('reads funding lists and the activation diagnosis from their own routes', async () => {
    const scope = (): CreditEconomyScope => ({ cohortId: FIXTURE_COHORT });
    const [requests, sources, limits, activation, fundingEconomy] = TestBed.runInInjectionContext(
      () => [
        service.myFundingRequestsResource(scope),
        service.fundingSourcesResource(scope),
        service.fundingLimitsResource(scope),
        service.activationResource(scope),
        service.fundingEconomyResource(scope),
      ],
    );
    tick();
    http.expectOne(BASE + '/funding/requests/me').flush(MY_FUNDING_REQUESTS);
    http.expectOne(BASE + '/funding/sources').flush(MY_FUNDING_REQUESTS);
    http.expectOne(BASE + '/funding/limits').flush({ unexpected: true });
    http.expectOne(BASE + '/economy/activation').flush(READY_ACTIVATION);
    http.expectOne(BASE + '/funding/economy').flush(MANAGED_ECONOMY);
    await settle();
    expect(requests.value()?.[0].approval).toBe('PENDING');
    expect(sources.value()).toHaveLength(1);
    expect(limits.error()).toBeTruthy();
    expect(activation.value()?.reconciled).toBe(true);
    expect(fundingEconomy.value()?.version).toBe(7);
  });

  it('sends nothing until a cohort is resolved', () => {
    TestBed.runInInjectionContext(() => [
      service.economyResource(() => undefined),
      service.myPositionResource(() => ({ cohortId: '' })),
      service.studentPositionResource(() => ({ cohortId: FIXTURE_COHORT, studentId: '' })),
    ]);
    tick();
    http.expectNone(() => true);
  });
});
