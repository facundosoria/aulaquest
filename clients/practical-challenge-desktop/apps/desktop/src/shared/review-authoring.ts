/**
 * Reviewer mode authoring contract: the code review a teacher writes from the Desktop, with line
 * comments and suggestions, and the summary that is published as one review round.
 *
 * The review token never crosses into these values: the main process keeps it and calls the
 * platform; the code window only sees the draft, the cases of the correction and the published
 * state.
 */

/** One line comment of the review draft. */
export interface ReviewAuthoringComment {
  readonly commentId: string;
  /** Path inside the submitted workspace. */
  readonly path: string;
  /** First line of the range, on the new side of the submission. */
  readonly startLine: number;
  /** Last line of the range, inclusive. */
  readonly endLine: number;
  readonly body: string;
  /** Replacement for the range: `''` removes it, `null` adds no suggestion. */
  readonly suggestion: string | null;
}

/** Body of a new draft comment. */
export interface ReviewAuthoringCommentInput {
  readonly path: string;
  readonly startLine: number;
  readonly endLine: number;
  readonly body: string;
  readonly suggestion: string | null;
}

/** New values of a draft comment; the path and the range can change. */
export type ReviewAuthoringCommentEdit = ReviewAuthoringCommentInput;

/** One test of the correction, as the reviewer sees it. */
export interface ReviewAuthoringTestCase {
  readonly name: string;
  readonly status: 'PASSED' | 'FAILED' | 'SKIPPED' | 'UNKNOWN';
  readonly durationMs: number | null;
  readonly message: string | null;
}

/** What the code window reads before it starts a review. */
export interface ReviewAuthoringState {
  readonly comments: readonly ReviewAuthoringComment[];
  readonly summary: string;
  readonly published: boolean;
  readonly publishedAt: string | null;
  /** Cases of the correction, not of a new run. */
  readonly tests: readonly ReviewAuthoringTestCase[];
  /** Bounded diff against the challenge template, when the backend sends it. */
  readonly templateDiff: string | null;
  /** Whether the backend cut the diff before the end. */
  readonly templateDiffTruncated: boolean;
  /** Context added by the main process from the exchange: not sent by the backend. */
  readonly attemptId?: string;
  readonly submittedSha?: string;
}

/** Lifecycle of the review token, shared by the review screen and the code window. */
export interface ReviewSessionStatus {
  readonly active: boolean;
  /** When the token expires; null when there is no live token. */
  readonly expiresAt: string | null;
  /** When the last-minutes extension window opens; null when there is no live token. */
  readonly extendableAt: string | null;
  /** Whether one extension is allowed now. */
  readonly canExtend: boolean;
  /** Absolute cap of the session; null when there is no live token. */
  readonly maxExpiresAt: string | null;
}

/** Port used by the code window's IPC handlers; the token lives behind it, in the main process. */
export interface ReviewAuthoringPort {
  state(): Promise<ReviewAuthoringState>;
  /** Reads the token lifecycle without exposing the token. */
  session(): Promise<ReviewSessionStatus>;
  /** Extends the token by one step when its last-minutes window is open. */
  extend(): Promise<ReviewSessionStatus>;
  /** Deletes the token after a manual close, keeping the review draft. */
  revoke(): Promise<void>;
  addComment(input: ReviewAuthoringCommentInput): Promise<ReviewAuthoringComment>;
  editComment(
    commentId: string,
    input: ReviewAuthoringCommentEdit,
  ): Promise<ReviewAuthoringComment>;
  deleteComment(commentId: string): Promise<void>;
  saveDraft(summary: string | null): Promise<ReviewAuthoringState>;
}

/** Longest summary accepted by the editor; the backend validates the same kind of bound. */
export const REVIEW_AUTHORING_MAX_SUMMARY = 4_000;
/** Longest comment body accepted by the editor. */
export const REVIEW_AUTHORING_MAX_COMMENT = 4_000;
/** Longest suggestion accepted by the editor. */
export const REVIEW_AUTHORING_MAX_SUGGESTION = 4_000;
