import { describe, expect, it } from 'vitest';

import { HttpErrorResponse, HttpHeaders } from '@angular/common/http';

import { spanishI18n } from '../../../../core/i18n/i18n-testing';
import { ApiError, ProblemDetails } from '../../../../core/models/problem-details.model';

import {
  compositionFailureKey,
  WriteHttpError,
  WriteHttpErrorDetails,
  WriteHttpResponseError,
  describeWriteHttpError,
  describeWriteHttpResponseError,
  languageFailureKey,
  toWriteHttpError,
  writeHttpFailure,
} from './write-http-error';

/**
 * Unit tests of the shared mapping between a failed write request and the feature's HTTP errors:
 * problem details (via `ApiError` or a raw `HttpErrorResponse`) and the user-facing messages.
 */
const problem = (overrides: Partial<ProblemDetails> = {}): ProblemDetails => ({
  type: 'https://tpi.utn.frc/errors/rate-limited',
  title: 'Too Many Requests',
  status: 429,
  detail: 'Too many pairing codes',
  instance: '/assessment/attempts/1/pairing-codes',
  requestId: 'req-1',
  ...overrides,
});

const details = (overrides: Partial<WriteHttpErrorDetails> = {}): WriteHttpErrorDetails => ({
  type: undefined,
  title: undefined,
  detail: undefined,
  retryAfter: undefined,
  ...overrides,
});

const errorFrom = (
  status: number,
  message: string,
  problemDetails?: WriteHttpErrorDetails,
): WriteHttpError => new WriteHttpError(status, message, problemDetails);

describe('writeHttpFailure', () => {
  it('reads the status and the problem details of an ApiError', () => {
    const failure = writeHttpFailure(new ApiError(problem(), 'too-many-attempts'));

    expect(failure).toEqual({
      status: 429,
      details: {
        type: 'https://tpi.utn.frc/errors/rate-limited',
        title: 'Too Many Requests',
        detail: 'Too many pairing codes',
        retryAfter: undefined,
      },
    });
  });

  it('turns retryAfterSeconds into the string the message expects', () => {
    const failure = writeHttpFailure(new ApiError(problem({ retryAfterSeconds: 120 }), null));

    expect(failure?.details.retryAfter).toBe('120');
  });

  it('reads type, title, detail and Retry-After from an HttpErrorResponse record body', () => {
    const failure = writeHttpFailure(
      new HttpErrorResponse({
        status: 403,
        error: {
          type: 'https://tpi.utn.frc/errors/access-denied',
          title: 'Forbidden',
          detail: 'No access',
        },
        headers: new HttpHeaders({ 'Retry-After': '30' }),
      }),
    );

    expect(failure).toEqual({
      status: 403,
      details: {
        type: 'https://tpi.utn.frc/errors/access-denied',
        title: 'Forbidden',
        detail: 'No access',
        retryAfter: '30',
      },
    });
  });

  it('upgrades a plain string body to a trimmed detail', () => {
    const failure = writeHttpFailure(
      new HttpErrorResponse({ status: 502, error: '  Bad Gateway  ' }),
    );

    expect(failure).toEqual({
      status: 502,
      details: { type: undefined, title: undefined, detail: 'Bad Gateway', retryAfter: undefined },
    });
  });

  it('reports no detail for a blank string body', () => {
    const failure = writeHttpFailure(new HttpErrorResponse({ status: 502, error: '   ' }));

    expect(failure?.details.detail).toBeUndefined();
  });

  it('returns undefined for a non-HTTP rejection', () => {
    expect(writeHttpFailure(new Error('boom'))).toBeUndefined();
  });

  it('reads missingSelectors from ApiError root, params or details', () => {
    const atRoot = writeHttpFailure(
      new ApiError(
        problem({
          code: 'PRACTICAL_BUG_FIX_PREVIEW_EXECUTION_INCOMPLETE',
          missingSelectors: ['ar.edu.utn.CalcTest#ghost'],
        } as Partial<ProblemDetails>),
        null,
      ),
    );
    const inParams = writeHttpFailure(
      new ApiError(
        problem({
          code: 'PRACTICAL_BUG_FIX_PREVIEW_EXECUTION_INCOMPLETE',
          params: { missingSelectors: ['ar.edu.utn.CalcTest#one', 'ar.edu.utn.CalcTest#two'] },
        }),
        null,
      ),
    );
    const inDetails = writeHttpFailure(
      new ApiError(
        problem({
          code: 'PRACTICAL_BUG_FIX_PREVIEW_EXECUTION_INCOMPLETE',
          details: { missingSelectors: ['  hidden/math.test.ts > missing  ', ''] },
        } as Partial<ProblemDetails>),
        null,
      ),
    );

    expect(atRoot?.details.missingSelectors).toEqual(['ar.edu.utn.CalcTest#ghost']);
    expect(inParams?.details.missingSelectors).toEqual([
      'ar.edu.utn.CalcTest#one',
      'ar.edu.utn.CalcTest#two',
    ]);
    expect(inDetails?.details.missingSelectors).toEqual(['hidden/math.test.ts > missing']);
  });

  it('reads missingSelectors or missing_selectors from HttpErrorResponse bodies and drops invalid entries', () => {
    const fromDetails = writeHttpFailure(
      new HttpErrorResponse({
        status: 409,
        error: {
          code: 'PRACTICAL_BUG_FIX_PREVIEW_EXECUTION_INCOMPLETE',
          details: { missing_selectors: ['SuiteTest#broken', 42, '   '] },
        },
      }),
    );
    const fromParams = writeHttpFailure(
      new HttpErrorResponse({
        status: 409,
        error: {
          code: 'PRACTICAL_BUG_FIX_PREVIEW_EXECUTION_INCOMPLETE',
          params: { missingSelectors: ['SuiteTest#other'] },
        },
      }),
    );
    const empty = writeHttpFailure(
      new HttpErrorResponse({
        status: 409,
        error: { missingSelectors: [] },
      }),
    );

    expect(fromDetails?.details.missingSelectors).toEqual(['SuiteTest#broken']);
    expect(fromParams?.details.missingSelectors).toEqual(['SuiteTest#other']);
    expect(empty?.details.missingSelectors).toBeUndefined();
  });
});

