/**
 * Pure state resolution for the practical-challenge attempt workspace.
 *
 * Keeping this logic framework-free lets the workspace states be unit tested
 * without rendering the container component and without the UI kit.
 */

import { ApiError } from '../../../../core/models/problem-details.model';

import { EvaluationStatus } from './practical-challenges.models';

/**
 * Every state the attempt workspace can present.
 */
export type WorkspaceState =
  | 'invalid-notice'
  | 'mobile'
  | 'loading'
  | 'attempt-not-found'
  | 'challenge-not-found'
  | 'incomplete'
  | 'unsupported-modality'
  | 'error'
  | 'ready';

/**
 * Inputs required to resolve the workspace state.
 */
export interface WorkspaceStateInput {
  readonly hasValidNotice: boolean;
  readonly isDesktop: boolean;
  readonly attemptLoading: boolean;
  readonly challengeLoading: boolean;
  readonly filesLoading: boolean;
  readonly attemptStatus: number | undefined;
  readonly challengeStatus: number | undefined;
  readonly filesStatus: number | undefined;
  readonly attemptPresent: boolean;
  readonly challengePresent: boolean;
  readonly filesPresent: boolean;
  readonly statement: string | null | undefined;
  readonly modalityDefined: boolean;
  readonly modalitySupported: boolean;
  readonly languageDefined: boolean;
  readonly challengeMatches: boolean;
}

/**
 * Indicates whether an opening identifier is present and well-formed. An
 * identifier must be a non-empty string without surrounding or embedded
 * whitespace.
 * @param value identifier received from the opening notice
 * @returns whether the identifier can be used to open the attempt
 */
export const isWellFormedIdentifier = (value: string | null | undefined): value is string =>
  typeof value === 'string' && value.trim().length > 0 && !/\s/.test(value);

/**
 * Indicates whether a statement is present and usable.
 * @param statement statement to inspect
 * @returns whether the statement can be displayed
 */
export const hasUsableStatement = (statement: string | null | undefined): boolean =>
  typeof statement === 'string' && statement.trim().length > 0;

/**
 * Extracts the HTTP status code from an unknown error value, when present.
 * @param error error thrown by an HTTP resource
 * @returns the status code, or `undefined` when it cannot be determined
 */
export const httpStatus = (error: unknown): number | undefined => {
  if (error instanceof ApiError) {
    return error.problem.status;
  }
  if (typeof error !== 'object' || error === null || !('status' in error)) {
    return undefined;
  }
  const status = (error as { status?: unknown }).status;
  return typeof status === 'number' ? status : undefined;
};

/**
 * Resolves the workspace state from the current inputs, in priority order.
 *
 * Priority: invalid notice → mobile → loading → not-found → transient error →
 * identifier conflict → incomplete content → unsupported modality → files
 * pending → ready. A 404 on the workspace files means an empty project: it does
 * not fail the workspace, it simply yields no files to show.
 * @param input current workspace inputs
 * @returns the state the workspace must present
 */
export const resolveWorkspaceState = (input: WorkspaceStateInput): WorkspaceState => {
  if (!input.hasValidNotice) {
    return 'invalid-notice';
  }
  if (!input.isDesktop) {
    return 'mobile';
  }
  if (input.attemptLoading || input.challengeLoading || input.filesLoading) {
    return 'loading';
  }
  if (input.attemptStatus === 404) {
    return 'attempt-not-found';
  }
  if (input.challengeStatus === 404) {
    return 'challenge-not-found';
  }
  if (
    input.attemptStatus !== undefined ||
    input.challengeStatus !== undefined ||
    (input.filesStatus !== undefined && input.filesStatus !== 404)
  ) {
    return 'error';
  }
  if (!input.attemptPresent || !input.challengePresent) {
    return 'loading';
  }
  if (!input.challengeMatches) {
    return 'invalid-notice';
  }
  if (!input.modalityDefined || !input.languageDefined) {
    return 'incomplete';
  }
  if (!input.modalitySupported) {
    return 'unsupported-modality';
  }
  if (!input.filesPresent && input.filesStatus !== 404) {
    return 'loading';
  }
  return 'ready';
};

/**
 * Presentation state of the evaluation of a submitted attempt.
 */
export type EvaluationViewState = 'idle' | 'evaluating' | 'evaluated' | 'unavailable';

/**
 * Inputs required to resolve the evaluation presentation state.
 */
export interface EvaluationStateInput {
  readonly hasResult: boolean;
  readonly status: EvaluationStatus | undefined;
  readonly errored: boolean;
  readonly notFound: boolean;
  readonly exhausted: boolean;
}

/**
 * Resolves the evaluation presentation state: while the runner is still
 * working, no correction exists yet, or a read failed and will be retried, the
 * workspace shows the "evaluating" state; once a final status arrives the
 * verdict is presented; and only when the retries are exhausted does it report
 * unavailable.
 * @param input current evaluation inputs
 * @returns the evaluation state the workspace must present
 */
export const resolveEvaluationState = (input: EvaluationStateInput): EvaluationViewState => {
  const hasFinalStatus =
    input.hasResult &&
    input.status !== undefined &&
    input.status !== EvaluationStatus.PartialPending;
  if (hasFinalStatus) {
    return 'evaluated';
  }
  if (input.exhausted) {
    return 'unavailable';
  }
  if (input.status === EvaluationStatus.PartialPending || input.errored || input.notFound) {
    return 'evaluating';
  }
  return 'idle';
};
