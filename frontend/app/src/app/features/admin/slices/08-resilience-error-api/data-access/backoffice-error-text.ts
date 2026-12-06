import { HttpErrorResponse } from '@angular/common/http';

import { I18nPort, type I18nParams } from '../../../../../core/i18n';
import { ApiError, errorCodeMessageKey } from '../../../../../core/models/problem-details.model';

const KEYS = 'admin.backoffice.errors';

/** What the user reads about a failed Backoffice request: what happened and what to do. */
export interface BackofficeErrorText {
  title: string;
  message: string;
}

/** Kind of failure, picked from the HTTP status, that names the title and the fallback message. */
type FailureKind =
  | 'network'
  | 'invalid'
  | 'session'
  | 'forbidden'
  | 'notFound'
  | 'conflict'
  | 'gone'
  | 'tooLarge'
  | 'tooMany'
  | 'unavailable'
  | 'server'
  | 'unexpected';

/** The contract fields of a failure: its `code`, its `params` and its first invalid field. */
interface ContractError {
  code: string | null;
  params: Readonly<Record<string, unknown>>;
  field: { code: string; params: Readonly<Record<string, unknown>> } | null;
}

const NO_CONTRACT: ContractError = { code: null, params: {}, field: null };

/**
 * Codes whose text depends on the limits they carry (`min`, `max`): "between 1 and 10" says more
 * than "out of range".
 */
const RANGE_CODES: ReadonlySet<string> = new Set([
  'BACKOFFICE_PARAMETER_VALUE_OUT_OF_RANGE',
  'VALIDATION_OUT_OF_RANGE',
  'OUT_OF_RANGE',
]);

/**
 * HTTP status of a failure: the problem's, the response's, or the one of an error body already
 * read. Null for a failure that never got an answer from a server (an exception in the browser);
 * 0 means the request did not reach it.
 */
export function backofficeErrorStatus(error: unknown): number | null {
  if (error instanceof ApiError) {
    return error.problem.status;
  }
  if (error instanceof HttpErrorResponse) {
    return error.status;
  }
  if (error instanceof Error || !isRecord(error)) {
    return null;
  }
  const status = error['status'];
  return typeof status === 'number' && Number.isFinite(status) ? status : null;
}

/**
 * Title and message for a failed Backoffice request, in the user's language.
 *
 * The text comes from the contract `code` of the answer (or from its first invalid field), and
 * from the HTTP status when the code has no text of its own. What the server wrote is never
 * shown: the Backoffice writes its messages in English for its logs, and they may name internal
 * fields, tables or other services. A code that carries `min` and `max` says the limits.
 *
 * @param error what the request failed with: an `ApiError`, an `HttpErrorResponse` or anything else
 * @param i18n the translation layer, so the text follows the language the user picked
 * @returns the title and the message to show
 */
export function backofficeErrorText(error: unknown, i18n: I18nPort): BackofficeErrorText {
  const kind = failureKind(backofficeErrorStatus(error));
  return {
    title: i18n.t(`${KEYS}.titles.${kind}`),
    message: codeMessage(contractOf(error), i18n) ?? i18n.t(`${KEYS}.messages.${kind}`),
  };
}

/**
 * What is wrong with one field the Backoffice refused, e.g. an item of the `errors` that
 * `POST /parameters/{key}/validate` answers. Read from its `code` and `params` ("El valor tiene
 * que estar entre 1 y 10."); a code with no text of its own reads as an invalid value. The
 * `message` the server writes is never shown: it is English, for its logs.
 *
 * @param error the field error: its code and its params
 * @param i18n the translation layer
 */
export function backofficeFieldErrorText(
  error: { code?: string | null; params?: Readonly<Record<string, unknown>> | null },
  i18n: I18nPort,
): string {
  const contract: ContractError = {
    code: error.code ?? null,
    params: error.params ?? {},
    field: null,
  };
  return codeMessage(contract, i18n) ?? i18n.t(`${KEYS}.messages.invalid`);
}

function failureKind(status: number | null): FailureKind {
  if (status === null) {
    return 'unexpected';
  }
  switch (status) {
    case 0:
      return 'network';
    case 400:
    case 422:
      return 'invalid';
    case 401:
      return 'session';
    case 403:
      return 'forbidden';
    case 404:
      return 'notFound';
    case 409:
      return 'conflict';
    case 410:
      return 'gone';
    case 413:
      return 'tooLarge';
    case 429:
      return 'tooMany';
    case 502:
    case 503:
    case 504:
      return 'unavailable';
    default:
      return status >= 500 ? 'server' : 'unexpected';
  }
}

