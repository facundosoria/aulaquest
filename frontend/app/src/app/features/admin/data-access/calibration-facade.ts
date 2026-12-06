import { HttpContext, HttpErrorResponse } from '@angular/common/http';

import { httpStatusOf } from '../../../core/interceptors/auth.interceptor';
import { SKIP_CASE_CONVERSION } from '../../../core/interceptors/case-converter.interceptor';
import { ApiError } from '../../../core/models/problem-details.model';

/**
 * Base of the institutional calibration of llm-service (T07), through the Gateway: the
 * calibration profile and the calibration runs hang from it (HU06).
 */
export const GOLDEN_SET_API_BASE = '/llm/admin/institutional-calibration';

/** Status llm-service answers when the calibration cannot run now (budget or provider). */
const STATUS_UNAVAILABLE = 503;

/** Status llm-service answers to the profile query while no profile is configured. */
const STATUS_NO_PROFILE = 409;

/** Status of a request that got no answer at all (no network, CORS, aborted). */
const STATUS_NO_ANSWER = 0;

/** What a field with no value shows. */
const EMPTY_VALUE = '—';

/**
 * Context that keeps the answer of the facade exactly as T07 sent it: its schema is a
 * free object, so a key the case converter rewrote would be a different field.
 *
 * @returns a context that skips the case converter.
 */
export function keepWireCase(): HttpContext {
  return new HttpContext().set(SKIP_CASE_CONVERSION, true);
}

/** One line of a free object as the ADMIN reads it: a field and its value as text. */
export interface FieldEntry {
  /** Field name as T07 sends it; a nested field keeps its path (`extra.kept`). */
  key: string;

  /** Value written as text; a dash when T07 sends it empty. */
  value: string;
}

/**
 * Flattens a free object into lines, so no field T07 sends is hidden: a nested object
 * becomes dotted keys, a list of scalars is joined, and anything else is written as JSON.
 *
 * @param value the answer of the facade, untouched.
 * @returns the lines in the order T07 sends them; empty when it is not an object.
 */
export function flattenFreeObject(value: unknown): FieldEntry[] {
  return isPlainObject(value) ? flatten(value, '') : [];
}

/** The part of the translation port the calibration texts need. */
export interface CalibrationTranslator {
  t(key: string, params?: Record<string, string | number>): string;
}

/** Operation that failed, which the fallback names when the status says nothing more specific. */
export type CalibrationErrorContext = 'load' | 'start' | 'save';

const CALIBRATION_ERROR_KEYS: Record<CalibrationErrorContext, string> = {
  load: 'admin.calibration.errors.loadFailed',
  start: 'admin.calibration.runs.startFailed',
  save: 'admin.calibration.errors.saveFailed',
};

/**
 * Whether the profile query failed only because there is no profile yet: llm-service
 * answers 409 (`LLM_INSTITUTIONAL_PROFILE_NOT_CONFIGURED`) for it, and the page shows it
 * as an empty state, not as a failure. The answer is a problem body, so it arrives as the
 * ApiError of the auth interceptor, not as the raw response.
 *
 * @param error the error of the profile query.
 * @returns true when it is the "no profile configured" answer.
 */
export function isMissingProfile(error: unknown): boolean {
  return httpStatusOf(error) === STATUS_NO_PROFILE;
}

/** What to tell the ADMIN when a call of the golden set facade fails. */
export interface CalibrationNotice {
  /** Short text that says what happened. */
  message: string;

  /**
   * True when the failure is a state the ADMIN can expect (llm-service answers 503 while the
   * evaluator budget policy is missing or the provider does not respond): it is shown as a
   * notice, not as a red failure.
   */
  expected: boolean;
}

/**
 * Turns a failure of a calibration operation into safe localized text. Backend problem details
 * and exception messages are never shown directly: a 503 says the calibration cannot run now
 * (budget policy or provider), a request with no answer says there is no connection, and any
 * other failure names the operation that failed.
 *
 * @param error the thrown value of the request.
 * @param i18n translation port.
 * @param context operation that failed.
 * @returns the text to show.
 */
export function describeCalibrationError(
  error: unknown,
  i18n: CalibrationTranslator,
  context: CalibrationErrorContext,
): CalibrationNotice {
  const status =
    error instanceof ApiError
      ? error.problem.status
      : error instanceof HttpErrorResponse
        ? error.status
        : null;
  const key =
    status === STATUS_UNAVAILABLE
      ? 'admin.calibration.errors.unavailable'
      : status === STATUS_NO_ANSWER
        ? 'admin.calibration.errors.noConnection'
        : CALIBRATION_ERROR_KEYS[context];
  return { message: i18n.t(key), expected: status === STATUS_UNAVAILABLE };
}

/**
 * Flattens an object into lines, one per field that carries a value.
 *
 * @param source the object to read.
 * @param prefix path of the object inside the answer; empty for the root.
 * @returns the lines, in the order T07 sends them.
 */
function flatten(source: Record<string, unknown>, prefix: string): FieldEntry[] {
  return Object.entries(source).flatMap(([name, value]) => {
    const key = prefix === '' ? name : `${prefix}.${name}`;
    if (isPlainObject(value) && Object.keys(value).length > 0) {
      return flatten(value, key);
    }
    return [{ key, value: render(value) }];
  });
}

/**
 * Writes a value as text.
 *
 * @param value a scalar, a list, an empty object or nothing.
 * @returns the text to show.
 */
function render(value: unknown): string {
  if (Array.isArray(value)) {
    return renderList(value);
  }
  return isScalar(value) ? String(value) : EMPTY_VALUE;
}

/**
 * Writes a list: scalars joined by commas, anything else as JSON.
 *
 * @param list the list T07 sent.
 * @returns the text to show.
 */
function renderList(list: unknown[]): string {
  if (list.length === 0) {
    return EMPTY_VALUE;
  }
  return list.every(isScalar) ? list.join(', ') : JSON.stringify(list);
}

/**
 * Whether a value is a scalar that can be written as text.
 *
 * @param value the value.
 * @returns true for strings, numbers and booleans.
 */
function isScalar(value: unknown): value is string | number | boolean {
  return typeof value === 'string' || typeof value === 'number' || typeof value === 'boolean';
}

/**
 * Whether a value is an object that is neither a list nor null.
 *
 * @param value the value.
 * @returns true for a plain object.
 */
function isPlainObject(value: unknown): value is Record<string, unknown> {
  return value !== null && typeof value === 'object' && !Array.isArray(value);
}
