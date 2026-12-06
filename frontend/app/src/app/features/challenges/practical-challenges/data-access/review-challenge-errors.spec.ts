import { HttpErrorResponse } from '@angular/common/http';
import { describe, expect, it } from 'vitest';

import { ApiError } from '../../../../core/models/problem-details.model';
import { vpcrErrorKey } from './review-challenge-errors';

describe('vpcrErrorKey', () => {
  it('maps VPCR codes to localized keys without exposing backend detail', () => {
    const error = new ApiError(
      {
        type: '/problems/review-invalid',
        title: 'Invalid',
        status: 400,
        detail: 'field names should never reach the screen',
        instance: '/api/practical-challenge',
        requestId: 'r1',
        code: 'PRACTICAL_REVIEW_COMMENT_INVALID',
      },
      'validation',
    );

    expect(vpcrErrorKey(error, 'vpcr.errors.load')).toBe('vpcr.errors.invalidComment');
  });

  it('maps statuses when the service has no code', () => {
    expect(vpcrErrorKey(new HttpErrorResponse({ status: 403 }), 'vpcr.errors.load')).toBe(
      'vpcr.errors.forbidden',
    );
    expect(vpcrErrorKey(new HttpErrorResponse({ status: 404 }), 'vpcr.errors.load')).toBe(
      'vpcr.errors.notFound',
    );
    expect(vpcrErrorKey(new HttpErrorResponse({ status: 409 }), 'vpcr.errors.load')).toBe(
      'vpcr.errors.conflict',
    );
  });

  it('uses the caller fallback for an unknown failure', () => {
    expect(vpcrErrorKey(new HttpErrorResponse({ status: 500 }), 'vpcr.errors.save')).toBe(
      'vpcr.errors.save',
    );
  });
});
