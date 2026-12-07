/**
 * Models of the retest of the submitted attempts of a practical challenge (el equipo del módulo).
 *
 * The wire is snake_case and the case converter interceptor turns it into the camelCase used here, so these
 * interfaces mirror the backend DTOs field by field (`docs/app_doc/challenge-retest.md` in the backend repo).
 */

/** Who owns the grade of an attempt, which decides how a retest grades it again. */
export type RetestGradingKind = 'ENGINE' | 'PLAN' | 'FIRST';

/** What happens to the scores the AI evaluator already gave to an attempt graded by a plan. */
export type RetestLlmPolicy = 'KEEP' | 'REINFER_CHANGED';

/** Which rubric the attempts are graded with. */
export type RetestRubricMode = 'PINNED' | 'CURRENT';

/** Why an attempt was not run, did not finish or was not applied. */
export type RetestReasonCode =
  | 'ADJUSTED_BY_PROFESSOR'
  | 'NOT_GRADED'
  | 'UNSUPPORTED_GRADING'
  | 'BASELINE_NOT_READY'
  | 'STILL_EVALUATING'
  | 'NOT_A_REPOSITORY_ATTEMPT'
  | 'DISPATCH_FAILED'
  | 'RUN_FAILED'
  | 'COURSE_CLOSED'
  | 'GRADE_CHANGED'
  | 'MINIMUMS_NOT_MET'
  | 'AI_UNAVAILABLE'
  | 'ADJUSTMENT_REFUSED';

/** Where an attempt is in its life inside a batch. */
export type RetestItemStatus =
  | 'QUEUED'
  | 'CLAIMED'
  | 'DISPATCHED'
  | 'SKIPPED'
  | 'FAILED'
  | 'UNCHANGED'
  | 'APPLIED'
  | 'SUPERSEDED'
  | 'EXCLUDED'
  | 'CONFLICT'
  | 'GRADED';

/** How a grade would move if the retest were applied. */
export type RetestChange = 'UP' | 'DOWN' | 'SAME' | 'NEW' | 'UNKNOWN';

/** Where the reinference of the AI criteria of an attempt graded by a plan stands. */
export type RetestAiState = 'AWAITING_AUTHORIZATION' | 'RUNNING' | 'READY' | 'UNAVAILABLE';

/** State of the re-correction run of an attempt. */
export type RetestRunStatus = 'PENDING' | 'COMPLETED' | 'NO_COMPILE' | 'ERROR';

/**
 * Where an attempt of a batch stands for the professor who watches it (backend `stage`). It is the classification
 * the summary counts, so a row and the counts above it never disagree.
 */
export type RetestItemStage =
  | 'WAITING'
  | 'RUNNING'
  | 'AWAITING_AI'
  | 'READY'
  | 'FIRST_GRADED'
  | 'FAILED'
  | 'SKIPPED'
  | 'SETTLED';

/**
 * Where a whole batch stands, in the order the professor lives it: the attempts run, the AI scores the ones that need
 * it (it starts by itself), the grades are reviewed and confirmed.
 */
export type RetestBatchPhase = 'RUNNING' | 'AWAITING_AI' | 'AI_RUNNING' | 'READY' | 'CONFIRMED';

/** One submitted attempt of the challenge, with what decides whether it can run again. */
export interface RetestCandidate {
  readonly attemptId: string;
  readonly studentId: string | null;
  readonly gradingKind: RetestGradingKind;
  readonly courseCohortId: string | null;
  readonly submittedSha: string;
  readonly testsShaUsed: string | null;
  readonly currentQuality: number | null;
  readonly currentRevision: number;
  /** Graded with other tests than the ones the challenge has now. */
  readonly outdated: boolean;
  readonly eligible: boolean;
  readonly skipReason: RetestReasonCode | null;
  /** Graded with another rubric than the one the challenge has now. */
  readonly rubricOutdated: boolean;
  /** Position of the attempt among the submissions of its student, when the backend knows it. */
  readonly attemptOrdinal?: number | null;
  /** When the attempt was submitted, ISO-8601, when the backend sends it. */
  readonly submittedAt?: string | null;
  /** Whether this attempt is the one that counts for the grade, when the backend knows it. */
  readonly countsForGrade?: boolean | null;
}

/** Answer of the list of candidates. */
export interface RetestCandidatesResponse {
  readonly candidates: readonly RetestCandidate[];
}

