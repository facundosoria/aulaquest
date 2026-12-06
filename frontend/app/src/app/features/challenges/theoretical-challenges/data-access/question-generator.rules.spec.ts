import { ValueProvider } from '@angular/core';
import { HttpErrorResponse, HttpHeaders } from '@angular/common/http';
import { describe, expect, it } from 'vitest';

import { ApiError, ProblemDetails } from '../../../../core/models/problem-details.model';

import {
  GenerationMaterialDocument,
  GenerationRequest,
  GenerationRequestParameters,
} from './question-generator.models';
import {
  DEFAULT_GENERATION_FORM,
  EMPTY_TYPE_PERCENT,
  GenerationFormValue,
  POLL_FAST_MS,
  POLL_SLOW_MS,
  TypeCount,
  adjustmentReasonOf,
  assignedDifficultyOf,
  describeGeneratorError as describeGeneratorErrorRule,
  failureMessage as failureMessageRule,
  formatWait as formatWaitRule,
  httpFailureOf,
  isRetryableFailure,
  nextPollDelay,
  parseNumberField,
  rescaleDifficulty,
  spreadEvenly,
  toAdjustedForm,
  toDifficultyCount,
  toDifficultyPercent,
  toGenerationPayload,
  toRetryPayload,
  toTypeCount,
  toTypePercent,
  totalQuestionsOf,
  validateGenerationForm as validateGenerationFormRule,
} from './question-generator.rules';

import { FakeI18nPort, provideSpanishI18n } from '../../../../core/i18n/i18n-testing';

const i18n = (provideSpanishI18n() as ValueProvider).useValue as FakeI18nPort;
const validateGenerationForm: typeof validateGenerationFormRule = (...args) =>
  validateGenerationFormRule(args[0], args[1], (key, params) => i18n.t(key, params));
const describeGeneratorError: typeof describeGeneratorErrorRule = (...args) =>
  describeGeneratorErrorRule(args[0], (key, params) => i18n.t(key, params));
const failureMessage: typeof failureMessageRule = (...args) =>
  failureMessageRule(args[0], (key, params) => i18n.t(key, params), args[2]);
const formatWait: typeof formatWaitRule = (...args) =>
  formatWaitRule(args[0], (key, params) => i18n.t(key, params));

const material: GenerationMaterialDocument[] = [
  { id: 'doc-1', name: 'Apuntes.pdf', pageCount: 12 },
  { id: 'doc-2', name: 'Guia.pdf', pageCount: 4 },
];

const validForm = (overrides: Partial<GenerationFormValue> = {}): GenerationFormValue => ({
  ...DEFAULT_GENERATION_FORM,
  documents: [{ documentId: 'doc-1', pageFrom: null, pageTo: null }],
  ...overrides,
});

const problem = (status: number, body: object, headers?: HttpHeaders): HttpErrorResponse =>
  new HttpErrorResponse({ status, error: body, headers });

/** What the generator gets in the app: `authInterceptor` wraps every problem+json in an `ApiError`. */
const apiError = (status: number, body: object): ApiError =>
  new ApiError(
    {
      type: 'about:blank',
      title: 'Error',
      detail: '',
      instance: '',
      requestId: '',
      status,
      ...body,
    },
    null,
  );

