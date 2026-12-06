import { ValueProvider } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { describe, expect, it } from 'vitest';

import { ApiError } from '../../../../core/models/problem-details.model';

import {
  canApproveDraft,
  canApproveQuestion,
  canRegenerate,
  describeDraftError as describeDraftErrorRule,
  editOf,
  toQuestionEdit,
  validateQuestionEdit as validateQuestionEditRule,
  withQuestion,
} from './draft-review.rules';
import { DraftQuestion, DraftView } from './question-generator.models';

import { FakeI18nPort, provideSpanishI18n } from '../../../../core/i18n/i18n-testing';

const i18n = (provideSpanishI18n() as ValueProvider).useValue as FakeI18nPort;
const validateQuestionEdit: typeof validateQuestionEditRule = (...args) =>
  validateQuestionEditRule(args[0], args[1], (key, params) => i18n.t(key, params));
const describeDraftError: typeof describeDraftErrorRule = (...args) =>
  describeDraftErrorRule(args[0], (key, params) => i18n.t(key, params));

const question = (overrides: Partial<DraftQuestion> = {}): DraftQuestion => ({
  id: 'q-1',
  position: 1,
  type: 'MULTIPLE_CHOICE',
  difficulty: 'MEDIUM',
  statement: '¿Qué política sigue una pila?',
  options: ['FIFO', 'LIFO', 'Aleatoria', 'Por prioridad'],
  correctOptionIndex: 1,
  reviewStatus: 'PENDING',
  regenerationsUsed: 0,
  regenerationsLeft: 3,
  ...overrides,
});

const draft = (questions: DraftQuestion[], overrides: Partial<DraftView> = {}): DraftView => ({
  generationRequestId: 'req-1',
  version: 1,
  status: 'IN_REVIEW',
  counts: { pending: 0, approved: 0, discarded: 0 },
  questions,
  ...overrides,
});

const conflict = (body: object): HttpErrorResponse =>
  new HttpErrorResponse({ status: 409, error: body });

/** What the page gets in the app: `authInterceptor` wraps every problem+json in an `ApiError`. */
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

describe('validateQuestionEdit (HU86)', () => {
  it('accepts a complete multiple choice edition', () => {
    expect(validateQuestionEdit('MULTIPLE_CHOICE', editOf(question()))).toEqual([]);
  });

  it('asks for a statement of 10 to 500 characters', () => {
    expect(validateQuestionEdit('TRUE_FALSE', { statement: 'Corta', correctAnswer: true })).toEqual(
      ['El enunciado tiene que tener entre 10 y 500 caracteres.'],
    );
  });

  it('asks for four different options and the correct one', () => {
    const errors = validateQuestionEdit('MULTIPLE_CHOICE', {
      statement: '¿Qué política sigue una pila?',
      options: ['FIFO', 'fifo', 'Aleatoria', 'Por prioridad'],
      correctOptionIndex: undefined,
    });

    expect(errors).toEqual([
      'Las opciones tienen que ser distintas entre sí.',
      'Marcá cuál es la opción correcta.',
    ]);
  });

  it('asks for a single word without spaces', () => {
    expect(
      validateQuestionEdit('SHORT_ANSWER', {
        statement: '¿Cómo se llama la estructura?',
        expectedAnswer: 'pila de datos',
      }),
    ).toEqual(['La respuesta tiene que ser una sola palabra, sin espacios.']);
  });

  it('asks for a guide answer of 20 to 1000 characters', () => {
    expect(
      validateQuestionEdit('OPEN_ANSWER', {
        statement: 'Explicá qué es una pila.',
        expectedAnswer: 'LIFO',
      }),
    ).toEqual(['La respuesta guía tiene que tener entre 20 y 1000 caracteres.']);
  });
});

describe('toQuestionEdit (HU86)', () => {
  it('sends only the answer fields of the type, trimmed', () => {
    expect(
      toQuestionEdit('SHORT_ANSWER', {
        statement: ' ¿Cómo se llama? ',
        expectedAnswer: ' pila ',
        options: ['a'],
      }),
    ).toEqual({ statement: '¿Cómo se llama?', expectedAnswer: 'pila' });
  });
});