/** Answer of the list of batches: their headers, newest first, without attempts. */
export interface RetestBatchesResponse {
  readonly batches: readonly RetestBatch[];
}

/** Body that asks for a batch. Without `attemptIds` the batch takes every eligible outdated attempt. */
export interface CreateRetestRequest {
  readonly attemptIds?: readonly string[];
  /** Optional: when it is empty the backend writes "Revision N published". */
  readonly reason?: string;
}

/**
 * What a retest of the challenge would do, decided by the system before the professor asks for it. Asking for the
 * batch authorizes the AI spend up to `maxAiCalls`.
 */
export interface RetestPlan {
  /** The revision the challenge has published now, or null when it has none. */
  readonly publishedRevision: number | null;
  /** Submitted attempts graded with a revision older than the published one. */
  readonly outdated: number;
  /** Attempts that run again only in the sandbox. */
  readonly sandboxOnly: number;
  /** Attempts whose AI criteria may need to be scored again if the test results change. */
  readonly mayNeedAi: number;
  /** The most calls to the AI evaluator the batch can make. */
  readonly maxAiCalls: number;
  /** Attempts left out, by the reason code, as the backend counts them. */
  readonly skippedByReason: Readonly<Record<string, number>>;
}

/** What the batch counts, so the professor sees the effect before anything changes. */
export interface RetestSummary {
  readonly total: number;
  readonly waiting: number;
  readonly running: number;
  readonly ready: number;
  readonly rising: number;
  readonly falling: number;
  readonly unchanged: number;
  readonly noLongerCompiling: number;
  readonly failed: number;
  readonly skipped: number;
  readonly firstGraded: number;
  /** Attempts whose AI criteria wait for the professor to authorize the spend. */
  readonly awaitingAi: number;
  /** How many calls to the AI evaluator those attempts take in all. */
  readonly aiCalls: number;
  /** Nothing is waiting or running, so the batch can be confirmed. */
  readonly finished: boolean;
  /** Confirmed attempts whose grade was applied, once the backend counts outcomes. */
  readonly applied?: number;
  /** Confirmed attempts that kept their grade, once the backend counts outcomes. */
  readonly unchangedConfirmed?: number;
  /** Confirmed attempts left out by the professor, once the backend counts outcomes. */
  readonly excluded?: number;
  /** Confirmed attempts that changed while the batch was confirmed. */
  readonly superseded?: number;
  /** Confirmed attempts whose grade could not be applied. */
  readonly conflict?: number;
}

/** What a confirmed batch did, counted from its items or from the summary when it carries them. */
export interface RetestOutcomes {
  readonly applied: number;
  readonly unchanged: number;
  readonly excluded: number;
  readonly superseded: number;
  readonly conflict: number;
}

/** One attempt of a batch. */
export interface RetestItem {
  readonly attemptId: string;
  readonly gradingKind: RetestGradingKind;
  readonly status: RetestItemStatus;
  /** Where the attempt stands; absent from a backend that predates it, then derived by `stageOf`. */
  readonly stage?: RetestItemStage | null;
  readonly reasonCode: RetestReasonCode | null;
  readonly previousQuality: number | null;
  readonly previousRevision: number | null;
  readonly runStatus: RetestRunStatus | null;
  readonly proposedQuality: number | null;
  readonly change: RetestChange;
  readonly regradeId: string | null;
  readonly adjustmentId: string | null;
  readonly aiState: RetestAiState | null;
  readonly aiCalls: number | null;
  /** Why it failed or was left out, when the backend has a bounded explanation. */
  readonly failureDetail: string | null;
  /** Position of the attempt among the submissions of its student, when the backend knows it. */
  readonly attemptOrdinal?: number | null;
  /** When the attempt was submitted, ISO-8601, when the backend sends it. */
  readonly submittedAt?: string | null;
  /** Whether this attempt is the one that counts for the grade, when the backend knows it. */
  readonly countsForGrade?: boolean | null;
}

/** A batch, with its summary and attempts once it was asked for. */
export interface RetestBatch {
  readonly batchId: string;
  readonly challengeId: string;
  readonly testsSha: string;
  readonly reason: string;
  readonly llmPolicy: RetestLlmPolicy;
  readonly rubricMode: RetestRubricMode;
  readonly requestedByUserId: string;
  readonly requestedAt: string;
  readonly confirmedByUserId: string | null;
  readonly confirmedAt: string | null;
  readonly summary: RetestSummary | null;
  readonly items: readonly RetestItem[] | null;
}

