import { Router } from '@angular/router';

import { ChallengeAuthoringContext } from '../../utils/challenge-authoring-context.util';

/** The screens a quiz page can name as the way back, each with the label of its crumb. */
export type QuizReturn = 'editor' | 'history';

/** Where a screen reached from the editor or the history goes back to, by the `from` it was given. */
export const QUIZ_RETURNS: Readonly<Record<QuizReturn, { path: string; labelKey: string }>> = {
  editor: { path: '/challenges/theoretical/authoring', labelKey: 'myQuiz.title' },
  history: { path: '/challenges/theoretical/history', labelKey: 'quizHistory.title' },
};

/** Reads a `from` that came in a URL: anything that is not one of the two is no way back. */
export const quizReturnOf = (value: string | undefined): QuizReturn | null =>
  value === 'editor' || value === 'history' ? value : null;

/**
 * The URL of the editor or the history of a quiz, with the course and the way out the professor
 * entered with, so the screen they go back to is the one they left and saving there leaves the same way.
 */
export function quizReturnUrl(
  router: Router,
  target: QuizReturn,
  challengeId: string,
  context: ChallengeAuthoringContext,
): string {
  const queryParams = target === 'editor' ? { edit: 1, ...context } : { ...context };
  return router.serializeUrl(
    router.createUrlTree([QUIZ_RETURNS[target].path, challengeId], { queryParams }),
  );
}