describe('validateGenerationForm (HU85)', () => {
  it('accepts the default split with one document', () => {
    expect(validateGenerationForm(validForm(), material)).toEqual({});
  });

  /** A form whose questions are all of one type. */
  const withTotal = (total: number): Partial<GenerationFormValue> => ({
    typeCount: { ...EMPTY_TYPE_PERCENT, multipleChoice: total },
  });

  it.each([0, 31])('HU120 - rejects a total of %s questions', total => {
    expect(validateGenerationForm(validForm(withTotal(total)), material).totalQuestions).toBe(
      'Pedí entre 1 y 30 preguntas en total.',
    );
  });

  it('HU120 - accepts 1 and 30 questions, the edges of the request', () => {
    expect(validateGenerationForm(validForm(withTotal(1)), material)).toEqual({});
    expect(validateGenerationForm(validForm(withTotal(30)), material)).toEqual({});
  });

  it('HU120 - a type left blank asks for none of it', () => {
    const errors = validateGenerationForm(
      validForm({
        typeCount: { ...DEFAULT_GENERATION_FORM.typeCount, matching: Number.NaN },
      }),
      material,
    );

    expect(errors).toEqual({});
  });

  it('HU120 - asks for whole counts by type', () => {
    const errors = validateGenerationForm(
      validForm({ typeCount: { ...DEFAULT_GENERATION_FORM.typeCount, trueFalse: 2.5 } }),
      material,
    );

    expect(errors.typeCount).toContain('número entero');
    expect(errors.totalQuestions).toBeUndefined();
  });

  it('CA2 - asks for at least one document', () => {
    expect(validateGenerationForm(validForm({ documents: [] }), material).documents).toContain(
      'al menos un documento',
    );
  });

  it('CA2 - rejects the same document twice', () => {
    const repeated = { documentId: 'doc-1', pageFrom: null, pageTo: null };

    expect(
      validateGenerationForm(validForm({ documents: [repeated, repeated] }), material).documents,
    ).toContain('más de una vez');
  });

  it('CA2 - rejects pages beyond the page count of the document', () => {
    const errors = validateGenerationForm(
      validForm({ documents: [{ documentId: 'doc-2', pageFrom: 1, pageTo: 5 }] }),
      material,
    );

    expect(errors.documents).toBe('En "Guia.pdf", las páginas van de 1 a 4.');
  });

  it('CA2 - rejects a first page after the last one', () => {
    const errors = validateGenerationForm(
      validForm({ documents: [{ documentId: 'doc-1', pageFrom: 8, pageTo: 3 }] }),
      material,
    );

    expect(errors.documents).toContain('no puede ser mayor que la final');
  });

  it('rejects a document that is no longer in the material', () => {
    expect(
      validateGenerationForm(
        validForm({ documents: [{ documentId: 'gone', pageFrom: null, pageTo: null }] }),
        material,
      ).documents,
    ).toContain('ya no está disponible');
  });

  it('limits the focus topic and the instructions', () => {
    const errors = validateGenerationForm(
      validForm({ focusTopic: 'x'.repeat(201), instructions: 'y'.repeat(1001) }),
      material,
    );

    expect(errors.focusTopic).toContain('200');
    expect(errors.instructions).toContain('1000');
  });
});

describe('toGenerationPayload (HU85)', () => {
  it('always asks for THEORY and leaves out the empty optional fields', () => {
    expect(toGenerationPayload(validForm({ focusTopic: '  ', instructions: '' }))).toEqual({
      kind: 'THEORY',
      totalQuestions: 10,
      typePercent: { multipleChoice: 50, trueFalse: 20, shortAnswer: 10, openAnswer: 20 },
      difficultyPercent: { easy: 50, medium: 40, hard: 10 },
      distribution: [
        { type: 'MULTIPLE_CHOICE', easy: 2, medium: 2, hard: 1 },
        { type: 'TRUE_FALSE', easy: 1, medium: 1, hard: 0 },
        { type: 'SHORT_ANSWER', easy: 1, medium: 0, hard: 0 },
        { type: 'OPEN_ANSWER', easy: 1, medium: 1, hard: 0 },
      ],
      documents: [{ documentId: 'doc-1' }],
    });
  });

  it('keeps the page range and trims the texts', () => {
    const payload = toGenerationPayload(
      validForm({
        documents: [{ documentId: 'doc-1', pageFrom: 2, pageTo: 6 }],
        focusTopic: ' pilas ',
        instructions: ' sin código ',
      }),
    );

    expect(payload.documents).toEqual([{ documentId: 'doc-1', pageFrom: 2, pageTo: 6 }]);
    expect(payload.focusTopic).toBe('pilas');
    expect(payload.instructions).toBe('sin código');
  });
});

describe('nextPollDelay (HU85)', () => {
  it('checks every 3 s during the first minute and every 10 s after it', () => {
    expect(nextPollDelay(0)).toBe(POLL_FAST_MS);
    expect(nextPollDelay(59_999)).toBe(POLL_FAST_MS);
    expect(nextPollDelay(60_000)).toBe(POLL_SLOW_MS);
  });
});

