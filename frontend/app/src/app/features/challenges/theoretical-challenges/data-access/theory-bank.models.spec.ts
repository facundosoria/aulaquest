import { spanishI18n } from '../../../../core/i18n/i18n-testing';
import { ApiError } from '../../../../core/models/problem-details.model';
import { HttpErrorResponse, HttpHeaders } from '@angular/common/http';

import { afterEach, describe, expect, it, vi } from 'vitest';

import {
  alignRowsToTypedBlanks,
  countClozeBlanks,
  countTypedBlanks,
  ERROR_CODES,
  isTheoryServiceUnavailable,
  needsConfirmation,
  normalizeTypedBlanks,
  parseBackendError,
  splitClozeText,
  summarizeImpacts,
  TheoryItemImpact,
  theoryServiceRetryAfterSeconds,
} from './theory-bank.models';

/**
 * Validation keys the theoretical-challenge service returns for the four
 * question types the editor maintains (ItemRequestDto and the multiple choice,
 * true/false, matching and ordering payload validators, scoring included).
 */
const BACKEND_KEYS_OF_EDITABLE_TYPES = [
  'item.statement.required',
  'item.type.required',
  'item.payload.required',
  'item.criterion.required',
  'item.payload.inconsistent',
  'item.payload.multiple_choice.options_min_size',
  'item.payload.multiple_choice.options_must_be_text',
  'item.payload.multiple_choice.options_duplicated',
  'item.criterion.multiple_choice.correct_index_required',
  'item.criterion.multiple_choice.correct_index_out_of_range',
  'item.criterion.multiple_choice.scoring_mode_invalid',
  'item.criterion.multiple_choice.weights_must_be_array',
  'item.criterion.multiple_choice.weights_count_mismatch',
  'item.criterion.multiple_choice.weights_out_of_range',
  'item.criterion.multiple_choice.positive_weights_must_sum_100',
  'item.criterion.multiple_choice.correct_indexes_required',
  'item.criterion.multiple_choice.correct_indexes_out_of_range',
  'item.criterion.scoring.must_be_object',
  'item.criterion.scoring.floor_invalid',
  'item.payload.true_false.must_be_object',
  'item.criterion.true_false.correct_value_required',
  'item.payload.matching.left_required',
  'item.payload.matching.right_required',
  'item.payload.matching.duplicate_left_elements',
  'item.payload.matching.duplicate_right_elements',
  'item.payload.matching.elements_must_be_text',
  'item.criterion.matching.pairs_required',
  'item.criterion.matching.duplicate_left',
  'item.criterion.matching.unknown_left_element',
  'item.criterion.matching.unknown_right_element',
  'item.criterion.matching.unpaired_left_element',
  'item.payload.ordering.items_min_size',
  'item.payload.ordering.items_must_be_text',
  'item.payload.ordering.items_duplicated',
  'item.criterion.ordering.order_required',
  'item.criterion.ordering.unknown_element',
  'item.criterion.ordering.duplicate_element',
  'item.criterion.ordering.missing_element',
  'item.payload.open_answer.instructions_required',
  'item.criterion.open_answer.must_be_object',
  'item.criterion.open_answer.rubric_must_be_text',
  // D24: RubricCriteriaRules and OpenAnswerPayloadValidator of the back.
  'item.criterion.open_answer.criteria_must_be_array',
  'item.criterion.open_answer.criteria_count',
  'item.criterion.open_answer.criteria_key_invalid',
  'item.criterion.open_answer.criteria_key_repeated',
  'item.criterion.open_answer.criteria_name_required',
  'item.criterion.open_answer.criteria_name_too_long',
  'item.criterion.open_answer.criteria_description_required',
  'item.criterion.open_answer.criteria_description_too_long',
  'item.criterion.open_answer.criteria_weight_invalid',
  'item.criterion.open_answer.criteria_weight_scale',
  'item.criterion.open_answer.criteria_weights_sum',
  'item.criterion.open_answer.criteria_text_too_long',
  'item.criterion.open_answer.saved_rubric_ref_invalid',
  'item.criterion.open_answer.rubric_ref_requires_grading_instructions',
  'item.criterion.open_answer.saved_criterion_ref_invalid',
  'library.criterion.version_required',
  'library.criterion.not_found',
  'library.criterion.version_not_found',
  'library.criterion.version_stale',
  'library.rubric.name_required',
  'library.rubric.name_too_long',
  'library.rubric.description_too_long',
  'item.payload.short_answer.must_be_object',
  'item.criterion.short_answer.answers_min_size',
  'item.criterion.short_answer.answers_must_be_text',
  'item.criterion.short_answer.answers_must_not_be_blank',
  'item.payload.numeric.must_be_object',
  'item.criterion.numeric.expected_value_required',
  'item.criterion.numeric.tolerance_required',
  'item.criterion.numeric.tolerance_negative',
  'item.payload.missing_word.interaction_invalid',
  'item.payload.missing_word.text_required',
  'item.payload.missing_word.gaps_min_size',
  'item.payload.missing_word.gaps_marker_mismatch',
  'item.payload.missing_word.options_min_size',
  'item.criterion.missing_word.gaps_count_mismatch',
  'item.criterion.missing_word.correct_index_out_of_range',
  'item.type.deferred',
  'item.payload.drag_and_drop_image.image_url_required',
  'item.payload.drag_and_drop_image.image_url_invalid',
  'item.edit.option_id_reused',
  'item.edit.teacher_review_in_immediate_content',
  'item.edit.course_archived',
  'item.edit.recalculation_confirmation_required',
  'item.reason.too_long',
  'content.course_cohort.not_member',
  'content.course_cohort.mismatch',
  'item.payload.colliding_keys',
  'item.criterion.colliding_keys',
  'item.payload.option_ids.must_be_text',
  'item.payload.option_ids.size_mismatch',
  'item.payload.option_ids.blank',
  'item.payload.option_ids.too_long',
  'item.payload.option_ids.duplicated',
  'item.payload.cloze.text_required',
  'item.payload.cloze.blanks_mismatch',
  'item.criterion.cloze.blanks_required',
  'item.criterion.cloze.unsupported_subtype',
  'item.criterion.cloze.total_points_required',
  'item.criterion.cloze.points_required',
  'item.criterion.cloze.points_must_be_positive',
  'item.criterion.cloze.points_sum_mismatch',
  'item.payload.calculated.must_be_object',
  'item.payload.calculated.formula_must_be_in_criterion',
  'item.payload.calculated.variables_required',
  'item.payload.calculated.too_many_variables',
  'item.payload.calculated.variable_duplicated',
  'item.payload.calculated.variable_must_be_object',
  'item.payload.calculated.variable_name_invalid',
  'item.payload.calculated.variable_name_reserved',
  'item.payload.calculated.variable_type_required',
  'item.payload.calculated.variable_type_invalid',
  'item.payload.calculated.variable_range_invalid',
  'item.payload.calculated.variable_range_too_large',
  'item.payload.calculated.variable_range_not_integer',
  'item.payload.calculated.variable_range_too_precise',
  'item.payload.calculated.unused_variable_declared',
  'item.criterion.calculated.must_be_object',
  'item.criterion.calculated.formula_required',
  'item.criterion.calculated.formula_too_long',
  'item.criterion.calculated.formula_invalid',
  'item.criterion.calculated.undeclared_variable_in_formula',
  'item.criterion.calculated.formula_not_finite_in_range',
  'item.criterion.calculated.tolerance_required',
  'item.criterion.calculated.tolerance_negative',
  'item.criterion.calculated.tolerance_positive_required',
  'item.payload.calculated_simple.single_variable_only',
  'item.criterion.calculated_simple.formula_not_linear',
  'item.criterion.calculated_multiple_choice.distractor_count_invalid',
  'item.criterion.calculated_multiple_choice.distractors_not_distinct',
  // HU52: the 409s of editing a question of a wizard quiz.
  'content.wizard.multiple_choice_only',
  'content.wizard.min_options',
  'content.wizard.single_correct',
  'content.wizard.penalty_not_allowed',
  'content.wizard.attempts_in_progress',
  // A points or type change is rejected with 409 when attempts are open.
  'content.points.has_attempts',
  'content.edit.type_change_with_open_attempts',
  // HU110: the categories of the bank.
  'item.category.name.required',
  'item.category.name.too_long',
  'item.category.name_taken',
  'item.category.limit_reached',
  'item.category.subcategory_limit_reached',
  'item.category.too_deep',
  'item.category.too_many',
  'item.category_ids.required',
];

