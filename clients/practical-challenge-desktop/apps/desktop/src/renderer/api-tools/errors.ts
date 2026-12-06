import type { MessageKey } from '../i18n';

/**
 * Los códigos con los que main rechaza un request o falla el transporte, traducidos a un texto que el
 * alumno entiende. Un código que no está acá cae en el mensaje genérico.
 */
const KEYS: Readonly<Record<string, MessageKey>> = {
  'invalid-request': 'api.error.invalid-request',
  'invalid-method': 'api.error.invalid-method',
  'invalid-path': 'api.error.invalid-path',
  'absolute-url': 'api.error.absolute-url',
  'path-traversal': 'api.error.path-traversal',
  'foreign-origin': 'api.error.foreign-origin',
  'forbidden-header': 'api.error.forbidden-header',
  'invalid-pair': 'api.error.invalid-pair',
  'body-too-large': 'api.error.body-too-large',
  'invalid-body': 'api.error.invalid-body',
  'invalid-target': 'api.error.invalid-target',
  'invalid-url': 'api.error.invalid-url',
  'no-target': 'api.error.no-target',
  'no-backend': 'api.error.no-backend',
  unavailable: 'api.error.unavailable',
};

/** Clave de traducción del error, o `undefined` si el código no se conoce. */
export const errorKey = (code: string | undefined): MessageKey | undefined =>
  code === undefined ? undefined : KEYS[code];