describe('failureMessage (HU85 CA6)', () => {
  it('explains INSUFFICIENT_MATERIAL and suggests more material', () => {
    expect(failureMessage('INSUFFICIENT_MATERIAL')).toContain('más documentos o más páginas');
  });

  it('explains AI_DISABLED as a course without AI, not as something to try again', () => {
    const message = failureMessage('AI_DISABLED');
    expect(message).toContain('no usa IA');
    expect(message).not.toContain('Probá de nuevo');
  });

  it('never shows an unknown code as the cause', () => {
    expect(failureMessage('SOMETHING_NEW')).toBe(
      'No se pudieron generar las preguntas. Probá de nuevo con un pedido nuevo.',
    );
  });
});

describe('isRetryableFailure (HU92 CA4)', () => {
  it.each(['GENERATION_FAILED', 'ATTEMPTS_EXHAUSTED'])(
    'offers to retry %s, because the same request may succeed next time',
    code => {
      expect(isRetryableFailure(code)).toBe(true);
    },
  );

  it.each(['INSUFFICIENT_MATERIAL', 'INVALID_REQUEST', 'AI_DISABLED'])(
    'does not offer to retry %s, because the same request would fail again',
    code => {
      expect(isRetryableFailure(code)).toBe(false);
    },
  );

  it.each([undefined, 'SOMETHING_NEW'])(
    'offers to retry an unknown or missing code, as the generic message suggests',
    code => {
      expect(isRetryableFailure(code)).toBe(true);
    },
  );
});

describe('toRetryPayload (HU92 CA4, from the parameters the service returns)', () => {
  const parameters: GenerationRequestParameters = {
    typePercent: { multipleChoice: 50, trueFalse: 20, shortAnswer: 10, openAnswer: 20 },
    difficultyPercent: { easy: 30, medium: 50, hard: 20 },
    documents: [{ documentId: 'doc-1', pageFrom: 2, pageTo: 3 }, { documentId: 'doc-2' }],
    focusTopic: 'normalización',
    instructions: 'Preguntas cortas.',
  };
  const failed = (overrides: Partial<GenerationRequest> = {}): GenerationRequest => ({
    id: 'req-1',
    kind: 'THEORY',
    status: 'FAILED',
    totalQuestions: 7,
    createdAt: '2026-10-10T10:00:00Z',
    parameters,
    ...overrides,
  });

  it('builds the body of E1 from kind, total_questions and every parameter', () => {
    expect(toRetryPayload(failed())).toEqual({ kind: 'THEORY', totalQuestions: 7, ...parameters });
  });

  it('sends again only the fields of the contract: a new one waits until it is added here', () => {
    // On purpose: the retry repeats what the contract defines, not whatever the service returns.
    const withNewField = {
      ...parameters,
      new_field: 'x',
      newField: 'x',
    } as GenerationRequestParameters;

    expect(toRetryPayload(failed({ parameters: withNewField }))).toEqual({
      kind: 'THEORY',
      totalQuestions: 7,
      ...parameters,
    });
  });

  it('has nothing to send when the service did not return the parameters', () => {
    expect(toRetryPayload(failed({ parameters: undefined }))).toBeUndefined();
  });

  it.each(['typePercent', 'difficultyPercent'] as const)(
    'has nothing to send when the parameters lack %s, instead of an empty split',
    missing => {
      const incomplete: GenerationRequestParameters = { ...parameters, [missing]: undefined };

      expect(toRetryPayload(failed({ parameters: incomplete }))).toBeUndefined();
    },
  );

  it('does not invent the optional fields that were not asked for', () => {
    const payload = toRetryPayload(
      failed({ parameters: { ...parameters, focusTopic: undefined, instructions: undefined } }),
    );

    expect(payload).toBeDefined();
    expect(Object.keys(payload ?? {})).not.toContain('focusTopic');
    expect(Object.keys(payload ?? {})).not.toContain('instructions');
  });

  it('keeps the page range only where the request had one', () => {
    const payload = toRetryPayload(failed());

    expect(payload?.documents[1]).toEqual({ documentId: 'doc-2' });
    expect(Object.keys(payload?.documents[1] ?? {})).toEqual(['documentId']);
  });

  it('sends a request without documents as it is, so the service answers 400 and the page explains it', () => {
    expect(
      toRetryPayload(failed({ parameters: { ...parameters, documents: [] } }))?.documents,
    ).toEqual([]);
  });

  it('does not share objects with the status it was built from', () => {
    const payload = toRetryPayload(failed());

    expect(payload?.typePercent).not.toBe(parameters.typePercent);
    expect(payload?.documents).not.toBe(parameters.documents);
  });
});

