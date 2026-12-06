import { ATTEMPT_LABEL_KEY, SESSION_LABEL_KEY, type Labels } from './labels';
import { isWorkspaceVolume } from './session-resource-cleaner';

/**
 * The mount ownership rule of the engine guard (DSK-011, DSK-017; design `environment-setup`,
 * section 3). A resource (a container that mounts a volume, an overlay volume over its backing
 * volume) may use a volume when:
 *
 * Explicit conflicting attempt labels always refuse access, including within one session.
 *
 * - the volume carries the SAME `tpi.session` as the resource (the rule that always applied), or
 * - the volume is a workspace-role volume whose `tpi.attempt` equals the `tpi.attempt` of the
 *   resource: the workspace belongs to the attempt, and an attempt outlives the session that created
 *   its volume (re-pairing, app restart with a new session).
 *
 * Nothing else widens: a foreign session's volume, another attempt's workspace, a non-workspace
 * volume of the same attempt and a resource without an attempt label all stay refused.
 */
export function isVolumeUsableBy(volume: Labels, owner: Labels): boolean {
  const volumeAttempt = volume[ATTEMPT_LABEL_KEY];
  const ownerAttempt = owner[ATTEMPT_LABEL_KEY];
  if (volumeAttempt !== undefined && ownerAttempt !== undefined && volumeAttempt !== ownerAttempt)
    return false;
  const session = owner[SESSION_LABEL_KEY];
  if (session !== undefined && session.trim() !== '' && volume[SESSION_LABEL_KEY] === session) {
    return true;
  }
  const attempt = owner[ATTEMPT_LABEL_KEY];
  return (
    attempt !== undefined &&
    attempt.trim() !== '' &&
    isWorkspaceVolume(volume) &&
    volume[ATTEMPT_LABEL_KEY] === attempt
  );
}
