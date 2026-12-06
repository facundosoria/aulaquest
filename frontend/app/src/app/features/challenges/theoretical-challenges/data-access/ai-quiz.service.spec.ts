import { provideHttpClient, withInterceptors } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';

import { AiQuizDraft, AiQuizError, AiQuizProgress, AiQuizResult } from './ai-quiz.rules';
import { AiQuizService } from './ai-quiz.service';
import { GenerationRequestPayload } from './question-generator.models';

const COHORT = 'c-1';
const REQUEST = 'req-1';
const API = '/api';
const REQUEST_URL = `${API}/llm/v1/courses/${COHORT}/generation-requests`;
const DRAFT_URL = `${REQUEST_URL}/${REQUEST}/draft`;
const ITEMS_URL = `${API}/theoretical-challenge/items`;
const KEY = 'key-1';

const PAYLOAD: GenerationRequestPayload = {
  kind: 'THEORY',
  totalQuestions: 3,
  typePercent: { multipleChoice: 100, trueFalse: 0, shortAnswer: 0, openAnswer: 0 },
  difficultyPercent: { easy: 0, medium: 100, hard: 0 },
  documents: [{ documentId: 'doc-1' }],
};

const wireRequest = (
  status: string,
  extra: Record<string, unknown> = {},
): Record<string, unknown> => ({
  id: REQUEST,
  kind: 'THEORY',
  status,
  total_questions: 3,
  created_at: '2026-10-25T10:00:00Z',
  ...extra,
});

const wireQuestion = (
  position: number,
  reviewStatus = 'PENDING',
  extra: Record<string, unknown> = {},
): Record<string, unknown> => ({
  id: `q-${position}`,
  position,
  type: 'MULTIPLE_CHOICE',
  difficulty: 'MEDIUM',
  statement: `¿Cuál es la pregunta número ${position}?`,
  options: ['Uno', 'Dos', 'Tres', 'Cuatro'],
  correct_option_index: 1,
  review_status: reviewStatus,
  edited: false,
  regenerations_used: 0,
  regenerations_left: 3,
  generation_failed: false,
  failure_reasons: [],
  ...extra,
});

const wireDraft = (
  questions: Record<string, unknown>[],
  status: 'IN_REVIEW' | 'APPROVED' = 'IN_REVIEW',
): Record<string, unknown> => ({
  generation_request_id: REQUEST,
  version: 1,
  status,
  counts: { pending: 0, approved: 0, discarded: 0 },
  questions,
});

const wireItem = (position: number): Record<string, unknown> => ({
  item_id: 100 + position,
  item_version_id: 200 + position,
  version_number: 1,
  statement: `¿Cuál es la pregunta número ${position}?`,
  type: 'MULTIPLE_CHOICE',
  author_id: 'prof-1',
  total_versions: 1,
  created_at: '2026-10-25T10:00:00Z',
  payload: { options: ['Uno', 'Dos', 'Tres', 'Cuatro'] },
  criterion: { correct_index: 1 },
});

/**
 * Building a quiz with AI against `HttpTestingController`: the services, the snake_case converter
 * and the llm-service and bank contracts are the real ones, so the spec fails if a path, a verb or a
 * wire name changes. Nothing is approved without the professor: generating stops at the draft, and
 * only what the professor approved reaches the bank.
 */
