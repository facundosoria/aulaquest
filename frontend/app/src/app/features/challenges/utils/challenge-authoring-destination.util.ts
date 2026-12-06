import { isKeyAuthoredType } from '../practical-challenges/data-access/inline-attempt.models';
import {
  ChallengeType,
  ProgrammingLanguage,
} from '../practical-challenges/data-access/practical-challenges.models';
import type { Challenge } from '../types/challenge-response';
import type { ChallengeAuthoringContext } from './challenge-authoring-context.util';

/** What decides the screen a just-created challenge is authored on, and what travels to it. */
export interface AuthoringDestinationInput {
  readonly challenge: Pick<Challenge, 'id' | 'type'>;
  /** Course context of the flow; it travels on so the authoring screen can offer the way back. */
  readonly context: ChallengeAuthoringContext;
  /** Practical modality chosen on creation. */
  readonly practicalType: string;
  readonly programmingLanguage: string;
  /** Cohort the practical challenge was prepared in, when there is one. */
  readonly destinationCohortId?: string;
  /** The AI evaluator choice, only when the course lets the challenge use the AI. */
  readonly aiEvaluator?: boolean;
}

/** Router commands and query of an authoring screen. */
export interface AuthoringDestination {
  readonly commands: string[];
  readonly queryParams: Record<string, string | boolean>;
}

/**
 * The authoring screen of a just-created challenge: the quiz composer for a theoretical one, the
 * template editor for a practical one, or its setup page when the answer key is authored there.
 */
export function challengeAuthoringDestination(
  input: AuthoringDestinationInput,
): AuthoringDestination {
  const { challenge } = input;
  if (challenge.type !== 'PRACTICAL') {
    return {
      commands: ['/challenges', 'theoretical', 'authoring', challenge.id],
      queryParams: { ...input.context },
    };
  }
  if (input.practicalType === String(ChallengeType.VirtualPeerCodeReview)) {
    return {
      commands: ['/challenges', 'practical', 'setup', challenge.id],
      queryParams: {
        ...input.context,
        ...(input.destinationCohortId ? { courseCohortId: input.destinationCohortId } : {}),
      },
    };
  } // Inline and SQL challenges are authored with their answer key editor,
  // which lives on the setup page; the template editor would only redirect it there.
  const screen = isKeyAuthoredType(input.practicalType) ? 'setup' : 'edit';
  return {
    commands: ['/challenges', 'practical', screen, challenge.id],
    queryParams: {
      ...input.context,
      ...(input.destinationCohortId ? { courseCohortId: input.destinationCohortId } : {}),
      // The language travels with the hand-off so a later materialization never falls back to Java.
      ...(input.programmingLanguage !== String(ProgrammingLanguage.Java)
        ? { language: input.programmingLanguage }
        : {}),
      // The choice is explicit both ways: an unchecked Evaluator must not leave AI criteria on offer.
      ...(input.aiEvaluator === undefined
        ? {}
        : { aiEvaluator: input.aiEvaluator ? 'LLM' : 'INTERNAL' }),
    },
  };
}