describe('toWriteHttpError', () => {
  it('returns an existing WriteHttpResponseError untouched', () => {
    const responseError = new WriteHttpResponseError('empty-body', 'POST /x');

    expect(toWriteHttpError(responseError, 'POST /x', errorFrom)).toBe(responseError);
  });

  it('turns a 2xx response with a broken body into invalid-json', () => {
    const error = toWriteHttpError(
      new HttpErrorResponse({ status: 200, error: null }),
      'POST /x',
      errorFrom,
    );

    expect(error).toBeInstanceOf(WriteHttpResponseError);
    expect((error as WriteHttpResponseError).reason).toBe('invalid-json');
  });

  it('maps a non-HTTP rejection to status 0 with a generic message', () => {
    const error = toWriteHttpError(new Error('boom'), 'POST /x', errorFrom) as WriteHttpError;

    expect(error).toBeInstanceOf(WriteHttpError);
    expect(error.status).toBe(0);
    expect(error.message).toBe('POST /x failed');
  });

  it('prefers detail, then title, then the HTTP fallback for the message', () => {
    const withDetail = toWriteHttpError(
      new HttpErrorResponse({ status: 403, error: { detail: 'No access', title: 'Forbidden' } }),
      'POST /x',
      errorFrom,
    );
    expect(withDetail.message).toBe('No access');

    const withTitleOnly = toWriteHttpError(
      new HttpErrorResponse({ status: 403, error: { title: 'Forbidden' } }),
      'POST /x',
      errorFrom,
    );
    expect(withTitleOnly.message).toBe('Forbidden');

    const withNeither = toWriteHttpError(
      new HttpErrorResponse({ status: 500, error: null }),
      'POST /x',
      errorFrom,
    );
    expect(withNeither.message).toBe('POST /x failed (HTTP 500)');
  });

  it('passes the mapped details to the concrete error constructor', () => {
    const error = toWriteHttpError(
      new HttpErrorResponse({
        status: 429,
        error: {
          type: 'problem-type',
          title: 'Title',
          detail: 'Detail',
          params: { missingSelectors: ['A#b'] },
        },
        headers: new HttpHeaders({ 'Retry-After': '60' }),
      }),
      'POST /x',
      errorFrom,
    ) as WriteHttpError;

    expect(error.status).toBe(429);
    expect(error.type).toBe('problem-type');
    expect(error.title).toBe('Title');
    expect(error.detail).toBe('Detail');
    expect(error.retryAfter).toBe('60');
    expect(error.missingSelectors).toEqual(['A#b']);
  });
});

