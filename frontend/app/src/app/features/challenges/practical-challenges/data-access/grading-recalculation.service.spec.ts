import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { firstValueFrom } from 'rxjs';

import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import { GradingRecalculationService } from './grading-recalculation.service';

/**
 * Wire contract of the recalculation API: bodies travel snake_case and responses come back camelCase. The REAL case
 * converter is registered, so these specs fail if the interceptor is removed or a wire name changes.
 */
describe('GradingRecalculationService (wire contract)', () => {
  const BASE = '/api/practical-challenge';
  const ROW = 'row-1';
  const PLAN = '6f1c2a10-0000-4000-8000-00000000a002';
  let http: HttpTestingController;
  let service: GradingRecalculationService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(GradingRecalculationService);
  });

  afterEach(() => http.verify());

  it('previews with the plan version as a snake_case query parameter and reads the answer as camelCase', async () => {
    const pending = firstValueFrom(service.preview(ROW, PLAN));

    const request = http.expectOne(
      `${BASE}/challenges/${ROW}/grading-recalculations/preview?plan_version_id=${PLAN}`,
    );
    expect(request.request.method).toBe('GET');
    request.flush({
      challenge_id: ROW,
      plan_version_id: PLAN,
      affected_count: 5,
      compatible: false,
      pinned_versions: [
        {
          plan_version_id: 'old-plan',
          attempt_count: 2,
          problems: [{ item_id: 'item-1', code: 'NEW_ITEM', message: 'requires re-evaluation' }],
        },
      ],
    });

    const preview = await pending;
    expect(preview).toEqual({
      challengeId: ROW,
      planVersionId: PLAN,
      affectedCount: 5,
      compatible: false,
      pinnedVersions: [
        {
          planVersionId: 'old-plan',
          attemptCount: 2,
          problems: [{ itemId: 'item-1', code: 'NEW_ITEM', message: 'requires re-evaluation' }],
        },
      ],
    });
  });

  it('starts the recalculation with plan_version_id and reason in the body', async () => {
    const pending = firstValueFrom(
      service.recalculate(ROW, { planVersionId: PLAN, reason: 'Changed the style weight' }),
    );

    const request = http.expectOne(`${BASE}/challenges/${ROW}/grading-recalculations`);
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({
      plan_version_id: PLAN,
      reason: 'Changed the style weight',
    });
    request.flush(
      {
        id: 'recalc-1',
        challenge_id: ROW,
        plan_version_id: PLAN,
        requested_by: 'professor-1',
        reason: 'Changed the style weight',
        status: 'COMPLETED',
        affected_count: 1,
        applied_count: 0,
        unchanged_count: 0,
        conflict_count: 1,
        skipped_count: 0,
        created_at: '2026-10-30T12:00:00Z',
        finished_at: '2026-10-30T12:00:01Z',
        items: [
          {
            attempt_id: 'attempt-4',
            status: 'CONFLICT',
            skip_reason: null,
            base_revision: 2,
            previous_quality: 55,
            new_quality: 58.5,
            resolution: null,
            resolved_by: null,
            resolved_at: null,
          },
        ],
      },
      { status: 201, statusText: 'Created' },
    );

    const recalculation = await pending;
    expect(recalculation.status).toBe('COMPLETED');
    expect(recalculation.conflictCount).toBe(1);
    expect(recalculation.items[0]).toEqual(
      expect.objectContaining({
        attemptId: 'attempt-4',
        status: 'CONFLICT',
        baseRevision: 2,
        previousQuality: 55,
        newQuality: 58.5,
      }),
    );
  });

  it('reads a recalculation by its id', async () => {
    const pending = firstValueFrom(service.read('recalc-1'));

    const request = http.expectOne(`${BASE}/grading-recalculations/recalc-1`);
    expect(request.request.method).toBe('GET');
    request.flush({
      id: 'recalc-1',
      challenge_id: ROW,
      plan_version_id: PLAN,
      requested_by: 'professor-1',
      reason: 'x',
      status: 'RUNNING',
      affected_count: 3,
      applied_count: 0,
      unchanged_count: 0,
      conflict_count: 0,
      skipped_count: 0,
      created_at: '2026-10-30T12:00:00Z',
      finished_at: null,
      items: [],
    });

    expect((await pending).status).toBe('RUNNING');
  });

  it('sends the decision of a conflict as the resolution body of its attempt', async () => {
    const pending = firstValueFrom(service.resolve('recalc-1', 'attempt-4', 'TAKE_RECALCULATED'));

    const request = http.expectOne(
      `${BASE}/grading-recalculations/recalc-1/items/attempt-4/resolution`,
    );
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({ resolution: 'TAKE_RECALCULATED' });
    request.flush({
      attempt_id: 'attempt-4',
      status: 'RESOLVED',
      skip_reason: null,
      base_revision: 2,
      previous_quality: 55,
      new_quality: 58.5,
      resolution: 'TAKE_RECALCULATED',
      resolved_by: 'professor-1',
      resolved_at: '2026-10-30T12:05:00Z',
    });

    const outcome = await pending;
    expect(outcome.status).toBe('RESOLVED');
    expect(outcome.resolution).toBe('TAKE_RECALCULATED');
    expect(outcome.resolvedBy).toBe('professor-1');
  });

  it('keeps the refusal problems of a 422 under params as camelCase', async () => {
    const pending = firstValueFrom(
      service.recalculate(ROW, { planVersionId: PLAN, reason: 'x' }),
    ).catch((error: unknown) => error);

    http.expectOne(`${BASE}/challenges/${ROW}/grading-recalculations`).flush(
      {
        code: 'PRACTICAL_GRADING_RECALCULATION_REJECTED',
        status: 422,
        message: 'The plan version cannot recalculate the graded attempts',
        params: {
          problems: [{ item_id: '', code: 'MINIMUM_OR_THRESHOLD_CHANGED', message: 'threshold' }],
        },
      },
      { status: 422, statusText: 'Unprocessable Entity' },
    );

    const error = (await pending) as { error: { code: string; params: { problems: unknown[] } } };
    expect(error.error.code).toBe('PRACTICAL_GRADING_RECALCULATION_REJECTED');
    expect(error.error.params.problems).toEqual([
      { itemId: '', code: 'MINIMUM_OR_THRESHOLD_CHANGED', message: 'threshold' },
    ]);
  });

  it('reads the challenge row for its title', async () => {
    const pending = firstValueFrom(service.challenge(ROW));

    http.expectOne(`${BASE}/challenges/${ROW}`).flush({ id: ROW, title: 'Sumas' });

    expect((await pending).title).toBe('Sumas');
  });
});
