import { CourseCohortDetail } from '../../courses/data-access/cohort-detail.models';
import { ChallengeVariant } from '../practical-challenges/data-access/challenge-variants.models';
import { ChallengeType } from '../types/challenge-response';

/** Header of the tracked challenge, assembled from the catalogue and the owned versions. */
export interface TrackingChallenge {
  id: string;
  title: string | null;
  currentVersion: number | null;
  type: ChallengeType;
}

export interface TrackingContext {
  challengeId: string;
  cohortId: string;
}

/** Header metadata of a tracking screen, loaded once per `(challengeId, cohortId)`. */
export interface TrackingHeader {
  context: TrackingContext;
  challenge: TrackingChallenge;
  cohort: CourseCohortDetail;
}

/** Wire fields after the application's snake_case interceptor. */
export interface TrackingAttempt {
  attemptId: string;
  challengeId: string;
  studentId: string;
  courseId: string;
  attemptNumber: number | null;
  status: string;
  startedAt: string | null;
  submittedAt: string | null;
  completedAt: string | null;
  score: number | null;
  /** Score that counts after the retry penalty (el equipo del módulo-HU41); null when it does not apply. */
  effectiveScore: number | null;
  verdict: string | null;
  closureReason: string | null;
  /** Submission after the effective deadline (el equipo del módulo-HU33). */
  late: boolean;
  /** Variant of the pool the student drew (F4); equals `challengeId` when the challenge has no pool. */
  variantId?: string;
}

/** An attempt ran on a variant of its base: its variant id is not the base id. */
export function isVariantAttempt(
  attempt: Pick<TrackingAttempt, 'challengeId' | 'variantId'>,
): boolean {
  return !!attempt.variantId && attempt.variantId !== attempt.challengeId;
}

/**
 * The `GET` that lists every attempt of a challenge in a course, whoever made it: Motor's professor
 * view, which names the student of each attempt.
 * @param cohortId the course
 * @param challengeId the challenge
 * @returns the endpoint
 */
export const courseAttemptsEndpoint = (cohortId: string, challengeId: string): string =>
  `/engine-challenge/courses/${encodeURIComponent(cohortId)}/challenges/${encodeURIComponent(challengeId)}/attempts`;

/** Server-paged latest attempt per student of a challenge in a course. */
export const studentLatestAttemptsEndpoint = (cohortId: string, challengeId: string): string =>
  `/engine-challenge/courses/${encodeURIComponent(cohortId)}/challenges/${encodeURIComponent(challengeId)}/students/latest-attempts`;

/** Server-aggregated summary counts of students by latest attempt status. */
export const trackingSummaryEndpoint = (cohortId: string, challengeId: string): string =>
  `/engine-challenge/courses/${encodeURIComponent(cohortId)}/challenges/${encodeURIComponent(challengeId)}/attempts/summary`;

/** An item of that list; what Motor does not send is absent. */
export type CourseAttemptItem = Pick<TrackingAttempt, 'attemptId' | 'studentId' | 'status'> &
  Partial<
    Pick<
      TrackingAttempt,
      | 'attemptNumber'
      | 'startedAt'
      | 'submittedAt'
      | 'completedAt'
      | 'score'
      | 'effectiveScore'
      | 'verdict'
      | 'closureReason'
      | 'late'
      | 'variantId'
      | 'challengeId'
    >
  >;

/** One entry of `GET .../students/latest-attempts` (post snake_case converter). */
export interface StudentLatestAttemptItem {
  studentId: string;
  attemptCount: number;
  latestAttempt: CourseAttemptItem;
}

/** Wire body of `GET .../attempts/summary` (post snake_case converter). */
export interface EngineTrackingSummary {
  studentsWithAttempts: number;
  solving: number;
  pending: number;
  finished: number;
}

/** Summary card counts: engine buckets joined with the cohort's validated enrollment total. */
export interface TrackingSummary {
  total: number;
  solving: number;
  pending: number;
  finished: number;
  notStarted: number;
  other: number;
}

export const EMPTY_TRACKING_SUMMARY: TrackingSummary = {
  total: 0,
  solving: 0,
  pending: 0,
  finished: 0,
  notStarted: 0,
  other: 0,
};

/** Combines Motor's per-student attempt summary with the cohort's validated student count. */
export function combineTrackingSummary(
  engine: EngineTrackingSummary,
  enrolled: number,
): TrackingSummary {
  const safeEnrolled = Math.max(0, enrolled);
  const notStarted = Math.max(0, safeEnrolled - engine.studentsWithAttempts);
  const counted = engine.solving + engine.pending + engine.finished;
  const other = Math.max(0, engine.studentsWithAttempts - counted);
  return {
    total: safeEnrolled,
    solving: engine.solving,
    pending: engine.pending,
    finished: engine.finished,
    notStarted,
    other,
  };
}

/** Server sort keys accepted by Motor's `students/latest-attempts` endpoint. */
export type TrackingEngineSort = 'started_at_desc' | 'status' | 'score_desc' | 'score_asc';

/** Sort choices of the tracking table: `'name'` pages by Courses roster, the rest by Motor. */
export type TrackingSort = 'name' | TrackingEngineSort;

