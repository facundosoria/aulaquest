import { I18nPort } from '../../../../../../core/i18n';
import { I18nParams } from '../../../../../../core/i18n/i18n.models';

import { UNSPECIFIED_RULE } from './field-error-map';
import { ServerFieldError } from './grading-validation.models';

/** Rules of the Sandbox validation that have their own `grading.errors.<RULE>` text. */
export const KNOWN_SERVER_RULES = [
  'YAML_SYNTAX',
  'REQUIRED',
  'INVALID_FORMAT',
  'TOO_LONG',
  'UNKNOWN_KEY',
  'UNSUPPORTED_SCHEMA_VERSION',
  'UNSUPPORTED_PROFILE',
  'NON_POSITIVE',
  'LIMIT_EXCEEDED',
  'LIMIT_BELOW_MINIMUM',
  'UNKNOWN_SCORING',
  'UNKNOWN_VISIBILITY',
  'DUPLICATE_ID',
  'DUPLICATE_ENTRY',
  'OVERLAP',
  'METHODS_NEED_ONE_CLASS',
  'POINTS_SUM',
  'ID_RETIRED',
  UNSPECIFIED_RULE,
] as const;

/** Params interpolated by the texts; a missing one shows as a dash instead of a raw placeholder. */
const TEXT_PARAMS = ['max', 'min', 'expected', 'actual', 'allowed', 'supported'] as const;

const MISSING = '—';

/** i18n key of `REQUIRED` on `suites` itself: the configuration has no test at all. */
const SUITES_REQUIRED_KEY = 'grading.errors.SUITES_REQUIRED';

/**
 * i18n key of a Sandbox error. A rule without its own text uses the `UNSPECIFIED` one, so no error
 * is left without a message. `REQUIRED` on `suites` says a test is missing instead of the generic
 * "required field", which names no field.
 * @param error mapped Sandbox error
 * @returns e.g. `grading.errors.POINTS_SUM`
 */
export function serverErrorKey(error: ServerFieldError): string {
  if (error.field === 'suites' && error.rule === 'REQUIRED') {
    return SUITES_REQUIRED_KEY;
  }
  const known = (KNOWN_SERVER_RULES as readonly string[]).includes(error.rule);
  return `grading.errors.${known ? error.rule : UNSPECIFIED_RULE}`;
}

/**
 * Params of the text of a Sandbox error. `otherSuiteIndex` is 0-based on the wire and shown 1-based,
 * so `0` reads "prueba 1"; a list (`allowed`) is joined with commas. The server `detail` is never
 * read: the text comes only from the rule and these params.
 * @param error mapped Sandbox error
 * @returns the interpolation values
 */
export function serverErrorParams(error: ServerFieldError): I18nParams {
  const params: I18nParams = {};
  for (const name of TEXT_PARAMS) {
    const value = error.params[name];
    params[name] =
      value === undefined ? MISSING : typeof value === 'object' ? value.join(', ') : value;
  }
  const other = error.params.otherSuiteIndex;
  params['otherSuiteIndex'] = typeof other === 'number' ? other + 1 : MISSING;
  return params;
}

/**
 * Text of the Sandbox errors of one control, for a kit input `error` that takes a single string.
 * @param i18n translation port
 * @param errors errors of the control
 * @returns their texts joined with a space, or an empty string
 */
export function serverErrorsText(i18n: I18nPort, errors: readonly ServerFieldError[]): string {
  return errors.map(error => i18n.t(serverErrorKey(error), serverErrorParams(error))).join(' ');
}
