import { expect, it } from 'vitest';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { ApplicationRef, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { firstValueFrom } from 'rxjs';

import { toConsumptionProblem } from './consumption-error';
import { SKIP_ERROR_TOAST } from '../../../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../../../core/interceptors/case-converter.interceptor';

import {
  GLOBAL_SCOPE,
  LlmScope,
  MINE_SCOPE,
} from '../../09-llm-providers/data-access/llm-provider.models';
import { AI_DOMAINS, AiDomain, ConsumptionFilters, TimeseriesQuery } from './ai-consumption.models';
import {
  AiConsumptionService,
  IDEMPOTENCY_KEY_HEADER,
  toFilterParams,
} from './ai-consumption.service';

const BASE = '/api/llm/admin/consumption';

describe('AiConsumptionService', () => {
  let service: AiConsumptionService;
  let controller: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(AiConsumptionService);
    controller = TestBed.inject(HttpTestingController);
  });

  afterEach(() => controller.verify());

  /** Creates a resource in an injection context and lets it send its request. */
  function start<T>(create: () => T): T {
    const resource = TestBed.runInInjectionContext(create);
    TestBed.inject(ApplicationRef).tick();
    return resource;
  }

  function expectGet(path: string): TestRequest {
    const request = controller.expectOne(candidate => candidate.url === `${BASE}${path}`);
    expect(request.request.method).toBe('GET');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    return request;
  }

  describe('toFilterParams', () => {
    it('writes the filters in snake_case and leaves out the empty dates', () => {
      expect(toFilterParams({ includeNonAi: false })).toEqual({ include_non_ai: false });
      expect(toFilterParams({ from: '2026-10-01', to: '2026-10-10', includeNonAi: true })).toEqual({
        include_non_ai: true,
        from: '2026-10-01',
        to: '2026-10-10',
      });
    });
  });

  it('asks for the summary with the filters and reads it in camelCase, amounts kept as text', async () => {
    const filters = signal<ConsumptionFilters | undefined>({
      to: '2026-10-10',
      includeNonAi: false,
    });
    const summary = start(() => service.summaryResource(filters));

    const request = expectGet('/summary');
    expect(request.request.params.get('to')).toBe('2026-10-10');
    expect(request.request.params.get('include_non_ai')).toBe('false');
    request.flush({
      period: { from: '2026-10-01', to: '2026-10-10' },
      include_non_ai: false,
      month: { cost_usd: '5.0000', ceiling_used_pct: '25.00', is_partial: true },
      balance: { funded_usd: '60.0000', consumed_usd: '18.2500', remaining_usd: '41.7500' },
      estimated: true,
    });
    await TestBed.inject(ApplicationRef).whenStable();

    expect(summary.value()?.month.costUsd).toBe('5.0000');
    expect(summary.value()?.month.isPartial).toBe(true);
    expect(summary.value()?.balance.remainingUsd).toBe('41.7500');
  });

  it('holds the summary request while there are no filters', () => {
    start(() => service.summaryResource(() => undefined));

    controller.expectNone(() => true);
  });

  it('asks for the providers with the period and include_non_ai', () => {
    start(() =>
      service.providersResource(() => ({
        from: '2026-10-01',
        to: '2026-10-23',
        includeNonAi: true,
      })),
    );

    const params = expectGet('/providers').request.params;
    expect(params.get('include_non_ai')).toBe('true');
    expect(params.get('from')).toBe('2026-10-01');
    expect(params.get('to')).toBe('2026-10-23');
  });

  it('asks for the providers without filters when omitted, so the backend uses the month', () => {
    start(() => service.providersResource());

    expect(expectGet('/providers').request.params.keys()).toEqual([]);
  });

  it('asks for the domain ranking with the filters', () => {
    start(() => service.domainsResource(() => ({ from: '2026-10-01', includeNonAi: false })));

    expect(expectGet('/domains').request.params.get('from')).toBe('2026-10-01');
  });

  it('asks for the detail of the chosen domain only', () => {
    const domain = signal<AiDomain | undefined>(undefined);
    start(() => service.domainDetailResource(domain, () => ({ includeNonAi: false })));
    controller.expectNone(() => true);

    domain.set('personalized_challenge');
    TestBed.inject(ApplicationRef).tick();

    expectGet('/domains/personalized_challenge');
  });

  it('always sends the granularity of the timeseries and the domain only when one is chosen', () => {
    const query = signal<TimeseriesQuery>({ granularity: 'week', includeNonAi: false });
    start(() => service.timeseriesResource(query));

    const all = expectGet('/timeseries');
    expect(all.request.params.get('granularity')).toBe('week');
    expect(all.request.params.has('domain')).toBe(false);
    all.flush({ points: [] });

    query.set({ granularity: 'day', domain: 'rag', includeNonAi: false });
    TestBed.inject(ApplicationRef).tick();

    const one = expectGet('/timeseries');
    expect(one.request.params.get('granularity')).toBe('day');
    expect(one.request.params.get('domain')).toBe('rag');
  });

  describe('allDomainDetailsResource', () => {
    const detailRequests = (): TestRequest[] =>
      controller.match(candidate => candidate.url.startsWith(`${BASE}/domains/`));

    it('allDomainDetailsResource_oneDomainFails_answersEveryDomainWithItsOwnOutcome', async () => {
      // GIVEN
      const details = start(() =>
        service.allDomainDetailsResource(() => ({
          from: '2026-10-16',
          to: '2026-10-23',
          includeNonAi: false,
        })),
      );
      const requests = detailRequests();

      // WHEN
      for (const request of requests) {
        if (request.request.url.endsWith('/rag')) {
          request.flush({ status: 500 }, { status: 500, statusText: 'Server Error' });
        } else {
          request.flush({ domain: request.request.url.split('/').at(-1), calls: 0, models: [] });
        }
      }
      await TestBed.inject(ApplicationRef).whenStable();

      // THEN
      expect(requests.map(request => request.request.url.split('/').at(-1))).toEqual([
        ...AI_DOMAINS,
      ]);
      expect(requests[0].request.params.get('from')).toBe('2026-10-16');
      expect(requests[0].request.params.get('include_non_ai')).toBe('false');
      expect(requests.every(request => request.request.context.get(SKIP_ERROR_TOAST))).toBe(true);
      const outcomes = details.value() ?? [];
      expect(outcomes.length).toBe(AI_DOMAINS.length);
      expect(outcomes.filter(outcome => 'error' in outcome).map(outcome => outcome.domain)).toEqual(
        ['rag'],
      );
    });

    it('allDomainDetailsResource_asksT07ForTheFourteenDomainsItRecords', () => {
      // GIVEN / WHEN
      start(() =>
        service.allDomainDetailsResource(() => ({
          from: '2026-10-16',
          to: '2026-10-23',
          includeNonAi: false,
        })),
      );

      // THEN: authoring, practical_grader and assistant calls would be left out of every total otherwise
      expect(detailRequests().map(request => request.request.url.split('/').at(-1))).toEqual([
        'tutor',
        'agent',
        'personalized_challenge',
        'evaluator',
        'rag',
        'moderation',
        'generator',
        'authoring',
        'open_answer_grader',
        'practical_grader',
        'calibration_copilot',
        'assistant',
        'platform',
        'unattributed',
      ]);
    });

    it('allDomainDetailsResource_noFilters_holdsTheRequests', () => {
      // GIVEN / WHEN
      start(() => service.allDomainDetailsResource(() => undefined));

      // THEN
      expect(detailRequests().length).toBe(0);
    });
  });

  describe('allUsersResource', () => {
    /** One page of the wire answer, with one row per user id. */
    function wirePage(page: number, totalPages: number, userIds: string[]): object {
      return {
        role: 'STUDENT',
        include_non_ai: false,
        estimated: true,
        items: userIds.map(id => ({
          user_id: id,
          course_cohort_id: 'c-1',
          allocated_usd: '1.0000',
          consumed_usd: '0.5000',
          remaining_usd: '0.5000',
          calls: 1,
          tokens: 10,
        })),
        course_pools: [
          {
            course_cohort_id: 'c-1',
            total_usd: '9.0000',
            allocated_usd: '1.0000',
            available_usd: '8.0000',
          },
        ],
        page: { number: page, size: 100, total_items: 250, total_pages: totalPages },
      };
    }

    const usersRequests = (): TestRequest[] =>
      controller.match(candidate => candidate.url === `${BASE}/users`);

    it('allUsersResource_onePage_asksOncePerRoleWithTheLargestPageAndNoDateRange', async () => {
      // GIVEN
      const users = start(() =>
        service.allUsersResource(() => ({
          role: 'STUDENT',
          courseCohortId: 'c-1',
          includeNonAi: false,
        })),
      );

      // WHEN
      const [request] = usersRequests();
      request.flush(wirePage(0, 1, ['u-1', 'u-2']));
      await TestBed.inject(ApplicationRef).whenStable();

      // THEN
      const params = request.request.params;
      expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      expect([params.get('role'), params.get('course_cohort_id')]).toEqual(['STUDENT', 'c-1']);
      expect([params.get('page'), params.get('size')]).toEqual(['0', '100']);
      expect(params.has('from') || params.has('to')).toBe(false);
      expect(users.value()?.items.map(item => item.userId)).toEqual(['u-1', 'u-2']);
    });

    it('allUsersResource_severalPages_asksTheRestAndJoinsThemInTheServiceOrder', async () => {
      // GIVEN
      const users = start(() =>
        service.allUsersResource(() => ({ role: 'STUDENT', includeNonAi: false })),
      );
      usersRequests()[0].flush(wirePage(0, 3, ['u-1']));
      await Promise.resolve();

      // WHEN: the other two pages are asked at once and answer
      const rest = usersRequests();
      expect(rest.map(request => request.request.params.get('page'))).toEqual(['1', '2']);
      rest[1].flush(wirePage(2, 3, ['u-3']));
      rest[0].flush(wirePage(1, 3, ['u-2']));
      await TestBed.inject(ApplicationRef).whenStable();

      // THEN: every row, in page order, and each course pool once
      expect(users.value()?.items.map(item => item.userId)).toEqual(['u-1', 'u-2', 'u-3']);
      expect(users.value()?.coursePools.length).toBe(1);
      expect(users.value()?.page.totalItems).toBe(3);
    });

    it('allUsersResource_noQuery_holdsTheRequest', () => {
      // GIVEN
      const noQuery = (): undefined => undefined;

      // WHEN
      start(() => service.allUsersResource(noQuery));

      // THEN
      expect(usersRequests().length).toBe(0);
    });
  });

  it('credentialsResource_readsTheBalanceOfEveryGlobalAndCourseKey', async () => {
    const keys = start(() =>
      service.credentialsResource(() => ({
        page: 0,
        size: 10,
        q: '',
        sort: 'key-asc',
        includeNonAi: false,
      })),
    );

    const request = expectGet('/credentials');
    expect(request.request.params.get('page')).toBe('0');
    expect(request.request.params.get('size')).toBe('10');
    expect(request.request.params.get('sort')).toBe('key-asc');
    request.flush({
      items: [{ credential_id: 'k-1', funded_usd: '20.0000', last_movement: null }],
      page: { number: 0, size: 10, total_items: 1, total_pages: 1 },
    });
    await TestBed.inject(ApplicationRef).whenStable();

    expect(keys.value()?.items[0] as unknown).toEqual({
      credentialId: 'k-1',
      fundedUsd: '20.0000',
      lastMovement: null,
    });
  });

  it('myCredentialsResource_readsMyOwnKeysFromTheMeEndpoint', async () => {
    const keys = start(() => service.myCredentialsResource());

    const request = controller.expectOne(
      candidate => candidate.url === '/api/llm/me/ai-consumption/credentials',
    );
    expect(request.request.method).toBe('GET');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({ items: [{ credential_id: 'k-1', scope: 'USER', period_spent_usd: '1.2500' }] });
    await TestBed.inject(ApplicationRef).whenStable();

    expect(keys.value()?.items[0] as unknown).toEqual({
      credentialId: 'k-1',
      scope: 'USER',
      periodSpentUsd: '1.2500',
    });
  });

  it('credentialsResource_withAPeriod_asksForTheSpendingOfEachKeyInIt', async () => {
    const keys = start(() =>
      service.credentialsResource(() => ({
        from: '2026-10-01',
        to: '2026-10-23',
        includeNonAi: false,
        page: 2,
        size: 12,
        q: 'groq',
        sort: 'remaining-desc',
      })),
    );

    const request = expectGet('/credentials');
    expect(request.request.params.get('from')).toBe('2026-10-01');
    expect(request.request.params.get('to')).toBe('2026-10-23');
    expect(request.request.params.get('page')).toBe('2');
    expect(request.request.params.get('size')).toBe('12');
    expect(request.request.params.get('q')).toBe('groq');
    expect(request.request.params.get('sort')).toBe('remaining-desc');
    request.flush({
      period: { from: '2026-10-01', to: '2026-10-23' },
      items: [{ credential_id: 'k-1', period_spent_usd: '1.2500' }],
      page: { number: 2, size: 12, total_items: 1, total_pages: 1 },
    });
    await TestBed.inject(ApplicationRef).whenStable();

    expect(keys.value()?.period).toEqual({ from: '2026-10-01', to: '2026-10-23' });
    expect(keys.value()?.items[0]?.periodSpentUsd).toBe('1.2500');
    expect(keys.value()?.page?.totalItems).toBe(1);
  });

  it.each<[string, LlmScope, 'SET' | 'TOP_UP', string, string]>([
    ['admin correction', GLOBAL_SCOPE, 'SET', 'PUT', `${BASE}/credentials/k-1/funds`],
    ['admin top-up', GLOBAL_SCOPE, 'TOP_UP', 'POST', `${BASE}/credentials/k-1/funds/top-ups`],
    [
      'own top-up',
      MINE_SCOPE,
      'TOP_UP',
      'POST',
      '/api/llm/me/provider-credentials/k-1/funds/top-ups',
    ],
    [
      'course correction',
      { kind: 'course', courseId: 'c 1' },
      'SET',
      'PUT',
      '/api/llm/courses/c%201/provider-credentials/k-1/funds',
    ],
  ])('changeKeyFunds_%s_goesToTheApiOfThatScope', async (_case, scope, kind, method, url) => {
    const result = firstValueFrom(
      service.changeKeyFunds(scope, 'k-1', kind, { amountUsd: '5', reason: 'Recarga' }, 'key-1'),
    );

    const request = controller.expectOne(url);
    expect(request.request.method).toBe(method);
    expect(request.request.headers.get(IDEMPOTENCY_KEY_HEADER)).toBe('key-1');
    expect(request.request.body).toEqual({ amount_usd: '5', reason: 'Recarga' });
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({ credential_id: 'k-1', remaining_usd: '5.0000' });

    expect((await result).remainingUsd).toBe('5.0000');
  });

  it('sets the total of a course with the amount as text', async () => {
    const result = firstValueFrom(
      service.setCourseBudget('c-1', { totalUsd: '50.0000', reason: 'Cuatrimestre' }),
    );

    const request = controller.expectOne('/api/llm/admin/courses/c-1/ai-budget');
    expect(request.request.method).toBe('PUT');
    expect(request.request.body).toEqual({ total_usd: '50.0000', reason: 'Cuatrimestre' });
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({ total_usd: '50.0000', version: 3 });

    expect((await result).version).toBe(3);
  });

  it.each([
    {
      error: 'invalid_amount',
      minimum_usd: '20.0000',
      expected: { code: 'invalid_amount', minimumUsd: '20.0000' },
    },
    {
      error: 'invalid_parameter',
      parameter: 'reason',
      expected: { code: 'invalid_parameter', parameter: 'reason' },
    },
  ])(
    'preserves structured budget validation through the HTTP case converter: $error',
    async problem => {
      const response = firstValueFrom(
        service.setCourseBudget('c-1', { totalUsd: '15.0000', reason: 'Asignación' }),
      ).catch((failure: unknown) => toConsumptionProblem(failure));
      const request = controller.expectOne('/api/llm/admin/courses/c-1/ai-budget');
      request.flush(
        {
          error: problem.error,
          ...('minimum_usd' in problem
            ? { minimum_usd: problem.minimum_usd }
            : { parameter: problem.parameter }),
        },
        { status: 422, statusText: 'Unprocessable Entity' },
      );
      expect(await response).toMatchObject({ status: 422, ...problem.expected });
    },
  );
});
