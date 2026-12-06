import type { ReviewTestsView } from './ipc';
import type { ReviewSessionStatus } from './review-authoring';
import type {
  ReviewAuthoringComment,
  ReviewAuthoringCommentEdit,
  ReviewAuthoringCommentInput,
  ReviewAuthoringState,
} from './review-authoring';

/** The narrow bridge of the read-only review code window: no file system, no terminal, no IPC. */
export const REVIEW_CODE_CHANNELS = {
  list: 'review-code:list',
  read: 'review-code:read',
  authoring: 'review-code:authoring',
  addComment: 'review-code:add-comment',
  editComment: 'review-code:edit-comment',
  deleteComment: 'review-code:delete-comment',
  saveDraft: 'review-code:save-draft',
  tests: 'review-code:tests',
  startTests: 'review-code:start-tests',
  testsChanged: 'review-code:tests-changed',
  tab: 'review-code:tab',
  session: 'review-code:session',
  extendSession: 'review-code:extend-session',
  sessionChanged: 'review-code:session-changed',
  flush: 'review-code:flush',
  flushDone: 'review-code:flush-done',
} as const;

/** Largest file the viewer decodes and hands to Monaco; the archive itself admits up to 32 MiB. */
export const REVIEW_CODE_MAX_TEXT_BYTES = 2 * 1024 * 1024;

/** What the viewer receives for a file: text, a binary, or a text too large to load whole. */
export type ReviewCodeReadResult =
  | { readonly kind: 'text'; readonly text: string }
  | { readonly kind: 'binary' }
  | { readonly kind: 'too-large'; readonly bytes: number };

export interface ReviewCodeApi {
  list(): Promise<readonly string[]>;
  read(path: string): Promise<ReviewCodeReadResult>;
  /** Draft and published review of the session. */
  authoring(): Promise<ReviewAuthoringState>;
  addComment(input: ReviewAuthoringCommentInput): Promise<ReviewAuthoringComment>;
  editComment(
    commentId: string,
    input: ReviewAuthoringCommentEdit,
  ): Promise<ReviewAuthoringComment>;
  deleteComment(commentId: string): Promise<void>;
  saveDraft(summary: string | null): Promise<ReviewAuthoringState>;
  /** Tests panel of the review; the code review tab shows the correction cases and this progress. */
  tests(): Promise<ReviewTestsView>;
  startTests(): Promise<ReviewTestsView>;
  onTestsChange(listener: (view: ReviewTestsView) => void): () => void;
  /** Main asks an already open code window to switch tabs. */
  onTab(listener: (tab: 'code' | 'tests' | 'notes') => void): () => void;
  /** Token lifecycle of the review. */
  session(): Promise<ReviewSessionStatus>;
  extendSession(): Promise<ReviewSessionStatus>;
  onSession(listener: (status: ReviewSessionStatus) => void): () => void;
  /** Main asks the renderer to save the draft before the window closes. */
  onFlush(listener: () => void): () => void;
  flushDone(): void;
}
