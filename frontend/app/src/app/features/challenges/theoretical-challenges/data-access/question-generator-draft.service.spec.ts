import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';

import { DraftQuestion } from './question-generator.models';
import { QuestionGeneratorService } from './question-generator.service';

const BASE = '/api/llm/v1/courses/cohort-1/generation-requests/req-1/draft';

/** The draft endpoints (E4 to E9) through the real case converter (HU86). */
describe('QuestionGeneratorService draft wire (HU86)', () => {
  let service: QuestionGeneratorService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(QuestionGeneratorService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('CA1 - reads the draft with each question source in camelCase', async () => {
    const draft = TestBed.runInInjectionContext(() =>
      service.draftResource(
        () => 'cohort-1',
        () => 'req-1',
      ),
    );
    TestBed.tick();

    http.expectOne(BASE).flush({
      generation_request_id: 'req-1',
      version: 1,
      status: 'IN_REVIEW',
      counts: { pending: 1, approved: 0, discarded: 0 },
      questions: [
        {
          id: 'q-1',
          position: 1,
          type: 'MULTIPLE_CHOICE',
          difficulty: 'MEDIUM',
          statement: '¿Qué política sigue una pila?',
          options: ['FIFO', 'LIFO', 'Aleatoria', 'Por prioridad'],
          correct_option_index: 1,
          review_status: 'PENDING',
          regenerations_used: 0,
          regenerations_left: 3,
          source: {
            document_id: 'doc-1',
            document_name: 'Apuntes.pdf',
            page_number: 2,
            text: 'Una pila sigue la política LIFO',
            instruction_suspect: false,
          },
        },
      ],
    });
    await TestBed.inject(ApplicationRef).whenStable();

    const first = draft.value()?.questions[0];
    expect(draft.value()?.generationRequestId).toBe('req-1');
    expect(first?.correctOptionIndex).toBe(1);
    expect(first?.regenerationsLeft).toBe(3);
    expect(first?.source?.documentName).toBe('Apuntes.pdf');
  });

  it('reads a given version with ?version=N', () => {
    TestBed.runInInjectionContext(() =>
      service.draftResource(
        () => 'cohort-1',
        () => 'req-1',
        () => 2,
      ),
    );
    TestBed.tick();

    const request = http.expectOne(candidate => candidate.url === BASE);
    expect(request.request.params.get('version')).toBe('2');
    request.flush({});
  });

  it('edits a question with the answer fields in snake_case (E5)', () => {
    service
      .editQuestion('cohort-1', 'req-1', 'q-1', {
        statement: '¿Qué política sigue una pila?',
        options: ['FIFO', 'LIFO', 'Aleatoria', 'Por prioridad'],
        correctOptionIndex: 1,
      })
      .subscribe();

    const request = http.expectOne(`${BASE}/questions/q-1`);
    expect(request.request.method).toBe('PATCH');
    expect(request.request.body).toEqual({
      statement: '¿Qué política sigue una pila?',
      options: ['FIFO', 'LIFO', 'Aleatoria', 'Por prioridad'],
      correct_option_index: 1,
    });
    request.flush({});
  });

  it('reviews a question with review_status (E6)', () => {
    let reviewed: DraftQuestion | undefined;
    service
      .reviewQuestion('cohort-1', 'req-1', 'q-1', 'APPROVED')
      .subscribe(value => (reviewed = value));

    const request = http.expectOne(`${BASE}/questions/q-1/review`);
    expect(request.request.method).toBe('PUT');
    expect(request.request.body).toEqual({ review_status: 'APPROVED' });
    request.flush({ id: 'q-1', review_status: 'APPROVED', regenerations_left: 3 });

    expect(reviewed?.reviewStatus).toBe('APPROVED');
  });

  it('regenerates a question (E7)', () => {
    service.regenerateQuestion('cohort-1', 'req-1', 'q-1').subscribe();

    const request = http.expectOne(`${BASE}/questions/q-1/regeneration`);
    expect(request.request.method).toBe('POST');
    request.flush({});
  });

  it('CA5 - approves the set acknowledging retired sources (E8)', () => {
    service.approveDraft('cohort-1', 'req-1', { acknowledgeRetiredSources: true }).subscribe();

    const request = http.expectOne(`${BASE}/approval`);
    expect(request.request.body).toEqual({ acknowledge_retired_sources: true });
    request.flush({});
  });

  it('CA6 - opens a new version (E9)', () => {
    service.openDraftVersion('cohort-1', 'req-1').subscribe();

    const request = http.expectOne(`${BASE}/versions`);
    expect(request.request.method).toBe('POST');
    request.flush({});
  });
});
