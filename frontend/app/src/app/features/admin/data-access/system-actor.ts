/**
 * Actor ids the backend writes for changes made by the platform itself (seeds and migrations):
 * `SYSTEM` alone or followed by an uppercase job name, such as `SYSTEM_ALIGN` or `SYSTEM_SEED`.
 * Account ids are UUIDs, so they never match.
 */
const SYSTEM_ACTOR = /^SYSTEM(?:_[A-Z0-9_]+)?$/;

/**
 * Whether an actor id names the platform instead of a person. The parameter history and the
 * administrative audit word it the same way, so it lives next to the shared admin contracts.
 *
 * @param actorId actor id as the backend sent it.
 * @returns true for `SYSTEM` and `SYSTEM_<JOB>`; false for anything else, a missing id included.
 */
export function isSystemActor(actorId: string | null | undefined): boolean {
  return SYSTEM_ACTOR.test(actorId?.trim() ?? '');
}
