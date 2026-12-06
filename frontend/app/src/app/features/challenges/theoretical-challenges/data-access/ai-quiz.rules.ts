import { ChallengeDifficulty } from '../../types/challenge-response';
import { DraftView } from './question-generator.models';
import { describeDraftError } from './draft-review.rules';
import {
  FOCUS_TOPIC_MAX_LENGTH,
  GenerationFormValue,
  INSTRUCTIONS_MAX_LENGTH,
  TypeDifficultyMode,
  TypePlans,
  failureMessage,
} from './question-generator.rules';
import { ImportResult } from './question-import';
import { TheoryItem } from './theory-bank.models';
import { TheoryTranslate } from './theory-translate';

/**
 * Building a whole quiz with AI: the steps the front chains from one request. It is the walk the
 * professor does by hand (ask, review the draft, import into the bank) without the screens in
 * between; the quiz only exists once the professor saves it.
 */
export type AiQuizStage = 'requesting' | 'generating' | 'reviewing' | 'importing';

/** Where the flow is: the current step and how many of that step's questions are done. */
export interface AiQuizProgress {
  stage: AiQuizStage;
  /** Questions already handled in the step (reviewed or imported); 0 in steps without a count. */
  done: number;
  /** Questions the step has; 0 in steps without a count. */
  total: number;
}

/** The steps of the generation itself, which the request dialog follows. */
export const AI_QUIZ_GENERATION_STAGES: readonly AiQuizStage[] = ['requesting', 'generating'];

/** What the challenge being composed says about itself, to start the request from it. */
export interface AiQuizContext {
  title?: string | null;
  description?: string | null;
  difficulty?: ChallengeDifficulty | null;
}

/** The level a challenge asks its questions for; a medium one keeps the random mix. */
const CONTEXT_MODE: Partial<Record<ChallengeDifficulty, TypeDifficultyMode>> = {
  BASIC: 'EASY',
  ADVANCED: 'HARD',
};

/**
 * The request form started from the challenge: its title is the focus, its description the
 * instructions and its level the difficulty of every type asked for. Only what the professor left
 * empty is filled, and every value is cut to what llm-service accepts.
 * @param value the form as it is
 * @param context what the challenge says about itself
 * @returns the form to show
 */
export const withChallengeContext = (
  value: GenerationFormValue,
  context: AiQuizContext,
): GenerationFormValue => {
  const title = context.title?.trim() ?? '';
  const description = context.description?.trim() ?? '';
  const mode = context.difficulty ? CONTEXT_MODE[context.difficulty] : undefined;
  let typePlans = value.typePlans;
  if (mode) {
    typePlans = {};
    for (const [type, plan] of Object.entries(value.typePlans) as [
      keyof TypePlans,
      TypePlans[keyof TypePlans],
    ][]) {
      typePlans[type] = plan && { ...plan, mode };
    }
  }
  return {
    ...value,
    typePlans,
    focusTopic: value.focusTopic.trim() ? value.focusTopic : title.slice(0, FOCUS_TOPIC_MAX_LENGTH),
    instructions: value.instructions.trim()
      ? value.instructions
      : description.slice(0, INSTRUCTIONS_MAX_LENGTH),
  };
};

/** A generated draft waiting for the professor's review, before anything reaches the bank. */
export interface AiQuizDraft {
  /** The generation request the draft belongs to. */
  requestId: string;
  /** The draft as llm-service left it, every question pending. */
  draft: DraftView;
}

/** What ended up in the bank. */
export interface AiQuizResult {
  /** The generation request the questions came from. */
  requestId: string;
  /** The bank questions, in draft order and without repeats. */
  items: TheoryItem[];
  /** One line per imported question, to tell which ones did not get in. */
  imports: ImportResult[];
  /** Questions left out: the ones the professor discarded or did not approve. */
  skipped: number;
}

/** The step the flow failed in, to say what to do next. */
export type AiQuizFailureKind = 'generation' | 'review' | 'approval' | 'nothing' | 'importAll';

/**
 * A failure of the flow with the step that caused it. HTTP errors that are not about the flow
 * travel unwrapped, and the message is decided by {@link aiQuizErrorView}.
 */
export class AiQuizError extends Error {
  constructor(
    readonly kind: AiQuizFailureKind,
    readonly requestId?: string,
    readonly failureCode?: string,
    readonly detail?: unknown,
  ) {
    super(`ai-quiz:${kind}`);
    this.name = 'AiQuizError';
  }
}

/**
 * Drops repeated bank questions: a quiz does not accept the same question twice
 * (`eachItemOnce`), and two draft positions may end up as the same bank question.
 * @param items the questions in draft order
 * @returns the same ones, without repeating a version
 */
export const uniqueByVersion = (items: readonly TheoryItem[]): TheoryItem[] =>
  items.filter(
    (item, index) => items.findIndex(other => other.itemVersionId === item.itemVersionId) === index,
  );

/** How a failure is told to the professor. */
export interface AiQuizErrorView {
  message: string;
  /** When the draft is left to review by hand, the request to take the professor to. */
  reviewRequestId?: string;
  /** Whether asking again as is makes sense: the service returns the same request for the same key. */
  retryable: boolean;
}

/**
 * Explains a failure of the flow in words, by the step it happened in.
 * @param error what failed
 * @param t translator
 * @returns the message, whether it can be repeated and where to go to review by hand
 */
export const aiQuizErrorView = (
  error: unknown,
  t: TheoryTranslate = key => key,
): AiQuizErrorView => {
  if (!(error instanceof AiQuizError)) {
    const view = describeDraftError(error, t);
    return { message: view.message, retryable: view.retryable };
  }
  switch (error.kind) {
    case 'generation':
      return { message: failureMessage(error.failureCode, t), retryable: false };
    case 'nothing':
      return {
        message: t('theoretical.aiQuiz.errors.nothing'),
        reviewRequestId: error.requestId,
        retryable: false,
      };
    case 'importAll':
      return {
        message: t('theoretical.aiQuiz.errors.importAll'),
        reviewRequestId: error.requestId,
        retryable: false,
      };
    case 'review':
    case 'approval':
    default: {
      const view = describeDraftError(error.detail, t);
      return {
        message: view.message,
        reviewRequestId: error.requestId,
        retryable: false,
      };
    }
  }
};