describe('AiQuizService', () => {
  let http: HttpTestingController;
  let service: AiQuizService;
  let progress: AiQuizProgress[];
  let generated: AiQuizDraft | undefined;
  let result: AiQuizResult | undefined;
  let failure: unknown;

  beforeEach(() => {
    // Only the timers: Angular relies on promises, which stay real. RxJS `timer` uses setInterval.
    vi.useFakeTimers({
      toFake: ['setTimeout', 'clearTimeout', 'setInterval', 'clearInterval', 'Date'],
    });
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(AiQuizService);
    progress = [];
    generated = undefined;
    result = undefined;
    failure = undefined;
  });

  afterEach(() => {
    try {
      http.verify();
    } finally {
      vi.useRealTimers();
    }
  });

  const request = (method: string, url: string): TestRequest =>
    http.expectOne(
      candidate => candidate.method === method && candidate.urlWithParams.startsWith(url),
    );

  const none = (method: string, url: string): void => {
    expect(
      http.match(
        candidate => candidate.method === method && candidate.urlWithParams.startsWith(url),
      ),
    ).toHaveLength(0);
  };

  describe('generate', () => {
    const start = (): void => {
      service
        .generate(COHORT, PAYLOAD, KEY, step => progress.push(step))
        .subscribe({
          next: value => (generated = value),
          error: (error: unknown) => (failure = error),
        });
    };

    it('asks and hands back the draft as it is, without reviewing any question (CA1)', () => {
      start();
      const created = request('POST', REQUEST_URL);
      expect(created.request.headers.get('Idempotency-Key')).toBe(KEY);
      created.flush(wireRequest('READY'), { status: 202, statusText: 'Accepted' });
      request('GET', DRAFT_URL).flush(wireDraft([wireQuestion(1), wireQuestion(2)]));

      expect(failure).toBeUndefined();
      expect(generated?.requestId).toBe(REQUEST);
      expect(generated?.draft.questions.map(question => question.reviewStatus)).toEqual([
        'PENDING',
        'PENDING',
      ]);
      none('PUT', DRAFT_URL);
      none('POST', `${DRAFT_URL}/approval`);
      none('POST', ITEMS_URL);
      expect(progress.map(step => step.stage)).toEqual(['requesting']);
    });

    it('checks the request every 3 s until it is ready', async () => {
      start();
      request('POST', REQUEST_URL).flush(wireRequest('PENDING'), {
        status: 202,
        statusText: 'Accepted',
      });
      expect(progress.at(-1)?.stage).toBe('generating');
      none('GET', `${REQUEST_URL}/${REQUEST}`);

      await vi.advanceTimersByTimeAsync(3000);
      request('GET', `${REQUEST_URL}/${REQUEST}`).flush(wireRequest('GENERATING'));
      await vi.advanceTimersByTimeAsync(3000);
      request('GET', `${REQUEST_URL}/${REQUEST}`).flush(wireRequest('READY'));
      request('GET', DRAFT_URL).flush(wireDraft([wireQuestion(1)]));

      expect(generated?.draft.questions).toHaveLength(1);
    });

    it('stops with the failure code when the generator fails (CA4)', () => {
      start();
      request('POST', REQUEST_URL).flush(
        wireRequest('FAILED', { failure_code: 'INSUFFICIENT_MATERIAL' }),
        { status: 202, statusText: 'Accepted' },
      );
      expect(failure).toBeInstanceOf(AiQuizError);
      expect(failure).toMatchObject({ kind: 'generation', failureCode: 'INSUFFICIENT_MATERIAL' });
      none('GET', DRAFT_URL);
    });

    it('says there is nothing to review when no question could be generated (CA4)', () => {
      start();
      request('POST', REQUEST_URL).flush(wireRequest('READY'), {
        status: 202,
        statusText: 'Accepted',
      });
      request('GET', DRAFT_URL).flush(
        wireDraft([wireQuestion(1, 'PENDING', { generation_failed: true })]),
      );
      expect(failure).toMatchObject({ kind: 'nothing', requestId: REQUEST });
    });

    it('stops following when the professor unsubscribes', async () => {
      const subscription = service
        .generate(COHORT, PAYLOAD, KEY, step => progress.push(step))
        .subscribe();
      request('POST', REQUEST_URL).flush(wireRequest('PENDING'), {
        status: 202,
        statusText: 'Accepted',
      });
      subscription.unsubscribe();
      await vi.advanceTimersByTimeAsync(10_000);
      none('GET', `${REQUEST_URL}/${REQUEST}`);
    });
  });

  describe('addApproved', () => {
    const start = (draftBody: Record<string, unknown>): void => {
      service
        .addApproved(COHORT, REQUEST, step => progress.push(step))
        .subscribe({
          next: value => (result = value),
          error: (error: unknown) => (failure = error),
        });
      request('GET', DRAFT_URL).flush(draftBody);
    };

    it('leaves out what the professor did not approve, approves the set and imports only the approved (CA2)', () => {
      start(
        wireDraft([wireQuestion(1, 'APPROVED'), wireQuestion(2), wireQuestion(3, 'DISCARDED')]),
      );

      // A pending question was not chosen: llm-service does not approve a set with pending ones.
      const discard = request('PUT', `${DRAFT_URL}/questions/q-2/review`);
      expect(discard.request.body).toEqual({ review_status: 'DISCARDED' });
      discard.flush(wireQuestion(2, 'DISCARDED'));
      request('POST', `${DRAFT_URL}/approval`).flush(
        wireDraft(
          [wireQuestion(1, 'APPROVED'), wireQuestion(2, 'DISCARDED'), wireQuestion(3, 'DISCARDED')],
          'APPROVED',
        ),
      );
      const imported = request('POST', ITEMS_URL);
      expect(imported.request.urlWithParams).toContain(`cohortId=${COHORT}`);
      expect(imported.request.body).toMatchObject({
        statement: '¿Cuál es la pregunta número 1?',
        origin: { generation_request_id: REQUEST, position: 1, course_cohort_id: COHORT },
      });
      imported.flush(wireItem(1), { status: 201, statusText: 'Created' });

      expect(failure).toBeUndefined();
      expect(result?.items.map(item => item.itemVersionId)).toEqual([201]);
      expect(result?.imports.map(line => line.outcome)).toEqual(['created']);
      expect(result?.skipped).toBe(2);
      expect(progress.at(-1)).toEqual({ stage: 'importing', done: 1, total: 1 });
    });

    it('imports nothing and calls nothing when the professor approved no question', () => {
      start(wireDraft([wireQuestion(1), wireQuestion(2, 'DISCARDED')]));
      expect(failure).toMatchObject({ kind: 'nothing', requestId: REQUEST });
      none('PUT', DRAFT_URL);
      none('POST', `${DRAFT_URL}/approval`);
      none('POST', ITEMS_URL);
    });

    it('imports a draft that was already approved, without approving it again (CA5)', () => {
      start(wireDraft([wireQuestion(1, 'APPROVED'), wireQuestion(2, 'APPROVED')], 'APPROVED'));
      none('PUT', DRAFT_URL);
      none('POST', `${DRAFT_URL}/approval`);
      for (const position of [1, 2]) {
        // The bank answers 200 for a question that was already imported: nothing is duplicated.
        request('POST', ITEMS_URL).flush(wireItem(position), { status: 200, statusText: 'OK' });
      }
      expect(result?.imports.map(line => line.outcome)).toEqual(['existing', 'existing']);
      expect(result?.items).toHaveLength(2);
    });

    it('keeps the questions that got in and says which one the bank rejected (CA6)', () => {
      start(wireDraft([wireQuestion(1, 'APPROVED'), wireQuestion(2, 'APPROVED')], 'APPROVED'));
      request('POST', ITEMS_URL).flush(wireItem(1), { status: 201, statusText: 'Created' });
      request('POST', ITEMS_URL).flush(
        { message: 'statement: item.statement.required' },
        { status: 400, statusText: 'Bad Request' },
      );
      expect(failure).toBeUndefined();
      expect(result?.items.map(item => item.itemVersionId)).toEqual([201]);
      expect(result?.imports.map(line => line.outcome)).toEqual(['created', 'failed']);
    });

    it('puts a question the bank returns twice in the quiz once (CA6)', () => {
      start(wireDraft([wireQuestion(1, 'APPROVED'), wireQuestion(2, 'APPROVED')], 'APPROVED'));
      request('POST', ITEMS_URL).flush(wireItem(1), { status: 200, statusText: 'OK' });
      request('POST', ITEMS_URL).flush(wireItem(1), { status: 200, statusText: 'OK' });
      expect(result?.items).toHaveLength(1);
    });

    it('fails when none of the questions could be imported (CA6)', () => {
      start(wireDraft([wireQuestion(1, 'APPROVED')], 'APPROVED'));
      request('POST', ITEMS_URL).flush({}, { status: 503, statusText: 'Service Unavailable' });
      expect(failure).toMatchObject({ kind: 'importAll', requestId: REQUEST });
    });

    it('names the approval as the step that failed when llm-service refuses the set (CA4)', () => {
      start(wireDraft([wireQuestion(1, 'APPROVED')]));
      request('POST', `${DRAFT_URL}/approval`).flush(
        { error: 'draft_has_retired_sources' },
        { status: 409, statusText: 'Conflict' },
      );
      expect(failure).toMatchObject({ kind: 'approval', requestId: REQUEST });
      none('POST', ITEMS_URL);
    });
  });
});
