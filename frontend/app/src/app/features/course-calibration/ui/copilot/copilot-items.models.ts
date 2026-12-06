import {
  CaseRehearsal,
  CopilotLevelName,
  SkillErrorCode,
  SkillsDecision,
  TeamRehearsal,
} from '../../data-access/copilot/copilot.models';

/** One grade of a criterion as the guide shows it. The number of the grade is never shown. */
export interface CopilotLevelRow {
  readonly level: CopilotLevelName;
  /** How the work looks at this grade; empty while the assistant has not written it. */
  readonly behavior: string;
  readonly example: string;
  /** No text yet: the row says "Pendiente". */
  readonly pending: boolean;
  /** Who changed it last, from `edits` on its own path; null when nobody did. */
  readonly source: 'teacher' | 'copilot' | null;
}

/** A dimension (or its criterion) as the guide shows it. */
export interface CopilotDimensionRow {
  readonly key: string;
  readonly name: string;
  readonly weight: number;
  /** The criterion of the dimension (the `description` of the bundle v2). */
  readonly description: string;
  /** Who changed it last, from `edits`; null when nobody changed it since the start. */
  readonly source: 'teacher' | 'copilot' | null;
  /** The three grades, low, medium and high, in that order. */
  readonly levels: readonly CopilotLevelRow[];
}

/** One score of a conversation: a dimension and its number (0 to 100). */
export interface CopilotScoreRow {
  readonly key: string;
  readonly name: string;
  readonly score: number;
}

/** A conversation of the trial: its teacher notes and, once rehearsed, the evaluator's scores. */
export interface CopilotCaseRow {
  /** 0-based index (the contract's `case`). */
  readonly index: number;
  readonly name: string;
  readonly confirmed: boolean;
  readonly rehearsal: CaseRehearsal;
  readonly notes: readonly CopilotScoreRow[];
  /** The evaluator's scores of the last rehearsal; null when there is none. */
  readonly evaluator: readonly CopilotScoreRow[] | null;
  /**
   * Names of the dimensions where the last rehearsal is `DOUBT_GAP` points or more away from the
   * target of the case: the teacher should review that conversation before the handoff.
   */
  readonly doubtful: readonly string[];
  readonly team?: TeamRehearsal | null;
}

/** One skill the teacher chose, as the skills task lists it. */
export interface CopilotSkillRow {
  /** From the catalog (`key`) or written in the draft (`name` and Markdown). */
  readonly kind: 'catalog' | 'inline';
  /** Catalog key, or the name of an inline skill: what `remove_skill` needs. */
  readonly id: string;
  readonly name: string;
  /** The catalog key; null for an inline skill. */
  readonly key: string | null;
  /** Characters of the Markdown of an inline skill (0 for a catalog one). */
  readonly chars: number;
  /** Why the server rejected this skill (`errors[]` with its `skills[i]` path); null when it did not. */
  readonly problem: SkillErrorCode | null;
}

/** A skill of the catalog the teacher can pick, or one the course already uses. */
export interface CopilotSkillOption {
  readonly key: string;
  readonly name: string;
  readonly description: string;
}

/** A list that is read from the server: loading, ready or failed. */
export type CopilotLoadState = 'loading' | 'ready' | 'error';

/**
 * The skills task: what is chosen, what the catalog offers and, in a challenge, what the course
 * already gives. The page builds it (it owns the reads); the component only draws it and emits.
 */
