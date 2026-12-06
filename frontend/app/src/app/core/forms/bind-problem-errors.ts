import { HttpErrorResponse } from '@angular/common/http';
import { AbstractControl, FormArray, FormGroup } from '@angular/forms';
import { ApiError, ProblemFieldError } from '../models/problem-details.model';
import { snakeToCamel } from '../utils/case-converter.util';

/**
 * Utility tailored for Angular Reactive Forms (`FormGroup`, `FormControl`, `FormArray`, `AbstractControl`)
 * across existing screens.
 *
 * NOTE: For newly authored forms or migrated features, use Signal Forms (`form()` + `[formField]`)
 * in accordance with `docs/audits/ui-standardization/08-forms.md`, which manages server validation
 * bindings natively via `submit()`.
 *
 * This module only marks controls: the screen owns the message it shows and the quiet request it
 * makes. See `bindProblemErrors` for both, before the first screen adopts it.
 */

/** Options customizing how backend problem errors are bound to the form controls. */
export interface BindProblemErrorsOptions {
  /**
   * Explicit mapping from backend field name to frontend form control name.
   * Useful when the backend property name differs from the form control key.
   */
  readonly fieldMap?: Record<string, string>;

  /**
   * Whether to mark the matched controls as touched so validation errors render immediately.
   * @default true
   */
  readonly markAsTouched?: boolean;

  /**
   * Whether to clear previous server errors on all form controls before setting new ones.
   * @default true
   */
  readonly clearPrevious?: boolean;
}

/** Error key added to the control's `ValidationErrors` dictionary when set by `bindProblemErrors`. */
export const SERVER_ERROR_KEY = 'server';

/** Internal dictionary key tracking all server-originated error codes on a control. */
export const SERVER_ERROR_CODES_KEY = 'serverErrors';

const isRecord = (value: unknown): value is Record<string, unknown> =>
  typeof value === 'object' && value !== null && !Array.isArray(value);

function normalizeProblemFieldError(item: unknown): ProblemFieldError | null {
  if (
    typeof item === 'object' &&
    item !== null &&
    typeof (item as Record<string, unknown>)['field'] === 'string' &&
    typeof (item as Record<string, unknown>)['code'] === 'string'
  ) {
    const raw = item as Record<string, unknown>;
    return {
      field: raw['field'] as string,
      code: raw['code'] as string,
      params:
        typeof raw['params'] === 'object' && raw['params'] !== null
          ? (raw['params'] as Record<string, unknown>)
          : {},
      ...(typeof raw['message'] === 'string' ? { message: raw['message'] } : {}),
    };
  }
  return null;
}

function readServerCodes(errors: Record<string, unknown>): Record<string, boolean> {
  const raw = errors[SERVER_ERROR_CODES_KEY];
  if (!isRecord(raw)) return {};
  const result: Record<string, boolean> = {};
  for (const [k, v] of Object.entries(raw)) {
    if (typeof v === 'boolean') result[k] = v;
  }
  return result;
}

/**
 * Extracts the list of field errors from any error representation:
 * - An `ApiError` with an `errors` array.
 * - An `HttpErrorResponse` whose body is an `ApiError`, `ProblemDetails`, or object with `errors`.
 * - A raw object with an `errors` array.
 *
 * Returns an empty array if no field validation errors are present.
 */
export function extractProblemFieldErrors(error: unknown): readonly ProblemFieldError[] {
  if (!error) return [];

  if (error instanceof ApiError) {
    return error.errors ?? [];
  }

  if (error instanceof HttpErrorResponse) {
    return extractProblemFieldErrors(error.error);
  }

  if (typeof error === 'object' && error !== null) {
    const candidate = error as { errors?: unknown; problem?: { errors?: unknown } };
    const rawList = Array.isArray(candidate.errors)
      ? candidate.errors
      : candidate.problem && Array.isArray(candidate.problem.errors)
        ? candidate.problem.errors
        : null;

    if (rawList) {
      const normalized: ProblemFieldError[] = [];
      for (const item of rawList) {
        const fieldError = normalizeProblemFieldError(item);
        if (fieldError) normalized.push(fieldError);
      }
      return normalized;
    }
  }

  return [];
}

