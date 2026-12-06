import { HttpErrorResponse } from '@angular/common/http';
import { describe, expect, it } from 'vitest';

import { englishI18n, spanishI18n } from '../../../../../core/i18n/i18n-testing';
import { ApiError, ProblemDetails } from '../../../../../core/models/problem-details.model';
import {
  backofficeErrorStatus,
  backofficeErrorText,
  backofficeFieldErrorText,
} from './backoffice-error-text';

/** A Backoffice answer as the auth interceptor hands it on: an ApiError over the problem body. */
function backofficeError(
  status: number,
  code: string,
  extra: Partial<ProblemDetails> = {},
): ApiError {
  const problem: ProblemDetails = {
    type: 'about:blank',
    title: 'Bad Request',
    status,
    detail: 'max_tokens must be between 1 and 100000',
    instance: '/api/backoffice/parameters/PAR-15',
    requestId: '',
    code,
    params: {},
    errors: [],
    ...extra,
  };
  return new ApiError(problem, null);
}

describe('backofficeErrorText', () => {
  const es = spanishI18n();

  it('names the limits of a value out of range, in words and never with the server text', () => {
    const error = backofficeError(400, 'BACKOFFICE_PARAMETER_VALUE_OUT_OF_RANGE', {
      params: { key: 'PAR-15', min: 1, max: 100000, field: 'value' },
    });

    const text = backofficeErrorText(error, es);

    expect(text).toEqual({
      title: 'Revisá los datos',
      message: 'El valor tiene que estar entre 1 y 100000.',
    });
    expect(JSON.stringify(text)).not.toContain('max_tokens');
  });

  it('says only the limit the answer carries', () => {
    const onlyMin = backofficeError(400, 'BACKOFFICE_PARAMETER_VALUE_OUT_OF_RANGE', {
      params: { min: 3 },
    });
    const onlyMax = backofficeError(400, 'BACKOFFICE_PARAMETER_VALUE_OUT_OF_RANGE', {
      params: { max: '10' },
    });

    expect(backofficeErrorText(onlyMin, es).message).toBe('El valor tiene que ser 3 o más.');
    expect(backofficeErrorText(onlyMax, es).message).toBe('El valor no puede superar 10.');
  });

  it('falls back to the text of the code when an out of range answer carries no limit', () => {
    const error = backofficeError(400, 'BACKOFFICE_PARAMETER_VALUE_OUT_OF_RANGE');

    expect(backofficeErrorText(error, es).message).toBe(
      'El valor está fuera de los límites permitidos para este parámetro.',
    );
  });

  it('reads the limits of the first invalid field when the answer only has a generic code', () => {
    const error = backofficeError(400, 'VALIDATION_ERROR', {
      errors: [{ field: 'value', code: 'VALIDATION_OUT_OF_RANGE', params: { min: 0, max: 5 } }],
    });

    expect(backofficeErrorText(error, es).message).toBe('El valor tiene que estar entre 0 y 5.');
  });

  it('uses the text of the first invalid field when the code of the answer has none', () => {
    const error = backofficeError(400, 'VALIDATION_ERROR', {
      errors: [{ field: 'value', code: 'BACKOFFICE_PARAMETER_VALUE_REQUIRED', params: {} }],
    });

    expect(backofficeErrorText(error, es).message).toBe(
      'El parámetro necesita un valor. Completalo e intentá de nuevo.',
    );
  });

  it('explains a business rule of a parameter with its own text', () => {
    const error = backofficeError(422, 'BACKOFFICE_PARAMETER_XP_NOT_INCREASING', {
      params: { key: 'PAR-01' },
    });

    expect(backofficeErrorText(error, es)).toEqual({
      title: 'Revisá los datos',
      message:
        'Cada dificultad tiene que dar una XP distinta, y las dificultades base tienen que dar más XP a medida que son más difíciles.',
    });
  });

  it.each([
    [0, 'Sin conexión con el servidor', 'Revisá tu conexión a internet'],
    [400, 'Revisá los datos', 'Hay datos que no son válidos'],
    [401, 'Tu sesión expiró', 'Iniciá sesión de nuevo'],
    [403, 'No tenés permisos', 'no tiene permisos para realizar esta acción'],
    [404, 'Ya no existe', 'Recargá la página'],
    [409, 'Hubo un conflicto con los datos actuales', 'Recargá la página, revisá los datos'],
    [429, 'Demasiados intentos', 'Esperá unos segundos'],
    [500, 'No se pudo completar la operación', 'no se guardó ningún cambio'],
    [502, 'El servicio no está disponible', 'Intentá de nuevo en unos minutos'],
    [503, 'El servicio no está disponible', 'Intentá de nuevo en unos minutos'],
    [504, 'El servicio no está disponible', 'Intentá de nuevo en unos minutos'],
  ])('tells a %i by its status when the code has no text of its own', (status, title, message) => {
    const error = backofficeError(status, 'SOME_CODE_THE_FRONT_DOES_NOT_KNOW');

    const text = backofficeErrorText(error, es);

    expect(text.title).toBe(title);
    expect(text.message).toContain(message);
  });

  it('never shows the HTTP status, its phrase or the server text', () => {
    const error = backofficeError(500, 'INTERNAL_ERROR', {
      title: 'Internal Server Error',
      detail: 'could not execute statement; SQL [n/a]; constraint [global_parameter_pkey]',
    });

    const shown = JSON.stringify(backofficeErrorText(error, es));

    expect(shown).not.toContain('500');
    expect(shown).not.toContain('Internal Server Error');
    expect(shown).not.toContain('SQL');
  });

  it('reads the code of a raw response body that the auth layer did not convert', () => {
    const error = new HttpErrorResponse({
      status: 404,
      statusText: 'Not Found',
      error: { code: 'BACKOFFICE_PARAMETER_NOT_FOUND', params: { key: 'PAR-99' }, message: 'x' },
      url: 'http://localhost:8012/api/backoffice/parameters/PAR-99',
    });

    expect(backofficeErrorText(error, es)).toEqual({
      title: 'Ya no existe',
      message: 'El parámetro ya no existe. Recargá el catálogo para ver los parámetros actuales.',
    });
  });

  it('says the connection failed for a request that never reached the server', () => {
    const error = new HttpErrorResponse({ status: 0, statusText: 'Unknown Error', url: '/x' });

    expect(backofficeErrorText(error, es).title).toBe('Sin conexión con el servidor');
  });

  it('treats an exception in the page as unexpected, never showing its message', () => {
    const text = backofficeErrorText(new TypeError('Cannot read properties of undefined'), es);

    expect(text).toEqual({
      title: 'No se pudo completar la operación',
      message: 'Ocurrió un error inesperado. Recargá la página e intentá de nuevo.',
    });
  });

  it('follows the language the user picked', () => {
    const error = backofficeError(400, 'BACKOFFICE_PARAMETER_VALUE_OUT_OF_RANGE', {
      params: { min: 1, max: 10 },
    });

    expect(backofficeErrorText(error, englishI18n())).toEqual({
      title: 'Check the data',
      message: 'The value must be between 1 and 10.',
    });
  });

  it('reads a Backoffice code from errors.byCode, the dictionary every screen shares', () => {
    const error = backofficeError(400, 'CAPABILITY_MISMATCH', {
      params: { paramKey: 't10.limit' },
    });

    expect(backofficeErrorText(error, es).message).toBe(
      'La definición no coincide con el tipo de valor o las reglas de validación del ajuste seleccionado. Revisá esos datos e intentá de nuevo.',
    );
    expect(backofficeErrorText(error, englishI18n()).message).toBe(
      "This definition does not match the selected setting's value type or validation rules. Review those details and try again.",
    );
  });

  it('words the two refusals of an export request, in both languages', () => {
    const mismatch = backofficeError(400, 'BACKOFFICE_EXPORT_COURSE_MISMATCH');
    const notAllowed = backofficeError(400, 'BACKOFFICE_EXPORT_DEFINITION_NOT_ALLOWED');

    expect(backofficeErrorText(mismatch, es).message).toBe(
      'El curso de la exportación no coincide con el del reporte. Pedí la exportación de nuevo desde el reporte que está en pantalla.',
    );
    expect(backofficeErrorText(notAllowed, es).message).toBe(
      'Este tipo de reporte no admite una definición propia. Para exportar un reporte del constructor, elegí «Métricas dinámicas».',
    );
    expect(backofficeErrorText(mismatch, englishI18n()).message).toBe(
      'The course of the export does not match the course of the report. Request the export again from the report on screen.',
    );
    expect(backofficeErrorText(notAllowed, englishI18n()).message).toBe(
      'This type of report does not take its own definition. To export a report from the builder, choose “Dynamic metrics”.',
    );
  });

  it('keeps every Backoffice code in errors.byCode and only the generic validation ones under admin', () => {
    for (const dictionary of [es, englishI18n()]) {
      expect(dictionary.has('errors.byCode.BACKOFFICE_ALERT_THRESHOLD_DUPLICATE')).toBe(true);
      expect(dictionary.has('errors.byCode.BACKOFFICE_EXPORT_EXPIRED')).toBe(true);
      expect(dictionary.has('admin.backoffice.errors.codes.BACKOFFICE_EXPORT_EXPIRED')).toBe(false);
      // Other services send these names too: in errors.byCode they would hide the field detail.
      expect(dictionary.has('errors.byCode.VALIDATION_REQUIRED')).toBe(false);
      expect(dictionary.has('admin.backoffice.errors.codes.VALIDATION_REQUIRED')).toBe(true);
    }
  });
});