const i18n = spanishI18n();

describe('ERROR_CODES', () => {
  it('uses snake_case for every item error code segment', () => {
    for (const key of [...ERROR_CODES].filter(key => key.startsWith('item.'))) {
      expect(key).toMatch(/^item(\.[a-z0-9_]+)+$/);
    }
  });

  it('uses snake_case for every wizard quiz (HU52), course cohort (HU51) and open-attempts guard error code segment', () => {
    for (const key of [...ERROR_CODES].filter(key => key.startsWith('content.'))) {
      expect(key).toMatch(/^content\.(wizard|course_cohort|points|edit)(\.[a-z0-9_]+)+$/);
    }
  });
  it.each(BACKEND_KEYS_OF_EDITABLE_TYPES)('translates the backend key %s', key => {
    expect(i18n.has(`theoryBank.errors.${key}`)).toBe(true);
  });

  it('only holds keys the backend sends', () => {
    expect([...ERROR_CODES].sort()).toEqual([...BACKEND_KEYS_OF_EDITABLE_TYPES].sort());
  });
});

describe('parseBackendError', () => {
  const badRequest = (message: string): HttpErrorResponse =>
    new HttpErrorResponse({ status: 400, error: { status: 400, message } });

  it('maps a single field error to its i18n text', () => {
    expect(parseBackendError(i18n, badRequest('statement: item.statement.required'))).toEqual({
      fieldErrors: { statement: 'El enunciado no puede estar vacío' },
    });
  });

  it('maps every field of a multi-field message', () => {
    const parsed = parseBackendError(
      i18n,
      badRequest(
        'criterion.pairs: item.criterion.matching.unpaired_left_element; ' +
          'payload.left: item.payload.matching.duplicate_left_elements; ' +
          'payload.right: item.payload.matching.duplicate_right_elements',
      ),
    );

    expect(parsed).toEqual({
      fieldErrors: {
        'criterion.pairs': 'Todos los elementos izquierdos deben estar emparejados',
        'payload.left': 'Existen elementos duplicados en la columna izquierda',
        'payload.right': 'Existen elementos duplicados en la columna derecha',
      },
    });
  });

  it('replaces an unknown i18n key with the field hint (UUID-013)', () => {
    expect(
      parseBackendError(i18n, badRequest('payload: item.payload.unknown')).fieldErrors,
    ).toEqual({
      payload: i18n.t('theoryBank.invalidField'),
    });
  });

  describe('wrapped ApiError', () => {
    const wrapped = (detail: string): ApiError =>
      new ApiError(
        {
          type: 'https://errors.example/validation',
          title: 'Validation',
          status: 400,
          detail,
          instance: '/x',
          requestId: 'r1',
        },
        null,
      );

    it('falls back to the shared status text for a generic placeholder', () => {
      expect(parseBackendError(i18n, wrapped('The request is invalid.'))).toEqual({
        fieldErrors: {},
        generalError: i18n.t('errors.byStatus.400'),
      });
    });

    it('keeps a meaningful problem detail', () => {
      expect(parseBackendError(i18n, wrapped('statement: item.statement.required'))).toEqual({
        fieldErrors: { statement: 'El enunciado no puede estar vacío' },
      });
    });
  });

  it('maps the 422 of a deferred type to the type field (HU13)', () => {
    const deferred = new HttpErrorResponse({
      status: 422,
      error: { status: 422, message: 'type: item.type.deferred' },
    });

    expect(parseBackendError(i18n, deferred)).toEqual({
      fieldErrors: { type: 'Este tipo de pregunta está diferido y todavía no se puede usar' },
    });
  });

  it('turns a message without a field into a translated general error', () => {
    expect(parseBackendError(i18n, badRequest('item.type.required'))).toEqual({
      fieldErrors: {},
      generalError: 'El tipo de pregunta es obligatorio',
    });
  });

  it('does not take the text before a colon of a general message as a field (UUID-013)', () => {
    const notFound = new HttpErrorResponse({
      status: 404,
      error: { status: 404, message: 'Item not found with id: 7' },
    });

    // The server free text never reaches the UI: the general problem becomes the status text.
    expect(parseBackendError(i18n, notFound)).toEqual({
      fieldErrors: {},
      generalError: i18n.t('errors.byStatus.404'),
    });
  });

  it('resolves the general problem while translating the field codes (UUID-013)', () => {
    expect(
      parseBackendError(
        i18n,
        badRequest('el cuerpo no es un JSON valido; statement: item.statement.required'),
      ),
    ).toEqual({
      fieldErrors: { statement: 'El enunciado no puede estar vacío' },
      generalError: i18n.t('errors.byStatus.400'),
    });
  });

  it('reads a plain string body as the message', () => {
    const error = new HttpErrorResponse({ status: 400, error: 'type: item.type.required' });

    expect(parseBackendError(i18n, error).fieldErrors).toEqual({
      type: 'El tipo de pregunta es obligatorio',
    });
  });

  it('falls back to a shared message when the body has no message', () => {
    expect(parseBackendError(i18n, { error: {} })).toEqual({
      fieldErrors: {},
      generalError: i18n.t('errors.unexpected'),
    });
  });

  it('falls back to an unexpected-error message for a non-object error', () => {
    expect(parseBackendError(i18n, undefined)).toEqual({
      fieldErrors: {},
      generalError: i18n.t('errors.unexpected'),
    });
  });

  it('maps the structured errors of the common contract', () => {
    const structured = new HttpErrorResponse({
      status: 400,
      error: {
        status: 400,
        code: 'VALIDATION_ERROR',
        errors: [
          { field: 'statement', code: 'item.statement.required' },
          { field: 'payload.options', code: 'item.payload.unknown' },
        ],
      },
    });

    expect(parseBackendError(i18n, structured)).toEqual({
      fieldErrors: {
        statement: 'El enunciado no puede estar vacío',
        'payload.options': i18n.t('theoryBank.invalidField'),
      },
    });
  });

  it('keeps one general reason when the structured errors repeat it', () => {
    const structured = new HttpErrorResponse({
      status: 409,
      error: {
        status: 409,
        code: 'ITEM_EDIT_CONFLICT',
        errors: [{ code: 'item.edit.course_archived' }, { code: 'item.edit.course_archived' }],
      },
    });

    expect(parseBackendError(i18n, structured).generalError).toBe(
      i18n.t('theoryBank.errors.item.edit.course_archived'),
    );
  });

  it('answers with the status text when the structured errors name nothing usable', () => {
    const structured = new HttpErrorResponse({
      status: 400,
      error: { status: 400, message: 'VALIDATION_ERROR', errors: [{ code: 'VALIDATION_FAILED' }] },
    });

    expect(parseBackendError(i18n, structured)).toEqual({
      fieldErrors: {},
      generalError: i18n.t('errors.byStatus.400'),
    });
  });

  it('tells a forbidden error from a missing one, a conflict and a server failure', () => {
    const withStatus = (status: number): HttpErrorResponse =>
      new HttpErrorResponse({ status, error: { status, message: 'Something' } });

    expect(parseBackendError(i18n, withStatus(403)).generalError).toBe(
      i18n.t('errors.byStatus.403'),
    );
    expect(parseBackendError(i18n, withStatus(409)).generalError).toBe(
      i18n.t('errors.byStatus.409'),
    );
    expect(parseBackendError(i18n, withStatus(500)).generalError).toBe(
      i18n.t('errors.byStatus.5xx'),
    );
  });
});

