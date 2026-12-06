import { HttpErrorResponse } from '@angular/common/http';
import { describe, expect, it } from 'vitest';

import en from '../../../../../assets/i18n/en.json';
import es from '../../../../../assets/i18n/es.json';
import { describeDraftError, validateQuestionEdit } from './draft-review.rules';
import {
  describeGeneratorError,
  validateGenerationForm,
  DEFAULT_GENERATION_FORM,
} from './question-generator.rules';
import { importFailureReason } from './question-import';
import { TheoryTranslate } from './theory-translate';

const translator =
  (dictionary: unknown): TheoryTranslate =>
  (key, params) => {
    let value = dictionary;
    for (const part of key.split('.')) {
      value =
        typeof value === 'object' && value !== null
          ? (value as Record<string, unknown>)[part]
          : undefined;
    }
    if (typeof value !== 'string') throw new Error(`Missing translation: ${key}`);
    return Object.entries(params ?? {}).reduce(
      (text, [name, replacement]) => text.replaceAll(`{{ ${name} }}`, String(replacement)),
      value,
    );
  };

describe('PR475: localized generator, draft and import messages', () => {
  it.each([
    [
      es,
      'El enunciado tiene que tener entre 10 y 500 caracteres.',
      'No pudimos conectarnos para importar la pregunta. Revisá tu conexión y volvé a intentar.',
    ],
    [
      en,
      'The statement must contain between 10 and 500 characters.',
      'We could not connect to import the question. Check your connection and try again.',
    ],
  ])(
    'uses the supplied dictionary and interpolates validation limits',
    (dictionary, statement, offline) => {
      const t = translator(dictionary);
      expect(validateQuestionEdit('TRUE_FALSE', { statement: '', correctAnswer: true }, t)).toEqual(
        [statement],
      );
      expect(importFailureReason(new HttpErrorResponse({ status: 0 }), t)).toBe(offline);
    },
  );

  it('translates 409 and 429 messages without replacing machine-readable conflict codes', () => {
    const t = translator(en);
    const conflict = describeDraftError(
      new HttpErrorResponse({ status: 409, error: { error: 'regeneration_limit_reached' } }),
      t,
    );
    expect(conflict.conflict).toBe('regeneration_limit_reached');
    expect(conflict.message).toBe(
      'This question has already reached the maximum of 3 regenerations.',
    );
    expect(
      describeGeneratorError(new HttpErrorResponse({ status: 429, error: { retryAfter: 120 } }), t)
        .message,
    ).toBe('You reached the request limit. You can try again in 2 min.');
  });

  it('translates document validation and never interpolates an unknown rejection (UUID-015)', () => {
    const t = translator(en);
    expect(validateGenerationForm(DEFAULT_GENERATION_FORM, [], t).documents).toBe(
      'Choose at least one document from the course material.',
    );
    expect(
      importFailureReason(
        new HttpErrorResponse({ status: 400, error: { message: 'criterion.invalid' } }),
        t,
      ),
    ).toBe(
      'The bank rejected the question and we could not identify why. Review it and try again.',
    );
  });
});