describe('failureMessage pointing to the adjustment (HU92 CA4)', () => {
  it.each(['INSUFFICIENT_MATERIAL', 'INVALID_REQUEST'])(
    'tells the professor to use "Ajustar el pedido" for %s when the page offers it',
    code => {
      expect(failureMessage(code, undefined, true)).toContain('Ajustar el pedido');
    },
  );

  it.each(['INSUFFICIENT_MATERIAL', 'INVALID_REQUEST'])(
    'does not mention a button that is not there for %s',
    code => {
      expect(failureMessage(code)).not.toContain('Ajustar el pedido');
    },
  );

  it('does not mention the adjustment for a failure that is retried as it is', () => {
    expect(failureMessage('GENERATION_FAILED', undefined, true)).not.toContain('Ajustar');
  });

  it('does not mention the adjustment for AI_DISABLED, which no change to the request fixes', () => {
    expect(failureMessage('AI_DISABLED', undefined, true)).not.toContain('Ajustar');
  });
});

describe('adjustmentReasonOf (HU92 CA4)', () => {
  it('adjusts INSUFFICIENT_MATERIAL because the material was short', () => {
    expect(adjustmentReasonOf('INSUFFICIENT_MATERIAL')).toBe('insufficient');
  });

  it('adjusts INVALID_REQUEST because something of the request is no longer valid', () => {
    expect(adjustmentReasonOf('INVALID_REQUEST')).toBe('invalid');
  });

  it.each(['GENERATION_FAILED', 'ATTEMPTS_EXHAUSTED', 'SOMETHING_NEW', undefined])(
    'does not adjust %s, which is retried as it is',
    code => {
      expect(adjustmentReasonOf(code)).toBeUndefined();
    },
  );

  it('does not adjust AI_DISABLED: no change to the request makes the course use AI', () => {
    expect(adjustmentReasonOf('AI_DISABLED')).toBeUndefined();
  });
});