describe('backofficeFieldErrorText', () => {
  const es = spanishI18n();

  it('words a field the validation refused from its code and limits', () => {
    expect(
      backofficeFieldErrorText({ code: 'OUT_OF_RANGE', params: { min: 1, max: 10 } }, es),
    ).toBe('El valor tiene que estar entre 1 y 10.');
    expect(backofficeFieldErrorText({ code: 'NOT_WHOLE_NUMBER', params: {} }, es)).toBe(
      'El valor tiene que ser un número entero.',
    );
  });

  it('words a code it does not know as an invalid value', () => {
    expect(backofficeFieldErrorText({ code: 'SOMETHING_NEW' }, es)).toBe(
      'Hay datos que no son válidos. Revisalos e intentá de nuevo.',
    );
    expect(backofficeFieldErrorText({}, es)).toBe(
      'Hay datos que no son válidos. Revisalos e intentá de nuevo.',
    );
  });
});

describe('backofficeErrorStatus', () => {
  it('reads the status of an ApiError, of a response and of an error body', () => {
    expect(backofficeErrorStatus(backofficeError(409, 'CONFLICT'))).toBe(409);
    expect(backofficeErrorStatus(new HttpErrorResponse({ status: 0 }))).toBe(0);
    expect(backofficeErrorStatus({ status: 422, message: 'x' })).toBe(422);
  });

  it('has no status for a failure that never got an answer', () => {
    expect(backofficeErrorStatus(new Error('boom'))).toBeNull();
    expect(backofficeErrorStatus('boom')).toBeNull();
    expect(backofficeErrorStatus(null)).toBeNull();
  });
});
