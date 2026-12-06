import { CsvImportResult } from './csv-import.models';

/** Channel the professor used to add a student to the cohort roster. */
export type RosterUploadChannel = 'MANUAL' | 'CSV';

/**
 * Body of the manual roster enrollment request.
 *
 * `institutionalEmail` is the only identifier the roster needs: the backend
 * resolves the platform user from it and autogenerates the legajo, so the form
 * never asks for a student number.
 */
export interface ManualEnrollmentRequest {
  institutionalEmail: string;
}

/**
 * Row-level detail of a row the backend did not add, mirroring the
 * `StudentRosterCsvError` schema shared by both upload channels.
 */
export interface RosterUploadRowError {
  /** Number of the row in the source file, starting at 1. */
  rowNumber: number;
  /** Column the problem was found in. */
  field?: string;
  /** Human readable reason the row was skipped. */
  message: string;
}

/**
 * Outcome of a single manual enrollment.
 *
 * Carries the same counters the CSV upload reports, so one summary component
 * renders both channels. A duplicate is not a failure: the cohort already
 * holds the email, nothing was written, and `duplicateCount` is 1.
 */
export interface ManualEnrollmentResult {
  /** Always 1 on a single load: the submitted email was read. */
  processedCount: number;
  /** 1 when the student was stored, 0 otherwise. */
  addedCount: number;
  /** 0 when the student was added, 1 when the email was already held. */
  duplicateCount: number;
  /** 0 on a successful call: a non institutional email is refused with 400. */
  rejectedCount: number;
  /** Detail of the rows that were not added; empty on this channel. */
  errors: RosterUploadRowError[];
}

/**
 * Endpoint that enrolls one student manually in a cohort roster.
 *
 * Distinct from {@link COHORT_ROSTER_ENDPOINT}: that one lists the roster with
 * a GET, this one appends a single student through the `student-roster/entries`
 * sub-resource and answers 201 with the stored entry. A duplicate answers 400.
 */
export const MANUAL_ENROLLMENT_ENDPOINT =
  '/course/course-cohorts/{cohortId}/student-roster/entries';

/**
 * Message the backend returns (HTTP 400) when the email is already in the
 * cohort, mirroring `StudentRosterProcessingService.EXISTING_STUDENT_MESSAGE`.
 * A duplicate is not a failure for this screen, so it is told apart from any
 * other 400 to render the "already listed" callout instead of an error.
 */
export const MANUAL_DUPLICATE_MESSAGE = 'The student is already enrolled in the cohort';

/**
 * Wire shape of `StudentRosterEntry` after the case-converter interceptor
 * camel-cases the backend response. Only the fields this screen reads are
 * declared; the rest of the entry is ignored.
 */
export interface RawStudentRosterEntryDto {
  id?: string;
  studentNumber?: string | null;
  institutionalEmail?: string;
  firstName?: string | null;
  lastName?: string | null;
}

/** Result of either roster upload channel, as consumed by the shared modal. */
export type RosterUploadOutcome =
  | { channel: 'MANUAL'; email: string; result: ManualEnrollmentResult }
  | { channel: 'CSV'; result: CsvImportResult };

/** Regex that accepts the shape of an institutional address. */
export const INSTITUTIONAL_EMAIL_PATTERN = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

/**
 * Whether an institutional email passes client-side validation.
 *
 * Deliberately shape-only: the domain policy (which suffix the institution
 * allows) is configured on the backend as `app.institutional-email.pattern`,
 * so duplicating it here would reject addresses that a differently configured
 * instance legitimately issues. The backend answers 400 with the reason, and
 * that detail is surfaced verbatim to the professor.
 */
export function isValidInstitutionalEmail(email: string): boolean {
  return INSTITUTIONAL_EMAIL_PATTERN.test(email.trim());
}
