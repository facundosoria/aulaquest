import { spanishI18n } from '../../../../core/i18n/i18n-testing';
import { HttpErrorResponse, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import { CohortContextFacade } from '../../../courses/data-access/cohort-context.facade';

import { ComposedContent, EditableContent } from './content-catalog.models';
import { ContentCatalogService } from './content-catalog.service';
import { ManualCorrectionService } from './manual-correction.service';
import { RecalculationConflictsService } from './recalculation-conflicts.service';
import { AttemptResult, DraftSaved, StudentContent } from './student-attempt.models';
import { TeacherAttemptReviewService } from './teacher-attempt-review.service';
import { TeacherContentViewService } from './teacher-content-view.service';
import { StudentAttemptService } from './student-attempt.service';
import {
  EditImpactPreview,
  FORWARD_ONLY_KEY,
  WIZARD_ARCADE_KEY,
  backendProblemValue,
  hasBackendProblem,
  parseBackendError,
  TheoryItem,
  TheoryItemImpact,
} from './theory-bank.models';
import { TheoryBankService } from './theory-bank.service';

/**
 * The theoretical-challenge service speaks snake_case on the wire
 * (`snake-case-wire-angular`). These specs run the real interceptor: the
 * flushed bodies are what the backend sends, with keys taken from its DTOs
 * (`@JsonProperty`), and the subscriptions read the camelCase models.
 */
const i18n = spanishI18n();

describe('theoretical-challenge wire contract (snake_case)', () => {
  let controller: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        { provide: CohortContextFacade, useValue: { cohort: () => null } },
      ],
    });
    controller = TestBed.inject(HttpTestingController);
  });

  afterEach(() => controller.verify());

  it.each(['item_id', 'updated_at', 'version_number'] as const)(
    'sends the bank sort value %s unchanged through the interceptor',
    async field => {
      const bank = TestBed.inject(TheoryBankService);
      bank.setPageSize(10);
      bank.sortBy({ field, direction: 'desc' });
      TestBed.tick();
      controller
        .expectOne(
          req =>
            req.url === '/api/theoretical-challenge/items' &&
            req.params.get('sort') === field + ',desc',
        )
        .flush({ content: [], page: 0, size: 10, total_elements: 0, total_pages: 0 });
      await TestBed.inject(ApplicationRef).whenStable();
      expect(bank.items.value()?.content).toEqual([]);
    },
  );

  it('HU82: reads due_soon of the queue and next_due_at of the counts as camelCase', async () => {
    const corrections = TestBed.inject(ManualCorrectionService);
    TestBed.tick();

    // HU123: the queue comes with the answers already graded, each in its place.
    controller
      .expectOne('/api/theoretical-challenge/corrections/pending?include_graded=true')
      .flush([
        {
          correction_id: 'corr-1',
          content_id: 'c-1',
          statement: 'Explique la herencia',
          instructions: null,
          rubric: null,
          points: 25,
          answer: 'texto',
          grade_scale: 100,
          due_soon: true,
        },
      ]);
    controller
      .expectOne('/api/theoretical-challenge/corrections/pending/count')
      .flush([{ content_id: 'c-1', pending: 1, next_due_at: '2026-10-12T17:00:00Z' }]);
    await TestBed.inject(ApplicationRef).whenStable();

    expect(corrections.pending.value()?.[0].dueSoon).toBe(true);
    expect(corrections.pendingByContent.value()).toEqual([
      { contentId: 'c-1', pending: 1, nextDueAt: '2026-10-12T17:00:00Z' },
    ]);
  });

  it('HU96: reads the handoff of the queue and the cutoffs of the counts as camelCase', async () => {
    const corrections = TestBed.inject(ManualCorrectionService);
    TestBed.tick();

    controller
      .expectOne('/api/theoretical-challenge/corrections/pending?include_graded=true')
      .flush([
        {
          correction_id: 'corr-1',
          content_id: 'c-1',
          statement: 'Explique la herencia',
          instructions: null,
          rubric: null,
          points: 25,
          answer: 'texto',
          grade_scale: 100,
          due_soon: false,
          handed_to_ai: true,
          suggestion_settleable: false,
        },
      ]);
    controller.expectOne('/api/theoretical-challenge/corrections/pending/count').flush([
      {
        content_id: 'c-1',
        pending: 1,
        next_due_at: '2026-10-12T17:00:00Z',
        next_teacher_due_at: '2026-10-11T18:00:00Z',
        next_editable_until: '2026-10-12T16:50:00Z',
      },
    ]);
    await TestBed.inject(ApplicationRef).whenStable();

    expect(corrections.pending.value()?.[0]).toEqual(
      expect.objectContaining({ handedToAi: true, suggestionSettleable: false }),
    );
    expect(corrections.pendingByContent.value()).toEqual([
      {
        contentId: 'c-1',
        pending: 1,
        nextDueAt: '2026-10-12T17:00:00Z',
        nextTeacherDueAt: '2026-10-11T18:00:00Z',
        nextEditableUntil: '2026-10-12T16:50:00Z',
      },
    ]);
  });

  it('composes a content in snake_case and reads ComposedContentResponse as camelCase', () => {
    let composed: ComposedContent | undefined;
    TestBed.inject(ContentCatalogService)
      .compose('9f1c', [{ itemVersionId: 7, order: 1, points: 100 }])
      .subscribe(content => (composed = content));

    const req = controller.expectOne(
      r => r.method === 'POST' && r.url === '/api/theoretical-challenge/contents',
    );
    expect(req.request.body).toEqual({
      challenge_id: '9f1c',
      items: [{ item_version_id: 7, order: 1, points: 100 }],
      presentation_mode: 'CLASSIC',
      navigation: 'FREE',
      level_kind: 'WALKWAY',
      shuffle_questions: false,
    });
    req.flush({
      content_id: 'c-1',
      total_points: 100,
      correction: 'IMMEDIATE',
      grade_scale: 10,
    });

    expect(composed).toEqual({
      contentId: 'c-1',
      totalPoints: 100,
      correction: 'IMMEDIATE',
      gradeScale: 10,
    });
  });

  it('reads StudentContentResponse, its questions and its draft as camelCase', () => {
    let view: StudentContent | undefined;
    TestBed.inject(StudentAttemptService)
      .view('a-1')
      .subscribe(content => (view = content));

    controller.expectOne('/api/theoretical-challenge/attempts/a-1/student-view').flush({
      content_id: 'c-1',
      grade_scale: 100,
      questions: [
        {
          item_version_id: 7,
          statement: '¿2 + 2?',
          type: 'MULTIPLE_CHOICE',
          points: 100,
          payload: { options: ['3', '4'], multiple_answers: true },
        },
      ],
      draft: {
        answers: [{ item_version_id: 7, response: { selected_indexes: [1] } }],
        saved_at: '2026-10-04T12:00:00Z',
      },
    });

    expect(view?.contentId).toBe('c-1');
    expect(view?.gradeScale).toBe(100);
    expect(view?.questions[0].itemVersionId).toBe(7);
    expect(view?.questions[0].payload).toEqual({ options: ['3', '4'], multipleAnswers: true });
    expect(view?.draft?.savedAt).toBe('2026-10-04T12:00:00Z');
    expect(view?.draft?.answers[0]).toEqual({
      itemVersionId: 7,
      response: { selectedIndexes: [1] },
    });
  });

  it('saves the draft in snake_case, free JSON answers included, and reads saved_at', () => {
    let saved: DraftSaved | undefined;
    TestBed.inject(StudentAttemptService)
      .saveDraft('a-1', [{ itemVersionId: 7, response: { selectedIndexes: [1] } }])
      .subscribe(result => (saved = result));

    const req = controller.expectOne(
      r => r.method === 'PUT' && r.url === '/api/theoretical-challenge/attempts/a-1/draft',
    );
    // Draft answers are stored and graded in snake_case.
    expect(req.request.body).toEqual({
      answers: [{ item_version_id: 7, response: { selected_indexes: [1] } }],
    });
    req.flush({ saved_at: '2026-10-04T12:00:00Z' });

    expect(saved).toEqual({ savedAt: '2026-10-04T12:00:00Z' });
  });

  it('reads AttemptResultResponse and its items as camelCase', () => {
    let result: AttemptResult | undefined;
    TestBed.inject(StudentAttemptService)
      .submit('a-1')
      .subscribe(attempt => (result = attempt));

    controller.expectOne('/api/theoretical-challenge/attempts/a-1/submit').flush({
      attempt_id: 'a-1',
      status: 'GRADED',
      submitted: true,
      correction: 'IMMEDIATE',
      grade: 75,
      submitted_at: '2026-10-04T12:05:00Z',
      items: [{ item_version_id: 7, points_obtained: 75, points_possible: 100 }],
      grade_scale: 100,
      manually_adjusted: true,
    });

    expect(result).toEqual({
      attemptId: 'a-1',
      status: 'GRADED',
      submitted: true,
      correction: 'IMMEDIATE',
      grade: 75,
      submittedAt: '2026-10-04T12:05:00Z',
      items: [{ itemVersionId: 7, pointsObtained: 75, pointsPossible: 100 }],
      gradeScale: 100,
      manuallyAdjusted: true,
    });
  });

  it('reads manually_adjusted of the student result as a boolean that is always there (10.6)', () => {
    let result: AttemptResult | undefined;
    TestBed.inject(StudentAttemptService)
      .result('a-1')
      .subscribe(attempt => (result = attempt));

    controller.expectOne('/api/theoretical-challenge/attempts/a-1/result').flush({
      attempt_id: 'a-1',
      status: 'GRADED',
      submitted: true,
      correction: 'IMMEDIATE',
      grade: 75,
      submitted_at: null,
      items: [],
      manually_adjusted: false,
    });

    expect(result?.manuallyAdjusted).toBe(false);
  });

  it('reads the teacher view of an attempt as camelCase, with its rectifications and corrections (D22)', async () => {
    const attemptId = signal('att-1');
    const review = TestBed.runInInjectionContext(() =>
      TestBed.inject(TeacherAttemptReviewService).review(() => attemptId()),
    );
    TestBed.tick();

    controller.expectOne('/api/theoretical-challenge/attempts/att-1/teacher-review').flush({
      attempt_id: 'att-1',
      status: 'GRADED',
      grade: 75,
      grade_scale: 10,
      answers_revealed: true,
      questions: [
        {
          position: 1,
          item_version_id: 7,
          statement: 'Enunciado',
          type: 'MULTIPLE_CHOICE',
          answered: true,
          student_response: { selected_index: 0 },
          outcome: 'PARTIAL',
          points_obtained: 50,
          points_possible: 100,
          correct_answer: { correct_index: 1 },
          grading_item_version_id: 7,
          grading_payload: { options: ['A', 'B'] },
          grading_response: { selected_index: 0 },
          teacher_feedback: null,
          ai_assisted: false,
        },
      ],
      effective_grade: 75,
      manually_adjusted: true,
      rectifications: [
        {
          audit_id: 'a-1',
          grade_revision: 2,
          previous_grade: 60,
          new_grade: 75,
          origin: 'TOTAL_ADJUSTMENT',
          reason: null,
          actor_id: 'user-42',
          rectified_at: '2026-10-20T12:00:00Z',
        },
      ],
      integrity_flags: [],
      corrections: [{ item_version_id: 7, correction_id: 'c-7' }],
    });
    await TestBed.inject(ApplicationRef).whenStable();

    expect(review.value()).toEqual(
      expect.objectContaining({
        gradeScale: 10,
        manuallyAdjusted: true,
        corrections: [{ itemVersionId: 7, correctionId: 'c-7' }],
      }),
    );
    expect(review.value()?.questions[0]).toEqual(
      expect.objectContaining({
        itemVersionId: 7,
        pointsObtained: 50,
        studentResponse: { selectedIndex: 0 },
        correctAnswer: { correctIndex: 1 },
        gradingPayload: { options: ['A', 'B'] },
      }),
    );
    expect(review.value()?.rectifications[0]).toEqual(
      expect.objectContaining({ auditId: 'a-1', previousGrade: 60, actorId: 'user-42' }),
    );
  });

  it('sends the teacher total to the attempt in the scale of the questionnaire, in snake_case (D-H)', () => {
    TestBed.inject(TeacherAttemptReviewService)
      .setTotalGrade('att-1', 8.5, 'Ajuste por participación')
      .subscribe();

    const request = controller.expectOne(
      '/api/theoretical-challenge/attempts/att-1/teacher-total-grade',
    );
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({ grade: 8.5, reason: 'Ajuste por participación' });
    request.flush({ grade: 85, grade_revision: 2, audit_id: 'a-2', changed: true });
  });

  it('creates a bank question in snake_case and reads ItemResponseDto as camelCase', () => {
    let item: TheoryItem | undefined;
    TestBed.inject(TheoryBankService)
      .createItem(
        {
          statement: '¿2 + 2?',
          type: 'MULTIPLE_CHOICE',
          payload: { options: ['3', '4'], optionIds: ['o-1', 'o-2'] },
          criterion: { correctIndex: 1 },
        },
        'course-1',
      )
      .subscribe(created => (item = created));

    const req = controller.expectOne(
      r => r.method === 'POST' && r.url === '/api/theoretical-challenge/items',
    );
    // HU111: the question is created in the bank of the course it is loaded from.
    expect(req.request.params.get('cohortId')).toBe('course-1');
    // The canonical field is `type`; the payload and criterion are stored and graded in snake_case.
    expect(req.request.body).toEqual({
      statement: '¿2 + 2?',
      type: 'MULTIPLE_CHOICE',
      payload: { options: ['3', '4'], option_ids: ['o-1', 'o-2'] },
      criterion: { correct_index: 1 },
    });
    req.flush({
      item_id: 3,
      item_version_id: 7,
      version_number: 1,
      statement: '¿2 + 2?',
      type: 'MULTIPLE_CHOICE',
      payload: { options: ['3', '4'], option_ids: ['o-1', 'o-2'] },
      criterion: { correct_index: 1 },
      author_id: 'prof-1',
      total_versions: 1,
      created_at: '2026-10-04T12:00:00Z',
    });

    expect(item).toEqual({
      itemId: 3,
      itemVersionId: 7,
      versionNumber: 1,
      statement: '¿2 + 2?',
      type: 'MULTIPLE_CHOICE',
      payload: { options: ['3', '4'], optionIds: ['o-1', 'o-2'] },
      criterion: { correctIndex: 1 },
      authorId: 'prof-1',
      totalVersions: 1,
      createdAt: '2026-10-04T12:00:00Z',
    });
  });

  it('keeps reading the ErrorApi message once the error body goes through the interceptor', () => {
    let error: HttpErrorResponse | undefined;
    TestBed.inject(StudentAttemptService)
      .result('a-1')
      .subscribe({ error: (e: HttpErrorResponse) => (error = e) });

    controller.expectOne('/api/theoretical-challenge/attempts/a-1/result').flush(
      {
        timestamp: '2026-10-04T12:00:00Z',
        status: 404,
        error: 'Not Found',
        message: 'El intento no existe',
      },
      { status: 404, statusText: 'Not Found' },
    );

    expect(error?.status).toBe(404);
    expect((error?.error as { message?: string }).message).toBe('El intento no existe');
  });

  // The interceptor converts keys, not text: the field names inside `message`
  // are matched by hand, so these pin the exact text the backend builds.
  it('reads the HU49 422 by the snake_case field names FullScoreRule writes', () => {
    let error: unknown;
    TestBed.inject(ContentCatalogService)
      .compose('9f1c', [{ itemVersionId: 7, order: 1, points: 90 }])
      .subscribe({ error: (e: unknown) => (error = e) });

    controller.expectOne('/api/theoretical-challenge/contents').flush(
      {
        status: 422,
        error: 'Unprocessable Entity',
        message: 'points: content.points.total_mismatch; sum: 90.00',
      },
      { status: 422, statusText: 'Unprocessable Entity' },
    );

    // UUID-013: the translated view genericizes unknown codes; the raw channel is the one
    // that keeps the exact `field: key` and `field: value` text the backend builds.
    expect(hasBackendProblem(error, 'points', 'content.points.total_mismatch')).toBe(true);
    expect(backendProblemValue(error, 'sum')).toBe('90.00');
    expect(parseBackendError(i18n, error).fieldErrors['points']).toBe(
      i18n.t('theoryBank.invalidField'),
    );
  });

  it('marks the bank form field the validator names in snake_case', () => {
    let error: unknown;
    TestBed.inject(TheoryBankService)
      .createItem(
        {
          statement: '¿2 + 2?',
          type: 'MULTIPLE_CHOICE',
          payload: { options: ['3', '4'], optionIds: ['o-1', 'o-2'] },
        },
        'course-1',
      )
      .subscribe({ error: (e: unknown) => (error = e) });

    controller.expectOne('/api/theoretical-challenge/items?cohortId=course-1').flush(
      {
        status: 400,
        error: 'Bad Request',
        message: 'criterion.correct_index: item.criterion.multiple_choice.correct_index_required',
      },
      { status: 400, statusText: 'Bad Request' },
    );

    const { fieldErrors } = parseBackendError(i18n, error);
    expect(Object.keys(fieldErrors)).toEqual(['criterion.correct_index']);
    expect(fieldErrors['criterion.correct_index']).toBe('Marcá la opción correcta.');
  });

  // Riesgo: las claves de un JSON libre (payload, criterion, response) no son parte del contrato
  // fijo, y el interceptor las pasa a camelCase al leer, igual que a cualquier otra clave. Una clave
  // escrita con guion bajo (`my_key`) vuelve como `myKey`: quien guarde datos en esa forma tiene que
  // leerlos en camelCase. Este test fija el comportamiento real para que un cambio sea deliberado;
  // no se cambia el interceptor global por esto.
  it('camelizes a snake_case key inside a free JSON payload when reading it', () => {
    let view: StudentContent | undefined;
    TestBed.inject(StudentAttemptService)
      .view('a-1')
      .subscribe(content => (view = content));

    controller.expectOne('/api/theoretical-challenge/attempts/a-1/student-view').flush({
      content_id: 'c-1',
      grade_scale: 100,
      questions: [
        {
          item_version_id: 7,
          statement: '¿2 + 2?',
          type: 'MULTIPLE_CHOICE',
          points: 100,
          payload: { my_key: 1 },
        },
      ],
      draft: {
        answers: [],
        saved_at: '2026-10-04T12:00:00Z',
      },
    });

    expect(view?.questions[0].payload).toEqual({ myKey: 1 });
  });

  // HU74: the three fields of the arcade travel on every view of the content, and the key of
  // each CLOZE blank's subtype (never its answer key) reaches the student.
  it('reads presentation_mode, navigation and level_kind of the student view (HU74)', () => {
    let view: StudentContent | undefined;
    TestBed.inject(StudentAttemptService)
      .view('a-1')
      .subscribe(content => (view = content));

    controller.expectOne('/api/theoretical-challenge/attempts/a-1/student-view').flush({
      content_id: 'c-1',
      grade_scale: 100,
      quiz_mode: 'STANDARD',
      presentation_mode: 'ARCADE',
      navigation: 'FORWARD_ONLY',
      level_kind: 'WALKWAY',
      questions: [
        {
          item_version_id: 9,
          statement: 'Completá ___ y ___',
          type: 'CLOZE',
          points: 100,
          payload: {
            text: 'Completá ___ y ___',
            blanks: [
              { type: 'TRUE_FALSE', payload: {} },
              { type: 'MULTIPLE_CHOICE', payload: { options: ['a', 'b'] } },
            ],
          },
        },
      ],
      draft: null,
    });

    expect(view?.presentationMode).toBe('ARCADE');
    expect(view?.navigation).toBe('FORWARD_ONLY');
    expect(view?.levelKind).toBe('WALKWAY');
    expect(view?.questions[0].payload).toEqual({
      text: 'Completá ___ y ___',
      blanks: [
        { type: 'TRUE_FALSE', payload: {} },
        { type: 'MULTIPLE_CHOICE', payload: { options: ['a', 'b'] } },
      ],
    });
  });

  it('saves a CLOZE answer as blanks with index and response in snake_case (HU74)', () => {
    TestBed.inject(StudentAttemptService)
      .saveDraft('a-1', [
        {
          itemVersionId: 9,
          response: {
            blanks: [
              { index: 0, response: { value: true } },
              { index: 1, response: { selectedIndex: 1 } },
            ],
          },
        },
      ])
      .subscribe();

    const req = controller.expectOne(
      r => r.method === 'PUT' && r.url === '/api/theoretical-challenge/attempts/a-1/draft',
    );
    expect(req.request.body).toEqual({
      answers: [
        {
          item_version_id: 9,
          response: {
            blanks: [
              { index: 0, response: { value: true } },
              { index: 1, response: { selected_index: 1 } },
            ],
          },
        },
      ],
    });
    req.flush({ saved_at: '2026-10-04T12:00:00Z' });
  });

  it('reads the three fields of the arcade in the teacher view (HU74)', async () => {
    const teacherView = TestBed.inject(TeacherContentViewService);
    teacherView.view('c-1');
    TestBed.tick();

    controller.expectOne('/api/theoretical-challenge/contents/c-1/teacher-view').flush({
      content_id: 'c-1',
      grade_scale: 10,
      quiz_mode: 'STANDARD',
      presentation_mode: 'ARCADE',
      navigation: 'FORWARD_ONLY',
      level_kind: 'TOWER',
      questions: [],
    });
    await TestBed.inject(ApplicationRef).whenStable();

    const teacher = teacherView.content.value();
    expect(teacher?.presentationMode).toBe('ARCADE');
    expect(teacher?.navigation).toBe('FORWARD_ONLY');
    expect(teacher?.levelKind).toBe('TOWER');
  });

  it('reads shuffle_questions of the teacher view (HU100)', async () => {
    const teacherView = TestBed.inject(TeacherContentViewService);
    teacherView.view('c-1');
    TestBed.tick();

    controller.expectOne('/api/theoretical-challenge/contents/c-1/teacher-view').flush({
      content_id: 'c-1',
      grade_scale: 100,
      quiz_mode: 'STANDARD',
      shuffle_questions: true,
      questions: [],
    });
    await TestBed.inject(ApplicationRef).whenStable();

    expect(teacherView.content.value()?.shuffleQuestions).toBe(true);
  });

  it('reads the 409 of FORWARD_ONLY by its field and key (HU74)', () => {
    let error: unknown;
    TestBed.inject(StudentAttemptService)
      .saveDraft('a-1', [])
      .subscribe({ error: (e: unknown) => (error = e) });

    controller
      .expectOne('/api/theoretical-challenge/attempts/a-1/draft')
      .flush(
        { status: 409, error: 'Conflict', message: 'answers: attempt.navigation.forward_only' },
        { status: 409, statusText: 'Conflict' },
      );

    expect(hasBackendProblem(error, 'answers', FORWARD_ONLY_KEY)).toBe(true);
  });

  it('reads the 422 of a wizard quiz composed in the arcade mode by its field and key (HU74)', () => {
    let error: unknown;
    TestBed.inject(ContentCatalogService)
      .compose('9f1c', [{ itemVersionId: 7, order: 1, points: 100 }], 'ARCADE')
      .subscribe({ error: (e: unknown) => (error = e) });

    controller.expectOne('/api/theoretical-challenge/contents').flush(
      {
        status: 422,
        error: 'Unprocessable Entity',
        message: 'presentation_mode: content.wizard.arcade_not_allowed',
      },
      { status: 422, statusText: 'Unprocessable Entity' },
    );

    expect(hasBackendProblem(error, 'presentation_mode', WIZARD_ARCADE_KEY)).toBe(true);
  });

  describe('editing the quiz of a challenge', () => {
    const CHALLENGE = '5b7e4f0a-8a53-4e0c-9c1f-0d1f6e3b7a21';
    const CONTENT = '0c0f6a4e-2b52-4a68-8f0a-3f8a6f6f1b11';

    it('reads the saved quiz with its item ids, the quiz mode and its attempts', () => {
      let result: EditableContent | undefined;
      TestBed.inject(ContentCatalogService)
        .loadForEdit(CHALLENGE)
        .subscribe(value => (result = value));

      controller.expectOne(`/api/theoretical-challenge/contents/by-challenge/${CHALLENGE}`).flush({
        challenge_id: CHALLENGE,
        open_attempts: 2,
        submitted_attempts: 5,
        content: {
          content_id: CONTENT,
          grade_scale: 10,
          quiz_mode: 'WIZARD',
          presentation_mode: 'CLASSIC',
          navigation: 'FORWARD_ONLY',
          level_kind: 'WALKWAY',
          shuffle_questions: true,
          questions: [
            {
              item_version_id: 71,
              item_id: 7,
              statement: '¿Qué es un puerto?',
              type: 'MULTIPLE_CHOICE',
              points: 100,
              payload: { options: ['a', 'b'] },
              criterion: { correct_index: 0 },
            },
          ],
        },
      });

      expect(result?.openAttempts).toBe(2);
      expect(result?.submittedAttempts).toBe(5);
      expect(result?.content.contentId).toBe(CONTENT);
      expect(result?.content.quizMode).toBe('WIZARD');
      expect(result?.content.gradeScale).toBe(10);
      expect(result?.content.shuffleQuestions).toBe(true);
      expect(result?.content.questions[0]?.itemVersionId).toBe(71);
      expect(result?.content.questions[0]?.itemId).toBe(7);
    });

    it('replaces the quiz with PUT /contents/{id}: the quiz, its modes and the saved question edits in snake_case', () => {
      TestBed.inject(ContentCatalogService)
        .update(CONTENT, {
          content: {
            challengeId: CHALLENGE,
            items: [{ itemVersionId: 71, order: 1, points: 100 }],
            presentationMode: 'CLASSIC',
            navigation: 'FORWARD_ONLY',
            levelKind: 'WALKWAY',
            shuffleQuestions: true,
            gradeScale: 10,
            quizMode: 'WIZARD',
          },
          questionEdits: [
            {
              itemId: 7,
              question: {
                statement: 'Que es un puerto TCP',
                type: 'MULTIPLE_CHOICE',
                payload: { options: ['a', 'b', 'c', 'd'] },
                criterion: { correctIndex: 0 },
                recalculationConfirmed: true,
                reason: 'Errata',
              },
            },
          ],
        })
        .subscribe();

      const request = controller.expectOne(`/api/theoretical-challenge/contents/${CONTENT}`);
      expect(request.request.method).toBe('PUT');
      expect(request.request.body).toEqual({
        content: {
          challenge_id: CHALLENGE,
          items: [{ item_version_id: 71, order: 1, points: 100 }],
          presentation_mode: 'CLASSIC',
          navigation: 'FORWARD_ONLY',
          level_kind: 'WALKWAY',
          shuffle_questions: true,
          grade_scale: 10,
          quiz_mode: 'WIZARD',
        },
        question_edits: [
          {
            item_id: 7,
            question: {
              statement: 'Que es un puerto TCP',
              type: 'MULTIPLE_CHOICE',
              payload: { options: ['a', 'b', 'c', 'd'] },
              criterion: { correct_index: 0 },
              recalculation_confirmed: true,
              reason: 'Errata',
            },
          },
        ],
      });
      request.flush({ content_id: 'new', total_points: 100, correction: 'IMMEDIATE' });
    });
  });
});

