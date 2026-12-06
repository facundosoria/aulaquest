/**
 * Why an assistant step failed, in terms the shim can show as an OpenAI-style error. No upstream
 * body, token or stack ever travels in an error: only a category and a fixed English sentence.
 */
export const ASSISTANT_FAILURES = {
  /** The attempt policy does not allow the assistant (local check or `403 ai-policy-denied`). */
  'policy-denied': 'The AI assistant is not enabled for this attempt.',
  'session-ended': 'An active assessment session is needed.',
  'invalid-request': 'The assistant request is not valid.',
  'too-large': 'The assistant request or answer is too large.',
  /** The conversation sent is over the size limits of the platform (`422`, too many messages or characters). */
  'conversation-too-long': 'The assistant conversation is too long to be sent.',
  /** The platform rejected the request as semantically invalid (`422`) for another reason. */
  'request-rejected': 'The assistant request was rejected.',
  'stream-not-available': 'Streaming is not available yet.',
  conflict: 'The same assistant step was already sent with different content.',
  'quota-exceeded': 'The assistant usage limit was reached. Try again later.',
  /** `403 ai-policy-denied` with `params.reason = TURN_CAP`: this turn used its steps or tokens. */
  'turn-limit': 'This assistant turn reached its limit. Ask a new question to continue.',
  /** `403 ai-policy-denied` with `params.reason = TURN_BUDGET`: the teacher's turn budget of the attempt is spent. */
  'turn-budget': 'The turn budget of this challenge was reached.',
  timeout: 'The assistant did not answer in time.',
  upstream: 'The assistant is not available right now.',
  unavailable: 'The assistant is not available right now.',
  'invalid-response': 'The assistant returned an invalid answer.',
  cancelled: 'The assistant step was cancelled.',
  /** `424 ai-student-key` con `reason = STUDENT_KEY_REQUIRED`: el curso exige la key propia del alumno. */
  'student-key-required': 'This course requires your own AI key. Add it in the web platform.',
  /** `424 ai-student-key` con `reason = STUDENT_KEY_INVALID`: el proveedor rechazó la key del alumno. */
  'student-key-invalid': 'The AI provider rejected your AI key. Check it in the web platform.',
  /** `424 ai-student-key` con `reason = STUDENT_KEY_QUOTA`: la key del alumno no tiene saldo o llegó al límite. */
  'student-key-quota': 'Your AI key has no balance or reached its provider limit.',
  /** `424 ai-student-key` con `reason = STUDENT_KEY_FAILED`, o un motivo desconocido. */
  'student-key-failed': 'Your AI key could not be used for this request.',
  /** `424 ai-student-key` con `reason = STUDENT_KEY_CHANGED`: la key cambió mientras el asistente respondía. */
  'student-key-changed': 'Your AI key changed while the assistant was answering. Ask again.',
  /** `424 ai-student-key` con `reason = STUDENT_KEY_SUSPENDED`: la key quedó suspendida por fallas repetidas. */
  'student-key-suspended': 'Your AI key was suspended after repeated failures.',
  /** `503 ai-student-key-unresolved`: la plataforma no pudo resolver la key todavía; se reintenta. */
  'student-key-unresolved': 'Your AI key could not be resolved yet. Try again shortly.',
  /** `409 ai-token-cap-reached`: se agotó el tope de tokens del desafío. */
  'token-cap-reached': 'The token limit of this challenge was reached.',
  /** `409 ai-function-unavailable` con `reason = FUNCTION_DISABLED` (o un motivo desconocido). */
  'function-disabled': 'The assistant is turned off.',
  /** `409 ai-function-unavailable` con `reason = FUNCTION_TEACHER_KEY_ONLY`. */
  'function-teacher-key-only': 'The assistant is not available in this course.',
  /** `409 ai-function-unavailable` con `reason = MODERATOR_UNAVAILABLE`. */
  'function-moderator-unavailable': 'The assistant is not available right now.',
  /** `409 ai-function-unavailable` con `reason = ASSISTANT_CLASSIFIER_UNAVAILABLE`. */
  'classifier-unavailable': 'The assistant is not available right now.',
} as const;

