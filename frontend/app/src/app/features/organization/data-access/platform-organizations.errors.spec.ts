import { HttpErrorResponse } from '@angular/common/http';
import { describe, expect, it } from 'vitest';

import { ApiError } from '../../../core/models/problem-details.model';
import {
  platformOrganizationErrorKind,
  platformOrganizationFieldErrors,
} from './platform-organizations.errors';

function conflict(errors: { field: string; code: string }[]): ApiError {
  return new ApiError(
    {
      type: '/errors/conflict',
      title: 'Conflict',
      status: 409,
      detail: 'taken',
      instance: '/api/users/platform/organizations',
      requestId: 'request-1',
      errors: errors.map(error => ({ ...error, params: {} })),
    },
    null,
  );
}

describe('platformOrganizationFieldErrors', () => {
  it('reads a taken name as a "taken" error of the name field', () => {
    expect(
      platformOrganizationFieldErrors(
        conflict([{ field: 'name', code: 'USERS_ORGANIZATION_NAME_TAKEN' }]),
      ),
    ).toEqual([{ field: 'name', code: 'taken' }]);
  });

  it('reads a taken slug as a "taken" error of the slug field', () => {
    expect(
      platformOrganizationFieldErrors(
        conflict([{ field: 'slug', code: 'USERS_ORGANIZATION_SLUG_TAKEN' }]),
      ),
    ).toEqual([{ field: 'slug', code: 'taken' }]);
  });

  it('keeps reading the validation codes it already knew', () => {
    expect(
      platformOrganizationFieldErrors(
        conflict([
          { field: 'initial_admin_email', code: 'VALIDATION_INVALID_FORMAT' },
          { field: 'allowed_email_domains[1]', code: 'VALIDATION_REQUIRED' },
        ]),
      ),
    ).toEqual([
      { field: 'initialAdminEmail', code: 'invalidFormat' },
      { field: 'allowedEmailDomains', code: 'required' },
    ]);
  });

  it('ignores fields that are not part of the create form and answers nothing without items', () => {
    expect(
      platformOrganizationFieldErrors(conflict([{ field: 'other', code: 'VALIDATION_REQUIRED' }])),
    ).toEqual([]);
    expect(platformOrganizationFieldErrors(new HttpErrorResponse({ status: 409 }))).toEqual([]);
    expect(platformOrganizationFieldErrors(null)).toEqual([]);
  });
});

describe('platformOrganizationErrorKind', () => {
  it('tells a 409 apart as a conflict', () => {
    expect(platformOrganizationErrorKind(conflict([]))).toBe('conflict');
  });
});
