import { Challenge } from '../types/challenge-response';

/**
 * Whether the questions of a theoretical challenge can be edited, and if not, why.
 *
 * - `available`: a draft or a published challenge. Attempts do not close it: saving creates a new
 *   version for the attempts opened afterwards, and the open and submitted ones keep theirs.
 * - `archived`: the challenge was archived, so its quiz is closed.
 */
export type QuizEditAvailability = 'available' | 'archived';

/**
 * Rule of the "Editar preguntas" action: the questions can be edited until the challenge is archived.
 * @param challenge the theoretical challenge of the row or the panel
 * @returns the state of the action, with the reason when it is closed
 */
export function quizEditAvailability(challenge: Pick<Challenge, 'status'>): QuizEditAvailability {
  return challenge.status === 'ARCHIVED' ? 'archived' : 'available';
}

/**
 * Whether the questions action exists for a challenge at all: only theoretical challenges have a quiz,
 * and only whoever manages the challenge can edit it.
 * @param challenge the challenge of the row or the panel
 * @param canManage whether the viewer is its author or an administrator
 * @returns true when the action should be offered, enabled or not
 */
export function offersQuizEdit(challenge: Pick<Challenge, 'type'>, canManage: boolean): boolean {
  return challenge.type === 'THEORETICAL' && canManage;
}