describe('CLOZE text', () => {
  it('counts one blank for each ___ and splits the text around them', () => {
    expect(countClozeBlanks('Java corre sobre la ___ y lo creó ___.')).toBe(2);
    expect(splitClozeText('Java corre sobre la ___ y lo creó ___.')).toEqual([
      'Java corre sobre la ',
      ' y lo creó ',
      '.',
    ]);
  });

  it('has no blank in a text without ___', () => {
    expect(countClozeBlanks('Sin espacios')).toBe(0);
    expect(splitClozeText('Sin espacios')).toEqual(['Sin espacios']);
  });
});

describe('blanks as the professor types them', () => {
  it('takes a lone underscore, or a few, as one blank each', () => {
    expect(countTypedBlanks('la categoria _ es de tipo')).toBe(1);
    expect(countTypedBlanks('Java corre sobre la __ y lo creó ____.')).toBe(2);
    expect(countTypedBlanks('(_) y ¿_?')).toBe(2);
    expect(countTypedBlanks('_ al empezar y al final _')).toBe(2);
  });

  it('leaves an underscore inside a word as plain text', () => {
    expect(countTypedBlanks('la categoria _ es de tipo null_answer')).toBe(1);
    expect(countTypedBlanks('tipo _null_answer_ o __init__ o max_value')).toBe(0);
  });

  it('keeps counting a run of three or more underscores wherever it is, as it always did', () => {
    expect(countTypedBlanks('El___es')).toBe(1);
    expect(countTypedBlanks('Uno ___ dos ___ tres')).toBe(2);
  });

  it('rewrites every blank to the canonical marker', () => {
    expect(normalizeTypedBlanks('Java corre sobre la _ y lo creó ______ en null_answer.')).toBe(
      'Java corre sobre la ___ y lo creó ___ en null_answer.',
    );
    expect(normalizeTypedBlanks('Uno ___ dos')).toBe('Uno ___ dos');
    expect(countClozeBlanks(normalizeTypedBlanks('a _ b __ c'))).toBe(2);
  });
});