/** Body that confirms a batch, leaving some attempts out. */
export interface ConfirmRetestRequest {
  readonly excludedAttemptIds: readonly string[];
}

/** What a student may know about the revisions of a grade: that they happened, when and how many. */
export interface GradeReview {
  readonly reviewed: boolean;
  readonly reviewedAt: string | null;
  readonly reasonKind: GradeReviewReason | null;
  readonly reviewCount: number;
}

/** Why the grade was revised. */
export type GradeReviewReason = 'TESTS_CHANGED' | 'RUBRIC_CHANGED';

/** The reasons a candidate is skipped that the professor can still fix, so the screen offers the way out. */
export const RETRYABLE_SKIP_REASONS: readonly RetestReasonCode[] = [
  'BASELINE_NOT_READY',
  'STILL_EVALUATING',
];

/**
 * Tells whether an attempt can be chosen for a batch.
 * @param candidate the attempt
 * @returns true when the backend accepts it
 */
export const isSelectable = (candidate: RetestCandidate): boolean => candidate.eligible;

/**
 * Tells whether an attempt belongs to the default selection: eligible and graded with older tests or rubric.
 * @param candidate the attempt
 * @param includeRubric whether a rubric that is behind also counts, as with the current rubric mode
 * @returns true when "select all outdated" takes it
 */
export const isOutdated = (candidate: RetestCandidate, includeRubric: boolean): boolean =>
  candidate.eligible && (candidate.outdated || (includeRubric && candidate.rubricOutdated));

/**
 * Tells whether a failed item can be sent back to the queue: only a transient failure changes with a retry.
 * @param item the item of a batch
 * @returns true when the backend accepts a retry
 */
export const canRetry = (item: RetestItem): boolean =>
  item.status === 'FAILED' &&
  (item.reasonCode === 'DISPATCH_FAILED' ||
    item.reasonCode === 'RUN_FAILED' ||
    item.reasonCode === 'AI_UNAVAILABLE');

/**
 * Tells whether some attempt of the batch still waits for the AI evaluator to score it. Nothing is asked of the
 * professor: asking for the batch already authorized the spend, the AI starts by itself.
 * @param batch the batch
 * @returns true when at least one attempt waits for the AI
 */
export const awaitsAiAuthorization = (batch: RetestBatch): boolean =>
  (batch.summary?.awaitingAi ?? 0) > 0;

/**
 * Tells whether the professor can confirm the batch now.
 *
 * The backend may omit `confirmed_at` when it is null (its DTO uses `NON_NULL`), so this comparison is
 * loose on purpose: both `null` and `undefined` mean the batch is still open.
 * @param batch the batch
 * @returns true when it finished, nothing waits for the AI and it was not confirmed yet
 */
export const canConfirm = (batch: RetestBatch): boolean =>
  batch.confirmedAt == null &&
  batch.summary?.finished === true &&
  !awaitsAiAuthorization(batch) &&
  phaseOf(batch) === 'READY';

/**
 * Tells whether the screen has to keep reading the batch: attempts are still running, or the AI is about to score
 * or is scoring them.
 *
 * `confirmed_at` can arrive absent instead of null (the backend omits null header fields), so the check is
 * loose on purpose.
 * @param batch the batch
 * @returns true while something can still change by itself
 */
export const isInProgress = (batch: RetestBatch): boolean => {
  const phase = phaseOf(batch);
  return phase === 'RUNNING' || phase === 'AWAITING_AI' || phase === 'AI_RUNNING';
};

/**
 * Tells where an attempt of a batch stands. The backend sends it (`stage`); an older backend does not, so the same
 * classification is derived from the status, the run and the reinference.
 * @param item the attempt of the batch
 * @returns its stage
 */
export const stageOf = (item: RetestItem): RetestItemStage => {
  if (item.stage != null) {
    return item.stage;
  }
  switch (item.status) {
    case 'QUEUED':
    case 'CLAIMED':
      return 'WAITING';
    case 'SKIPPED':
      return 'SKIPPED';
    case 'FAILED':
      return 'FAILED';
    case 'GRADED':
      return 'FIRST_GRADED';
    case 'DISPATCHED':
      return dispatchedStage(item);
    default:
      return 'SETTLED';
  }
};