export type AssistantErrorCode = keyof typeof ASSISTANT_FAILURES;

/** HTTP-like status the shim answers Copilot with for each failure. */
export const ASSISTANT_FAILURE_STATUS: Readonly<Record<AssistantErrorCode, number>> = {
  'policy-denied': 403,
  'session-ended': 401,
  'invalid-request': 400,
  'too-large': 413,
  'conversation-too-long': 422,
  'request-rejected': 422,
  'stream-not-available': 400,
  conflict: 409,
  'quota-exceeded': 429,
  'turn-limit': 403,
  'turn-budget': 403,
  timeout: 504,
  upstream: 502,
  unavailable: 503,
  'invalid-response': 502,
  cancelled: 499,
  'student-key-required': 424,
  'student-key-invalid': 424,
  'student-key-quota': 424,
  'student-key-failed': 424,
  'student-key-changed': 424,
  'student-key-suspended': 424,
  'student-key-unresolved': 503,
  'token-cap-reached': 409,
  'function-disabled': 409,
  'function-teacher-key-only': 409,
  'function-moderator-unavailable': 409,
  'classifier-unavailable': 409,
};

/** Qué key usará el próximo turno del alumno tras una falla. */
export type NextTurnSource = 'STUDENT_PRIMARY' | 'STUDENT_BACKUP' | 'SYSTEM' | 'NONE';
export type AssistanceLevel = 'SOCRATIC_TUTOR' | 'ASSISTED' | 'AGENT';

/** Datos opcionales que acompañan a una falla; nunca un cuerpo de upstream. */
export interface AssistantErrorDetail {
  readonly nextTurnSource?: NextTurnSource;
  readonly usedTokens?: number;
  readonly capTokens?: number;
  readonly assistance?: AssistanceLevel;
}

export class AssistantError extends Error {
  /**
   * @param retryAfterSec Segundos que pide el servidor antes de reintentar, si los indica.
   * @param detail Fuente de la key del próximo turno, tokens usados y tope, y nivel de asistencia.
   */
  constructor(
    readonly code: AssistantErrorCode,
    readonly retryAfterSec?: number,
    readonly detail?: AssistantErrorDetail,
  ) {
    super(ASSISTANT_FAILURES[code]);
    this.name = 'AssistantError';
  }
}

/** Motivos de `ai-student-key` que llegan en `params.reason`, con su failure. */
const STUDENT_KEY_FAILURES: Readonly<Record<string, AssistantErrorCode>> = {
  STUDENT_KEY_REQUIRED: 'student-key-required',
  STUDENT_KEY_INVALID: 'student-key-invalid',
  STUDENT_KEY_QUOTA: 'student-key-quota',
  STUDENT_KEY_FAILED: 'student-key-failed',
  STUDENT_KEY_CHANGED: 'student-key-changed',
  STUDENT_KEY_SUSPENDED: 'student-key-suspended',
};

/** Motivos de `ai-function-unavailable`; uno desconocido cuenta como `function-disabled`. */
const FUNCTION_FAILURES: Readonly<Record<string, AssistantErrorCode>> = {
  FUNCTION_DISABLED: 'function-disabled',
  FUNCTION_TEACHER_KEY_ONLY: 'function-teacher-key-only',
  MODERATOR_UNAVAILABLE: 'function-moderator-unavailable',
  ASSISTANT_CLASSIFIER_UNAVAILABLE: 'classifier-unavailable',
};

function functionFailure(reason: unknown): AssistantErrorCode {
  const known = typeof reason === 'string' ? FUNCTION_FAILURES[reason] : undefined;
  return known ?? 'function-disabled';
}

/** Failure de un `ai-student-key`; un motivo desconocido cuenta como `student-key-failed`. */
function studentKeyFailure(reason: unknown): AssistantErrorCode {
  const known = typeof reason === 'string' ? STUDENT_KEY_FAILURES[reason] : undefined;
  return known ?? 'student-key-failed';
}

