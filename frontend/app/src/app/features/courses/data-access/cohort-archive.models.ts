import type { RegionalFormatService } from '../../../core/format';
import { I18nParams } from '../../../core/i18n';
import { errorCodeMessageKey } from '../../../core/models/problem-details.model';

import { errorBody, errorStatus } from './http-error.utils';

/** Reason returned in the `code` field when a cohort cannot be archived (409). */
export type CohortArchiveConflictCode =
  | 'COHORT_NOT_ACTIVE'
  | 'PENDING_ENROLLMENTS'
  | 'MISSING_FINAL_ACADEMIC_STATUS'
  | 'PENDING_BLOCKING_QUIZZES'
  | 'OPEN_CHALLENGE_ATTEMPTS'
  | 'PENDING_LLM_EVALUATIONS';

const CONFLICT_CODES: readonly CohortArchiveConflictCode[] = [
  'COHORT_NOT_ACTIVE',
  'PENDING_ENROLLMENTS',
  'MISSING_FINAL_ACADEMIC_STATUS',
  'PENDING_BLOCKING_QUIZZES',
  'OPEN_CHALLENGE_ATTEMPTS',
  'PENDING_LLM_EVALUATIONS',
];

/** i18n key and interpolation params of the message shown for a failed archive. */
export interface ArchiveErrorMessage {
  key: string;
  params?: I18nParams;
}

function isConflictCode(value: unknown): value is CohortArchiveConflictCode {
  return typeof value === 'string' && (CONFLICT_CODES as readonly string[]).includes(value);
}

/** Status and body of the failure, read by the shared course parser whatever shape it came in. */
function failureOf(error: unknown): { status: number; body: Record<string, unknown> } {
  return { status: errorStatus(error), body: { ...errorBody(error) } };
}

/** Formats an instant as a day in the configured system time zone; null if not a date. */
function toLocalDisplayDate(
  value: unknown,
  regionalFormat: Pick<RegionalFormatService, 'date'>,
): string | null {
  if (typeof value !== 'string' || Number.isNaN(Date.parse(value))) return null;
  return regionalFormat.date(value);
}

/**
 * Evaluator block: shows how many attempts wait for a grade and since when, when known. The plain
 * text is the code's one in the shared dictionary; the variants with the count and the date come
 * from extra body fields, so they keep their own keys.
 */
function pendingEvaluationsMessage(
  body: Record<string, unknown>,
  regionalFormat: Pick<RegionalFormatService, 'date'>,
): ArchiveErrorMessage {
  const base = 'courses.archiveErrors.PENDING_LLM_EVALUATIONS';
  const count = body['pendingCount'];
  if (typeof count !== 'number' || !Number.isInteger(count) || count <= 0) {
    return { key: errorCodeMessageKey('PENDING_LLM_EVALUATIONS') };
  }
  const date = toLocalDisplayDate(body['oldestPendingAt'], regionalFormat);
  return date
    ? { key: `${base}_COUNT_SINCE`, params: { count, date } }
    : { key: `${base}_COUNT`, params: { count } };
}

/** Maps a failed archive request to a message the user can act on. */
export function archiveErrorMessage(
  error: unknown,
  regionalFormat: Pick<RegionalFormatService, 'date'>,
): ArchiveErrorMessage {
  const { status, body } = failureOf(error);
  const code = body['code'];

  if (status === 409 && code === 'PENDING_LLM_EVALUATIONS') {
    return pendingEvaluationsMessage(body, regionalFormat);
  }
  if (status === 409 && isConflictCode(code)) {
    return { key: errorCodeMessageKey(code) };
  }
  switch (status) {
    case 403:
      return { key: 'courses.archiveErrors.forbidden' };
    case 404:
      return { key: 'courses.archiveErrors.notFound' };
    case 409:
      return { key: 'courses.archiveErrors.conflict' };
    case 502:
    case 503:
      return { key: 'courses.archiveErrors.unavailable' };
    default:
      return { key: 'courses.archiveErrors.generic' };
  }
}

/** Formats a date as `YYYY-MM-DD` in the local time zone, the format of `endDate`. */
export function toLocalIsoDate(date: Date): string {
  const month = String(date.getMonth() + 1).padStart(2, '0');
  const day = String(date.getDate()).padStart(2, '0');
  return `${date.getFullYear()}-${month}-${day}`;
}

/** True while the course is still running: the end date has not passed yet. */
export function endsAfter(endDate: string | undefined, today: string): boolean {
  return !!endDate && endDate >= today;
}
