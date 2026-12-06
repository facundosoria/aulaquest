/**
 * Pure state resolution for the teacher evidence panel.
 *
 * Keeping this logic framework-free lets the panel states be unit tested without
 * rendering the container component and without the UI kit.
 */

import { ConfidenceLabel } from './evidence-panel.models';

/**
 * Every state the evidence panel can present.
 */
export type EvidencePanelState =
  'loading' | 'forbidden' | 'not-found' | 'disabled' | 'error' | 'empty' | 'ready';

/**
 * Inputs required to resolve the panel state.
 */
export interface EvidencePanelInput {
  readonly attemptIdPresent: boolean;
  /** HTTP status of the read; `undefined` means it is still in flight (no value, no error). */
  readonly summaryStatus: number | undefined;
  readonly hasSessions: boolean;
  /**
   * CON-600 slug of the failure, when there is one. The resolution branches on
   * this slug first and on the HTTP status as a secondary signal; it never reads
   * the error text.
   */
  readonly errorType: string | undefined;
}

/** CON-600 slug of a caller that may not read evidence. */
export const ACCESS_DENIED = 'access-denied';

/** CON-600 slug of an attempt whose environment is off; retryable. */
export const ASSESSMENT_DISABLED = 'assessment-disabled';

/** CON-600 slug of an attempt that does not exist. */
export const ATTEMPT_NOT_FOUND = 'attempt-not-found';

/**
 * Reads a value as a plain record, or undefined when it is not an object.
 * @param value the value to inspect
 * @returns the record, or undefined
 */
const asRecord = (value: unknown): Record<string, unknown> | undefined =>
  typeof value === 'object' && value !== null ? (value as Record<string, unknown>) : undefined;

/**
 * Extracts the CON-600 slug from a problem+json body, taking the discriminator
 * suffix after the last `/` of its `type` (the backend sends
 * `https://tpi.utn.frc/errors/<slug>`).
 * @param problem the problem body
 * @returns the slug, or undefined
 */
const slugOfProblem = (problem: unknown): string | undefined => {
  const type = asRecord(problem)?.['type'];
  return typeof type === 'string' && type ? type.split('/').pop() : undefined;
};

/**
 * Reads the HTTP status of a failed read.
 *
 * The `authInterceptor` rewrites a problem+json into an `ApiError`, which carries
 * the status under `problem.status`, NOT on the error itself; a non-problem
 * rejection stays an `HttpErrorResponse` with `status` on the error and the body
 * under `error`. Reading only `error.status` would leave the status undefined for
 * every backend problem and pin the panel to `loading` forever.
 * @param error the rejection from the summary read
 * @returns the HTTP status, or undefined when it cannot be determined
 */
export const evidenceErrorStatus = (error: unknown): number | undefined => {
  const record = asRecord(error);
  if (!record) {
    return undefined;
  }
  const direct = record['status'];
  if (typeof direct === 'number') {
    return direct;
  }
  const problemStatus = asRecord(record['problem'])?.['status'];
  if (typeof problemStatus === 'number') {
    return problemStatus;
  }
  const bodyStatus = asRecord(record['error'])?.['status'];
  return typeof bodyStatus === 'number' ? bodyStatus : undefined;
};

/**
 * Reads the CON-600 slug of a failed read, from an `ApiError` (`slug` or
 * `problem.type`), an `HttpErrorResponse` (`error.type`) or a bare problem body.
 * @param error the rejection from the summary read
 * @returns the slug, or undefined
 */
export const evidenceErrorSlug = (error: unknown): string | undefined => {
  const record = asRecord(error);
  if (!record) {
    return undefined;
  }
  const slug = record['slug'];
  if (typeof slug === 'string' && slug) {
    return slug;
  }
  return (
    slugOfProblem(record['problem']) ?? slugOfProblem(record['error']) ?? slugOfProblem(record)
  );
};

/**
 * Resolves the panel state from the current inputs, in priority order.
 *
 * Priority: no attempt id → loading → CON-600 error → empty → ready. A read is
 * branched on the CON-600 slug with the HTTP status as a secondary signal; the
 * error text is never read.
 *
 * The state becomes `ready` as soon as the summary proves the attempt has
 * assessment sessions. It must NOT wait for timeline items: those load only once
 * the state is `ready`, so gating on them would deadlock the panel. An attempt
 * with sessions but no events is `ready` with an empty timeline, which is honest.
 * @param input current panel inputs
 * @returns the state the panel must present
 */
export const resolveEvidencePanelState = (input: EvidencePanelInput): EvidencePanelState => {
  if (!input.attemptIdPresent) {
    return 'not-found';
  }
  // Loading means the read is still in flight: no value and no error. A read that
  // failed has a status, so it must fall through to its error state, never linger
  // here.
  if (input.summaryStatus === undefined) {
    return 'loading';
  }
  if (input.summaryStatus === 403 || input.errorType === ACCESS_DENIED) {
    return 'forbidden';
  }
  if (input.errorType === ASSESSMENT_DISABLED) {
    return 'disabled';
  }
  if (input.summaryStatus === 404 || input.errorType === ATTEMPT_NOT_FOUND) {
    return 'not-found';
  }
  if (input.summaryStatus >= 400) {
    return 'error';
  }
  if (!input.hasSessions) {
    return 'empty';
  }
  return 'ready';
};

/**
 * The three labels, always present, so the header can count per label even when
 * the backend omits one (DSH-002).
 */
export const ALL_CONFIDENCE_LABELS: readonly ConfidenceLabel[] = [
  'ATTESTED',
  'CORROBORATED',
  'CLIENT_REPORTED',
];

/**
 * Normalizes the confidence counts to always carry the three labels.
 * @param counts counts received from the backend
 * @returns counts with a value for every label
 */
export const normalizeConfidenceCounts = (
  counts: Readonly<Partial<Record<ConfidenceLabel, number>>>,
): Record<ConfidenceLabel, number> => ({
  ATTESTED: counts.ATTESTED ?? 0,
  CORROBORATED: counts.CORROBORATED ?? 0,
  CLIENT_REPORTED: counts.CLIENT_REPORTED ?? 0,
});
