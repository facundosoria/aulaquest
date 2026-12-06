import { HttpErrorResponse } from '@angular/common/http';

import { I18nPort } from '../../../core/i18n';
import { ApiError } from '../../../core/models/problem-details.model';

/**
 * Enrollment validation status for the current course and student.
 */
export type EnrollmentStatus = 'enrolled' | 'not-enrolled' | 'verification-unavailable';

/**
 * Human-readable notice information rendered to the student on enrollment-related rejections.
 */
export interface EnrollmentNoticeInfo {
  /** The categorized enrollment status. */
  readonly status: EnrollmentStatus;
  /** Primary headline for the user-facing alert. */
  readonly title: string;
  /** Clear, non-technical explanation for the student. */
  readonly message: string;
  /** Optional technical details or backend problem-details detail message. */
  readonly detail?: string;
  /** Whether the student can trigger a retry operation (e.g. on service timeout). */
  readonly isRetryable: boolean;
}

/**
 * Standard backend problem-details error types related to enrollment checks in tpi-market.
 */
export const ENROLLMENT_ERROR_TYPES = {
  STUDENT_NOT_ENROLLED: 'student-not-enrolled',
  COURSE_SERVICE_UNAVAILABLE: 'course-service-unavailable',
} as const;

/** Dictionary keys of the user-facing messages adhering to US-1036 (CA2 and CA3). */
export const ENROLLMENT_NOTICE_KEYS = {
  NOT_ENROLLED_TITLE: 'marketplace.errors.enrollment.NOT_ENROLLED_TITLE',
  NOT_ENROLLED_DESCRIPTION: 'marketplace.errors.enrollment.NOT_ENROLLED_DESCRIPTION',
  UNAVAILABLE_TITLE: 'marketplace.errors.enrollment.UNAVAILABLE_TITLE',
  UNAVAILABLE_DESCRIPTION: 'marketplace.errors.enrollment.UNAVAILABLE_DESCRIPTION',
} as const;

/**
 * Safely extracts Problem Details fields from unknown HTTP error payloads.
 */
interface ProblemDetailsPayload {
  readonly type?: string;
  readonly title?: string;
  readonly status?: number;
  readonly detail?: string;
  readonly message?: string;
  readonly error?: string;
}

/**
 * Parses an unknown error (typically HttpErrorResponse or Problem Details JSON)
 * into an `EnrollmentNoticeInfo` if it matches US-1036 rejection scenarios.
 *
 * Returns `null` if the error is unrelated to enrollment checks.
 *
 * @param i18n Translation port, read in the active language.
 * @param error The captured error from an HTTP request or resource failure.
 * @returns The structured enrollment notice info, or `null` if unrelated.
 */
export function parseEnrollmentError(i18n: I18nPort, error: unknown): EnrollmentNoticeInfo | null {
  if (!error) {
    return null;
  }

  let status: number | undefined;
  let type: string | undefined;
  let detail: string | undefined;

  if (error instanceof ApiError) {
    // authInterceptor already parsed the problem+json: trust the slug, not the status,
    // so a role-based `access-denied` 403 is not mistaken for a missing enrollment.
    type = error.slug ?? undefined;
    detail = error.problem.detail;
  } else if (error instanceof HttpErrorResponse) {
    status = error.status;
    const body = error.error as ProblemDetailsPayload | undefined;
    if (body && typeof body === 'object') {
      type = body.type;
      detail = body.detail ?? body.message;
    }
  } else if (typeof error === 'object' && error !== null) {
    const errorObj = error as ProblemDetailsPayload;
    status = errorObj.status;
    type = errorObj.type;
    detail = errorObj.detail ?? errorObj.message;
  }

  // Check for Scenario 2: Student is not enrolled (403 Forbidden / student-not-enrolled)
  const isNotEnrolled =
    status === 403 ||
    (type?.toLowerCase().includes(ENROLLMENT_ERROR_TYPES.STUDENT_NOT_ENROLLED) ?? false);

  if (isNotEnrolled) {
    return {
      status: 'not-enrolled',
      title: i18n.t(ENROLLMENT_NOTICE_KEYS.NOT_ENROLLED_TITLE),
      message: i18n.t(ENROLLMENT_NOTICE_KEYS.NOT_ENROLLED_DESCRIPTION),
      detail: detail ?? undefined,
      isRetryable: false,
    };
  }

  // Check for Scenario 3: Courses service unavailable or timed out (503 Service Unavailable / course-service-unavailable)
  const isServiceUnavailable =
    status === 503 ||
    (type?.toLowerCase().includes(ENROLLMENT_ERROR_TYPES.COURSE_SERVICE_UNAVAILABLE) ?? false);

  if (isServiceUnavailable) {
    return {
      status: 'verification-unavailable',
      title: i18n.t(ENROLLMENT_NOTICE_KEYS.UNAVAILABLE_TITLE),
      message: i18n.t(ENROLLMENT_NOTICE_KEYS.UNAVAILABLE_DESCRIPTION),
      detail: detail ?? undefined,
      isRetryable: true,
    };
  }

  return null;
}