describe('parseBackendError of a CLOZE blank', () => {
  it('names the blank field, with its index, as a field error', () => {
    const error = new HttpErrorResponse({
      status: 400,
      error: {
        status: 400,
        message: 'payload.blanks[1].options: item.payload.multiple_choice.options_min_size',
      },
    });

    expect(parseBackendError(i18n, error)).toEqual({
      fieldErrors: { 'payload.blanks[1].options': 'Ingresá al menos 2 opciones.' },
    });
  });

  it('translates the calculated question errors next to the field that holds them (HU38)', () => {
    const { fieldErrors } = parseBackendError(i18n, {
      error: {
        message:
          'payload.variables[1].name: item.payload.calculated.variable_name_invalid; ' +
          'criterion.formula: item.criterion.calculated.formula_invalid',
      },
    });

    expect(fieldErrors).toEqual({
      'payload.variables[1].name':
        'El nombre de la variable no es válido: letras, números o guion bajo, sin empezar por número',
      'criterion.formula': 'La fórmula no es válida: revisá los operadores y los paréntesis',
    });
  });
});

describe('summarizeImpacts (HU51)', () => {
  const impact = (
    classification: TheoryItemImpact['editClassification'],
    contents: TheoryItemImpact['affectedContents'],
  ): TheoryItemImpact => ({
    editClassification: classification,
    estimatedSubmissions: contents.reduce((total, content) => total + content.submissions, 0),
    requeuedAnswers: 0,
    affectedContents: contents,
  });

  it('only a recalculation needs the confirmation', () => {
    expect(needsConfirmation(impact('RECALCULATION', []))).toBe(true);
    expect(needsConfirmation(impact('ERRATUM', []))).toBe(false);
  });

  it('adds up the recalculating edits, merges each content and lists the most affected first', () => {
    const summary = summarizeImpacts([
      impact('RECALCULATION', [
        { contentId: 'a', courseCohortId: 'cohort-a', submissions: 2 },
        { contentId: 'b', courseCohortId: null, submissions: 1 },
      ]),
      impact('RECALCULATION', [{ contentId: 'b', courseCohortId: null, submissions: 4 }]),
      impact('ERRATUM', [{ contentId: 'c', courseCohortId: null, submissions: 9 }]),
    ]);

    expect(summary.submissions).toBe(7);
    expect(summary.questions.map(question => question.submissions)).toEqual([3, 4]);
    expect(summary.contents).toEqual([
      { contentId: 'b', courseCohortId: null, submissions: 5 },
      { contentId: 'a', courseCohortId: 'cohort-a', submissions: 2 },
    ]);
  });
});

