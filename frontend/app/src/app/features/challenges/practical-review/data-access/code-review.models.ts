/** Review round state, as the backend names it. */
export type CodeReviewState = 'DRAFT' | 'PUBLISHED';

/** One comment on a line range of the submitted file (new side). */
export interface CodeComment {
  readonly commentId: string;
  readonly path: string;
  readonly startLine: number;
  readonly endLine: number;
  readonly body: string;
  /** Replacement for the range; `''` suggests removing it, `null` means no suggestion. */
  readonly suggestion: string | null;
  readonly createdAt: string;
  readonly updatedAt: string;
  /** Edit counter of a published comment: 0 when never edited. Sent back to detect a stale edit. */
  readonly revision?: number;
  /** When a published comment was last edited; null or absent when it never was. */
  readonly editedAt?: string | null;
  /** When the author retracted it: the student no longer sees it, the teacher still does. */
  readonly retractedAt?: string | null;
}

/** One review round of an attempt with its comments in reading order. */
export interface CodeReview {
  readonly reviewId: string;
  readonly submissionSha: string;
  readonly reviewerId: string;
  readonly state: CodeReviewState;
  readonly summary: string | null;
  readonly createdAt: string;
  readonly updatedAt: string;
  readonly publishedAt: string | null;
  readonly comments: readonly CodeComment[];
}

/** The review of an attempt as the caller reads it: published rounds and the caller's draft. */
export interface CodeReviewList {
  /** Newest first. */
  readonly published: readonly CodeReview[];
  readonly draft: CodeReview | null;
  /**
   * Stable automatic feedback of the attempt (Desafíos prácticos). A teacher reads the effective publication
   * and their own private draft; a student only ever receives the publication.
   */
  readonly gradingFeedback?: GradingFeedbackView | null;
}

/** One published criterion explanation of the automatic feedback. */
export interface GradingFeedbackCriterion {
  readonly criterionId: string;
  readonly feedback: string;
  /** Actionable guidance on how to score higher; null on legacy/v4 publications. */
  readonly scoringGuidance?: string | null;
  /** One or two things the student did well; absent on publications before prompt v6. */
  readonly strengths?: readonly string[] | null;
  /** One or two things to improve; absent on publications before prompt v6. */
  readonly improvements?: readonly string[] | null;
}

/** One published observation of the automatic feedback, anchored to a file range. */
export interface GradingFeedbackComment {
  readonly commentId: string;
  /** Supplied criterion it belongs to; absent in older publications. */
  readonly criterionId?: string | null;
  readonly path: string;
  readonly startLine: number;
  readonly endLine: number;
  readonly body: string;
}

/** Public guidance of the automatic feedback: no private instructions, ever. */
export interface GradingFeedbackContent {
  readonly summary: string | null;
  /** Language of the stored LLM feedback (`es` | `en` | `pt`); null on legacy publications. */
  readonly language?: string | null;
  readonly criteria: readonly GradingFeedbackCriterion[];
  readonly comments: readonly GradingFeedbackComment[];
}

/**
 * Which key graded the AI criteria, as the teacher reads it. A student never receives it.
 * `credentialScope` is `PERSONAL` (the teacher's key) or `ORGANIZATION` (the fallback).
 */
export interface GradedWith {
  readonly credentialScope: string | null;
  readonly modelId?: string | null;
  /** Why the teacher's key did not grade; absent when it did or the teacher has none. */
  readonly fallbackReason?: string | null;
}

/** Effective published automatic feedback of an attempt. */
export interface GradingFeedback {
  readonly feedbackId?: string | null;
  /** Grade of the evaluator, already reflecting the manual precedence. */
  readonly grade?: number | string | null;
  readonly origin?: string | null;
  /** Whether a teacher published any amendment. */
  readonly teacherModified?: boolean;
  readonly revision?: number | null;
  readonly publishedAt?: string | null;
  readonly content: GradingFeedbackContent;
}

/** A teacher's private working copy of the automatic feedback. */
export interface GradingFeedbackDraft {
  readonly feedbackId?: string | null;
  /** Published revision the draft was copied from. */
  readonly baseRevision?: number | null;
  readonly content: GradingFeedbackContent;
}

/** Automatic feedback as the code-review read returns it: effective plus the caller's draft. */
export interface GradingFeedbackView {
  readonly published?: GradingFeedback | null;
  readonly draft?: GradingFeedbackDraft | null;
  /** Private notes of the AI for the teacher; the back never sends them to a student. */
  readonly aiNotes?: string | null;
}

/** Textual edit of the teacher's draft; omitted fields keep the current value. */
export interface GradingFeedbackEdit {
  readonly summary?: string | null;
  /** Replacement text by criterion id. */
  readonly criterionFeedback?: Readonly<Record<string, string>>;
  /** Replacement body by comment id. */
  readonly commentBodies?: Readonly<Record<string, string>>;
  /** Comment ids dropped from the publication. */
  readonly removedComments?: readonly string[];
}

/** Body of a new observation on the teacher's draft. */
export interface GradingFeedbackCommentInput {
  /** Criterion it explains; null when it is a general observation. */
  readonly criterionId: string | null;
  readonly path: string;
  readonly startLine: number;
  readonly endLine: number;
  readonly body: string;
}

