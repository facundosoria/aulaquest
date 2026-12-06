/**
 * Whether a failed read happened because the session is gone or not allowed (401/403), as opposed
 * to a connection or server problem: the screen tells the person to sign in again instead of
 * asking them to check their connection. Only the status is read, by shape, like the adapters do.
 * @param error error received from the port
 */
export function roadmapFailureStatus(error: unknown): number | undefined {
  if (typeof error !== 'object' || error === null) return undefined;
  if ('status' in error && typeof error.status === 'number') return error.status;
  if (
    'problem' in error &&
    typeof error.problem === 'object' &&
    error.problem !== null &&
    'status' in error.problem &&
    typeof error.problem.status === 'number'
  )
    return error.problem.status;
  return undefined;
}

export function isSessionFailure(error: unknown): boolean {
  const status = roadmapFailureStatus(error);
  return status === 401 || status === 403;
}