/** Query driving one server page of the submission tracking table. */
export interface TrackingPageQuery {
  readonly context: TrackingContext;
  /** Zero-based page index. */
  readonly page: number;
  readonly size: number;
  readonly search: string;
  readonly sort: TrackingSort;
  /** When true, omits students without attempts by paging directly on Motor. */
  readonly hideNotStarted: boolean;
  /** Optional latest-attempt statuses to keep; non-empty switches to the attempts view. */
  readonly statuses?: readonly string[];
}

/** One row of the tracking table: always one student with their latest attempt and total count. */
export interface TrackingRow {
  id: string;
  studentId: string;
  name: string | null;
  studentNumber: string | null;
  enrolled: boolean;
  attempt: TrackingAttempt | null;
  attemptCount: number;
}

/** One server page of the tracking table. */
export interface TrackingPage {
  readonly rows: TrackingRow[];
  readonly total: number;
  /** Pool rows of the tracked base, read only when a row's latest attempt ran on a variant. */
  readonly variantPool: readonly ChallengeVariant[] | null;
  /** True when a search in the attempts view matched more than 100 students and must be refined. */
  readonly tooBroad?: boolean;
}

/**
 * Whether the query is paged on Motor (`students/latest-attempts`) instead of Courses participants:
 * any non-name sort, hiding not-started students, or filtering by attempt status requires Motor.
 */
export function usesAttemptsView(
  query: Pick<TrackingPageQuery, 'sort' | 'hideNotStarted' | 'statuses'>,
): boolean {
  return query.sort !== 'name' || query.hideNotStarted || (query.statuses?.length ?? 0) > 0;
}

/** Normalizes a wire `CourseAttemptItem` into a full `TrackingAttempt` for the tracked context. */
export function toTrackingAttempt(
  context: TrackingContext,
  item: CourseAttemptItem,
): TrackingAttempt {
  return {
    attemptId: item.attemptId,
    challengeId: item.challengeId ?? context.challengeId,
    courseId: context.cohortId,
    studentId: item.studentId,
    attemptNumber: item.attemptNumber ?? null,
    status: item.status,
    startedAt: item.startedAt ?? null,
    submittedAt: item.submittedAt ?? null,
    completedAt: item.completedAt ?? null,
    score: item.score ?? null,
    effectiveScore: item.effectiveScore ?? null,
    verdict: item.verdict ?? null,
    closureReason: item.closureReason ?? null,
    late: item.late ?? false,
    variantId: item.variantId,
  };
}

export type TrackingState =
  | 'notStarted'
  | 'provisioning'
  | 'solving'
  | 'awaitingCorrection'
  | 'passed'
  | 'notPassed'
  | 'completed'
  | 'cancelled'
  | 'expired'
  | 'abandoned'
  | 'failed'
  | 'unknown';

export function trackingState(attempt: TrackingAttempt | null): TrackingState {
  if (!attempt) return 'notStarted';
  switch (attempt.status) {
    case 'PROVISIONING':
      return 'provisioning';
    case 'STARTED':
      return 'solving';
    case 'SUBMITTED':
    case 'EVALUATING':
    case 'PENDING_MANUAL':
      return 'awaitingCorrection';
    case 'COMPLETED':
      return attempt.verdict === 'PASSED'
        ? 'passed'
        : attempt.verdict === 'FAILED'
          ? 'notPassed'
          : 'completed';
    case 'FAILED':
      return attempt.closureReason === 'CANCELLED'
        ? 'cancelled'
        : attempt.closureReason === 'EXPIRED'
          ? 'expired'
          : attempt.closureReason === 'ABANDONED'
            ? 'abandoned'
            : 'failed';
    default:
      return 'unknown';
  }
}

/** The statuses of an attempt not yet delivered: `teacher-review` answers 404 for them. */
const NOT_DELIVERED = new Set(['PROVISIONING', 'STARTED']);

/** The reasons an attempt can be closed without the student delivering it. */
const CLOSED_WITHOUT_DELIVERY = new Set(['CANCELLED', 'EXPIRED', 'ABANDONED']);

/**
 * Whether the student delivered the attempt, so the professor has a view of it (`teacher-review`
 * answers 404 otherwise). A failed attempt closed by cancellation, expiry or abandonment is only
 * delivered when it carries a delivery date: `submittedAt` is null when it never was.
 * @param attempt the status of the attempt, why it was closed and when it was delivered
 * @returns false while the attempt has no delivery to open
 */
export function isDelivered(attempt: {
  status: string;
  closureReason?: string | null;
  submittedAt?: string | null;
}): boolean {
  if (NOT_DELIVERED.has(attempt.status)) return false;
  return !(
    attempt.status === 'FAILED' &&
    CLOSED_WITHOUT_DELIVERY.has(attempt.closureReason ?? '') &&
    attempt.submittedAt === null
  );
}

export function canAnnulAttempt(attempt: { status: string } | null): boolean {
  return (
    !!attempt &&
    ['PROVISIONING', 'STARTED', 'SUBMITTED', 'EVALUATING', 'PENDING_MANUAL'].includes(
      attempt.status,
    )
  );
}
