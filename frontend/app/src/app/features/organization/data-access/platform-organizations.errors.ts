import { HttpErrorResponse } from '@angular/common/http';

import { ApiError } from '../../../core/models/problem-details.model';

export type PlatformOrganizationErrorKind =
  'validation' | 'forbidden' | 'notFound' | 'conflict' | 'unknown';

/** Returns a stable status for both interceptor-wrapped and raw HTTP failures. */
export function platformOrganizationErrorStatus(error: unknown): number | null {
  if (error instanceof ApiError) return error.problem.status;
  if (error instanceof HttpErrorResponse) return error.status;
  return null;
}

/** Maps API failures to translated UI states without exposing status codes or backend details. */
export function platformOrganizationErrorKind(error: unknown): PlatformOrganizationErrorKind {
  switch (platformOrganizationErrorStatus(error)) {
    case 400:
      return 'validation';
    case 403:
      return 'forbidden';
    case 404:
      return 'notFound';
    case 409:
      return 'conflict';
    default:
      return 'unknown';
  }
}

export type PlatformOrganizationField =
  | 'slug'
  | 'name'
  | 'initialAdminEmail'
  | 'allowedEmailDomains'
  | 'displayName'
  | 'logoKey'
  | 'primaryColor';

export type PlatformOrganizationFieldErrorCode =
  'required' | 'invalidFormat' | 'tooShort' | 'tooLong' | 'taken' | 'invalid';

export interface PlatformOrganizationFieldError {
  readonly field: PlatformOrganizationField;
  readonly code: PlatformOrganizationFieldErrorCode;
}

const FIELD_ALIASES: Record<string, PlatformOrganizationField> = {
  slug: 'slug',
  name: 'name',
  initialadminemail: 'initialAdminEmail',
  allowedemaildomains: 'allowedEmailDomains',
  displayname: 'displayName',
  logokey: 'logoKey',
  primarycolor: 'primaryColor',
};

const CODE_ALIASES: Record<string, PlatformOrganizationFieldErrorCode> = {
  VALIDATION_REQUIRED: 'required',
  VALIDATION_INVALID_FORMAT: 'invalidFormat',
  VALIDATION_TOO_SHORT: 'tooShort',
  VALIDATION_TOO_LONG: 'tooLong',
  USERS_ORGANIZATION_NAME_TAKEN: 'taken',
  USERS_ORGANIZATION_SLUG_TAKEN: 'taken',
};

/**
 * Reads the `errors[]` items of a 400 validation ProblemDetail (`{field, code, params}`) and keeps
 * the ones that belong to a field of the create form. The wire field is snake_case and may carry a
 * list index (`allowed_email_domains[0]`).
 */
export function platformOrganizationFieldErrors(error: unknown): PlatformOrganizationFieldError[] {
  let body: unknown = null;
  if (error instanceof ApiError) body = error.problem;
  else if (error instanceof HttpErrorResponse) body = error.error;
  const items = (body as { errors?: unknown } | null)?.errors;
  if (!Array.isArray(items)) return [];
  const result: PlatformOrganizationFieldError[] = [];
  for (const item of items as { field?: unknown; code?: unknown }[]) {
    if (typeof item?.field !== 'string') continue;
    const key = item.field
      .replace(/\[\d*\]/g, '')
      .replace(/[_-]/g, '')
      .toLowerCase();
    const field = FIELD_ALIASES[key];
    if (!field) continue;
    const code = (typeof item.code === 'string' && CODE_ALIASES[item.code]) || 'invalid';
    result.push({ field, code });
  }
  return result;
}
