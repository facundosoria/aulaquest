import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import { CohortContextFacade } from '../../../courses/data-access/cohort-context.facade';
import {
  BulkRectifyPartialFailure,
  SettledCorrectionsService,
} from './settled-corrections.service';
import { BulkRectifyResponse } from './settled-corrections.models';

interface BulkWireBody {
  readonly content_id: string;
  readonly question_id: number;
  readonly correction_ids: readonly string[];
  readonly mode: string;
  readonly points: number | null;
  readonly reason: string;
}

describe('SettledCorrectionsService', () => {
  let http: HttpTestingController;
  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        { provide: CohortContextFacade, useValue: { cohort: () => null } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  it('consulta content_id y conserva el orden anónimo enviado en snake_case', async () => {
    const content = signal<string | undefined>('content-1');
    const resource = TestBed.runInInjectionContext(() =>
      TestBed.inject(SettledCorrectionsService).resource(content),
    );
    TestBed.tick();
    const request = http.expectOne(
      '/api/theoretical-challenge/corrections/settled?content_id=content-1',
    );
    expect(request.request.method).toBe('GET');
    request.flush(
      ['z', 'a'].map((id, index) => ({
        correction_id: id,
        content_id: 'content-1',
        question_id: 7 + index,
        ...(index ? {} : { question_number: 3 }),
        question_type: index ? 'SHORT_ANSWER' : 'OPEN_ANSWER',
        statement: 'Explique',
        instructions: null,
        rubric: null,
        points: 25,
        grade_scale: 100,
        answer: 'Una respuesta',
        current_score: 20,
        graded_by: index ? 'AUTO' : 'TEACHER',
        suggestion: index
          ? null
          : {
              status: 'SUGGESTED',
              correct: true,
              suggested_points: 0,
              review_reason: 'REVIEW',
              source: 'LLM_SERVICE',
              suspect_answer: false,
              coverage: 0.75,
              matched_terms: [],
              missing_terms: [],
              needs_review: true,
              correction_path: 'AI',
              ai_outcome: 'APPLIED',
              score: 0.75,
              justification: 'Fundamento',
            },
      })),
    );
    await Promise.resolve();
    TestBed.tick();
    expect(resource.value()?.map(item => item.correctionId)).toEqual(['z', 'a']);
    expect(resource.value()?.[0]?.suggestion).toMatchObject({
      suggestedPoints: 0,
      aiOutcome: 'APPLIED',
      needsReview: true,
    });
    expect(resource.value()?.[0]).toMatchObject({ questionId: 7, questionNumber: 3 });
    expect(resource.value()?.[1]?.questionNumber).toBeUndefined();
    expect(resource.value()?.[1]).toMatchObject({
      questionType: 'SHORT_ANSWER',
      currentScore: 20,
      gradedBy: 'AUTO',
      gradeScale: 100,
    });
    expect(Object.keys(resource.value()?.[0] ?? {}).sort()).toEqual(
      [
        'correctionId',
        'contentId',
        'questionId',
        'questionNumber',
        'questionType',
        'statement',
        'instructions',
        'rubric',
        'points',
        'gradeScale',
        'answer',
        'currentScore',
        'gradedBy',
        'suggestion',
      ].sort(),
    );
  });

  it('no consulta mientras no hay contenido y reacciona cuando cambia', () => {
    const content = signal<string | undefined>(undefined);
    TestBed.runInInjectionContext(() =>
      TestBed.inject(SettledCorrectionsService).resource(content),
    );
    TestBed.tick();
    http.expectNone(() => true);
    content.set('content-2');
    TestBed.tick();
    http.expectOne('/api/theoretical-challenge/corrections/settled?content_id=content-2').flush([]);
  });

  it('envía solo puntos y motivo por POST, y lee el historial con snake_case', async () => {
    const service = TestBed.inject(SettledCorrectionsService);
    let settled: unknown;
    service
      .settle('random-correction', 0, '  Revisión del criterio  ')
      .subscribe(value => (settled = value));
    const mutation = http.expectOne('/api/theoretical-challenge/corrections/random-correction');
    expect(mutation.request.method).toBe('POST');
    expect(mutation.request.body).toEqual({ points: 0, reason: 'Revisión del criterio' });
    mutation.flush({
      correction_id: 'random-correction',
      points_obtained: 0,
      challenge_graded: true,
    });
    expect(settled).toEqual({
      correctionId: 'random-correction',
      pointsObtained: 0,
      challengeGraded: true,
    });
    const id = signal<string | undefined>(undefined);
    const history = TestBed.runInInjectionContext(() => service.history(id));
    TestBed.tick();
    http.expectNone(request => request.url.endsWith('/history'));
    id.set('random-correction');
    TestBed.tick();
    const request = http.expectOne(
      '/api/theoretical-challenge/corrections/random-correction/history',
    );
    expect(request.request.method).toBe('GET');
    request.flush([
      {
        correction_id: 'random-correction',
        previous_score: 10,
        new_score: 0,
        reason: 'Revisión del criterio',
        created_at: '2026-10-25T12:00:00Z',
      },
    ]);
    await Promise.resolve();
    TestBed.tick();
    expect(history.value()?.[0]).toMatchObject({
      previousScore: 10,
      newScore: 0,
      correctionId: 'random-correction',
    });
  });

  it('envía cuerpo exacto en snake_case al endpoint de bulk', () => {
    const service = TestBed.inject(SettledCorrectionsService);
    let result: BulkRectifyResponse | undefined;

    service
      .postBulk({
        contentId: 'content-1',
        questionId: 7,
        correctionIds: ['c-1', 'c-2'],
        mode: 'POINTS',
        points: 75,
        reason: 'Recalificación general',
      })
      .subscribe(res => (result = res));

    const req = http.expectOne('/api/theoretical-challenge/corrections/bulk');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({
      content_id: 'content-1',
      question_id: 7,
      correction_ids: ['c-1', 'c-2'],
      mode: 'POINTS',
      points: 75,
      reason: 'Recalificación general',
    });

    req.flush({
      total: 2,
      updated: 1,
      unchanged: 1,
      failed: 0,
      results: [
        {
          correction_id: 'c-1',
          status: 'UPDATED',
          points_obtained: 75,
          error: null,
        },
        {
          correction_id: 'c-2',
          status: 'UNCHANGED',
          points_obtained: 75,
          error: null,
        },
      ],
    });

    expect(result).toEqual({
      total: 2,
      updated: 1,
      unchanged: 1,
      failed: 0,
      results: [
        {
          correctionId: 'c-1',
          status: 'UPDATED',
          pointsObtained: 75,
          error: null,
        },
        {
          correctionId: 'c-2',
          status: 'UNCHANGED',
          pointsObtained: 75,
          error: null,
        },
      ],
    });
  });

  it('procesa 250 items en tandas de 100 en secuencia, agrega resultados y reporta progreso', () => {
    const service = TestBed.inject(SettledCorrectionsService);
    const ids = Array.from({ length: 250 }, (_, i) => `id-${i + 1}`);
    const progressCalls: [number, number][] = [];
    let finalResult: BulkRectifyResponse | undefined;

    service
      .bulkRectify(
        {
          contentId: 'content-1',
          questionId: 7,
          correctionIds: ids,
          mode: 'FULL_SCORE',
          points: null,
          reason: 'Motivo válido de más de diez caracteres',
        },
        (completed, total) => progressCalls.push([completed, total]),
      )
      .subscribe(res => (finalResult = res));

    // Primera tanda: 100 items
    const req1 = http.expectOne('/api/theoretical-challenge/corrections/bulk');
    const body1 = req1.request.body as BulkWireBody;
    expect(body1.question_id).toBe(7);
    expect(body1.correction_ids.length).toBe(100);
    expect(body1.correction_ids[0]).toBe('id-1');
    expect(body1.correction_ids[99]).toBe('id-100');
    expect(body1.points).toBeNull();
    // Aún no debe haber un segundo request en vuelo
    http.expectNone(r => r !== req1.request);

    req1.flush({
      total: 100,
      updated: 90,
      unchanged: 10,
      failed: 0,
      results: Array.from({ length: 100 }, (_, i) => ({
        correction_id: `id-${i + 1}`,
        status: i < 90 ? 'UPDATED' : 'UNCHANGED',
        points_obtained: 25,
        error: null,
      })),
    });

    expect(progressCalls).toEqual([[100, 250]]);

    // Segunda tanda: 100 items (en secuencia)
    const req2 = http.expectOne('/api/theoretical-challenge/corrections/bulk');
    const body2 = req2.request.body as BulkWireBody;
    expect(body2.correction_ids.length).toBe(100);
    expect(body2.correction_ids[0]).toBe('id-101');
    expect(body2.correction_ids[99]).toBe('id-200');

    req2.flush({
      total: 100,
      updated: 95,
      unchanged: 5,
      failed: 0,
      results: Array.from({ length: 100 }, (_, i) => ({
        correction_id: `id-${101 + i}`,
        status: i < 95 ? 'UPDATED' : 'UNCHANGED',
        points_obtained: 25,
        error: null,
      })),
    });

    expect(progressCalls).toEqual([
      [100, 250],
      [200, 250],
    ]);

    // Tercera tanda: 50 items (en secuencia)
    const req3 = http.expectOne('/api/theoretical-challenge/corrections/bulk');
    const body3 = req3.request.body as BulkWireBody;
    expect(body3.correction_ids.length).toBe(50);
    expect(body3.correction_ids[0]).toBe('id-201');
    expect(body3.correction_ids[49]).toBe('id-250');

    req3.flush({
      total: 50,
      updated: 40,
      unchanged: 10,
      failed: 0,
      results: Array.from({ length: 50 }, (_, i) => ({
        correction_id: `id-${201 + i}`,
        status: i < 40 ? 'UPDATED' : 'UNCHANGED',
        points_obtained: 25,
        error: null,
      })),
    });

    expect(progressCalls).toEqual([
      [100, 250],
      [200, 250],
      [250, 250],
    ]);
    expect(finalResult).toBeDefined();
    expect(finalResult?.total).toBe(250);
    expect(finalResult?.updated).toBe(225);
    expect(finalResult?.unchanged).toBe(25);
    expect(finalResult?.failed).toBe(0);
    expect(finalResult?.results.length).toBe(250);
  });

  it('corta la secuencia ante error 500, detiene tandas posteriores y entrega lo acumulado', () => {
    const service = TestBed.inject(SettledCorrectionsService);
    const ids = Array.from({ length: 250 }, (_, i) => `id-${i + 1}`);
    let receivedError: BulkRectifyPartialFailure | undefined;
    let successResult: BulkRectifyResponse | undefined;

    service
      .bulkRectify({
        contentId: 'content-1',
        questionId: 7,
        correctionIds: ids,
        mode: 'ZERO',
        points: null,
        reason: 'Motivo de prueba',
      })
      .subscribe({
        next: res => (successResult = res),
        error: err => (receivedError = err as BulkRectifyPartialFailure),
      });

    // Tanda 1 (100 items) exitosa
    const req1 = http.expectOne('/api/theoretical-challenge/corrections/bulk');
    req1.flush({
      total: 100,
      updated: 80,
      unchanged: 20,
      failed: 0,
      results: Array.from({ length: 100 }, (_, i) => ({
        correction_id: `id-${i + 1}`,
        status: 'UPDATED',
        points_obtained: 0,
        error: null,
      })),
    });

    // Tanda 2 (100 items) falla por 500
    const req2 = http.expectOne('/api/theoretical-challenge/corrections/bulk');
    req2.flush({ message: 'Internal Server Error' }, { status: 500, statusText: 'Server Error' });

    // NO debe haber tanda 3
    http.expectNone('/api/theoretical-challenge/corrections/bulk');

    expect(successResult).toBeUndefined();
    expect(receivedError).toBeDefined();
    expect(receivedError?.completedIds.length).toBe(100);
    expect(receivedError?.remainingIds.length).toBe(150);
    expect(receivedError?.remainingIds[0]).toBe('id-101');
    expect(receivedError?.partialResponse.total).toBe(100);
    expect(receivedError?.partialResponse.updated).toBe(80);
  });
});