/**
 * HU51: the impact of an edit, its confirmation and the course of a composition travel in snake_case,
 * with the keys of `ItemImpactResponse`, `ItemRequestDto` and `ComposeContentRequest`.
 */
describe('HU51 wire contract (snake_case)', () => {
  let controller: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        { provide: CohortContextFacade, useValue: { cohort: () => null } },
      ],
    });
    controller = TestBed.inject(HttpTestingController);
  });

  afterEach(() => controller.verify());

  it('asks for the impact with POST /items/{id}/impact and reads the snake_case answer', () => {
    let impact: TheoryItemImpact | undefined;
    TestBed.inject(TheoryBankService)
      .previewImpact(7, {
        statement: 'S',
        type: 'TRUE_FALSE',
        payload: {},
        criterion: { correctValue: true },
      })
      .subscribe(value => (impact = value));

    const request = controller.expectOne('/api/theoretical-challenge/items/7/impact');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({
      statement: 'S',
      type: 'TRUE_FALSE',
      payload: {},
      criterion: { correct_value: true },
    });
    request.flush({
      edit_classification: 'RECALCULATION',
      estimated_submissions: 20,
      requeued_answers: 0,
      affected_contents: [{ content_id: 'c-1', course_cohort_id: null, submissions: 20 }],
    });

    expect(impact).toEqual({
      editClassification: 'RECALCULATION',
      estimatedSubmissions: 20,
      requeuedAnswers: 0,
      affectedContents: [{ contentId: 'c-1', courseCohortId: null, submissions: 20 }],
    });
  });

  it('asks for the deliveries the edits of a save change with POST /items/impact-preview in snake_case (fase 5.3.6)', () => {
    let preview: EditImpactPreview | undefined;
    TestBed.inject(TheoryBankService)
      .previewEditsImpact({
        questionEdits: [
          {
            itemId: 7,
            question: {
              statement: 'S',
              type: 'TRUE_FALSE',
              payload: {},
              criterion: { correctValue: true },
            },
          },
        ],
        passThreshold: 60,
      })
      .subscribe(value => (preview = value));

    const request = controller.expectOne('/api/theoretical-challenge/items/impact-preview');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({
      question_edits: [
        {
          item_id: 7,
          question: {
            statement: 'S',
            type: 'TRUE_FALSE',
            payload: {},
            criterion: { correct_value: true },
          },
        },
      ],
      pass_threshold: 60,
    });
    request.flush({
      increased: 1,
      decreased: 1,
      unchanged: 0,
      passed_to_failed: 1,
      failed_to_passed: null,
      incompatible_count: 0,
      manual_total_count: 1,
      students: [
        { delivery_id: 'delivery-7f3a', previous_grade: 60, new_grade: 40, status: 'DECREASED' },
        { delivery_id: 'delivery-9c1e', previous_grade: 30, new_grade: null, status: 'NO_GRADE' },
      ],
    });

    expect(preview).toEqual({
      increased: 1,
      decreased: 1,
      unchanged: 0,
      passedToFailed: 1,
      failedToPassed: null,
      incompatibleCount: 0,
      manualTotalCount: 1,
      students: [
        { deliveryId: 'delivery-7f3a', previousGrade: 60, newGrade: 40, status: 'DECREASED' },
        { deliveryId: 'delivery-9c1e', previousGrade: 30, newGrade: null, status: 'NO_GRADE' },
      ],
    });
  });

  it('sends the confirmation of a recalculation as recalculation_confirmed, with the reason', () => {
    TestBed.inject(TheoryBankService)
      .updateItem(7, {
        statement: 'S',
        type: 'TRUE_FALSE',
        payload: {},
        criterion: { correctValue: false },
        recalculationConfirmed: true,
        reason: 'la correcta era falso',
      })
      .subscribe();

    const request = controller.expectOne('/api/theoretical-challenge/items/7');
    expect(request.request.body).toMatchObject({
      recalculation_confirmed: true,
      reason: 'la correcta era falso',
    });
    request.flush({});
    controller.match(() => true).forEach(pending => pending.flush({ content: [] }));
  });

  it('sends the course of a composition as course_cohort_id, next to the random order (HU100)', () => {
    TestBed.inject(ContentCatalogService)
      .compose(
        'challenge-1',
        [{ itemVersionId: 10, order: 1, points: 100 }],
        'CLASSIC',
        'FREE',
        'WALKWAY',
        true,
        '786b5411-3abe-42a7-a49d-f42f64d6d001',
      )
      .subscribe();

    const request = controller.expectOne(
      req => req.method === 'POST' && req.url.endsWith('/contents'),
    );
    expect(request.request.body).toMatchObject({
      challenge_id: 'challenge-1',
      course_cohort_id: '786b5411-3abe-42a7-a49d-f42f64d6d001',
      shuffle_questions: true,
    });
    request.flush({});
  });

  it.each([
    ['course_cohort_id: item.edit.course_archived', 409, 'La pregunta está en un curso archivado'],
    [
      'recalculation_confirmed: item.edit.recalculation_confirmation_required',
      428,
      'Este cambio recalcula notas y hay que confirmarlo',
    ],
    ['course_cohort_id: content.course_cohort.not_member', 403, 'No sos docente con permiso'],
    ['course_cohort_id: content.course_cohort.mismatch', 409, 'ya está publicado en otro curso'],
  ] as const)('translates the HU51 rejection %s', (message, status, text) => {
    const parsed = parseBackendError(
      i18n,
      new HttpErrorResponse({ status, error: { status, message } }),
    );

    expect(Object.values(parsed.fieldErrors).join(' ')).toContain(text);
  });
});

