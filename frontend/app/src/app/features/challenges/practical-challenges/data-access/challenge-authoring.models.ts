/**
 * Domain models for the professor authoring flow (el equipo del módulo): editing the statement
 * and the template content of a practical challenge imported from Motor.
 *
 * Like the attempt-workspace models, these mirror the raw camelCase DTOs of the
 * `tpi-practical-challenge` microservice and are intentionally NOT wrapped in
 * the standard `ApiResponse`/`PaginatedResponse` envelopes.
 */

import { HttpErrorResponse } from '@angular/common/http';
import { ApiError } from '../../../../core/models/problem-details.model';
import { PracticalChallengeDetail, WorkspaceFileDto } from './practical-challenges.models';

/**
 * Body of `PATCH /challenges/{id}`: edits the statement of a challenge. The
 * statement is the source of truth of the `consigna.md` file, which the backend
 * re-derives on the template.
 */
export interface PracticalChallengeUpdateRequest {
  readonly statement: string;
}

/**
 * Body of `POST /challenges/{id}/template/sync`: commits the professor content
 * and removes the given paths. A deletion is a normal commit, so the removed
 * content stays in the branch history.
 */
export interface TemplateSyncRequest {
  readonly files: readonly WorkspaceFileDto[];
  readonly deletedPaths?: readonly string[];
  /** Refs the editor observed when it loaded the template; the backend rejects a stale save. */
  readonly expectedRefs: readonly TemplateRefExpectation[];
  /** Continuation of the same save after its fresh validation finishes. */
  readonly operationId?: string;
  /** Message the professor wrote for this save. It is required and travels only in the body. */
  readonly commitMessage: string;
}

/** A save has started its own execution; no template content has been committed. */
export interface TemplateSavePending {
  readonly operationId: string;
  readonly validationId: string;
}

/**
 * One branch the editor observed, with the commit it loaded. A null `sha` means the branch did
 * not exist when the template was loaded.
 */
export interface TemplateRefExpectation {
  readonly ref: string;
  readonly sha: string | null;
}

/**
 * Template files read together with the refs they were served at. The editor installs both as
 * one baseline: a save is only valid over the commits whose files the editor actually holds.
 */
export interface TemplateBaselineRead {
  readonly files: WorkspaceFileDto[];
  readonly refs: readonly TemplateRefExpectation[];
}

/**
 * Readiness of the authoring content of a challenge, matching
 * `ChallengeContentStatusResponse`. `missing` names every piece that is still
 * required, so the editor can tell the professor what is left.
 */
export interface ChallengeContentStatus {
  readonly complete: boolean;
  readonly missing: readonly string[];
}

/**
 * State of the run of the hidden tests against the original, buggy code of a bug-fixing
 * challenge. Attempts open only when it is `READY`.
 */
export type BugFixBaselineStatus = 'PENDING' | 'READY' | 'INVALID' | 'FAILED';

/**
 * Last run of the hidden tests against the original code of a bug-fixing challenge
 * (`GET /challenges/{id}/bug-fix-baseline`). The tests that fail there are the ones the
 * student has to make pass. Wire keys are snake_case; the case-converter interceptor maps them.
 */
export interface BugFixBaseline {
  readonly baselineId: string;
  readonly status: BugFixBaselineStatus;
  readonly templateCommitSha: string;
  readonly testsCommitSha: string | null;
  readonly failingTests: readonly string[];
  readonly passingTests: readonly string[];
  readonly reason: string | null;
  readonly errorCode?: string | null;
  readonly requestedAt: string;
  readonly completedAt: string | null;
}

/** Where the tests of a preview come from: the saved private tests, or the submitted draft. */
export type BugFixPreviewTestSource = 'saved' | 'draft';

/** Failed and passed tests of one visibility in a preview. */
export interface BugFixTestOutcome {
  readonly failing: readonly string[];
  readonly passing: readonly string[];
}

/**
 * Result of a draft preview (`POST|GET /challenges/{id}/bug-fix-baseline/previews`). Wire keys are
 * snake_case; the case-converter interceptor maps them. `visibleTests` and `privateTests` split the
 * executed tests: only a failing private test shows that the bug is detected. `snapshotDigest`
 * identifies the exact files the result refers to.
 */
export interface BugFixPreview {
  readonly previewId: string;
  readonly status: BugFixBaselineStatus;
  readonly testSource?: BugFixPreviewTestSource;
  readonly snapshotDigest?: string | null;
  readonly failingTests: readonly string[];
  readonly passingTests: readonly string[];
  readonly visibleTests?: BugFixTestOutcome;
  readonly privateTests?: BugFixTestOutcome;
  readonly reason: string | null;
  readonly errorCode?: string | null;
  readonly requestedAt: string;
  readonly completedAt: string | null;
}

/**
 * State of the run of the hidden regression tests against the starter of a refactoring challenge.
 * `READY` means every test passes and the metrics were computed, so attempts are allowed.
 */
export type RefactoringBaselineStatus = 'PENDING' | 'READY' | 'INVALID' | 'FAILED';

/** Stable reason category of a terminal baseline, derived by the backend. */
export type RefactoringBaselineReasonCategory =
  | 'OMITTED_TESTS'
  | 'TESTS_FAILED'
  | 'COMPILATION_FAILED'
  | 'TIMEOUT'
  | 'SANDBOX_FAILURE'
  | 'METRICS_UNAVAILABLE'
  | 'MISSING_TESTS'
  | 'INVALID_POLICY'
  | 'INVALID_TEMPLATE'
  | 'OTHER';

/**
 * Deterministic Java maintainability metrics of a source tree, as `RefactoringMetricsResponse`
 * reports them. Scores are 0-100 (higher is better); the counts explain them.
 */
