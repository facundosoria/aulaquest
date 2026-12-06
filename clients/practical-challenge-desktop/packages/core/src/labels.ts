/** Label key carried by every container, network and volume of an assessment session (DSK-011, DSK-012). */
export const SESSION_LABEL_KEY = 'tpi.session';

export type Labels = Readonly<Record<string, string>>;

/** Builds the labels that mark a Docker resource as owned by a session, merged with extras. */
export function sessionLabels(sessionId: string, extra: Labels = {}): Labels {
  if (sessionId.trim() === '') {
    throw new RangeError('sessionId must not be empty');
  }
  return { ...extra, [SESSION_LABEL_KEY]: sessionId };
}

export function hasSessionLabel(labels: Labels, sessionId: string): boolean {
  return labels[SESSION_LABEL_KEY] === sessionId;
}

/**
 * Label key of the attempt a resource belongs to (DSK-017). The attempt outlives the session: the
 * workspace volume and every container that works on it carry it, so the engine guard can tell the
 * workspace of one attempt from another's. W8-a uses it on what the repository provisioner creates
 * (A5); the attempt-keyed workspace volume and the mount rule arrive with W8-d.
 */
export const ATTEMPT_LABEL_KEY = 'tpi.attempt';

/** `sessionLabels` plus `tpi.attempt=<attemptKey>`; extras can override neither identity label. */
export function attemptLabels(sessionId: string, attemptKey: string, extra: Labels = {}): Labels {
  if (attemptKey.trim() === '') {
    throw new RangeError('attemptKey must not be empty');
  }
  return { ...sessionLabels(sessionId, extra), [ATTEMPT_LABEL_KEY]: attemptKey };
}
