import { ApiError } from '../../../core/models/problem-details.model';

/**
 * The `ApiError` the auth interceptor hands to a screen when the backend answers a 409 for a taken
 * name: the reason travels as the `type` slug. The detail is deliberately unrelated, so a spec
 * proves the screen never reads the wording.
 */
export function nameConflict(slug: string): ApiError {
  return new ApiError(
    {
      type: `https://tpi.utn.frc/errors/${slug}`,
      title: 'Conflict',
      status: 409,
      detail: 'Any wording the backend chooses',
      instance: '/api/course',
      requestId: 'request-1',
    },
    null,
  );
}