describe('O-6 and HU53 recalculation conflicts wire contract (snake_case)', () => {
  let controller: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    controller = TestBed.inject(HttpTestingController);
  });

  afterEach(() => controller.verify());

  it('reads the total-grade conflicts by their snake_case keys, with no student field', async () => {
    const service = TestBed.inject(RecalculationConflictsService);
    const totalGrades = TestBed.runInInjectionContext(() => service.totalGradesFor(() => ''));
    const pointsConflicts = TestBed.runInInjectionContext(() =>
      service.pointsConflictsFor(() => ''),
    );
    TestBed.tick();

    controller.expectOne('/api/theoretical-challenge/corrections/total-grade-conflicts').flush([
      {
        attempt_id: 'att-1',
        content_id: 'c-1',
        current_grade: 80,
        calculated_grade: 60,
        grade_scale: 10,
      },
    ]);
    controller
      .expectOne('/api/theoretical-challenge/corrections/recalculation-conflicts')
      .flush([]);
    await TestBed.inject(ApplicationRef).whenStable();

    expect(totalGrades.value()).toEqual([
      {
        attemptId: 'att-1',
        contentId: 'c-1',
        currentGrade: 80,
        calculatedGrade: 60,
        gradeScale: 10,
      },
    ]);
    expect(pointsConflicts.value()).toEqual([]);
  });

  it('reads the score conflicts by their snake_case keys, the correction id included', async () => {
    const service = TestBed.inject(RecalculationConflictsService);
    const totalGrades = TestBed.runInInjectionContext(() => service.totalGradesFor(() => ''));
    const pointsConflicts = TestBed.runInInjectionContext(() =>
      service.pointsConflictsFor(() => ''),
    );
    TestBed.tick();

    controller.expectOne('/api/theoretical-challenge/corrections/total-grade-conflicts').flush([]);
    controller.expectOne('/api/theoretical-challenge/corrections/recalculation-conflicts').flush([
      {
        correction_id: 'corr-1',
        content_id: 'c-1',
        statement: 'Explique la herencia',
        points_obtained: 90,
        current_points: 80,
        pending_points: 50,
        grade_scale: 10,
      },
    ]);
    await TestBed.inject(ApplicationRef).whenStable();

    expect(pointsConflicts.value()).toEqual([
      {
        correctionId: 'corr-1',
        contentId: 'c-1',
        statement: 'Explique la herencia',
        pointsObtained: 90,
        currentPoints: 80,
        pendingPoints: 50,
        gradeScale: 10,
      },
    ]);
    expect(totalGrades.value()).toEqual([]);
  });

  it('reads the grade in force after a decision as camelCase, with a null audit when nothing changed', () => {
    let result: unknown;
    TestBed.inject(RecalculationConflictsService)
      .resolveTotalGrade('att-1', 'KEEP_MANUAL')
      .subscribe(value => (result = value));

    const request = controller.expectOne(
      '/api/theoretical-challenge/attempts/att-1/total-grade-conflict',
    );
    expect(request.request.body).toEqual({ choice: 'KEEP_MANUAL' });
    request.flush({ grade: 80, grade_revision: 2, audit_id: null, changed: false });

    expect(result).toEqual({ grade: 80, gradeRevision: 2, auditId: null, changed: false });
  });
});