export interface CopilotSkillsView {
  readonly kind: 'skills';
  readonly decision: SkillsDecision;
  /** A challenge can inherit the skills of the course; a course cannot. */
  readonly challenge: boolean;
  readonly selected: readonly CopilotSkillRow[];
  /** Sum of the characters of the inline skills, against the 12000 of the bundle. */
  readonly inlineChars: number;
  readonly catalog: readonly CopilotSkillOption[];
  readonly catalogState: CopilotLoadState;
  /** The skills of the course that rule a challenge that inherits. */
  readonly inherited: readonly CopilotSkillOption[];
  readonly inheritedState: CopilotLoadState;
  /** Why the skill being added was rejected (it has no row yet); null when there is no reason. */
  readonly addProblem: SkillErrorCode | null;
  /** A rejection that points at no skill (e.g. removing one that is not chosen). */
  readonly looseProblem: SkillErrorCode | null;
  /** An edit is saving or the assistant is answering: the controls wait. */
  readonly busy: boolean;
}

/**
 * The scope task of a challenge: which rubric rules it. The server owns both facts (`own_rubric`
 * and `course_calibration_active`), so the screen reads them and never infers them from the draft.
 */
export interface CopilotScopeView {
  readonly kind: 'scope';
  /** Whether the challenge has a rubric of its own; null while the server has not decided. */
  readonly ownRubric: boolean | null;
  /** Whether the course has an active calibration: without it the rubric cannot be inherited. */
  readonly canInherit: boolean;
  /** An edit is saving or the assistant is answering: the controls wait. */
  readonly busy: boolean;
}

/** What the sublist of the current task shows. One closed shape per task. */
export type CopilotItemsView =
  | CopilotScopeView
  | { readonly kind: 'dimensions'; readonly rows: readonly CopilotDimensionRow[] }
  | { readonly kind: 'criteria'; readonly rows: readonly CopilotDimensionRow[] }
  | {
      readonly kind: 'cases';
      readonly rows: readonly CopilotCaseRow[];
      readonly canGenerate: boolean;
    }
  | {
      readonly kind: 'rehearsal';
      readonly rows: readonly CopilotCaseRow[];
      readonly canRehearse: boolean;
    }
  | CopilotSkillsView;

/**
 * What the sublist asks the page to do. The page turns each one into store calls (`editDraft`,
 * `generateCases`, `rehearse`, `send` with focus).
 */
export type CopilotItemEvent =
  | {
      readonly type: 'saveDimension';
      readonly key: string;
      readonly name: string;
      readonly weight: number;
      readonly onSuccess?: () => void;
    }
  | {
      readonly type: 'saveCriterion';
      readonly key: string;
      readonly description: string;
      readonly onSuccess?: () => void;
    }
  | {
      readonly type: 'saveLevel';
      readonly key: string;
      readonly level: CopilotLevelName;
      readonly behavior: string;
      readonly example: string;
      readonly onSuccess?: () => void;
    }
  | {
      readonly type: 'saveNotes';
      readonly index: number;
      readonly scores: Readonly<Record<string, number>>;
      readonly onSuccess?: () => void;
    }
  | { readonly type: 'confirmNotes'; readonly index: number }
  | { readonly type: 'generate'; readonly count?: number }
  | { readonly type: 'rehearse'; readonly index: number | null }
  | { readonly type: 'skipRehearsal'; readonly index: number }
  | { readonly type: 'skillSelect'; readonly key: string }
  | { readonly type: 'skillAttach'; readonly name: string; readonly markdown: string }
  | { readonly type: 'skillRemove'; readonly key: string | null; readonly name: string | null }
  | { readonly type: 'scopeRubric'; readonly own: boolean }
  | { readonly type: 'skillsNone' }
  | { readonly type: 'skillsInherit' }
  | { readonly type: 'skillsReload' }
  | { readonly type: 'ask'; readonly path: string; readonly label: string };

/** Smallest and largest weight of one dimension, and the total the weights must reach. */
export const WEIGHT_MIN = 1;
export const WEIGHT_MAX = 100;
export const WEIGHTS_TOTAL = 100;
/** Smallest and largest score of a conversation note. */
export const SCORE_MIN = 0;
export const SCORE_MAX = 100;
/** Longest text of one grade (behavior or example), as the contract allows. */
export const LEVEL_TEXT_MAX = 1000;
