import { ValueProvider } from '@angular/core';
import { HttpErrorResponse, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import { ApiError } from '../../../../core/models/problem-details.model';

import { DraftQuestion, DraftView } from './question-generator.models';
import {
  ImportedItem,
  QuestionImportService,
  importFailureReason as importFailureReasonRule,
  importableQuestions,
  summarizeImport,
  toImportedItem,
} from './question-import';

import { FakeI18nPort, provideSpanishI18n } from '../../../../core/i18n/i18n-testing';

const i18n = (provideSpanishI18n() as ValueProvider).useValue as FakeI18nPort;
const importFailureReason: typeof importFailureReasonRule = (...args) =>
  importFailureReasonRule(args[0], (key, params) => i18n.t(key, params));

const question = (overrides: Partial<DraftQuestion> = {}): DraftQuestion => ({
  id: 'q-1',
  position: 1,
  type: 'MULTIPLE_CHOICE',
  difficulty: 'MEDIUM',
  statement: '¿Qué política sigue una pila?',
  options: ['FIFO', 'LIFO', 'Aleatoria', 'Por prioridad'],
  correctOptionIndex: 1,
  reviewStatus: 'APPROVED',
  regenerationsUsed: 0,
  regenerationsLeft: 3,
  ...overrides,
});

describe('toImportedItem (HU87, contract section 9)', () => {
  it('MULTIPLE_CHOICE keeps the options and the correct index, with its origin', () => {
    expect(toImportedItem(question({ position: 3 }), 'req-1')).toEqual({
      statement: '¿Qué política sigue una pila?',
      type: 'MULTIPLE_CHOICE',
      payload: { options: ['FIFO', 'LIFO', 'Aleatoria', 'Por prioridad'] },
      criterion: { correctIndex: 1 },
      origin: { generationRequestId: 'req-1', position: 3 },
    });
  });

  it('TRUE_FALSE takes the correct value as its criterion', () => {
    expect(
      toImportedItem(
        question({ type: 'TRUE_FALSE', options: undefined, correctAnswer: false }),
        'req-1',
      ),
    ).toMatchObject({ type: 'TRUE_FALSE', payload: {}, criterion: { correctValue: false } });
  });

  it('SHORT_ANSWER takes the expected word as the only answer', () => {
    expect(
      toImportedItem(
        question({ type: 'SHORT_ANSWER', options: undefined, expectedAnswer: 'pila' }),
        'req-1',
      ),
    ).toMatchObject({ type: 'SHORT_ANSWER', payload: {}, criterion: { answers: ['pila'] } });
  });

  it('SHORT_ANSWER without an answer sends an empty list, so the bank rejects it with its own message', () => {
    expect(
      toImportedItem(
        question({ type: 'SHORT_ANSWER', options: undefined, expectedAnswer: undefined }),
        'req-1',
      ),
    ).toMatchObject({ criterion: { answers: [] } });
  });

  it('HU91 - carries the cohort of the request in the origin when the page knows it', () => {
    expect(
      toImportedItem(question({ position: 2 }), 'req-1', { courseCohortId: 'c-1' }),
    ).toMatchObject({
      origin: { generationRequestId: 'req-1', position: 2, courseCohortId: 'c-1' },
    });
  });

  it('OPEN_ANSWER: the statement is the prompt and the guide answer the rubric', () => {
    expect(
      toImportedItem(
        question({
          type: 'OPEN_ANSWER',
          options: undefined,
          statement: 'Explicá qué es una pila.',
          expectedAnswer: 'Una estructura LIFO...',
        }),
        'req-1',
      ),
    ).toMatchObject({
      type: 'OPEN_ANSWER',
      payload: { instructions: 'Explicá qué es una pila.' },
      criterion: { rubric: 'Una estructura LIFO...' },
    });
  });

  it('OPEN_ANSWER leaves the AI correction out unless the caller decides it', () => {
    expect(
      toImportedItem(question({ type: 'OPEN_ANSWER', options: undefined }), 'req-1'),
    ).not.toHaveProperty('aiCorrection');
  });
  it('OPEN_ANSWER carries the AI correction when the caller turns it on', () => {
    expect(
      toImportedItem(question({ type: 'OPEN_ANSWER', options: undefined }), 'req-1', {
        courseCohortId: 'c-1',
        aiCorrection: true,
      }),
    ).toMatchObject({ aiCorrection: true });
  });
  it('OPEN_ANSWER carries the professor choice when the AI correction is turned off', () => {
    expect(
      toImportedItem(question({ type: 'OPEN_ANSWER', options: undefined }), 'req-1', {
        courseCohortId: 'c-1',
        aiCorrection: false,
      }),
    ).toMatchObject({ aiCorrection: false });
  });
  it.each(['MULTIPLE_CHOICE', 'TRUE_FALSE', 'SHORT_ANSWER'] as const)(
    '%s never carries the AI correction',
    type => {
      expect(
        toImportedItem(question({ type }), 'req-1', { courseCohortId: 'c-1', aiCorrection: true }),
      ).not.toHaveProperty('aiCorrection');
    },
  );
  it('HU110 - sends the chosen categories with the new question', () => {
    expect(
      toImportedItem(question(), 'req-1', { courseCohortId: 'c-1', categoryIds: [3, 5] }),
    ).toMatchObject({
      categoryIds: [3, 5],
    });
  });

  it('HU110 - without chosen categories the body has none: no category is the default', () => {
    expect(
      toImportedItem(question(), 'req-1', { courseCohortId: 'c-1', categoryIds: [] }),
    ).not.toHaveProperty('categoryIds');
    expect(toImportedItem(question(), 'req-1', { courseCohortId: 'c-1' })).not.toHaveProperty(
      'categoryIds',
    );
  });

  it('leaves out a type the bank cannot hold', () => {
    expect(
      toImportedItem(question({ type: 'DIAGRAM' as DraftQuestion['type'] }), 'req-1'),
    ).toBeUndefined();
  });
});

describe('importableQuestions (HU87)', () => {
  const draft = (status: DraftView['status']): DraftView => ({
    generationRequestId: 'req-1',
    version: 1,
    status,
    counts: { pending: 0, approved: 2, discarded: 1 },
    questions: [
      question({ id: 'q-3', position: 3 }),
      question({ id: 'q-1', position: 1 }),
      question({ id: 'q-2', position: 2, reviewStatus: 'DISCARDED' }),
    ],
  });

  it('CA6 - takes only the approved questions, in position order', () => {
    expect(importableQuestions(draft('APPROVED')).map(item => item.position)).toEqual([1, 3]);
  });

  it('CA5 - takes nothing from a draft in review', () => {
    expect(importableQuestions(draft('IN_REVIEW'))).toEqual([]);
  });
});

describe('summarizeImport and importFailureReason (HU87 CA4)', () => {
  it('counts the created, the existing and the failed ones', () => {
    expect(
      summarizeImport([
        { position: 1, outcome: 'created' },
        { position: 2, outcome: 'existing' },
        { position: 3, outcome: 'failed', reason: 'x' },
        { position: 4, outcome: 'unsupported', reason: 'y' },
        { position: 5, outcome: 'existing', outsideCourse: true, categoriesNotApplied: true },
        { position: 6, outcome: 'existing', categoriesNotApplied: true },
      ]),
    ).toEqual({
      created: 1,
      existing: 3,
      outsideCourse: 1,
      categoriesNotApplied: 2,
      failed: [
        { position: 3, outcome: 'failed', reason: 'x' },
        { position: 4, outcome: 'unsupported', reason: 'y' },
      ],
    });
  });

  it('answers with generic copy when the 400 rejection code is not cataloged (UUID-015)', () => {
    expect(
      importFailureReason(
        new HttpErrorResponse({
          status: 400,
          error: { message: 'statement: item.statement.too_long' },
        }),
      ),
    ).toBe(
      'El banco rechazó la pregunta y no pudimos identificar el motivo. Revisá su contenido e intentá de nuevo.',
    );
  });

  const rejection = (status: number, message?: string): HttpErrorResponse =>
    new HttpErrorResponse({ status, error: message === undefined ? null : { message } });

  it('HU92 - reads the rejection behind authInterceptor, which wraps the bank problem+json', () => {
    const bankProblem = (status: number, message: string): ApiError =>
      new ApiError(
        {
          type: 'about:blank',
          title: 'No pudimos completar la corrección',
          detail: message,
          instance: '/api/theoretical-challenge/items',
          requestId: '',
          status,
          message,
        } as never,
        null,
      );

    expect(importFailureReason(bankProblem(403, 'cohortId: item.course.not_teacher'))).toBe(
      'Para importar tenés que ser docente de este curso con permiso de escritura.',
    );
    expect(
      importFailureReason(
        bankProblem(400, 'criterion.answers: item.criterion.short_answer.answers_min_size'),
      ),
    ).toBe('El banco la rechazó: Ingresá al menos una respuesta válida.');
  });

  it('HU111 - a 403 says that importing needs a teacher of the course with write access', () => {
    expect(importFailureReason(rejection(403, 'cohortId: item.course.not_teacher'))).toBe(
      'Para importar tenés que ser docente de este curso con permiso de escritura.',
    );
  });

  it('HU111 - a 400 course_mismatch says the question was generated for another course', () => {
    expect(
      importFailureReason(rejection(400, 'origin.course_cohort_id: item.origin.course_mismatch')),
    ).toBe('Esta pregunta se generó para otro curso, así que no se puede cargar en este banco.');
  });

  it('HU111 - a 503 says the courses service did not answer, so it can be retried', () => {
    expect(
      importFailureReason(
        new HttpErrorResponse({ status: 503, error: { params: { dependency: 'courses' } } }),
      ),
    ).toBe(
      'No pudimos confirmar el curso porque el servicio de cursos no responde. Volvé a importar en unos minutos.',
    );
  });

  it('HU110 - a 404 says one of the chosen categories no longer exists', () => {
    expect(importFailureReason(rejection(404, 'no existe la categoria 5'))).toBe(
      'Una de las categorías elegidas ya no existe. Elegilas de nuevo.',
    );
  });

  it('HU110 - a 422 too_many says the most categories a question can be in', () => {
    expect(importFailureReason(rejection(422, 'category_ids: item.category.too_many'))).toBe(
      'Una pregunta puede estar en 20 categorías como máximo.',
    );
  });
});

describe('QuestionImportService wire (HU87 with HU84)', () => {
  let service: QuestionImportService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(QuestionImportService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('sends the item in snake_case with its origin and cohort', () => {
    service
      .importItem(
        toImportedItem(question({ position: 3 }), 'req-1', { courseCohortId: 'course-1' })!,
        'course-1',
      )
      .subscribe();

    // HU111: the question lands in the bank of the course of the generation request.
    const request = http.expectOne('/api/theoretical-challenge/items?cohortId=course-1');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({
      statement: '¿Qué política sigue una pila?',
      type: 'MULTIPLE_CHOICE',
      payload: { options: ['FIFO', 'LIFO', 'Aleatoria', 'Por prioridad'] },
      criterion: { correct_index: 1 },
      origin: { generation_request_id: 'req-1', position: 3, course_cohort_id: 'course-1' },
    });
    request.flush({ item_id: 10 }, { status: 201, statusText: 'Created' });
  });

  it('CA1 - a 201 means the question was created now', () => {
    let imported: ImportedItem | undefined;
    service
      .importItem(toImportedItem(question(), 'req-1')!, 'course-1')
      .subscribe(value => (imported = value));

    http
      .expectOne('/api/theoretical-challenge/items?cohortId=course-1')
      .flush({ item_id: 10 }, { status: 201, statusText: 'Created' });

    expect(imported?.created).toBe(true);
    expect(imported?.item.itemId).toBe(10);
  });

  it('CA2 - a 200 means it was already imported', () => {
    let imported: ImportedItem | undefined;
    service
      .importItem(toImportedItem(question(), 'req-1')!, 'course-1')
      .subscribe(value => (imported = value));

    http
      .expectOne('/api/theoretical-challenge/items?cohortId=course-1')
      .flush({ item_id: 10 }, { status: 200, statusText: 'OK' });

    expect(imported?.created).toBe(false);
  });

  /** A question already imported in this course, as the bank returns it with 200. */
  const existing = (extra: Record<string, unknown> = {}): Record<string, unknown> => ({
    item_id: 10,
    origin: { generation_request_id: 'req-1', position: 1, course_cohort_id: 'course-1' },
    categories: [],
    ...extra,
  });

  const importExisting = (
    body: Record<string, unknown>,
    categoryIds: number[] = [],
  ): (() => ImportedItem | undefined) => {
    let imported: ImportedItem | undefined;
    service
      .importItem(
        toImportedItem(question(), 'req-1', { courseCohortId: 'course-1', categoryIds })!,
        'course-1',
      )
      .subscribe(value => (imported = value));
    http
      .expectOne('/api/theoretical-challenge/items?cohortId=course-1')
      .flush(body, { status: 200, statusText: 'OK' });
    return () => imported;
  };

  it('HU110 - sends the chosen categories in snake_case with the new question', () => {
    service
      .importItem(
        toImportedItem(question(), 'req-1', { courseCohortId: 'course-1', categoryIds: [3, 5] })!,
        'course-1',
      )
      .subscribe();

    const request = http.expectOne('/api/theoretical-challenge/items?cohortId=course-1');
    expect(request.request.body).toMatchObject({ category_ids: [3, 5] });
    request.flush({ item_id: 10 }, { status: 201, statusText: 'Created' });
  });

  it('HU110 - an already imported question gets the chosen categories it lacks, keeping its own', () => {
    // The bank returns the existing item without touching it, so its categories are added apart.
    const result = importExisting(existing({ categories: [{ id: 1, name: 'Pilas' }] }), [3, 1]);

    const assign = http.expectOne('/api/theoretical-challenge/items/10/categories');
    expect(assign.request.method).toBe('PUT');
    expect(assign.request.body).toEqual({ category_ids: [1, 3] });
    assign.flush([
      { id: 1, name: 'Pilas' },
      { id: 3, name: 'Colas' },
    ]);

    expect(result()).toMatchObject({ created: false, categoriesApplied: true });
  });

  it('HU110 - does not touch the categories when the question already has the chosen ones', () => {
    const result = importExisting(existing({ categories: [{ id: 3, name: 'Colas' }] }), [3]);

    expect(result()).toMatchObject({ created: false, categoriesApplied: true });
  });

  it('HU110 - an existing question that cannot take the categories is still imported, flagged', () => {
    const result = importExisting(existing(), [3]);

    http
      .expectOne('/api/theoretical-challenge/items/10/categories')
      .flush(
        { message: 'category_ids: item.category.too_many' },
        { status: 422, statusText: 'Unprocessable Entity' },
      );

    expect(result()).toMatchObject({ created: false, categoriesApplied: false });
  });

  it('HU110 - without chosen categories an existing question is left as it is', () => {
    const result = importExisting(existing());

    expect(result()).toMatchObject({ created: false, outsideCourse: false });
    expect(result()).not.toHaveProperty('categoriesApplied');
  });

  it('HU111 - flags a question imported before the banks by course: it has no course yet', () => {
    // #11691: such an item has no course, and the server does not complete its origin cohort.
    const result = importExisting(
      existing({ origin: { generation_request_id: 'req-1', position: 1 } }),
    );

    expect(result()?.outsideCourse).toBe(true);
  });
});

describe('toImportedItem, the five types that use the course material (T07 section 5)', () => {
  /** Always draws just under 1: Fisher-Yates leaves the order as it was. */
  const last = (): number => 0.999;

  const pairs = [
    { left: 'Pila', right: 'LIFO' },
    { left: 'Cola', right: 'FIFO' },
    { left: 'Lista', right: 'Secuencia' },
  ];
  const orderedItems = ['Calcular el hash', 'Ubicar la posición', 'Agregar la clave'];

  it('MATCHING keeps the left side in order, shuffles the right side and keys the pairs', () => {
    const item = toImportedItem(
      question({ type: 'MATCHING', options: undefined, correctOptionIndex: undefined, pairs }),
      'req-1',
      { random: last },
    );

    expect(item).toMatchObject({ type: 'MATCHING', criterion: { pairs } });
    const payload = item?.payload as { left: string[]; right: string[] };
    expect(payload.left).toEqual(['Pila', 'Cola', 'Lista']);
    expect(payload.right).not.toEqual(['LIFO', 'FIFO', 'Secuencia']);
    expect([...payload.right].sort()).toEqual(['FIFO', 'LIFO', 'Secuencia']);
  });

  it('ORDERING shuffles what the student sees and keeps the order as the key', () => {
    const item = toImportedItem(
      question({ type: 'ORDERING', options: undefined, orderedItems }),
      'req-1',
      { random: last },
    );

    expect(item?.criterion).toEqual({ order: orderedItems });
    expect((item?.payload as { items: string[] }).items).not.toEqual(orderedItems);
  });

  it('MISSING_WORD shows the options of each gap and keeps the correct one in the key', () => {
    expect(
      toImportedItem(
        question({
          type: 'MISSING_WORD',
          options: undefined,
          text: 'Apilar y ___ son básicas.',
          gaps: [{ options: ['desapilar', 'encolar', 'ordenar'], correctIndex: 0 }],
        }),
        'req-1',
      ),
    ).toMatchObject({
      type: 'MISSING_WORD',
      payload: {
        text: 'Apilar y ___ son básicas.',
        gaps: [{ options: ['desapilar', 'encolar', 'ordenar'] }],
      },
      criterion: { gaps: [{ correctIndex: 0 }] },
    });
  });

  it('NUMERIC shows nothing and keys the value with its margin', () => {
    expect(
      toImportedItem(
        question({ type: 'NUMERIC', options: undefined, expectedValue: 2, tolerance: 0.5 }),
        'req-1',
      ),
    ).toMatchObject({
      type: 'NUMERIC',
      payload: {},
      criterion: { expectedValue: 2, tolerance: 0.5 },
    });
  });

  it('CLOZE builds each blank by its type and the total as the sum of the points', () => {
    expect(
      toImportedItem(
        question({
          type: 'CLOZE',
          options: undefined,
          text: 'Se ___ cuando supera ___; usa ___.',
          blanks: [
            { type: 'SHORT_ANSWER', points: 0.1, expectedAnswer: 'redimensiona' },
            { type: 'NUMERIC', points: 0.2, expectedValue: 0.75, tolerance: 0 },
            {
              type: 'MULTIPLE_CHOICE',
              points: 1,
              options: ['encadenamiento', 'recursión', 'ordenamiento', 'herencia'],
              correctOptionIndex: 0,
            },
          ],
        }),
        'req-1',
      ),
    ).toMatchObject({
      type: 'CLOZE',
      payload: {
        text: 'Se ___ cuando supera ___; usa ___.',
        blanks: [
          { payload: {} },
          { payload: {} },
          { payload: { options: ['encadenamiento', 'recursión', 'ordenamiento', 'herencia'] } },
        ],
      },
      criterion: {
        totalPoints: 1.3,
        blanks: [
          { type: 'SHORT_ANSWER', points: 0.1, criterion: { answers: ['redimensiona'] } },
          { type: 'NUMERIC', points: 0.2, criterion: { expectedValue: 0.75, tolerance: 0 } },
          { type: 'MULTIPLE_CHOICE', points: 1, criterion: { correctIndex: 0 } },
        ],
      },
    });
  });
});