describe('describeWriteHttpError', () => {
  const i18n = spanishI18n();

  it.each([
    [
      'FRONTEND_KIND_UNKNOWN',
      'El frontend elegido no está disponible. Recargá la página y elegí una opción del listado.',
    ],
    [
      'FRONTEND_KIND_REQUIRES_JAVA',
      'El frontend elegido solo se puede usar con desafíos Java. Elegí Java o «Sin frontend».',
    ],
  ])('uses the central dictionary for %s without exposing backend text', (code, expected) => {
    const error = new WriteHttpError(
      400,
      'raw frontend message',
      details({
        code,
        title: 'raw title',
        detail: 'private backend details',
      }),
    );
    expect(describeWriteHttpError(i18n, error, 'Crear')).toBe(expected);
  });

  it.each([
    ['PRACTICAL_TEMPLATE_OPERATION_IN_FLIGHT', 'template-operation-in-flight', 'sigue en curso'],
    [
      'PRACTICAL_TEMPLATE_OPERATION_PAYLOAD_MISMATCH',
      'template-operation-payload-mismatch',
      'otro contenido',
    ],
    [
      'PRACTICAL_TEMPLATE_OPERATION_NOT_COMPLETED',
      'template-operation-not-completed',
      'no terminó correctamente',
    ],
  ])('explains %s from its code or its problem slug alone', (code, slug, fragment) => {
    const byCode = new WriteHttpError(409, 'raw', details({ code, detail: 'raw detail' }));
    const bySlug = new WriteHttpError(
      409,
      'raw',
      details({ type: `https://tpi.utn.frc/errors/${slug}` }),
    );
    for (const error of [byCode, bySlug]) {
      const message = describeWriteHttpError(i18n, error, 'Guardar');
      expect(message).toContain(fragment);
      expect(message).not.toContain('raw');
    }
  });

  it.each(['GRADING_COMPONENT_STACK_REQUIRED', 'GRADING_COMPONENT_STACKS_NOT_DISPATCHED'])(
    'has dedicated copy for %s',
    code => {
      const message = describeWriteHttpError(
        i18n,
        new WriteHttpError(422, 'raw', details({ code })),
        'Guardar',
      );
      expect(message).toContain('componente');
    },
  );

  it('does not infer a frontend rejection from raw backend text', () => {
    const error = new WriteHttpError(
      400,
      'frontend failure',
      details({
        code: 'UNRECOGNIZED_CODE',
        detail: 'frontend configuration failed',
      }),
    );
    const message = describeWriteHttpError(i18n, error, 'Crear');
    expect(message).not.toContain('solo se puede usar');
    expect(message).not.toContain('frontend configuration failed');
  });

  it('returns undefined for a non WriteHttpError', () => {
    expect(describeWriteHttpError(i18n, new Error('boom'), 'Guardar')).toBeUndefined();
  });

  it('never renders the backend title or detail (UUID-012)', () => {
    const withBackendText = describeWriteHttpError(
      i18n,
      new WriteHttpError(400, 'msg', details({ title: 'Titulo', detail: 'Detalle' })),
      'No se pudo guardar',
    );
    const withoutBackendText = describeWriteHttpError(
      i18n,
      new WriteHttpError(400, 'msg', details()),
      'No se pudo guardar',
    );

    expect(withBackendText).not.toContain('Titulo');
    expect(withBackendText).not.toContain('Detalle');
    // The copy does not depend on what the backend chose to write.
    expect(withBackendText).toBe(withoutBackendText);
  });

  it.each([
    [0, 'No se pudo entregar. Revisá tu conexión e intentá de nuevo.'],
    [
      400,
      'No se pudo entregar: el servidor rechazó los datos. Revisá lo que cargaste e intentá de nuevo.',
    ],
    [
      403,
      'No se pudo entregar: no tenés permiso para hacerlo. Si creés que es un error, avisale a tu profesor.',
    ],
    [404, 'No se pudo entregar: ya no existe lo que querías cambiar. Recargá la página.'],
    [
      409,
      'No se pudo entregar: hubo otro cambio al mismo tiempo. Recargá la página e intentá de nuevo.',
    ],
    [500, 'No se pudo entregar: el servidor tuvo un problema. Intentá de nuevo en unos minutos.'],
    [503, 'No se pudo entregar: el servidor tuvo un problema. Intentá de nuevo en unos minutos.'],
    [418, 'No se pudo entregar. Intentá de nuevo en unos minutos.'],
  ])('explains a %i by what the student can do, without HTTP details (ERR-038)', (status, text) => {
    const message = describeWriteHttpError(
      i18n,
      new WriteHttpError(status, 'msg', details({ type: 'https://tpi.utn.frc/errors/x' })),
      'No se pudo entregar',
    );

    expect(message).toBe(text);
    expect(message).not.toMatch(/HTTP|\d{3}|https?:/);
  });

  it('says how long to wait after too many attempts, never the header or the problem type', () => {
    const rateLimited = (retryAfter?: string): string | undefined =>
      describeWriteHttpError(
        i18n,
        new WriteHttpError(
          429,
          'msg',
          details({ type: 'https://tpi.utn.frc/errors/rate-limited', retryAfter }),
        ),
        'No se pudo pedir el código',
      );

    expect(rateLimited('60')).toBe(
      'No se pudo pedir el código: hiciste muchos intentos seguidos. Esperá 60 segundos y volvé a intentar.',
    );
    // An HTTP date or no header at all: no number to give.
    for (const message of [rateLimited('Wed, 21 Oct 2026 07:28:00 GMT'), rateLimited()]) {
      expect(message).toBe(
        'No se pudo pedir el código: hiciste muchos intentos seguidos. Esperá un momento y volvé a intentar.',
      );
    }
    expect(rateLimited('60')).not.toContain('Retry-After');
    expect(rateLimited('60')).not.toContain('https://');
  });
});

