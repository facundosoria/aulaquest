import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it, beforeEach, afterEach } from 'vitest';

import { SKIP_ERROR_TOAST } from '../../../core/http';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import {
  ApiError,
  ProblemDetails,
  problemTypeSlug,
} from '../../../core/models/problem-details.model';
import { I18nPort } from '../../../core/i18n/i18n.port';
import { englishI18n, spanishI18n } from '../../../core/i18n/i18n-testing';
import {
  CourseGoalsManageService,
  goalErrorMessage,
  mapGoalApiError,
} from './course-goals-manage.service';
import {
  GoalCreateRequest,
  GoalMutationResponse,
  GoalUpdateRequest,
} from './course-goals-manage.models';

describe('mapGoalApiError', () => {
  function createApiError(
    detail: string,
    errors?: { field: string; message: string; code?: string }[],
    slug = 'goal-invalid-parameters',
  ): ApiError {
    const problem = {
      type: `https://tpi.utn.frc/errors/${slug}`,
      title: 'Bad Request',
      status: 400,
      detail,
      instance: '/api/market/courses/C1/goals',
      requestId: 'req-1',
      errors,
    } as ProblemDetails;
    return new ApiError(problem, problemTypeSlug(problem));
  }

  it('extracts detail and maps top-level field errors to snake and camel keys', () => {
    const error = createApiError('Invalid parameters', [
      { field: 'target_amount', message: 'Monto objetivo debe ser entero' },
      { field: 'closes_at', message: 'Fecha de cierre inválida' },
    ]);
    const { detail, fieldErrors } = mapGoalApiError(error);

    expect(detail).toBe('Invalid parameters');
    expect(fieldErrors['target_amount']).toBe('Monto objetivo debe ser entero');
    expect(fieldErrors['targetAmount']).toBe('Monto objetivo debe ser entero');
    expect(fieldErrors['closes_at']).toBe('Fecha de cierre inválida');
    expect(fieldErrors['closesAt']).toBe('Fecha de cierre inválida');
  });

  it('strips prefix from nested field errors and maps camelCase', () => {
    const error = createApiError('Invalid reward item', [
      { field: 'reward_item.source_offer_id', message: 'Oferta no encontrada' },
    ]);
    const { fieldErrors } = mapGoalApiError(error);

    expect(fieldErrors['source_offer_id']).toBe('Oferta no encontrada');
    expect(fieldErrors['sourceOfferId']).toBe('Oferta no encontrada');
  });

  it('does not clobber goal title when external_benefit.title fails', () => {
    const error = createApiError('Invalid title and benefit', [
      { field: 'title', message: 'Título de la meta inválido' },
      { field: 'external_benefit.title', message: 'Título del beneficio inválido' },
    ]);
    const { fieldErrors } = mapGoalApiError(error);

    expect(fieldErrors['title']).toBe('Título de la meta inválido');
    expect(fieldErrors['externalBenefit.title']).toBe('Título del beneficio inválido');
    expect(fieldErrors['external_benefit.title']).toBe('Título del beneficio inválido');
  });

  it.each(['rewardItem.specificationValid', 'reward_item.specification_valid'])(
    'maps the backend reward specification failure (%s) to the reward field',
    field => {
      const error = createApiError('Invalid reward item', [
        { field, message: 'La recompensa está incompleta' },
      ]);
      const { fieldErrors } = mapGoalApiError(error);

      expect(fieldErrors['rewardItem']).toBe('La recompensa está incompleta');
      expect(fieldErrors['title']).toBeUndefined();
    },
  );

  it('extracts slug and status from problem details', () => {
    const error = createApiError('Cannot cancel', [], 'goal-cannot-cancel');
    const mapped = mapGoalApiError(error);

    expect(mapped.slug).toBe('goal-cannot-cancel');
    expect(mapped.status).toBe(400);
  });

  it('maps goal error slug to translated Spanish message via goalErrorMessage', () => {
    const error = createApiError('Detail', [], 'goal-already-completed');
    const i18n = {
      lang: () => 'es',
      t: (key: string) => {
        const dict: Record<string, string> = {
          'marketplace.goals.manage.errors.goalAlreadyCompleted': 'La meta ya fue completada.',
        };
        return dict[key] ?? key;
      },
    } as unknown as I18nPort;

    const message = goalErrorMessage(i18n, error);
    expect(message).toBe('La meta ya fue completada.');
  });

  describe('closing time errors (#11165)', () => {
    const MUST_BE_FUTURE = 'La fecha de cierre debe ser posterior a la fecha actual.';
    const DURATION_KEY = 'marketplace.goals.validation.closesAtDurationExceeded';

    it('explains the @Future rejection in the field instead of the raw Bean Validation text', () => {
      const error = createApiError('La solicitud contiene campos inválidos.', [
        {
          field: 'closesAt',
          message: 'debe ser una fecha futura',
          code: 'VALIDATION_INVALID_VALUE',
        },
      ]);

      const { fieldErrors } = mapGoalApiError(error, spanishI18n());

      expect(fieldErrors['closesAt']).toBe(MUST_BE_FUTURE);
      expect(fieldErrors['closes_at']).toBe(MUST_BE_FUTURE);
    });

    it('explains the 2-month limit in the field', () => {
      const error = createApiError('Duración excedida', [
        { field: 'closes_at', message: 'max 2 months', code: 'MARKET_GOAL_DURATION_EXCEEDED' },
      ]);

      // The form adds the max date to this text, so the key is handed over as is.
      expect(mapGoalApiError(error, spanishI18n()).fieldErrors['closesAt']).toBe(DURATION_KEY);
    });

    it('keeps the backend message for another code or no code', () => {
      const error = createApiError('Inválido', [
        { field: 'closes_at', message: 'formato inválido', code: 'VALIDATION_INVALID_FORMAT' },
      ]);
      const noCode = createApiError('Inválido', [{ field: 'closes_at', message: 'sin código' }]);

      expect(mapGoalApiError(error, spanishI18n()).fieldErrors['closesAt']).toBe(
        'formato inválido',
      );
      expect(mapGoalApiError(noCode, spanishI18n()).fieldErrors['closesAt']).toBe('sin código');
    });

    it('does not translate the same code on other fields', () => {
      const error = createApiError('Inválido', [
        { field: 'title', message: 'título inválido', code: 'VALIDATION_INVALID_VALUE' },
      ]);

      expect(mapGoalApiError(error, spanishI18n()).fieldErrors['title']).toBe('título inválido');
    });

    it('keeps the backend message when no translator is given', () => {
      const error = createApiError('Inválido', [
        {
          field: 'closesAt',
          message: 'debe ser una fecha futura',
          code: 'VALIDATION_INVALID_VALUE',
        },
      ]);

      expect(mapGoalApiError(error).fieldErrors['closesAt']).toBe('debe ser una fecha futura');
    });

    it('uses the active language', () => {
      const error = createApiError('Invalid', [
        {
          field: 'closesAt',
          message: 'debe ser una fecha futura',
          code: 'VALIDATION_INVALID_VALUE',
        },
      ]);

      expect(mapGoalApiError(error, englishI18n()).fieldErrors['closesAt']).toBe(
        'Closing date must be in the future.',
      );
    });
  });
});

