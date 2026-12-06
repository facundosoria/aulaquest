import { errorBody } from '../../../../core/http';
import { ApiError, httpStatusOf } from '../../../../core/models/problem-details.model';

const CODE_KEYS: Readonly<Record<string, string>> = {
  PRACTICAL_REVIEW_CHALLENGE_INVALID: 'vpcr.errors.validation',
  PRACTICAL_REVIEW_COMMENT_INVALID: 'vpcr.errors.invalidComment',
  PRACTICAL_REVIEW_SUBMISSION_INVALID: 'vpcr.errors.validation',
  PRACTICAL_REVIEW_ALREADY_SUBMITTED: 'vpcr.submissionAlreadySubmitted',
  PRACTICAL_REVIEW_CHALLENGE_NOT_PUBLISHED: 'vpcr.errors.ready',
  PRACTICAL_REVIEW_CHALLENGE_NOT_FOUND: 'vpcr.errors.notFound',
  CONFLICT: 'vpcr.errors.conflict',
};

/** Localized VPCR message key for a failed request, without exposing backend wording. */
export function vpcrErrorKey(error: unknown, fallbackKey: string): string {
  const body = errorBody(error);
  const code =
    error instanceof ApiError
      ? error.code
      : typeof body?.['code'] === 'string'
        ? body['code']
        : null;
  if (code && CODE_KEYS[code]) return CODE_KEYS[code];

  const status = httpStatusOf(error);
  if (status === 403) return 'vpcr.errors.forbidden';
  if (status === 404) return 'vpcr.errors.notFound';
  if (status === 409) return 'vpcr.errors.conflict';
  return fallbackKey;
}
