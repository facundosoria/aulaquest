import {
  FallbackCapPeriod,
  FunctionMode,
  LlmFunction,
  PersonalKeyActivation,
  PersonalKeyUse,
} from '../../admin/slices/10-llm-models/data-access/function-models.models';

/** How a use of a personal key stands for the teacher looking at it. */
export interface PersonalKeyRow {
  readonly use: PersonalKeyUse;
  readonly state: 'platform' | 'mine' | 'other';
  readonly activation: PersonalKeyActivation | null;
  /** What the use runs with, in words. */
  readonly summary: string;
  /** The key failed recently (owner only), already worded. */
  readonly failure: string;
}

/** What the course can count on for a function today (llm-service single availability resolver). */
export type CourseAiFunctionStatus = 'AVAILABLE' | 'DEGRADED' | 'UNAVAILABLE';

/** A scheduled change of the mode of a function, already announced to the teachers. */
export interface CourseAiPendingChange {
  readonly mode: FunctionMode;
  /** ISO instant the new mode starts to apply. */
  readonly effectiveAt: string;
}

/** The organization backup that answers when the teacher's key fails. */
export interface CourseAiFallback {
  readonly enabled: boolean;
  readonly capUsd?: number;
  readonly capPeriod?: FallbackCapPeriod;
  /** Balance of the current period; only with a cap. */
  readonly remainingUsd?: number;
}

/** The caller's own enabled activation of a function; never another teacher's. */
export interface CourseAiOwnActivation {
  readonly enabled: boolean;
  readonly status: 'ACTIVE' | 'UNAVAILABLE' | 'SUSPENDED';
  readonly suspendedReason?: string;
}

/** `GET /llm/courses/{id}/ai-functions` item: how one AI function stands in the course. */
export interface CourseAiFunction {
  readonly function: LlmFunction;
  readonly effectiveStatus: CourseAiFunctionStatus;
  readonly unavailableReason?: 'COURSE_AI_DISABLED' | null;
  /** The mode that applies today. */
  readonly effectiveMode: FunctionMode;
  readonly pendingChange?: CourseAiPendingChange;
  readonly fallback: CourseAiFallback;
  readonly activation?: CourseAiOwnActivation;
  /** Model the RAG index was built with; only the embedding. */
  readonly ragIndexModel?: string;
  /** Model of the active evaluator of the course; only the evaluator. */
  readonly calibratedModel?: string;
}
