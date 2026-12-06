import { ApiError } from '../../../core/models/problem-details.model';

/**
 * The `ApiError` the auth interceptor hands to a screen for a problem+json answer of llm-service,
 * with the extension members (`code`, `field`) it carries next to the standard ones.
 */
export function llmProblem(status: number, extensions: Record<string, unknown> = {}): ApiError {
  return new ApiError(
    {
      type: 'about:blank',
      title: 'Problem',
      status,
      detail: 'Any wording the backend chooses',
      instance: '/api/llm/courses/c1',
      requestId: 'request-1',
      ...extensions,
    },
    null,
  );
}