describe('toAdjustedForm (HU92 CA4, preload the form from a failed request)', () => {
  const parameters: GenerationRequestParameters = {
    typePercent: { multipleChoice: 40, trueFalse: 30, shortAnswer: 10, openAnswer: 20 },
    difficultyPercent: { easy: 20, medium: 50, hard: 30 },
    documents: [{ documentId: 'doc-1', pageFrom: 2, pageTo: 3 }, { documentId: 'doc-2' }],
    focusTopic: 'normalización',
    instructions: 'Preguntas cortas.',
  };
  const failed = (overrides: Partial<GenerationRequest> = {}): GenerationRequest => ({
    id: 'req-1',
    kind: 'THEORY',
    status: 'FAILED',
    failureCode: 'INSUFFICIENT_MATERIAL',
    totalQuestions: 7,
    createdAt: '2026-10-10T10:00:00Z',
    parameters,
    ...overrides,
  });

  it('copies every parameter into the form and turns a missing page into null', () => {
    const adjusted = toAdjustedForm(failed(), material);

    // HU120: 7 questions at 40/30/10/20 % and 20/50/30 %, counted as llm-service counts them.
    expect(adjusted?.value).toEqual({
      typeCount: {
        ...EMPTY_TYPE_PERCENT,
        multipleChoice: 3,
        trueFalse: 2,
        shortAnswer: 1,
        openAnswer: 1,
      },
      // The 1/4/2 of the whole request, handed out type by type.
      typePlans: {
        MULTIPLE_CHOICE: { mode: 'CUSTOM', custom: { easy: 1, medium: 2, hard: 0 }, choices: [] },
        TRUE_FALSE: { mode: 'CUSTOM', custom: { easy: 0, medium: 2, hard: 0 }, choices: [] },
        SHORT_ANSWER: { mode: 'CUSTOM', custom: { easy: 0, medium: 0, hard: 1 }, choices: [] },
        OPEN_ANSWER: { mode: 'CUSTOM', custom: { easy: 0, medium: 0, hard: 1 }, choices: [] },
      },
      documents: [
        { documentId: 'doc-1', pageFrom: 2, pageTo: 3 },
        { documentId: 'doc-2', pageFrom: null, pageTo: null },
      ],
      focusTopic: 'normalización',
      instructions: 'Preguntas cortas.',
    });
    expect(adjusted?.removals).toEqual({ documents: 0, pageRanges: [] });
  });

  it('has nothing to preload when the service did not return the parameters', () => {
    expect(toAdjustedForm(failed({ parameters: undefined }), material)).toBeUndefined();
  });

  it('leaves the optional fields empty when the request did not ask for them', () => {
    const adjusted = toAdjustedForm(
      failed({ parameters: { ...parameters, focusTopic: undefined, instructions: undefined } }),
      material,
    );

    expect(adjusted?.value.focusTopic).toBe('');
    expect(adjusted?.value.instructions).toBe('');
  });

  it('drops the documents that are no longer in the material and counts them', () => {
    const adjusted = toAdjustedForm(
      failed({
        parameters: {
          ...parameters,
          documents: [{ documentId: 'gone-1' }, { documentId: 'doc-2' }, { documentId: 'gone-2' }],
        },
      }),
      material,
    );

    expect(adjusted?.value.documents).toEqual([
      { documentId: 'doc-2', pageFrom: null, pageTo: null },
    ]);
    expect(adjusted?.removals).toEqual({ documents: 2, pageRanges: [] });
  });

  it.each([
    ['ends', { documentId: 'doc-2', pageFrom: 1, pageTo: 9 }],
    ['starts', { documentId: 'doc-2', pageFrom: 5 }],
  ])(
    'keeps the document but drops its page range when the range %s beyond the pages it has now',
    (_when, reference) => {
      const adjusted = toAdjustedForm(
        failed({ parameters: { ...parameters, documents: [reference] } }),
        material,
      );

      expect(adjusted?.value.documents).toEqual([
        { documentId: 'doc-2', pageFrom: null, pageTo: null },
      ]);
      expect(adjusted?.removals).toEqual({ documents: 0, pageRanges: ['Guia.pdf'] });
    },
  );

  it.each([
    ['is reversed', { documentId: 'doc-2', pageFrom: 3, pageTo: 2 }],
    ['starts at page 0', { documentId: 'doc-2', pageFrom: 0, pageTo: 1 }],
  ])(
    'drops the page range of a request whose range %s, and keeps the document',
    (_why, reference) => {
      const adjusted = toAdjustedForm(
        failed({ parameters: { ...parameters, documents: [reference] } }),
        material,
      );

      expect(adjusted?.value.documents).toEqual([
        { documentId: 'doc-2', pageFrom: null, pageTo: null },
      ]);
      expect(adjusted?.removals).toEqual({ documents: 0, pageRanges: ['Guia.pdf'] });
    },
  );

  it('keeps a range that still fits, up to the last page', () => {
    const adjusted = toAdjustedForm(
      failed({
        parameters: { ...parameters, documents: [{ documentId: 'doc-2', pageFrom: 1, pageTo: 4 }] },
      }),
      material,
    );

    expect(adjusted?.value.documents).toEqual([{ documentId: 'doc-2', pageFrom: 1, pageTo: 4 }]);
  });

  it('does not share objects with the request it was built from', () => {
    const adjusted = toAdjustedForm(failed(), material);

    expect(adjusted?.value.typeCount).not.toBe(parameters.typePercent);
    expect(adjusted?.value.documents).not.toBe(parameters.documents);
  });
});

describe('formatWait', () => {
  it.each([
    [30, 'menos de un minuto'],
    [60, '1 min'],
    [600, '10 min'],
    [3600, '1 h'],
    [5400, '1 h 30 min'],
  ])('says %s s as "%s"', (seconds, words) => {
    expect(formatWait(seconds)).toBe(words);
  });
});

