/**
 * Wire types of the calibration copilot (contract v1, `contrato-copiloto-v1.md`).
 *
 * The JSON keeps its snake_case on purpose: the calibration feature keeps the wire casing
 * (`skipCaseConversion`, see `course-calibration-api.ts`), so these types mirror the server
 * field by field and nothing is mapped.
 */

/** The stages of the copilot, in order, plus the two closing states. */
export const COPILOT_STAGES = [
  'SCOPE',
  'FOCUS',
  'CRITERIA',
  'SKILLS',
  'CASES',
  'REHEARSAL',
  'SUMMARY',
  'DONE',
  'ABANDONED',
] as const;
export type CopilotStage = (typeof COPILOT_STAGES)[number];

/** The stages that can still take a message. */
export const OPEN_COPILOT_STAGES: readonly CopilotStage[] = COPILOT_STAGES.slice(0, 7);

/**
 * What the teacher decided about the evaluator skills. `INHERIT` only exists in a challenge: the
 * skills of the course rule (the exact versions), and choosing others replaces them.
 */
export type SkillsDecision = 'PENDING' | 'USE' | 'SKIP' | 'INHERIT';
export type TurnAuthor = 'TEACHER' | 'COPILOT';
export type TurnStatus = 'PENDING' | 'RUNNING' | 'SUCCEEDED' | 'FAILED';

/** The work a running turn is doing; the front translates it, the backend sends only the code. */
export const COPILOT_PHASES = [
  'READING_CONTEXT',
  'DRAFTING',
  'VALIDATING',
  'GENERATING_CASE',
  'REHEARSING_CASE',
] as const;
export type CopilotPhase = (typeof COPILOT_PHASES)[number];

/** Closed list of the checklist items the backend defines (KA3). */
export const CHECKLIST_CODES = [
  'SCOPE_SET',
  'DIMENSIONS_COUNT',
  'WEIGHTS_SUM_100',
  'CRITERIA_ALL',
  'LEVELS_ALL',
  'SKILLS_DECIDED',
  'CASES_COUNT',
  'CASE_NOTES_CONFIRMED',
  'REHEARSAL_DONE',
  'SUMMARY_APPROVED',
  'PROPOSAL_PENDING',
  'LEVELS_MISSING',
  'LEVELS_INCOMPLETE',
] as const;
export type ChecklistCode = (typeof CHECKLIST_CODES)[number];

export interface ChecklistItem {
  code: ChecklistCode;
  done: boolean;
  /** Numbers behind the item (e.g. `{ sum: 100 }`); the screen never shows it raw. */
  detail?: Readonly<Record<string, unknown>> | null;
  details?: readonly {
    criterion: string;
    missing: Partial<Record<'LOW' | 'MEDIUM' | 'HIGH', number>>;
  }[];
}

export interface ChecklistStage {
  stage: CopilotStage;
  items: readonly ChecklistItem[];
  complete: boolean;
}

export type CaseReviewStatus = 'TO_REVIEW' | 'CONFIRMED';
export type CaseRehearsal = 'NONE' | 'DONE' | 'STALE' | 'SKIPPED';

export interface TeamRehearsal {
  has_differences: boolean;
  dimensions: readonly {
    key: string;
    outcome: 'AGREED' | 'ARBITER_RESOLVED' | 'DOUBT';
    primary?: number;
    secondary?: number;
    chosen?: 'PRIMARY' | 'SECONDARY';
    rule?: string;
    final?: number;
  }[];
}

export interface CaseStatus {
  index: number;
  status: CaseReviewStatus;
  rehearsal: CaseRehearsal;
  rehearsal_scores: Readonly<Record<string, number>> | null;
  team_rehearsal?: TeamRehearsal | null;
}

/** Last edit of one element of the draft, for "Editado por vos" / "Cambiado por el asistente". */
export interface DraftEdit {
  /** E.g. `dimensions[claridad].description`. */
  path: string;
  by: TurnAuthor;
  turn_no: number;
}

export interface TurnProgress {
  current: number;
  total: number;
}

/** The copilot's error codes: the HTTP ones of the contract plus the two a turn can end with. */
export const COPILOT_ERROR_CODES = [
  'COPILOT_VALIDATION',
  'COPILOT_AI_DISABLED',
  'COPILOT_SESSION_NOT_FOUND',
  'COPILOT_TURN_NOT_FOUND',
  'COPILOT_REVISION_CONFLICT',
  'COPILOT_PROPOSAL_NOT_PENDING',
  'COPILOT_TURN_IN_PROGRESS',
  'COPILOT_STAGE_INCOMPLETE',
  'COPILOT_SESSION_EXPIRED',
  'COPILOT_TURN_LIMIT_REACHED',
  'COPILOT_QUOTA_EXCEEDED',
  'COPILOT_PROVIDER_UNAVAILABLE',
  'COPILOT_INVALID_RESPONSE',
  // 422 of the handoff: B3 rejected the bundle. A challenge that inherits the rubric of a course
  // with no active calibration is told apart by its entry in `errors[]` (see the store).
  'RUBRIC_BUNDLE_INVALID',
  'CHALLENGE_RUBRIC_NOT_INHERITABLE',
] as const;
export type CopilotErrorCode = (typeof COPILOT_ERROR_CODES)[number];