/** The text of the code of the failure, or of its first invalid field; null when neither has one. */
function codeMessage(contract: ContractError, i18n: I18nPort): string | null {
  const candidates = [
    { code: contract.code, params: contract.params },
    ...(contract.field ? [contract.field] : []),
  ];
  for (const { code, params } of candidates) {
    if (!code) {
      continue;
    }
    const range = RANGE_CODES.has(code)
      ? rangeMessage({ ...contract.params, ...params }, i18n)
      : null;
    if (range) {
      return range;
    }
    const text = codeText(code, { ...contract.params, ...params }, i18n);
    if (text !== null) {
      return text;
    }
  }
  return null;
}

/**
 * The text of one code. A code of the Backoffice lives in `errors.byCode`, the dictionary every
 * screen shares (AGENTS.md: backend error texts), with its `params` interpolated. The generic
 * validation codes (`VALIDATION_*`, `OUT_OF_RANGE`...) stay under `admin.backoffice.errors.codes`:
 * other services send the same names, and in `errors.byCode` they would hide the field-naming
 * `detail` that validation keeps everywhere else.
 */
function codeText(
  code: string,
  params: Readonly<Record<string, unknown>>,
  i18n: I18nPort,
): string | null {
  // `t` answers the key itself when the dictionary has no text for it.
  const shared = errorCodeMessageKey(code);
  const sharedText = i18n.t(shared, interpolable(params));
  if (sharedText !== shared) {
    return sharedText;
  }
  const own = `${KEYS}.codes.${code}`;
  const text = i18n.t(own);
  return text !== own ? text : null;
}

/** The params a translation can interpolate: texts and numbers. */
function interpolable(params: Readonly<Record<string, unknown>>): I18nParams {
  const values: I18nParams = {};
  for (const [name, value] of Object.entries(params)) {
    if (typeof value === 'string' || typeof value === 'number') {
      values[name] = value;
    }
  }
  return values;
}

/** "Between 1 and 10", "10 or more" or "up to 10"; null when the answer carries no limit. */
function rangeMessage(params: Readonly<Record<string, unknown>>, i18n: I18nPort): string | null {
  const min = limitOf(params['min']);
  const max = limitOf(params['max']);
  const values: I18nParams = {};
  if (min !== null) {
    values['min'] = min;
  }
  if (max !== null) {
    values['max'] = max;
  }
  if (min !== null && max !== null) {
    return i18n.t(`${KEYS}.outOfRange.between`, values);
  }
  if (min !== null) {
    return i18n.t(`${KEYS}.outOfRange.min`, values);
  }
  if (max !== null) {
    return i18n.t(`${KEYS}.outOfRange.max`, values);
  }
  return null;
}

/** A limit the user can read: a finite number, or a number written as text. */
function limitOf(value: unknown): number | null {
  if (typeof value === 'number' && Number.isFinite(value)) {
    return value;
  }
  if (typeof value === 'string' && value.trim() !== '' && Number.isFinite(Number(value))) {
    return Number(value);
  }
  return null;
}

/** The contract fields of the failure, wherever they travel; empty when it has none. */
function contractOf(error: unknown): ContractError {
  if (error instanceof ApiError) {
    const first = error.errors[0];
    return {
      code: error.code,
      params: error.params,
      field: first?.code ? { code: first.code, params: first.params ?? {} } : null,
    };
  }
  if (error instanceof HttpErrorResponse) {
    return contractOfBody(error.error);
  }
  return error instanceof Error ? NO_CONTRACT : contractOfBody(error);
}

/** Reads `code`, `params` and `errors[0]` of a body the auth layer did not turn into an ApiError. */
function contractOfBody(body: unknown): ContractError {
  if (!isRecord(body)) {
    return NO_CONTRACT;
  }
  const errors = Array.isArray(body['errors']) ? body['errors'] : [];
  const first: unknown = errors[0];
  return {
    code: typeof body['code'] === 'string' ? body['code'] : null,
    params: isRecord(body['params']) ? body['params'] : {},
    field:
      isRecord(first) && typeof first['code'] === 'string'
        ? { code: first['code'], params: isRecord(first['params']) ? first['params'] : {} }
        : null,
  };
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}