describe('describeGeneratorError (HU85, contract section 6)', () => {
  it('CA3 - explains the violations of a 400 validation_error in our own words', () => {
    const view = describeGeneratorError(
      problem(400, {
        error: 'validation_error',
        violations: ['El rango de páginas es inválido: empieza después de terminar'],
      }),
    );

    expect(view.violations).toEqual([
      'Revisá las instrucciones y los parámetros de generación ingresados.',
    ]);
    expect(view.retryable).toBe(false);
  });

  it('ERR-062 - never lists the server wording: an unrecognized violation becomes the generic copy', () => {
    const view = describeGeneratorError(
      problem(400, {
        error: 'validation_error',
        violations: ['some_internal_field: whatever the service said'],
      }),
    );

    expect(view.violations).toEqual([
      'Revisá las instrucciones y los parámetros de generación ingresados.',
    ]);
  });

  it('does not infer rejected fields from external free sentences, even when they name familiar rules', () => {
    const view = describeGeneratorError(
      problem(400, {
        error: 'validation_error',
        violations: [
          'La cantidad de preguntas debe estar entre 1 y 30',
          'Los porcentajes por tipo deben ser enteros entre 0 y 100 y sumar 100',
          'Los porcentajes por dificultad deben ser enteros entre 0 y 100 y sumar 100',
          'El documento 3f1a no está disponible en el curso',
          'Se deben elegir entre 1 y 5 documentos',
        ],
      }),
    );

    expect(view.violations).toEqual([
      'Revisá las instrucciones y los parámetros de generación ingresados.',
    ]);
  });

  it('CA4 - says how long to wait after 429 quota_exceeded, from retry_after', () => {
    const view = describeGeneratorError(
      problem(429, { error: 'quota_exceeded', retryAfter: 5400 }),
    );

    expect(view.message).toContain('Podés volver a intentar en 1 h 30 min.');
  });

  it('CA4 - falls back to the Retry-After header', () => {
    const view = describeGeneratorError(
      problem(429, { error: 'quota_exceeded' }, new HttpHeaders({ 'Retry-After': '120' })),
    );

    expect(view.message).toContain('2 min');
  });

  it('tells a budget problem apart from the daily quota', () => {
    expect(describeGeneratorError(problem(429, { error: 'budget_exceeded' })).message).toContain(
      'presupuesto',
    );
  });

  it('says the course does not use AI on a 409 ai_disabled, and does not offer to retry', () => {
    const view = describeGeneratorError(
      problem(409, { error: 'ai_disabled', code: 'AI_DISABLED' }),
    );
    expect(view.message).toContain('no usa IA');
    expect(view.retryable).toBe(false);
  });

  it('decides by status, not by detail', () => {
    expect(
      describeGeneratorError(problem(403, { error: 'forbidden', detail: 'whatever' })).message,
    ).toContain('No tenés permiso para generar preguntas');
  });

  it('lets the professor retry when the generator is unavailable', () => {
    expect(describeGeneratorError(problem(503, { error: 'provider_unavailable' })).retryable).toBe(
      true,
    );
  });

  it.each([
    [409, 'LLM_FUNCTION_OFF', 'apagó la IA', false],
    [409, 'LLM_FUNCTION_REQUIRES_TEACHER_KEY', 'activar tu key personal', false],
    [503, 'LLM_TEACHER_KEY_UNAVAILABLE', 'Tu key no está disponible', true],
    [429, 'LLM_FALLBACK_CAP_REACHED', 'tope de respaldo', false],
  ])(
    'tells the teacher what to do for %i %s, before the status rules',
    (status, code, text, retryable) => {
      const view = describeGeneratorError(problem(status, { code }));

      expect(view.message).toContain(text);
      expect(view.retryable).toBe(retryable);
    },
  );

  it('keeps the status rules for a 409 or a 429 without a policy code', () => {
    expect(describeGeneratorError(problem(409, {})).retryable).toBe(true);
    expect(describeGeneratorError(problem(429, { error: 'quota_exceeded' })).message).not.toContain(
      'tope de respaldo',
    );
  });
});

describe('describeGeneratorError behind authInterceptor (HU92, the ApiError of a problem+json)', () => {
  it('says the course does not use AI on a 409 ai_disabled', () => {
    const view = describeGeneratorError(
      apiError(409, { error: 'ai_disabled', code: 'AI_DISABLED' }),
    );

    expect(view.message).toContain('no usa IA');
    expect(view.retryable).toBe(false);
  });

  it('keeps the violations of a 400 validation_error', () => {
    const view = describeGeneratorError(
      apiError(400, {
        error: 'validation_error',
        violations: ['El tema de foco contiene texto no permitido'],
      }),
    );

    expect(view.violations).toEqual([
      'Revisá las instrucciones y los parámetros de generación ingresados.',
    ]);
  });

  it('says how long to wait after a 429, from retry_after in the body', () => {
    expect(
      describeGeneratorError(apiError(429, { error: 'quota_exceeded', retryAfter: 5400 })).message,
    ).toContain('Podés volver a intentar en 1 h 30 min.');
  });

  it('lets the professor retry a 503', () => {
    expect(describeGeneratorError(apiError(503, { error: 'provider_unavailable' })).retryable).toBe(
      true,
    );
  });

  it('stops indirect cause cycles and still unwraps nested HTTP failures', () => {
    const first = new Error('first');
    const second = new Error('second', { cause: first });
    first.cause = second;
    expect(httpFailureOf(first)).toBeUndefined();
    expect(httpFailureOf(new Error('wrapped', { cause: problem(403, {}) }))?.status).toBe(403);
  });

  it('reads the status and the body of either shape', () => {
    expect(httpFailureOf(apiError(409, { error: 'ai_disabled' }))).toEqual({
      status: 409,
      problem: expect.objectContaining({ error: 'ai_disabled' }) as ProblemDetails,
    });
    expect(httpFailureOf(problem(0, {}))?.status).toBe(0);
    expect(httpFailureOf(new Error('boom'))).toBeUndefined();
  });
});