/**
 * Clears any server validation errors previously attached by `bindProblemErrors` from an
 * `AbstractControl` and all its child controls (if a `FormGroup` or `FormArray`).
 *
 * Retains any client-side validation errors (e.g. `required`, `email`, `minlength`), except when a
 * bound backend code has the same name as one of them: that key goes away with the server ones and
 * only returns with the control's next `updateValueAndValidity()`. The contract sends
 * `SCREAMING_SNAKE_CASE` codes, so a validator name only reaches here if a service breaks it.
 */
export function clearServerErrors(control: AbstractControl): void {
  if (control instanceof FormGroup) {
    for (const child of Object.values(control.controls)) {
      clearServerErrors(child);
    }
  } else if (control instanceof FormArray) {
    for (const child of control.controls) {
      clearServerErrors(child);
    }
  }

  const errors: Record<string, unknown> | null = control.errors;
  if (!errors) return;

  const serverCodes = isRecord(errors[SERVER_ERROR_CODES_KEY])
    ? errors[SERVER_ERROR_CODES_KEY]
    : null;
  const singleServerCode =
    typeof errors[SERVER_ERROR_KEY] === 'string' ? errors[SERVER_ERROR_KEY] : null;

  if (!serverCodes && !singleServerCode) return;

  const nextErrors = { ...errors };
  delete nextErrors[SERVER_ERROR_KEY];
  delete nextErrors[SERVER_ERROR_CODES_KEY];

  if (serverCodes) {
    for (const code of Object.keys(serverCodes)) {
      delete nextErrors[code];
    }
  } else if (singleServerCode) {
    delete nextErrors[singleServerCode];
  }

  const remainingKeys = Object.keys(nextErrors);
  control.setErrors(remainingKeys.length > 0 ? nextErrors : null);
}

/**
 * Normalizes indexed paths (e.g. Spring-style `items[0].name` or `matrix[0][1]`) to dot-separated
 * paths expected by Angular's `AbstractControl.get()` (e.g. `items.0.name` or `matrix.0.1`).
 */
export function normalizeFieldPath(field: string): string {
  return field.replace(/\[(\d+)\]/g, '.$1').replace(/^\./, '');
}

/**
 * Resolves the matching control in a `FormGroup` or `AbstractControl` given a backend field name.
 * Checks in order:
 * 1. An explicit mapping in `fieldMap` (exact or normalized).
 * 2. The exact field name as received (e.g. `email` or `user_name`).
 * 3. The normalized dot-path for bracket notation (e.g. `items.0.name` for `items[0].name`).
 * 4. The camelCase transformed name (e.g. `userName` for `user_name`).
 * 5. The camelCase transformed normalized path (e.g. `items.0.userName` for `items[0].user_name`).
 */
function resolveControl(
  form: AbstractControl,
  field: string,
  fieldMap?: Record<string, string>,
): AbstractControl | null {
  if (fieldMap && field in fieldMap) {
    const mapped = form.get(fieldMap[field]);
    if (mapped) return mapped;
  }

  const normalized = normalizeFieldPath(field);
  if (fieldMap && normalized !== field && normalized in fieldMap) {
    const mapped = form.get(fieldMap[normalized]);
    if (mapped) return mapped;
  }

  const exact = form.get(field);
  if (exact) return exact;

  if (normalized !== field) {
    const normalizedControl = form.get(normalized);
    if (normalizedControl) return normalizedControl;
  }

  const camel = snakeToCamel(field);
  if (camel !== field) {
    const camelControl = form.get(camel);
    if (camelControl) return camelControl;
  }

  const camelNormalized = snakeToCamel(normalized);
  if (camelNormalized !== normalized && camelNormalized !== camel) {
    const camelNormControl = form.get(camelNormalized);
    if (camelNormControl) return camelNormControl;
  }

  return null;
}

