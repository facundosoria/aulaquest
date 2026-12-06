import { ApiError } from '../../../../core/models/problem-details.model';

import {
  EvaluationStateInput,
  hasUsableStatement,
  httpStatus,
  isWellFormedIdentifier,
  resolveEvaluationState,
  resolveWorkspaceState,
  WorkspaceStateInput,
} from './attempt-workspace.state';
import { EvaluationStatus } from './practical-challenges.models';

/**
 * Builds a fully valid workspace input, overridable per test.
 * @param overrides input fields to override
 * @returns the workspace input
 */
const validInput = (overrides: Partial<WorkspaceStateInput> = {}): WorkspaceStateInput => ({
  hasValidNotice: true,
  isDesktop: true,
  attemptLoading: false,
  challengeLoading: false,
  filesLoading: false,
  attemptStatus: undefined,
  challengeStatus: undefined,
  filesStatus: undefined,
  attemptPresent: true,
  challengePresent: true,
  filesPresent: true,
  statement: 'Implementá la función solicitada',
  modalityDefined: true,
  modalitySupported: true,
  languageDefined: true,
  challengeMatches: true,
  ...overrides,
});

describe('Attempt workspace state', () => {
  describe('isWellFormedIdentifier', () => {
    it('accepts a non-empty identifier without whitespace', () => {
      expect(isWellFormedIdentifier('intento-123')).toBe(true);
    });

    it('rejects missing, empty and whitespace identifiers', () => {
      expect(isWellFormedIdentifier(undefined)).toBe(false);
      expect(isWellFormedIdentifier(null)).toBe(false);
      expect(isWellFormedIdentifier('')).toBe(false);
      expect(isWellFormedIdentifier('   ')).toBe(false);
      expect(isWellFormedIdentifier('intento 123')).toBe(false);
    });
  });

  describe('hasUsableStatement', () => {
    it('requires a non-blank statement', () => {
      expect(hasUsableStatement('Consigna')).toBe(true);
      expect(hasUsableStatement('   ')).toBe(false);
      expect(hasUsableStatement('')).toBe(false);
      expect(hasUsableStatement(null)).toBe(false);
      expect(hasUsableStatement(undefined)).toBe(false);
    });
  });

  describe('httpStatus', () => {
    it('extracts the status from an intercepted API problem', () => {
      const error = new ApiError(
        {
          type: '/problems/challenge-not-found',
          title: 'Challenge not found',
          status: 404,
          detail: 'The challenge has not been prepared.',
          instance: '/practical-challenge/challenges/challenge-1',
          requestId: 'request-1',
        },
        'challenge-not-found',
      );

      expect(httpStatus(error)).toBe(404);
    });

    it('extracts a numeric status from an error-like value', () => {
      expect(httpStatus({ status: 404 })).toBe(404);
      expect(httpStatus({ status: 'oops' })).toBeUndefined();
      expect(httpStatus(undefined)).toBeUndefined();
      expect(httpStatus(null)).toBeUndefined();
    });
  });

  describe('resolveWorkspaceState', () => {
    it('reports an invalid notice when the opening identifiers are not valid', () => {
      expect(resolveWorkspaceState(validInput({ hasValidNotice: false }))).toBe('invalid-notice');
    });

    it('reports mobile before loading so no workspace is shown', () => {
      expect(resolveWorkspaceState(validInput({ isDesktop: false }))).toBe('mobile');
    });

    it('reports loading while either resource is loading', () => {
      expect(resolveWorkspaceState(validInput({ attemptLoading: true }))).toBe('loading');
      expect(resolveWorkspaceState(validInput({ challengeLoading: true }))).toBe('loading');
      expect(resolveWorkspaceState(validInput({ filesLoading: true }))).toBe('loading');
    });

    it('reports loading while the workspace files are not resolved yet', () => {
      expect(resolveWorkspaceState(validInput({ filesPresent: false }))).toBe('loading');
    });

    it('reports attempt-not-found on a 404 from the attempt resource', () => {
      expect(resolveWorkspaceState(validInput({ attemptStatus: 404, attemptPresent: false }))).toBe(
        'attempt-not-found',
      );
    });

    it('reports challenge-not-found on a 404 from the challenge resource', () => {
      expect(
        resolveWorkspaceState(validInput({ challengeStatus: 404, challengePresent: false })),
      ).toBe('challenge-not-found');
    });

    it('reports a transient error on any other failure', () => {
      expect(resolveWorkspaceState(validInput({ attemptStatus: 500 }))).toBe('error');
      expect(resolveWorkspaceState(validInput({ challengeStatus: 503 }))).toBe('error');
      expect(resolveWorkspaceState(validInput({ filesStatus: 500 }))).toBe('error');
    });

    it('treats a 404 on the workspace files as an empty project', () => {
      expect(resolveWorkspaceState(validInput({ filesStatus: 404, filesPresent: false }))).toBe(
        'ready',
      );
    });

    it('reports an inconsistent notice when the challenge does not match', () => {
      expect(resolveWorkspaceState(validInput({ challengeMatches: false }))).toBe('invalid-notice');
    });

    it('reports incomplete content when the modality or language is missing', () => {
      expect(resolveWorkspaceState(validInput({ modalityDefined: false }))).toBe('incomplete');
      expect(resolveWorkspaceState(validInput({ languageDefined: false }))).toBe('incomplete');
    });

    it('opens a challenge without a statement because the template README carries it', () => {
      expect(resolveWorkspaceState(validInput({ statement: '   ' }))).toBe('ready');
      expect(resolveWorkspaceState(validInput({ statement: null }))).toBe('ready');
    });

    it('reports an unsupported modality when the workspace cannot host it', () => {
      expect(resolveWorkspaceState(validInput({ modalitySupported: false }))).toBe(
        'unsupported-modality',
      );
    });

    it('reports ready when every input is satisfied', () => {
      expect(resolveWorkspaceState(validInput())).toBe('ready');
    });
  });

  describe('resolveEvaluationState', () => {
    /**
     * Builds an idle evaluation input, overridable per test.
     * @param overrides input fields to override
     * @returns the evaluation input
     */
    const evaluationInput = (
      overrides: Partial<EvaluationStateInput> = {},
    ): EvaluationStateInput => ({
      hasResult: false,
      status: undefined,
      errored: false,
      notFound: false,
      exhausted: false,
      ...overrides,
    });

    it('reports idle while no result has been requested or loaded', () => {
      expect(resolveEvaluationState(evaluationInput())).toBe('idle');
    });

    it('reports evaluating while the runner has not answered yet', () => {
      expect(
        resolveEvaluationState(
          evaluationInput({ hasResult: true, status: EvaluationStatus.PartialPending }),
        ),
      ).toBe('evaluating');
    });

    it('reports evaluated once a final status arrives', () => {
      expect(
        resolveEvaluationState(
          evaluationInput({ hasResult: true, status: EvaluationStatus.Completed }),
        ),
      ).toBe('evaluated');
      expect(
        resolveEvaluationState(
          evaluationInput({ hasResult: true, status: EvaluationStatus.NoCompile }),
        ),
      ).toBe('evaluated');
      expect(
        resolveEvaluationState(
          evaluationInput({ hasResult: true, status: EvaluationStatus.Error }),
        ),
      ).toBe('evaluated');
    });

    it('keeps evaluating on a transient read failure so it can be retried', () => {
      expect(resolveEvaluationState(evaluationInput({ errored: true }))).toBe('evaluating');
    });

    it('keeps evaluating while the attempt has no correction yet', () => {
      expect(resolveEvaluationState(evaluationInput({ notFound: true }))).toBe('evaluating');
    });

    it('reports unavailable only once the retries are exhausted', () => {
      expect(resolveEvaluationState(evaluationInput({ errored: true, exhausted: true }))).toBe(
        'unavailable',
      );
      expect(resolveEvaluationState(evaluationInput({ notFound: true, exhausted: true }))).toBe(
        'unavailable',
      );
      expect(
        resolveEvaluationState(
          evaluationInput({
            hasResult: true,
            status: EvaluationStatus.PartialPending,
            exhausted: true,
          }),
        ),
      ).toBe('unavailable');
    });

    it('keeps presenting the known result even if a later poll fails', () => {
      expect(
        resolveEvaluationState(
          evaluationInput({ hasResult: true, status: EvaluationStatus.Completed, errored: true }),
        ),
      ).toBe('evaluated');
      expect(
        resolveEvaluationState(
          evaluationInput({
            hasResult: true,
            status: EvaluationStatus.Completed,
            errored: true,
            exhausted: true,
          }),
        ),
      ).toBe('evaluated');
    });
  });
});