describe('parameters as the case converter leaves them (HU92 CA4, review)', () => {
  // The converter keeps the snake_case keys of `parameters` (type_percent, focus_topic) and converts their children.
  const wire = {
    type_percent: { multipleChoice: 100, trueFalse: 0, shortAnswer: 0, openAnswer: 0 },
    difficulty_percent: { easy: 30, medium: 50, hard: 20 },
    documents: [{ documentId: 'doc-1' }],
    focus_topic: 'normalización',
    instructions: 'Preguntas cortas.',
  } as unknown as GenerationRequestParameters;
  const failed: GenerationRequest = {
    id: 'req-1',
    kind: 'THEORY',
    status: 'FAILED',
    failureCode: 'INSUFFICIENT_MATERIAL',
    totalQuestions: 5,
    createdAt: '2026-10-10T10:00:00Z',
    parameters: wire,
  };

  it('sends the focus topic again when the retry is built from the wire keys', () => {
    expect(toRetryPayload(failed)).toEqual({
      kind: 'THEORY',
      totalQuestions: 5,
      typePercent: { multipleChoice: 100, trueFalse: 0, shortAnswer: 0, openAnswer: 0 },
      difficultyPercent: { easy: 30, medium: 50, hard: 20 },
      documents: [{ documentId: 'doc-1' }],
      focusTopic: 'normalización',
      instructions: 'Preguntas cortas.',
    });
  });

  it('loads the focus topic into the adjusted form', () => {
    expect(toAdjustedForm(failed, material)?.value.focusTopic).toBe('normalización');
  });
});

describe('the five types that use the course material (T07, 2026-10-23)', () => {
  it('the form starts with the nine types and the new ones at 0', () => {
    expect(DEFAULT_GENERATION_FORM.typeCount).toEqual({
      multipleChoice: 5,
      trueFalse: 2,
      shortAnswer: 1,
      openAnswer: 2,
      matching: 0,
      ordering: 0,
      missingWord: 0,
      numeric: 0,
      cloze: 0,
    });
  });

  it('E1 leaves out the new types at 0, so a llm-service without them still takes the request', () => {
    expect(toGenerationPayload(validForm()).typePercent).toEqual({
      multipleChoice: 50,
      trueFalse: 20,
      shortAnswer: 10,
      openAnswer: 20,
    });
  });

  it('E1 sends a new type once it is asked for, and the old ones always', () => {
    const payload = toGenerationPayload(
      validForm({
        typeCount: {
          ...EMPTY_TYPE_PERCENT,
          multipleChoice: 3,
          matching: 2,
          ordering: 2,
          missingWord: 1,
          numeric: 1,
          cloze: 1,
        },
      }),
    );

    expect(payload.typePercent).toEqual({
      multipleChoice: 30,
      trueFalse: 0,
      shortAnswer: 0,
      openAnswer: 0,
      matching: 20,
      ordering: 20,
      missingWord: 10,
      numeric: 10,
      cloze: 10,
    });
  });

  const failedWith = (
    typePercent: GenerationRequestParameters['typePercent'],
  ): GenerationRequest => ({
    id: 'req-1',
    kind: 'THEORY',
    status: 'FAILED',
    failureCode: 'INSUFFICIENT_MATERIAL',
    totalQuestions: 5,
    createdAt: '2026-10-23T10:00:00Z',
    parameters: {
      typePercent,
      difficultyPercent: { easy: 0, medium: 100, hard: 0 },
      documents: [{ documentId: 'doc-1' }],
    },
  });

  it('adjusting a request from before the new types starts them at 0, never undefined', () => {
    const adjusted = toAdjustedForm(
      failedWith({ multipleChoice: 60, trueFalse: 20, shortAnswer: 0, openAnswer: 20 }),
      material,
    );

    expect(adjusted?.value.typeCount).toEqual({
      ...EMPTY_TYPE_PERCENT,
      multipleChoice: 3,
      trueFalse: 1,
      openAnswer: 1,
    });
  });

  it('adjusting a request with new types keeps them', () => {
    const adjusted = toAdjustedForm(
      failedWith({
        multipleChoice: 50,
        trueFalse: 0,
        shortAnswer: 0,
        openAnswer: 0,
        matching: 25,
        cloze: 25,
      }),
      material,
    );

    // 5 questions: 2.5, 1.25 and 1.25; the largest remainder takes the one left.
    expect(adjusted?.value.typeCount).toEqual({
      ...EMPTY_TYPE_PERCENT,
      multipleChoice: 3,
      matching: 1,
      cloze: 1,
    });
  });

  it('the retry sends the split as the service returned it, without adding keys', () => {
    const split = { multipleChoice: 50, trueFalse: 20, shortAnswer: 10, openAnswer: 20 };

    expect(toRetryPayload(failedWith(split))?.typePercent).toEqual(split);
  });
});