describe('HU122: rows that follow their own blank when the text changes', () => {
  const fresh = (): string => 'nuevo';
  const align = (before: string, after: string, rows: string[]): string[] =>
    alignRowsToTypedBlanks(before, after, rows, fresh);

  it('brings a new row for a blank typed before the others, and the rest keep theirs', () => {
    expect(
      align('La ___ corre sobre la ___.', '___ La ___ corre sobre la ___.', ['JVM', 'CLR']),
    ).toEqual(['nuevo', 'JVM', 'CLR']);
  });

  it('brings the new row between the two rows of the blanks around it', () => {
    expect(
      align('La ___ corre sobre la ___.', 'La ___ corre sobre ___ la ___.', ['JVM', 'CLR']),
    ).toEqual(['JVM', 'nuevo', 'CLR']);
  });

  it('adds the row at the end when the blank is typed at the end', () => {
    expect(align('uno ___ dos', 'uno ___ dos ___', ['JVM'])).toEqual(['JVM', 'nuevo']);
  });

  it('drops the row of the blank that is deleted, not the last one', () => {
    expect(align('a ___ b ___ c ___', 'a b ___ c ___', ['uno', 'dos', 'tres'])).toEqual([
      'dos',
      'tres',
    ]);
    expect(align('a ___ b ___ c ___', 'a ___ b c ___', ['uno', 'dos', 'tres'])).toEqual([
      'uno',
      'tres',
    ]);
  });

  it('keeps the row while a blank grows from one underscore to three', () => {
    expect(align('la _', 'la __', ['JVM'])).toEqual(['JVM']);
    expect(align('la __', 'la ___', ['JVM'])).toEqual(['JVM']);
  });

  it('empties every row when the text has no blank left', () => {
    expect(align('a ___ b', 'a b', ['JVM'])).toEqual([]);
  });

  it('goes by position when the rows were not written for the text', () => {
    expect(align('a ___ b ___ c', '___ a ___ b ___ c', ['solo'])).toEqual([
      'solo',
      'nuevo',
      'nuevo',
    ]);
  });
});

