import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef, Injector, runInInjectionContext } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';
import { expect, vi } from 'vitest';

import {
  GoldenSetCase,
  GoldenSetDetail,
  planCaseUpdates,
  runFailureKey,
  runTone,
  ScoreCorrection,
} from './calibration.models';
import { CourseCalibrationRunsService, CourseGoldenSetsService } from './course-calibration-api';
import {
  CorrectionDraftLeftError,
  GoldenSetCorrectionService,
  PublishUnconfirmedError,
} from './golden-set-correction';

const SCORES = { AUTONOMY: 80, CLARITY: 70, PROGRESSION: 60, COMPLIANCE: 90, EFFICIENCY: 75 };

function goldenCase(id: string, order: number): GoldenSetCase {
  return {
    id,
    order,
    transcript: [{ role: 'STUDENT', content: `Pregunta ${order}`, position: 0 }],
    reference_scores: SCORES,
    score_justifications: { CLARITY: 'clara' },
  };
}

function version(id: string, cases: GoldenSetCase[]): GoldenSetDetail {
  return { id, family_id: 'f1', name: 'Casos', version: 1, state: 'PUBLISHED', cases };
}

const BASE = version('gs1', [goldenCase('a1', 1), goldenCase('a2', 2)]);
const DRAFT = {
  ...version('gs2', [goldenCase('b1', 1), goldenCase('b2', 2)]),
  state: 'DRAFT' as const,
};
const CORRECTION: ScoreCorrection = {
  case_id: 'a2',
  dimension: 'AUTONOMY',
  from: 80,
  to: 65,
  reason: 'pidió la solución dos veces',
};

describe('run helpers', () => {
  it('gives each run state a tone that goes with its text', () => {
    expect(runTone('PASSED')).toBe('success');
    expect(runTone('FAILED')).toBe('danger');
    expect(runTone('RUNNING')).toBe('primary');
    expect(runTone('QUEUED')).toBe('neutral');
    expect(runTone('EXPIRED')).toBe('neutral');
  });

  it('explains a failure by its known code, a generic text or the PAR-14 numbers', () => {
    expect(runFailureKey({ failure_code: 'QUOTA_EXCEEDED' })).toBe(
      'courses.calibration.run.failure.QUOTA_EXCEEDED',
    );
    expect(runFailureKey({ failure_code: 'SOMETHING_NEW' })).toBe(
      'courses.calibration.run.failure.generic',
    );
    expect(runFailureKey({})).toBe('courses.calibration.run.outOfTolerance');
  });
});

describe('planCaseUpdates', () => {
  it('finds the corrected case in the draft by its order and keeps every other field', () => {
    const updates = planCaseUpdates(BASE, DRAFT, [
      CORRECTION,
      { ...CORRECTION, dimension: 'CLARITY', to: 50, reason: 'no explicó el porqué' },
    ]);

    expect(updates).toHaveLength(1);
    expect(updates[0].case_id).toBe('b2');
    expect(updates[0].input.reference_scores).toEqual({ ...SCORES, AUTONOMY: 65, CLARITY: 50 });
    expect(updates[0].input.score_justifications).toEqual({
      AUTONOMY: 'pidió la solución dos veces',
      CLARITY: 'no explicó el porqué',
    });
    expect(updates[0].input.transcript).toEqual(DRAFT.cases[1].transcript);
  });

  it('refuses a correction of a case the versions do not have', () => {
    expect(() => planCaseUpdates(BASE, DRAFT, [{ ...CORRECTION, case_id: 'zz' }])).toThrow();
    expect(() => planCaseUpdates(BASE, { ...DRAFT, cases: [] }, [CORRECTION])).toThrow();
  });
});

