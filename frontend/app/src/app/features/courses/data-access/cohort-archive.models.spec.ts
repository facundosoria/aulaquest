import { HttpErrorResponse } from '@angular/common/http';

import { formatInstantDay } from '../../../core/format';
import { spanishI18n } from '../../../core/i18n/i18n-testing';
import { ApiError, ProblemDetails } from '../../../core/models/problem-details.model';
import {
  archiveErrorMessage as toMessage,
  endsAfter,
  toLocalIsoDate,
} from './cohort-archive.models';

const i18n = spanishI18n();
const dateFormatter = (locale = 'es-AR'): { date: (value: string) => string } => ({
  date: (value: string): string => formatInstantDay(value, locale) ?? value,
});

/** Spanish copy of the archive error, as the page shows it. */
function archiveErrorMessage(error: unknown): string {
  const message = toMessage(error, dateFormatter());
  return i18n.t(message.key, message.params);
}

/** A problem+json rejection as the interceptor hands it over: camelCased, wrapped in ApiError. */
function problem(status: number, extra: Record<string, unknown> = {}): ApiError {
  const body = {
    type: 'https://tpi.utn.frc/errors/conflict',
    title: 'Conflict',
    status,
    detail: 'backend detail',
    instance: '/api/course/course-cohorts/c-1/archive',
    requestId: 'req-1',
    ...extra,
  } as ProblemDetails;
  return new ApiError(body, null);
}

function failure(status: number, error: unknown = null): HttpErrorResponse {
  return new HttpErrorResponse({ status, error });
}

describe('cohort archive models', () => {
  const conflicts: readonly (readonly [string, string])[] = [
    ['COHORT_NOT_ACTIVE', 'Solo se puede archivar un curso que esté activo.'],
    ['PENDING_ENROLLMENTS', 'Hay solicitudes de matrícula pendientes'],
    ['MISSING_FINAL_ACADEMIC_STATUS', 'Hay alumnos sin situación académica final'],
    ['PENDING_BLOCKING_QUIZZES', 'no entregaron un cuestionario marcado como bloqueante'],
    ['OPEN_CHALLENGE_ATTEMPTS', 'intentos abiertos o sin calificar'],
    ['PENDING_LLM_EVALUATIONS', 'El evaluador todavía tiene intentos sin nota publicada'],
  ];

  for (const [code, expected] of conflicts) {
    it(`explains the ${code} rejection`, () => {
      const message = archiveErrorMessage(
        failure(409, { status: 409, code, message: 'backend detail' }),
      );

      expect(message).toContain(expected);
    });
  }

  for (const [code, expected] of conflicts) {
    it(`explains the ${code} rejection sent as problem+json`, () => {
      expect(archiveErrorMessage(problem(409, { code }))).toContain(expected);
    });
  }

  it('tells how many evaluations wait for a grade and since when', () => {
    const message = archiveErrorMessage(
      problem(409, {
        code: 'PENDING_LLM_EVALUATIONS',
        pendingCount: 3,
        oldestPendingAt: '2026-10-08T14:30:00Z',
      }),
    );

    expect(message).toContain('3 intento(s) sin nota publicada');
    expect(message).toContain('desde el 08/10/2026');
  });

  it('writes the date of the oldest pending attempt in the order of the locale', () => {
    const error = problem(409, {
      code: 'PENDING_LLM_EVALUATIONS',
      pendingCount: 3,
      oldestPendingAt: '2026-10-08T14:30:00Z',
    });
    expect(toMessage(error, dateFormatter('es-AR')).params?.['date']).toBe('08/10/2026');
    expect(toMessage(error, dateFormatter('en')).params?.['date']).toBe('10/08/2026');
  });

  it('tells how many evaluations wait for a grade when the evaluator gives no date', () => {
    const message = archiveErrorMessage(
      problem(409, { code: 'PENDING_LLM_EVALUATIONS', pendingCount: 1 }),
    );

    expect(message).toContain('1 intento(s) sin nota publicada');
    expect(message).not.toContain('desde el');
  });

  it('ignores an unreadable date or count instead of showing it', () => {
    expect(
      archiveErrorMessage(
        problem(409, { code: 'PENDING_LLM_EVALUATIONS', pendingCount: 2, oldestPendingAt: 'ayer' }),
      ),
    ).not.toContain('desde el');
    for (const pendingCount of [0, -1, 1.5, '3', null]) {
      expect(
        archiveErrorMessage(problem(409, { code: 'PENDING_LLM_EVALUATIONS', pendingCount })),
      ).toBe(
        'El evaluador todavía tiene intentos sin nota publicada. Esperá a que se califiquen antes de archivar.',
      );
    }
  });

  it('explains outages and rejected credentials of Motor or the evaluator as unavailable', () => {
    for (const status of [502, 503]) {
      expect(archiveErrorMessage(problem(status))).toContain(
        'El Motor de Desafíos o el evaluador no están disponibles',
      );
    }
  });

  it('falls back to a generic message when the request never reaches the server', () => {
    expect(
      archiveErrorMessage(new HttpErrorResponse({ status: 0, error: new ProgressEvent('error') })),
    ).toBe('No se pudo archivar el curso. Intentá nuevamente en unos minutos.');
  });

  it('falls back to a generic message for an unexpected error', () => {
    expect(archiveErrorMessage(new Error('boom'))).toBe(
      'No se pudo archivar el curso. Intentá nuevamente en unos minutos.',
    );
    expect(archiveErrorMessage(problem(409, { code: 'SOMETHING_ELSE' }))).toBe(
      'El curso todavía no cumple los requisitos para archivarse.',
    );
  });

  it('falls back to a generic message for an unknown 409 code', () => {
    expect(archiveErrorMessage(failure(409, { code: 'SOMETHING_ELSE' }))).toBe(
      'El curso todavía no cumple los requisitos para archivarse.',
    );
    expect(archiveErrorMessage(failure(409))).toBe(
      'El curso todavía no cumple los requisitos para archivarse.',
    );
  });

  it('explains permission, missing cohort and Motor outages', () => {
    expect(archiveErrorMessage(failure(403, { code: 'FORBIDDEN' }))).toBe(
      'No tenés permiso para archivar este curso.',
    );
    expect(archiveErrorMessage(failure(404))).toBe('El curso no existe o fue dado de baja.');
    expect(archiveErrorMessage(failure(503, { code: 'SERVICE_UNAVAILABLE' }))).toContain(
      'El Motor de Desafíos o el evaluador no están disponibles',
    );
    expect(archiveErrorMessage(failure(0))).toBe(
      'No se pudo archivar el curso. Intentá nuevamente en unos minutos.',
    );
  });

  it('formats dates in local time as YYYY-MM-DD', () => {
    expect(toLocalIsoDate(new Date(2026, 0, 5))).toBe('2026-01-05');
    expect(toLocalIsoDate(new Date(2026, 11, 31, 23, 59))).toBe('2026-12-31');
  });

  it('considers the course running until its end date, inclusive', () => {
    expect(endsAfter('2026-07-31', '2026-07-30')).toBe(true);
    expect(endsAfter('2026-07-31', '2026-07-31')).toBe(true);
    expect(endsAfter('2026-07-31', '2026-08-01')).toBe(false);
    expect(endsAfter(undefined, '2026-08-01')).toBe(false);
  });
});