describe('describeWriteHttpResponseError', () => {
  const i18n = spanishI18n();

  it('returns undefined for a non WriteHttpResponseError', () => {
    expect(
      describeWriteHttpResponseError(i18n, new WriteHttpError(500, 'x'), 'Guardar'),
    ).toBeUndefined();
  });

  it('explains an empty body with the action', () => {
    const message = describeWriteHttpResponseError(
      i18n,
      new WriteHttpResponseError('empty-body', 'POST /x'),
      'crear el desafio',
    );

    expect(message).toContain('crear el desafio');
  });

  it('explains an invalid body with the action', () => {
    const message = describeWriteHttpResponseError(
      i18n,
      new WriteHttpResponseError('invalid-json', 'POST /x'),
      'crear el desafio',
    );

    expect(message).toContain('crear el desafio');
  });
});

describe('languageFailureKey', () => {
  it.each([
    'PRACTICAL_WORKSPACE_NOT_CONFIGURED',
    'WORKSPACE_NOT_CONFIGURED',
    'workspace-not-configured',
    'https://tpi.utn.frc/errors/workspace-not-configured',
  ])('maps %s to the workspace-not-configured copy', code => {
    expect(languageFailureKey(code)).toBe('practicalLanguages.workspaceNotConfigured');
  });

  it('leaves unrelated codes and a missing code to the caller', () => {
    expect(languageFailureKey('PRACTICAL_PROFESSOR_GIT_NOT_CONFIGURED')).toBeUndefined();
    expect(languageFailureKey(undefined)).toBeUndefined();
  });
});

describe('describeWriteHttpError for an unconfigured workspace', () => {
  it('names the Git workspace and the course administration without exposing backend text', () => {
    const error = new WriteHttpError(
      503,
      'raw message',
      details({
        code: 'PRACTICAL_WORKSPACE_NOT_CONFIGURED',
        title: 'raw title',
        detail: 'organization has no git integration',
      }),
    );
    const message = describeWriteHttpError(spanishI18n(), error, 'Crear');
    expect(message).toBe(
      'El espacio de trabajo Git todavía no está configurado para tu organización o para este lenguaje. Consultá con la administración del curso antes de volver a intentar.',
    );
    expect(message).not.toContain('organization has no git integration');
  });
});

describe('compositionFailureKey', () => {
  it.each([
    ['technology-selection-unresolved', 'unresolved'],
    ['TECHNOLOGY_SELECTION_INCONSISTENT', 'inconsistent'],
    ['https://errors.example/composition-conflict', 'conflict'],
    ['composition-version-unsupported', 'versionUnsupported'],
    ['execution-function-required', 'functionRequired'],
    ['STACK_UNAVAILABLE', 'stackUnavailable'],
    ['FRONTEND_KIND_NOT_SUPPORTED', 'frontendNotSupported'],
    ['frontend-kind-unavailable', 'frontendUnavailable'],
  ])('maps %s to its own text', (code, slug) => {
    const key = compositionFailureKey(code);
    expect(key).toBe(`technologySelector.failure.${slug}`);
    expect(spanishI18n().has(key ?? '')).toBe(true);
  });

  it('leaves every other failure to the caller', () => {
    expect(compositionFailureKey(undefined)).toBeUndefined();
    expect(compositionFailureKey('practical-language-unsupported')).toBeUndefined();
  });
});
