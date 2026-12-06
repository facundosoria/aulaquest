import { HttpErrorResponse } from '@angular/common/http';
import { describe, expect, it } from 'vitest';

import { spanishI18n } from '../../../core/i18n/i18n-testing';
import { ApiError, ProblemDetails } from '../../../core/models/problem-details.model';

import { surveyErrorMessage } from './survey-error-message';

const LOAD_FAILED =
  'No pudimos cargar la evaluación del curso. Verificá si la encuesta sigue vigente o reintentá.';
const SERVICE_DOWN =
  'El servicio no está respondiendo bien en este momento. No es algo que hayas hecho vos; probá de nuevo en unos minutos.';
const FORBIDDEN =
  'No tenés permiso para hacer esto. Si creés que es un error, consultalo con un docente o un administrador.';

/** Problem Details answer of the course service, as the auth interceptor parses it. */
function problem(status: number, extra: Partial<ProblemDetails> = {}): ProblemDetails {
  return {
    type: 'about:blank',
    title: 'Error',
    status,
    detail: 'Survey form not found for cohort c-101',
    instance: '/course/course-cohorts/c-101/survey',
    requestId: 'req-1',
    ...extra,
  };
}

describe('surveyErrorMessage', () => {
  const i18n = spanishI18n();

  it('uses the shared status text when the service sends a code with no text of its own', () => {
    const error = new ApiError(problem(500, { code: 'COURSE_UNEXPECTED_FAILURE' }), null);

    expect(surveyErrorMessage(error, i18n, 'surveys.respond.loadError')).toBe(SERVICE_DOWN);
  });

  it('uses the screen text instead of the detail when the service sends no code', () => {
    const error = new ApiError(problem(404), null);

    expect(surveyErrorMessage(error, i18n, 'surveys.respond.loadError')).toBe(LOAD_FAILED);
  });

  it('uses the agreed text of the error type when the service sends no code', () => {
    const error = new ApiError(problem(503), 'service-unavailable');

    expect(surveyErrorMessage(error, i18n, 'surveys.respond.loadError')).toBe(
      'El servicio no está disponible en este momento. Probá de nuevo en unos minutos.',
    );
  });

  it('never shows the detail of a rejected request', () => {
    const error = new ApiError(
      problem(400, { detail: 'answers[0].question_id must not be null' }),
      'validation',
    );

    expect(surveyErrorMessage(error, i18n, 'surveys.respond.loadError')).not.toContain(
      'question_id',
    );
  });

  it('uses the shared status text when the answer is not Problem Details', () => {
    const error = new HttpErrorResponse({ status: 403, statusText: 'Forbidden' });

    expect(surveyErrorMessage(error, i18n, 'surveys.respond.loadError')).toBe(FORBIDDEN);
  });

  it('says the connection dropped, like every course screen, when there was no answer', () => {
    const error = new HttpErrorResponse({
      status: 0,
      statusText: 'Unknown Error',
      url: '/api/course/course-cohorts/c-101/survey',
    });

    expect(surveyErrorMessage(error, i18n, 'surveys.respond.loadError')).toBe(
      i18n.t('errors.connection'),
    );
  });

  it('uses the screen text instead of the message of an unexpected error', () => {
    const error = new Error('Http failure response for /api/course/course-cohorts/c-101/survey: 0');

    expect(surveyErrorMessage(error, i18n, 'surveys.respond.loadError')).toBe(LOAD_FAILED);
  });
});
