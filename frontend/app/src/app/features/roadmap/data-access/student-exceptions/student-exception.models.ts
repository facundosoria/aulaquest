/**
 * An exception of one student on one roadmap node: their own closing instant and attempts.
 * It is read and written by the professor (`/roadmap/nodes/{nodeId}/student-exceptions`). The
 * Motor applies it through the eligibility gate; the wire is snake_case, the interceptor maps it.
 */
export interface StudentException {
  studentId: string;
  /** ISO instant the student's own window closes, or null to keep the node's window. */
  availableUntil: string | null;
  /**
   * Total attempts the student gets on the node. It REPLACES the node's attempts, it is not added
   * to them: 0 leaves the student without attempts. Null keeps the node's attempts.
   */
  allowedRetries: number | null;
  note: string | null;
  /** User id of the professor who created it: the backend does not send a name. */
  createdBy: string | null;
  createdAt: string | null;
  /** User id of the professor who last changed it. */
  updatedBy: string | null;
  updatedAt: string | null;
}

/**
 * Body of `PUT .../student-exceptions/{studentId}`. Upsert: it replaces the exception. As in the
 * exception, `allowedRetries` is the total of attempts and replaces the node's.
 */
export interface StudentExceptionRequest {
  availableUntil: string | null;
  allowedRetries: number | null;
  note: string | null;
}

/** Longest note the backend keeps (`StudentNodeExceptionDtos.NOTE_MAX_LENGTH`). */
export const STUDENT_EXCEPTION_NOTE_MAX_LENGTH = 500;

/**
 * Why a student exception cannot be saved, as a `studentException.validation` key; empty when the
 * values may be sent. The backend refuses both empty and a closing instant that is not ahead.
 */
export type StudentExceptionProblem = '' | 'empty' | 'pastDate' | 'negativeRetries' | 'note';

/**
 * Checks a student exception before sending it, so the professor sees the rule in the drawer and
 * the backend's 400 stays for the cases the screen cannot know (for example, a clock skew).
 * @param request the values the professor entered
 * @param now the reference instant in milliseconds
 * @returns the first problem found, or an empty string when the values are valid
 */
export function studentExceptionProblem(
  request: StudentExceptionRequest,
  now: number = Date.now(),
): StudentExceptionProblem {
  if (request.availableUntil === null && request.allowedRetries === null) return 'empty';
  if (request.availableUntil !== null) {
    const time = new Date(request.availableUntil).getTime();
    if (Number.isNaN(time) || time <= now) return 'pastDate';
  }
  if (
    request.allowedRetries !== null &&
    (!Number.isInteger(request.allowedRetries) || request.allowedRetries < 0)
  ) {
    return 'negativeRetries';
  }
  if ((request.note?.length ?? 0) > STUDENT_EXCEPTION_NOTE_MAX_LENGTH) return 'note';
  return '';
}

/**
 * Local `YYYY-MM-DDTHH:mm` of an ISO instant, the value a `datetime-local` field shows.
 * @param instant the ISO instant the backend sent, or null
 * @returns the local value, or an empty string when there is no valid instant
 */
export function localDateTimeOf(instant: string | null): string {
  if (!instant) return '';
  const date = new Date(instant);
  if (Number.isNaN(date.getTime())) return '';
  const pad = (value: number): string => String(value).padStart(2, '0');
  return (
    `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}` +
    `T${pad(date.getHours())}:${pad(date.getMinutes())}`
  );
}

/**
 * ISO instant of a `datetime-local` value, read as local time.
 * @param local the value the field holds
 * @returns the instant, or null when the field is empty or does not hold a date
 */
export function instantOfLocalDateTime(local: string): string | null {
  if (!local) return null;
  const time = new Date(local).getTime();
  return Number.isNaN(time) ? null : new Date(time).toISOString();
}

/**
 * Total attempts typed in a numeric field.
 * @param value the text of the field
 * @returns null when empty, the number typed otherwise (NaN when it is not a number)
 */
export function allowedRetriesOf(value: string): number | null {
  const text = value.trim();
  return text === '' ? null : Number(text);
}

/** Why the backend refused a student exception, as the drawer shows it. */
export type StudentExceptionFailure = 'badRequest' | 'forbidden' | 'notEnrolled' | 'unknown';
