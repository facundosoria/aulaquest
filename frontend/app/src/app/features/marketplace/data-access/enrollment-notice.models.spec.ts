import { spanishI18n } from '../../../core/i18n/i18n-testing';
import { HttpErrorResponse } from '@angular/common/http';

import { describe, expect, it } from 'vitest';

import {
  ApiError,
  ProblemDetails,
  problemTypeSlug,
} from '../../../core/models/problem-details.model';

import { ENROLLMENT_NOTICE_KEYS, parseEnrollmentError } from './enrollment-notice.models';

const i18n = spanishI18n();

describe('parseEnrollmentError', () => {
  it('should return null when error is null or undefined', () => {
    expect(parseEnrollmentError(i18n, null)).toBeNull();
    expect(parseEnrollmentError(i18n, undefined)).toBeNull();
  });

  it('should return null when error is unrelated (e.g. 404 Not Found)', () => {
    const error = new HttpErrorResponse({
      status: 404,
      statusText: 'Not Found',
      error: { message: 'Item not found' },
    });
    expect(parseEnrollmentError(i18n, error)).toBeNull();
  });

  describe('Scenario 2: Student is not enrolled (403 Forbidden)', () => {
    it('should parse an HttpErrorResponse with status 403', () => {
      const error = new HttpErrorResponse({
        status: 403,
        error: {
          type: 'https://tpi.utn.frc/errors/student-not-enrolled',
          title: 'Forbidden',
          status: 403,
          detail: "El alumno con id 'usr-42' no está matriculado en el curso 'COURSE_PROG4'.",
        },
      });

      const result = parseEnrollmentError(i18n, error);
      expect(result).not.toBeNull();
      expect(result?.status).toBe('not-enrolled');
      expect(result?.title).toBe(i18n.t(ENROLLMENT_NOTICE_KEYS.NOT_ENROLLED_TITLE));
      expect(result?.message).toBe(i18n.t(ENROLLMENT_NOTICE_KEYS.NOT_ENROLLED_DESCRIPTION));
      expect(result?.detail).toBe(
        "El alumno con id 'usr-42' no está matriculado en el curso 'COURSE_PROG4'.",
      );
      expect(result?.isRetryable).toBe(false);
    });

    it('should parse a raw object with type containing student-not-enrolled', () => {
      const errorObj = {
        type: 'https://tpi.utn.frc/errors/student-not-enrolled',
        message: 'No enrollment found',
      };

      const result = parseEnrollmentError(i18n, errorObj);
      expect(result?.status).toBe('not-enrolled');
      expect(result?.title).toBe(i18n.t(ENROLLMENT_NOTICE_KEYS.NOT_ENROLLED_TITLE));
      expect(result?.isRetryable).toBe(false);
    });

    it('should parse an HttpErrorResponse with 403 even without a problem details body', () => {
      const error = new HttpErrorResponse({
        status: 403,
        statusText: 'Forbidden',
      });

      const result = parseEnrollmentError(i18n, error);
      expect(result?.status).toBe('not-enrolled');
      expect(result?.title).toBe('No estás cursando esta materia');
      expect(result?.isRetryable).toBe(false);
    });
  });

  describe('Scenario 3: Course service unavailable / timeout (503 Service Unavailable)', () => {
    it('should parse an HttpErrorResponse with status 503', () => {
      const error = new HttpErrorResponse({
        status: 503,
        error: {
          type: 'https://tpi.utn.frc/errors/course-service-unavailable',
          title: 'Service Unavailable',
          status: 503,
          detail:
            'El servicio de Cursos no se encuentra disponible. Por favor, reintente más tarde.',
        },
      });

      const result = parseEnrollmentError(i18n, error);
      expect(result).not.toBeNull();
      expect(result?.status).toBe('verification-unavailable');
      expect(result?.title).toBe(i18n.t(ENROLLMENT_NOTICE_KEYS.UNAVAILABLE_TITLE));
      expect(result?.message).toBe(i18n.t(ENROLLMENT_NOTICE_KEYS.UNAVAILABLE_DESCRIPTION));
      expect(result?.detail).toBe(
        'El servicio de Cursos no se encuentra disponible. Por favor, reintente más tarde.',
      );
      expect(result?.isRetryable).toBe(true);
    });

    it('should parse a raw object with type containing course-service-unavailable', () => {
      const errorObj = {
        type: 'urn:problem:course-service-unavailable',
        detail: 'Timeout contacting courses',
      };

      const result = parseEnrollmentError(i18n, errorObj);
      expect(result?.status).toBe('verification-unavailable');
      expect(result?.title).toBe(i18n.t(ENROLLMENT_NOTICE_KEYS.UNAVAILABLE_TITLE));
      expect(result?.isRetryable).toBe(true);
    });

    it('should parse an HttpErrorResponse with 503 status code directly', () => {
      const error = new HttpErrorResponse({
        status: 503,
        statusText: 'Service Unavailable',
      });

      const result = parseEnrollmentError(i18n, error);
      expect(result?.status).toBe('verification-unavailable');
      expect(result?.isRetryable).toBe(true);
    });
  });

  describe('ApiError thrown by authInterceptor', () => {
    function apiError(slug: string, status: number): ApiError {
      const problem: ProblemDetails = {
        type: `https://tpi.utn.frc/errors/${slug}`,
        title: 'Error',
        status,
        detail: 'detalle del backend',
        instance: '/api/market/courses/COURSE_PROG4_2026/catalog',
        requestId: 'request-1',
      };
      return new ApiError(problem, problemTypeSlug(problem));
    }

    it('maps the student-not-enrolled slug to the not-enrolled notice', () => {
      const result = parseEnrollmentError(i18n, apiError('student-not-enrolled', 403));

      expect(result?.status).toBe('not-enrolled');
      expect(result?.detail).toBe('detalle del backend');
      expect(result?.isRetryable).toBe(false);
    });

    it('maps the course-service-unavailable slug to a retryable notice', () => {
      const result = parseEnrollmentError(i18n, apiError('course-service-unavailable', 503));

      expect(result?.status).toBe('verification-unavailable');
      expect(result?.isRetryable).toBe(true);
    });

    it('ignores a role-based access-denied 403', () => {
      expect(parseEnrollmentError(i18n, apiError('access-denied', 403))).toBeNull();
    });
  });
});
