import type { IntegrityFlagStatus } from './integrity-resolution.models';

/** A flagged evaluation in the professor's integrity review queue. */
export interface IntegrityReviewSummary {
  readonly evaluationId: string;
  readonly contentId: string;
  /** The engine's challenge; its title is read from the engine, not from this service. */
  readonly challengeId: string | null;
  readonly contentTitle: string;
  readonly attemptLabel: string;
  readonly studentName: string | null;
  readonly submittedAt: string;
  readonly openFlags: number;
  readonly flaggedQuestions: number;
}

export interface IntegrityReviewList {
  readonly items: readonly IntegrityReviewSummary[];
  readonly page: number;
  readonly size: number;
  readonly total: number;
}

export type IntegrityFlagCode =
  | 'EXTERNAL_PASTE'
  | 'LEFT_EXAM'
  | 'ANSWER_AFTER_LEAVING'
  | 'INSERTION_BURST'
  | 'STATEMENT_COPIED'
  | 'TYPING_TOO_FAST';

export interface IntegrityFlag {
  readonly flagId: string;
  readonly code: IntegrityFlagCode;
  readonly severity: string;
  readonly status: IntegrityFlagStatus;
  readonly createdAt: string;
  readonly evidenceSeqs: readonly number[];
}

export interface IntegrityReviewEvent {
  readonly seq: number;
  readonly type: string;
  readonly clientTs: string;
  readonly data: Readonly<Record<string, unknown>>;
}

export interface IntegrityReviewSnapshot {
  readonly seq: number;
  readonly clientTs: string;
  readonly text: string;
}

export interface IntegrityReviewQuestion {
  readonly itemVersionId: number;
  readonly order: number;
  readonly type: string;
  readonly statement: string;
  readonly flags: readonly IntegrityFlag[];
  readonly events: readonly IntegrityReviewEvent[];
  readonly snapshots: readonly IntegrityReviewSnapshot[];
}

export interface IntegrityReviewDetail {
  readonly evaluationId: string;
  readonly challengeId: string | null;
  readonly contentTitle: string;
  readonly attemptLabel: string;
  readonly studentName: string | null;
  readonly submittedAt: string;
  readonly questions: readonly IntegrityReviewQuestion[];
  /** When the text snapshots were cleared by retention (HU118); null while they are kept. */
  readonly snapshotsPurgedAt?: string | null;
}