describe('CourseGoalsManageService', () => {
  const COURSE_ID = 'COURSE_PROG4_2026';
  const BASE_URL = `/api/market/courses/${COURSE_ID}/goals`;
  let service: CourseGoalsManageService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(CourseGoalsManageService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('queries goals list via httpResource', async () => {
    const resource = TestBed.runInInjectionContext(() =>
      service.list(
        () => COURSE_ID,
        () => 'OPEN',
        () => 0,
        () => 10,
      ),
    );

    TestBed.tick();

    const req = http.expectOne(`${BASE_URL}?page=0&size=10&status=OPEN`);
    expect(req.request.method).toBe('GET');
    req.flush({
      content: [
        {
          goal_id: 1,
          title: 'Meta 1',
          status: 'OPEN',
          benefit_type: 'ITEM',
          contribution_mode: 'FREE',
          target_amount: 1000,
          confirmed_amount: 500,
          progress_percent: 50,
          contributors_count: 5,
          closes_at: '2026-12-01T23:59:59',
          remaining_seconds: 3600,
        },
      ],
      page: {
        size: 10,
        number: 0,
        total_elements: 1,
        total_pages: 1,
      },
    });

    await TestBed.inject(ApplicationRef).whenStable();

    const value = resource.value();
    expect(value?.content).toHaveLength(1);
    expect(value?.content[0].goalId).toBe(1);
    expect(value?.content[0].progressPercent).toBe(50);
    expect(value?.page.totalElements).toBe(1);
  });

  it('sends filters with the requested page and cancels a stale search', async () => {
    const filters = signal({ search: '  meta 121  ', benefitType: 'ITEM' as const });
    const page = signal(20);
    const resource = TestBed.runInInjectionContext(() =>
      service.list(
        () => COURSE_ID,
        () => 'OPEN',
        page,
        () => 6,
        filters,
      ),
    );
    TestBed.tick();
    const stale = http.expectOne(request => request.url === BASE_URL);
    expect(stale.request.params.get('page')).toBe('20');
    expect(stale.request.params.get('size')).toBe('6');
    expect(stale.request.params.get('q')).toBe('meta 121');
    expect(stale.request.params.get('benefit_type')).toBe('ITEM');
    filters.set({ search: 'otra', benefitType: 'ITEM' });
    page.set(0);
    TestBed.tick();
    expect(stale.cancelled).toBe(true);
    const request = http.expectOne(request => request.url === BASE_URL);
    expect(request.request.params.get('q')).toBe('otra');
    expect(request.request.params.get('page')).toBe('0');
    request.flush({
      content: [],
      page: { size: 6, number: 0, total_elements: 121, total_pages: 21 },
    });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(resource.value()?.page.totalElements).toBe(121);
  });

  it('queries goal detail via httpResource', async () => {
    const resource = TestBed.runInInjectionContext(() =>
      service.get(
        () => COURSE_ID,
        () => 1,
      ),
    );

    TestBed.tick();

    const req = http.expectOne(`${BASE_URL}/1`);
    expect(req.request.method).toBe('GET');
    req.flush({
      goal_id: 1,
      title: 'Meta Detalle',
      status: 'OPEN',
      benefit_type: 'EXTERNAL',
      external_benefit: {
        title: 'Puntos extra',
        description: '1 punto en parcial',
      },
      contribution_mode: 'FIXED',
      fixed_amount: 100,
      target_amount: 1000,
      confirmed_amount: 200,
      committed_amount: 200,
      progress_percent: 20,
      contributors_count: 2,
      closes_at: '2026-12-01T23:59:59',
      remaining_seconds: 5000,
      on_failure: 'REFUND',
      has_contributions: true,
    });

    await TestBed.inject(ApplicationRef).whenStable();

    const value = resource.value();
    expect(value?.goalId).toBe(1);
    expect(value?.title).toBe('Meta Detalle');
    expect(value?.externalBenefit?.title).toBe('Puntos extra');
    expect(value?.hasContributions).toBe(true);
  });

  it('queries contributors via httpResource', async () => {
    const resource = TestBed.runInInjectionContext(() =>
      service.getContributors(
        () => COURSE_ID,
        () => 1,
      ),
    );

    TestBed.tick();

    const req = http.expectOne(`${BASE_URL}/1/contributors`);
    expect(req.request.method).toBe('GET');
    req.flush({
      goal_id: 1,
      contribution_mode: 'FREE',
      contributors: [
        {
          student_id: 'usr-1',
          display_name: 'Estudiante 1',
          status: 'HELD',
          confirmed_amount: 50,
        },
      ],
      non_contributors: [
        {
          student_id: 'usr-2',
          display_name: 'Estudiante 2',
        },
      ],
      non_contributors_available: true,
    });

    await TestBed.inject(ApplicationRef).whenStable();

    const value = resource.value();
    expect(value?.goalId).toBe(1);
    expect(value?.contributors).toHaveLength(1);
    expect(value?.contributors[0].studentId).toBe('usr-1');
    expect(value?.nonContributors).toHaveLength(1);
    expect(value?.nonContributorsAvailable).toBe(true);
  });

  it('creates a goal and translates snake_case in request and response', () => {
    let result: GoalMutationResponse | undefined;
    const payload: GoalCreateRequest = {
      title: 'Nueva meta',
      targetAmount: 500,
      benefitType: 'ITEM',
      rewardItem: { sourceOfferId: 10 },
      contributionMode: 'FREE',
      closesAt: '2026-12-01T23:59:59',
      publish: true,
    };

    service.create(COURSE_ID, payload).subscribe(res => (result = res));

    const req = http.expectOne(BASE_URL);
    expect(req.request.method).toBe('POST');
    // The new-goal form shows the refusal itself.
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(req.request.body).toEqual({
      title: 'Nueva meta',
      target_amount: 500,
      benefit_type: 'ITEM',
      reward_item: { source_offer_id: 10 },
      contribution_mode: 'FREE',
      closes_at: '2026-12-01T23:59:59',
      publish: true,
    });

    req.flush({
      goal_id: 42,
      title: 'Nueva meta',
      status: 'OPEN',
      target_amount: 500,
      has_contributions: false,
    });

    expect(result?.goalId).toBe(42);
    expect(result?.status).toBe('OPEN');
  });

  it('updates a goal with partial fields', () => {
    let result: GoalMutationResponse | undefined;
    const payload: GoalUpdateRequest = {
      title: 'Título actualizado',
      targetAmount: 400,
    };

    service.update(COURSE_ID, 42, payload).subscribe(res => (result = res));

    const req = http.expectOne(`${BASE_URL}/42`);
    expect(req.request.method).toBe('PATCH');
    // The edit form shows the refusal itself.
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(req.request.body).toEqual({
      title: 'Título actualizado',
      target_amount: 400,
    });

    req.flush({
      goal_id: 42,
      title: 'Título actualizado',
      target_amount: 400,
    });

    expect(result?.title).toBe('Título actualizado');
  });

  it('publishes a draft goal', () => {
    let result: GoalMutationResponse | undefined;

    service.publish(COURSE_ID, 42).subscribe(res => (result = res));

    const req = http.expectOne(`${BASE_URL}/42/publish`);
    expect(req.request.method).toBe('POST');
    // The goals list and the goal detail show their own message.
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush({
      goal_id: 42,
      status: 'OPEN',
    });

    expect(result?.status).toBe('OPEN');
  });

  it('cancels an open goal', () => {
    let result: GoalMutationResponse | undefined;

    service.cancel(COURSE_ID, 42).subscribe(res => (result = res));

    const req = http.expectOne(`${BASE_URL}/42/cancel`);
    expect(req.request.method).toBe('POST');
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush({
      goal_id: 42,
      status: 'CANCELLED',
    });

    expect(result?.status).toBe('CANCELLED');
  });

  it('discards a draft goal', () => {
    let completed = false;

    service.discard(COURSE_ID, 42).subscribe({
      complete: () => (completed = true),
    });

    const req = http.expectOne(`${BASE_URL}/42`);
    expect(req.request.method).toBe('DELETE');
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush(null);

    expect(completed).toBe(true);
  });

  it('exposes exactly the 8 canonical methods without obsolete aliases', () => {
    expect(typeof service.list).toBe('function');
    expect(typeof service.get).toBe('function');
    expect(typeof service.getContributors).toBe('function');
    expect(typeof service.create).toBe('function');
    expect(typeof service.update).toBe('function');
    expect(typeof service.publish).toBe('function');
    expect(typeof service.cancel).toBe('function');
    expect(typeof service.discard).toBe('function');
    expect((service as unknown as Record<string, unknown>)['listResource']).toBeUndefined();
    expect((service as unknown as Record<string, unknown>)['detailResource']).toBeUndefined();
    expect((service as unknown as Record<string, unknown>)['contributorsResource']).toBeUndefined();
  });
});