/**
 * Tells whether a control has any server validation error, or optionally a specific server error code.
 */
export function hasServerError(control: AbstractControl, code?: string): boolean {
  const errors: Record<string, unknown> | null = control.errors;
  if (!errors || !(SERVER_ERROR_KEY in errors)) return false;
  if (!code) return true;
  return errors[code] === true || errors[SERVER_ERROR_KEY] === code;
}

/**
 * Returns the primary server error code attached to the control, or `null` if none exists.
 */
export function getServerError(control: AbstractControl): string | null {
  const errors: Record<string, unknown> | null = control.errors;
  if (!errors) return null;
  const code = errors[SERVER_ERROR_KEY];
  return typeof code === 'string' ? code : null;
}

/**
 * Binds backend validation errors (422 Unprocessable Entity / ProblemDetails) to the matching
 * form controls of a container (`FormGroup` or `FormArray`).
 *
 * For each error matching a control:
 * - Appends `{ [code]: true, server: code, serverErrors: { [code]: true } }` to `control.errors`.
 * - Marks the control as touched (if `markAsTouched` is true).
 *
 * What it deliberately does not do, before the first screen adopts it:
 * - **It renders no text.** The screen shows the message of each bound code with
 *   `fieldErrorMessageKey(code)` and keeps the original error for the contract `params`, which are
 *   not carried into the control: a text with `{{ ... }}` cannot be interpolated from the control
 *   alone. A screen that shows the failure itself must make the request quiet with
 *   `{ context: skipErrorToast() }`, because the interceptor toasts a `validation` failure too
 *   (FORBIDDEN #14 in `AGENTS.md`: the person would read it twice).
 * - **The mark is temporary.** The bound errors live until the control's value changes (its own
 *   validators recompute `errors`) or until the next call with `clearPrevious`, so untouched fields
 *   keep their mark until the next submit while an edited one is clean again.
 * - **A lone `FormControl` never matches**: `AbstractControl.get()` resolves nothing on it, so the
 *   function returns `false` without binding. Pass the container that holds the fields.
 *
 * @param form the container (`FormGroup`/`FormArray`) whose controls receive the errors.
 * @param error the caught error (can be `ApiError`, `HttpErrorResponse`, or unknown).
 * @param options configuration options (field mappings, clearPrevious, markAsTouched).
 * @returns `true` when at least one field error was bound to a control; `false` otherwise. A
 * backend field no control reports is skipped silently, so a `true` that covers fewer items than
 * `errors[]` should still go with the general message (`resolveErrorMessage`): otherwise those
 * problems are never told.
 */
export function bindProblemErrors(
  form: AbstractControl,
  error: unknown,
  options: BindProblemErrorsOptions = {},
): boolean {
  const { fieldMap, markAsTouched = true, clearPrevious = true } = options;

  if (clearPrevious) {
    clearServerErrors(form);
  }

  const fieldErrors = extractProblemFieldErrors(error);
  if (fieldErrors.length === 0) return false;

  let boundAny = false;

  for (const item of fieldErrors) {
    const control = resolveControl(form, item.field, fieldMap);
    if (!control) continue;

    const currentErrors: Record<string, unknown> = control.errors ?? {};
    const previousServerCodes = readServerCodes(currentErrors);

    control.setErrors({
      ...currentErrors,
      [item.code]: true,
      [SERVER_ERROR_KEY]: item.code,
      [SERVER_ERROR_CODES_KEY]: {
        ...previousServerCodes,
        [item.code]: true,
      },
    });

    if (markAsTouched) {
      control.markAsTouched();
    }

    boundAny = true;
  }

  return boundAny;
}