/** A published comment as the student reads it: no timestamps, the round is what dates it. */
export type PublishedCodeComment = Pick<
  CodeComment,
  | 'commentId'
  | 'path'
  | 'startLine'
  | 'endLine'
  | 'body'
  | 'suggestion'
  | 'revision'
  | 'editedAt'
  | 'retractedAt'
>;

/** One published round as the student reads it: no reviewer, round id, SHA or state. */
export interface PublishedCodeRound {
  readonly summary: string | null;
  readonly publishedAt: string;
  readonly comments: readonly PublishedCodeComment[];
}

/** The published rounds of an attempt for its owner, newest first. Never carries a draft. */
export interface StudentCodeReviews {
  readonly published: readonly PublishedCodeRound[];
}

/**
 * What the code viewer needs to show review comments: the teacher's list (draft and rounds) and
 * the student's projection (rounds only) both satisfy it.
 */
export interface CodeReviewView {
  readonly published: readonly {
    readonly publishedAt: string | null;
    /** Absent in the student's projection, which never names the reviewer. */
    readonly reviewerId?: string;
    /** What the teacher wrote for the whole round; a round may carry only this, with no comment. */
    readonly summary?: string | null;
    readonly comments: readonly PublishedCodeComment[];
  }[];
  readonly draft?: {
    readonly reviewerId?: string;
    readonly comments: readonly PublishedCodeComment[];
  } | null;
}

/** A grade the teacher confirms for the attempt, with the reason that is audited. */
export interface GradeChange {
  /** 0-100 with at most two decimals. */
  readonly quality: number;
  /** Trimmed; `''` when the teacher gave none, and the back then stores its standard text. */
  readonly reason: string;
  /**
   * The teacher waives the failed required minimums of the attempt, so Motor takes the verdict
   * from the grade alone. Only sent when true; absent keeps the minimums.
   */
  readonly minimumsWaived?: true;
}

/** One criterion score in a criterion-based rectification request. */
export interface GradeCriterionScore {
  readonly criterionId: string;
  /** 0-100 with at most two decimals. */
  readonly score: number;
}

/** One dimension score in a dimension-based rectification request. */
export interface GradeDimensionScore {
  readonly dimension: string;
  /** 0-100 with at most two decimals. */
  readonly score: number;
}

/**
 * Partial criterion or dimension rectification request. Criteria and dimensions are mutually
 * exclusive with each other and with a global `quality` override.
 */
export type GradeRectificationChange =
  | {
      readonly reason: string;
      readonly expectedRevision: number;
      readonly minimumsWaived?: true;
      readonly criteria: readonly GradeCriterionScore[];
      readonly dimensions?: never;
      readonly quality?: never;
    }
  | {
      readonly reason: string;
      readonly expectedRevision: number;
      readonly minimumsWaived?: true;
      readonly dimensions: readonly GradeDimensionScore[];
      readonly criteria?: never;
      readonly quality?: never;
    };

/** Any grade adjustment payload accepted by `POST /grade-adjustments`. */
export type GradeAdjustmentChange = GradeChange | GradeRectificationChange;

/** Combined rectification publication request emitted by the breakdown editor. */
export interface RectificationPublicationRequest {
  readonly adjustment: GradeRectificationChange | null;
  /** A final grade typed by hand: the global adjustment, which excludes `adjustment`. */
  readonly globalGrade?: GradeChange | null;
  readonly criterionFeedback: Readonly<Record<string, string>>;
}

/** Unpublished rubric edits that the review bar publishes together with the review. */
export interface RectificationDraft {
  /** Saved score edits, in the shape the back expects (no reason yet); null when only explanations changed. */
  readonly scores:
    | { readonly kind: 'criteria'; readonly criteria: readonly GradeCriterionScore[] }
    | { readonly kind: 'dimensions'; readonly dimensions: readonly GradeDimensionScore[] }
    | null;
  /** Revision the edits were made against (`expectedRevision` input of the breakdown); null if unknown. */
  readonly expectedRevision: number | null;
  /** Saved explanation edits by criterion id. */
  readonly criterionFeedback: Readonly<Record<string, string>>;
  /** Estimated total grade after the saved score edits; null when not computable. */
  readonly estimatedScore: number | null;
  /** Some required criterion minimum stays unmet with the saved edits (same rule as `anyCriterionBelowMinimum`). */
  readonly belowMinimum: boolean;
  /** An editing session is open (unsaved changes): publishing must wait for save or cancel. */
  readonly editingOpen: boolean;
  /** Saved score edits that cannot be sent (invalid values or missing revision). */
  readonly invalid: boolean;
}

/** Snapshot of grade scores & reason acknowledged by Motor as APPLIED. */
export interface ScoreAckSnapshot {
  readonly seq: number;
  readonly reason: string;
  readonly scores: Readonly<Record<string, number>>;
}

/** Snapshot of criterion explanations acknowledged as published. */
export interface FeedbackAckSnapshot {
  readonly seq: number;
  readonly feedback: Readonly<Record<string, string>>;
}