const dispatchedStage = (item: RetestItem): RetestItemStage => {
  if (item.aiState === 'AWAITING_AUTHORIZATION') {
    return 'AWAITING_AI';
  }
  if (item.aiState === 'RUNNING') {
    return 'RUNNING';
  }
  if (
    item.aiState === 'UNAVAILABLE' ||
    item.runStatus === 'ERROR' ||
    item.runStatus === 'NO_COMPILE'
  ) {
    return 'FAILED';
  }
  if (item.proposedQuality != null) {
    return item.gradingKind === 'FIRST' ? 'FIRST_GRADED' : 'READY';
  }
  return item.runStatus === 'COMPLETED' ? 'FAILED' : 'RUNNING';
};

/**
 * Tells where the whole batch stands. Without a summary yet (the answer to the request) it is still running.
 * @param batch the batch
 * @returns its phase
 */
export const phaseOf = (batch: RetestBatch): RetestBatchPhase => {
  if (batch.confirmedAt != null) {
    return 'CONFIRMED';
  }
  const summary = batch.summary;
  if (summary == null) {
    return 'RUNNING';
  }
  const aiRunning = (batch.items ?? []).some(item => item.aiState === 'RUNNING');
  if (summary.waiting > 0 || summary.running > 0) {
    return aiRunning && summary.waiting === 0 ? 'AI_RUNNING' : 'RUNNING';
  }
  if (summary.awaitingAi > 0) {
    return 'AWAITING_AI';
  }
  return aiRunning ? 'AI_RUNNING' : 'READY';
};

/** How far the attempts of a batch got: the ones that no longer wait for a runner or a result, out of all. */
export interface RetestProgress {
  readonly done: number;
  readonly total: number;
}

/**
 * Counts how many attempts of a batch already have an outcome, for the progress the professor watches.
 * @param batch the batch
 * @returns the attempts with an outcome and the total, both zero while the batch has no summary
 */
export const progressOf = (batch: RetestBatch): RetestProgress => {
  const summary = batch.summary;
  if (summary == null) {
    return { done: 0, total: 0 };
  }
  return {
    done: Math.max(0, summary.total - summary.waiting - summary.running),
    total: summary.total,
  };
};

/**
 * Counts what a confirmed batch did, so the screen says the truth when nothing changed.
 *
 * The counts come from the item outcomes. A backend that already sends the confirmed counters in the summary
 * (`applied`, `excluded`, `superseded`, `conflict`) is trusted instead, which covers a list read without items.
 * @param batch the batch
 * @returns how many attempts were applied, unchanged, excluded, superseded or in conflict
 */
export const outcomesOf = (batch: RetestBatch): RetestOutcomes => {
  const summary = batch.summary;
  if (
    summary != null &&
    (summary.applied !== undefined ||
      summary.unchangedConfirmed !== undefined ||
      summary.excluded !== undefined ||
      summary.superseded !== undefined ||
      summary.conflict !== undefined)
  ) {
    return {
      applied: summary.applied ?? 0,
      unchanged: summary.unchangedConfirmed ?? summary.unchanged ?? 0,
      excluded: summary.excluded ?? 0,
      superseded: summary.superseded ?? 0,
      conflict: summary.conflict ?? 0,
    };
  }
  if (batch.items != null) {
    const counts = { applied: 0, unchanged: 0, excluded: 0, superseded: 0, conflict: 0 };
    for (const item of batch.items) {
      switch (item.status) {
        case 'APPLIED':
          counts.applied += 1;
          break;
        case 'UNCHANGED':
          counts.unchanged += 1;
          break;
        case 'EXCLUDED':
          counts.excluded += 1;
          break;
        case 'SUPERSEDED':
          counts.superseded += 1;
          break;
        case 'CONFLICT':
          counts.conflict += 1;
          break;
      }
    }
    return counts;
  }
  return {
    applied: summary?.applied ?? 0,
    unchanged: summary?.unchangedConfirmed ?? summary?.unchanged ?? 0,
    excluded: summary?.excluded ?? 0,
    superseded: summary?.superseded ?? 0,
    conflict: summary?.conflict ?? 0,
  };
};

/**
 * Fills the nullable fields of a batch item, which the backend omits when they are null.
 * @param item the item as it arrived
 * @returns the same item with `null` in every nullable field that was missing
 */
