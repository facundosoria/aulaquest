import { HttpErrorResponse } from '@angular/common/http';

import { englishI18n, spanishI18n } from '../../../core/i18n/i18n-testing';
import { SKIP_CASE_CONVERSION } from '../../../core/interceptors/case-converter.interceptor';
import { ApiError, ProblemDetails } from '../../../core/models/problem-details.model';

import {
  GOLDEN_SET_API_BASE,
  describeCalibrationError,
  flattenFreeObject,
  isMissingProfile,
  keepWireCase,
} from './calibration-facade';

describe('GOLDEN_SET_API_BASE', () => {
  it('is the institutional calibration of llm-service, through the Gateway', () => {
    expect(GOLDEN_SET_API_BASE).toBe('/llm/admin/institutional-calibration');
  });
});

describe('isMissingProfile', () => {
  it('is true only for the 409 llm-service answers while there is no profile', () => {
    expect(isMissingProfile(new HttpErrorResponse({ status: 409 }))).toBe(true);
    expect(isMissingProfile(new HttpErrorResponse({ status: 500 }))).toBe(false);
    expect(isMissingProfile(new Error('boom'))).toBe(false);
  });

  it('also reads the problem the auth interceptor turns the 409 into', () => {
    const notConfigured = new ApiError(
      {
        type: 'about:blank',
        status: 409,
        code: 'LLM_INSTITUTIONAL_PROFILE_NOT_CONFIGURED',
      } as ProblemDetails,
      null,
    );
    expect(isMissingProfile(notConfigured)).toBe(true);
    expect(
      isMissingProfile(new ApiError({ type: 'about:blank', status: 500 } as ProblemDetails, null)),
    ).toBe(false);
  });

  it('recognizes a 409 after the interceptor wraps it as ApiError', () => {
    const problem: ProblemDetails = {
      type: 'https://api.example/errors/profile-not-configured',
      title: 'Conflict',
      status: 409,
      detail: 'internal profile diagnostics',
      instance: '/llm/admin/institutional-calibration/profile',
      requestId: 'req-409',
    };

    expect(isMissingProfile(new ApiError(problem, null))).toBe(true);
    expect(isMissingProfile(new ApiError({ ...problem, status: 500 }, null))).toBe(false);
  });
});

describe('keepWireCase', () => {
  it('asks the case converter to leave the answer as T07 sent it', () => {
    expect(keepWireCase().get(SKIP_CASE_CONVERSION)).toBe(true);
  });
});

describe('flattenFreeObject', () => {
  it('returns no fields for an answer that is not an object', () => {
    expect(flattenFreeObject(undefined)).toEqual([]);
    expect(flattenFreeObject(null)).toEqual([]);
    expect(flattenFreeObject('profile')).toEqual([]);
    expect(flattenFreeObject(['a', 'b'])).toEqual([]);
  });

  it('returns no fields for an empty object', () => {
    expect(flattenFreeObject({})).toEqual([]);
  });

  it('turns every scalar field into a field, as text, in the order T07 sends them', () => {
    expect(flattenFreeObject({ goldenSetVersionId: 'g-1', cases: 12, active: true })).toEqual([
      { key: 'goldenSetVersionId', value: 'g-1' },
      { key: 'cases', value: '12' },
      { key: 'active', value: 'true' },
    ]);
  });

  it('shows a dash for a field that T07 sends empty', () => {
    expect(flattenFreeObject({ rubricVersionId: null })).toEqual([
      { key: 'rubricVersionId', value: '—' },
    ]);
  });

  it('flattens a nested object with a dotted key, so no field is hidden', () => {
    expect(flattenFreeObject({ extra: { kept: true, deep: { count: 3 } } })).toEqual([
      { key: 'extra.kept', value: 'true' },
      { key: 'extra.deep.count', value: '3' },
    ]);
  });

  it('joins a list of scalars and writes any other list as JSON', () => {
    expect(flattenFreeObject({ tags: ['a', 'b'], cases: [{ id: 1 }] })).toEqual([
      { key: 'tags', value: 'a, b' },
      { key: 'cases', value: '[{"id":1}]' },
    ]);
  });

  it('shows a dash for an empty list and for an object with no fields', () => {
    expect(flattenFreeObject({ tags: [], extra: {} })).toEqual([
      { key: 'tags', value: '—' },
      { key: 'extra', value: '—' },
    ]);
  });
});