/** What the teacher asks when publishing the comments of the draft: the optional summary. */
export interface PublishRequest {
  readonly summary: string | null;
}

/** Criterion or dimension snapshot row stored in a criterion-based grade revision. */
export interface GradeAdjustmentCriterion {
  readonly kind: 'CRITERION' | 'DIMENSION' | (string & {});
  readonly criterionId: string;
  readonly label?: string | null;
  readonly weight: number | string;
  readonly effectiveWeight: number | string;
  readonly score: number | string;
  readonly contribution: number | string;
  readonly minimum?: number | string | null;
  readonly minimumMet?: boolean | null;
  readonly notApplicable: boolean;
  readonly edited: boolean;
  readonly source?: string | null;
  readonly capped?: boolean | null;
}

/** One confirmed grade revision. The automatic correction is revision 1 and is not listed. */
export interface GradeAdjustment {
  readonly adjustmentId: string;
  readonly attemptId: string;
  readonly gradeRevision: number;
  readonly previousQuality: number | string | null;
  readonly quality: number | string;
  readonly reason: string;
  readonly performedByUserId: string;
  readonly confirmedAt: string;
  readonly correctionId: string | null;
  readonly codeReviewId: string | null;
  /** The revision waived the failed required minimums of the attempt. */
  readonly minimumsWaived: boolean;
  /**
   * Who appended it: MANUAL (a professor), RECALCULATION, RETEST or INTEGRITY (the automatic 0 of an
   * attempt whose capture was proven disabled). Absent on an older backend.
   */
  readonly origin?: string | null;
  /** Effective required minimums compliance of this revision when applicable. */
  readonly requiredMinimumsMet?: boolean | null;
  /** True when this revision carries a criterion or dimension snapshot. */
  readonly criteriaRevision?: boolean | null;
  /** Complete criterion or dimension snapshot of the revision, absent on global revisions. */
  readonly criteria?: readonly GradeAdjustmentCriterion[] | null;
}

/** The current grade of the attempt and its confirmed revisions, newest first. */
export interface GradeAdjustments {
  readonly attemptId: string;
  readonly currentRevision: number;
  readonly currentQuality: number | string | null;
  /**
   * Whether the attempt met the required minimums of its grading plan when Motor closed it; null
   * when it has no such fact. Only `false` lets the teacher waive them.
   */
  readonly requiredMinimumsMet: boolean | null;
  readonly adjustments: readonly GradeAdjustment[];
}

/** Body of a new draft comment. */
export interface CodeCommentInput {
  readonly path: string;
  readonly startLine: number;
  readonly endLine: number;
  readonly body: string;
  readonly suggestion: string | null;
}

/** New values of a draft comment; the path cannot change. */
export type CodeCommentEdit = Omit<CodeCommentInput, 'path'>;

/** What the viewer asks the page to save: a new comment (`commentId` null) or an edit. */
export interface CodeCommentDraft extends CodeCommentInput {
  readonly commentId: string | null;
}

/** What the viewer asks the page to save when a published comment is edited. */
export interface PublishedCommentSave {
  readonly commentId: string;
  /** Revision the author saw; the back answers 409 when it changed. */
  readonly expectedRevision: number;
  readonly values: CodeCommentEdit;
}

/** What the viewer asks the page to retract: a published comment of the caller. */
export interface PublishedCommentRetract {
  readonly commentId: string;
  readonly expectedRevision: number;
}

/** The action a failed review request belonged to. */
export type ReviewAction =
  | 'save'
  | 'publish'
  | 'delete'
  | 'editPublished'
  | 'retractPublished'
  | 'adjust'
  | 'feedbackSave'
  | 'feedbackPublish'
  | 'feedbackDiscard'
  | 'feedbackComment'
  | 'retryAi';

/** Failure of a review request, already mapped from the HTTP status. */
export type ReviewFailureKind =
  | 'validation'
  | 'forbidden'
  | 'notFound'
  | 'conflict'
  | 'manualGrading'
  | 'criterionUnknown'
  | 'criterionNotEditable'
  | 'dimensionNotEditable'
  | 'scoreOutOfRange'
  | 'scorePrecision'
  | 'criteriaUnavailable'
  | 'staleRevision'
  | 'criteriaDisabled'
  | 'serviceDown'
  | 'failed';

export interface ReviewError {
  readonly action: ReviewAction;
  readonly kind: ReviewFailureKind;
  /** Names of the invalid fields, as the backend sends them (`body`, `start_line`, ...). */
  readonly fields: readonly string[];
  /** Backend problem or field error code when present. */
  readonly code?: string;
  /** Named parameters from the problem root or matching field error. */
  readonly params?: Readonly<Record<string, unknown>>;
}

/** The global grade the professor set over the automatic one, as the result card shows it. */
export interface GradeCorrection {
  /** The automatic grade before the professor changed it; null when the reader cannot know it. */
  readonly original: number | null;
  /** The grade in force. */
  readonly final: number;
  /** Why it changed; null when the reader does not see it. */
  readonly reason: string | null;
  /** When the grade was confirmed (ISO instant); null when unknown. */
  readonly confirmedAt: string | null;
}
