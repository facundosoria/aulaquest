import { HttpErrorResponse, HttpHeaders } from '@angular/common/http';
import { describe, expect, it } from 'vitest';

import { spanishI18n } from '../../../../../core/i18n/i18n-testing';
import { ApiError, ProblemDetails } from '../../../../../core/models/problem-details.model';
import { isErrorApi, toErrorApi } from './error-api.adapter';
import { ErrorApi } from './error-api.model';

const testBadRequest: ErrorApi = {
  timestamp: '2026-09-22T00:00:00Z',
  status: 400,
  error: 'Bad Request',
  message: 'Invalid parameter value',
};

const testInternalError: ErrorApi = {
  timestamp: '2026-09-22T00:00:00Z',
  status: 500,
  error: 'Internal Server Error',
  message: 'Unexpected server failure',
};

/** What the screens show for each kind of failure, from the real Spanish dictionary. */
const SERVER = {
  error: 'No se pudo completar la operación',
  message:
    'Ocurrió un problema en el servidor y no se guardó ningún cambio. Intentá de nuevo en unos minutos; si sigue pasando, avisá al equipo de Backoffice.',
};
const UNAVAILABLE = {
  error: 'El servicio no está disponible',
  message: 'El servidor no responde en este momento. Intentá de nuevo en unos minutos.',
};
const INVALID = {
  error: 'Revisá los datos',
  message: 'Hay datos que no son válidos. Revisalos e intentá de nuevo.',
};
const UNEXPECTED = {
  error: 'No se pudo completar la operación',
  message: 'Ocurrió un error inesperado. Recargá la página e intentá de nuevo.',
};

