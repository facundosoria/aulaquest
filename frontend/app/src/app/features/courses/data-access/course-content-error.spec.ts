import { HttpErrorResponse } from '@angular/common/http';

import { I18nPort } from '../../../core/i18n';
import { contentErrorMessage } from './course-content-error';

describe('course-content-error', () => {
  const dict: Record<string, string> = {
    'courses.sectionSettings.errors.contentForbidden': 'Sin permisos para acceder al contenido',
    'courses.sectionSettings.errors.contentInvalid': 'Contenido inválido',
    'courses.sectionSettings.errors.contentGeneric': 'Error al procesar el contenido',
    'errors.byCode.COURSE_MATERIAL_LOCKED': 'El material se encuentra bloqueado',
  };

  const mockI18n = {
    t: (key: string) => dict[key] ?? key,
    has: (key: string) => key in dict,
    locale: () => 'es-AR',
  } as unknown as I18nPort;

  it('maps specific backend error code when available', () => {
    const errorWithCode = new HttpErrorResponse({
      error: {
        code: 'COURSE_MATERIAL_LOCKED',
      },
      status: 400,
    });

    const message = contentErrorMessage(errorWithCode, mockI18n);
    expect(message).toBe('El material se encuentra bloqueado');
  });

  it('returns specific forbidden message on HTTP 403', () => {
    const error403 = new HttpErrorResponse({ status: 403 });
    const message = contentErrorMessage(error403, mockI18n);
    expect(message).toBe('Sin permisos para acceder al contenido');
  });

  it('returns specific invalid message on HTTP 400 without specific code', () => {
    const error400 = new HttpErrorResponse({ status: 400 });
    const message = contentErrorMessage(error400, mockI18n);
    expect(message).toBe('Contenido inválido');
  });

  it('returns fallback generic message for 500 or unknown errors', () => {
    const error500 = new HttpErrorResponse({ status: 500 });
    const message = contentErrorMessage(error500, mockI18n);
    expect(message).toBe('Error al procesar el contenido');

    const unknownError = new Error('Random failure');
    const messageUnknown = contentErrorMessage(unknownError, mockI18n);
    expect(messageUnknown).toBe('Error al procesar el contenido');
  });
});
