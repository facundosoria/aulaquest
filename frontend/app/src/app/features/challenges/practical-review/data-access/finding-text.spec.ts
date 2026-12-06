import { TestBed } from '@angular/core/testing';

import { I18nPort } from '../../../../core/i18n';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';

import { FeedbackItem } from './attempt-feedback.models';
import { findingText } from './finding-text';

describe('findingText', () => {
  let i18n: I18nPort;

  const coded = (code: string, params: Record<string, number>): FeedbackItem => ({
    severity: 'INFO',
    dimension: 'CORRECTNESS',
    code,
    params,
  });

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    i18n = TestBed.inject(I18nPort);
  });

  it('names a single test in the singular instead of "los 1 tests"', () => {
    expect(findingText(i18n, coded('PRACTICAL_FEEDBACK_BUG_FIXED', { required: 1 }))).toBe(
      'Arreglaste el bug: ahora pasa el test que fallaba con el código original.',
    );
    expect(
      findingText(i18n, coded('PRACTICAL_FEEDBACK_BUG_NOT_FIXED', { required: 1, fixed: 0 })),
    ).toBe(
      'Todavía no arreglaste el bug: el test que fallaba con el código original sigue fallando.',
    );
    expect(findingText(i18n, coded('PRACTICAL_FEEDBACK_BUG_FIX_REGRESSIONS', { count: 1 }))).toBe(
      'Un test que pasaba con el código original ahora falla: revisá que el arreglo no rompa lo que ya funcionaba.',
    );
    expect(findingText(i18n, coded('PRACTICAL_FEEDBACK_MORE_CASES_FAILED', { count: 1 }))).toBe(
      'Otro caso tampoco pasó.',
    );
    expect(findingText(i18n, coded('PRACTICAL_FEEDBACK_ALL_CASES_PASSED', { total: 1 }))).toBe(
      'El caso de prueba registrado aprobó.',
    );
  });

  it('keeps the plural text with the count for any other number', () => {
    expect(findingText(i18n, coded('PRACTICAL_FEEDBACK_BUG_FIXED', { required: 3 }))).toBe(
      'Arreglaste el bug: ahora pasan los 3 tests que fallaban con el código original.',
    );
    expect(findingText(i18n, coded('PRACTICAL_FEEDBACK_BUG_FIX_REGRESSIONS', { count: 2 }))).toBe(
      '2 tests que pasaban con el código original ahora fallan: revisá que el arreglo no rompa lo que ya funcionaba.',
    );
    expect(findingText(i18n, coded('PRACTICAL_FEEDBACK_ALL_CASES_PASSED', { total: 4 }))).toBe(
      'Pasaste los 4 casos de prueba.',
    );
  });

  it('reads the count only from the param of each code', () => {
    expect(
      findingText(i18n, coded('PRACTICAL_FEEDBACK_BUG_NOT_FIXED', { required: 2, fixed: 1 })),
    ).toBe(
      'Todavía no arreglaste el bug: de los 2 tests que fallaban con el código original, pasan 1.',
    );
  });

  it('shows the message the back sent when the finding has no code', () => {
    expect(
      findingText(i18n, { severity: 'WARNING', dimension: 'STYLE', message: ' A finding. ' }),
    ).toBe('A finding.');
  });
});