describe('ErrorApi Adapter', () => {
  const i18n = spanishI18n();

  describe('isErrorApi', () => {
    it('returns true for a valid ErrorApi object', () => {
      expect(isErrorApi(testBadRequest)).toBe(true);
    });

    it('returns false for null or undefined', () => {
      expect(isErrorApi(null)).toBe(false);
      expect(isErrorApi(undefined)).toBe(false);
    });

    it('returns false for primitives', () => {
      expect(isErrorApi('error string')).toBe(false);
      expect(isErrorApi(500)).toBe(false);
      expect(isErrorApi(true)).toBe(false);
    });

    it('returns false when required fields are missing or have wrong types', () => {
      expect(isErrorApi({ timestamp: '2026-09-22', status: 400, error: 'Bad' })).toBe(false);
      expect(
        isErrorApi({ timestamp: '2026-09-22', status: '400', error: 'Bad', message: 'Msg' }),
      ).toBe(false);
      expect(
        isErrorApi({ timestamp: '2026-09-22', status: NaN, error: 'Bad', message: 'Msg' }),
      ).toBe(false);
      expect(isErrorApi({ timestamp: 123456, status: 400, error: 'Bad', message: 'Msg' })).toBe(
        false,
      );
    });
  });

  describe('toErrorApi', () => {
    it('rewords an ErrorApi body by its status and keeps its moment', () => {
      const result = toErrorApi(testBadRequest, i18n);

      expect(result).toEqual({ timestamp: testBadRequest.timestamp, status: 400, ...INVALID });
    });

    it('never passes on the message of an ErrorApi payload', () => {
      const httpError = new HttpErrorResponse({
        error: testInternalError,
        status: 500,
        statusText: 'Internal Server Error',
        url: '/api/backoffice/metrics',
      });

      const result = toErrorApi(httpError, i18n);

      expect(result).toEqual({ timestamp: testInternalError.timestamp, status: 500, ...SERVER });
    });

    it('adapts a status 0 network error into a message about the connection', () => {
      const networkError = new HttpErrorResponse({
        error: { type: 'error' },
        status: 0,
        statusText: 'Unknown Error',
        url: '/api/backoffice/parameters',
      });

      const result = toErrorApi(networkError, i18n);

      expect(result.status).toBe(0);
      expect(result.error).toBe('Sin conexión con el servidor');
      expect(result.message).toBe(
        'No pudimos conectarnos con el servidor. Revisá tu conexión a internet e intentá de nuevo.',
      );
      expect(result.timestamp).toBeDefined();
    });

    it('never shows an HTML error page, its status phrase nor its code (ERR-081, ERR-084)', () => {
      const htmlBody = `<!DOCTYPE html><html><body><h1>502 Bad Gateway</h1></body></html>`;
      const httpError = new HttpErrorResponse({
        error: htmlBody,
        status: 502,
        statusText: 'Bad Gateway',
        headers: new HttpHeaders({ 'Content-Type': 'text/html; charset=utf-8' }),
        url: '/api/backoffice/settings',
      });

      const result = toErrorApi(httpError, i18n);

      expect(result).toEqual(expect.objectContaining({ status: 502, ...UNAVAILABLE }));
      expect(`${result.error} ${result.message}`).not.toMatch(/502|Bad Gateway|HTML|<h1>/);
    });

    it('never shows a plain text body written by the server (ERR-081)', () => {
      const httpError = new HttpErrorResponse({
        error: 'Field <model_version> has an invalid format',
        status: 400,
        statusText: 'Bad Request',
        headers: new HttpHeaders({ 'Content-Type': 'text/plain' }),
      });

      const result = toErrorApi(httpError, i18n);

      expect(result).toEqual(expect.objectContaining({ status: 400, ...INVALID }));
    });

    it('never shows the code or the message of a generic object body (ERR-082, ERR-083)', () => {
      const httpError = new HttpErrorResponse({
        error: {
          code: 'RESOURCE_LOCKED',
          message: 'Resource is currently locked by another admin',
        },
        status: 423,
        statusText: 'Locked',
      });

      const result = toErrorApi(httpError, i18n);

      expect(result).toEqual(expect.objectContaining({ status: 423, ...UNEXPECTED }));
    });

    it('tells a known Backoffice code with its own text', () => {
      const httpError = new HttpErrorResponse({
        error: { code: 'BACKOFFICE_REPORT_PERIOD_TOO_LONG', params: { max: 180 }, message: 'x' },
        status: 400,
        statusText: 'Bad Request',
      });

      expect(toErrorApi(httpError, i18n).message).toBe(
        'El período del reporte es demasiado largo. Elegí un rango de fechas más corto.',
      );
    });

    it('never shows the message of an exception in the page', () => {
      const result = toErrorApi(new TypeError('Cannot read properties of undefined'), i18n);

      expect(result).toEqual(expect.objectContaining({ status: 500, ...UNEXPECTED }));
    });

    it('never shows a string handed to it', () => {
      expect(toErrorApi('Operation timed out', i18n)).toEqual(
        expect.objectContaining({ status: 500, ...UNEXPECTED }),
      );
      expect(toErrorApi('<html><head><title>Error</title></head></html>', i18n)).toEqual(
        expect.objectContaining({ status: 500, ...UNEXPECTED }),
      );
    });

    it('never leaks the request URL when a 2xx response fails to parse', () => {
      const parseError = new HttpErrorResponse({
        error: { error: new SyntaxError('Unexpected token < in JSON'), text: 'not-json' },
        status: 200,
        statusText: 'OK',
        url: 'http://localhost:8012/api/backoffice/parameters',
      });
      // Angular sets error.message to "Http failure during parsing for http://localhost:8012/..."

      const result = toErrorApi(parseError, i18n);

      expect(result.message).not.toContain('http://localhost');
      expect(result).toEqual(expect.objectContaining(UNEXPECTED));
    });

    it('never leaks the request URL nor the status phrase of an empty 500', () => {
      const httpError = new HttpErrorResponse({
        error: null,
        status: 500,
        statusText: 'Internal Server Error',
        url: 'http://localhost:8012/api/backoffice/secret-parameters',
      });

      const result = toErrorApi(httpError, i18n);

      expect(result).toEqual(expect.objectContaining({ status: 500, ...SERVER }));
      expect(JSON.stringify(result)).not.toMatch(/localhost|Internal Server Error/);
    });

    it('handles unexpected unknown types as fallback', () => {
      expect(toErrorApi({ random: 12345 }, i18n)).toEqual(
        expect.objectContaining({ status: 500, ...UNEXPECTED }),
      );
    });

    it('never shows the title nor the detail of an ApiError (ERR-085)', () => {
      const problem: ProblemDetails = {
        type: 'https://api.example.com/errors/service-unavailable',
        title: 'Service Unavailable',
        status: 503,
        detail: 'The administration service is temporarily unavailable. Please retry shortly.',
        instance: '/api/backoffice/parameters',
        requestId: 'req-503-abc',
        retryAfterSeconds: 30,
        timestamp: '2026-10-23T10:00:00Z',
      };

      const result = toErrorApi(new ApiError(problem, 'service-unavailable'), i18n);

      expect(result).toEqual({ timestamp: '2026-10-23T10:00:00Z', status: 503, ...UNAVAILABLE });
    });

    it('tells a 403 ApiError as missing permission, in the user words', () => {
      const problem: ProblemDetails = {
        type: 'about:blank',
        title: 'Forbidden',
        status: 403,
        detail: 'Access Denied',
        instance: '/api/backoffice/parameters/PAR-01',
        requestId: '',
        code: 'FORBIDDEN',
        params: {},
      };

      const result = toErrorApi(new ApiError(problem, 'access-denied'), i18n);

      expect(result.status).toBe(403);
      expect(result.error).toBe('No tenés permisos');
      expect(result.message).not.toContain('Access Denied');
    });

    it('stamps the moment of the failure when the answer does not say it', () => {
      const before = Date.now();

      const result = toErrorApi(new HttpErrorResponse({ status: 500 }), i18n);

      expect(Date.parse(result.timestamp)).toBeGreaterThanOrEqual(before);
    });
  });
});