describe('isTheoryServiceUnavailable and theoryServiceRetryAfterSeconds (R2-4)', () => {
  afterEach(() => {
    vi.useRealTimers();
  });

  const apiError = (
    status: number,
    extra: { retryAfterSeconds?: number; params?: Record<string, unknown> } = {},
  ): ApiError =>
    new ApiError(
      {
        type: 'about:blank',
        title: 'Unavailable',
        status,
        detail: '',
        instance: '/api/theoretical-challenge/items',
        requestId: 'req-1',
        ...extra,
      },
      status === 503 ? 'service-unavailable' : null,
    );

  it.each([502, 503, 504])(
    'detects HTTP %i as service unavailable on ApiError and HttpErrorResponse',
    status => {
      expect(isTheoryServiceUnavailable(apiError(status))).toBe(true);
      expect(isTheoryServiceUnavailable(new HttpErrorResponse({ status }))).toBe(true);
    },
  );

  it.each([0, 400, 403, 409, 500])('returns false for HTTP %i', status => {
    expect(isTheoryServiceUnavailable(apiError(status))).toBe(false);
    expect(isTheoryServiceUnavailable(new HttpErrorResponse({ status }))).toBe(false);
  });

  it('returns false for non-HTTP values', () => {
    expect(isTheoryServiceUnavailable(null)).toBe(false);
    expect(isTheoryServiceUnavailable(undefined)).toBe(false);
    expect(isTheoryServiceUnavailable('503')).toBe(false);
  });

  it('reads positive Retry-After seconds from ApiError and HttpErrorResponse', () => {
    vi.useFakeTimers();
    vi.setSystemTime(new Date('2026-11-22T12:00:00.000Z'));

    expect(theoryServiceRetryAfterSeconds(apiError(503, { retryAfterSeconds: 30 }))).toBe(30);
    expect(
      theoryServiceRetryAfterSeconds(apiError(503, { params: { retryAfterSeconds: 12 } })),
    ).toBe(12);
    expect(
      theoryServiceRetryAfterSeconds(
        new HttpErrorResponse({
          status: 503,
          headers: new HttpHeaders({ 'Retry-After': ' 45 ' }),
        }),
      ),
    ).toBe(45);
    expect(
      theoryServiceRetryAfterSeconds(
        new HttpErrorResponse({
          status: 503,
          headers: new HttpHeaders({ 'Retry-After': new Date(Date.now() + 9_000).toUTCString() }),
        }),
      ),
    ).toBe(9);
    expect(
      theoryServiceRetryAfterSeconds(
        new HttpErrorResponse({
          status: 503,
          error: { params: { retry_after_seconds: 20 } },
        }),
      ),
    ).toBe(20);
  });

  it('returns undefined when Retry-After is missing, zero, or invalid', () => {
    expect(theoryServiceRetryAfterSeconds(apiError(503))).toBeUndefined();
    expect(theoryServiceRetryAfterSeconds(new HttpErrorResponse({ status: 503 }))).toBeUndefined();
    expect(
      theoryServiceRetryAfterSeconds(
        new HttpErrorResponse({
          status: 503,
          headers: new HttpHeaders({ 'Retry-After': '0' }),
        }),
      ),
    ).toBeUndefined();
    expect(
      theoryServiceRetryAfterSeconds(
        new HttpErrorResponse({
          status: 503,
          headers: new HttpHeaders({ 'Retry-After': 'not-a-delay' }),
        }),
      ),
    ).toBeUndefined();
  });
});