describe('GoldenSetCorrectionService', () => {
  let goldenSets: {
    detail: ReturnType<typeof vi.fn>;
    nextVersion: ReturnType<typeof vi.fn>;
    updateCase: ReturnType<typeof vi.fn>;
    publish: ReturnType<typeof vi.fn>;
    remove: ReturnType<typeof vi.fn>;
  };

  beforeEach(() => {
    goldenSets = {
      detail: vi.fn((_course: string, id: string) => of(id === 'gs1' ? BASE : DRAFT)),
      nextVersion: vi.fn(() =>
        of({ id: 'gs2', family_id: 'f1', name: 'Casos', version: 2, state: 'DRAFT' }),
      ),
      updateCase: vi.fn(() => of({ id: 'b2', order: 2 })),
      publish: vi.fn(() => of(undefined)),
      remove: vi.fn(() => of(undefined)),
    };
    TestBed.configureTestingModule({
      providers: [{ provide: CourseGoldenSetsService, useValue: goldenSets }],
    });
  });

  it('creates the next version, replaces the corrected case and publishes it', () => {
    let published: unknown;
    TestBed.inject(GoldenSetCorrectionService)
      .publishCorrections('c1', 'gs1', [CORRECTION])
      .subscribe(value => (published = value));

    expect(goldenSets.nextVersion).toHaveBeenCalledWith('c1', 'gs1', expect.any(String));
    expect(goldenSets.updateCase).toHaveBeenCalledWith(
      'c1',
      'gs2',
      'b2',
      expect.objectContaining({ reference_scores: { ...SCORES, AUTONOMY: 65 } }),
    );
    expect(goldenSets.publish).toHaveBeenCalledWith('c1', 'gs2');
    expect(goldenSets.remove).not.toHaveBeenCalled();
    expect(published).toEqual(expect.objectContaining({ id: 'gs2', version: 2 }));
  });

  it('removes the draft and reports the failure when a step fails', () => {
    const failure = new HttpErrorResponse({ status: 409 });
    goldenSets.publish.mockReturnValue(throwError(() => failure));
    let error: unknown;

    TestBed.inject(GoldenSetCorrectionService)
      .publishCorrections('c1', 'gs1', [CORRECTION])
      .subscribe({
        error: (value: unknown) => {
          error = value;
        },
      });

    expect(goldenSets.remove).toHaveBeenCalledWith('c1', 'gs2');
    expect(error).toBe(failure);
  });

  it('names the draft left behind when it cannot be removed, with the first failure', () => {
    goldenSets.updateCase.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
    goldenSets.remove.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 503 })));
    let error: unknown;

    TestBed.inject(GoldenSetCorrectionService)
      .publishCorrections('c1', 'gs1', [CORRECTION])
      .subscribe({
        error: (value: unknown) => {
          error = value;
        },
      });

    expect(error).toBeInstanceOf(CorrectionDraftLeftError);
    expect(((error as CorrectionDraftLeftError).failure as HttpErrorResponse).status).toBe(500);
    expect((error as CorrectionDraftLeftError).draft.id).toBe('gs2');
    expect(goldenSets.publish).not.toHaveBeenCalled();
  });

  it('takes a lost publish answer as a success when the version did get published', () => {
    goldenSets.publish.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 504 })));
    let reads = 0;
    goldenSets.detail.mockImplementation((_course: string, id: string) => {
      if (id === 'gs1') {
        return of(BASE);
      }
      reads += 1;
      return of(reads === 1 ? DRAFT : { ...DRAFT, state: 'PUBLISHED' });
    });
    let published: unknown;

    TestBed.inject(GoldenSetCorrectionService)
      .publishCorrections('c1', 'gs1', [CORRECTION])
      .subscribe(value => (published = value));

    expect(published).toEqual(expect.objectContaining({ id: 'gs2' }));
    expect(goldenSets.remove).not.toHaveBeenCalled();
  });

  it('rolls back after a lost publish answer when the version is still a draft', () => {
    const failure = new HttpErrorResponse({ status: 0 });
    goldenSets.publish.mockReturnValue(throwError(() => failure));
    let error: unknown;

    TestBed.inject(GoldenSetCorrectionService)
      .publishCorrections('c1', 'gs1', [CORRECTION])
      .subscribe({
        error: (value: unknown) => {
          error = value;
        },
      });

    expect(error).toBe(failure);
    expect(goldenSets.remove).toHaveBeenCalledWith('c1', 'gs2');
  });

  it('does not roll back when it cannot tell whether the lost publish went through', () => {
    goldenSets.publish.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 504 })));
    goldenSets.detail.mockImplementation((_course: string, id: string) =>
      id === 'gs1'
        ? of(BASE)
        : goldenSets.detail.mock.calls.filter(call => call[1] === 'gs2').length === 1
          ? of(DRAFT)
          : throwError(() => new HttpErrorResponse({ status: 0 })),
    );
    let error: unknown;

    TestBed.inject(GoldenSetCorrectionService)
      .publishCorrections('c1', 'gs1', [CORRECTION])
      .subscribe({
        error: (value: unknown) => {
          error = value;
        },
      });

    expect(error).toBeInstanceOf(PublishUnconfirmedError);
    expect((error as PublishUnconfirmedError).draft.id).toBe('gs2');
    expect(goldenSets.remove).not.toHaveBeenCalled();
  });

  it('does not read the version again after a publish the backend refused', () => {
    goldenSets.publish.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 422 })));

    TestBed.inject(GoldenSetCorrectionService)
      .publishCorrections('c1', 'gs1', [CORRECTION])
      .subscribe({ error: () => undefined });

    expect(goldenSets.detail).toHaveBeenCalledTimes(2);
    expect(goldenSets.remove).toHaveBeenCalledWith('c1', 'gs2');
  });

  it('retries a lost next-version answer with the same key, so no draft is left behind', () => {
    const service = TestBed.inject(GoldenSetCorrectionService);
    goldenSets.nextVersion.mockReturnValueOnce(
      throwError(() => new HttpErrorResponse({ status: 0 })),
    );
    service.publishCorrections('c1', 'gs1', [CORRECTION]).subscribe({ error: () => undefined });
    service.publishCorrections('c1', 'gs1', [CORRECTION]).subscribe();

    const [first, second] = goldenSets.nextVersion.mock.calls.map(call => call[2] as string);
    expect(first).toEqual(expect.any(String));
    expect(second).toBe(first);
    expect(goldenSets.remove).not.toHaveBeenCalled();
    expect(goldenSets.publish).toHaveBeenCalledWith('c1', 'gs2');
  });

  it('uses a new key once a next-version was answered', () => {
    const service = TestBed.inject(GoldenSetCorrectionService);
    service.publishCorrections('c1', 'gs1', [CORRECTION]).subscribe();
    service.publishCorrections('c1', 'gs1', [CORRECTION]).subscribe();

    const [first, second] = goldenSets.nextVersion.mock.calls.map(call => call[2] as string);
    expect(second).not.toBe(first);
  });

  it('does not create a version without corrections', () => {
    let error: unknown;
    TestBed.inject(GoldenSetCorrectionService)
      .publishCorrections('c1', 'gs1', [])
      .subscribe({
        error: (value: unknown) => {
          error = value;
        },
      });

    expect(error).toBeInstanceOf(Error);
    expect(goldenSets.nextVersion).not.toHaveBeenCalled();
  });
});

describe('course calibration history and detail (wire contract)', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('asks for one page of the history', () => {
    runInInjectionContext(TestBed.inject(Injector), () =>
      TestBed.inject(CourseCalibrationRunsService).historyResource(() => ({
        courseId: 'c1',
        page: 2,
        size: 20,
      })),
    );
    TestBed.inject(ApplicationRef).tick();

    const request = http.expectOne(req => req.url === '/api/llm/courses/c1/calibration-history');
    expect(request.request.params.get('page')).toBe('2');
    expect(request.request.params.get('size')).toBe('20');
    request.flush({ items: [], page: 2, size: 20, total_elements: 0 });
  });

  it('reads a Golden Set version once', () => {
    TestBed.inject(CourseGoldenSetsService).detail('c1', 'gs1').subscribe();

    const request = http.expectOne('/api/llm/courses/c1/golden-sets/gs1');
    expect(request.request.method).toBe('GET');
    request.flush(BASE);
  });
});