export interface RefactoringMetrics {
  readonly complexityScore: number;
  readonly styleScore: number;
  readonly cyclomaticComplexity: number;
  readonly maxNestingDepth: number;
  readonly complexityIssueCount: number;
  readonly styleIssueCount: number;
}

/**
 * Last run of the hidden regression suite against the starter of a refactoring challenge
 * (`GET /challenges/{id}/refactoring-baseline`). The frozen metrics are the baseline the student
 * has to improve without breaking behavior.
 */
export interface RefactoringBaseline {
  readonly baselineId: string;
  readonly status: RefactoringBaselineStatus;
  readonly templateCommitSha: string;
  readonly testsCommitSha: string | null;
  /** Starter identity hash; absent on a pre-source-hash response. */
  readonly sourceHash?: string | null;
  /** Language of the starter; absent on a pre-source-hash response. */
  readonly language?: string | null;
  readonly failingTests: readonly string[];
  readonly passingTests: readonly string[];
  readonly metrics: RefactoringMetrics | null;
  readonly reason: string | null;
  /** Stable terminal category; absent on older responses and while the run is not terminal. */
  readonly reasonCategory?: RefactoringBaselineReasonCategory | null;
  readonly requestedAt: string;
  readonly completedAt: string | null;
}

/**
 * Preview of the professor's unsaved refactoring draft. It never changes the stored baseline or the
 * attempt gate, and reports the draft metrics against the frozen baseline and policy thresholds.
 */
export interface RefactoringPreview {
  readonly errorCode?: string | null;
  readonly previewId: string;
  readonly status: RefactoringBaselineStatus;
  readonly metrics: RefactoringMetrics | null;
  readonly baselineMetrics: RefactoringMetrics | null;
  readonly complexityImprovementPct: number | null;
  readonly styleRegressionPct: number | null;
  readonly minComplexityImprovementPct: number | null;
  readonly maxStyleRegressionPct: number | null;
  readonly failingTests: readonly string[];
  readonly passingTests: readonly string[];
  readonly reason: string | null;
  readonly requestedAt: string;
  readonly completedAt: string | null;
}

/**
 * Lifecycle of the GitHub repository behind a challenge (contract C2). The
 * backend only reports it when asynchronous provisioning is enabled; a missing
 * value always means `READY`, so every consumer treats absence as READY.
 */
export type ChallengeProvisioningStatus = 'PROVISIONING' | 'READY' | 'FAILED';

/**
 * Origin of the template files the editor was seeded with: the immutable base
 * template snapshot while the repository is being created, or the repository.
 */
export type TemplateSource = 'SNAPSHOT' | 'REPOSITORY';

/**
 * Provisioning fields the challenge endpoints add while the repository is created in the
 * background. Both can be absent (legacy challenges): that means READY.
 */
export interface ChallengeProvisioningFields {
  readonly provisioningStatus?: ChallengeProvisioningStatus | null;
  readonly provisioningErrorCode?: string | null;
}

/**
 * Detail of a practical challenge as returned by the challenge endpoints. It is
 * the same contract the attempt workspace reads, plus the optional provisioning
 * fields of the instant-workspace contract.
 */
export type PracticalChallengeResponse = PracticalChallengeDetail & ChallengeProvisioningFields;

/**
 * Body of `GET /challenges/{id}/provisioning-status` and of
 * `POST /challenges/{id}/provisioning/retry`. `baselineMatches` stays null until
 * READY and is only a hint: the editor compares the real repository content.
 */
export interface ChallengeProvisioningStatusResponse {
  readonly challengeId: string;
  readonly status: ChallengeProvisioningStatus;
  readonly retryable: boolean;
  readonly errorCode: string | null;
  readonly baselineMatches: boolean | null;
  readonly updatedAt: string;
}

/**
 * Provisioning state the editor learnt from a source other than the polling
 * endpoint (create response, challenge detail, template headers).
 */
export interface ChallengeProvisioningHint {
  readonly challengeId: string;
  readonly status: ChallengeProvisioningStatus;
  readonly errorCode: string | null;
}

/** Problem type slug the backend answers with while the repository is being created. */
export const CHALLENGE_PROVISIONING_PROBLEM = 'challenge-provisioning';

/** `code` of the same refusal when the body carries no usable `type`. */
export const CHALLENGE_PROVISIONING_CODE = 'PRACTICAL_CHALLENGE_PROVISIONING';

/** Problem type slug of a template sync whose expected refs are not the current ones. */
export const TEMPLATE_REPOSITORY_CONFLICT_PROBLEM = 'repository-conflict';

/** `code` of the same refusal when the body carries no usable `type`. */
export const TEMPLATE_REPOSITORY_CONFLICT_CODE = 'PRACTICAL_REPOSITORY_CONFLICT';

/**
 * Whether a failed read is the transient "repository still being created" refusal: a 409 whose
 * problem `type` ends in `challenge-provisioning` (or whose `code` is the provisioning one). The
 * error may be the `ApiError` produced by the auth interceptor or a raw `HttpErrorResponse`.
 */
export function isChallengeProvisioningError(error: unknown): boolean {
  const matches = (type: unknown, code: unknown): boolean =>
    (typeof type === 'string' && type.endsWith(CHALLENGE_PROVISIONING_PROBLEM)) ||
    code === CHALLENGE_PROVISIONING_CODE;
  if (error instanceof ApiError) {
    return error.problem.status === 409 && matches(error.problem.type, error.problem.code);
  }
  if (error instanceof HttpErrorResponse) {
    const body = (error.error ?? {}) as { type?: unknown; code?: unknown };
    return error.status === 409 && matches(body.type, body.code);
  }
  return false;
}
