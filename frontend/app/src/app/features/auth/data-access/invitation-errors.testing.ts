import { ApiError, ProblemDetails } from '../../../core/models/problem-details.model';

/** Test helper: the `email-not-whitelisted` error users-service answers, with optional `params`. */
export function notWhitelistedError(params?: Record<string, unknown>): ApiError {
  const problem: ProblemDetails = {
    type: 'https://tpi.utn.frc/errors/email-not-whitelisted',
    title: 'E-mail not whitelisted',
    status: 403,
    detail: 'Registration accepts only institutional e-mails.',
    instance: '',
    requestId: 'req-1',
    ...(params ? { params } : {}),
  };
  return new ApiError(problem, 'email-not-whitelisted');
}