export const normalizeRetestItem = (item: RetestItem): RetestItem => ({
  ...item,
  stage: item.stage ?? null,
  reasonCode: item.reasonCode ?? null,
  previousQuality: item.previousQuality ?? null,
  previousRevision: item.previousRevision ?? null,
  runStatus: item.runStatus ?? null,
  proposedQuality: item.proposedQuality ?? null,
  change: item.change ?? 'UNKNOWN',
  regradeId: item.regradeId ?? null,
  adjustmentId: item.adjustmentId ?? null,
  aiState: item.aiState ?? null,
  aiCalls: item.aiCalls ?? null,
  failureDetail: item.failureDetail ?? null,
  attemptOrdinal: item.attemptOrdinal ?? null,
  submittedAt: item.submittedAt ?? null,
  countsForGrade: item.countsForGrade ?? null,
});

/**
 * Fills the nullable fields of a batch header, which the backend omits when they are null.
 * @param batch the batch as it arrived
 * @returns the same batch with `null` instead of a missing `confirmed_at`, `confirmed_by_user_id`, summary or items
 */
export const normalizeRetestBatch = (batch: RetestBatch): RetestBatch => ({
  ...batch,
  confirmedByUserId: batch.confirmedByUserId ?? null,
  confirmedAt: batch.confirmedAt ?? null,
  summary: batch.summary ?? null,
  items: batch.items == null ? null : batch.items.map(normalizeRetestItem),
});

/**
 * Fills the nullable fields of a candidate, which the backend omits when they are null.
 * @param candidate the candidate as it arrived
 * @returns the same candidate with `null` in every nullable field that was missing
 */
export const normalizeRetestCandidate = (candidate: RetestCandidate): RetestCandidate => ({
  ...candidate,
  studentId: candidate.studentId ?? null,
  courseCohortId: candidate.courseCohortId ?? null,
  testsShaUsed: candidate.testsShaUsed ?? null,
  currentQuality: candidate.currentQuality ?? null,
  skipReason: candidate.skipReason ?? null,
  attemptOrdinal: candidate.attemptOrdinal ?? null,
  submittedAt: candidate.submittedAt ?? null,
  countsForGrade: candidate.countsForGrade ?? null,
});

/**
 * Fills the fields of a retest plan that the backend omits when they are null or empty.
 * @param plan the plan as it arrived
 * @returns the same plan with `null`, zero or an empty map in every missing field
 */
export const normalizeRetestPlan = (plan: RetestPlan): RetestPlan => ({
  publishedRevision: plan.publishedRevision ?? null,
  outdated: plan.outdated ?? 0,
  sandboxOnly: plan.sandboxOnly ?? 0,
  mayNeedAi: plan.mayNeedAi ?? 0,
  maxAiCalls: plan.maxAiCalls ?? 0,
  skippedByReason: plan.skippedByReason ?? {},
});

/** Where the open batch of a challenge stands, as the course overview reads it. */
export type CohortRetestPhase = 'RUNNING' | 'AWAITING_AI' | 'READY';

/** What the retest of one challenge looks like from the list of the course. */
export interface CohortRetestEntry {
  readonly challengeId: string;
  /** The revision the challenge has published, or null when it has none. */
  readonly publishedRevision: number | null;
  /** Submitted attempts of the course graded with an older revision. */
  readonly outdated: number;
  /** The batch that was not confirmed yet, if any. */
  readonly openBatchId: string | null;
  readonly openBatchPhase: CohortRetestPhase | null;
  /** Attempts of the open batch that already have an outcome, out of `total`. */
  readonly done: number;
  readonly total: number;
}

/** Answer of the retest overview of a course: one entry per challenge that has something to say. */
export interface CohortRetestOverview {
  readonly challenges: readonly CohortRetestEntry[];
}

/**
 * Fills the fields of an overview entry that the backend omits when they are null.
 * @param entry the entry as it arrived
 * @returns the same entry with `null` or zero in every missing field
 */
export const normalizeCohortRetestEntry = (entry: CohortRetestEntry): CohortRetestEntry => ({
  ...entry,
  publishedRevision: entry.publishedRevision ?? null,
  outdated: entry.outdated ?? 0,
  openBatchId: entry.openBatchId ?? null,
  openBatchPhase: entry.openBatchPhase ?? null,
  done: entry.done ?? 0,
  total: entry.total ?? 0,
});
