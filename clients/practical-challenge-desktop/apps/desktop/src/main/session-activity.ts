/**
 * What "a session is active" means, defined ONCE (review F11). It used to be written three ways: the
 * quit question looked at `active` only, the data removal at `active` or `lost`, the diagnostics at
 * `active` or `lost` again. A session that was lost (revoked, token gone) still has its attempt on this
 * computer: the workspace, possibly the containers. Quitting then is still a suspend, removing data
 * still has to be refused, and the diagnostics still talk about that session.
 */

/** The only thing the predicates read from the session view. */
export interface SessionKindOf {
  readonly kind: string;
}

/**
 * The session is `active`, or `lost` but its attempt still holds this computer's resources. Used by the
 * quit question, the data removal refusal, the quit event and the diagnostics.
 */
export function isSessionActive(view: SessionKindOf): boolean {
  return view.kind === 'active' || view.kind === 'lost';
}

/**
 * The session is `active` with a valid token: the one state in which the app may call the platform for
 * it (verify the session after a wake, hand the tutor a session). A lost session cannot.
 */
export function isSessionAuthenticated(view: SessionKindOf): boolean {
  return view.kind === 'active';
}
