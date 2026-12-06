import { PaginatedResponse } from '../../../core/models/api-response.model';
import { TrackingAttempt, trackingState } from './submission-tracking.models';

export const ATTEMPT_STATUSES = [
  'PROVISIONING',
  'STARTED',
  'SUBMITTED',
  'EVALUATING',
  'PENDING_MANUAL',
  'COMPLETED',
  'FAILED',
] as const;
export type AttemptStatus = (typeof ATTEMPT_STATUSES)[number];
export type AttemptType = 'THEORETICAL' | 'PRACTICAL';

export interface MyAttempt {
  challengeId: string;
  courseId: string;
  title: string | null;
  type: AttemptType | null;
  detail: Omit<TrackingAttempt, 'challengeId' | 'courseId' | 'studentId'> & {
    durationMinutes: number | null;
  };
}

/** Engine page after the shared snake_case interceptor. */
export interface MyAttemptsWirePage {
  content: MyAttempt[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export type MyAttemptsPage = Pick<PaginatedResponse<MyAttempt>, 'data' | 'pagination'>;

export interface MyAttemptsQuery {
  page: number;
  size: number;
  search: string;
  status: AttemptStatus | '';
  type: AttemptType | '';
}

export function myAttemptState(attempt: MyAttempt): string {
  return trackingState({
    ...attempt.detail,
    challengeId: attempt.challengeId,
    courseId: attempt.courseId,
    studentId: '',
  });
}

export interface MyAttemptAction {
  url: string;
  key: string;
  /** Query params of the link, kept apart so the router builds the URL instead of parsing text. */
  queryParams?: Record<string, string>;
}

/** Only offer actions backed by an existing student route. */
export function myAttemptAction(
  attempt: Pick<MyAttempt, 'type' | 'challengeId'> & {
    /** Lets a resumed theoretical attempt offer the way back to the roadmap of its course. */
    courseId?: string;
    detail: Pick<MyAttempt['detail'], 'attemptId' | 'status'>;
  },
): MyAttemptAction | null {
  const id = encodeURIComponent(attempt.detail.attemptId);
  const slice = attempt.type === 'THEORETICAL' ? 'theoretical' : 'practical';
  if (!attempt.type) return null;
  if (attempt.detail.status === 'STARTED' || attempt.detail.status === 'PROVISIONING') {
    const url = `/challenges/${slice}/attempts/${id}`;
    if (attempt.type === 'THEORETICAL') {
      return attempt.courseId
        ? { url, key: 'myAttempts.continue', queryParams: { courseId: attempt.courseId } }
        : { url, key: 'myAttempts.continue' };
    }
    // The practical attempt keeps the Engine challenge id in its URL: the launch page needs it
    // after a reload to read the technical compensation, and it is not the Practical challenge id.
    return { url, key: 'myAttempts.continue', queryParams: { desafioId: attempt.challengeId } };
  }
  if (attempt.type === 'THEORETICAL' && attempt.detail.status === 'COMPLETED') {
    // The summary of the attempt; "Ver mis respuestas" goes on from it to the answers. Its course
    // travels with it: without it, "Volver al curso" has no course to go back to.
    const url = `/challenges/theoretical/attempts/${id}`;
    return attempt.courseId
      ? { url, key: 'myAttempts.review', queryParams: { courseId: attempt.courseId } }
      : { url, key: 'myAttempts.review' };
  }
  if (attempt.type === 'PRACTICAL' && attempt.detail.status === 'COMPLETED') {
    return {
      url: `/attempts/${id}/review`,
      key: 'myAttempts.reviewPractical',
      queryParams: { challengeId: attempt.challengeId },
    };
  }
  return null;
}
