import { writeHttpFailure } from './write-http-error';

/** How a failed Sokoban call should be presented. */
export type SokobanFailureKind =
  /** The professor has not configured the level yet (404 `sokoban-level-not-configured`). */
  | 'level-not-configured'
  /** The direction does not reach the gate (409 `gate-position-mismatch`). */
  | 'gate-position-mismatch'
  /** The snippet was refused (400 `invalid-gate-attempt`), e.g. it is too long. */
  | 'invalid-attempt'
  /** Anything else: network, server error, missing challenge. */
  | 'unknown';

/**
 * Last segment of a Problem Details `type` URI, e.g.
 * `https://tpi.utn.frc/errors/gate-position-mismatch` -> `gate-position-mismatch`.
 * @param type the `type` member of the problem, if any
 * @returns the slug, or undefined when there is no type
 */
export function problemSlug(type: string | undefined): string | undefined {
  return type?.split(/[/:]/).filter(Boolean).pop();
}

/**
 * Classifies a rejected `HttpGenericService` call into what the screen shows.
 * @param error rejection from the Sokoban API
 * @returns the failure kind
 */
export function classifySokobanFailure(error: unknown): SokobanFailureKind {
  const failure = writeHttpFailure(error);
  const slug = problemSlug(failure?.details.type);
  if (slug === 'sokoban-level-not-configured') return 'level-not-configured';
  if (slug === 'gate-position-mismatch') return 'gate-position-mismatch';
  if (slug === 'invalid-gate-attempt') return 'invalid-attempt';
  return 'unknown';
}
