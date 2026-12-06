import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';

import {
  CalibrationCorrectionsService,
  confirmationDifferences,
  correctionProblem,
  derivedRunInfo,
  derivedRunQuery,
  modelScoresOf,
  unstableCaseIds,
} from './calibration-corrections-api';

const RUN = {
  run_id: 'r2',
  parent_run_id: 'r1',
  state: 'PASSED',
  golden_set_version_id: 'g2',
  cases_to_reevaluate: 0,
  sin_referencia_humana_independiente: false,
};

describe('calibration corrections', () => {
  function service(): { api: CalibrationCorrectionsService; http: HttpTestingController } {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    return {
      api: TestBed.inject(CalibrationCorrectionsService),
      http: TestBed.inject(HttpTestingController),
    };
  }

  it('sends each operation to its path with the Idempotency-Key and the confirm only when given', () => {
    const { api, http } = service();
    const base = '/api/llm/courses/c1/calibrations/r1';
    const sent = (url: string, method: string) => {
      const request = http.expectOne(url);
      expect(request.request.method).toBe(method);
      request.flush(RUN);
      return request.request;
    };

    api.correctReferenceScores('c1', 'r1', 'k1', { claridad: 50 }, false, 'key-1').subscribe();
    let request = sent(`${base}/cases/k1/reference-scores`, 'PATCH');
    expect(request.body).toEqual({ reference_scores: { claridad: 50 } });
    expect(request.headers.get('Idempotency-Key')).toBe('key-1');

    api.correctReferenceScores('c1', 'r1', 'k1', { claridad: 50 }, true, 'key-2').subscribe();
    request = sent(`${base}/cases/k1/reference-scores`, 'PATCH');
    expect(request.body).toEqual({ reference_scores: { claridad: 50 }, confirm: true });

    api.acceptCaseModelScores('c1', 'r1', 'k1', true, 'key-3').subscribe();
    request = sent(`${base}/cases/k1:accept-model-scores`, 'POST');
    expect(request.body).toEqual({ confirm: true });

    api.acceptAllModelScores('c1', 'r1', false, 'key-4').subscribe();
    request = sent(`${base}:accept-model-scores`, 'POST');
    expect(request.body).toEqual({});

    api.retryCase('c1', 'r1', 'k1', 'key-5').subscribe();
    request = sent(`${base}/cases/k1:retry`, 'POST');
    expect(request.headers.get('Idempotency-Key')).toBe('key-5');

    api.reVerdict('c1', 'r1', 'key-6').subscribe();
    sent(`${base}:re-verdict`, 'POST');
    http.verify();
  });

  it('sends the whole batch to one operation with its Idempotency-Key and the confirm always', () => {
    const { api, http } = service();
    const url = '/api/llm/courses/c1/calibrations/r1:correct-reference-scores';
    const cases = [
      { caseId: 'k1', referenceScores: { claridad: 50, autonomia: 60 } },
      { caseId: 'k2', referenceScores: { claridad: 10, autonomia: 0 } },
    ];

    api.correctReferenceScoresBatch('c1', 'r1', cases, false, 'batch-1').subscribe();
    let request = http.expectOne(url);
    expect(request.request.method).toBe('POST');
    expect(request.request.headers.get('Idempotency-Key')).toBe('batch-1');
    expect(request.request.body).toEqual({
      cases: [
        { case_id: 'k1', reference_scores: { claridad: 50, autonomia: 60 } },
        { case_id: 'k2', reference_scores: { claridad: 10, autonomia: 0 } },
      ],
      confirm: false,
    });
    request.flush(RUN);

    api.correctReferenceScoresBatch('c1', 'r1', cases, true, 'batch-2').subscribe();
    request = http.expectOne(url);
    expect((request.request.body as { confirm: boolean }).confirm).toBe(true);
    request.flush(RUN);
    http.verify();
  });

  it('reads the differences of a 409 that asks to confirm, and nothing from other failures', () => {
    const asked = new HttpErrorResponse({
      status: 409,
      error: {
        error: 'confirmation_required',
        differences: [
          { caseOrder: 2, dimension: 'claridad', original: 70, proposed: 20, difference: 50 },
          { case_order: 3, dimension: 'autonomia', original: 10, proposed: 60 },
          { nope: true },
        ],
      },
    });
    expect(confirmationDifferences(asked)).toEqual([
      { caseOrder: 2, dimension: 'claridad', original: 70, proposed: 20, difference: 50 },
      { caseOrder: 3, dimension: 'autonomia', original: 10, proposed: 60, difference: 50 },
    ]);
    expect(
      confirmationDifferences(
        new HttpErrorResponse({ status: 409, error: { code: 'CALIBRATION_RUN_NOT_FINISHED' } }),
      ),
    ).toBeNull();
    expect(confirmationDifferences(new HttpErrorResponse({ status: 500 }))).toBeNull();
  });

  it('maps the failures to a problem in words', () => {
    const failure = (status: number, code?: string) =>
      new HttpErrorResponse({ status, error: code ? { code } : null });
    expect(correctionProblem(failure(403))).toBe('forbidden');
    expect(correctionProblem(failure(422))).toBe('invalid');
    expect(correctionProblem(failure(409, 'CALIBRATION_RUN_NOT_FINISHED'))).toBe('notFinished');
    expect(correctionProblem(failure(409, 'CALIBRATION_CASE_NOT_EVALUATED'))).toBe('notEvaluated');
    expect(correctionProblem(failure(409, 'CALIBRATION_NOTHING_TO_ACCEPT'))).toBe(
      'nothingToAccept',
    );
    expect(correctionProblem(failure(409, 'CALIBRATION_CASE_NOT_RETRIABLE'))).toBe('notRetriable');
    expect(correctionProblem(failure(409, 'OTHER'))).toBe('failed');
    expect(correctionProblem(failure(503))).toBe('failed');
  });

  it('carries the origin of a derived run in the query of its follow-up', () => {
    const query = derivedRunQuery(
      { ...RUN, cases_to_reevaluate: 2, sin_referencia_humana_independiente: true },
      'd1',
    );
    expect(query).toEqual({ parent: 'r1', reevaluating: '2', noHumanRef: '1', draft: 'd1' });
    expect(derivedRunInfo(query)).toEqual({
      parent: 'r1',
      reevaluating: 2,
      withoutHumanReference: true,
    });
    expect(derivedRunInfo({})).toBeNull();
    expect(derivedRunInfo({ parent: 'r1', reevaluating: 'x' })?.reevaluating).toBe(0);
  });

  it('finds the unstable cases and the model scores of a case in the metrics', () => {
    const metrics = [
      {
        run_id: 'r',
        case_id: 'a',
        dimension: 'claridad',
        human_score: 1,
        model_score: 40,
        absolute_error: 1,
        threshold: 1,
        unstable: true,
      },
      {
        run_id: 'r',
        case_id: 'a',
        dimension: 'autonomia',
        human_score: 1,
        model_score: 50,
        absolute_error: 1,
        threshold: 1,
      },
      {
        run_id: 'r',
        case_id: 'b',
        dimension: 'claridad',
        human_score: 1,
        model_score: 60,
        absolute_error: 1,
        threshold: 1,
        unstable: false,
      },
    ];
    expect([...unstableCaseIds(metrics)]).toEqual(['a']);
    expect(modelScoresOf(metrics, 'a')).toEqual({ claridad: 40, autonomia: 50 });
    expect(modelScoresOf(undefined, 'a')).toEqual({});
  });
});