describe('describeCalibrationError', () => {
  const i18n = spanishI18n();

  function http(status: number, body?: unknown): HttpErrorResponse {
    return new HttpErrorResponse({ status, error: body });
  }

  it('uses a localized load fallback for profile, list and detail read failures', () => {
    const expectedSpanish = i18n.t('admin.calibration.errors.loadFailed');
    const expectedEnglish = englishI18n().t('admin.calibration.errors.loadFailed');

    expect(
      describeCalibrationError(http(500, { detail: 'SQL secret' }), i18n, 'load').message,
    ).toBe(expectedSpanish);
    expect(describeCalibrationError(new Error('database secret'), i18n, 'load').message).toBe(
      expectedSpanish,
    );
    expect(
      describeCalibrationError(http(500, { message: 'worker internals' }), englishI18n(), 'load')
        .message,
    ).toBe(expectedEnglish);
    expect(describeCalibrationError('unexpected internal value', i18n, 'load').message).toBe(
      expectedSpanish,
    );
    const runId = '3fa85f64-5717-4562-b3fc-2c963f66afa6';
    const conflict = describeCalibrationError(
      http(409, { detail: `Run ${runId} failed` }),
      i18n,
      'load',
    );

    expect(conflict.message).toBe(expectedSpanish);
    expect(conflict.message).not.toContain(runId);
  });

  it('says the calibration is unavailable on a 503, as an expected state, for any operation', () => {
    for (const context of ['load', 'start', 'save'] as const) {
      const notice = describeCalibrationError(
        http(503, { detail: 'provider policy secret' }),
        i18n,
        context,
      );

      expect(notice).toEqual({
        message: i18n.t('admin.calibration.errors.unavailable'),
        expected: true,
      });
      expect(notice.message).not.toContain('provider policy secret');
    }
  });

  it('says there is no connection when the request got no answer, for any operation', () => {
    for (const context of ['load', 'start', 'save'] as const) {
      const notice = describeCalibrationError(
        http(0, { message: 'network internals' }),
        i18n,
        context,
      );

      expect(notice).toEqual({
        message: i18n.t('admin.calibration.errors.noConnection'),
        expected: false,
      });
    }
    expect(describeCalibrationError(http(0), englishI18n(), 'start').message).toBe(
      englishI18n().t('admin.calibration.errors.noConnection'),
    );
  });

  it('preserves the expected unavailable state when the interceptor wraps a ProblemDetails 503', () => {
    const problem: ProblemDetails = {
      type: 'https://api.example/errors/provider-unavailable',
      title: 'Service unavailable',
      status: 503,
      detail: 'SECRET: evaluator and budget diagnostics',
      instance: '/llm/admin/institutional-calibration/runs',
      requestId: 'req-1',
    };

    const notice = describeCalibrationError(new ApiError(problem, null), i18n, 'start');

    expect(notice).toEqual({
      message: i18n.t('admin.calibration.errors.unavailable'),
      expected: true,
    });
    expect(notice.message).not.toContain('SECRET');
  });

  it('does not expose backend details, status text, or JavaScript exception text', () => {
    const messages = [
      describeCalibrationError(http(500, { detail: 'database password' }), i18n, 'load').message,
      describeCalibrationError(http(500), i18n, 'start').message,
      describeCalibrationError(new TypeError('internal token'), i18n, 'start').message,
    ];

    expect(messages).toEqual([
      i18n.t('admin.calibration.errors.loadFailed'),
      i18n.t('admin.calibration.runs.startFailed'),
      i18n.t('admin.calibration.runs.startFailed'),
    ]);
    expect(messages.join(' ')).not.toContain('database password');
    expect(messages.join(' ')).not.toContain('internal token');
    expect(messages.join(' ')).not.toContain('(500)');
  });

  it('ERR-064: does not leak client javascript error.message to the user', () => {
    const jsErrors = [
      new TypeError('Cannot read properties of undefined (reading "id")'),
      new RangeError('Maximum call stack size exceeded'),
      new Error('Uncaught runtime exception'),
    ];

    for (const jsError of jsErrors) {
      const loadNotice = describeCalibrationError(jsError, i18n, 'load');
      const startNotice = describeCalibrationError(jsError, i18n, 'start');

      expect(loadNotice).toEqual({
        message: i18n.t('admin.calibration.errors.loadFailed'),
        expected: false,
      });
      expect(startNotice).toEqual({
        message: i18n.t('admin.calibration.runs.startFailed'),
        expected: false,
      });
      expect(loadNotice.message).not.toContain(jsError.message);
      expect(startNotice.message).not.toContain(jsError.message);
    }
  });

  it('ERR-065: does not expose raw backend detail or numeric HTTP status codes', () => {
    const rawDetails = [
      'Connection refused: database host 10.0.0.1:5432',
      'Table "golden_set" does not exist in schema "public"',
      'Syntax error at line 42',
    ];

    for (const detail of rawDetails) {
      const httpError = http(500, { detail, message: 'Internal Server Error' });
      const loadNotice = describeCalibrationError(httpError, i18n, 'load');
      const startNotice = describeCalibrationError(httpError, i18n, 'start');

      expect(loadNotice.message).toBe(i18n.t('admin.calibration.errors.loadFailed'));
      expect(startNotice.message).toBe(i18n.t('admin.calibration.runs.startFailed'));
      expect(loadNotice.message).not.toContain('(500)');
      expect(loadNotice.message).not.toContain('500');
      expect(loadNotice.message).not.toContain(detail);
      expect(startNotice.message).not.toContain('(500)');
      expect(startNotice.message).not.toContain('500');
      expect(startNotice.message).not.toContain(detail);

      const apiError = new ApiError(
        {
          type: 'https://api.example/errors/internal',
          title: 'Internal Server Error',
          status: 500,
          detail,
          instance: '/llm/admin/institutional-calibration/runs',
          requestId: 'req-err-065',
        },
        null,
      );
      const apiNotice = describeCalibrationError(apiError, i18n, 'load');
      expect(apiNotice.message).toBe(i18n.t('admin.calibration.errors.loadFailed'));
      expect(apiNotice.message).not.toContain('(500)');
      expect(apiNotice.message).not.toContain('500');
      expect(apiNotice.message).not.toContain(detail);
    }
  });
});
