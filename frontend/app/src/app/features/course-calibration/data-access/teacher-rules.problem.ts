import { failureAnswer } from './calibration.models';

/** Why a call about the rules failed, each with its own sentence. */
export type TeacherRuleFailure =
  'validation' | 'forbidden' | 'notFound' | 'conflict' | 'unavailable';

/** What a failed call says: the kind of failure. The server's own `detail` is never shown. */
export interface TeacherRuleProblem {
  readonly kind: TeacherRuleFailure;
  readonly codeKey?: string;
}

/**
 * @param failure what the request raised (a wrapped RFC 7807 problem or an HTTP failure)
 * @returns the kind of failure it has a sentence for (the `detail` of the problem is dropped)
 */
export function teacherRuleProblem(failure: unknown): TeacherRuleProblem {
  const answer = failureAnswer(failure);
  const codes: Record<string, string> = {
    LLM_TEACHER_RULE_CONFLICT: 'conflict',
    LLM_TEACHER_RULE_LIMIT: 'limit',
    LLM_TEACHER_RULE_COPILOT_UNAVAILABLE: 'copilotUnavailable',
  };
  const code = answer?.body?.['code'];
  const codeKey = typeof code === 'string' ? codes[code] : undefined;
  return {
    codeKey,
    kind: kindOf(answer?.status ?? 0),
  };
}

function kindOf(status: number): TeacherRuleFailure {
  switch (status) {
    case 400:
    case 422:
      return 'validation';
    case 401:
    case 403:
      return 'forbidden';
    case 404:
      return 'notFound';
    case 409:
      return 'conflict';
    default:
      return 'unavailable';
  }
}