describe('approval rules (HU86)', () => {
  it('CA7 - a question that could not be generated cannot be approved', () => {
    expect(canApproveQuestion(question({ generationFailed: true }))).toBe(false);
    expect(canApproveQuestion(question())).toBe(true);
  });

  it('CA3 - a question without regenerations left cannot be regenerated', () => {
    expect(canRegenerate(question({ regenerationsUsed: 3, regenerationsLeft: 0 }))).toBe(false);
  });

  it('the set needs nothing pending and at least one approved', () => {
    expect(canApproveDraft(draft([], { counts: { pending: 0, approved: 1, discarded: 1 } }))).toBe(
      true,
    );
    expect(canApproveDraft(draft([], { counts: { pending: 1, approved: 1, discarded: 0 } }))).toBe(
      false,
    );
    expect(canApproveDraft(draft([], { counts: { pending: 0, approved: 0, discarded: 2 } }))).toBe(
      false,
    );
    expect(
      canApproveDraft(
        draft([], { status: 'APPROVED', counts: { pending: 0, approved: 2, discarded: 0 } }),
      ),
    ).toBe(false);
  });
});

describe('withQuestion (HU86 CA2)', () => {
  it('replaces the question and recounts the review states', () => {
    const approved = question({ reviewStatus: 'APPROVED' });
    const other = question({ id: 'q-2', position: 2, reviewStatus: 'DISCARDED' });

    const updated = withQuestion(draft([approved, other]), {
      ...approved,
      reviewStatus: 'PENDING',
      edited: true,
    });

    expect(updated.questions[0]?.reviewStatus).toBe('PENDING');
    expect(updated.counts).toEqual({ pending: 1, approved: 0, discarded: 1 });
  });
});

describe('describeDraftError (HU86, contract section 6)', () => {
  it('CA4 - highlights the questions of pending_questions', () => {
    const view = describeDraftError(
      conflict({ error: 'pending_questions', pendingQuestionIds: ['q-2'] }),
    );

    expect(view.conflict).toBe('pending_questions');
    expect(view.questionIds).toEqual(['q-2']);
  });

  it('CA5 - marks the questions of retired_sources', () => {
    const view = describeDraftError(
      conflict({ error: 'retired_sources', affectedQuestionIds: ['q-3'] }),
    );

    expect(view.conflict).toBe('retired_sources');
    expect(view.questionIds).toEqual(['q-3']);
  });

  it('CA3 - explains regeneration_limit_reached', () => {
    expect(
      describeDraftError(conflict({ error: 'regeneration_limit_reached', limit: 3 })).message,
    ).toContain('3 veces');
  });

  it('a 504 can be retried after reading the draft again', () => {
    expect(describeDraftError(new HttpErrorResponse({ status: 504 })).retryable).toBe(true);
  });

  it('a 404 does not say whether the draft exists', () => {
    expect(describeDraftError(new HttpErrorResponse({ status: 404 })).message).toBe(
      'El pedido o el borrador no existe, o no es de un curso tuyo.',
    );
  });

  it('a regeneration in a course without AI says so, not that the draft changed', () => {
    const view = describeDraftError(conflict({ error: 'ai_disabled', code: 'AI_DISABLED' }));

    expect(view.message).toContain('no usa IA');
    expect(view.conflict).toBeUndefined();
    expect(view.retryable).toBe(false);
  });
});

describe('describeDraftError behind authInterceptor (HU92, the ApiError of a problem+json)', () => {
  it('highlights the questions of a 409 conflict', () => {
    const view = describeDraftError(
      apiError(409, { error: 'pending_questions', pendingQuestionIds: ['q-2'] }),
    );

    expect(view.conflict).toBe('pending_questions');
    expect(view.questionIds).toEqual(['q-2']);
  });

  it('says the course does not use AI on a 409 ai_disabled', () => {
    expect(describeDraftError(apiError(409, { error: 'ai_disabled' })).message).toContain(
      'no usa IA',
    );
  });

  it('a 404 does not say whether the draft exists', () => {
    expect(describeDraftError(apiError(404, { error: 'not_found' })).message).toBe(
      'El pedido o el borrador no existe, o no es de un curso tuyo.',
    );
  });
});
