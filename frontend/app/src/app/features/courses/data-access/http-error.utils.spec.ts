import { HttpErrorResponse } from '@angular/common/http';

import { spanishI18n } from '../../../core/i18n/i18n-testing';
import { ApiError } from '../../../core/models/problem-details.model';
import { nameConflict } from './http-error.testing';
import {
  courseErrorMessage,
  errorDetail,
  errorStatus,
  invalidFieldsOf,
  nameConflictOf,
  userErrorMessage,
} from './http-error.utils';

describe('http error utils', () => {
  it('reads the taken name from the type slug of the problem', () => {
    expect(nameConflictOf(nameConflict('course-base-name-taken'))).toBe('COURSE_BASE_NAME_TAKEN');
    expect(nameConflictOf(nameConflict('course-base-short-name-taken'))).toBe(
      'COURSE_BASE_SHORT_NAME_TAKEN',
    );
    expect(nameConflictOf(nameConflict('course-cohort-name-taken'))).toBe(
      'COURSE_COHORT_NAME_TAKEN',
    );
  });

  it('reads the taken name from code when there is no specific type', () => {
    const error = new HttpErrorResponse({
      status: 409,
      error: { status: 409, code: 'COURSE_COHORT_NAME_TAKEN', message: 'Whatever' },
    });

    expect(nameConflictOf(error)).toBe('COURSE_COHORT_NAME_TAKEN');
  });

  it('ignores the wording of the detail', () => {
    const error = new HttpErrorResponse({
      status: 409,
      error: { message: 'An active Course Base with this name already exists in the institution' },
    });

    expect(nameConflictOf(error)).toBeNull();
    expect(nameConflictOf(nameConflict('conflict'))).toBeNull();
  });

  it('reads status and detail from a problem or a raw response', () => {
    const problem = nameConflict('course-cohort-name-taken');
    const raw = new HttpErrorResponse({ status: 400, error: { message: 'Bad dates' } });

    expect(errorStatus(problem)).toBe(409);
    expect(errorDetail(problem, 'fallback')).toBe('Any wording the backend chooses');
    expect(errorStatus(raw)).toBe(400);
    expect(errorDetail(raw, 'fallback')).toBe('Bad dates');
    expect(errorDetail(new Error('network'), 'fallback')).toBe('fallback');
  });

  describe('userErrorMessage', () => {
    const i18n = spanishI18n();

    it('translates the course code with its params, never the backend detail', () => {
      const error = new HttpErrorResponse({
        status: 400,
        error: {
          status: 400,
          code: 'COURSE_SECTION_NESTING_NOT_ALLOWED',
          params: { max: 5 },
          detail: 'Subsections can only be nested up to 5 levels',
        },
      });

      expect(userErrorMessage(error, i18n, 'fallback')).toBe(
        'Las subsecciones se pueden anidar hasta 5 niveles.',
      );
    });

    it('reads the code of a problem turned into an ApiError', () => {
      const error = new ApiError(
        {
          type: 'about:blank',
          title: 'Bad Request',
          status: 400,
          detail: 'SECTION_COMPLETED dependencies cannot form a cycle',
          instance: '/api/sections/7aa28d82-c436-48e1-8181-c530ec214f89/restrictions',
          requestId: '',
          code: 'COURSE_SECTION_RESTRICTION_CYCLE',
          params: {},
        },
        null,
      );

      expect(userErrorMessage(error, i18n, 'fallback')).toContain('se formaría un ciclo');
    });

    it('falls back for an unknown code or a plain error', () => {
      const unknown = new HttpErrorResponse({
        status: 400,
        error: { status: 400, code: 'VALIDATION_ERROR', detail: 'id 7aa28d82 is invalid' },
      });

      expect(userErrorMessage(unknown, i18n, 'fallback')).toBe('fallback');
      expect(userErrorMessage(new Error('GET /api/x/7aa28d82 failed'), i18n, 'fallback')).toBe(
        'fallback',
      );
    });
  });

  describe('courseErrorMessage', () => {
    const keys = {
      t: (key: string) => key,
      has: (key: string) => key === 'errors.byCode.KNOWN' || key.startsWith('errors.byStatus.'),
    } as unknown as Parameters<typeof courseErrorMessage>[1];
    const texts = { fallbackKey: 'screen.fallback', byStatus: { 403: 'screen.forbidden' } };
    const problem = (status: number, extra: Record<string, unknown> = {}): ApiError =>
      new ApiError(
        {
          type: 'about:blank',
          title: 'Error',
          status,
          detail: 'Internal wording',
          instance: '/api/course',
          requestId: 'r-1',
          ...extra,
        },
        null,
      );

    it('prefers the text of the backend code over the status of the screen', () => {
      expect(courseErrorMessage(problem(403, { code: 'KNOWN' }), keys, texts)).toBe(
        'errors.byCode.KNOWN',
      );
    });

    it('says the connection dropped before reading any status', () => {
      expect(courseErrorMessage(new HttpErrorResponse({ status: 0 }), keys, texts)).toBe(
        'errors.connection',
      );
    });

    it('uses the screen text of the status for an ApiError and a raw response alike', () => {
      expect(courseErrorMessage(problem(403), keys, texts)).toBe('screen.forbidden');
      expect(
        courseErrorMessage(new HttpErrorResponse({ status: 403, error: 'Forbidden' }), keys, texts),
      ).toBe('screen.forbidden');
    });

    it('keeps the screen fallback when the problem has neither code nor agreed type', () => {
      expect(courseErrorMessage(problem(500), keys, texts)).toBe('screen.fallback');
    });

    it('gives the shared status text to an answer that is not Problem Details', () => {
      expect(
        courseErrorMessage(new HttpErrorResponse({ status: 502, error: '<html>' }), keys, texts),
      ).toBe('errors.byStatus.5xx');
    });

    it('falls back to the screen text for anything else', () => {
      expect(courseErrorMessage(new Error('boom'), keys, texts)).toBe('screen.fallback');
    });
  });

  describe('invalidFieldsOf', () => {
    it('camelCases the field names of an ApiError and a raw body', () => {
      const api = new ApiError(
        {
          type: 'about:blank',
          title: 'Bad Request',
          status: 400,
          detail: '',
          instance: '',
          requestId: '',
          errors: [
            { field: 'student_ids', code: 'INVALID', params: {} },
            { field: 'reason', code: 'INVALID', params: {} },
          ],
        },
        null,
      );
      const raw = new HttpErrorResponse({
        status: 400,
        error: { errors: [{ field: 'credit_amount' }, { other: 1 }] },
      });

      expect([...invalidFieldsOf(api)]).toEqual(['studentIds', 'reason']);
      expect([...invalidFieldsOf(raw)]).toEqual(['creditAmount']);
      expect(invalidFieldsOf(new Error('boom')).size).toBe(0);
    });
  });
});