/** @returns whether a value is one of the copilot's error codes (never trust a raw `code`). */
export function isCopilotErrorCode(value: unknown): value is CopilotErrorCode {
  return typeof value === 'string' && (COPILOT_ERROR_CODES as readonly string[]).includes(value);
}

/** The three grades of a criterion, in order: low, medium and high. */
export const LEVEL_NAMES = ['low', 'medium', 'high'] as const;
export type CopilotLevelName = (typeof LEVEL_NAMES)[number];

/** What a grade says in words: how the work looks and an example of it. */
export interface CopilotLevelText {
  behavior: string;
  example: string;
}

/**
 * A grade of the draft. `reference_score` is the number the server uses to calibrate (25, 60 or 90):
 * the screen never shows it, so it is typed here only to say so.
 */
export interface CopilotLevelDraft extends CopilotLevelText {
  reference_score?: number;
}

/** A dimension of the bundle draft: its key, name, weight (sums 100), criterion and grades. */
export interface CopilotDimension {
  key: string;
  name: string;
  weight: number;
  /** The criterion of the dimension (the `description` of the bundle v2). */
  description: string;
  /** The three grades; a grade not written yet is absent. */
  levels?: Partial<Readonly<Record<CopilotLevelName, CopilotLevelDraft>>>;
}

/** Focus path of one grade of a dimension (`dimensions[<key>].levels.<low|medium|high>`). */
export function levelFocusPath(key: string, level: CopilotLevelName): string {
  return `dimensions[${key}].levels.${level}`;
}

/** A skill from the catalog, by key. */
export interface CopilotCatalogSkill {
  key: string;
  name?: never;
  markdown?: never;
}

/** A skill the teacher wrote in the draft: a name and its Markdown. */
export interface CopilotInlineSkill {
  name: string;
  markdown: string;
  key?: never;
}

/** One entry of `bundle_draft.skills`: a catalog key, or an inline skill (never both). */
export type CopilotDraftSkill = CopilotCatalogSkill | CopilotInlineSkill;

/** @returns whether a draft skill is an inline one (it has a Markdown text). */
export function isInlineSkill(skill: CopilotDraftSkill): skill is CopilotInlineSkill {
  return typeof skill.markdown === 'string' && typeof skill.name === 'string';
}

/** Limits of the bundle v2: one inline skill, the sum of the inline ones, and a name. */
export const SKILL_MARKDOWN_MAX = 4000;
export const SKILL_INLINE_TOTAL_MAX = 12000;
export const SKILL_NAME_MAX = 120;

/** The reasons the server gives for one skill of the draft (`errors[].code`, path `skills[i]`). */
export const SKILL_ERROR_CODES = [
  'SKILL_UNKNOWN',
  'SKILL_KEY_UNAVAILABLE',
  'SKILL_CONTENT_REJECTED',
  'SKILL_NOT_SELECTED',
] as const;
export type SkillErrorCode = (typeof SKILL_ERROR_CODES)[number];

/**
 * The partial bundle v2 the copilot is building. Only the fields the copilot can set are typed;
 * the rest is validated by the bundle v2 validator on the server.
 */
export interface CopilotBundleDraft {
  schema_version: 2;
  kind?: 'CHALLENGE' | 'COURSE' | null;
  challenge_id?: string | null;
  teacher_prompt?: string;
  skills?: readonly CopilotDraftSkill[];
  dimensions?: readonly CopilotDimension[];
  golden_cases?: readonly Readonly<Record<string, unknown>>[];
}

export interface TurnView {
  id: string;
  turn_no: number;
  author: TurnAuthor;
  /**
   * What the turn says. The server leaves it out for the turns that carry no message (an edit by
   * hand, a change of stage or a rehearsal), as the contract allows.
   */
  text?: string | null;
  /** The path the teacher pointed the message at, or null for a free message. */
  focus: string | null;
  status: TurnStatus;
  phase: CopilotPhase | null;
  progress: TurnProgress | null;
  error_code: CopilotErrorCode | null;
  /** Only the copilot's turns carry options. */
  quick_options: readonly string[];
  stage_suggestion: CopilotStage | null;
  /** The patch applied by this turn, by hand (teacher) or by the copilot. */
  patch: readonly CopilotPatchOp[];
  created_at: string;
}

/** How the teacher wants to be guided: the first time (everything explained) or straight to the point. */
export type GuideMode = 'FIRST_TIME' | 'DIRECT';

