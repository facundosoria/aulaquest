/** Where a rule stands: waiting for the teacher, in force, turned down or taken out. */
export type TeacherRuleState = 'PROPOSED' | 'APPROVED' | 'REJECTED' | 'RETIRED';

/** An approved rule that the proposed one contradicts. */
export interface TeacherRuleConflict {
  readonly id: string;
  readonly criterion: string;
  readonly dimension?: string | null;
}

/** An abstract rule for the course evaluator (wire casing, llm-service 4.107.0). */
export interface TeacherRule {
  readonly id: string;
  readonly origin_attempt_id: string;
  readonly criterion: string;
  readonly dimension?: string | null;
  readonly state: TeacherRuleState;
  readonly proposed_by: 'SYSTEM';
  readonly approved_by?: string | null;
  readonly entered_version?: number | null;
  /** Only present, and `true`, when the rule did not bring the grades closer on new cases. */
  readonly without_effect_on_new_cases?: boolean | null;
  readonly conflicts: readonly TeacherRuleConflict[];
}

/** The rules of a course, how many are in force of how many fit, and the current version. */
export interface TeacherRuleList {
  readonly items: readonly TeacherRule[];
  readonly active_count: number;
  readonly active_limit: number;
  readonly version: number;
}

export type TeacherRuleAction = 'APPROVE' | 'REJECT' | 'RETIRE';

/** What the teacher decides on a rule. */
export interface TeacherRuleDecisionRequest {
  readonly action: TeacherRuleAction;
  /** The criterion edited by the teacher, on approval. */
  readonly criterion?: string;
  /** Approved rules that contradict this one and leave with its approval. */
  readonly retire_rule_ids?: readonly string[];
}

export interface TeacherRuleDecisionResponse {
  readonly rule: TeacherRule;
  readonly version: number;
  readonly recalibration_required: boolean;
}

/** Longest criterion the server accepts. */
export const RULE_MAX_LENGTH = 300;

export type CriterionProblem = 'required' | 'tooLong' | 'code';

/** What marks a text as code: a fence, a backtick, braces, a statement end or an arrow. */
const CODE_MARKS =
  /```|`|[{}]|=>|<\/?[a-z][^>]*>|\w\s*\([^)]*\)\s*\{|\w\([^)]*\);\s*$|\bSELECT\b.+\bFROM\b/i;

/**
 * @param text the criterion typed by the teacher
 * @returns what is wrong with it, or null: a rule is a sentence of up to 300 characters with no code
 */
export function criterionProblem(text: string): CriterionProblem | null {
  const trimmed = text.trim();
  if (trimmed === '') return 'required';
  if (trimmed.length > RULE_MAX_LENGTH) return 'tooLong';
  return CODE_MARKS.test(trimmed) ? 'code' : null;
}

/** @param id a UUID @returns its first eight characters, enough to tell two cases apart */
export function shortId(id: string): string {
  return id.slice(0, 8);
}
