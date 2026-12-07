import { HttpErrorResponse, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';

import {
  GenerationRequest,
  GenerationRequestPayload,
  GeneratorProblem,
} from './question-generator.models';
import {
  IDEMPOTENCY_KEY_HEADER,
  QuestionGeneratorService,
  generatorCohortsOf,
} from './question-generator.service';

/** Lets the resource take the flushed answer: httpResource sets its value asynchronously. */
const settled = (): Promise<void> => TestBed.inject(ApplicationRef).whenStable();

const payload: GenerationRequestPayload = {
  kind: 'THEORY',
  totalQuestions: 10,
  typePercent: { multipleChoice: 50, trueFalse: 20, shortAnswer: 10, openAnswer: 20 },
  difficultyPercent: { easy: 30, medium: 50, hard: 20 },
  documents: [{ documentId: 'doc-1', pageFrom: 1, pageTo: 12 }, { documentId: 'doc-2' }],
  focusTopic: 'pilas',
};

/**
 * The wire of the generator (contract with Servicio de LLM / Inteligencia Artificial): requests and responses
 * travel in snake_case through the real case converter, and the code reads
 * camelCase. Expected keys come from the contract, not from the models.
 */
describe('QuestionGeneratorService wire (HU85)', () => {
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

  it('sends the request in snake_case, with snake_case split keys and the Idempotency-Key', () => {
    service.createRequest('cohort-1', payload, 'key-1').subscribe();

    const request = http.expectOne('/api/llm/v1/courses/cohort-1/generation-requests');
    expect(request.request.method).toBe('POST');
    expect(request.request.headers.get(IDEMPOTENCY_KEY_HEADER)).toBe('key-1');
    expect(request.request.body).toEqual({
      kind: 'THEORY',
      total_questions: 10,
      type_percent: { multiple_choice: 50, true_false: 20, short_answer: 10, open_answer: 20 },
      difficulty_percent: { easy: 30, medium: 50, hard: 20 },
      documents: [{ document_id: 'doc-1', page_from: 1, page_to: 12 }, { document_id: 'doc-2' }],
      focus_topic: 'pilas',
    });
    request.flush({ id: 'req-1', kind: 'THEORY', status: 'PENDING', total_questions: 10 });
  });

  it('reads the created request in camelCase', () => {
    let created: GenerationRequest | undefined;
    service.createRequest('cohort-1', payload, 'key-1').subscribe(value => (created = value));

    http.expectOne('/api/llm/v1/courses/cohort-1/generation-requests').flush({
      id: 'req-1',
      kind: 'THEORY',
      status: 'FAILED',
      total_questions: 10,
      created_at: '2026-10-10T10:00:00Z',
      failure_code: 'INSUFFICIENT_MATERIAL',
    });

    expect(created?.totalQuestions).toBe(10);
    expect(created?.createdAt).toBe('2026-10-10T10:00:00Z');
    expect(created?.failureCode).toBe('INSUFFICIENT_MATERIAL');
  });

  it('reads a 429 problem with retry_after as retryAfter', () => {
    let problem: GeneratorProblem | undefined;
    service.createRequest('cohort-1', payload, 'key-1').subscribe({
      error: (error: HttpErrorResponse) => (problem = error.error as GeneratorProblem),
    });

    http
      .expectOne('/api/llm/v1/courses/cohort-1/generation-requests')
      .flush(
        { status: 429, error: 'quota_exceeded', retry_after: 3600, request_id: 'r-1' },
        { status: 429, statusText: 'Too Many Requests' },
      );

    expect(problem).toEqual({
      status: 429,
      error: 'quota_exceeded',
      retryAfter: 3600,
      requestId: 'r-1',
    });
  });

  it('CA8 - lists the material of the cohort from the generator, with page_count as pageCount', async () => {
    const material = TestBed.runInInjectionContext(() =>
      service.materialResource(() => 'cohort-1'),
    );
    TestBed.tick();

    http
      .expectOne('/api/llm/v1/courses/cohort-1/generation-material/documents')
      .flush({ items: [{ id: 'doc-1', name: 'Apuntes.pdf', page_count: 12 }] });
    await settled();

    expect(material.value()?.items).toEqual([{ id: 'doc-1', name: 'Apuntes.pdf', pageCount: 12 }]);
  });

  it('CA5 - lists the professor requests of the cohort', async () => {
    const requests = TestBed.runInInjectionContext(() =>
      service.requestsResource(() => 'cohort-1'),
    );
    TestBed.tick();

    http.expectOne('/api/llm/v1/courses/cohort-1/generation-requests').flush({
      items: [{ id: 'req-2', kind: 'THEORY', status: 'READY', total_questions: 5 }],
    });
    await settled();

    expect(requests.value()?.items[0]?.totalQuestions).toBe(5);
  });

  it('asks nothing while no cohort is selected', () => {
    TestBed.runInInjectionContext(() => service.materialResource(() => undefined));
    TestBed.tick();

    http.expectNone(() => true);
  });

  it('follows one request by its id', async () => {
    const followed = TestBed.runInInjectionContext(() =>
      service.requestResource(
        () => 'cohort-1',
        () => 'req-1',
      ),
    );
    TestBed.tick();

    http
      .expectOne('/api/llm/v1/courses/cohort-1/generation-requests/req-1')
      .flush({ id: 'req-1', kind: 'THEORY', status: 'GENERATING', total_questions: 10 });
    await settled();

    expect(followed.value()?.status).toBe('GENERATING');
  });

  it('asks the courses service for the cohorts of the signed-in user', () => {
    TestBed.runInInjectionContext(() => service.cohortsResource());
    TestBed.tick();

    const request = http.expectOne(candidate => candidate.url === '/api/course/course-cohorts/me');
    expect(request.request.params.get('size')).toBe('100');
    request.flush({ content: [] });
  });
});

describe('generatorCohortsOf (HU85)', () => {
  it('keeps only the cohorts where the user is a full professor', () => {
    expect(
      generatorCohortsOf({
        content: [
          {
            id: 'c-1',
            courseBaseName: 'Programación IV',
            startDate: '2026-03-01',
            professorRole: 'PROFESSOR',
          },
          {
            id: 'c-2',
            courseBaseName: 'Base de datos',
            startDate: '2026-03-01',
            professorRole: 'PROFESSOR_READ_ONLY',
          },
          { id: 'c-3', courseBaseName: 'Redes', startDate: '2026-03-01', professorRole: 'GESTOR' },
          { id: 'c-4', courseBaseName: 'Ingles', startDate: '2026-03-01' },
        ],
      }),
    ).toEqual([{ id: 'c-1', courseBaseName: 'Programación IV', startDate: '2026-03-01' }]);
  });

  it('copes with a page without content', () => {
    expect(generatorCohortsOf(undefined)).toEqual([]);
  });
});
