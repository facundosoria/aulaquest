import { HttpErrorResponse } from '@angular/common/http';

import { spanishI18n } from '../i18n/i18n-testing';
import { SKIP_ERROR_TOAST, skipErrorToast } from './http-context-tokens';
import { ApiError, ProblemDetails, problemSlug } from '../models/problem-details.model';
import {
  errorCode,
  errorCodeMessage,
  errorReason,
  errorReasonMessage,
  errorStatus,
  userErrorMessage,
} from './user-error-message';

/** The error the interceptor hands over for a problem, with the slug it derives from the type. */
function interceptedProblem(problem: ProblemDetails): ApiError {
  return new ApiError(problem, problemSlug(problem));
}

const FORBIDDEN: ProblemDetails = {
  type: 'https://tpi.utn.frc/errors/access-denied',
  title: 'Forbidden',
  status: 403,
  detail: 'User 7aa28d82 lacks the TEACHER role',
  instance: '/api/course/7aa28d82',
  requestId: 'request-1',
  code: 'FORBIDDEN',
};

const UNTYPED: ProblemDetails = {
  type: 'about:blank',
  title: 'Internal Server Error',
  status: 500,
  detail: 'NullPointerException at CourseService.java:42',
  instance: '/api/course',
  requestId: 'request-2',
};

describe('userErrorMessage', () => {
  const i18n = spanishI18n();
  it('preserves the specific credit budget conflict instead of a generic load error', () => {
    const error = new HttpErrorResponse({
      status: 409,
      error: { code: 'budget_exceeded', detail: 'PRIVATE' },
    });
    expect(userErrorMessage(error, i18n)).toBe(i18n.t('errors.byCode.budget_exceeded'));
    expect(userErrorMessage(error, i18n)).not.toContain('PRIVATE');
  });
  it('uses the central status text when the screen supplies no fallback', () => {
    for (const status of [403, 409, 422, 503]) {
      const error = new HttpErrorResponse({ status, error: { detail: 'PRIVATE' } });
      expect(userErrorMessage(error, i18n)).toBe(
        i18n.t(`errors.byStatus.${status >= 500 ? '5xx' : status}`),
      );
      expect(userErrorMessage(error, i18n)).not.toContain('PRIVATE');
    }
  });

  it('translates the backend code with its params, never the backend detail', () => {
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
    const error = interceptedProblem({
      type: 'about:blank',
      title: 'Bad Request',
      status: 400,
      detail: 'SECTION_COMPLETED dependencies cannot form a cycle',
      instance: '/api/sections/7aa28d82/restrictions',
      requestId: 'request-3',
      code: 'COURSE_SECTION_RESTRICTION_CYCLE',
      params: {},
    });

    expect(userErrorMessage(error, i18n, 'fallback')).toContain('se formaría un ciclo');
  });

  it('shows the agreed text of a known error type', () => {
    const message = userErrorMessage(interceptedProblem(FORBIDDEN), i18n, 'fallback');

    expect(message).toBe('No tenés permisos para realizar esta acción.');
    expect(message).not.toContain('7aa28d82');
  });

  it('shows the agreed text of a known error type even when arriving as an HttpErrorResponse problem+json', () => {
    const rawProblem = new HttpErrorResponse({
      status: 403,
      error: FORBIDDEN,
    });
    const message = userErrorMessage(rawProblem, i18n, 'fallback');

    expect(message).toBe('No tenés permisos para realizar esta acción.');
    expect(message).not.toContain('7aa28d82');
  });

  it('falls back to the screen text without a code or an agreed type', () => {
    expect(userErrorMessage(interceptedProblem(UNTYPED), i18n, 'fallback')).toBe('fallback');
  });

  it('falls back for an unknown code, a network failure or a plain error', () => {
    const unknown = new HttpErrorResponse({
      status: 400,
      error: { status: 400, code: 'VALIDATION_ERROR', detail: 'id 7aa28d82 is invalid' },
    });

    expect(userErrorMessage(unknown, i18n, 'fallback')).toBe('fallback');
    expect(userErrorMessage(new HttpErrorResponse({ status: 0 }), i18n, 'fallback')).toBe(
      'fallback',
    );
    expect(userErrorMessage(new Error('GET /api/x/7aa28d82 failed'), i18n, 'fallback')).toBe(
      'fallback',
    );
  });
});

describe('error readers', () => {
  const i18n = spanishI18n();

  it('read the status and code of a problem or a raw response', () => {
    const raw = new HttpErrorResponse({ status: 409, error: { code: 'CONFLICT' } });

    expect(errorStatus(interceptedProblem(FORBIDDEN))).toBe(403);
    expect(errorCode(interceptedProblem(FORBIDDEN))).toBe('FORBIDDEN');
    expect(errorStatus(raw)).toBe(409);
    expect(errorCode(raw)).toBe('CONFLICT');
    expect(errorStatus(new Error('network'))).toBe(0);
    expect(errorCode(interceptedProblem(UNTYPED))).toBeNull();
  });

  it('reads BYOK code and reason separately and only maps known pairs', () => {
    const error = new HttpErrorResponse({
      status: 424,
      error: { code: 'LLM_STUDENT_KEY', reason: 'STUDENT_KEY_CHANGED' },
    });
    expect(errorCode(error)).toBe('LLM_STUDENT_KEY');
    expect(errorReason(error)).toBe('STUDENT_KEY_CHANGED');
    expect(errorReasonMessage(error, i18n)).toBe(i18n.t('errors.byReason.STUDENT_KEY_CHANGED'));
    expect(userErrorMessage(error, i18n)).toBe(i18n.t('errors.byReason.STUDENT_KEY_CHANGED'));
    expect(
      errorReasonMessage(
        new HttpErrorResponse({ error: { code: 'OTHER', reason: 'STUDENT_KEY_CHANGED' } }),
        i18n,
      ),
    ).toBeNull();
  });

  it('give the code text only when the dictionary has one', () => {
    expect(errorCodeMessage(interceptedProblem(FORBIDDEN), i18n)).toBeNull();
    expect(
      errorCodeMessage(
        new HttpErrorResponse({
          status: 400,
          error: { code: 'COURSE_SECTION_NESTING_NOT_ALLOWED', params: { max: 3 } },
        }),
        i18n,
      ),
    ).toBe('Las subsecciones se pueden anidar hasta 3 niveles.');
  });
});

describe('skipErrorToast', () => {
  it('marks the request so the interceptor skips the global toast', () => {
    expect(skipErrorToast().get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('builds a new context per request', () => {
    expect(skipErrorToast()).not.toBe(skipErrorToast());
  });
});