export interface SessionView {
  id: string;
  course_id: string;
  challenge_id: string | null;
  stage: CopilotStage;
  revision: number;
  /** Messages that consume the limit (only the turns with the model). */
  turn_count: number;
  turn_limit: number;
  expires_at: string;
  bundle_draft: CopilotBundleDraft;
  checklist: readonly ChecklistStage[];
  case_status: readonly CaseStatus[];
  pending_proposals?: readonly {
    id: string;
    stage: CopilotStage;
    turn_id: string;
    ops: readonly CopilotPatchOp[];
    created_at: string;
  }[];
  edits: readonly DraftEdit[];
  skills_decision: SkillsDecision;
  /** How the teacher chose to be guided. Absent until they choose (additive, optional). */
  guide_mode?: GuideMode;
  /**
   * Challenge session only: whether the challenge has a rubric of its own (`true`) or inherits the
   * one of the active calibration of the course (`false`). Null in a course; absent in older servers.
   */
  own_rubric?: boolean | null;
  /** Whether the course has an active calibration: without it a challenge cannot inherit the rubric. */
  course_calibration_active?: boolean;
  /**
   * Challenge session only: the challenge already has graded students and the calibration being
   * built will not replace the one that rules it. Absent when the challenge is not frozen.
   */
  challenge_frozen?: boolean;
  summary_approved: boolean;
  /** The last 20 turns, the oldest first. */
  turns: readonly TurnView[];
  /** The turn in progress, if there is one. */
  pending_turn?: TurnView | null;
}

/** Answer of `GET .../turns/{tid}`: `session` comes only once the turn has finished. */
export interface TurnAnswer {
  turn: TurnView;
  session: SessionView | null;
}

/**
 * One operation of the draft patch: a closed list, the same for the model and the teacher. The
 * server rejects any other `op`, and `set_case_note` is accepted only through `PATCH .../draft`.
 */
export type CopilotPatchOp =
  | { op: 'accept_proposal'; proposal_id: string; ops?: readonly CopilotPatchOp[] }
  | { op: 'reject_proposal'; proposal_id: string }
  | { op: 'set_scope'; kind: 'COURSE' }
  | { op: 'set_scope'; kind: 'CHALLENGE'; challenge_id: string; own_rubric: boolean }
  | {
      op: 'upsert_dimension';
      key: string;
      name: string;
      weight: number;
      description: string;
    }
  | { op: 'remove_dimension'; key: string }
  | ({ op: 'set_levels'; key: string } & Partial<Record<CopilotLevelName, CopilotLevelText>>)
  | { op: 'set_teacher_prompt'; text: string }
  | { op: 'select_skill'; key: string }
  | { op: 'attach_skill_markdown'; name: string; markdown: string }
  | { op: 'remove_skill'; key: string }
  | { op: 'remove_skill'; name: string }
  | { op: 'request_cases'; cases: readonly { targets: Readonly<Record<string, number>> }[] }
  | { op: 'set_case_note'; case: number; key: string; score: number }
  | { op: 'confirm_case_notes'; case: number }
  | { op: 'skip_rehearsal'; case: number }
  | { op: 'approve_summary' }
  | { op: 'set_skills_decision'; use_skills: boolean }
  | { op: 'set_skills_decision'; inherit: true }
  | { op: 'set_guide_mode'; mode: GuideMode; lang: 'es' | 'en' | 'pt' };

/** The `set_levels` operation that writes one grade of a dimension (the other two stay as they are). */
export function setLevelOp(
  key: string,
  level: CopilotLevelName,
  text: CopilotLevelText,
): CopilotPatchOp {
  const grade: Partial<Record<CopilotLevelName, CopilotLevelText>> = {};
  grade[level] = { behavior: text.behavior, example: text.example };
  return { op: 'set_levels', key, ...grade };
}

/** Body of `POST .../sessions`. */
export interface CreateSessionBody {
  challenge_id: string | null;
}

/** Body of `POST .../turns`. The `Idempotency-Key` header goes with it. */
export interface SendTurnBody {
  text: string;
  revision: number;
  focus: string | null;
}

/** Body of `PATCH .../draft`. The `Idempotency-Key` header goes with it. */
export interface PatchDraftBody {
  revision: number;
  patch: readonly CopilotPatchOp[];
}

/** Body of `POST .../stage`. */
export interface StageBody {
  stage: CopilotStage;
  revision: number;
}

/** Body of `POST .../cases:generate`: one target vector per conversation to create. */
export interface GenerateCasesBody {
  revision: number;
  cases: readonly { targets: Readonly<Record<string, number>> }[];
}

/** Answer of the handoff (contract v1, operation 10): the draft to open in the review by cards. */
export interface HandoffView {
  calibration_draft_id: string;
}

/** Body of the calls that only need the revision the teacher saw (rehearse, handoff). */
export interface RevisionBody {
  revision: number;
}