describe('parseNumberField', () => {
  it('reads a number and leaves an empty field empty', () => {
    expect(parseNumberField(' 12 ')).toBe(12);
    expect(parseNumberField('')).toBeNull();
    expect(parseNumberField('doce')).toBeNull();
  });
});

describe('questions by type and by difficulty (HU120)', () => {
  const types = (counts: Partial<TypeCount>): TypeCount => ({ ...EMPTY_TYPE_PERCENT, ...counts });

  it('the total is the sum of the types, a cleared one counting as 0', () => {
    expect(totalQuestionsOf({ typeCount: types({ multipleChoice: 4, cloze: Number.NaN }) })).toBe(
      4,
    );
    expect(assignedDifficultyOf({ easy: 2, medium: Number.NaN, hard: 1 })).toBe(3);
  });

  it('turns counts into whole percents that add up to 100', () => {
    const percent = toTypePercent(types({ multipleChoice: 1, trueFalse: 1, shortAnswer: 1 }));

    expect(Object.values(percent).reduce((sum, part) => sum + part, 0)).toBe(100);
    expect(percent).toEqual(types({ multipleChoice: 34, trueFalse: 33, shortAnswer: 33 }));
  });

  // The promise of the split: llm-service counts the percents back into the same questions.
  it.each([
    [types({ multipleChoice: 1, trueFalse: 1, shortAnswer: 1 })],
    [types({ multipleChoice: 7, trueFalse: 11, cloze: 12 })],
    [types({ matching: 1, ordering: 1, missingWord: 1, numeric: 1, cloze: 1, openAnswer: 2 })],
    [types({ multipleChoice: 29, trueFalse: 1 })],
  ])('the percents of %o give back the same counts', counts => {
    const total = totalQuestionsOf({ typeCount: counts });

    expect(toTypeCount(total, toTypePercent(counts))).toEqual(counts);
  });

  it('does the same for the difficulties', () => {
    const counts = { easy: 2, medium: 3, hard: 2 };

    expect(toDifficultyCount(7, toDifficultyPercent(counts))).toEqual(counts);
  });

  it('spreads a new total keeping the proportions of the difficulties', () => {
    expect(rescaleDifficulty({ easy: 3, medium: 5, hard: 2 }, 20)).toEqual({
      easy: 6,
      medium: 10,
      hard: 4,
    });
  });

  it('puts every question in medium when there are no proportions to keep', () => {
    expect(rescaleDifficulty({ easy: 0, medium: Number.NaN, hard: 0 }, 6)).toEqual({
      easy: 0,
      medium: 6,
      hard: 0,
    });
  });

  it('splits in equal parts, the first ones taking what does not divide', () => {
    expect(spreadEvenly(['easy', 'medium', 'hard'] as const, 10)).toEqual({
      easy: 4,
      medium: 3,
      hard: 3,
    });
  });
});