/** Words of a Problem Details body that tell the request was rejected for its size, not its shape. */
const SIZE_REJECTION =
  /too many|too long|too large|max-messages|max-request-chars|more than \d+ (?:messages|chars)|exceeds? .{0,40}(?:messages|chars)|supera el tama[ñn]o m[aá]ximo/i;

/** Maps the `code` extension of a practical Problem Details (contract 3.6) to a failure. */
export function assistantFailureFromProblem(
  status: number,
  problemCode: unknown,
  reason?: unknown,
  problemText?: unknown,
  params?: unknown,
): AssistantErrorCode {
  // Codes of the student key, token cap and function gate go before the size rules and the status
  // fallback: a 424 or 422 carrying them is not an unavailability nor an oversized conversation.
  switch (problemCode) {
    case 'ai-student-key':
      return studentKeyFailure(reason);
    case 'ai-student-key-unresolved':
      return 'student-key-unresolved';
    case 'ai-token-cap-reached':
      return 'token-cap-reached';
    case 'ai-function-unavailable':
      return functionFailure(reason);
    default:
      break;
  }
  // The platform validates the size of the conversation (`422`); a proxy in between may report it as a
  // 5xx, so the words of the problem decide, never the status alone.
  // The practical backend names both failures itself (JSON problem or SSE `error` event).
  if (problemCode === 'ai-conversation-too-long') return 'conversation-too-long';
  if (problemCode === 'ai-request-rejected') return 'request-rejected';
  // tpi-llm shapes: `VALIDATION_TOO_LONG` (field messages, params {max, count}) and, for the characters,
  // `VALIDATION_INVALID_VALUE` with {max_chars, chars}; the first deployed version sent the message
  // count as `VALIDATION_INVALID_VALUE` with {max} only.
  const numeric = (key: string): boolean =>
    params !== null &&
    typeof params === 'object' &&
    typeof (params as Record<string, unknown>)[key] === 'number';
  const sizeRejected =
    problemCode === 'VALIDATION_TOO_LONG' ||
    numeric('max_chars') ||
    (status === 422 && numeric('max')) ||
    (typeof problemText === 'string' && SIZE_REJECTION.test(problemText));
  if (status === 422 || (sizeRejected && status >= 500)) {
    return sizeRejected || problemCode === 'ai-request-too-large'
      ? 'conversation-too-long'
      : 'request-rejected';
  }
  if (problemCode === 'ai-policy-denied' && reason === 'TURN_CAP') return 'turn-limit';
  // The budget of the teacher (turns of the whole attempt): a state, not a failure. Any other
  // reason of `ai-policy-denied` keeps the generic denial below.
  if (problemCode === 'ai-policy-denied' && reason === 'TURN_BUDGET') return 'turn-budget';
  switch (problemCode) {
    case 'ai-stream-not-available':
      return 'stream-not-available';
    case 'ai-request-invalid':
      return 'invalid-request';
    case 'ai-request-too-large':
      return 'too-large';
    case 'ai-policy-denied':
      return 'policy-denied';
    case 'ai-idempotency-conflict':
      return 'conflict';
    case 'ai-quota-exceeded':
      return 'quota-exceeded';
    case 'ai-upstream-error':
      return 'upstream';
    default:
      break;
  }
  // 424 sin un código conocido: una dependencia upstream falló.
  if (status === 424) return 'upstream';
  // 404: the session or the step does not exist (any more). Asking again cannot help, so it is not
  // reported as a passing unavailability.
  if (status === 401 || status === 404 || status === 410) return 'session-ended';
  if (status === 403) return 'policy-denied';
  if (status === 409) return 'conflict';
  if (status === 413) return 'too-large';
  if (status === 429) return 'quota-exceeded';
  if (status === 400 || status === 422) return 'invalid-request';
  if (status === 408 || status === 504) return 'timeout';
  if (status === 502) return 'upstream';
  return 'unavailable';
}
